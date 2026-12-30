package com.transformer.anyformat

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.audio.AudioSink
import com.transformer.anyformat.core.Native
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.Equalizer
import com.transformer.anyformat.music.Sound
import com.transformer.anyformat.music.SoundSink
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Real sound through the real equalizer. */
@OptIn(ExperimentalCoroutinesApi::class)
class SoundTest {
    private val rate = 48000
    @Before fun begin() = Dispatchers.setMain(Dispatchers.Unconfined)
    @After fun quiet() { Native.equalizer(FloatArray(8), false); Native.sing(1f); Dispatchers.resetMain() }

    /** Tones at 25 Hz, 1 kHz and 10 kHz, the same left and right, and something only on the left. */
    private fun tones(seconds: Double, side: Double = 0.0) = FloatArray((rate * seconds).toInt() * 2) { n ->
        val t = n / 2 / rate.toDouble()
        (0.1 * (sin(2 * PI * 25 * t) + sin(2 * PI * 1000 * t) + sin(2 * PI * 10000 * t)) + if (n % 2 == 0) side * sin(2 * PI * 440 * t) else 0.0).toFloat()
    }
    private fun strength(data: FloatArray, hertz: Double, channel: Int = 0): Double {
        var a = 0.0; var b = 0.0
        val count = data.size / 2
        for (n in count / 2 until count) { val w = 2 * PI * hertz * n / rate; a += data[n * 2 + channel] * cos(w); b += data[n * 2 + channel] * sin(w) }
        return sqrt(a * a + b * b) / (count / 4)
    }
    private fun decibels(a: Double, b: Double) = 20 * log10(a / b)
    private fun direct(size: Int) = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
    private fun floats(data: FloatArray, from: Int, count: Int) = direct(count * 4).apply { for (n in 0 until count) putFloat(data[from + n]); flip() }

    private fun run(data: FloatArray, whole: Boolean = false, change: (Int) -> Unit = {}): FloatArray {
        val sound = Sound()
        sound.configure(AudioProcessor.AudioFormat(rate, 2, if (whole) C.ENCODING_PCM_16BIT else C.ENCODING_PCM_FLOAT))
        sound.flush(AudioProcessor.StreamMetadata.DEFAULT)
        val out = FloatArray(data.size)
        var at = 0
        while (at < data.size) {
            change(at / 2)
            val count = minOf(data.size - at, 1920)
            val input = if (whole) direct(count * 2).apply { for (n in 0 until count) putShort((data[at + n] * 32768).toInt().toShort()); flip() } else floats(data, at, count)
            sound.queueInput(input)
            assertEquals("all of it is taken", 0, input.remaining())
            val made = sound.output
            for (n in 0 until count) out[at + n] = if (whole) made.getShort() / 32768f else made.getFloat()
            assertEquals(0, made.remaining())
            at += count
        }
        sound.reset()
        return out
    }

    @Test fun offIsUntouched() {
        val data = tones(0.5, 0.3)
        Native.equalizer(FloatArray(8) { 6f }, false)
        assertArrayEquals("bit for bit", data, run(data), 0f)
        Native.equalizer(FloatArray(8), true)
        assertArrayEquals("flat is off, too", data, run(data), 0f)
    }

    @Test fun theEqualizerChangesTheSound() {
        val data = tones(1.0)
        for (whole in listOf(false, true)) {
            Native.equalizer(floatArrayOf(9f, 0f, 0f, 0f, 0f, 0f, -9f, 0f), true)
            val out = run(data, whole)
            val change = listOf(25.0, 1000.0, 10000.0).map { decibels(strength(out, it), strength(data, it)) }
            println("CHECKED equalizer ${if (whole) "16 bit" else "float"}: ${change.map { "%.1f dB".format(it) }}")
            assertTrue("bass up", change[0] - change[1] in 6.0..10.0)
            assertTrue("treble down", change[2] - change[1] in -10.5..-7.0)
            assertEquals("the same on both sides", strength(out, 25.0), strength(out, 25.0, 1), 1e-3)
        }
    }

    @Test fun switchedOnInTheMiddle() {
        val data = tones(1.0)
        Native.equalizer(FloatArray(8), false)
        val out = run(data) { frame -> if (frame == rate / 2 / 960 * 960) Native.equalizer(floatArrayOf(9f, 6f, 0f, 0f, 0f, 0f, 0f, 0f), true) }
        assertArrayEquals(data.copyOf(rate / 2), out.copyOf(rate / 2), 0f)
        assertTrue(abs(decibels(strength(out, 25.0), strength(out, 1000.0))) > 6)
    }

    @Test fun theSingerStepsBack() {
        // The singer stands in the middle: the same on both sides. The band is only on the left.
        val data = FloatArray(rate * 2 * 3) { n -> val t = n / 2 / rate.toDouble(); (0.3 * sin(2 * PI * 700 * t) + if (n % 2 == 0) 0.3 * sin(2 * PI * 1900 * t) else 0.0).toFloat() }
        Native.sing(0.1f)
        val out = run(data)
        val singer = decibels(strength(out, 700.0), strength(data, 700.0)); val band = decibels(strength(out, 1900.0), strength(data, 1900.0))
        println("CHECKED singing along: singer %.1f dB, band %.1f dB".format(singer, band))
        assertTrue("$singer", singer < -8); assertTrue("$band", band > -3)
    }

    /** The speaker's side: takes what it gets, sometimes only the second or third time it's asked. */
    private class Speaker { val got = ArrayList<Float>(); var held: ByteBuffer? = null; var tries = 0; var isWrong = false }
    private fun sink(speaker: Speaker): SoundSink = SoundSink(Proxy.newProxyInstance(javaClass.classLoader, arrayOf(AudioSink::class.java)) { _, method, arguments ->
        when (method.name) {
            "handleBuffer" -> {
                val buffer = arguments!![0] as ByteBuffer
                if (speaker.held != null && speaker.held !== buffer) speaker.isWrong = true
                speaker.held = buffer
                if (++speaker.tries % 3 != 0) false else { while (buffer.hasRemaining()) speaker.got += buffer.getFloat(); speaker.held = null; true }
            }
            "supportsFormat", "isEnded", "hasPendingData", "getSkipSilenceEnabled" -> false
            "flush" -> { speaker.held = null; null }
            else -> null
        }
    } as AudioSink)

    @Test fun theSameBufferUntilItsTaken() {
        val data = tones(0.4)
        val speaker = Speaker()
        val sink = sink(speaker)
        sink.configure(AudioSink.AudioSinkConfig.Builder(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(C.ENCODING_PCM_FLOAT).setChannelCount(2).setSampleRate(rate).build()).build())
        var at = 0
        var calls = 0
        while (at < data.size) {
            val count = minOf(1920, data.size - at)
            val buffer = floats(data, at, count)
            // Switched while the speaker is still busy with a buffer.
            do { calls++; if (calls % 7 == 0) Native.equalizer(FloatArray(8) { 3f }, calls % 2 == 0) } while (!sink.handleBuffer(buffer, 0, 1))
            assertEquals(0, buffer.remaining())
            at += count
        }
        assertEquals("nothing lost, nothing twice", data.size, speaker.got.size)
        assertTrue(!speaker.isWrong)
        sink.flush(); sink.reset()
    }

    @Test fun settingsReachTheEngine() {
        Equalizer.bands = Equalizer.presets.first { it.name == "Deep bass" }.bands
        Equalizer.isOn = true
        val data = tones(1.0)
        val out = run(data)
        assertTrue(decibels(strength(out, 25.0), strength(out, 1000.0)) > 7)
        assertEquals("Deep bass", Equalizer.preset)
        assertTrue(Prefs.bool("equalizer") && Prefs.texts("equalizer-bands").size == 8)
        Equalizer.isOn = false
        assertArrayEquals(data, run(data), 0f)
        Equalizer.sings = true
        assertTrue(Equalizer.isNeeded)
        Equalizer.sings = false
        assertEquals(12, Equalizer.presets.size)
    }
}

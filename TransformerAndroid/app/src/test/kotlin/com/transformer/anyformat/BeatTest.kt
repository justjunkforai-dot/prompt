package com.transformer.anyformat

import com.transformer.anyformat.core.Samples
import com.transformer.anyformat.music.Beat
import com.transformer.anyformat.music.Pulse
import java.io.File
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val FIRST = 0.25
private const val STEP = 0.5
private fun folder() = Files.createTempDirectory("beat").toFile()

/** A drum every half second, a shaker in between, and a bass that hums along. The last quarter is quieter, and between [silence] there's nothing. */
internal fun drums(seconds: Double, silence: ClosedFloatingPointRange<Double>? = null): Pair<File, List<Double>> {
    val rate = 22050
    val count = (seconds * rate).toInt()
    val sound = DoubleArray(count) { sin(it / rate.toDouble() * 2 * PI * 55) * 0.1 }
    val kicks = ArrayList<Double>()
    var at = FIRST
    var noise = 7
    while (at < seconds - 0.5) {
        kicks += at
        val start = (at * rate).toInt()
        val between = ((at + STEP / 2) * rate).toInt()
        for (n in 0 until (0.2 * rate).toInt()) { val t = n / rate.toDouble(); sound[start + n] += sin(2 * PI * 60 * t) * exp(-t * 14) * 0.7 }
        for (n in 0 until (0.04 * rate).toInt()) if (between + n < count) {
            noise = noise * 1_664_525 + 1_013_904_223
            sound[between + n] += ((noise ushr 16) / 32768.0 - 1) * exp(-n / rate.toDouble() * 90) * 0.3
        }
        at += STEP
    }
    if (silence != null) kicks.removeAll { it in silence || it + 0.2 in silence }
    // The same head as every sample, with other sound behind it.
    val data = Samples.tone(seconds, 440.0)
    for (n in 0 until count) {
        val t = n / rate.toDouble()
        val value = if (silence != null && t in silence) 0.0 else if (t > seconds * 0.75) sound[n] * 0.25 else sound[n]
        val small = (value.coerceIn(-1.0, 1.0) * 32000).toInt()
        data[44 + n * 2] = small.toByte(); data[45 + n * 2] = (small shr 8).toByte()
    }
    return File(folder(), "beat.wav").apply { writeBytes(data) } to kicks
}

/** What moves with the music really moves with the music. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = QuietApp::class)
class PulseTest {
    @Test fun theBeatIsFoundInASong() {
        val (file, kicks) = drums(40.0, 14.0..18.0)
        val start = System.nanoTime()
        val pulse = Pulse.read(file.path)!!
        val took = (System.nanoTime() - start) / 1_000_000
        assertEquals(40 * Pulse.RATE, pulse.level.size.toDouble(), 2.0)
        assertEquals(4, pulse.bands.size)
        assertTrue(pulse.bands.all { it.size == pulse.level.size } && pulse.isWhole)
        val bass = pulse.bands[0]
        var worst = 0.0
        var weakest = 1f
        for (kick in kicks) if (kick < 29 || kick > 35) {  // where it gets quieter, the ear needs a moment
            val place = (kick * Pulse.RATE).toInt()
            val top = (max(0, place - 6) until min(bass.size, place + 8)).maxBy { bass[it] }
            worst = max(worst, abs(top / Pulse.RATE - kick))
            weakest = min(weakest, bass[top])
            if (place > 8) assertTrue("it should have calmed down before the drum at $kick", bass[place - 4] < bass[top] * 0.6)
        }
        assertTrue("peaks belong to the drums: $worst", worst < 0.035)
        assertTrue("also in the quiet part: $weakest", weakest > 0.6)
        // The shaker is in the treble, between the drums.
        val shake = ((FIRST + STEP * 6.5) * Pulse.RATE).toInt()
        assertTrue(pulse.bands[3].slice(shake - 1..shake + 2).max() > 0.6)
        assertTrue(pulse.bands[3][shake - 4] < 0.35)
        assertEquals("silence doesn't dance", listOf(0f, 0f, 0f, 0f), pulse.bands.map { it.slice(16 * 50 until 17 * 50).max() })

        // The shape of the song.
        val wave = pulse.wave(40)
        assertEquals(40, wave.size)
        assertTrue(wave.max() > 0.95 && wave.max() <= 1 && wave.min() > 0)
        assertTrue(wave[16] < wave[5] * 0.3 && wave[36] < wave[5] * 0.6)
        assertEquals(5000, pulse.wave(5000).size)
        assertEquals(0, pulse.wave(0).size)
        assertArrayEquals(FloatArray(8) { 0.3f }, Pulse(emptyList(), FloatArray(0)).wave(8), 0f)
        println("CHECKED beat: ${kicks.size} drums, at most ${(worst * 1000).toInt()} ms off, weakest $weakest, 40 seconds took $took ms")
    }
    @Test fun nothingToHear() {
        assertNull(Pulse.read("/nothing"))
        assertNull(Pulse.read(File(folder(), "junk.mp3").apply { writeBytes(ByteArray(900) { 65 }) }.path))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = QuietApp::class)
class BeatTest {
    /** A player that's exactly on time. */
    private var began = System.nanoTime()
    private var from = 0.0
    private var rate = 0.0
    private val time get() = from + (System.nanoTime() - began) / 1e9 * rate
    private fun play(at: Double, speed: Double = 1.0) { from = at; rate = speed; began = System.nanoTime(); Beat.check() }

    @Test fun itMovesWithThePlayer() {
        val (file, kicks) = drums(60.0)
        Beat.ask = { Beat.Pace(time, rate) }
        Beat.play(null)
        assertTrue(Beat.isDeaf && !Beat.isLive)
        assertEquals(0f, Beat.strength(0), 0f)
        play(0.0)
        Beat.play(file.path)
        assertFalse("nothing is known yet", Beat.isLive)
        wait("the beat should be known") { Beat.isLive }
        assertEquals(60 * Pulse.RATE, Beat.pulse!!.level.size.toDouble(), 2.0)

        fun inStep(what: String, second: Int) {
            val kick = kicks.first { it > second }
            play(kick + 0.03)
            val drum = Beat.strength(0)
            play(kick - 0.08)
            val before = Beat.strength(0)
            assertTrue("$what: $before, then $drum", drum > 0.55 && before < drum * 0.6)
            assertEquals(time, Beat.pace!!.time, 0.03)
        }
        inStep("the drums should be seen when they're heard", 5)
        val turn = Beat.turn
        play(30.1)
        assertTrue("a jump is told", Beat.turn > turn)
        inStep("also after a jump", 31)
        play(20.0, 1.5)
        assertEquals(1.5, Beat.pace!!.rate, 0.0)
        val still = Beat.turn
        Beat.check()
        assertEquals("on time, so there's nothing to tell", still, Beat.turn)

        play(20.0, 0.0)
        assertFalse(Beat.isLive)
        assertNull(Beat.pace)
        assertNotNull("the song is still known", Beat.pulse)
        play(59.99)
        Thread.sleep(40)
        assertFalse("after its end nothing moves", Beat.isLive)
        assertEquals(0f, Beat.strength(9), 0f)

        // The next song is known when it starts, and one without a file is a secret.
        val next = drums(8.0).first
        Beat.prepare(next.path)
        wait("it should be listened to ahead") { play(0.0); Beat.play(file.path); Beat.prepare(next.path); Beat.isLive }
        idle(3000); Thread.sleep(300); idle(200)
        Beat.play(next.path)
        assertEquals(8 * Pulse.RATE, Beat.pulse!!.level.size.toDouble(), 2.0)
        Beat.play(null)
        assertNull(Beat.pulse)
    }

    @Test fun askingInEveryFrameCostsNothing() {
        Beat.ask = { Beat.Pace(time, rate) }
        val (file, _) = drums(10.0)
        play(1.0)
        Beat.play(file.path)
        wait("the beat should be known") { Beat.isLive }
        play(1.0)
        repeat(20_000) { Beat.strength(it and 3) }
        val start = System.nanoTime()
        repeat(100_000) { Beat.strength(it and 3) }
        val each = (System.nanoTime() - start) / 100_000
        println("CHECKED strength: $each ns")
        assertTrue("$each ns", each < 20_000)
        Beat.play(null)
    }
}

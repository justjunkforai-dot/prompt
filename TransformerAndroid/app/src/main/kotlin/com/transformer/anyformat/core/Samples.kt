package com.transformer.anyformat.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Things to try the app with: sounds that are made here. For tests, see also the start of [com.transformer.anyformat.ui.MainActivity]. */
object Samples {
    private fun head(rate: Int, bytes: Int): ByteBuffer = ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".encodeToByteArray()); putInt(36 + bytes); put("WAVEfmt ".encodeToByteArray()); putInt(16); putShort(1); putShort(1); putInt(rate); putInt(rate * 2); putShort(2); putShort(16); put("data".encodeToByteArray()); putInt(bytes)
    }
    /** A plain note as a WAV file. */
    fun tone(seconds: Double, pitch: Double): ByteArray {
        val rate = 22050
        val count = (seconds * rate).toInt()
        return head(rate, count * 2).apply { for (n in 0 until count) putShort((sin(n * 2 * PI * pitch / rate) * 6000).toInt().toShort()) }.array()
    }

    /** Drums, a bass and a chord, in verses and choruses, so that there's something that moves and can be felt. One bar is two seconds. */
    fun song(bars: Int, pitch: Double): ByteArray {
        val rate = 22050
        val long = rate * 2
        var noise = 5
        fun bar(kick: Double, clap: Double, hat: Double, chord: Double) = ByteBuffer.allocate(long * 2).order(ByteOrder.LITTLE_ENDIAN).apply {
            for (n in 0 until long) {
                val t = n / rate.toDouble()
                val beat = t % 0.5
                val half = t % 0.25
                val back = (t + 0.5) % 1.0
                noise = noise * 1_664_525 + 1_013_904_223
                val hiss = (noise ushr 16) / 32768.0 - 1
                var value = kick * sin(2 * PI * (52 * beat + 2.2 * (1 - exp(-beat * 30)))) * exp(-beat * 9)
                value += clap * hiss * exp(-back * 22) + hat * hiss * exp(-half * 70)
                value += chord * (0.7 + 0.3 * sin(t * PI)) * (sin(2 * PI * pitch * t) + 0.7 * sin(2 * PI * pitch * 1.25 * t) + 0.6 * sin(2 * PI * pitch * 1.5 * t))
                putShort((value.coerceIn(-1.0, 1.0) * 30000).toInt().toShort())
            }
        }.array()
        val quiet = bar(0.0, 0.0, 0.03, 0.07)
        val verse = bar(0.42, 0.0, 0.07, 0.06)
        val more = bar(0.5, 0.16, 0.1, 0.09)
        val chorus = bar(0.62, 0.26, 0.13, 0.12)
        return head(rate, bars * long * 2).apply { for (n in 0 until bars) put(when (n % 25) { in 0..1 -> quiet; in 2..8 -> verse; in 9..11 -> more; in 12..19 -> chorus; in 20..21 -> quiet; else -> more }) }.array()
    }
}

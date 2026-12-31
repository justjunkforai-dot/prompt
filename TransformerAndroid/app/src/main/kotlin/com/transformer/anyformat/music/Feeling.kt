package com.transformer.anyformat.music

import android.os.VibrationEffect.Composition.PRIMITIVE_CLICK
import android.os.VibrationEffect.Composition.PRIMITIVE_LOW_TICK
import android.os.VibrationEffect.Composition.PRIMITIVE_THUD
import android.os.VibrationEffect.Composition.PRIMITIVE_TICK
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** A stretch of a song for the fingers: taps where the drums are, and a hum that swells with the sound. [range] counts in pulses. */
class Feeling(pulse: Pulse, range: IntRange, part: MusicHaptics.Part) {
    /** [time] is in seconds of the song, from the start of the stretch. A [sharpness] of 0 is a thud, 1 a click. */
    data class Hit(val time: Double, val strength: Float, val sharpness: Float)
    private class Found(val place: Int, val strength: Float, val sharpness: Float)

    val hits: List<Hit>
    /** How strong the hum is, every [STEP] seconds. */
    val hum: FloatArray
    val length: Double

    init {
        val bands = pulse.bands
        val level = pulse.level
        val from = max(0, range.first)
        val to = min(level.size, range.last + 1)
        if (bands.size != 4 || to - from < 2) { hits = emptyList(); hum = FloatArray(0); length = 0.0 } else {
            length = (to - from) / Pulse.RATE
            val found = ArrayList<Found>()
            fun listen(band: Int, least: Float, base: Float, more: Float, sharpness: Float) = peaks(bands[band], from, to, least) { place, height -> found += Found(place, base + more * min(1f, height), sharpness) }
            when (part) {
                MusicHaptics.Part.whole -> { listen(0, 0.3f, 0.45f, 0.55f, 0.15f); listen(1, 0.3f, 0.15f, 0.3f, 0.35f); listen(2, 0.3f, 0.25f, 0.4f, 0.55f); listen(3, 0.14f, 0.1f, 0.22f, 0.95f) }
                MusicHaptics.Part.beat -> { listen(0, 0.25f, 0.5f, 0.5f, 0.12f); listen(2, 0.45f, 0.25f, 0.45f, 0.6f) }
                MusicHaptics.Part.voice -> { listen(1, 0.2f, 0.25f, 0.5f, 0.3f); listen(2, 0.35f, 0.12f, 0.25f, 0.5f) }
            }
            found.sortBy { it.place }
            // What comes at the same time is one tap for a finger. The strongest decides when it comes, and mostly what it's like.
            val taps = ArrayList<Hit>()
            var n = 0
            while (n < found.size) {
                var end = n + 1
                while (end < found.size && found[end].place - found[n].place < 3) end++
                var first = found[n]
                var sum = 0f; var weight = 0f; var sharp = 0f
                for (i in n until end) {
                    val one = found[i]
                    if (one.strength > first.strength) first = one
                    val cube = one.strength * one.strength * one.strength
                    sum += one.strength; weight += cube; sharp += cube * one.sharpness
                }
                // Quiet parts are gentler.
                val loud = min(1f, level[first.place] * 1.3f)
                val strength = min(1f, first.strength + (sum - first.strength) * 0.15f)
                taps += Hit((first.place - from) / Pulse.RATE, min(1f, strength * (0.5f + 0.5f * loud)), if (weight > 0) sharp / weight else first.sharpness)
                n = end
            }
            hits = taps
            hum = FloatArray((to - from) / STRIDE + 1) { step ->
                val place = min(from + step * STRIDE, level.size - 1)
                fun mean(line: FloatArray): Float { var all = 0f; var count = 0; for (i in max(0, place - 1)..min(level.size - 1, place + 1)) { all += line[i]; count++ }; return all / count }
                val loud = mean(level); val bass = mean(bands[0]); val middle = mean(bands[1])
                when (part) {
                    MusicHaptics.Part.whole -> loud * (0.25f + 0.75f * max(bass * 0.85f, middle)) * 0.5f
                    MusicHaptics.Part.beat -> loud * bass * 0.45f
                    MusicHaptics.Part.voice -> loud * (0.15f + 0.85f * middle) * 0.75f
                }
            }
        }
    }
    /** The hum at a moment of this stretch. */
    fun hum(time: Double): Float { if (hum.isEmpty()) return 0f; val place = (time / STEP).coerceIn(0.0, hum.size - 1.0); val n = min(hum.size - 1, place.toInt()); val part = (place - n).toFloat(); return hum[n] * (1 - part) + hum[min(hum.size - 1, n + 1)] * part }

    companion object {
        private const val STRIDE = 3
        const val STEP = STRIDE / Pulse.RATE

        /** Where a line jumps up. The top of the jump is where the drum is. Heights are measured against what's around: 1 is as high as the others. */
        private inline fun peaks(line: FloatArray, from: Int, to: Int, least: Float, found: (Int, Float) -> Unit) {
            // Looks a little over both edges, so that nothing is lost or doubled between two stretches.
            var n = max(1, from - 8)
            val end = min(line.size - 1, to + 8)
            val reach = (1.5 * Pulse.RATE).toInt()
            while (n <= end) {
                if (line[n] > line[n - 1] + 0.01f) {
                    val foot = line[n - 1]
                    val start = n
                    while (n < end && line[n + 1] > line[n] + 0.01f) n++
                    // What takes longer isn't a drum but something that swells.
                    if (n - start <= 5 && n in from until to) {
                        // Against the quieter side, or the first seconds after a loud part would be lost.
                        var before = 0f; for (i in max(0, n - reach)..n) before = max(before, line[i])
                        var after = 0f; for (i in n..min(line.size - 1, n + reach)) after = max(after, line[i])
                        val top = max(0.2f, min(before, after))
                        if (line[n] - foot >= least * top) found(n, line[n] / top)
                    }
                }
                n++
            }
        }

        /** A few bars to try it with. */
        val demo: Pulse by lazy {
            val count = (4 * Pulse.RATE).toInt()
            fun line(gap: Int, first: Int, fall: Float, high: Float) = FloatArray(count) { if (it < first) 0f else high * exp(-((it - first) % gap) / Pulse.RATE.toFloat() / fall) }
            Pulse(listOf(line(25, 5, 0.24f, 1f), FloatArray(count) { 0.5f + 0.45f * sin(it / count.toFloat() * 4 * PI.toFloat()) }, line(50, 30, 0.17f, 0.95f), line(12, 5, 0.14f, 0.7f)), FloatArray(count) { 0.85f })
        }
    }
}

/** What the motor in this phone can do. [lengths] says how long each of its ready-made taps lasts, in milliseconds. */
class Skill(val lengths: Map<Int, Int>, val hasStrengths: Boolean) {
    /** Crisp taps, each of its own kind. */
    val isRich: Boolean get() = PRIMITIVE_CLICK in lengths && PRIMITIVE_TICK in lengths
}

/** One movement of the motor, in milliseconds from the start of its stretch. [primitive] is the kind of tap, for motors that know them. */
data class Tap(val at: Int, val length: Int, val scale: Float, val primitive: Int)

/** A [Feeling] in the way a certain motor understands it. */
object Taps {
    /** A motor doesn't take longer pauses than about a second. */
    const val PAUSE = 850

    /** For motors with crisp taps: a kind for every hit, and tiny ticks where it hums. */
    fun crisp(feeling: Feeling, strength: Float, rate: Double, skill: Skill): List<Tap> {
        val taps = ArrayList<Tap>()
        fun length(kind: Int) = skill.lengths[kind] ?: 20
        fun at(time: Double) = (time / rate * 1000).roundToInt()
        val hits = feeling.hits
        for ((n, hit) in hits.withIndex()) {
            val start = at(hit.time)
            val room = (if (n + 1 < hits.size) at(hits[n + 1].time) else at(feeling.length)) - start
            val kind = when {
                hit.sharpness > 0.75f -> PRIMITIVE_TICK
                // A thud is long on some phones. Then a click has to do, or it would swallow what comes next.
                hit.sharpness < 0.3f && hit.strength > 0.5f && PRIMITIVE_THUD in skill.lengths && length(PRIMITIVE_THUD) + 20 < room -> PRIMITIVE_THUD
                hit.sharpness >= 0.3f && hit.strength < 0.3f -> if (PRIMITIVE_LOW_TICK in skill.lengths) PRIMITIVE_LOW_TICK else PRIMITIVE_TICK
                else -> PRIMITIVE_CLICK
            }
            taps += Tap(start, length(kind), (hit.strength * strength).coerceIn(0.05f, 1f), kind)
        }
        if (PRIMITIVE_LOW_TICK in skill.lengths) {
            val own = length(PRIMITIVE_LOW_TICK)
            val grains = ArrayList<Tap>()
            var n = 0
            var time = 0
            while (time < at(feeling.length)) {
                val hum = feeling.hum(time / 1000.0 * rate) * strength
                while (n < taps.size && taps[n].at + taps[n].length + 25 < time) n++
                // Between the hits, and not right before one.
                if (hum > 0.12f && (n >= taps.size || time + own + 45 < taps[n].at)) grains += Tap(time, own, min(1f, hum * 1.2f), PRIMITIVE_LOW_TICK)
                time += GRAIN
            }
            taps += grains
            taps.sortBy { it.at }
        }
        // One after the other: what would begin while something else still moves is left out.
        var end = 0
        return taps.filter { tap -> (tap.at >= end).also { if (it) end = tap.at + tap.length } }
    }
    private const val GRAIN = 100

    /** For motors that are only strong or weak: one strength for every [BEAT] milliseconds. */
    fun waves(feeling: Feeling, strength: Float, rate: Double): FloatArray {
        val line = FloatArray((feeling.length / rate * 1000 / BEAT).toInt()) { step -> (feeling.hum(step * BEAT / 1000.0 * rate) * 0.9f * strength).let { if (it < 0.08f) 0f else it } }
        for (hit in feeling.hits) {
            val start = (hit.time / rate * 1000 / BEAT).roundToInt()
            val shape = if (hit.sharpness < 0.3f) THUD else if (hit.sharpness < 0.75f) CLICK else TICK
            for ((n, part) in shape.withIndex()) if (start + n < line.size) line[start + n] = max(line[start + n], min(1f, hit.strength * strength * part))
        }
        return line
    }
    const val BEAT = 20
    private val THUD = floatArrayOf(1f, 0.6f, 0.25f)
    private val CLICK = floatArrayOf(1f, 0.3f)
    private val TICK = floatArrayOf(0.8f)

    /** For motors that are only on or off: short pushes for the strong hits, and nothing for the rest. */
    fun pushes(feeling: Feeling, strength: Float, rate: Double): List<Tap> {
        var end = 0
        return feeling.hits.mapNotNull { hit ->
            val start = (hit.time / rate * 1000).roundToInt()
            val power = hit.strength * strength
            // Closer together it would only rattle.
            if (power < 0.35f || start < end) return@mapNotNull null
            val length = (12 + power * if (hit.sharpness < 0.3f) 32 else 14).roundToInt()
            end = start + length + 70
            Tap(start, length, 1f, 0)
        }
    }

    /** Where a stretch is best cut: in the middle of the longest pause between [least] and [most], or in the first one that's too long for the motor. */
    fun cut(taps: List<Tap>, least: Int, most: Int): Int {
        var best = -1
        var widest = -1
        var end = 0
        for (tap in taps) {
            if (end > 0 && tap.at - end > PAUSE) return min(end + 40, most)
            val from = max(end, least)
            val to = min(tap.at, most)
            if (to - from > widest) { widest = to - from; best = from + widest / 2 }
            if (tap.at >= most) return best
            end = tap.at + tap.length
        }
        return if (end <= most) most else if (best >= 0) best else end
    }

    /** The waves as the system wants them: how long each strength lasts. */
    fun packed(line: FloatArray, from: Int = 0, to: Int = line.size): Pair<LongArray, IntArray> {
        val times = ArrayList<Long>(); val strengths = ArrayList<Int>()
        for (n in from until to) {
            val value = (line[n] * 17).roundToInt() * 15
            if (strengths.isNotEmpty() && strengths.last() == value) times[times.size - 1] += BEAT.toLong() else { times += BEAT.toLong(); strengths += value }
        }
        return times.toLongArray() to strengths.toIntArray()
    }
}

package com.transformer.anyformat.ui

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.text.TextLayoutResult
import com.transformer.anyformat.music.Lyrics
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.channels.Channel

/** A line of the lyrics, or the dots that count down a break: then [end] is when somebody sings again. */
internal data class LyricLine(val text: String, val start: Double, val end: Double? = null) {
    val isDots: Boolean get() = end != null

    companion object {
        fun from(lyrics: Lyrics): List<LyricLine> {
            if (!lyrics.timed) return lyrics.lines.map { LyricLine(it.text, 0.0) }
            fun sings(text: String) = text.isNotBlank() && text.trim() != "♪"
            val lines = lyrics.lines.mapNotNull { line -> line.time?.let { it to line.text.trim() } }.sortedBy { it.first }
            val made = ArrayList<LyricLine>()
            lines.firstOrNull { sings(it.second) }?.first?.let { if (it > 5) made += LyricLine("", 0.0, it) }
            lines.forEachIndexed { n, (time, text) ->
                if (sings(text)) { made += LyricLine(text, time); return@forEachIndexed }
                // An empty line means that nobody sings until the next one.
                if (made.isEmpty() || made.last().isDots) return@forEachIndexed
                val next = lines.drop(n + 1).firstOrNull { sings(it.second) }?.first ?: return@forEachIndexed
                if (next - time > 3.5) made += LyricLine("", time, next)
            }
            return made
        }

        /** The line that's sung at a time, or -1. It's lit a moment early: lighting up takes a moment too. */
        fun current(lines: List<LyricLine>, time: Double): Int {
            var low = 0; var high = lines.size
            while (low < high) { val middle = (low + high) / 2; if (lines[middle].start <= time + 0.22) low = middle + 1 else high = middle }
            return low - 1
        }
    }
}

/**
 * Moves the lines. Every one hangs on a spring of its own, and lets go a little later than the one before it: that's what makes them flow.
 * All springs are pushed on by one loop, which writes into the same few arrays again and again and rests when nothing moves.
 */
internal class LyricFlow(val lines: List<LyricLine>, val texts: List<TextLayoutResult?>, /** Around every line, in pixels. */ val pad: Float, dots: Float, private val room: Float, private val u: Float) {
    private val count = lines.size
    private val tops = FloatArray(count)
    private val heights = FloatArray(count)
    val whole: Float
    /** How far every line has been scrolled, how fast it moves, and how long it still waits. */
    private val at = FloatArray(count)
    private val speed = FloatArray(count)
    private val wait = FloatArray(count)
    private val light = FloatArray(count)
    private val haze = FloatArray(count)
    private val size = FloatArray(count) { SMALL }
    private var goal = 0f
    private var response = 0.62f
    private var damping = 0.84f
    /** How far the light has run through the current line. */
    private var lit = 1f
    private var litIn = 0.46f

    var current by mutableIntStateOf(-1); private set
    /** The user is reading around: then every line can be read. */
    var isFree by mutableStateOf(false); private set
    /** The lines that are anywhere near the screen. */
    var first by mutableIntStateOf(0); private set
    var last by mutableIntStateOf(-1); private set
    /** Goes up with every step. Whoever draws a line reads it. */
    private var step by mutableIntStateOf(0)
    private val wakes = Channel<Unit>(Channel.CONFLATED)

    init {
        var y = 0f
        for (n in 0 until count) { tops[n] = y; heights[n] = (texts[n]?.size?.height?.toFloat() ?: dots) + 2 * pad; y += heights[n] - ROWS * u }
        whole = y
    }
    fun height(n: Int) = heights[n]
    fun y(n: Int): Float { step; return tops[n] - at[n] }
    fun light(n: Int): Float { step; return light[n] }
    fun haze(n: Int): Float { step; return haze[n] }
    fun size(n: Int): Float { step; return size[n] }
    fun lit(n: Int): Float { step; return if (n == current) lit else 1f }

    private val anchor get() = room * 0.16f - pad
    private fun place(n: Int) = if (count == 0) 0f else tops[n.coerceIn(0, count - 1)] - anchor
    private val top get() = -room * 0.4f
    private val low get() = max(top, whole - room * 0.45f)

    /** Without any movement: for the first time. */
    fun begin(line: Int) {
        current = line
        goal = place(line)
        for (n in 0 until count) { at[n] = goal; speed[n] = 0f; light[n] = shine(n); haze[n] = mist(n); size[n] = if (n == line) 1f else SMALL }
        look(); step++
    }
    fun follow(line: Int) {
        if (line == current) return
        current = line
        if (line >= 0) {
            val next = lines.getOrNull(line + 1)?.start ?: Double.MAX_VALUE
            litIn = min(0.46f + 0.17f * ((texts[line]?.lineCount ?: 1) - 1), max(0.3, (next - lines[line].start) * 0.7).toFloat())
            lit = 0f
        }
        if (!isFree) flow(0.62f, 0.84f)
        wakes.trySend(Unit)
    }
    /** Back to where the song is. */
    fun back() { isFree = false; flow(0.7f, 0.88f); wakes.trySend(Unit) }
    private fun flow(response: Float, damping: Float) {
        this.response = if (Frames.still) 0.34f else response
        this.damping = if (Frames.still) 1f else damping
        goal = place(current)
        for (n in 0 until count) {
            // From far away, they come only the last bit of the way.
            at[n] = at[n].coerceIn(goal - 1.3f * room, goal + 1.3f * room)
            val far = n - current
            wait[n] = if (Frames.still || far !in 1..14) 0f else min(0.32f, far * 0.042f)
        }
    }

    /** A finger pulls all of them. Beyond the ends they get heavy. */
    fun drag(by: Float) {
        if (!isFree) { isFree = true; goal = at[focus()]; response = 0.36f; damping = 0.9f; wait.fill(0f) }
        val heavy = goal < top && by > 0 || goal > low && by < 0
        val way = if (heavy) by * 0.35f else by
        goal -= way
        for (n in 0 until count) at[n] -= way
        wakes.trySend(Unit)
    }
    val isBeyond: Boolean get() = goal < top || goal > low
    /** The finger let go: nothing stays beyond the ends. */
    fun rest() { if (isBeyond) { goal = goal.coerceIn(top, low); response = 0.5f; damping = 0.9f; wakes.trySend(Unit) } }
    private fun focus(): Int { for (n in 0 until count) if (tops[n] + heights[n] - at[n] > room * 0.1f) return n; return max(0, count - 1) }

    private fun shine(n: Int): Float {
        if (lines[n].isDots) return if (n == current) 1f else 0f
        if (n == current) return 1f
        if (isFree) return 0.55f
        val far = abs(n - current)
        return if (far < 7) 0.42f - far * 0.03f else if (far < 11) 0.1f else 0f
    }
    private fun mist(n: Int): Float { val far = abs(n - current); return if (isFree || far == 0 || far >= 11 || Frames.still || Frames.saves) 0f else min(5f, 0.9f + far * 0.75f) }

    suspend fun run() {
        while (true) {
            wakes.receive()
            var before = 0L
            var moves = true
            while (moves) moves = withFrameNanos { now ->
                val time = if (before == 0L) 0.008f else ((now - before) / 1e9f).coerceIn(0f, 0.034f)
                before = now
                push(time)
            }
        }
    }
    /** One step of all springs. False when everything has come to rest. */
    internal fun push(time: Float): Boolean {
        var moves = false
        val stiff = (2 * PI.toFloat() / response).let { it * it }
        val brake = 4 * PI.toFloat() * damping / response
        val parts = ceil(time / 0.004f).toInt().coerceAtLeast(1)
        val part = time / parts
        val soft = 1 - exp(-time * 9)
        for (n in 0 until count) {
            if (wait[n] > 0) { wait[n] -= time; moves = true }
            else if (at[n] != goal || speed[n] != 0f) {
                for (m in 0 until parts) { speed[n] += ((goal - at[n]) * stiff - speed[n] * brake) * part; at[n] += speed[n] * part }
                if (abs(goal - at[n]) < 0.25f && abs(speed[n]) < 6) { at[n] = goal; speed[n] = 0f } else moves = true
            }
            // The light goes along with the movement, and the one that's sung is lit at once: from there, the shader takes over.
            val bright = shine(n); val fog = mist(n); val big = if (n == current || Frames.still) 1f else SMALL
            if (light[n] != bright) { light[n] = if (n == current && Sweeps) bright else near(light[n], bright, soft, 0.004f); moves = true }
            if (haze[n] != fog) { haze[n] = near(haze[n], fog, soft, 0.03f); moves = true }
            if (size[n] != big) { size[n] = near(size[n], big, soft, 0.0005f); moves = true }
        }
        if (lit < 1f) { lit = min(1f, lit + time / litIn); moves = true }
        look(); step++
        return moves
    }
    private fun near(from: Float, to: Float, part: Float, close: Float): Float = (from + (to - from) * part).let { if (abs(it - to) < close) to else it }

    private fun look() {
        var from = count; var to = -1
        for (n in 0 until count) { val y = tops[n] - at[n]; if (y + heights[n] > -room * 0.35f && y < room * 1.7f) { if (n < from) from = n; to = n } }
        if (from != first) first = from
        if (to != last) last = to
    }

    companion object {
        const val SMALL = 0.955f
        /** By how much the space around two lines overlaps. */
        const val ROWS = 5f
        val Sweeps = Build.VERSION.SDK_INT >= 33
    }
}

/** Blurs of all strengths, made once: a new one for every line in every picture would be a lot of rubbish. */
@RequiresApi(31) internal class Hazes(private val u: Float) {
    private val made = arrayOfNulls<RenderEffect>(STEPS + 1)
    fun of(haze: Float): RenderEffect? {
        val n = (haze / MOST * STEPS + 0.5f).toInt().coerceIn(0, STEPS)
        if (n == 0) return null
        return made[n] ?: RenderEffect.createBlurEffect(n * MOST / STEPS * u, n * MOST / STEPS * u, Shader.TileMode.DECAL).also { made[n] = it }
    }
    private companion object { const val STEPS = 30; const val MOST = 5f }
}

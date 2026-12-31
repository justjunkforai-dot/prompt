package com.transformer.anyformat.core

import java.util.Locale

/** The part of a recording that's wanted, in seconds. Where it begins and ends is told to the tenth. */
data class Cut(val length: Double, val start: Double = 0.0, val end: Double = length) {
    val duration: Double get() = end - start
    val isWhole: Boolean get() = start == 0.0 && end == length

    fun startAt(time: Double) = copy(start = maxOf(0.0, minOf(tenth(time), tenth(end - LEAST))))
    /** The last tenth isn't always a whole one. */
    fun endAt(time: Double) = copy(end = if (time > length - 0.05) length else minOf(length, maxOf(tenth(time), tenth(start + LEAST))))
    /** The same beginning, but not longer than this. */
    fun atMost(seconds: Double) = if (duration > seconds) endAt(start + seconds) else this

    /** For FFmpeg, in front of the file that's read. */
    val arguments: List<String> get() = (if (start > 0) listOf("-ss", digits(start)) else emptyList()) + if (end < length) listOf("-to", digits(end)) else emptyList()

    companion object {
        /** Shorter than this there's nothing to see or hear. */
        const val LEAST = 0.5
        fun of(length: Double) = Cut(if (length.isFinite()) maxOf(0.0, length) else 0.0)
        internal fun digits(time: Double) = String.format(Locale.ROOT, "%.2f", time)
        fun tenth(time: Double): Double = Math.round(time * 10) / 10.0
        /** How fast the end of the part follows a finger that's this far away from it. */
        fun pace(away: Double): Double = when { kotlin.math.abs(away) < 50 -> 1.0; kotlin.math.abs(away) < 130 -> 0.2; else -> 0.04 }
        /** "1:02.5" */
        fun text(time: Double): String {
            val tenths = if (time.isFinite()) maxOf(0, Math.round(time * 10)) else 0
            val seconds = tenths / 10
            val rest = String.format(Locale.ROOT, "%02d.%d", seconds % 60, tenths % 10)
            return if (seconds >= 3600) String.format(Locale.ROOT, "%d:%02d:", seconds / 3600, seconds / 60 % 60) + rest else "${seconds / 60}:$rest"
        }
    }
}

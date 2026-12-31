package com.transformer.anyformat.core

import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException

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

/** In these a cut can only be told exactly by encoding it again: what's written at their beginning would no longer be true, or nobody finds places in them. */
private val uncopied = setOf("flac", "wv", "tta", "ape", "tak", "ofr", "shn", "mpc", "dsf", "dff", "ts", "mts", "m2ts", "mpg", "mpeg", "vob", "m2v", "dv", "mxf", "rm", "rmvb", "swf", "amv", "y4m", "mjpeg")
/** Other names for the same thing. */
private val otherNames = mapOf("qt" to "mov", "divx" to "avi", "aif" to "aiff", "wave" to "wav", "snd" to "au")
private val transport = setOf("ts", "mts", "m2ts", "mpg", "mpeg", "vob", "m2v")

/** Writes a part of a recording into [folder]. As long as that's exact enough, sound and picture are taken over as they are. */
suspend fun Media.cut(input: File, part: Cut, exact: Boolean, sound: Boolean = true, folder: File, progress: (Double) -> Unit = {}): File {
    val info = Native.probe(input.path) ?: throw AppError("No playable audio or video was found in this file.")
    val own = input.extension.lowercase()
    val name = Paths.stem(input.name) + if (!part.isWhole) " cut" else if (sound) " copy" else " without sound"
    val targets = if (info.hasVideo) videoTargets else audioTargets
    if (!exact && own !in uncopied) {
        val ext = if (own in targets) own else otherNames[own] ?: if (info.hasVideo) "mkv" else "m4a"
        val output = File(folder, "$name.$ext")
        try {
            copy(input, part, if (info.hasVideo) info.videoCodec else null, sound, output)
            if (isExact(Native.probe(output.path)?.duration ?: 0.0, part.duration)) return output
        } catch (e: CancellationException) { throw e } catch (_: AppError) {}
        output.delete()
    }
    val ext = if (own in targets && own !in transport) own else if (info.hasVideo) "mp4" else "m4a"
    val output = File(folder, "$name.$ext")
    // Encoded again, a small video shouldn't come out much larger than it was.
    val rate = if (info.duration > 0) input.length() * 8 / info.duration else 0.0
    convert(input, output, ext, if (info.hasVideo && rate < info.width.toDouble() * info.height * 3) Quality.balanced else Quality.best, part, sound, progress)
    return output
}

/** Copies can only begin at a picture that's complete in itself. When that's too far away, the part has to be encoded. */
private fun isExact(made: Double, wanted: Double) = made > 0 && kotlin.math.abs(made - wanted) < 1

private suspend fun copy(input: File, part: Cut, video: String?, sound: Boolean, output: File) {
    val ext = output.extension
    val streams = if (video != null) listOf("-map", "0:v:0") + (if (sound) listOf("-map", "0:a:0?") else listOf("-an")) + listOf("-c", "copy") +
        (if (ext in setOf("mp4", "mov", "m4v")) listOf("-movflags", "+faststart") + (if (video == "hevc") listOf("-tag:v", "hvc1") else emptyList()) else emptyList())
    // Its cover comes along where the format has a place for it.
    else listOf("-map", "0:a:0") + (if (ext == "mp3" || ext == "m4a") listOf("-map", "0:v?") else emptyList()) + listOf("-c", "copy") + if (ext == "m4b" || ext == "m4r") listOf("-f", "ipod") else emptyList()
    Media.ffmpeg(part.arguments + listOf("-i", input.path) + streams + output.path)
}

/** One picture of a video, as a JPEG. */
suspend fun Media.still(input: File, time: Double, output: File) {
    val png = File(Paths.temporary(), "still.png")
    val length = Native.probe(input.path)?.duration ?: 0.0
    // At the very end there's no next picture any more.
    ffmpeg(listOf("-ss", Cut.digits(maxOf(0.0, if (length > 0) minOf(time, length - 0.2) else time)), "-i", input.path, "-map", "0:v:0", "-frames:v", "1", "-update", "1", png.path))
    Images.write(Images.load(png)[0], output, "jpg", Quality.best)
}

package com.transformer.anyformat.core

import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException

/** Audio and video, through FFmpeg. */
object Media {
    val videoTargets = listOf("mp4", "mov", "mkv", "webm", "avi", "wmv", "flv", "mpg", "ts", "m4v", "3gp", "3g2", "asf", "f4v", "vob", "m2ts", "mxf", "dv", "rm", "swf", "amv", "nut", "y4m", "mjpeg")
    val animationTargets = listOf("gif", "webp", "apng")
    val audioTargets = listOf("mp3", "m4a", "wav", "flac", "ogg", "opus", "aac", "aiff", "wma", "ac3", "caf", "m4r", "alac", "m4b", "mp2", "eac3", "dts", "oga", "weba", "mka", "au", "aifc", "wv", "tta", "voc", "w64", "rf64", "sbc", "g722")

    /** One at a time, cancellable. [duration] in seconds is for the progress. */
    suspend fun ffmpeg(arguments: List<String>, duration: Double = 0.0, progress: (Double) -> Unit = {}) {
        val all = listOf("ffmpeg", "-nostdin", "-hide_banner", "-y", "-stats_period", "0.2") + arguments
        val status = Engine.run({ Native.ffmpegCancel() }, { if (duration > 0) progress((Native.ffmpegPosition() / duration).coerceIn(0.0, 1.0)) }) { Native.ffmpeg(all) }
        if (status != 0) throw AppError("This file couldn't be converted (${Native.ffmpegProblem().lines().lastOrNull { it.isNotBlank() } ?: "unknown error"}).")
    }

    /** Keeps the cancellation apart from what may simply not have worked. */
    private suspend fun worked(body: suspend () -> Unit): Boolean = try { body(); true } catch (e: CancellationException) { throw e } catch (_: AppError) { false }

    suspend fun convert(input: File, output: File, ext: String, quality: Quality, progress: (Double) -> Unit = {}) = convert(input, output, ext, quality, null, true, progress)
    /** With a [part], only that is converted. */
    suspend fun convert(input: File, output: File, ext: String, quality: Quality, part: Cut?, sound: Boolean, progress: (Double) -> Unit) {
        val found = Native.probe(input.path) ?: throw AppError("No playable audio or video was found in this file.")
        val info = found.copy(hasAudio = found.hasAudio && sound, duration = part?.duration ?: found.duration)
        suspend fun run(arguments: List<String>) = ffmpeg(arguments + output.path, info.duration, progress)
        val source = part?.arguments.orEmpty() + listOf("-i", input.path)

        if (ext in audioTargets) {
            if (!info.hasAudio) throw AppError("This video has no sound, so it can't become an audio file.")
            val sounds = source + listOf("-vn", "-sn", "-dn", "-map", "0:a:0")
            // The sound of a film often has the right form already. Taken out as it is, it loses nothing and is there at once.
            if (info.audioCodec == inside[ext] && quality != Quality.small && part == null && input.extension.lowercase() != ext && worked { run(sounds + listOf("-c:a", "copy") + wrapper(ext)) }) return
            return run(sounds + audioCodec(ext, quality))
        }
        if (ext in animationTargets) {
            if (!info.hasVideo) throw AppError("Sound can't become an animation.")
            val width = when (quality) { Quality.small -> 320; Quality.balanced -> 480; Quality.best -> 720 }
            val shrink = "fps=12,scale='min($width,iw)':-2:flags=lanczos"
            if (ext == "webp") return run(source + listOf("-an", "-vf", shrink, "-c:v", "libwebp_anim", "-loop", "0", "-q:v", if (quality == Quality.best) "90" else "70"))
            if (ext == "apng") return run(source + listOf("-an", "-vf", shrink, "-plays", "0"))
            // Two passes. In one, FFmpeg would hold every frame in memory while it works out the colours.
            val palette = File(Paths.temporary(), "palette.png")
            ffmpeg(source + listOf("-an", "-vf", "$shrink,palettegen", "-frames:v", "1", "-update", "1", palette.path), info.duration) { progress(it / 2) }
            return ffmpeg(source + listOf("-i", palette.path, "-an", "-filter_complex", "[0:v:0]$shrink[v];[v][1:v]paletteuse", output.path), info.duration) { progress(0.5 + it / 2) }
        }

        // Everything below makes a video.
        var even = "scale=trunc(iw/2)*2:trunc(ih/2)*2,format=yuv420p"
        var width = info.width
        var height = info.height
        if (quality == Quality.small && maxOf(width, height) > 1280) {
            val shrink = 1280.0 / maxOf(width, height)
            width = (width * shrink).toInt()
            height = (height * shrink).toInt()
            even = "scale=1280:1280:force_original_aspect_ratio=decrease,$even"
        }
        if (!info.hasVideo) { width = 1280; height = 720 }
        // Some old formats only allow certain picture sizes.
        val size = when (ext) {
            "3gp", "3g2" -> "scale='min(640,iw)':-2,scale=trunc(iw/2)*2:trunc(ih/2)*2,format=yuv420p"
            "rm" -> "scale=640:480:force_original_aspect_ratio=decrease,scale=trunc(iw/16)*16:trunc(ih/16)*16,format=yuv420p"  // RealMedia can't hold a frame over 64 KB
            "dv" -> "scale=720:576:force_original_aspect_ratio=decrease,pad=720:576:-1:-1,format=yuv420p"
            "amv" -> "scale=160:128:force_original_aspect_ratio=decrease,pad=160:128:-1:-1,format=yuvj420p"
            else -> if (info.hasVideo) even else "format=yuv420p"
        }
        val filter = when {
            ext == "y4m" || ext == "mjpeg" -> { if (!info.hasVideo) throw AppError(".$ext holds pictures only, so sound can't become one."); listOf("-map", "0:v:0", "-vf", even) }
            // Sound alone: its wave, so that there's something to watch.
            !info.hasVideo -> listOf("-filter_complex", "[0:a:0]showwaves=s=1280x720:mode=cline:rate=25:colors=0xE8E8EC,$size[v]", "-map", "[v]", "-map", "0:a:0")
            // Players for AMV insist on a sound track.
            ext == "amv" && !info.hasAudio -> listOf("-filter_complex", "[0:v:0]$size[v];anullsrc=r=22050:cl=mono[a]", "-map", "[v]", "-map", "[a]", "-shortest")
            else -> listOf("-map", "0:v:0") + (if (sound) listOf("-map", "0:a:0?") else emptyList()) + listOf("-vf", size)
        }
        val inputs = source + filter

        // Same codecs, different container: a new wrapper without losing quality. Instant.
        if (info.hasVideo && ext in setOf("mp4", "mov", "m4v", "mkv") && quality != Quality.small && part == null && info.videoCodec in setOf("h264", "hevc")) {
            val keepAudio = info.audioCodec in setOf("aac", "alac", "mp3") && !(ext == "mov" && info.audioCodec == "mp3")
            val copied = worked {
                run(source + listOf("-map", "0:v:0", "-map", "0:a:0?", "-c:v", "copy") + (if (info.videoCodec == "hevc" && ext != "mkv") listOf("-tag:v", "hvc1") else emptyList()) +
                    (if (keepAudio) listOf("-c:a", "copy") else listOf("-c:a", "aac", "-b:a", "192k")) + if (ext != "mkv") listOf("-movflags", "+faststart") else emptyList())
            }
            if (copied) return
        }
        val factor = when (quality) { Quality.small -> 0.04; Quality.balanced -> 0.1; Quality.best -> 0.2 }
        val bitrate = (width.toDouble() * height * 30 * factor).coerceIn(300_000.0, 60_000_000.0).toInt().toString()
        val q = when (quality) { Quality.small -> "9"; Quality.balanced -> "5"; Quality.best -> "2" }
        val crf = when (quality) { Quality.small -> "28"; Quality.balanced -> "22"; Quality.best -> "18" }
        val mp3 = listOf("-c:a", "libmp3lame", "-ar", "44100", "-ac", "2", "-b:a", "192k")
        when (ext) {
            "mp4", "mov", "m4v", "mkv" -> {
                val tail = listOf("-c:a", "aac", "-b:a", "192k", "-ac", "2") + if (ext == "mkv") emptyList() else listOf("-movflags", "+faststart")
                if (!worked { run(inputs + listOf("-c:v", "libx264", "-preset", "veryfast", "-crf", crf) + tail) }) run(inputs + listOf("-c:v", "mpeg4", "-q:v", q) + tail)
            }
            "webm" -> run(inputs + listOf("-c:v", "libvpx", "-deadline", "realtime", "-cpu-used", if (quality == Quality.best) "4" else "8", "-threads", "4", "-b:v", bitrate, "-c:a", "libopus", "-b:a", "128k", "-ac", "2"))
            "avi" -> run(inputs + listOf("-c:v", "mpeg4", "-vtag", "xvid", "-q:v", q) + mp3)
            "wmv", "asf" -> run(inputs + listOf("-c:v", "wmv2", "-q:v", q, "-c:a", "wmav2", "-ar", "44100", "-ac", "2", "-b:a", "192k"))
            "flv", "swf" -> run(inputs + listOf("-c:v", "flv", "-q:v", q) + mp3)
            "mpg", "ts", "vob", "m2ts" -> run(inputs + listOf("-c:v", "mpeg2video", "-r", "30", "-q:v", q, "-c:a", "mp2", "-ar", "48000", "-ac", "2", "-b:a", "192k"))
            "mxf" -> run(inputs + listOf("-c:v", "mpeg2video", "-r", "25", "-q:v", q, "-c:a", "pcm_s16le", "-ar", "48000", "-ac", "2"))
            "f4v" -> run(inputs + listOf("-c:v", "libx264", "-preset", "veryfast", "-crf", crf, "-c:a", "aac", "-f", "mp4"))
            "nut" -> run(inputs + listOf("-c:v", "mpeg4", "-q:v", q) + mp3)
            "rm" -> run(inputs + listOf("-c:v", "rv20", "-q:v", "7", "-c:a", "ac3", "-ar", "44100", "-ac", "2", "-b:a", "128k"))
            // DV refuses a file whose sound ends a moment before its picture, so there's a little silence behind it.
            "dv" -> run(inputs + listOf("-r", "25", "-c:a", "pcm_s16le", "-ar", "48000", "-ac", "2", "-af", "apad=pad_dur=0.5"))
            "amv" -> run(inputs + listOf("-r", "30", "-c:v", "amv", "-c:a", "adpcm_ima_amv", "-ar", "22050", "-ac", "1", "-block_size", "735", "-strict", "-1"))
            "y4m" -> run(inputs)
            "mjpeg" -> run(inputs + listOf("-q:v", "3", "-pix_fmt", "yuvj420p"))
            "3gp", "3g2" -> run(inputs + listOf("-c:v", "mpeg4", "-q:v", q, "-c:a", "aac", "-ar", "44100", "-ac", "2", "-b:a", "96k"))
            else -> throw AppError("Video can't become .$ext.")
        }
    }

    /** What the sound in these files is made of, by FFmpeg's names. */
    private val inside = mapOf("m4a" to "aac", "m4b" to "aac", "aac" to "aac", "mp3" to "mp3", "ogg" to "opus", "opus" to "opus", "weba" to "opus", "flac" to "flac", "oga" to "flac", "mka" to "flac", "alac" to "alac", "ac3" to "ac3", "eac3" to "eac3", "mp2" to "mp2")
    private fun wrapper(ext: String): List<String> = when (ext) { "m4a" -> listOf("-movflags", "+faststart"); "m4b", "alac" -> listOf("-f", "ipod"); "weba" -> listOf("-f", "webm"); else -> emptyList() }

    private fun audioCodec(ext: String, quality: Quality): List<String> {
        val small = quality == Quality.small
        val rate = when (quality) { Quality.small -> "96k"; Quality.balanced -> "192k"; Quality.best -> "320k" }
        return when (ext) {
            "mp3" -> listOf("-c:a", "libmp3lame", "-b:a", rate)
            "m4a" -> listOf("-c:a", "aac", "-b:a", rate, "-movflags", "+faststart")
            "m4r" -> listOf("-c:a", "aac", "-b:a", rate, "-t", "30", "-f", "ipod")  // ringtones of iPhones: 30 seconds at most
            "aac" -> listOf("-c:a", "aac", "-b:a", rate)
            "ogg", "opus" -> listOf("-c:a", "libopus", "-b:a", when (quality) { Quality.small -> "64k"; Quality.balanced -> "128k"; Quality.best -> "256k" }, "-ac", "2")
            "wma" -> listOf("-c:a", "wmav2", "-ar", "44100", "-ac", "2", "-b:a", if (small) "96k" else "192k")
            "ac3" -> listOf("-c:a", "ac3", "-ar", "48000", "-ac", "2", "-b:a", rate)
            "caf" -> listOf("-c:a", "pcm_s16le")
            "alac" -> listOf("-c:a", "alac", "-f", "ipod")
            "m4b" -> listOf("-c:a", "aac", "-b:a", rate, "-f", "ipod")
            "mp2" -> listOf("-c:a", "mp2", "-ar", "48000", "-ac", "2", "-b:a", if (small) "96k" else "192k")
            "eac3" -> listOf("-c:a", "eac3", "-ar", "48000", "-ac", "2", "-b:a", rate)
            "dts" -> listOf("-c:a", "dca", "-strict", "-2", "-ar", "48000", "-ac", "2", "-b:a", "768k")
            "oga", "mka" -> listOf("-c:a", "flac")
            "weba" -> listOf("-c:a", "libopus", "-b:a", "128k", "-ac", "2", "-f", "webm")
            "aifc" -> listOf("-f", "aiff")
            "rf64" -> listOf("-f", "wav", "-rf64", "always")
            "sbc" -> listOf("-c:a", "sbc", "-ar", "44100", "-ac", "2")
            "g722" -> listOf("-c:a", "g722", "-ar", "16000", "-ac", "1")
            else -> emptyList()  // wav, aiff, flac: FFmpeg's own choice loses nothing
        }
    }

    /** One picture that stands for the file: a moment of the video, or a drawing of the sound. */
    suspend fun poster(input: File, png: File) {
        val info = Native.probe(input.path) ?: throw AppError("No playable audio or video was found in this file.")
        if (info.hasVideo) ffmpeg(listOf("-ss", String.format(Locale.ROOT, "%.2f", minOf(info.duration / 4, 3.0)), "-i", input.path, "-an", "-frames:v", "1", "-update", "1", png.path))
        else ffmpeg(listOf("-i", input.path, "-filter_complex", "[0:a:0]showwavespic=s=1600x500:colors=0xE8E8EC", "-frames:v", "1", "-update", "1", png.path))
    }

    /** Five seconds of a picture. */
    suspend fun imageToVideo(picture: File, output: File, ext: String, quality: Quality, progress: (Double) -> Unit = {}) {
        val still = File(Paths.temporary(), "still.mkv")
        ffmpeg(listOf("-loop", "1", "-framerate", "25", "-t", "5", "-i", picture.path, "-vf", "scale='min(1920,iw)':-2,scale=trunc(iw/2)*2:trunc(ih/2)*2,format=yuv420p", "-c:v", "mpeg4", "-q:v", "1", still.path))
        convert(still, output, ext, quality, progress)
    }
}

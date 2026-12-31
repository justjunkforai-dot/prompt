package com.transformer.anyformat.music

import android.media.MediaExtractor
import android.media.MediaFormat
import com.transformer.anyformat.core.Native
import java.io.File
import java.text.NumberFormat
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What a song sounds like in numbers: read from the file, or from what plays. */
data class SoundFacts(val codec: String? = null, /** Bits in a second. */ val bitrate: Double? = null, /** Samples in a second. */ val rate: Double? = null, val channels: Int? = null) {
    /** "Opus · 134 kbps · 48 kHz · Stereo" */
    val text: String get() = buildList {
        if (!codec.isNullOrEmpty()) add(codec)
        if (bitrate != null && bitrate > 0) add("${(bitrate / 1000).roundToInt()} kbps")
        if (rate != null && rate > 0) add(NumberFormat.getInstance().apply { maximumFractionDigits = 1 }.format(rate / 1000) + " kHz")
        if (channels != null && channels > 0) add(when (channels) { 1 -> "Mono"; 2 -> "Stereo"; else -> "$channels channels" })
    }.joinToString(" · ")

    companion object {
        /** What the engine says about what it plays. */
        fun of(kind: SoundKind) = SoundFacts(if (kind.codec == "PCM") "WAV" else kind.codec, kind.bitrate * 1000.0, kind.rate.toDouble(), kind.channels)

        suspend fun of(file: File): SoundFacts = withContext(Dispatchers.IO) {
            var facts = SoundFacts()
            val reader = MediaExtractor()
            try {
                reader.setDataSource(file.path)
                (0 until reader.trackCount).map(reader::getTrackFormat).firstOrNull { it.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") }?.let { sound ->
                    fun number(key: String) = if (sound.containsKey(key)) runCatching { sound.getInteger(key) }.getOrNull()?.takeIf { it > 0 } else null
                    facts = of(SoundKind(ExoDeck.name(sound.getString(MediaFormat.KEY_MIME), null), number(MediaFormat.KEY_SAMPLE_RATE) ?: 0, number(MediaFormat.KEY_CHANNEL_COUNT) ?: 0, 0)).copy(bitrate = number(MediaFormat.KEY_BIT_RATE)?.toDouble())
                }
            } catch (_: Exception) {} finally { reader.release() }
            // What phones can't read by themselves, FFmpeg knows.
            val info = runCatching { Native.probe(file.path) }.getOrNull() ?: return@withContext facts
            if (info.audioCodec.isNotEmpty()) facts = facts.copy(codec = name(info.audioCodec))
            if (facts.bitrate == null && info.duration > 0 && !info.hasVideo) facts = facts.copy(bitrate = file.length() * 8 / info.duration)
            facts
        }

        /** FFmpeg's names, as people write them. */
        fun name(codec: String): String = names[codec] ?: if (codec.startsWith("pcm")) "WAV" else codec.uppercase()
        private val names = mapOf("aac" to "AAC", "opus" to "Opus", "vorbis" to "Vorbis", "alac" to "ALAC", "flac" to "FLAC", "mp3" to "MP3", "eac3" to "E-AC-3", "ac3" to "AC-3")
    }
}

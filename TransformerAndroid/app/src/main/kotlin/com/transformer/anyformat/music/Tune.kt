package com.transformer.anyformat.music

import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.Paths
import java.io.File
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Anything in the music part: something to play, or something to open. Files and the Python side call [key] "id". */
@Serializable data class Tune(
    /** song, video, station, artist, album, playlist, mood, releases */
    val kind: String,
    /** youtube, soundcloud, radio, link, match (known by name only), file (the user's own) */
    val source: String,
    @SerialName("id") val key: String,
    val title: String,
    val artist: String? = null, val artistId: String? = null, val album: String? = null, val albumId: String? = null,
    val art: String? = null, val duration: Double? = null, val detail: String? = null, val url: String? = null,
    val explicit: Boolean? = null, val number: Int? = null,
    /** The music video of a song, or the song of a music video. */
    val twin: String? = null,
    val params: String? = null,
    /** Which one it is, on a page with several. */
    val part: String? = null,
) {
    val id: String get() = "$source:$key"
    val plays: Boolean get() = kind == "song" || kind == "video" || kind == "station"
    val isLive: Boolean get() = kind == "station"
    val line: String get() = (if (plays) listOf(artist, album) else listOf(detail ?: artist)).filterNot { it.isNullOrEmpty() }.joinToString(" · ")

    /** A page to share. */
    val page: String? get() = if (source != "youtube") url else when (kind) {
        "song", "video" -> "https://music.youtube.com/watch?v=$key"
        "album" -> "https://music.youtube.com/browse/$key"
        "artist" -> "https://music.youtube.com/channel/$key"
        "playlist" -> "https://music.youtube.com/playlist?list=$key"
        else -> null
    }

    /** The address of the cover, in about the size it will be shown at. */
    fun cover(pixels: Int): String? {
        var art = art ?: return null
        art = art.replace(sizes, "=w$pixels-h$pixels")
        if ("sndcdn.com" in art && pixels > 180) art = art.replace("-large.", "-t500x500.")
        return art
    }

    val artistPage: Tune? get() = artistId?.let { Tune("artist", "youtube", it, artist ?: "") }
    val albumPage: Tune? get() = albumId?.let { Tune("album", "youtube", it, album ?: "", art = art) }

    /** Where one of the user's own files is. */
    val file: File? get() = if (source != "file") null else if (key.startsWith("/")) File(key) else File(Paths.documents, key)

    companion object {
        private val sizes = Regex("=w\\d+-h\\d+")
        fun file(file: File): Tune {
            val home = Paths.documents.path + "/"
            return Tune("song", "file", if (file.path.startsWith(home)) file.path.removePrefix(home) else file.path, Paths.stem(file.name))
        }
    }
}

@Serializable data class Shelf(val title: String, val items: List<Tune>, val more: Tune? = null) { val id: String get() = title + (items.firstOrNull()?.id ?: "") }

@Serializable data class MusicPage(
    val title: String? = null, val artist: String? = null, val artistId: String? = null, val detail: String? = null, val art: String? = null, val about: String? = null, val radio: String? = null,
    val shelves: List<Shelf> = emptyList(),
) { val songs: List<Tune> get() = shelves.firstOrNull()?.items?.filter { it.plays }.orEmpty() }

@Serializable data class Lyrics(val lines: List<Line>, val timed: Boolean, val from: String? = null) { @Serializable data class Line(val time: Double? = null, val text: String) }

/** What a song is saved as. */
enum class SongFormat(val title: String, val about: String) {
    original("Original quality", "Exactly what the site has, untouched"),
    mp3("MP3", "320 kbps, plays on everything"),
    m4a("M4A", "AAC, best for Apple devices"),
    mp4("MP4 video", "The music video"),
}

enum class SoundQuality(val title: String, val about: String) {
    original("Original", "The best version the site has, exactly as it is."),
    quick("Fast start", "The best version that can start right away."),
    small("Data saver", "A small version for slow or expensive connections.");

    companion object {
        /** On the mobile network. Set by [Offline]. */
        var isMobile = false
        fun named(name: String?) = entries.firstOrNull { it.name == name }
        val chosen: SoundQuality get() = (if (isMobile) named(Prefs.text("mobile-quality")) else null) ?: named(Prefs.text("sound-quality")) ?: original
    }
}

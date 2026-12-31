package com.transformer.anyformat.music

import android.net.Uri
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.json
import java.io.File
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Playlists as files and as text, for other apps and other people. [ListReader] reads all of them. */
object ListWriter {
    @Suppress("EnumEntryName") enum class Kind { m3u8, json }
    @Serializable private data class TrackList(val name: String, val tracks: List<Tune>)

    /** The file is called like the playlist, because some players only show that. Not for the main thread. */
    fun file(name: String, tunes: List<Tune>, kind: Kind): File {
        val clean = name.split(bad).map { it.trim('.', ' ') }.filter { it.isNotEmpty() }.joinToString(" ")
        val title = clean.take(80).trimEnd { it.isHighSurrogate() }.ifEmpty { "Playlist" }
        return File(Paths.fresh(), title + (if (kind == Kind.json) MARK else "") + "." + kind.name).apply { writeText(if (kind == Kind.json) json(name, tunes) else m3u8(name, tunes)) }
    }
    private val bad = Regex("""[/\\:?%*|"<>\p{Cntrl}]""")
    /** By this the app knows its own playlists when they're opened with it. */
    const val MARK = " - Transformer playlist"

    fun m3u8(name: String, tunes: List<Tune>): String {
        val lines = arrayListOf("#EXTM3U", "#PLAYLIST:" + flat(name))
        for (tune in tunes) {
            lines += "#EXTINF:${if (tune.isLive) -1 else (tune.duration ?: -1.0).roundToInt()},${line(tune)}"
            // Every song needs an address, also one that has none.
            lines += tune.page ?: Uri.encode(tune.file?.name ?: line(tune), "/!$&'()*+,;=:@")
        }
        return lines.joinToString("\n") + "\n"
    }

    private val pretty = Json(json) { prettyPrint = true }
    /** Files stay on this phone, so what's in the list is their name. */
    fun json(name: String, tunes: List<Tune>): String = pretty.encodeToString(TrackList(name, tunes.map { tune -> if (tune.source == "file") ListReader.tune(tune.title, tune.artist, tune.album, tune.duration) ?: tune else tune }))

    /** Line by line, to paste into a message. */
    fun text(tunes: List<Tune>): String = tunes.joinToString("\n", transform = ::line)

    private fun line(tune: Tune) = flat(listOf(tune.artist, tune.title).filterNot { it.isNullOrEmpty() }.joinToString(" - "))
    private fun flat(text: String) = text.split(breaks).joinToString(" ")
    private val breaks = Regex("[\\n\\r\\u000B\\u000C\\u0085\\u2028\\u2029]")
}

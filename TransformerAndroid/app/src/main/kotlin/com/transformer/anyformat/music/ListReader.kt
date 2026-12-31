package com.transformer.anyformat.music

import com.transformer.anyformat.core.decodeText
import com.transformer.anyformat.core.json
import java.io.StringReader
import java.net.URLDecoder
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import javax.xml.parsers.SAXParserFactory
import kotlin.math.floor
import kotlin.math.min
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.decodeToSequence
import kotlinx.serialization.json.doubleOrNull
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

/** What was brought along from another music app: names, not songs. The songs are found afterwards. */
data class Haul(
    val lists: List<ListOfSongs> = emptyList(), val albums: List<Tune> = emptyList(), val artists: List<Tune> = emptyList(), val listens: List<Taste.Listen> = emptyList(),
    /** Addresses that were found instead of names. */
    val links: List<String> = emptyList(),
) {
    data class ListOfSongs(
        val id: String, val name: String, val tunes: List<Tune>,
        /** Goes to the liked songs instead of becoming a playlist. */
        val isLiked: Boolean = false,
        /** Ticked from the start. */
        val isWanted: Boolean = true,
        /** What to know about it before choosing. */
        val note: String? = null,
    )
    val isEmpty: Boolean get() = lists.isEmpty() && albums.isEmpty() && artists.isEmpty() && listens.isEmpty() && links.isEmpty()

    /** Two playlists can have the same name. */
    operator fun plus(list: ListOfSongs): Haul {
        var id = list.id
        while (lists.any { it.id == id }) id += "+"
        return copy(lists = lists + if (id == list.id) list else list.copy(id = id))
    }
    operator fun plus(other: Haul): Haul {
        var all = this
        for (list in other.lists) {
            if (list.tunes.isEmpty()) continue
            // Spotify cuts long histories and libraries into several files.
            val liked = if (list.isLiked) all.lists.firstOrNull { it.isLiked } else null
            all = if (liked == null) all + list else all.copy(lists = all.lists.map { if (it === liked) it.copy(tunes = it.tunes + list.tunes) else it })
        }
        return all.copy(albums = all.albums + other.albums, artists = all.artists + other.artists, listens = all.listens + other.listens, links = all.links + other.links)
    }

    /** The songs that were played most, when there's a history to tell. */
    fun favourites(name: String, count: Int = 100): ListOfSongs? {
        val plays = HashMap<String, Pair<Tune, Int>>()
        for (one in listens) if (one.share >= 0.8) { val key = Taste.song(one.tune); plays[key] = one.tune to (plays[key]?.second ?: 0) + 1 }
        val best = plays.entries.filter { it.value.second > 2 }.sortedWith(compareByDescending<Map.Entry<String, Pair<Tune, Int>>> { it.value.second }.thenBy { it.key }).take(count).map { it.value.first }
        return if (best.size < 10) null else ListOfSongs("most played $name", name, best)
    }

    companion object {
        /** Somebody else counted the plays, but only knows when the last one was. The others are spread over the weeks before. */
        fun listens(tune: Tune, plays: Int, last: Long): List<Taste.Listen> = List(min(plays, 4)) { Taste.Listen(tune, last - it * Taste.DAY * 9, 1.0, skipped = false, automatic = false) }
    }
}

/** Reads playlists out of the files that other apps and services write. Slow for big ones: not on the main thread. */
object ListReader {
    val endings = setOf("json", "csv", "tsv", "txt", "xml", "plist", "m3u", "m3u8", "xspf", "pls")

    fun read(data: ByteArray, file: String): Haul {
        val name = name(file)
        val ending = file.substringAfterLast('.', "").lowercase()
        val text = decodeText(data)
        json(text, name)?.let { return it }
        val head = text.take(2000)
        if (head.startsWith("bplist")) return Haul()
        if ("<plist" in head) return itunes(text)
        if ("<playlist" in head && "<trackList" in text) return one(name, xspf(text))
        if (text.startsWith("#EXT") || ending.startsWith("m3u")) return one(name, m3u(text))
        if (ending == "pls") return one(name, lines(rows(text).filter { it.startsWith("Title") }.joinToString("\n") { it.substringAfter('=', "") }).first)
        return table(text, name) ?: list(name, text)
    }

    /** Something that was pasted: links, or songs line by line. */
    fun pasted(text: String): Haul {
        val addresses = text.split { it.isWhitespace() || it == ',' }.filter { address.containsMatchIn(it) }
        if (addresses.isEmpty()) return table(text, "Pasted songs") ?: list("Pasted songs", text)
        return Haul(links = addresses.map { if (it.startsWith("spotify:")) "https://open.spotify.com/" + it.drop(8).replace(':', '/') else if (it.startsWith("http")) it else "https://$it" }.distinct())
    }
    private val address = Regex("""^(https?://|spotify:|[\w.-]+\.(com|link|be)/)""")
    private inline fun String.split(at: (Char) -> Boolean): List<String> {
        val parts = ArrayList<String>()
        var from = 0
        for (i in 0..length) if (i == length || at(this[i])) { if (i > from) parts += substring(from, i); from = i + 1 }
        return parts
    }

    // MARK: Small helpers

    private fun name(file: String): String {
        val last = file.substringAfterLast('/')
        val dot = last.lastIndexOf('.')
        // "Song No. 2" has no ending.
        val plain = if (dot > 0 && last.indexOf(' ', dot) < 0) last.take(dot) else last
        return plain.replace('_', ' ').trim().ifEmpty { "Imported" }
    }
    private fun isNewline(c: Char) = c in '\n'..'\r' || c == '\u0085' || c == '\u2028' || c == '\u2029'
    private fun rows(text: String): List<String> = text.split(::isNewline).map { it.trim() }.filter { it.isNotEmpty() }

    private fun one(name: String, tunes: List<Tune>) = if (tunes.isEmpty()) Haul() else Haul(listOf(Haul.ListOfSongs(name, name, tunes)))
    private fun list(name: String, text: String): Haul { val (tunes, links) = lines(text); return if (tunes.isEmpty()) Haul(links = links) else one(name, tunes) }

    fun tune(title: String?, artist: String?, album: String? = null, seconds: Double? = null, key: String? = null, kind: String = "song"): Tune? {
        val name = title?.trim()
        if (name.isNullOrEmpty()) return null
        val by = artist?.trim() ?: ""
        val own = key?.ifEmpty { null } ?: "${if (kind == "song") "" else "$kind "}$name $by".lowercase()
        return Tune(kind, "match", own, name, artist = by.ifEmpty { null }, album = album?.trim()?.ifEmpty { null }.takeIf { kind == "song" }, duration = seconds?.let { if (it > 0) floor(it + 0.5) else null })
    }

    // MARK: JSON, like Spotify's own export

    private fun text(value: JsonElement?): String? = when (value) {
        is JsonPrimitive -> if (value.isString) value.content.ifEmpty { null } else null
        is JsonObject -> text(first(value, "name", "title"))
        is JsonArray -> value.mapNotNull(::text).joinToString(", ").ifEmpty { null }
        null -> null
    }
    private fun first(row: JsonObject, vararg keys: String): JsonElement? { for (key in keys) row[key]?.let { if (it !is JsonNull) return it }; return null }
    private fun number(value: JsonElement?): Double? = (value as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull

    /** A song in a playlist that this app wrote says where it's from. It doesn't have to be found again. */
    private fun own(row: JsonObject): Tune? {
        if ((row["source"] as? JsonPrimitive)?.content !in sources || (row["id"] as? JsonPrimitive)?.isString != true || (row["kind"] as? JsonPrimitive)?.isString != true) return null
        return try { json.decodeFromJsonElement(Tune.serializer(), row).takeIf { it.plays && it.title.isNotEmpty() } } catch (_: IllegalArgumentException) { null }
    }
    private val sources = setOf("youtube", "soundcloud", "radio", "link")

    private fun tune(value: JsonElement): Tune? {
        var row = value as? JsonObject ?: return null
        (first(row, "track", "song", "item") as? JsonObject)?.let { row = it }
        own(row)?.let { return it }
        val length = number(first(row, "duration_ms", "durationMs", "duration", "length"))
        return tune(
            text(first(row, "trackName", "track_name", "master_metadata_track_name", "title", "name", "track", "song")), text(first(row, "artistName", "artist_name", "master_metadata_album_artist_name", "artists", "artist", "creator")),
            text(first(row, "albumName", "album_name", "master_metadata_album_album_name", "album")), length?.let { if (it > 10000) it / 1000 else it }, text(first(row, "trackUri", "track_uri", "spotify_track_uri", "uri")),
        )
    }

    /** Nothing when it isn't JSON. */
    @OptIn(ExperimentalSerializationApi::class)
    private fun json(text: String, name: String): Haul? {
        var haul = Haul()
        fun add(rows: List<JsonElement>?, called: String, liked: Boolean = false) {
            val tunes = rows.orEmpty().mapNotNull(::tune)
            if (tunes.isNotEmpty()) haul += Haul.ListOfSongs(called, called, tunes, isLiked = liked)
        }
        fun playlist(value: JsonElement): Boolean {
            val row = value as? JsonObject ?: return false
            val songs = first(row, "items", "tracks", "songs") ?: return false
            add(songs as? JsonArray ?: (songs as? JsonObject)?.get("items") as? JsonArray, text(first(row, "name", "title")) ?: name)
            return true
        }
        return try {
            when (text.firstOrNull { !it.isWhitespace() }) {
                '[' -> {
                    // A history can have a hundred thousand lines with twenty things in each, so it's taken line by line.
                    val listens = ArrayList<Taste.Listen>()
                    val rows = ArrayList<JsonElement>()
                    var isHistory = false
                    for (row in Json.decodeToSequence<JsonElement>(text.encodeToByteArray().inputStream(), DecodeSequenceMode.ARRAY_WRAPPED)) {
                        if (row is JsonObject && ("msPlayed" in row || "ms_played" in row)) { isHistory = true; rows.clear(); listen(row)?.let { listens += it } } else if (!isHistory) rows += row
                    }
                    if (isHistory) return Haul(listens = listens)
                    if (rows.map(::playlist).none { it }) add(rows, name)
                    haul
                }
                '{' -> {
                    val row = Json.parseToJsonElement(text) as JsonObject
                    val lists = row["playlists"] as? JsonArray
                    if (lists != null) lists.forEach { playlist(it) } else if ("name" in row || "title" in row) playlist(row) else {
                        // "YourLibrary.json"
                        add(row["tracks"] as? JsonArray ?: row["songs"] as? JsonArray, "Liked songs", liked = true)
                        fun objects(key: String) = (row[key] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
                        haul = haul.copy(albums = objects("albums").mapNotNull { tune(text(first(it, "album", "name")), text(it["artist"]), kind = "album") },
                            artists = objects("artists").mapNotNull { tune(text(it["name"]), null, kind = "artist") })
                    }
                    haul
                }
                else -> null
            }
        } catch (_: IllegalArgumentException) { null }
    }

    /** One line of a listening history. */
    private fun listen(row: JsonObject): Taste.Listen? {
        val tune = tune(row) ?: return null
        val seconds = (number(row["msPlayed"] ?: row["ms_played"]) ?: return null) / 1000
        val date = moment(row["endTime"]) ?: moment(row["ts"]) ?: return null
        val whole = text(row["reason_end"]) == "trackdone" || seconds >= 100
        // Under ten seconds somebody was only looking for something else.
        if (seconds < 10 && !whole) return null
        val left = (row["skipped"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: (seconds < 30)
        return Taste.Listen(tune, date, if (whole) 1.0 else min(0.75, seconds / 180), skipped = left && !whole, automatic = false)
    }
    /** "2024-05-01 10:22" or "2023-02-01T08:00:00Z", both in the time of Greenwich. */
    private fun moment(value: JsonElement?): Long? {
        val text = text(value) ?: return null
        return runCatching { if (text.endsWith("Z")) Instant.parse(text).toEpochMilli() else LocalDateTime.parse(text.replace(' ', 'T')).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
    }

    // MARK: iTunes library

    private fun itunes(text: String): Haul {
        val whole = plist(text) as? Map<*, *> ?: return Haul()
        val tracks = whole["Tracks"] as? Map<*, *> ?: return Haul()
        val known = HashMap<String, Tune>()
        val listens = ArrayList<Taste.Listen>()
        for ((id, value) in tracks) {
            val row = value as? Map<*, *> ?: continue
            if (row["Podcast"] == true || row["Movie"] == true || row["TV Show"] == true) continue
            val song = tune(row["Name"] as? String, row["Artist"] as? String, row["Album"] as? String, (row["Total Time"] as? Number)?.let { it.toDouble() / 1000 }) ?: continue
            known[id.toString()] = song
            val plays = (row["Play Count"] as? Number)?.toInt() ?: 0
            val last = row["Play Date UTC"] as? Instant
            if (plays > 0 && last != null) listens += Haul.listens(song, plays, last.toEpochMilli())
        }
        var haul = Haul(listens = listens)
        for (value in whole["Playlists"] as? List<*> ?: emptyList<Any>()) {
            val row = value as? Map<*, *> ?: continue
            if (row["Master"] == true || row["Distinguished Kind"] != null || row["Folder"] == true) continue
            val name = row["Name"] as? String ?: continue
            val tunes = (row["Playlist Items"] as? List<*>).orEmpty().mapNotNull { item -> known[((item as? Map<*, *>)?.get("Track ID") as? Number)?.toString()] }
            if (tunes.isNotEmpty()) haul += Haul.ListOfSongs(row["Playlist Persistent ID"] as? String ?: name, name, tunes)
        }
        return haul
    }

    /** Thirty more things are written down for every song, and there can be a hundred thousand songs. */
    private val wanted = setOf("Tracks", "Playlists", "Name", "Artist", "Album", "Total Time", "Play Count", "Play Date UTC", "Podcast", "Movie", "TV Show", "Master", "Distinguished Kind", "Folder", "Playlist Items", "Playlist Persistent ID", "Track ID")

    /** What's in an XML property list: maps, lists, texts, numbers, moments, yes and no. */
    private fun plist(text: String): Any? {
        var result: Any? = null
        parse(text, object : Listening() {
            /** Maps and lists that are still open, each with the name it will have. */
            private val open = ArrayDeque<Pair<Any, String?>>()
            private var key: String? = null
            @Suppress("UNCHECKED_CAST")
            private fun put(value: Any) {
                when (val home = open.lastOrNull()?.first) {
                    null -> result = value
                    is ArrayList<*> -> (home as ArrayList<Any>) += value
                    else -> { key?.let { if (it in wanted || it.firstOrNull()?.isDigit() == true) (home as HashMap<String, Any>)[it] = value }; key = null }
                }
            }
            override fun begin(name: String) { if (name == "dict") { open += LinkedHashMap<String, Any>() to key; key = null } else if (name == "array") { open += ArrayList<Any>() to key; key = null } }
            override fun end(name: String, said: String) {
                when (name) {
                    "dict", "array" -> { val (made, called) = open.removeLast(); key = called; put(made) }
                    "key" -> key = said
                    "string" -> put(said)
                    "integer" -> put(said.trim().toLongOrNull() ?: 0L)
                    "real" -> put(said.trim().toDoubleOrNull() ?: 0.0)
                    "true" -> put(true)
                    "false" -> put(false)
                    "date" -> runCatching { Instant.parse(said.trim()) }.getOrNull()?.let(::put) ?: run { key = null }
                    "data" -> key = null
                }
            }
        })
        return result
    }

    private fun xspf(text: String): List<Tune> {
        val found = ArrayList<Tune>()
        parse(text, object : Listening() {
            private val row = HashMap<String, String>()
            override fun begin(name: String) { if (name == "track") row.clear() }
            override fun end(name: String, said: String) {
                if (name == "track") tune(row["title"], row["creator"], row["album"], row["duration"]?.let(::seconds))?.let { found += it } else row[name] = said
            }
        })
        return found
    }

    private abstract class Listening : DefaultHandler() {
        private val said = StringBuilder()
        abstract fun begin(name: String)
        abstract fun end(name: String, said: String)
        override fun startElement(uri: String?, local: String?, name: String, attributes: Attributes?) { said.setLength(0); begin(name.substringAfter(':')) }
        override fun characters(text: CharArray, start: Int, length: Int) { said.appendRange(text, start, start + length) }
        override fun endElement(uri: String?, local: String?, name: String) { end(name.substringAfter(':'), said.toString()); said.setLength(0) }
        // The rules for the file are on Apple's server. Nobody needs them.
        override fun resolveEntity(id: String?, address: String?) = InputSource(StringReader(""))
    }
    /** A file that breaks off in the middle still gives what came before. */
    private fun parse(text: String, listener: Listening) { try { SAXParserFactory.newInstance().newSAXParser().parse(InputSource(StringReader(text)), listener) } catch (_: Exception) {} }

    // MARK: Tables

    /** Splits a table into its cells. Quotes may contain anything, even new lines. */
    fun cells(text: String, separator: Char): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var before = ' '
        fun next() { row += cell.toString(); cell.setLength(0) }
        fun end() { next(); if (row.any { it.isNotEmpty() }) rows += row; row = ArrayList() }
        for (c in text) {
            if (quoted) { if (c == '"') quoted = false else cell.append(c) }
            else if (c == '"') { if (before == '"') cell.append(c); quoted = true }  // two of them stand for one
            else if (c == separator) next()
            else if (isNewline(c)) end()
            else cell.append(c)
            before = c
        }
        end()
        return rows
    }

    private val titles = listOf("trackname", "track", "title", "songname", "song", "name", "titre", "titel", "nombre", "titolo")
    private val artists = listOf("artistnames", "artistname", "artists", "artist", "creator", "artiste", "interpret", "künstler", "artista", "albumartistnames")
    private val liked = setOf("liked", "liked songs", "favorite songs", "favourite songs")

    private fun table(text: String, name: String): Haul? {
        val head = text.takeWhile { !isNewline(it) }
        val separator = listOf('\t', ',', ';').maxBy { mark -> head.count { it == mark } }
        if (separator !in head) return null
        val rows = cells(text, separator)
        val heads = rows.firstOrNull().orEmpty().map { it.lowercase().filter(Char::isLetter) }
        fun column(names: List<String>): Int? = names.firstNotNullOfOrNull { name -> heads.indexOf(name).takeIf { it >= 0 } }
        val title = column(titles)
        val artist = column(artists)
        if (title == null || artist == null) {
            // A list copied out of iTunes in some other language: name, then artist.
            if (separator != '\t' || rows.size < 2 || rows.any { it.size < 2 }) return null
            return one(name, rows.mapNotNull { tune(it[0], it[1]) })
        }
        val album = column(listOf("albumname", "album"))
        val length = column(listOf("trackdurationms", "durationms", "duration", "time", "totaltime"))
        val playlist = column(listOf("playlistname", "playlist"))
        val key = column(listOf("trackuri", "spotifyuri", "uri"))
        val lists = LinkedHashMap<String, ArrayList<Tune>>()
        for (row in rows.drop(1)) {
            fun cell(n: Int?): String? = n?.let { row.getOrNull(it) }?.ifEmpty { null }
            val song = tune(cell(title), cell(artist), cell(album), cell(length)?.let(::seconds), cell(key)) ?: continue
            lists.getOrPut(cell(playlist) ?: name) { ArrayList() } += song
        }
        return Haul(lists.map { (name, tunes) -> Haul.ListOfSongs(name, name, tunes, isLiked = name.lowercase() in liked) })
    }

    /** "215", "215000" (milliseconds) and "3:35". */
    fun seconds(text: String): Double? = if (':' in text) text.split(':').fold(0.0) { sum, part -> sum * 60 + (part.toDoubleOrNull() ?: 0.0) } else text.toDoubleOrNull()?.let { if (it > 10000) it / 1000 else it }

    // MARK: Lines

    private fun m3u(text: String): List<Tune> {
        val found = ArrayList<Tune>()
        var seconds: Double? = null
        var called = ""
        for (line in rows(text)) {
            if (line.startsWith("#EXTINF:")) {
                seconds = line.drop(8).takeWhile { it.isDigit() }.toDoubleOrNull()
                called = line.substringAfter(',', "").trim()
            } else if (!line.startsWith("#")) {
                val plain = runCatching { URLDecoder.decode(line.replace("+", "%2B"), "UTF-8") }.getOrNull()?.takeIf { '\uFFFD' !in it } ?: line
                song(called.ifEmpty { name(plain.replace('\\', '/')) })?.let { found += it.copy(duration = seconds?.takeIf { it > 0 }) }
                seconds = null
                called = ""
            }
        }
        return found
    }

    private val number = Regex("""^\s*(\d{1,4}[.):]\s*|\d{1,3}\s+-\s+|[•*–-]\s+)""")
    /** "Artist - Title", with or without a number in front. */
    private fun song(line: String): Tune? {
        val plain = line.replaceFirst(number, "").trim()
        for (mark in listOf(" - ", " – ", " — ", "\t")) if (mark in plain) return tune(plain.substringAfter(mark), plain.substringBefore(mark))
        if (" by " in plain) return tune(plain.substringBeforeLast(" by "), plain.substringAfterLast(" by "))
        return tune(plain, null)
    }

    private fun lines(text: String): Pair<List<Tune>, List<String>> {
        val all = rows(text)
        val links = all.filter { it.startsWith("http") }
        // Prose isn't a list of songs.
        if (links.size * 2 >= all.size || all.size > 20000) return emptyList<Tune>() to links
        return all.filter { !it.startsWith("http") && it.length < 200 }.mapNotNull(::song) to links
    }
}

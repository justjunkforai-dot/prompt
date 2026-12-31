package com.transformer.anyformat.music

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.max
import kotlin.math.min

/** A kind of address that can't be played. */
internal class Unplayable(message: String) : IOException(message)

/**
 * Where a [Feed] gets its bytes from when it isn't a file. The engine calls [kind], [read], [size], [part] and [length], always on the feed's own thread.
 * While there's something left to play, it goes on trying: five times, with longer and longer pauses.
 */
abstract class Source {
    @Volatile internal var thread: Thread? = null
    @Volatile private var isStopped = false
    @Volatile private var since = 0L
    @Volatile private var isNudged = false
    /** What went wrong the last time, for good. */
    @Volatile var problem: Throwable? = null; protected set

    /** 0: a file. 1: parts by the clock. 2: no end. 3: parts without an end. */
    open fun kind() = 0
    /** From here on, how many there were. -1 at the end, -2 when it's broken. */
    fun read(at: Long, room: ByteArray, count: Int): Int = tried(-2) { get(at, room, count) }
    open fun size() = -1L
    /** Goes to the part with this second in it and tells when that begins. -1: goes on with the one behind this one, and says -1 when there's none and -2 when nobody knows its time. */
    open fun part(second: Double) = 0.0
    /** In seconds, 0 when it isn't known. */
    open fun length() = 0.0

    protected abstract fun get(at: Long, room: ByteArray, count: Int): Int
    /** Lets go of the connection. It may be called while another thread reads from it. */
    protected abstract fun close()

    protected fun <T> tried(failed: T, work: () -> T): T {
        var tries = 0
        while (true) {
            if (isStopped) return failed
            Thread.interrupted()
            isNudged = false
            since = System.nanoTime()
            try { return work().also { problem = null } } catch (e: Exception) {
                close()
                if (isStopped || isNudged) return failed
                val last = generateSequence<Throwable>(e) { it.cause }.last()
                if (++tries > PATIENCE || last is Refused || last is Changed || last is Unplayable || e is DataSourceException) { problem = e; return failed }
                try { Thread.sleep(min(tries - 1, 5) * 1000L) } catch (_: InterruptedException) { if (isStopped || isNudged) return failed }
            } finally { since = 0 }
        }
    }
    /** Whatever is waited for isn't wanted any more. Only a wait that takes long is broken off, because the connection is lost with it. */
    internal fun nudge() { val since = since; if (since != 0L && System.nanoTime() - since > 80_000_000) { isNudged = true; leave() } }
    internal fun stop() { isStopped = true; leave() }
    private fun leave() { thread?.interrupt(); Thread.startVirtualThread { runCatching { close() } } }
    internal fun finish() { thread = null; runCatching { close() } }

    companion object { private const val PATIENCE = 5 }
}

/** A song that's read through [Stream]. */
internal class StreamSource(private val from: DataSource.Factory, address: String) : Source() {
    private val address = Uri.parse(address)
    @Volatile private var open: DataSource? = null
    private var place = -1L
    private var total = -1L

    private fun open(at: Long) {
        close()
        val new = from.createDataSource()
        open = new
        val left = new.open(DataSpec(address, at))
        place = at
        if (left != C.LENGTH_UNSET.toLong()) total = at + left
    }
    override fun size(): Long { if (total < 0) tried(Unit) { open(0) }; return total }
    override fun get(at: Long, room: ByteArray, count: Int): Int {
        if (total in 0..at) return -1
        if (open == null || at < place || at - place > 128 * 1024) try { open(at) } catch (e: DataSourceException) { if (e.reason == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE) return -1; throw e }
        val source = open ?: throw IOException("It was closed.")
        while (place < at) { val skipped = source.read(room, 0, min(room.size.toLong(), at - place).toInt()); if (skipped < 0) return -1; place += skipped }
        val got = source.read(room, 0, count)
        if (got > 0) place += got
        return got
    }
    override fun close() { val old = open; open = null; old?.close() }
}

/** One answer from a site, after all the detours. */
internal class Answer(val connection: HttpURLConnection) : AutoCloseable {
    val stream: InputStream = connection.inputStream
    val address: URL get() = connection.url
    fun header(name: String): String? = connection.getHeaderField(name)
    val type: String get() = connection.contentType.orEmpty().substringBefore(';').trim().lowercase()
    override fun close() = connection.disconnect()

    companion object {
        fun of(address: String, headers: Map<String, String>, more: Map<String, String> = emptyMap()): Answer {
            var next = URL(address)  // not a URI: that's strict, and many addresses aren't
            repeat(8) {
                val c = next.openConnection() as? HttpURLConnection ?: throw Unplayable("This isn't an address on the internet.")
                c.connectTimeout = 10_000
                c.readTimeout = 12_000
                c.instanceFollowRedirects = false  // Java doesn't follow from http to https
                (headers + more).forEach { (name, value) -> c.setRequestProperty(name, value) }
                val code = c.responseCode
                when {
                    code in 300..399 -> { val to = c.getHeaderField("Location"); c.disconnect(); next = URL(next, to ?: throw Refused(code)) }
                    code !in 200..299 -> { c.disconnect(); throw if (code >= 500 || code == 429) IOException("The site is busy ($code).") else Refused(code) }
                    else -> return Answer(c)
                }
            }
            throw IOException("The address leads in circles.")
        }
    }
}

/** A radio station. It never ends, and it tells what it plays between the sounds. */
internal class RadioSource(private val address: String, private val headers: Map<String, String>, private val onAir: (String) -> Unit) : Source() {
    @Volatile private var open: Answer? = null
    private var every = 0
    private var left = 0
    private var title: String? = null

    override fun kind() = 2
    override fun get(at: Long, room: ByteArray, count: Int): Int {
        val stream = (open ?: connect().also { open = it }).stream
        if (every > 0 && left == 0) { listen(stream); left = every }
        val got = stream.read(room, 0, if (every > 0) min(count, left) else count)
        if (got < 0) throw EOFException("The station went off.")
        left -= got
        return got
    }
    /** Some addresses only lead to a list with the real one in it. */
    private fun connect(): Answer {
        var to = address
        repeat(3) {
            val answer = Answer.of(to, headers, mapOf("Icy-MetaData" to "1", "Accept-Encoding" to "identity"))
            val isList = "mpegurl" in answer.type || "scpls" in answer.type || answer.type == "text/plain"
            if (!isList) { every = answer.header("icy-metaint")?.toIntOrNull() ?: 0; left = every; return answer }
            val text = answer.use { String(it.stream.readNBytes(1 shl 16), Charsets.UTF_8) }
            to = text.lineSequence().map { it.trim().replace(Regex("^File\\d+=", RegexOption.IGNORE_CASE), "") }.firstOrNull { it.startsWith("http://") || it.startsWith("https://") } ?: throw Unplayable("There's no station at this address.")
        }
        throw Unplayable("There's no station at this address.")
    }
    private fun listen(stream: InputStream) {
        val size = stream.read() * 16
        if (size < 0) throw EOFException("The station went off.")
        if (size == 0) return
        val all = stream.readNBytes(size)
        // Older stations don't write UTF-8.
        val text = runCatching { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(all)).toString() }.getOrElse { String(all, Charsets.ISO_8859_1) }.trimEnd('\u0000')
        val new = text.substringAfter("StreamTitle='", "").substringBefore("';").trim()
        if ("StreamTitle=" in text && new != title) { title = new; onAir(new) }
    }
    override fun close() { val old = open; open = null; old?.close() }
}

/** A stream that comes as a list of short files (HLS), live or not. The same list serves the sound and the picture, which can lie apart from each other. */
internal class Hls(private val address: String, private val headers: Map<String, String>) {
    class Part(val address: String, val seconds: Double, val from: Long, val size: Long, val key: Key?, val map: Head?, val breaks: Boolean, val number: Long)
    class Key(val address: String, val iv: ByteArray?)
    data class Head(val address: String, val from: Long, val size: Long)
    class Playlist(val parts: List<Part>, val target: Double, val isOver: Boolean)
    private class Way(val address: String, val speed: Long, val height: Int, val codecs: String, val sounds: String?)

    private val lock = Any()
    private var master: Pair<String, String>? = null
    private val keys = HashMap<String, ByteArray>()
    /** The last ones, because sound and picture often lie in the same file. */
    private val kept = LinkedHashMap<String, ByteArray>()

    private fun load(address: String): Pair<String, String> = Answer.of(address, headers).use { val text = String(it.stream.readAllBytes(), Charsets.UTF_8); it.address.toString() to text }
    private fun whole(from: String, to: String) = URL(URL(from), to).toString()

    /** Where the list for the sound or the picture is. */
    fun list(picture: Boolean, shows: Boolean): String {
        val (from, text) = synchronized(lock) { master ?: load(address).also { master = it } }
        if (!text.trimStart('\uFEFF', ' ', '\n', '\r').startsWith("#EXTM3U")) throw Unplayable("This isn't a list of sounds.")
        if ("#EXT-X-STREAM-INF" !in text) return from
        val lines = text.lines()
        val ways = lines.mapIndexedNotNull { n, line ->
            if (!line.startsWith("#EXT-X-STREAM-INF:")) return@mapIndexedNotNull null
            val about = words(line.substringAfter(':'))
            val to = lines.drop(n + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: return@mapIndexedNotNull null
            Way(whole(from, to.trim()), about["BANDWIDTH"]?.toLongOrNull() ?: 0, about["RESOLUTION"]?.substringAfter('x')?.toIntOrNull() ?: 0, about["CODECS"].orEmpty(), about["AUDIO"])
        }
        if (ways.isEmpty()) throw Unplayable("There's nothing in this list.")
        val isBig = { way: Way -> way.height > 0 || listOf("avc", "hvc", "hev", "vp0", "av01").any { it in way.codecs } }
        // As sharp as most screens are. What only sounds doesn't need the picture's bytes.
        val seen = ways.filter { isBig(it) && it.height <= 1080 }.maxByOrNull { it.height * 100_000_000L + it.speed } ?: ways.minBy { it.speed }
        if (picture) return seen.address
        val heard = if (shows) seen else ways.filter { !isBig(it) }.maxByOrNull { it.speed } ?: ways.filter { it.speed >= 300_000 }.minByOrNull { it.speed } ?: ways.maxBy { it.speed }
        val sounds = lines.filter { it.startsWith("#EXT-X-MEDIA:") }.map { words(it.substringAfter(':')) }.filter { it["TYPE"] == "AUDIO" && it["URI"] != null && (heard.sounds == null || it["GROUP-ID"] == heard.sounds) }
        return (sounds.firstOrNull { it["DEFAULT"] == "YES" } ?: sounds.firstOrNull())?.let { whole(from, it["URI"]!!) } ?: heard.address
    }

    fun read(address: String): Playlist {
        val (from, text) = load(address)
        val parts = ArrayList<Part>()
        var number = 0L; var target = 6.0; var seconds = 0.0; var key: Key? = null; var map: Head? = null; var breaks = false; var isOver = false
        var size = -1L; var start = -1L; var end = 0L; var before: String? = null
        for (line in text.lineSequence().map { it.trim() }) when {
            line.startsWith("#EXTINF:") -> seconds = line.substringAfter(':').substringBefore(',').toDoubleOrNull() ?: 0.0
            line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> number = line.substringAfter(':').toLongOrNull() ?: 0
            line.startsWith("#EXT-X-TARGETDURATION:") -> target = line.substringAfter(':').toDoubleOrNull() ?: target
            line.startsWith("#EXT-X-BYTERANGE:") -> { size = line.substringAfter(':').substringBefore('@').toLongOrNull() ?: -1; start = line.substringAfter('@', "").toLongOrNull() ?: -1 }
            line.startsWith("#EXT-X-KEY:") -> { val w = words(line.substringAfter(':')); key = when (w["METHOD"]) { null, "NONE" -> null; "AES-128" -> Key(whole(from, w["URI"].orEmpty()), w["IV"]?.removePrefix("0x")?.removePrefix("0X")?.let(::bytes)); else -> throw Unplayable("This is locked.") } }
            line.startsWith("#EXT-X-MAP:") -> { val w = words(line.substringAfter(':')); val range = w["BYTERANGE"]; map = Head(whole(from, w["URI"].orEmpty()), range?.substringAfter('@', "0")?.toLongOrNull() ?: 0, range?.substringBefore('@')?.toLongOrNull() ?: -1) }
            line == "#EXT-X-DISCONTINUITY" -> breaks = true
            line == "#EXT-X-ENDLIST" -> isOver = true
            line.isNotEmpty() && !line.startsWith("#") -> {
                val to = whole(from, line)
                // Without a place, it goes on behind the last one.
                val at = if (size < 0) 0 else if (start >= 0) start else if (before == to) end else 0
                parts += Part(to, seconds, at, size, key, map, breaks, number++)
                before = to; end = at + max(size, 0); size = -1; start = -1; breaks = false
            }
        }
        return Playlist(parts, target, isOver)
    }

    fun part(part: Part): ByteArray = synchronized(kept) {
        val name = "${part.address}@${part.from}"
        kept.remove(name)?.let { kept[name] = it; return it }
        var all = bytes(part.address, part.from, part.size)
        if (part.key != null) {
            val key = keys.getOrPut(part.key.address) { bytes(part.key.address, 0, -1) }
            val iv = part.key.iv ?: ByteArray(16).also { for (i in 0 until 8) it[15 - i] = (part.number shr (8 * i)).toByte() }
            all = Cipher.getInstance("AES/CBC/PKCS5Padding").apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv)) }.doFinal(all)
        }
        kept[name] = all
        while (kept.size > 1 && kept.values.sumOf { it.size.toLong() } > 48L shl 20 || kept.size > 6) kept.remove(kept.keys.first())
        return all
    }
    fun map(map: Head): ByteArray = synchronized(kept) { keys.getOrPut("${map.address}@${map.from}") { bytes(map.address, map.from, map.size) } }
    private fun bytes(address: String, from: Long, size: Long): ByteArray = Answer.of(address, headers, if (size < 0) emptyMap() else mapOf("Range" to "bytes=$from-${from + size - 1}")).use { answer ->
        val all = if (size < 0) answer.stream.readAllBytes() else { if (answer.connection.responseCode == 200) answer.stream.skipNBytes(from); answer.stream.readNBytes(size.toInt()) }
        val promised = if (size < 0) answer.header("Content-Length")?.toLongOrNull() ?: -1 else size
        if (promised >= 0 && all.size < promised && answer.header("Content-Encoding") == null) throw EOFException("The connection was cut off.")
        all
    }

    companion object {
        /** NAME=value,OTHER="another, one" */
        fun words(line: String): Map<String, String> = Regex("([A-Z0-9-]+)=(\"[^\"]*\"|[^,]*)").findAll(line).associate { it.groupValues[1] to it.groupValues[2].trim('"') }
        private fun bytes(hex: String) = hex.padStart(32, '0').chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }
}

/** Reads the parts of a stream one after the other. */
internal class HlsSource(private val hls: Hls, private val picture: Boolean, private val shows: Boolean) : Source() {
    private lateinit var address: String
    private var list = Hls.Playlist(emptyList(), 6.0, false)
    private var kind = 1
    /** The next one, by its place in the list. */
    private var next = 0
    private var number = 0L
    private var now: ByteArray? = null
    private var used = 0
    private var map: Hls.Head? = null
    /** Behind this one, time begins anew: it's a file of its own. */
    private var isBreak = false
    private var begins = true
    private var asked = 0L

    override fun kind(): Int = tried(-1) {
        address = hls.list(picture, shows)
        load()
        if (list.parts.isEmpty()) throw Unplayable("There's nothing in this list.")
        kind = if (list.isOver) 1 else 3
        if (kind == 3) {
            // A little behind what's happening right now, so that it doesn't get stuck.
            var left = list.target * 3
            next = list.parts.size
            while (next > 0 && left > 0) left -= list.parts[--next].seconds
        }
        kind
    }
    private fun load() { list = hls.read(address); asked = System.nanoTime() }
    override fun length() = if (kind == 1) list.parts.sumOf { it.seconds } else 0.0
    override fun part(second: Double): Double {
        if (second < 0) {
            if (!isBreak) return -1.0
            isBreak = false; begins = true
            return if (kind == 1) list.parts.take(next).sumOf { it.seconds } else -2.0
        }
        var at = 0.0
        next = 0
        while (next < list.parts.size - 1 && at + list.parts[next].seconds <= second) at += list.parts[next++].seconds
        now = null; map = null; isBreak = false; begins = true
        return at
    }
    override fun get(at: Long, room: ByteArray, count: Int): Int {
        while (true) {
            if (isBreak) return -1
            now?.let { if (used < it.size) { val n = min(count, it.size - used); it.copyInto(room, 0, used, used + n); used += n; return n } }
            now = null
            val part = list.parts.getOrNull(next)
            if (part == null) {
                if (list.isOver) return -1
                more()
                continue
            }
            if (!begins && (part.breaks || part.map != map)) { isBreak = true; return -1 }
            val bytes = hls.part(part)
            if (part.map != null && begins) { now = hls.map(part.map) + bytes } else now = bytes
            map = part.map
            begins = false
            used = 0
            number = part.number + 1
            next++
        }
    }
    /** A live one gets longer while it's played. */
    private fun more() {
        val pause = (list.target * 500).toLong() - (System.nanoTime() - asked) / 1_000_000
        if (pause > 0) Thread.sleep(pause)
        load()
        next = list.parts.indexOfFirst { it.number >= number }.let { if (it >= 0) it else list.parts.size }
        // What was next is gone already: that's another place.
        if (next < list.parts.size && list.parts[next].number > number) { isBreak = true; now = null; map = null }
    }
    override fun close() {}
}

/** What's needed to play an address: the sound, and the picture when that comes apart from it. */
internal class Supply(val sound: Feed, /** Where the picture is, if there's one. The same one when both come together. */ val look: Feed?) {
    fun end() { sound.end(); if (look !== sound) look?.end() }
    fun moved() { sound.moved(); if (look !== sound) look?.moved() }
    val problem: Throwable? get() = sound.problem ?: look?.problem
    val length: Double get() = max(sound.length, look?.length ?: 0.0)

    companion object {
        fun file(file: java.io.File, shows: Boolean, at: Double = 0.0) = Feed(file, shows, at).let { Supply(it, if (shows) it else null) }
        /** Sites send sharp pictures and sound apart from each other. */
        fun net(address: String, sound: String?, headers: Map<String, String>, stream: Stream?, isLive: Boolean, shows: Boolean, at: Double, onAir: (String) -> Unit): Supply {
            if (sound != null) return Supply(Feed(source(sound, headers, stream, isLive, false, onAir), false, at), if (shows) Feed(source(address, headers, null, isLive, true, onAir), true, at) else null)
            if (isList(address)) {
                val hls = Hls(address, headers)
                return Supply(Feed(HlsSource(hls, false, shows), false, at), if (shows) Feed(HlsSource(hls, true, true), true, at) else null)
            }
            return Feed(source(address, headers, stream, isLive, shows, onAir), shows, at).let { Supply(it, if (shows) it else null) }
        }
        private fun path(address: String) = address.substringBefore('?').lowercase()
        private fun isList(address: String) = path(address).let { ".m3u8" in it || "/hls_" in it || "/manifest/hls" in it }
        private fun source(address: String, headers: Map<String, String>, stream: Stream?, isLive: Boolean, picture: Boolean, onAir: (String) -> Unit): Source = when {
            isList(address) -> HlsSource(Hls(address, headers), picture, picture)
            path(address).endsWith(".mpd") || "/manifest/dash" in path(address) -> object : Source() { override fun kind(): Int { problem = Unplayable("DASH"); return -1 }; override fun get(at: Long, room: ByteArray, count: Int) = -2; override fun close() {} }
            isLive -> RadioSource(address, headers, onAir)
            else -> StreamSource((stream ?: Stream.of(address, headers)).factory(), address)
        }
    }
}

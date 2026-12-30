package com.transformer.anyformat.music

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import com.transformer.anyformat.core.App
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/** The server said no. */
class Refused(val code: Int) : IOException("The site answered with an error ($code).")
/** There's another song, or another version of it, at the address now. */
class Changed : IOException("The song has changed.")

/**
 * A song that comes from the internet while it plays.
 *
 * It's asked for in pieces, because YouTube lets long answers only trickle. Every piece is written down as well, wherever in the song it belongs: what's here
 * once isn't asked for again, and a song that's here from beginning to end is a plain file the next time.
 *
 * Read on the player's loading threads.
 */
class Stream private constructor(
    address: String, headers: Map<String, String>?,
    /** Where it's kept. Nothing is written down without one. */
    private val folder: File?,
    /** Gets a new address for the same song, when this one has run out. */
    private var renew: (suspend () -> Music.Ready?)?,
) {
    @Volatile private var address = address
    @Volatile private var headers = headers.orEmpty()
    /** Where the last answer came from, after all the detours. */
    @Volatile private var landed: String? = null
    @Volatile var type: String? = null; private set
    /** In bytes, -1 while it isn't known. */
    @Volatile var total = -1L; private set
    /** The whole song. */
    @Volatile var file: File? = null; private set
    /** Told once, on a loading thread, when all of it is here. */
    @Volatile var whenWhole: ((File) -> Unit)? = null

    private val here = Spans()
    private var keeps = folder != null
    private var isFilling = false
    private var renewals = 0
    private val draft get() = File(folder, "stream.part")

    init { folder?.let { File(it, "stream.part").delete() } }
    private fun forget() { synchronized(here) { here.clear() }; if (folder != null) draft.delete() }

    /** How much of it is here, 0…1. */
    val share: Float get() = if (file != null) 1f else if (total <= 0) 0f else synchronized(here) { here.sum }.toFloat() / total

    fun factory() = DataSource.Factory { Reader() }

    /** Gets what's still missing, for example what was jumped over. */
    fun fill() {
        if (folder == null || file != null || total <= 0 || !keeps) return
        synchronized(here) { if (isFilling) return; isFilling = true }
        App.scope.launch(Dispatchers.IO) {
            try {
                val room = ByteArray(32 * 1024)
                while (file == null && keeps) {
                    val (start, end) = synchronized(here) { here.gap(total) } ?: break
                    val reader = Reader()
                    try { reader.open(DataSpec(Uri.parse(address), start, end - start)); while (reader.read(room, 0, room.size) != C.RESULT_END_OF_INPUT) Unit } finally { reader.close() }
                }
            } catch (_: IOException) {} finally { synchronized(here) { isFilling = false } }
        }
    }

    // MARK: Keeping

    private fun keep(at: Long, data: ByteArray, offset: Int, count: Int, into: () -> RandomAccessFile) {
        if (!keeps) return
        try {
            into().apply { seek(at); write(data, offset, count) }
            synchronized(here) { here.add(at, at + count) }
        } catch (_: IOException) { keeps = false }  // no room: it still plays
    }
    /** All of it is here: from now on it's a file like any other. */
    private fun check() {
        val folder = folder ?: return
        val done = synchronized(here) {
            if (file != null || total <= 0 || !here.has(0, total) || draft.length() != total) return
            val target = File(folder, "song." + kind(draft, type))
            target.delete()
            if (!draft.renameTo(target)) { keeps = false; return }
            file = target
            target
        }
        whenWhole?.invoke(done)
    }

    /** One reader at a time asks the site; when several read the same song, each has its own connection. */
    private inner class Reader : BaseDataSource(true) {
        private var spec: DataSpec? = null
        private var place = 0L
        /** Where whoever reads wants to stop, -1 for the end of the song. */
        private var stop = -1L
        private var disk: RandomAccessFile? = null
        private var connection: HttpURLConnection? = null
        private var stream: InputStream? = null
        /** Where the open answer has got to, and where it ends. */
        private var at = -1L
        private var end = -1L
        private var isOpen = false

        override fun getUri(): Uri? = spec?.uri
        override fun getResponseHeaders(): Map<String, List<String>> = type?.let { mapOf("Content-Type" to listOf(it)) } ?: emptyMap()

        override fun open(spec: DataSpec): Long {
            this.spec = spec
            place = spec.position
            stop = if (spec.length == C.LENGTH_UNSET.toLong()) -1 else spec.position + spec.length
            transferInitializing(spec)
            // The folder can be cleared at any time.
            if (file?.isFile == false) { file = null; synchronized(here) { here.clear() } } else if (file == null && folder != null && !draft.exists()) synchronized(here) { here.clear() }
            if (total < 0) connect()
            if (total in 0 until place) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
            isOpen = true
            transferStarted(spec)
            return if (stop >= 0) stop - place else if (total >= 0) total - place else C.LENGTH_UNSET.toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            var tries = 0
            while (true) {
                val last = if (stop >= 0) stop else total
                if (last in 0..place) { if (last == total) finished(); return C.RESULT_END_OF_INPUT }
                val most = if (last >= 0) min(length.toLong(), last - place).toInt() else length
                // From the phone, if this part is here already.
                val kept = if (file != null) Long.MAX_VALUE else synchronized(here) { here.end(place) }
                if (kept > place) {
                    drop()
                    val count = stored()?.run { seek(place); read(buffer, offset, min(most.toLong(), kept - place).toInt()) } ?: -1
                    if (count > 0) return moved(count)
                    synchronized(here) { here.clear() }  // somebody cleared it away
                    file = null
                }
                try {
                    if (stream == null || at != place) connect()
                    val count = stream!!.read(buffer, offset, if (end >= 0) min(most.toLong(), end - at).toInt() else most)
                    if (count < 0) {
                        drop()
                        // Without a length, this is the end of the song.
                        if (end < 0 && total < 0) { total = place; check(); return C.RESULT_END_OF_INPUT }
                        throw EOFException("The connection was cut off.")
                    }
                    keep(place, buffer, offset, count) { stored(true)!! }
                    at += count
                    if (at == end) finishPiece()
                    if (total >= 0) check()
                    return moved(count)
                } catch (e: InterruptedIOException) { if (Thread.currentThread().isInterrupted) throw e else again(e, tries++) } catch (e: IOException) { again(e, tries++) }
            }
        }
        private fun moved(count: Int): Int { place += count; bytesTransferred(count); return count }

        /** A short pause and another try. When that doesn't help either, the player's own patience decides. */
        private fun again(problem: IOException, tries: Int) {
            drop()
            if (tries >= PAUSES.size || problem is Refused || problem is Changed || problem is DataSourceException) throw problem
            try { Thread.sleep(PAUSES[tries]) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); throw InterruptedIOException() }
        }

        /** Asks for the next piece, from [place] to where the next part is that's already here. */
        private fun connect() {
            drop()
            var last = place + PIECE
            if (stop >= 0) last = min(last, stop)
            if (total >= 0) last = min(last, total)
            last = min(last, synchronized(here) { here.next(place) })
            var isNew = false
            while (true) {
                val found = ask(landed ?: address, "bytes=$place-${last - 1}")
                val code = found.responseCode
                if (code == 206 || code == 200) { take(found, code, last); return }
                val range = found.getHeaderField("Content-Range")
                found.disconnect()
                if (code == 416) {
                    range?.substringAfter('/')?.toLongOrNull()?.let { total = it }
                    if (total in 0..place) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
                }
                if (landed != null) { landed = null; continue }
                // Addresses run out after some hours, or when the phone changes networks.
                if (code != 401 && code != 403 && code != 404 && code != 410 || isNew || !renewed()) throw if (code >= 500 || code == 429) IOException("The site is busy ($code).") else Refused(code)
                isNew = true
            }
        }
        private fun take(found: HttpURLConnection, code: Int, last: Long) {
            val length = found.getHeaderField("Content-Length")?.toLongOrNull() ?: -1
            val whole = if (code == 206) found.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: -1 else length
            if (total >= 0 && whole >= 0 && whole != total) {
                // The new address leads to another version. Its pieces don't go with the ones that are here, unless this is the first.
                forget()
                total = whole
                if (place > 0) { found.disconnect(); throw Changed() }
            }
            if (whole >= 0) total = whole
            type = found.contentType?.substringBefore(';') ?: type
            connection = found
            val stream = found.inputStream
            this.stream = stream
            if (code == 200) {
                // It can only be had from the start. What comes before is let through, and kept.
                at = 0
                end = whole
                val room = ByteArray(32 * 1024)
                while (at < place) {
                    val count = stream.read(room, 0, min(room.size.toLong(), place - at).toInt())
                    if (count < 0) throw EOFException("The connection was cut off.")
                    keep(at, room, 0, count) { stored(true)!! }
                    at += count
                }
            } else {
                at = place
                end = found.getHeaderField("Content-Range")?.substringAfter('-')?.substringBefore('/')?.toLongOrNull()?.plus(1) ?: if (length >= 0) place + length else last
            }
        }
        private fun ask(from: String, range: String): HttpURLConnection {
            var next = URL(from)
            repeat(6) {
                val connection = next.openConnection() as HttpURLConnection
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                connection.instanceFollowRedirects = false  // Java doesn't follow from http to https
                headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
                connection.setRequestProperty("Accept-Encoding", "identity")
                connection.setRequestProperty("Range", range)
                val to = if (connection.responseCode in 300..399) connection.getHeaderField("Location") else null
                if (to == null) { if (it > 0) landed = next.toString(); return connection }
                connection.disconnect()
                next = URL(next, to)
            }
            throw IOException("The address leads in circles.")
        }
        private fun renewed(): Boolean {
            val renew = renew ?: return false
            synchronized(here) { if (renewals >= 3) return false; renewals++ }
            val ready = try { runBlocking { renew() } } catch (_: InterruptedException) { Thread.currentThread().interrupt(); throw InterruptedIOException() } catch (_: CancellationException) { null } catch (_: Exception) { null }
            address = ready?.url ?: return false
            headers = ready.headers.orEmpty()
            landed = null
            return true
        }

        private fun stored(writes: Boolean = false): RandomAccessFile? {
            disk?.let { return it }
            val whole = file
            return try {
                if (whole != null && !writes) RandomAccessFile(whole, "r") else { folder!!.mkdirs(); RandomAccessFile(draft, "rw") }
            } catch (e: IOException) { if (writes) throw e else null }.also { disk = it }
        }

        /** The whole piece was read, so the connection can be used for the next one. */
        private fun finishPiece() { runCatching { stream?.close() }; stream = null; connection = null }
        private fun drop() { if (stream != null) runCatching { connection?.disconnect() }; stream = null; connection = null }
        private fun finished() { if (file == null && folder != null && !isFilling && spec?.length == C.LENGTH_UNSET.toLong() && !SoundQuality.isMobile) fill() }

        override fun close() {
            drop()
            runCatching { disk?.close() }
            disk = null
            if (isOpen) { isOpen = false; transferEnded() }
        }
    }

    companion object {
        /** YouTube slows down anything longer. */
        const val PIECE = 10L shl 20
        private val PAUSES = longArrayOf(200, 800)
        private val known = LinkedHashMap<String, Stream>()

        /** The one that's writing into this folder already, now with a new address, or a new one. */
        @Synchronized fun of(address: String, headers: Map<String, String>?, folder: File? = null, renew: (suspend () -> Music.Ready?)? = null): Stream {
            val old = folder?.let { known.remove(it.path) }
            val stream = old?.also { it.address = address; it.headers = headers.orEmpty(); it.landed = null; it.renew = renew; it.renewals = 0 } ?: Stream(address, headers, folder, renew)
            if (folder != null) { known[folder.path] = stream; if (known.size > 6) known.remove(known.keys.first()) }
            return stream
        }

        /** What the file is, by its first bytes. Sites aren't always right about it. */
        fun kind(file: File, type: String?): String {
            val head = ByteArray(12)
            runCatching { file.inputStream().use { it.read(head) } }
            val text = String(head, Charsets.ISO_8859_1)
            return when {
                head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() -> "webm"
                text.startsWith("ftyp", 4) -> "m4a"
                text.startsWith("OggS") -> "ogg"
                text.startsWith("fLaC") -> "flac"
                text.startsWith("RIFF") -> "wav"
                text.startsWith("ID3") -> "mp3"
                head[0] == 0xFF.toByte() && head[1].toInt() and 0xF6 == 0xF0 -> "aac"
                head[0] == 0xFF.toByte() && head[1].toInt() and 0xE0 == 0xE0 -> "mp3"
                else -> when (type) { "audio/webm", "video/webm" -> "webm"; "audio/mp4", "video/mp4" -> "m4a"; "audio/ogg" -> "ogg"; "audio/aac" -> "aac"; "audio/flac" -> "flac"; else -> "mp3" }
            }
        }
    }
}

/** Which bytes are here: stretches that don't touch, in order. Not safe on its own when several threads use it. */
class Spans {
    private val starts = ArrayList<Long>()
    private val ends = ArrayList<Long>()
    val sum: Long get() { var all = 0L; for (i in starts.indices) all += ends[i] - starts[i]; return all }
    fun clear() { starts.clear(); ends.clear() }

    fun add(from: Long, to: Long) {
        if (to <= from) return
        var start = from
        var end = to
        var i = 0
        while (i < starts.size && ends[i] < start) i++
        while (i < starts.size && starts[i] <= end) { start = min(start, starts[i]); end = maxOf(end, ends[i]); starts.removeAt(i); ends.removeAt(i) }
        starts.add(i, start)
        ends.add(i, end)
    }
    /** Where the stretch ends that [place] is in, or -1. */
    fun end(place: Long): Long { for (i in starts.indices) if (place >= starts[i] && place < ends[i]) return ends[i]; return -1 }
    /** Where the next stretch begins. */
    fun next(place: Long): Long = starts.firstOrNull { it > place } ?: Long.MAX_VALUE
    fun has(from: Long, to: Long) = end(from) >= to
    /** The first stretch that's missing. */
    fun gap(total: Long): Pair<Long, Long>? { val start = maxOf(0, end(0)); return if (start >= total) null else start to min(total, next(start)) }
}

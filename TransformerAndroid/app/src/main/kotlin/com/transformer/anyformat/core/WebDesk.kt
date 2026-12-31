package com.transformer.anyformat.core

import java.io.BufferedInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/** A small web server, for the user's own computer in the same Wi-Fi: it lists the app's folders, sends files and takes new ones.
 *  Nobody gets to see anything without the code. Each answer closes its connection, which keeps this simple and costs nothing over such a short way. */
class WebDesk(private val root: File, val code: String = String.format(Locale.ROOT, "%06d", SecureRandom().nextInt(1_000_000)), private val tell: (Event) -> Unit) {
    sealed interface Event {
        data class Ready(val port: Int) : Event
        data class Failed(val text: String) : Event
        /** Somebody entered the right code. */
        data object Joined : Event
        /** How many wrong codes are still allowed. None: it has closed for good. */
        data class WrongCode(val left: Int) : Event
        data class Moving(val move: Move) : Event
        data class Moved(val id: String) : Event
        /** A new file is in the app. */
        data class Arrived(val file: File) : Event
    }
    /** A file on its way. [part] goes from 0 to 1. */
    data class Move(val id: String, val name: String, val isComing: Boolean, val part: Double = 0.0)

    /** Changed by tests, which are in a hurry. */
    var secondsPerMistake = 1.0
    private var listener: ServerSocket? = null
    private val visits = HashSet<Visit>()
    /** What browsers that know the code show from then on. */
    private val passes = HashSet<String>()
    private var mistakes = 0
    /** Files on their way in. On the same disk as their place, so that the last step is only a new name, and hidden like the trash. */
    private val arriving = File(root, ".arriving")

    /** Listens at this address only: the one the phone has in the Wi-Fi. Nobody gets here over mobile data. Takes the first of the ports that's free; they're short to type. */
    @Synchronized fun open(host: InetAddress, ports: List<Int> = listOf(8080, 8081, 8090, 0)) {
        if (listener != null || mistakes >= PATIENCE) return
        for (port in ports) {
            val new = ServerSocket()
            try { new.reuseAddress = true; new.bind(InetSocketAddress(host, port), 20) } catch (_: IOException) { runCatching { new.close() }; continue }
            listener = new
            thread(name = "web-desk", isDaemon = true) { listen(new) }
            return tell(Event.Ready(new.localPort))
        }
        tell(Event.Failed("The connection couldn't be opened. Try again in a moment."))
    }
    fun close() {
        val all = synchronized(this) { listener?.let { runCatching { it.close() } }; listener = null; visits.toList() }
        all.forEach { it.drop() }
    }

    private fun listen(at: ServerSocket) {
        if (synchronized(this) { visits.isEmpty() }) arriving.deleteRecursively()
        at.soTimeout = 5000
        while (!at.isClosed) {
            val way = try { at.accept() } catch (_: SocketTimeoutException) { null } catch (_: IOException) { break }
            // When nothing moves for a minute, nobody's there any more.
            synchronized(this) { visits.filter { it.isStill } }.forEach { it.drop() }
            if (way == null) continue
            val visit = Visit(way)
            val isWelcome = synchronized(this) { listener === at && visits.size < 40 && visits.add(visit) }
            if (isWelcome) thread(name = "web-desk-visit", isDaemon = true) { visit.run() } else runCatching { way.close() }
        }
    }

    // MARK: What's asked for

    /** The first part of a request, up to the empty line. [path] is still in the browser's spelling. */
    class Request private constructor(val method: String, val path: String, val fields: Map<String, String>) {
        /** "/file/My%20Music/a.mp3" is ["file", "My Music", "a.mp3"]. Nothing when something in it makes no sense. */
        val parts: List<String>? get() = path.split('/').filter { it.isNotEmpty() }.map { plain(it) ?: return null }
        val length: Long? get() = fields["content-length"]?.toLongOrNull()
        val pass: String? get() = fields["cookie"]?.split(';')?.map { it.trim() }?.firstOrNull { it.startsWith("desk=") }?.drop(5)

        companion object {
            fun of(head: ByteArray): Request? {
                val lines = strict(head)?.split("\r\n") ?: String(head, Charsets.ISO_8859_1).split("\r\n")
                val first = lines[0].split(' ').filter { it.isNotEmpty() }
                if (first.size != 3 || !first[2].startsWith("HTTP/1.") || !first[1].startsWith("/")) return null
                val fields = HashMap<String, String>()
                for (line in lines.drop(1)) { val colon = line.indexOf(':'); if (colon >= 0) fields[line.take(colon).lowercase()] = line.drop(colon + 1).trim() }
                return Request(first[0], first[1].substringBefore('?'), fields)
            }
            private fun strict(data: ByteArray) = runCatching { Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString() }.getOrNull()
            private fun plain(piece: String): String? {
                val out = java.io.ByteArrayOutputStream()
                var i = 0
                while (i < piece.length) {
                    if (piece[i] == '%') {
                        val byte = piece.drop(i + 1).take(2).takeIf { it.length == 2 && it.all { c -> c.isDigit() || c.lowercaseChar() in 'a'..'f' } }?.toIntOrNull(16) ?: return null
                        out.write(byte); i += 3
                    } else { val letter = String(Character.toChars(piece.codePointAt(i))); out.write(letter.encodeToByteArray()); i += letter.length }
                }
                return strict(out.toByteArray())
            }
        }
    }

    /** Which bytes of a file are wanted. The last one is part of it. */
    sealed interface Stretch { data object All : Stretch; data class Part(val from: Long, val to: Long) : Stretch; data object Impossible : Stretch }

    // MARK: Where things are

    /** Something in the app's folder, or nothing. */
    fun place(parts: List<String>): File? {
        if (!parts.all(::isPlain)) return null
        val file = parts.fold(root) { folder, name -> File(folder, name) }
        // A link could lead out of here.
        return file.takeIf { Paths.inside(it.canonicalFile, root.canonicalFile) != null }
    }
    /** Where a file from the computer goes. Missing folders are made. Its name gets cleaned. */
    fun target(parts: List<String>): Pair<File, String>? {
        fun clean(name: String) = Archive.safeComponents(name.filter { it.code >= 32 && it.code != 127 }.replace('/', '-').trim().dropWhile { it == '.' }).joinToString("-")
        val names = parts.map(::clean)
        if (names.isEmpty() || "" in names) return null
        val folder = place(names.dropLast(1)) ?: return null
        return if (folder.isDirectory || folder.mkdirs()) folder to names.last() else null
    }

    @Serializable private class Entry(val name: String, val kind: String, val size: Long, val date: Double, val count: Int? = null)
    @Serializable private class Listing(val items: List<Entry>, val free: Long? = null)
    /** What may be seen of a folder. Nothing when it's gone. */
    private fun contents(folder: File): List<File>? = folder.listFiles()?.filter { !it.name.startsWith(".") && !Files.isSymbolicLink(it.toPath()) }
    private fun listing(folder: File): String? {
        val items = contents(folder)?.map { file ->
            val kind = FileKind.quick(file)
            Entry(file.name, kind.name.lowercase(), if (kind == FileKind.FOLDER) 0 else file.length(), file.lastModified() / 1000.0, if (kind == FileKind.FOLDER) contents(file)?.size ?: 0 else null)
        } ?: return null
        return json.encodeToString(Listing(items, root.usableSpace.takeIf { it > 0 }))
    }

    // MARK: The code

    private sealed interface Answer { class Right(val pass: String) : Answer; class Wrong(val wait: Double) : Answer; data object Closed : Answer }
    private fun check(entered: String): Answer = synchronized(this) {
        if (mistakes >= PATIENCE) return Answer.Closed
        if (entered == code) {
            val pass = ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
            passes += pass
            tell(Event.Joined)
            return Answer.Right(pass)
        }
        mistakes++
        tell(Event.WrongCode(PATIENCE - mistakes))
        if (mistakes >= PATIENCE) Answer.Closed else Answer.Wrong(mistakes * secondsPerMistake)
    }

    // MARK: One question and its answer

    private inner class Visit(private val way: Socket) {
        private val input = BufferedInputStream(way.getInputStream(), 1 shl 16)
        private val output: OutputStream = way.getOutputStream()
        @Volatile private var stirred = System.nanoTime()
        @Volatile private var isPacking = false
        private var move: Move? = null
        private var told = 0L
        val isStill get() = !isPacking && System.nanoTime() - stirred > 60_000_000_000

        /** Whatever is waiting for the other side ends with this. */
        fun drop() { runCatching { way.close() } }

        fun run() {
            try {
                way.tcpNoDelay = true
                val head = head() ?: return
                val request = Request.of(head)
                if (request == null) answer(400, "This isn't a request.") else serve(request)
                finish()
            } catch (_: IOException) {
                // The other side is gone, or gave up. Half a file is worth nothing, so there's nothing left to do.
            } catch (e: Exception) { runCatching { answer(500, e.told); finish() } } finally {
                drop()
                move?.let { tell(Event.Moved(it.id)) }
                synchronized(this@WebDesk) { visits -= this }
            }
        }

        private fun head(): ByteArray? {
            val out = java.io.ByteArrayOutputStream()
            var end = 0
            while (true) {
                val byte = input.read()
                if (byte < 0) return null
                stirred = System.nanoTime()
                out.write(byte)
                end = if (byte == (if (end % 2 == 0) 13 else 10)) end + 1 else if (byte == 13) 1 else 0
                if (end == 4) return out.toByteArray().let { it.copyOf(it.size - 4) }
                if (out.size() > 1 shl 15) { answer(431, "Too long."); finish(); return null }
            }
        }

        private fun serve(request: Request) {
            val parts = request.parts ?: return answer(400, "This address makes no sense.")
            val isBare = request.method == "HEAD"
            val isLook = request.method == "GET" || isBare
            val first = parts.firstOrNull() ?: ""
            val rest = parts.drop(1)
            if (isLook && first.isEmpty()) return answer(200, "text/html; charset=utf-8", page, listOf("Content-Security-Policy" to RULES), isBare)
            if (request.method == "POST" && first == "code") return enter(request)
            if (request.pass == null || synchronized(this@WebDesk) { request.pass !in passes }) return answer(401, "Enter the code first.")
            when {
                first == "list" && isLook -> { val data = place(rest)?.let(::listing) ?: return answer(404, "This folder is gone."); answer(200, "application/json", data.encodeToByteArray(), isBare = isBare) }
                first == "file" && isLook -> { val file = place(rest)?.takeIf { rest.isNotEmpty() && it.isFile } ?: return answer(404, "This file is gone."); send(file, request, isBare) }
                first == "zip" && isLook -> { val folder = place(rest)?.takeIf { it.isDirectory } ?: return answer(404, "This folder is gone."); if (isBare) answer(200, "application/zip", ByteArray(0), isBare = true) else pack(folder, request) }
                first == "file" && (request.method == "PUT" || request.method == "POST") -> take(rest, request)
                first == "list" || first == "file" || first == "zip" -> answer(405, "This doesn't work here.")
                else -> answer(404, "There's nothing here.")
            }
        }

        // MARK: Answers

        private fun write(data: ByteArray, length: Int = data.size) { output.write(data, 0, length); stirred = System.nanoTime() }
        private fun start(status: Int, type: String, length: Long, fields: List<Pair<String, String>>) {
            val lines = listOf("HTTP/1.1 $status ${words[status] ?: "Error"}", "Content-Type: $type", "Content-Length: $length", "Connection: close", "Cache-Control: no-store",
                "X-Content-Type-Options: nosniff", "Referrer-Policy: no-referrer", "Cross-Origin-Resource-Policy: same-origin") + fields.map { "${it.first}: ${it.second}" }
            write((lines.joinToString("\r\n") + "\r\n\r\n").encodeToByteArray())
        }
        private fun answer(status: Int, text: String) = answer(status, "text/plain; charset=utf-8", text.encodeToByteArray())
        private fun answer(status: Int, type: String, body: ByteArray, fields: List<Pair<String, String>> = emptyList(), isBare: Boolean = false) { start(status, type, body.size.toLong(), fields); if (!isBare) write(body) }

        /** Says that this was all. What the browser is still sending is thrown away for a moment, because closing right away could take the answer with it. */
        private fun finish() {
            output.flush()
            way.shutdownOutput()
            move?.let { tell(Event.Moved(it.id)) }
            move = null
            val end = System.nanoTime() + 5_000_000_000
            way.soTimeout = 1000
            val block = ByteArray(1 shl 16)
            while (System.nanoTime() < end) try { if (input.read(block) < 0) return } catch (_: SocketTimeoutException) {}
        }

        // MARK: The code

        private fun enter(request: Request) {
            val length = request.length?.takeIf { it in 0..200 } ?: return answer(400, "This isn't a code.")
            val body = ByteArray(length.toInt())
            var have = 0
            while (have < body.size) { val n = input.read(body, have, body.size - have); if (n < 0) throw EOFException(); have += n }
            when (val found = check(body.decodeToString().filter { it in '0'..'9' })) {
                is Answer.Right -> answer(200, "application/json", "{}".encodeToByteArray(), listOf("Set-Cookie" to "desk=${found.pass}; Path=/; HttpOnly; SameSite=Strict"))
                // Guessing takes longer every time.
                is Answer.Wrong -> { Thread.sleep((found.wait * 1000).toLong()); answer(403, "That code isn't right.") }
                Answer.Closed -> { thread(isDaemon = true) { Thread.sleep(1000); close() }; answer(429, "Too many wrong codes. Open “Send to a computer” on the phone again.") }
            }
        }

        // MARK: Files going out

        private fun send(file: File, request: Request, isBare: Boolean) {
            val size = file.length()
            val mark = "\"$size-${file.lastModified() / 1000}\""
            // The rest of a file is only worth something when it's still the same file.
            val isSame = request.fields["if-range"]?.let { it == mark } ?: true
            val fields = arrayListOf("Accept-Ranges" to "bytes", "ETag" to mark, "Content-Disposition" to disposition(file.name))
            var from = 0L
            var left = size
            var status = 200
            when (val wanted = stretch(if (isSame) request.fields["range"] else null, size)) {
                Stretch.All -> {}
                Stretch.Impossible -> return answer(416, "text/plain; charset=utf-8", ByteArray(0), listOf("Content-Range" to "bytes */$size"))
                is Stretch.Part -> { from = wanted.from; left = wanted.to - wanted.from + 1; status = 206; fields += "Content-Range" to "bytes ${wanted.from}-${wanted.to}/$size" }
            }
            val all = left
            val source = try { FileInputStream(file) } catch (_: IOException) { return answer(404, "This file is gone.") }
            source.use {
                // Never shown as a page of its own: a file could be one that runs.
                start(status, "application/octet-stream", all, fields)
                if (isBare) return
                it.channel.position(from)
                begin(file.name, false)
                val block = ByteArray(1 shl 18)
                while (left > 0) {
                    val n = it.read(block, 0, minOf(left, block.size.toLong()).toInt())
                    // Shorter than it was a moment ago: ending early is the only way to say so.
                    if (n <= 0) throw EOFException()
                    write(block, n)
                    left -= n
                    report((all - left).toDouble() / all)
                }
            }
        }

        /** A folder as one zip. It's made first, because the browser wants to know how large it is. */
        private fun pack(folder: File, request: Request) {
            val isFirst = folder == root
            val name = if (isFirst) "Transformer" else folder.name
            val inner = contents(folder).orEmpty()
            if (inner.isEmpty()) return answer(404, "There's nothing in this folder.")
            begin("$name.zip", false)
            val made = Paths.fresh()
            try {
                val zip = File(made, "$name.zip")
                isPacking = true
                // Not the first folder itself: hidden things are in there.
                val work = CoroutineScope(Dispatchers.IO).async { Archive.create(zip, if (isFirst) inner else listOf(folder), "zip") }
                // Somebody who closes the page doesn't want it any more.
                way.soTimeout = 300
                val block = ByteArray(1024)
                while (!work.isCompleted) try { if (input.read(block) < 0) { work.cancel(); throw EOFException() } } catch (_: SocketTimeoutException) {} catch (e: IOException) { work.cancel(); throw e }
                way.soTimeout = 0
                isPacking = false
                stirred = System.nanoTime()
                val problem = runBlocking { try { work.await(); null } catch (e: Exception) { e.told } }
                if (problem != null) answer(507, problem) else send(zip, request, false)
            } finally { isPacking = false; made.deleteRecursively() }
        }

        // MARK: Files coming in

        private fun take(parts: List<String>, request: Request) {
            val length = request.length
            if (request.fields["transfer-encoding"] != null || length == null || length !in 0 until (1L shl 50)) return answer(411, "The size of the file is missing.")
            if (root.usableSpace < length + (100 shl 20)) return answer(507, FULL)
            val (folder, name) = target(parts) ?: return answer(403, "A file can't have this name or place.")
            arriving.mkdirs()
            val part = File(arriving, UUID.randomUUID().toString())
            try {
                begin(name, true)
                // Some programs ask before they send something large.
                if (request.fields["expect"]?.lowercase() == "100-continue") write("HTTP/1.1 100 Continue\r\n\r\n".encodeToByteArray())
                val out = try { part.outputStream() } catch (_: IOException) { return answer(507, FULL) }
                out.use {
                    // Never more than a little of the file is in memory.
                    val block = ByteArray(1 shl 18)
                    var left = length
                    while (left > 0) {
                        val n = input.read(block, 0, minOf(left, block.size.toLong()).toInt())
                        if (n < 0) throw EOFException()
                        stirred = System.nanoTime()
                        try { it.write(block, 0, n) } catch (_: IOException) { return answer(507, FULL) }
                        left -= n
                        report((length - left).toDouble() / length)
                    }
                }
                val file = synchronized(this@WebDesk) { Paths.unique(name, folder).also { Paths.move(part, it) } }
                tell(Event.Arrived(file))
                answer(201, "application/json", json.encodeToString(mapOf("name" to file.name)).encodeToByteArray())
            } finally { part.delete(); arriving.delete() }
        }

        // MARK: Telling the phone's screen

        private fun begin(name: String, isComing: Boolean) {
            // A zip has been announced already when it's sent.
            if (move == null) move = Move(UUID.randomUUID().toString(), name, isComing)
            told = 0
            report(0.0)
        }
        private fun report(part: Double) {
            val now = System.nanoTime()
            if (told != 0L && now - told < 200_000_000) return
            told = now
            move = move?.copy(part = part)?.also { tell(Event.Moving(it)) }
        }
    }

    companion object {
        const val PATIENCE = 10
        private const val FULL = "There's not enough room on the phone."
        /** Only what's in the page itself may run or be shown. */
        private const val RULES = "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; connect-src 'self'; form-action 'none'; base-uri 'none'; frame-ancestors 'none'"
        private val words = mapOf(200 to "OK", 201 to "Created", 206 to "Partial Content", 400 to "Bad Request", 401 to "Unauthorized", 403 to "Forbidden", 404 to "Not Found", 405 to "Method Not Allowed",
            411 to "Length Required", 416 to "Range Not Satisfiable", 429 to "Too Many Requests", 431 to "Request Header Fields Too Large", 507 to "Insufficient Storage")
        /** What the computer shows. One page that needs nothing from anywhere else. File names only ever go in as text, never as part of the page. */
        private val page: ByteArray by lazy { App.context.assets.open("desk.html").use(InputStream::readBytes) }

        /** Whether a name may be seen from outside: nothing hidden, like what was deleted, and nothing that leads elsewhere. */
        private fun isPlain(name: String) = name.isNotEmpty() && !name.startsWith(".") && '/' !in name && '\u0000' !in name

        fun stretch(range: String?, size: Long): Stretch {
            // Several parts at once may be answered with everything.
            if (range == null || !range.startsWith("bytes=") || ',' in range || '-' !in range) return Stretch.All
            val first = range.drop(6).substringBefore('-').trim()
            val last = range.drop(6).substringAfter('-').trim()
            if (first.isEmpty()) {
                val count = last.toLongOrNull()?.takeIf { it >= 0 } ?: return Stretch.All
                return if (count == 0L || size == 0L) Stretch.Impossible else Stretch.Part(maxOf(0, size - count), size - 1)
            }
            val from = first.toLongOrNull()?.takeIf { it >= 0 } ?: return Stretch.All
            if (from >= size) return Stretch.Impossible
            if (last.isEmpty()) return Stretch.Part(from, size - 1)
            val to = last.toLongOrNull()?.takeIf { it >= from } ?: return Stretch.All
            return Stretch.Part(from, minOf(to, size - 1))
        }

        private fun disposition(name: String): String {
            val simple = buildString { var i = 0; while (i < name.length) { val c = name.codePointAt(i); append(if (c < 128 && (c.toChar().isLetterOrDigit() || c.toChar() in " .-_()")) c.toChar() else '_'); i += Character.charCount(c) } }
            val full = name.encodeToByteArray().joinToString("") { b -> b.toInt().toChar().takeIf { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in ".-_" }?.toString() ?: "%%%02X".format(b) }
            return "attachment; filename=\"$simple\"; filename*=UTF-8''$full"
        }

        /** The phone's address in the Wi-Fi, in the network it makes itself as a hotspot, or on a cable. */
        fun address(): InetAddress? = best(runCatching { NetworkInterface.getNetworkInterfaces()?.toList() }.getOrNull().orEmpty().filter { runCatching { it.isUp }.getOrDefault(false) }
            .flatMap { net -> net.inetAddresses.toList().filterIsInstance<Inet4Address>().map { net.name to it } })
        /** Only names that belong to such networks: mobile data and VPNs have others. */
        internal fun best(all: List<Pair<String, InetAddress>>): InetAddress? {
            val known = listOf("wlan", "swlan", "ap", "softap", "br", "eth", "usb", "rndis", "ncm", "bt-pan")
            // A 169.254 address is what's left when there's no network after all.
            return all.filter { (_, at) -> !at.isLinkLocalAddress && !at.isLoopbackAddress }.mapNotNull { (name, at) -> known.indexOfFirst { name.startsWith(it) }.takeIf { it >= 0 }?.let { Triple(it, name, at) } }
                .minWithOrNull(compareBy({ it.first }, { it.second }))?.third
        }
    }
}

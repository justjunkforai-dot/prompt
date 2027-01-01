package com.transformer.anyformat.core

import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext

/** Builds binary headers field by field, the small end first. */
class LittleEndian {
    private val out = ByteArrayOutputStream()
    val data: ByteArray get() = out.toByteArray()
    val size: Int get() = out.size()
    fun add8(vararg values: Int) = apply { for (n in values) out.write(n) }
    fun add16(vararg values: Int) = apply { for (n in values) add8(n, n shr 8) }
    fun add32(vararg values: Int) = apply { for (n in values) add8(n, n shr 8, n shr 16, n shr 24) }
    fun add(bytes: ByteArray) = apply { out.write(bytes, 0, bytes.size) }
}

/** Archives and disk images. libarchive goes first (it streams, and reads odd file names well); 7-Zip takes over for encryption and the many formats only it knows: dmg, msi, wim, vhd, exe… */
object Archive {
    data class Entry(val path: String, val isFolder: Boolean, /** -1 when unknown */ val size: Long, val isEncrypted: Boolean = false) { val name: String get() = path.trimEnd('/').substringAfterLast('/') }

    /** What went wrong in an archive that could still be partly rescued. [files] are the names that came out broken. */
    class Damage(val files: List<String>, val isCutShort: Boolean, val good: Int) {
        val summary: String get() {
            var text = if (good == 1) "1 file was rescued." else "$good files were rescued."
            if (files.isNotEmpty()) {
                val names = files.take(6).joinToString("\n") { "• " + it.substringAfterLast('/') } + if (files.size > 6) "\n• and ${files.size - 6} more" else ""
                text += "\n\nDamaged inside the archive:\n$names\n\nWhat could be read of them is saved as “(damaged)” and may play or open partly."
            }
            if (isCutShort) text += "\n\nThe archive also stops too early, so files at its end may be missing."
            return "$text\n\nThis usually means the download didn't finish properly. Downloading it again normally fixes it."
        }
    }

    /** What this app can make. The ones like `gz` hold a single file. */
    val writable: List<String> = listOf("zip", "7z", "tar", "tar.gz", "tar.bz2", "tar.xz", "tar.zst", "tar.lz", "tar.lzma", "tar.Z", "iso", "wim", "cpio", "cbz", "cbt", "cb7", "jar", "gz", "bz2", "xz", "zst", "lz", "lzma", "Z")
    val singleFile: Set<String> = setOf("gz", "bz2", "xz", "zst", "lz", "lzma", "Z")
    val encryptable: Set<String> = setOf("zip", "7z", "cbz", "cb7")

    private const val FILE = 0x8000
    private const val FOLDER = 0x4000

    // MARK: Reading

    private fun fail(reader: Long) = AppError("Couldn't read this archive: " + (Native.readError(reader)?.let(::decodeText)?.ifEmpty { null } ?: "it may be damaged."))

    private val firstPart = Regex("""(?<=\.part)0*1(?=\.rar$)|(?<=\.)001$""", RegexOption.IGNORE_CASE)
    /** Archives in several parts (x.part1.rar, x.7z.001) are read as one when all the parts are in the same folder. */
    fun volumes(file: File): List<File> {
        val number = firstPart.find(file.name)?.range ?: return listOf(file)
        val parts = arrayListOf(file)
        while (true) {
            val next = File(file.parentFile, file.name.replaceRange(number, (parts.size + 1).toString().padStart(number.count(), '0')))
            if (!next.isFile) return parts
            parts += next
        }
    }

    private inline fun <T> open(file: File, body: (Long) -> T): T {
        val reader = Native.readNew()
        if (reader == 0L) throw AppError("Out of memory.")
        try {
            if (!Native.readOpen(reader, volumes(file).map { it.path })) throw fail(reader)
            return body(reader)
        } finally { Native.readFree(reader) }
    }

    /** The "raw" reader takes any bytes, so it only counts when something was really unpacked. */
    private fun isPlainFile(reader: Long) = Native.readIsRaw(reader) && Native.readFilters(reader) <= 1

    private inline fun forEach(file: File, body: (Long, String) -> Unit) = open(file) { reader ->
        while (true) {
            val state = Native.readNext(reader)
            if (state == 0) break
            if (state < 0) throw fail(reader)
            if (isPlainFile(reader)) throw AppError("This file isn't an archive, so there's nothing to extract.")
            body(reader, if (Native.readIsRaw(reader)) Paths.stem(file.name) else Native.entryPath(reader)?.let(::decodeText) ?: throw AppError("This archive has file names that can't be read."))
        }
    }

    /** Quick look at the first bytes. */
    fun canOpen(file: File): Boolean = try { open(file) { Native.readNext(it) == 1 && !isPlainFile(it) } } catch (_: Exception) { false }

    /** Slow for big ones: not on the main thread. */
    fun list(file: File, password: String? = null): List<Entry> = try {
        val out = ArrayList<Entry>()
        forEach(file) { reader, path -> out += Entry(path, Native.entryType(reader) == FOLDER, Native.entrySize(reader), Native.entryIsEncrypted(reader)) }
        out
    } catch (_: Exception) { list7z(file, password) }

    /** The parts of a path that are safe to make below a folder: no "..", nothing absolute, only letters that shared storage takes. */
    fun safeComponents(path: String): List<String> = path.replace('\\', '/').split('/').map { Paths.clean(it.replace("\u0000", "")) }.filter { it.isNotEmpty() && it != "." && it != ".." }

    /** Takes out everything, or just the entries whose paths are in [only]. A damaged archive doesn't fail as long as something in it is fine: the answer then says what was lost. */
    suspend fun extract(file: File, folder: File, password: String? = null, only: Set<String>? = null, progress: (Double) -> Unit = {}): Damage? = withContext(Dispatchers.IO) {
        folder.mkdirs()
        if (password == null) {
            val job = coroutineContext.job
            val before = folder.list().orEmpty().toSet()
            try { extractStreaming(file, folder, only, { !job.isActive }, progress); return@withContext null }
            catch (e: CancellationException) { throw e }
            catch (e: OutOfSpace) { throw e }
            catch (_: Exception) {
                // 7-Zip starts from the beginning, so what's here already would come twice.
                for (name in folder.list().orEmpty()) if (name !in before) File(folder, name).deleteRecursively()
            }
        }
        extract7z(file, folder, password, only, progress)
    }

    /** For the small zips inside documents. Not on the main thread. */
    fun unpackDocument(file: File, folder: File) = extractStreaming(file, folder, null, { false }) {}

    private fun extractStreaming(file: File, folder: File, only: Set<String>?, stopped: () -> Boolean, progress: (Double) -> Unit) {
        val total = volumes(file).sumOf { it.length() }.toDouble()
        val taken = HashSet<String>()
        // Getting past a file in a tar.gz or a 7z means unpacking it. So there, nothing is read any more once everything that's wanted is out. Zips and plain tars only skip it, and can hold a second file of the same name.
        val head = String(FileKind.readHead(file, 262), Charsets.ISO_8859_1)
        val left = if (head.startsWith("PK") || head.startsWith("ustar", 257)) null else only?.toHashSet()
        requireRoom()
        forEach(file) { reader, path ->
            if (stopped()) throw CancellationException("stopped")
            if (left != null && left.isEmpty()) return
            if (only != null && path !in only) return@forEach
            left?.remove(path)
            val parts = safeComponents(path)
            if (parts.isEmpty() || parts[0] == "__MACOSX" || parts.last() == ".DS_Store") return@forEach
            var target = parts.fold(folder, ::File)
            val kind = Native.entryType(reader)
            if (kind == FOLDER) { target.mkdirs(); return@forEach }
            val home = target.parentFile!!.apply { mkdirs() }
            // An archive can hold two files of the same name, or two that are the same on shared storage, where "A" is "a". Both are worth something.
            val name = target.name
            var n = 2
            while (!taken.add(target.path.lowercase()) || target.exists()) target = File(home, Paths.stem(name) + " ${n++}" + name.drop(Paths.stem(name).length))
            val link = Native.entryHardlink(reader)
            if (link != null) { runCatching { safeComponents(decodeText(link)).fold(folder, ::File).copyTo(target) }; return@forEach }
            // Symbolic links and devices are left out: they could point outside the folder.
            if (kind != FILE) return@forEach
            var full = false
            val result = Native.readInto(reader, target.path) { position ->
                full = room() < LEAST
                if (total > 0) progress((position / total).coerceAtMost(1.0))
                !full && !stopped()
            }
            if (full) throw OutOfSpace()
            when (result) {
                0 -> {}
                1 -> throw CancellationException("stopped")
                -2 -> { requireRoom(); throw AppError("Couldn't make “${target.name}”.") }
                else -> throw fail(reader)
            }
        }
    }

    private const val LEAST = 200L shl 20
    /** How many bytes are left on the phone. Tests pretend here. */
    internal var room: () -> Long = { listOf(Paths.documents, Paths.caches).filter { it.isDirectory }.minOfOrNull { it.usableSpace } ?: Long.MAX_VALUE }
    /** Stops archives that never end ("zip bombs") before they fill the phone. */
    private fun requireRoom() { if (room() < LEAST) throw OutOfSpace() }

    // MARK: 7-Zip

    private fun reason(output: String, password: String?): AppError {
        if ("Wrong password" in output || "encrypted archive" in output) return if (password == null) NeedsPassword() else WrongPassword()
        if ("Cannot open the file as archive" in output || "Can not open the file as archive" in output) return AppError("This file isn't an archive that can be opened, or it is damaged.")
        if (listOf("Data Error", "CRC Failed", "Unexpected end").any { it in output }) return AppError("This archive is damaged and nothing in it could be rescued. The download probably didn't finish; try downloading it again.")
        // The reason is on the line with "ERROR" or right below it.
        val lines = output.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val at = lines.indexOfFirst { "ERROR" in it.uppercase() }
        return AppError("This archive didn't work: ${if (at < 0) "it may be damaged" else lines.drop(at).take(2).joinToString(" ").replace("ERROR: ", "")}.")
    }

    private fun list7z(file: File, password: String?): List<Entry> {
        val work = Paths.fresh()
        try {
            val log = File(work, "log.txt")
            // -bsp0: progress text would otherwise run into the first entry.
            val status = Engine.runBlocking { Native.sevenZip(listOf("7zz", "l", "-slt", "-ba", "-bd", "-bsp0", "-p" + (password ?: ""), "--", file.path), log.path) }
            val output = if (log.exists()) decodeText(log.readBytes()) else ""
            if (status > 1 || status < 0) throw reason(output, password)
            val out = output.split("\n\n").mapNotNull { block ->
                val fields = block.lines().filter { " = " in it }.associate { it.substringBefore(" = ") to it.substringAfter(" = ") }
                val attributes = fields["Attributes"] ?: fields["Mode"] ?: ""
                fields["Path"]?.let { Entry(it, fields["Folder"] == "+" || attributes.lowercase().startsWith("d"), fields["Size"]?.toLongOrNull() ?: -1, fields["Encrypted"] == "+") }
            }
            if (out.isEmpty() && output.isNotBlank()) throw AppError("The contents of this archive couldn't be listed: ${output.take(300)}")
            return out
        } finally { work.deleteRecursively() }
    }

    private suspend fun extract7z(file: File, folder: File, password: String?, only: Set<String>?, progress: (Double) -> Unit): Damage? {
        requireRoom()
        val log = File(Paths.temporary(), "log.txt")
        val arguments = listOf("7zz", "x", "-y", "-aou", "-bd", "-bsp0", "-spd", "-p" + (password ?: ""), "-o" + folder.path, "--", file.path) + only.orEmpty().sorted()
        // It doesn't tell how far it is, but the phone gets fuller by what it writes.
        val before = room()
        val total = if (only == null) runCatching { list(file, password).sumOf { it.size.coerceAtLeast(0) } }.getOrDefault(0L) else 0L
        var full = false
        val status = Engine.run(cancel = Native::sevenZipCancel, tick = {
            val left = room()
            if (left < LEAST) { full = true; Native.sevenZipCancel() } else if (total > 0) progress(((before - left).toDouble() / total).coerceIn(0.0, 0.99))
        }) { Native.sevenZip(arguments, log.path) }
        if (full) throw OutOfSpace()
        tidy(folder)
        if (status in 0..1) return null
        val output = if (log.exists()) decodeText(log.readBytes()) else ""
        return (if (status == 2) salvage(folder, output) else null) ?: throw reason(output, password)
    }

    /** After a failed extraction: sorts good files from broken ones. Nothing when nothing usable came out. */
    private fun salvage(folder: File, output: String): Damage? {
        if ("Wrong password" in output || "encrypted archive" in output || "Unsupported Method" in output) return null
        val broken = ArrayList<String>()
        for (line in output.lines()) {
            // "ERROR: CRC Failed : folder/name.mp4"
            if (!line.startsWith("ERROR: ") || " : " !in line) continue
            val path = line.substringAfter(" : ")
            val file = safeComponents(path).fold(folder, ::File)
            broken += path
            if (!file.isFile) continue
            if (file.length() == 0L) { file.delete(); continue }
            val ext = file.extension
            file.renameTo(Paths.unique(file.nameWithoutExtension + " (damaged)" + if (ext.isEmpty()) "" else ".$ext", file.parentFile!!))
        }
        val left = folder.walk().filter { it.isFile }.toList()
        if (left.isEmpty()) return null
        return Damage(broken, "Unexpected end" in output, left.count { !it.nameWithoutExtension.endsWith(" (damaged)") })
    }

    /** Links could point outside the folder, so none are kept. Names lose what shared storage doesn't take, and what Macs add for themselves goes. */
    private fun tidy(folder: File) {
        for (item in folder.listFiles().orEmpty()) {
            if (Files.isSymbolicLink(item.toPath()) || item.name == ".DS_Store") { item.delete(); continue }
            if (item.name == "__MACOSX") { item.deleteRecursively(); continue }
            if (item.isDirectory) tidy(item)
            if (Paths.clean(item.name) != item.name) item.renameTo(Paths.unique(item.name, folder))
        }
    }

    private suspend fun create7z(target: File, items: List<File>, type: String, password: String?, progress: (Double) -> Unit) {
        val log = File(Paths.temporary(), "log.txt")
        val lock = if (password.isNullOrEmpty()) emptyList() else listOf("-p$password", if (type == "7z") "-mhe=on" else "-mem=AES256")
        val total = items.sumOf { item -> item.walk().filter { it.isFile }.sumOf { it.length() } }.coerceAtLeast(1)
        val draft = File(target.path + ".tmp")
        val status = Engine.run(cancel = Native::sevenZipCancel, tick = { progress((draft.length().toDouble() / total).coerceAtMost(0.99)) }) {
            Native.sevenZip(listOf("7zz", "a", "-y", "-bd", "-bsp0", "-spd", "-t$type") + lock + listOf("--", target.path) + items.map { it.path }, log.path)
        }
        if (status !in 0..1) throw reason(if (log.exists()) decodeText(log.readBytes()) else "", password)
    }

    // MARK: Writing

    suspend fun create(target: File, items: List<File>, format: String, password: String? = null, progress: (Double) -> Unit = {}) {
        val type = mapOf("cbz" to "zip", "jar" to "zip", "cb7" to "7z", "cbt" to "tar")[format] ?: format
        if (type == "wim") return create7z(target, items, "wim", null, progress)
        if (!password.isNullOrEmpty()) {
            if (type !in encryptable) throw AppError("Only zip and 7z can have a password.")
            if (type == "zip" && password.any { it.code > 127 }) throw AppError("Zip passwords can only use plain English letters, digits and symbols. Choose 7z to use any other characters.")
            return create7z(target, items, type, password, progress)
        }
        withContext(Dispatchers.IO) {
            val job = coroutineContext.job
            try { createStreaming(target, items, type, { !job.isActive }, progress) } catch (e: Throwable) { target.delete(); ensureActive(); throw e }
        }
    }

    private fun createStreaming(target: File, items: List<File>, format: String, stopped: () -> Boolean, progress: (Double) -> Unit) {
        val files = ArrayList<Pair<String, File>>()
        fun gather(file: File, name: String) {
            files += name to file
            if (file.isDirectory) for (child in file.listFiles().orEmpty().sortedBy { it.name }) if (child.name != ".DS_Store" && !Files.isSymbolicLink(child.toPath())) gather(child, "$name/${child.name}")
        }
        for (item in items) gather(item, item.name)
        if (format in singleFile && (files.size != 1 || files[0].second.isDirectory)) throw AppError(".$format holds exactly one file. Choose tar.$format or zip for folders and groups of files.")
        val total = files.sumOf { if (it.second.isDirectory) 0L else it.second.length() }.coerceAtLeast(1).toDouble()
        val filter = format.substringAfterLast('.').takeIf { it in singleFile } ?: ""
        val writer = Native.writeNew(target.path, when { format in singleFile -> "raw"; format in setOf("zip", "7z", "iso", "cpio") -> format; else -> "tar" }, filter)
        if (writer == 0L) throw AppError("Couldn't write the archive.")
        fun failed() = AppError(Native.writeError(writer)?.let(::decodeText)?.ifEmpty { null } ?: "Couldn't write the archive.")
        try {
            var done = 0L
            for ((name, file) in files) {
                if (stopped()) throw CancellationException("stopped")
                val folder = file.isDirectory
                val result = Native.writeEntry(writer, name, if (folder) 0 else file.length(), file.lastModified() / 1000, file.path.takeIf { !folder }) { more ->
                    done += more
                    progress(done / total)
                    !stopped()
                }
                when (result) { 0 -> {}; 1 -> throw CancellationException("stopped"); -2 -> throw AppError("“${file.name}” couldn't be read."); else -> { requireRoom(); throw failed() } }
            }
            if (!Native.writeClose(writer)) { requireRoom(); throw failed() }
        } finally { Native.writeFree(writer) }
    }

    /** Documents (docx, xlsx, odt, epub…) are all zips. Not made with libarchive, because it writes sizes behind the data, which strict readers like LibreOffice refuse. */
    class Zip(target: File) : AutoCloseable {
        private val out: OutputStream = BufferedOutputStream(target.outputStream(), 1 shl 16)
        private val directory = LittleEndian()
        private var position = 0L
        private var count = 0

        /** [stored]: as it is, for what's small already. */
        fun add(name: String, data: ByteArray, stored: Boolean = false) {
            val packed = if (stored) data else deflate(data)
            val title = name.encodeToByteArray()
            // Shared by the entry's own header and the directory at the end: version, UTF-8 names, method, 1 January 1980.
            val fields = LittleEndian().add16(20, 0x0800, if (stored) 0 else 8, 0, 0x21)
                .add32(CRC32().apply { update(data) }.value.toInt(), packed.size, data.size).add16(title.size, 0).data
            directory.add32(0x02014B50).add16(20).add(fields).add16(0, 0, 0).add32(0, position.toInt()).add(title)
            write(LittleEndian().add32(0x04034B50).add(fields).data); write(title); write(packed)
            count++
        }
        fun add(name: String, text: String) = add(name, text.encodeToByteArray())

        private fun write(data: ByteArray) {
            position += data.size
            if (position > 0xFFFF_FFFFL || count >= 0xFFFF) throw AppError("This document is too large to save.")
            out.write(data)
        }
        private fun deflate(data: ByteArray): ByteArray {
            val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
            try {
                deflater.setInput(data)
                deflater.finish()
                val packed = ByteArrayOutputStream(data.size / 3 + 64)
                val chunk = ByteArray(1 shl 16)
                while (!deflater.finished()) packed.write(chunk, 0, deflater.deflate(chunk))
                return packed.toByteArray()
            } finally { deflater.end() }
        }
        fun finish() {
            val start = position.toInt()
            val list = directory.data
            write(list)
            write(LittleEndian().add32(0x06054B50, 0).add16(count, count).add32(list.size, start).add16(0).data)
        }
        override fun close() = out.close()
    }
    fun zip(target: File, body: Zip.() -> Unit) = Zip(target).use { it.body(); it.finish() }
}

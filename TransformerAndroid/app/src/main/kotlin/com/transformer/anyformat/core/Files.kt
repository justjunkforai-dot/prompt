package com.transformer.anyformat.core

import android.os.Build
import android.os.Environment
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.withContext

enum class FileKind {
    FOLDER, IMAGE, VIDEO, AUDIO, PDF, DOCUMENT, TABLE, DATA, SUBTITLE, MODEL, FONT, ARCHIVE, TEXT, OTHER;

    companion object {
        val extensions: Map<FileKind, Set<String>> = mapOf(
            IMAGE to "jpg jpeg jpe jfif png heic heif avif tif tiff gif bmp webp ico icns jp2 j2k jpf jls tga ras sun xwd fits dpx pfm phm apng pnm psd exr hdr svg dng cr2 " +
                "cr3 nef arw orf rw2 raf pef srw ppm pgm pbm pam pcx dds xbm xpm qoi jxl sgi wbmp astc ktx",
            VIDEO to "mp4 m4v mov qt mkv webm avi wmv asf flv f4v mpg mpeg m2v vob ts mts m2ts 3gp 3g2 ogv rm rmvb divx mxf dv y4m nut amv swf mjpeg mjpg 264 h264 265 hevc " +
                "ivf gxf roq bik smk wtv nsv",
            AUDIO to "mp3 m4a m4b m4r aac wav wave flac ogg oga opus wma aif aiff aifc caf ac3 eac3 dts amr ape wv mka au snd mp2 spx tta voc ra gsm mpc alac weba w64 rf64 " +
                "sbc g722 aptx shn tak ofr dsf dff qcp awb adts",
            PDF to "pdf ai",
            DOCUMENT to "docx docm dotx doc rtf odt html htm xhtml webarchive md markdown epub fb2 mobi azw azw3 prc ipynb pptx ppsx ppt odp pages key",
            TABLE to "xlsx xlsm xls ods csv tsv numbers sqlite sqlite3 db",
            DATA to "json yaml yml xml plist geojson gpx kml rss",
            SUBTITLE to "srt vtt ass ssa",
            MODEL to "obj stl ply usd usda usdc usdz abc",
            FONT to "ttf otf ttc",
            ARCHIVE to "zip 7z rar tar gz tgz bz2 tbz tbz2 xz txz lzma zst tzst iso cab lha lzh cpio ar deb rpm jar war apk aab ipa cbz cbr cb7 cbt xar z 001 warc whl xpi crx " +
                "vsix nupkg appx msix sketch xapk b64 dmg wim swm esd vhd vhdx vdi vmdk qcow qcow2 img msi msp exe dll arj chm squashfs sqfs snap appimage hfs hfsx " +
                "apfs udf cramfs ext4 ntfs fat simg lpimg pkg ova lz tlz taz ppmd apks apkm",
            TEXT to "txt text log swift c h m mm cpp hpp cc cs java kt js mjs jsx tsx py rb go rs php pl lua sh bash zsh bat ps1 sql css scss less ini conf cfg toml env " +
                "properties gradle tex r dart vue ics vcf eml diff patch",
        ).mapValues { it.value.split(' ').toSet() }
        private val byExtension = extensions.flatMap { (kind, list) -> list.map { it to kind } }.toMap()

        /** Cheap guess from the name, for lists. */
        fun quick(file: File): FileKind = if (file.isDirectory) FOLDER else byName(file.name)
        fun byName(name: String): FileKind = byExtension[name.substringAfterLast('.', "").lowercase()] ?: OTHER

        /** Looks inside the file, so wrong or missing extensions still work. Reads from disk: call off the main thread. */
        fun detect(file: File): FileKind {
            val guess = quick(file)
            if (guess == FOLDER) return FOLDER
            val head = readHead(file, 4096)
            if (head.isEmpty()) return if (guess == OTHER) TEXT else guess
            fromMagic(head)?.let { magic ->
                return when {
                    magic == ARCHIVE && guess in setOf(DOCUMENT, TABLE, MODEL) -> guess  // docx, xlsx, usdz… are zips
                    else -> magic
                }
            }
            // ".ts" is both MPEG video and TypeScript.
            if (file.extension.lowercase() == "ts" && head[0] != 0x47.toByte() && looksLikeText(head)) return TEXT
            if (guess != OTHER) return guess
            if (looksLikeText(head)) return TEXT
            if (Archive.canOpen(file)) return ARCHIVE
            Native.probe(file.path)?.let { return if (it.hasVideo) VIDEO else AUDIO }
            if (runCatching { Archive.list(file) }.isSuccess) return ARCHIVE
            return OTHER
        }

        fun readHead(file: File, count: Int): ByteArray = try { file.inputStream().use { it.readNBytesCompat(count) } } catch (_: Exception) { ByteArray(0) }

        fun looksLikeText(d: ByteArray): Boolean {
            if (d.at(0, 0xFF, 0xFE) || d.at(0, 0xFE, 0xFF)) return true
            if (d.contains(0)) return false
            return d.count { it in 0..31 && it.toInt() !in setOf(9, 10, 12, 13, 27) } * 50 <= d.size
        }

        private fun fromMagic(d: ByteArray): FileKind? {
            fun text(offset: Int, s: String) = d.size >= offset + s.length && s.indices.all { d[offset + it] == s[it].code.toByte() }
            if (text(0, "%PDF-")) return PDF
            if (d.at(0, 0xFF, 0xD8, 0xFF) || d.at(0, 0x89, 0x50, 0x4E, 0x47) || text(0, "GIF8") || text(0, "8BPS")) return IMAGE
            if (text(0, "RIFF")) {
                if (text(8, "WEBP")) return IMAGE
                if (text(8, "WAVE")) return AUDIO
                if (text(8, "AVI ")) return VIDEO
            }
            if (text(4, "ftyp")) {
                if (listOf("heic", "heix", "mif1", "msf1", "avif", "avis", "crx ").any { text(8, it) }) return IMAGE
                if (listOf("M4A ", "M4B ").any { text(8, it) }) return AUDIO
                return null  // mp4 family: trust the extension, else FFmpeg decides
            }
            if (d.at(0, 0x50, 0x4B, 3, 4) || d.at(0, 0x50, 0x4B, 5, 6) || text(0, "Rar!") || d.at(0, 0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C) || d.at(0, 0x1F, 0x8B) || text(0, "BZh")
                || d.at(0, 0xFD, 0x37, 0x7A, 0x58, 0x5A) || d.at(0, 0x28, 0xB5, 0x2F, 0xFD) || text(0, "MSCF") || text(257, "ustar")) return ARCHIVE
            if (text(0, "SQLite format 3")) return TABLE
            if (text(0, "ID3") || text(0, "fLaC")) return AUDIO
            return null
        }
        private fun ByteArray.at(offset: Int, vararg bytes: Int) = size >= offset + bytes.size && bytes.indices.all { this[offset + it] == bytes[it].toByte() }
        private fun java.io.InputStream.readNBytesCompat(count: Int): ByteArray {
            val out = ByteArray(count)
            var used = 0
            while (used < count) { val n = read(out, used, count - used); if (n < 0) break; used += n }
            return out.copyOf(used)
        }
    }
}

/** Decodes text in whatever encoding it happens to be in. */
fun decodeText(data: ByteArray): String {
    if (data.isEmpty()) return ""
    fun tried(name: String): String? = try {
        Charset.forName(name).newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString()
    } catch (_: Exception) { null }
    val wide = data.size > 1 && (data[0] == 0xFF.toByte() && data[1] == 0xFE.toByte() || data[0] == 0xFE.toByte() && data[1] == 0xFF.toByte())
    if (wide) tried("UTF-16")?.let { return it.removePrefix("\uFEFF") }
    tried("UTF-8")?.let { return it.removePrefix("\uFEFF") }
    // Old East Asian encodings leave holes that random Western text falls into, so they're only believed when everything fits and it looks like their script.
    for ((name, letters) in listOf("Shift_JIS" to 0x3040..0x30FF, "GB18030" to 0x4E00..0x9FFF, "EUC-KR" to 0xAC00..0xD7A3)) {
        val text = tried(name) ?: continue
        val foreign = text.count { it.code > 127 }
        if (foreign > 1 && text.count { it.code in letters } * 2 > foreign) return text
    }
    return tried("windows-1252") ?: String(data, Charsets.ISO_8859_1)
}

object Paths {
    /** What the user sees as this app's files: "Download/Transformer", where every other app finds them, too. Tests put a folder here. */
    val documents: File by lazy {
        System.getProperty("documents")?.let { return@lazy File(it).apply { mkdirs() } }
        val shared = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Transformer")
        // Before Android 11 that needs a permission, which the first screen asks for.
        val usable = runCatching { shared.mkdirs(); shared.isDirectory && shared.canWrite() }.getOrDefault(false)
        if (usable || Build.VERSION.SDK_INT < 30) shared else App.context.getExternalFilesDir(null) ?: App.context.filesDir
    }
    /** What the app keeps for itself. */
    val support: File get() = if (App.hasPhone) App.context.filesDir else File(System.getProperty("java.io.tmpdir"), "transformer-support").apply { mkdirs() }
    /** What may be thrown away when there's no more room. */
    val caches: File get() = if (App.hasPhone) App.context.cacheDir else File(System.getProperty("java.io.tmpdir"), "transformer-cache").apply { mkdirs() }

    /** Set while a job runs: everything it makes lands in here and disappears with it. */
    private class Scope(val folder: File) : AbstractCoroutineContextElement(Scope) { companion object Key : CoroutineContext.Key<Scope> }

    /** Runs [body] and then deletes all temporary files it made. Results must have been moved out by then. */
    suspend fun <T> cleaningUp(body: suspend () -> T): T {
        val folder = fresh(caches)
        try { return withContext(Scope(folder)) { body() } } finally { folder.deleteRecursively() }
    }
    /** A fresh private folder. Leftovers are cleared at launch. */
    suspend fun temporary(): File = fresh(coroutineContext[Scope]?.folder ?: caches)
    /** The same for code that doesn't run in a coroutine; delete it yourself. */
    fun fresh(home: File = caches): File = File(home, "work-" + UUID.randomUUID()).apply { mkdirs() }
    fun cleanTemporary() { caches.listFiles { f -> f.name.startsWith("work-") }?.forEach { it.deleteRecursively() } }

    /** Where a file is, seen from [folder], with "/" between the names on every system: "" for the folder itself, nothing when it's somewhere else. */
    fun inside(file: File, folder: File): String? {
        val home = folder.path.trimEnd(File.separatorChar)
        return if (file.path == folder.path) "" else file.path.takeIf { it.startsWith(home + File.separator) }?.drop(home.length + 1)?.replace(File.separatorChar, '/')
    }
    /** Whether a place is written from the very beginning ("/storage/…", on a PC "C:\…") and not from the first folder of the app. */
    fun isWhole(path: String): Boolean = path.startsWith("/") || File(path).isAbsolute
    fun isOurs(file: File) = !inside(file.canonicalFile, documents.canonicalFile).isNullOrEmpty()
    /** The folder where something was started, or the first one when that's gone by now. */
    fun remaining(folder: File): File = if (folder.isDirectory && folder.canWrite()) folder else (if (Vault.holds(folder)) Vault.home else documents).apply { mkdirs() }

    /** A name the phone's shared storage accepts: some characters are forbidden there, and a name has 255 bytes at most. */
    fun clean(name: String): String {
        val plain = name.map { if (it in "\"*/:<>?\\|" || it.code < 32) '_' else it }.joinToString("").trimEnd(' ')
        if (plain.encodeToByteArray().size <= 240) return plain
        /** The beginning that fits into so many bytes, without half an emoji at its end. */
        fun start(text: String, bytes: Int): String {
            var out = text.take(bytes)
            while (out.encodeToByteArray().size > bytes) out = out.dropLast(1)
            return if (out.lastOrNull()?.isHighSurrogate() == true) out.dropLast(1) else out
        }
        // Behind the last dot there can be anything, like half a title.
        val ext = start(plain.substringAfterLast('.', ""), 20)
        val base = start(plain, 200)
        return if (ext.isEmpty()) base else "$base.$ext"
    }

    /** `folder/name`, or "name 2", "name 3"… when taken. */
    fun unique(name: String, folder: File): File {
        val clean = clean(name)
        val first = File(folder, clean)
        if (!first.exists()) return first
        val base = stem(clean)
        val ext = clean.drop(base.length)
        var n = 2
        while (true) { val file = File(folder, "$base $n$ext"); if (!file.exists()) return file; n++ }
    }
    /** File name without its extension, treating ".tar.gz" as one. */
    fun stem(name: String): String {
        val base = name.substringBeforeLast('.', name)
        if (base.isEmpty()) return name
        return if (base.lowercase().endsWith(".tar")) base.dropLast(4) else base
    }

    /** Only another name or place, which takes no time. Between two storages there's no such thing: then it says no, and nothing has happened. */
    fun rename(from: File, to: File): Boolean {
        to.parentFile?.mkdirs()
        // Other ways would quietly copy a file from one drive of a computer to another.
        return try { Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE); true } catch (_: IOException) { false }
    }
    /** Also between the app's own storage and the shared one, where a file can't just get another name. */
    fun move(from: File, to: File) {
        to.parentFile?.mkdirs()
        if (from.renameTo(to)) return
        if (from.isDirectory) {
            to.mkdirs()
            for (child in from.listFiles().orEmpty()) move(child, File(to, clean(child.name)))
            from.delete()
        } else {
            // In large pieces: Java's own way takes 8 KB at a time, and each one is a trip through the shared storage. Half a file is worth nothing.
            try { copy(from, to) {} } catch (e: Throwable) {
                if (from.exists()) to.delete()
                throw if (e is IOException && ("ENOSPC" in e.toString() || "No space" in e.toString())) OutOfSpace() else e
            }
            from.delete()
        }
    }
    /** Copies piece by piece and tells how many bytes each time. Whoever is told can stop it by throwing something. Everything stays as old as it was. */
    fun copy(from: File, to: File, arrived: (Long) -> Unit) {
        if (from.isDirectory) {
            if (!to.isDirectory && !to.mkdirs()) throw AppError("The folder couldn't be made here.")
            // Two names here can be one and the same on a memory card, and some aren't allowed there.
            for (child in from.listFiles() ?: throw AppError("“${from.name}” couldn't be read.")) copy(child, unique(child.name, to), arrived)
        } else from.inputStream().use { input -> to.outputStream().use { output ->
            val block = ByteArray(1 shl 18)
            while (true) { val count = input.read(block); if (count < 0) break; output.write(block, 0, count); arrived(count.toLong()) }
        } }
        to.setLastModified(from.lastModified())
    }
    fun copy(from: File, to: File) { if (from.isDirectory) from.copyRecursively(to, true) else { to.parentFile?.mkdirs(); Files.copy(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING) } }
}

/** For cache folders: short, and the same for the same name. */
fun hash(name: String): String = java.security.MessageDigest.getInstance("SHA-256").digest(name.encodeToByteArray()).take(12).joinToString("") { "%02x".format(it) }

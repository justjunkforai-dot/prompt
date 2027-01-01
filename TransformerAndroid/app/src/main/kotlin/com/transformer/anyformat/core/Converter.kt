package com.transformer.anyformat.core

import android.graphics.Bitmap
import java.io.File
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore

data class TargetGroup(val title: String, val formats: List<String>)
@Suppress("EnumEntryName") enum class Quality(val title: String) { small("Small"), balanced("Balanced"), best("Best") }
data class ConvertOptions(val quality: Quality = Quality.balanced, /** Opens the file. */ val password: String? = null, /** Locks what's made. */ val newPassword: String? = null)

/** Files can be broken in more ways than anyone thinks of. Whatever a reader trips over becomes a sentence people understand. */
inline fun <T> reading(file: File, body: () -> T): T {
    val damaged = "“${file.name}” couldn't be read. It may be damaged."
    try { return body() } catch (e: CancellationException) { throw e } catch (e: java.io.FileNotFoundException) { throw e }
    catch (e: java.io.IOException) { throw if ("ENOSPC" in e.toString() || "No space" in e.toString()) OutOfSpace() else if (e is java.util.zip.ZipException || e is java.io.EOFException || e.message == null) AppError(damaged) else e }
    catch (_: RuntimeException) { throw AppError(damaged) } catch (_: StackOverflowError) { throw AppError(damaged) }
}

/** What can become what, and how. */
object Converter {
    private val tables = listOf("xlsx", "csv", "tsv", "ods", "sql")
    private const val ARCHIVES = "Archives"
    private const val RAW = "Raw bytes as text"
    private const val ALOUD = "Read aloud"
    private const val ANIMATIONS = "Animations"
    /** Pictures only an iPhone opens. */
    private val foreignPictures = setOf("jxl", "astc", "ktx")

    fun groups(kind: FileKind, file: File): List<TargetGroup> {
        val ext = file.extension.lowercase()
        val pictures = TargetGroup("Pictures", Images.targets)
        val documents = TargetGroup("Documents", listOf("pdf") + Writers.targets + "pptx")
        val sheets = TargetGroup("Tables", tables)
        val animation = TargetGroup(ANIMATIONS, Media.animationTargets)
        val audio = TargetGroup("Audio", Media.audioTargets)
        val speech = TargetGroup(ALOUD, listOf("mp3", "m4a", "wav", "ogg", "flac"))
        val archives = TargetGroup(ARCHIVES, Archive.writable.filter { kind != FileKind.FOLDER || it !in Archive.singleFile })
        val out: List<TargetGroup> = when (kind) {
            FileKind.FOLDER -> return listOf(archives)
            FileKind.IMAGE -> if (ext in foreignPictures) emptyList() else listOfNotNull(if (Images.isAnimated(file)) animation else null, pictures,
                // The words in a picture can't be read on Android, so it only becomes what can show it.
                TargetGroup("Documents", listOf("pdf") + Writers.targets.filter { it in Writers.withPictures } + "pptx"), TargetGroup("Video", Media.videoTargets))
            FileKind.VIDEO -> listOf(TargetGroup("Video", Media.videoTargets), animation, audio, TargetGroup("Still picture", Images.targets))
            FileKind.AUDIO -> listOf(audio, TargetGroup("Video with sound wave", Media.videoTargets - setOf("y4m", "mjpeg")), TargetGroup("Picture of the sound wave", listOf("png", "jpg", "webp")))
            FileKind.PDF -> listOf(TargetGroup("Documents", Writers.targets + "pptx"), pictures, speech)
            FileKind.DOCUMENT, FileKind.TEXT -> listOf(documents, pictures, sheets, speech)
            FileKind.TABLE -> listOf(TargetGroup("Tables", listOf("xlsx", "csv", "tsv", "json", "ods", "sql", "xml", "yaml")), TargetGroup("Documents", listOf("pdf", "docx", "html", "md", "txt", "rtf", "odt")), pictures)
            FileKind.DATA -> listOf(TargetGroup("Data", Structured.targets), sheets, TargetGroup("Documents", listOf("pdf", "docx", "html", "txt", "rtf", "md")), pictures)
            FileKind.SUBTITLE -> listOf(TargetGroup("Subtitles", listOf("srt", "vtt", "ass")), documents)
            // Alembic files hold films made of triangles, and only Apple's library opens them.
            FileKind.MODEL -> if (ext !in Models.readable) emptyList() else listOf(TargetGroup("3D models", Models.targets), TargetGroup("Pictures", listOf("png", "jpg", "webp")))
            FileKind.FONT -> listOf(TargetGroup("Sample sheet", listOf("pdf", "png", "jpg")))
            FileKind.ARCHIVE -> listOf(archives, TargetGroup("Pictures inside, as one document", listOf("pdf", "pptx")), TargetGroup("List of contents", listOf("txt", "csv", "json")))
            FileKind.OTHER -> listOf(TargetGroup("Readable text inside", listOf("txt", "pdf", "docx")))
        } + (if (kind == FileKind.ARCHIVE) emptyList() else listOf(archives)) + TargetGroup(RAW, listOf("b64", "hex"))
        // Turning a file into what it already is would be pointless, except to make it smaller.
        val own = mapOf("jpeg" to "jpg", "tif" to "tiff", "htm" to "html", "yml" to "yaml", "markdown" to "md")[ext] ?: ext
        val keep = kind in setOf(FileKind.IMAGE, FileKind.VIDEO, FileKind.AUDIO)
        return out.map { group -> TargetGroup(group.title, group.formats.filter { keep || it != own }) }.filter { it.formats.isNotEmpty() }
    }

    fun fileExtension(format: String): String = when (format) { "alac" -> "m4a"; "hex" -> "hex.txt"; "b64" -> "b64.txt"; else -> format }

    // MARK: Converting

    /** Writes the result into [folder] and returns the new files. Not for the main thread. */
    suspend fun convert(file: File, kind: FileKind, format: String, group: String, options: ConvertOptions, folder: File, progress: (Double) -> Unit): List<File> = reading(file) { made(file, kind, format, group, options, folder, progress) }

    private suspend fun made(file: File, kind: FileKind, format: String, group: String, options: ConvertOptions, folder: File, progress: (Double) -> Unit): List<File> {
        val name = Paths.stem(file.name)
        val output = File(folder, "$name.${fileExtension(format)}")
        when (group) {
            ARCHIVES -> {
                if (kind != FileKind.ARCHIVE) {
                    // "photo.jpg.gz" is how the formats for a single file remember its name.
                    val target = if (format in Archive.singleFile) File(folder, "${file.name}.$format") else output
                    Archive.create(target, listOf(file), format, options.newPassword, progress)
                    return listOf(target)
                }
                // Unpacked, then packed again in the new format.
                val contents = Paths.temporary()
                if (Archive.extract(file, contents, options.password) { progress(it / 2) } != null) throw damaged
                val items = contents.listFiles().orEmpty().sortedBy { it.name }
                if (items.isEmpty()) throw AppError("This archive is empty.")
                // "gz" and its like hold one file. For more, tar.gz is what people mean.
                val bundle = format in Archive.singleFile && (items.size > 1 || items[0].isDirectory)
                val target = if (bundle) File(folder, "$name.tar.$format") else output
                Archive.create(target, items, if (bundle) "tar.$format" else format, options.newPassword) { progress(0.5 + it / 2) }
                return listOf(target)
            }
            RAW -> { dump(file, format == "hex", output, progress); return listOf(output) }
            ALOUD -> { Voice.speak(richDoc(file, kind, options, pictures = false).text(), output, format, options.quality, progress); return listOf(output) }
        }

        when (kind) {
            FileKind.IMAGE -> {
                // Keeps moving. "Pictures" gives the first moment.
                if (group == ANIMATIONS) { Media.convert(moving(file), output, format, options.quality, progress); return listOf(output) }
                if (format in Media.videoTargets) {
                    if (Images.isAnimated(file)) Media.convert(moving(file), output, format, options.quality, progress)
                    else {
                        val still = File(Paths.temporary(), "still.png")
                        Images.write(Images.pages(file).open(0), still, "png", Quality.best)
                        Media.imageToVideo(still, output, format, options.quality, progress)
                    }
                    return listOf(output)
                }
                if (format in Writers.targets) {
                    val pages = Images.pages(file)
                    val doc = RichDoc(name)
                    for (i in 0 until pages.count) doc.blocks += pictureBlock(file, pages.open(i))
                    doc.write(output, format)
                    return listOf(output)
                }
                val asItIs = if (format == "pdf") Images.asItIs(file) else null
                if (asItIs != null) { Images.pdf(1, output) { asItIs }; return listOf(output) }
                return fromImages(Images.pages(file), name, format, folder, options, progress)
            }
            FileKind.VIDEO, FileKind.AUDIO -> {
                if ("icture" in group) {
                    val png = File(Paths.temporary(), "frame.png")
                    Media.poster(file, png)
                    Images.write(Images.load(png)[0], output, format, options.quality)
                } else Media.convert(file, output, format, options.quality, progress)
                return listOf(output)
            }
            FileKind.PDF -> {
                if (format in Images.targets || format == "pptx") return Pdf.open(file, options.password).use { pdf -> fromImages(pages(pdf, options), name, format, folder, options, progress, true) }
                richDoc(file, kind, options, progress, format in Writers.withPictures).write(output, format)
                return listOf(output)
            }
            FileKind.SUBTITLE -> if (format in setOf("srt", "vtt", "ass")) { Media.ffmpeg(listOf("-i", file.path, output.path)); return listOf(output) }
            FileKind.MODEL -> {
                val model = Models.read(file)
                if (format in setOf("png", "jpg", "webp")) Images.write(Models.draw(model), output, format, options.quality) else Models.write(model, output, format)
                return listOf(output)
            }
            FileKind.FONT -> {
                if (format == "pdf") { Paper.fontSheet(file, output); return listOf(output) }
                val sheet = Bitmap.createBitmap(595 * 3, 842 * 3, Bitmap.Config.ARGB_8888).apply { eraseColor(-1); setHasAlpha(false) }
                Paper.fontPage(Fonts.read(file)[0], android.graphics.Canvas(sheet).apply { scale(3f, 3f) })
                Images.write(sheet, output, format, options.quality)
                return listOf(output)
            }
            FileKind.ARCHIVE -> return fromArchive(file, name, output, format, options, progress)
            FileKind.TABLE, FileKind.DATA -> {
                // Asked before reading: a JSON file with a typo should still become a PDF.
                if (format in tables || kind == FileKind.TABLE && format in Tables.targets) {
                    val sheets = sheets(file, kind) ?: throw AppError("This file has no list of records in it, so it can't become a table.")
                    when (format) {
                        "xml", "yaml" -> Structured.write(sheets.reversed().associate { it.name to mapOf("row" to Tables.records(it)) }.let { m -> m.keys.reversed().associateWith { m[it] } }, output, format)
                        "html", "md", "txt" -> tableDoc(sheets, name).write(output, format)
                        else -> return Tables.write(sheets, folder, name, format)
                    }
                    return listOf(output)
                }
                if (kind == FileKind.DATA && format in Structured.targets) { Structured.write(Structured.read(file), output, format); return listOf(output) }
            }
            else -> {}
        }

        // Everything left is some kind of text: documents, programs, tables as documents, unknown files.
        if (format == "pdf") { documentPDF(file, kind, options, output); return listOf(output) }
        if (format in Images.targets || format == "pptx") {
            val paper = File(Paths.temporary(), "document.pdf")
            documentPDF(file, kind, options, paper)
            return Pdf.open(paper).use { pdf -> fromImages(pages(pdf, options), name, format, folder, options, progress, true) }
        }
        val doc = richDoc(file, kind, options)
        if (format in tables) {
            val found = doc.tables
            val sheets = if (found.isEmpty()) listOf(Sheet(name, doc.text().trimEnd('\n').split('\n').map { it.split('\t') })) else found.mapIndexed { i, rows -> Sheet(if (found.size == 1) name else "Table ${i + 1}", rows) }
            return Tables.write(sheets, folder, name, format)
        }
        doc.write(output, format)
        return listOf(output)
    }

    /** Joins pictures, PDFs and documents into a single PDF. */
    suspend fun combine(files: List<File>, target: File, progress: (Double) -> Unit) {
        val folder = Paths.temporary()
        val parts = ArrayList<File>()
        val total = files.size.coerceAtLeast(1) * 1.1
        var i = 0
        while (i < files.size) {
            val file = files[i]
            val part = File(folder, "${parts.size}.pdf")
            when (val kind = FileKind.detect(file)) {
                FileKind.PDF -> { Pdf.open(file).close(); parts += file; i++ }
                FileKind.IMAGE -> {
                    // Pictures in a row go into one file, however many they are.
                    var last = i + 1
                    while (last < files.size && FileKind.detect(files[last]) == FileKind.IMAGE) last++
                    pictures(files.subList(i, last), part) { progress((i + it * (last - i)) / total) }
                    parts += part
                    i = last
                }
                FileKind.VIDEO, FileKind.AUDIO, FileKind.ARCHIVE, FileKind.FOLDER, FileKind.MODEL -> throw AppError("“${file.name}” can't be part of a PDF. Choose pictures, PDFs and documents.")
                else -> { documentPDF(file, kind, ConvertOptions(), part); parts += part; i++ }
            }
            progress(i / total)
        }
        currentCoroutineContext().ensureActive()
        if (parts.size == 1 && parts[0].parentFile == folder) Paths.move(parts[0], target) else Pdf.join(parts, target)
        progress(1.0)
    }

    // MARK: Pictures

    private fun pixels(quality: Quality) = when (quality) { Quality.small -> 1200; Quality.balanced -> 2200; Quality.best -> 3500 }
    private fun pages(pdf: Pdf, options: ConvertOptions) = Images.Pages(pdf.pageCount) { pdf.page(it, pixels(options.quality)) }

    /** What FFmpeg can play: animated WebP files have to be taken apart for it. */
    private suspend fun moving(file: File): File = if (file.extension.lowercase() == "webp") WebpFrames.unpack(file, Paths.temporary()) else file

    /** A photo stays as it is, everything else goes in without losing anything. */
    private fun pictureBlock(file: File, bitmap: Bitmap): RichDoc.Block.Picture {
        Images.asItIs(file)?.let { bitmap.recycle(); return it }
        val isPhoto = file.extension.lowercase() in setOf("jpg", "jpeg", "heic", "heif", "avif", "dng", "cr2", "cr3", "nef", "arw", "orf", "rw2", "raf", "pef", "srw")
        if (isPhoto) return Images.page(bitmap)
        return RichDoc.Block.Picture(Images.png(bitmap), true, bitmap.width, bitmap.height).also { bitmap.recycle() }
    }

    /** All pages of all files in one PDF, opened one at a time: a comic has hundreds. */
    private suspend fun pictures(files: List<File>, target: File, progress: (Double) -> Unit) {
        val places = ArrayList<Pair<File, Int>>()
        for (file in files) { val count = if (file.extension.lowercase() in setOf("tif", "tiff")) Images.pages(file).count else 1; repeat(count) { places += file to it } }
        Images.pdf(places.size, target) { n -> progress(n.toDouble() / places.size); page(places[n]) }
    }
    private suspend fun page(place: Pair<File, Int>): RichDoc.Block.Picture {
        currentCoroutineContext().ensureActive()
        val (file, n) = place
        return Images.asItIs(file) ?: try { Images.page(Images.pages(file).open(n)) } catch (e: CancellationException) { throw e } catch (e: AppError) { throw AppError("“${file.name}” couldn't be read.") }
    }

    /** [several]: a few of these pages fit into memory at once. */
    private suspend fun fromImages(pages: Images.Pages, name: String, format: String, folder: File, options: ConvertOptions, progress: (Double) -> Unit, several: Boolean = false): List<File> {
        val output = File(folder, "$name.$format")
        suspend fun flat(n: Int): RichDoc.Block.Picture { currentCoroutineContext().ensureActive(); progress(n.toDouble() / pages.count); return Images.page(pages.open(n)) }
        if (format == "pdf") { Images.pdf(pages.count, output, ::flat); return listOf(output) }
        if (format == "pptx") { Slides.write(pages.count, output, ::flat); return listOf(output) }
        fun place(n: Int) = if (pages.count == 1) output else File(folder, "%s %03d.%s".format(java.util.Locale.ROOT, name, n + 1, format))
        // Drawing a page is quick, packing it isn't. So while the next one is drawn, those before it are still being saved. What goes through FFmpeg or the phone's video encoder has to wait for its turn anyway.
        if (several && pages.count > 1 && format in setOf("png", "jpg", "webp")) return coroutineScope {
            val room = Semaphore(3)
            val done = AtomicInteger()
            List(pages.count) { n ->
                room.acquire()
                val bitmap = pages.open(n)
                async(Dispatchers.Default) {
                    try { Images.write(bitmap, place(n), format, options.quality) } finally { bitmap.recycle(); room.release() }
                    progress(done.incrementAndGet().toDouble() / pages.count)
                    place(n)
                }
            }.awaitAll()
        }
        return List(pages.count) { n ->
            currentCoroutineContext().ensureActive()
            val target = place(n)
            val bitmap = pages.open(n)
            Images.write(bitmap, target, format, options.quality)
            bitmap.recycle()
            progress((n + 1.0) / pages.count)
            target
        }
    }

    // MARK: Documents

    /** Lines in a PDF are just pieces of text with a place. Where one ends early, so does the paragraph. */
    fun paragraphs(lines: List<String>, full: Double = full(lines)): List<String> {
        val out = ArrayList<String>()
        var now = ""
        for (raw in lines) {
            val line = raw.trim()
            // An empty line ends a paragraph, and so does a bullet on the next one.
            if (now.isNotEmpty() && (line.isEmpty() || line[0] in "•◦▪‣")) { out += now; now = "" }
            if (line.isEmpty()) continue
            now = if (now.isEmpty()) line else if (now.endsWith("-") || now.endsWith("\u00AD")) now.dropLast(1) + line else "$now $line"
            if (line.length < full) { out += now; now = "" }
        }
        if (now.isNotEmpty()) out += now
        return out
    }
    private fun full(lines: List<String>): Double = lines.map { it.trim().length }.filter { it > 0 }.sorted().let { if (it.isEmpty()) 0.0 else it[((it.size - 1) * 0.9).toInt()] * 0.75 }

    /** [pictures]: pages without words come as pictures, for formats that can show them. */
    suspend fun richDoc(file: File, kind: FileKind, options: ConvertOptions = ConvertOptions(), progress: (Double) -> Unit = {}, pictures: Boolean = true): RichDoc = reading(file) {
        val name = Paths.stem(file.name)
        if (kind == FileKind.PDF) return@reading Pdf.open(file, options.password).use { pdf ->
            val doc = RichDoc(name)
            val all = List(pdf.pageCount) { n -> currentCoroutineContext().ensureActive(); progress((n + 1.0) / pdf.pageCount * 0.8); pdf.lines(n) }
            // The size most letters have. What's much bigger is a heading.
            val sizes = HashMap<Int, Int>()
            for (line in all.flatten()) sizes.merge((line.size * 2).toInt(), line.text.length, Int::plus)
            val usual = (sizes.maxByOrNull { it.value }?.key ?: 0) / 2.0
            for ((n, lines) in all.withIndex()) {
                currentCoroutineContext().ensureActive()
                if (n > 0) doc.blocks += RichDoc.Block.Rule
                if (lines.sumOf { it.text.length } < 8 && pictures) { doc.blocks += Images.page(pdf.page(n, 1800)); progress(0.8 + 0.2 * n / all.size); continue }
                fun level(line: Pdf.Line) = if (usual <= 0 || line.text.length > 150 || line.size < usual * 1.25) 0 else if (line.size >= usual * 1.7) 1 else 2
                val full = full(lines.map { it.text })
                var i = 0
                while (i < lines.size) {
                    val level = level(lines[i])
                    var last = i
                    while (last < lines.size && level(lines[last]) == level) last++
                    val part = lines.subList(i, last).map { it.text }
                    if (level > 0) doc.blocks += RichDoc.Block.Heading(level, RichDoc.plain(part.filter { it.isNotEmpty() }.joinToString(" "))) else for (p in paragraphs(part, full)) doc.blocks += RichDoc.Block.Paragraph(RichDoc.plain(p))
                    i = last
                }
            }
            if (doc.isEmpty) throw AppError("No text was found in this PDF.")
            doc
        }
        if (kind == FileKind.IMAGE) return@reading RichDoc(name).apply { for (bitmap in Images.load(file)) blocks += pictureBlock(file, bitmap) }
        if (kind == FileKind.TABLE) sheets(file, kind)?.let { return@reading tableDoc(it, name) }
        RichDoc.read(file, kind)?.let { return@reading it }
        val text = readableText(file)
        if (text.isEmpty()) throw AppError("There is no readable text in this file.")
        RichDoc(name, listOf(RichDoc.Block.Code(text)))
    }

    private fun tableDoc(sheets: List<Sheet>, name: String) = RichDoc(name, sheets.flatMap { sheet ->
        (if (sheets.size > 1) listOf(RichDoc.Block.Heading(2, RichDoc.plain(sheet.name))) else emptyList()) + RichDoc.Block.Table(sheet.rows.filter { it.isNotEmpty() })
    })

    suspend fun sheets(file: File, kind: FileKind): List<Sheet>? = reading(file) {
        if (kind == FileKind.DATA) Structured.table(Structured.read(file), Paths.stem(file.name))?.let(::listOf)
        else Tables.read(file) ?: if (kind == FileKind.TABLE) throw AppError("No table could be read from this file.") else null
    }

    suspend fun documentPDF(file: File, kind: FileKind, options: ConvertOptions, target: File) {
        val ext = file.extension.lowercase()
        if (kind == FileKind.DOCUMENT) {
            if (ext in setOf("pptx", "ppsx", "ppt", "odp")) return Paper.write(SlideShow.read(file), target)
            // The web engine knows best how a page should look. When it can't, the words and pictures still get there.
            if (ext in setOf("html", "htm", "xhtml") && WebRenderer.isThere) try { return WebRenderer.pdf(file, target) } catch (_: AppError) {}
        }
        Paper.write(richDoc(file, kind, options), target)
    }

    /** Runs of letters, like the Unix tool "strings". */
    fun readableText(file: File): String {
        val out = StringBuilder()
        val run = StringBuilder()
        file.inputStream().buffered().use { input ->
            repeat(20 shl 20) {
                val b = input.read()
                if (b in 32..126 || b == 9) { run.append(b.toChar()); return@repeat }
                if (run.length >= 6) out.append(run).append('\n')
                run.setLength(0)
                if (b < 0) return@use
            }
        }
        if (run.length >= 6) out.append(run)
        return out.toString().trimEnd('\n')
    }

    private suspend fun dump(file: File, hex: Boolean, target: File, progress: (Double) -> Unit) {
        val size = file.length()
        if (size > 200 shl 20) throw AppError("Files over 200 MB are too large for this.")
        file.inputStream().buffered(1 shl 16).use { input ->
            target.outputStream().buffered(1 shl 16).use { out ->
                val width = if (hex) 16 else 57  // 57 bytes are 76 letters
                val row = ByteArray(width)
                var offset = 0L
                while (true) {
                    if (offset % (width * 4096L) == 0L) { currentCoroutineContext().ensureActive(); progress(offset.toDouble() / maxOf(1, size)) }
                    var n = 0
                    while (n < width) { val r = input.read(row, n, width - n); if (r < 0) break; n += r }
                    if (n == 0) break
                    out.write(if (hex) hexRow(row.copyOf(n), offset, 16).toByteArray(Charsets.US_ASCII) else Base64.getEncoder().encode(if (n == width) row else row.copyOf(n)))
                    out.write(10)
                    offset += n
                }
            }
        }
    }

    /** "00000010  48 65 6c 6c 6f  Hello" */
    fun hexRow(row: ByteArray, offset: Long, width: Int): String {
        val digits = "0123456789abcdef"
        return buildString {
            for (shift in 28 downTo 0 step 4) append(digits[(offset shr shift).toInt() and 15])
            append("  ")
            for (b in row) append(digits[b.toInt() shr 4 and 15]).append(digits[b.toInt() and 15]).append(' ')
            append("   ".repeat(width - row.size)).append(' ')
            for (b in row) append(if (b in 32..126) b.toInt().toChar() else '.')
        }
    }

    // MARK: Archives

    /** Converting would quietly lose files, so it stops instead. */
    private val damaged get() = AppError("Some files in this archive are damaged. Use Extract to rescue the good ones.")

    private suspend fun fromArchive(file: File, name: String, output: File, format: String, options: ConvertOptions, progress: (Double) -> Unit): List<File> {
        if (format in setOf("txt", "csv", "json")) {
            val rows = listOf(listOf("name", "size")) + Archive.list(file, options.password).map { listOf(it.path, if (it.size < 0) "" else it.size.toString()) }
            return Tables.write(listOf(Sheet(name, rows)), output.parentFile!!, name, format)
        }
        // Comic books, scans in a zip…
        val contents = Paths.temporary()
        if (Archive.extract(file, contents, options.password) { progress(it / 2) } != null) throw damaged
        val files = contents.walk().filter { it.isFile && FileKind.quick(it) == FileKind.IMAGE }.map { it to it.relativeTo(contents).path }.sortedWith { a, b -> natural(a.second, b.second) }.map { it.first }.toList()
        if (files.isEmpty()) throw AppError("There are no pictures inside this archive.")
        if (format == "pdf") pictures(files, output) { progress(0.5 + it / 2) }
        else Slides.write(files.size, output) { n -> progress(0.5 + 0.5 * n / files.size); page(files[n] to 0) }
        return listOf(output)
    }

    /** "Page 9" comes before "Page 10". */
    fun natural(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            if (a[i].isDigit() && b[j].isDigit()) {
                val x = a.substring(i).takeWhile { it.isDigit() }
                val y = b.substring(j).takeWhile { it.isDigit() }
                val nx = x.trimStart('0'); val ny = y.trimStart('0')
                if (nx.length != ny.length) return nx.length - ny.length
                nx.compareTo(ny).let { if (it != 0) return it }
                i += x.length; j += y.length
            } else {
                val order = a[i].lowercaseChar().compareTo(b[j].lowercaseChar())
                if (order != 0) return order
                i++; j++
            }
        }
        return (a.length - i) - (b.length - j)
    }
}

package com.transformer.anyformat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.transformer.anyformat.core.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.Collections
import java.util.zip.ZipFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Runs the app's real converters on real files and reads every result back. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = QuietApp::class)
abstract class EngineTest {
    /** Every word that was set on a page since the test began. */
    val words: MutableList<String> = Collections.synchronizedList(ArrayList())
    val spoken: MutableList<String> = Collections.synchronizedList(ArrayList())

    /** Android's PDF writer and voices are missing here. Pages become pictures, voices become tones, everything around them is real. */
    @Before fun standIns() {
        Paper.sheets = { PicturePages(it, words) }
        Voice.speaker = {
            object : Voice.Speaker {
                override val longest = 400
                override suspend fun say(text: String, wav: File) { spoken += text; wav.writeBytes(Samples.tone(0.3 + text.length / 100.0, 440.0)) }
                override fun close() {}
            }
        }
    }

    fun test(body: suspend CoroutineScope.() -> Unit) = runBlocking(Dispatchers.IO) { Paths.cleaningUp { body() } }

    suspend fun fixture(name: String, called: String = name): File = File(Paths.temporary(), called).also { File(System.getProperty("fixtures"), name).copyTo(it) }
    suspend fun file(name: String, data: ByteArray) = File(Paths.temporary(), name).apply { writeBytes(data) }
    suspend fun file(name: String, text: String) = file(name, text.encodeToByteArray())

    fun drawing(width: Int = 320, height: Int = 200): Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
        val c = Canvas(this)
        c.scale(width / 320f, height / 200f)
        c.drawColor(Color.WHITE)
        c.drawRect(0f, 150f, 320f, 200f, Paint().apply { color = Color.RED })
        c.drawText("HELLO WORLD", 20f, 90f, Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 38f; typeface = Typeface.DEFAULT_BOLD; color = Color.BLACK })
    }
    suspend fun photo() = file("photo.jpg", ByteArrayOutputStream().also { drawing().compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray())
    suspend fun video() = File(Paths.temporary(), "clip.mp4").also { Media.ffmpeg(listOf("-filter_complex", "testsrc=s=321x241:d=2,scale=320:240[v];sine=d=2[a]", "-map", "[v]", "-map", "[a]", "-c:v", "mpeg4", "-pix_fmt", "yuv420p", "-c:a", "aac", it.path)) }
    suspend fun sound() = file("tone.wav", Samples.tone(2.0, 440.0))
    /** A folder with a strange name in it and another folder. */
    suspend fun folder(): File = File(Paths.temporary(), "Stuff").apply {
        File(this, "inner").mkdirs()
        File(this, "日本 é.txt").writeText("hello")
        File(this, "inner/data.bin").writeBytes(ByteArray(300_000) { (it * 31 shr 3).toByte() })
    }

    suspend fun convert(file: File, format: String, group: String, options: ConvertOptions = ConvertOptions(), kind: FileKind = FileKind.detect(file)): List<File> = Converter.convert(file, kind, format, group, options, Paths.temporary()) {}

    /** Converts into everything offered, collecting all failures instead of stopping at the first. */
    suspend fun everything(file: File, kind: FileKind, skip: Set<String> = emptySet()) {
        assertEquals("wrong kind for ${file.name}", kind, FileKind.detect(file))
        val kept = File(File(System.getProperty("documents")!!).parentFile, "results/${file.name}").apply { deleteRecursively(); mkdirs() }
        val failures = ArrayList<String>()
        var count = 0
        for (group in Converter.groups(kind, file)) if (group.title !in skip) for (format in group.formats) {
            count++
            try {
                val made = convert(file, format, group.title, kind = kind)
                if (made.isEmpty()) throw AppError("nothing made")
                // For a second opinion from other programs: LibreOffice, ffprobe and so on.
                for (m in made.take(3)) m.copyTo(File(kept, group.title.take(4) + "-" + m.name), true)
                for (m in made) verify(m, format, group.title, file)
            } catch (e: Throwable) { failures += "${group.title}/$format: ${e.told} (${e.stackTrace.firstOrNull { "transformer" in it.className }})" }
        }
        println("CHECKED ${file.name}: $count formats, ${failures.size} failed")
        assertTrue("${file.name} → " + failures.joinToString("\n   "), failures.isEmpty())
    }

    private fun need(ok: Boolean, why: String) { if (!ok) throw AppError(why) }
    private suspend fun verify(file: File, format: String, group: String, source: File) {
        need(file.length() > 0, "empty file")
        when {
            group == "Archives" -> { need(Archive.list(file).isNotEmpty(), "empty archive"); val out = Paths.temporary(); need(Archive.extract(file, out) == null, "damaged"); need(out.walk().any { it.isFile && it.length() > 0 }, "nothing inside") }
            group == "Raw bytes as text" -> need((if (format == "b64") Base64.getMimeDecoder().decode(file.readText()) else file.readLines().flatMap { it.drop(10).take(48).trim().split(' ') }.map { it.toInt(16).toByte() }.toByteArray()).contentEquals(source.readBytes()), "other bytes")
            group == "Animations" -> need(Images.isAnimated(file), "stands still")
            // Drawing it needs a phone.
            format == "svg" && !WebRenderer.isThere -> need("base64," in file.readText(), "no picture inside")
            format in Images.targets -> { val image = Images.load(file)[0]; need(image.width >= 16 && image.height >= 16, "bad size ${image.width}x${image.height}"); need(!isPlain(image), "nothing in the picture") }
            format in Media.videoTargets || format in Media.audioTargets -> { val info = Native.probe(file.path) ?: throw AppError("can't be opened"); need(if (format in Media.audioTargets) info.hasAudio else info.hasVideo, "missing stream"); need(info.duration > 0.2 || info.duration <= 0, "too short: ${info.duration}") }
            else -> when (format) {
                "pdf" -> need(Pdf.open(file).use { it.pageCount } > 0, "no pages")
                "docx", "odt", "epub", "rtf", "html", "md", "fb2" -> need(!Converter.richDoc(file, FileKind.DOCUMENT).isEmpty, "reads back empty")
                "pptx" -> need(SlideShow.read(file).slides.isNotEmpty(), "no slides")
                "xlsx", "ods", "csv", "tsv" -> need(Tables.read(file)?.firstOrNull()?.rows?.isNotEmpty() == true, "reads back empty")
                "json", "yaml", "plist" -> Structured.read(file)
                "xml" -> XNode.parse(file.readBytes())
                "usdz", "obj", "stl", "ply", "usdc", "usda" -> need(Models.read(file).count == Models.read(source).count, "lost triangles")
                "sql" -> need("INSERT INTO" in file.readText(), "no rows")
                "tex" -> need("\\begin{document}" in file.readText(), "no document")
                "srt", "vtt" -> need("-->" in file.readText(), "no lines")
                "ass" -> need("Dialogue:" in file.readText(), "no lines")
            }
        }
    }
    /** All one colour: something went wrong that nobody complained about. */
    private fun isPlain(b: Bitmap): Boolean { val first = b.getPixel(0, 0); for (y in 0 until b.height step maxOf(1, b.height / 60)) for (x in 0 until b.width step maxOf(1, b.width / 60)) if (b.getPixel(x, y) != first) return false; return true }

    companion object { fun entries(zip: File): List<String> = ZipFile(zip).use { z -> z.entries().asSequence().map { it.name }.toList() } }
}

/** Pages as pictures in a PDF, and a note of all words on them. */
private class PicturePages(val target: File, val words: MutableList<String>) : Paper.Sheets {
    private val pages = ArrayList<RichDoc.Block.Picture>()
    private var page: Bitmap? = null
    override fun begin(width: Int, height: Int): Canvas = Listening(Bitmap.createBitmap(width * 2, height * 2, Bitmap.Config.ARGB_8888).also { it.eraseColor(-1); page = it }, words).apply { scale(2f, 2f) }
    override fun end() { pages += Images.page(page!!) }
    override fun finish() = runBlocking { Images.pdf(pages.size, target) { pages[it] } }
    override fun close() {}

    private class Listening(bitmap: Bitmap, val words: MutableList<String>) : Canvas(bitmap) {
        override fun drawText(text: String, x: Float, y: Float, paint: Paint) { words += text; super.drawText(text, x, y, paint) }
        override fun drawText(text: CharSequence, start: Int, end: Int, x: Float, y: Float, paint: Paint) { words += text.substring(start, end); super.drawText(text, start, end, x, y, paint) }
        override fun drawTextRun(text: CharArray, index: Int, count: Int, contextIndex: Int, contextCount: Int, x: Float, y: Float, isRtl: Boolean, paint: Paint) { words += String(text, index, count); super.drawTextRun(text, index, count, contextIndex, contextCount, x, y, isRtl, paint) }
        override fun drawTextRun(text: CharSequence, start: Int, end: Int, contextStart: Int, contextEnd: Int, x: Float, y: Float, isRtl: Boolean, paint: Paint) { words += text.substring(start, end); super.drawTextRun(text, start, end, contextStart, contextEnd, x, y, isRtl, paint) }
    }
}

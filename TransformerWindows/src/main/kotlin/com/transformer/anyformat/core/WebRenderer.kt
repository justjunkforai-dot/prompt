package com.transformer.anyformat.core

import android.graphics.Bitmap
import com.transformer.anyformat.pc.Web
import com.transformer.anyformat.pc.isOn
import com.transformer.anyformat.pc.text
import java.io.File
import java.util.Base64
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Data
import org.jetbrains.skia.Image
import org.jetbrains.skia.svg.SVGDOM
import org.jetbrains.skia.svg.SVGLength
import org.jetbrains.skia.svg.SVGLengthUnit

/** The web engine of Windows, without a window: it prints pages and draws SVG. Nothing comes from the internet, no scripts run. */
object WebRenderer {
    private val web = Web("paper", 180_000) { File(Paths.caches, "paper") }
    /** Windows brings it along, but some people take it out. Not on the main thread. */
    val isThere: Boolean get() = Web.version != null

    /** Where the engine finds the files of a document. Nobody else can. */
    internal const val HOME = "https://document.transformer/"
    internal fun address(name: String) = HOME + java.net.URLEncoder.encode(name, "UTF-8").replace("+", "%20")

    /** A document in the engine, loaded and ready to be drawn. [width] and [height] are in the page's own pixels, and every one of them becomes [scale] real ones. Close it after use. */
    internal suspend fun open(file: File, width: Int, height: Int, scale: Double = 1.0, isClear: Boolean = false, hears: (String, JsonObject) -> Unit = { _, _ -> }): Web.View {
        val loaded = CompletableDeferred<Unit>()
        val view = web.open({ what, more ->
            if (what == "finish") { if (more.isOn("ok")) loaded.complete(Unit) else loaded.completeExceptionally(AppError("This document couldn't be drawn.")) }
            if (what == "gone" || what == "closed") loaded.completeExceptionally(AppError("This document is too large to open on this PC."))
            hears(what, more)
        }) { put("w", (width * scale).roundToInt()); put("h", (height * scale).roundToInt()); put("scale", scale); put("folder", file.absoluteFile.parent); put("clear", isClear) }
        try {
            view.tell("go") { put("address", address(file.name)) }
            try { withTimeout(90_000) { loaded.await() } } catch (_: TimeoutCancellationException) { throw AppError("Opening this document took too long.") }
            // "Finished" means loaded. Letters of its own may take a moment longer.
            for (turn in 1..15) { if ((view.run("document.fonts ? document.fonts.status : 'loaded'") as? JsonPrimitive)?.content != "loading") break; delay(100) }
            return view
        } catch (problem: Throwable) { view.close(); throw problem }
    }
    /** What the page looks like right now. */
    internal suspend fun picture(view: Web.View, isJpeg: Boolean): Image {
        val said = (view.ask("picture") { put("kind", if (isJpeg) "jpeg" else "png") } as? JsonPrimitive)?.content ?: throw AppError("This document couldn't be drawn.")
        return withContext(Dispatchers.Default) { Image.makeFromEncoded(Base64.getMimeDecoder().decode(said)) }
    }
    /** Runs [body] with a file that has [html] in it. */
    internal suspend fun <T> written(html: String, body: suspend (File) -> T): T {
        val folder = Paths.fresh()
        try { return body(File(folder, "page.html").also { withContext(Dispatchers.IO) { it.writeText("\uFEFF" + html) } }) } finally { folder.deleteRecursively() }
    }

    suspend fun pdf(file: File, target: File) {
        val view = open(file, 794, 1123)
        // Somewhere with a short name: not every part of Windows knows long ones.
        val draft = File(Paths.caches, "print-${System.nanoTime()}.pdf")
        try {
            view.ask("print", 120) { put("target", draft.path); put("w", 8.27); put("h", 11.69); put("margin", 0.39) }
            if (draft.length() < 500) throw AppError("This document couldn't be drawn.")
            withContext(Dispatchers.IO) { target.delete(); Paths.move(draft, target) }
        } finally { view.close(); draft.delete() }
    }
    /** The same for a page that isn't a file. */
    suspend fun pdf(html: String, target: File) = written(html) { pdf(it, target) }

    // MARK: SVG

    suspend fun svg(file: File): Bitmap = withContext(Dispatchers.Default) {
        val data = file.readBytes().let { if (it.size > 2 && it[0] == 0x1F.toByte() && it[1] == 0x8B.toByte()) java.util.zip.GZIPInputStream(it.inputStream()).readBytes() else it }
        val root = XNode.parse(data)
        if (root?.name != "svg") throw AppError("This SVG drawing is damaged.")
        val (width, height) = size(root)
        if (width <= 0 || height <= 0) throw AppError("This SVG drawing is empty.")
        val scale = 2048 / maxOf(width, height)
        val w = maxOf(1, ceil(width * scale).roundToInt()); val h = maxOf(1, ceil(height * scale).roundToInt())
        // Both draw the same picture of a plain drawing, but one of them is there in no time.
        if (isPlain(root)) drawn(root, data, w, h)?.let { return@withContext it }
        if (isThere) try { return@withContext engine(data, w, h) } catch (e: CancellationException) { throw e } catch (_: AppError) {}
        drawn(root, data, w, h) ?: throw AppError("This SVG drawing couldn't be drawn.")
    }
    internal fun size(root: XNode): Pair<Double, Double> {
        fun number(s: String?) = if (s == null || '%' in s) null else s.trim().takeWhile { it.isDigit() || it == '.' }.toDoubleOrNull()
        val box = root["viewBox"].orEmpty().split(' ', ',').mapNotNull { it.toDoubleOrNull() }
        return (number(root["width"]) ?: box.getOrNull(2) ?: 300.0) to (number(root["height"]) ?: box.getOrNull(3) ?: 300.0)
    }

    private suspend fun engine(data: ByteArray, w: Int, h: Int): Bitmap = written("<!DOCTYPE html><html><head><style>html,body{margin:0;background:transparent;overflow:hidden}img{display:block;width:100vw;height:100vh}</style></head><body><img src=\"data:image/svg+xml;base64,${Base64.getEncoder().encodeToString(data)}\"></body></html>") { page ->
        val view = open(page, w, h, isClear = true)
        try {
            var bitmap = bitmap(picture(view, false), w, h)
            // The first look can come too early and find nothing.
            for (turn in 1..5) { if (!isEmpty(bitmap)) break; delay(100L * turn); bitmap = bitmap(picture(view, false), w, h) }
            bitmap
        } finally { view.close() }
    }
    private fun bitmap(image: Image, w: Int, h: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { Canvas(it.skia).drawImageRect(image, org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat())) }
    private fun isEmpty(bitmap: Bitmap): Boolean { val small = Bitmap.createScaledBitmap(bitmap, 64, 64, true); val p = IntArray(64 * 64); small.getPixels(p, 0, 64, 0, 0, 64, 64); return p.all { it == 0 } }

    /** Skia, which draws the app itself, knows simple drawings, too. */
    internal fun drawn(root: XNode, data: ByteArray, w: Int, h: Int): Bitmap? = runCatching {
        val drawing = SVGDOM(Data.makeFromBytes(data))
        val frame = drawing.root ?: return null
        val (width, height) = size(root)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap.skia)
        if (root["viewBox"] != null) { frame.width = SVGLength(w.toFloat(), SVGLengthUnit.PX); frame.height = SVGLength(h.toFloat(), SVGLengthUnit.PX); drawing.setContainerSize(w.toFloat(), h.toFloat()) }
        else { canvas.scale((w / width).toFloat(), (h / height).toFloat()); drawing.setContainerSize(width.toFloat(), height.toFloat()) }
        drawing.render(canvas)
        bitmap.takeUnless(::isEmpty)
    }.getOrNull()

    private val plain = setOf("svg", "g", "path", "rect", "circle", "ellipse", "line", "polyline", "polygon", "defs", "linearGradient", "radialGradient", "stop", "title", "desc", "metadata")
    private val styled = Regex("var\\(|calc\\(|url\\(['\"]?(?!#)|currentColor|context-|mix-blend|filter|mask|animation|transform\\s*:|marker|!important|[0-9](em|rem|ex|ch|vw|vh)\\b", RegexOption.IGNORE_CASE)
    /** Whether Skia knows everything in it. What it doesn't know it leaves out without a word. */
    internal fun isPlain(node: XNode): Boolean = when {
        node.name == XNode.TEXT -> true
        // What drawing programs write down for themselves isn't drawn.
        ':' in node.name && !node.name.startsWith("svg:") || node.name == "metadata" -> true
        node.name !in plain -> false
        node.attributes.any { (name, value) -> name in setOf("class", "filter", "mask", "transform-origin", "marker-start", "marker-mid", "marker-end", "mix-blend-mode", "paint-order", "vector-effect", "dx", "textPath", "systemLanguage", "requiredFeatures", "pathLength", "data") || styled.containsMatchIn(value) } -> false
        else -> node.children.all(::isPlain)
    }
}

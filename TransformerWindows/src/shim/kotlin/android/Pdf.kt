@file:Suppress("unused", "UNUSED_PARAMETER")
package android.graphics.pdf

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import java.awt.geom.AffineTransform
import java.io.OutputStream
import de.rototor.pdfbox.graphics2d.PdfBoxGraphics2D
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle

/** Android's own renderer. There's none here, and everybody who asks for it has another way. */
class PdfRenderer(file: ParcelFileDescriptor) : AutoCloseable {
    init { file.close(); throw java.io.IOException("Not here") }
    val pageCount = 0
    fun openPage(n: Int): Page = throw IllegalStateException()
    override fun close() {}
    class Page : AutoCloseable {
        val width = 0; val height = 0
        fun render(on: Bitmap, clip: Rect?, matrix: Matrix?, way: Int) {}
        override fun close() {}
        companion object { const val RENDER_MODE_FOR_DISPLAY = 1; const val RENDER_MODE_FOR_PRINT = 2 }
    }
}

/** Pages that are drawn like a picture and become a PDF, in which text stays text. */
class PdfDocument {
    class PageInfo private constructor(val pageWidth: Int, val pageHeight: Int, val pageNumber: Int) {
        class Builder(private val w: Int, private val h: Int, private val n: Int) { fun create() = PageInfo(w, h, n) }
    }
    class Page internal constructor(internal val page: PDPage, internal val pen: PdfBoxGraphics2D, val info: PageInfo) { val canvas: android.graphics.Canvas = PenCanvas(pen, info.pageWidth, info.pageHeight) }

    private val doc = PDDocument()
    private val fonts = Fonts(doc)
    fun startPage(info: PageInfo): Page {
        val page = PDPage(PDRectangle(info.pageWidth.toFloat(), info.pageHeight.toFloat()))
        doc.addPage(page)
        val pen = PdfBoxGraphics2D(doc, info.pageWidth.toFloat(), info.pageHeight.toFloat())
        pen.setFontTextDrawer(fonts)
        return Page(page, pen, info)
    }
    fun finishPage(page: Page?) {
        page ?: return
        page.pen.dispose()
        PDPageContentStream(doc, page.page).use { it.drawForm(page.pen.xFormObject) }
    }
    fun writeTo(out: OutputStream) = doc.save(out)
    fun close() = doc.close()
}

/** Fonts that Windows has, put into the document with only the letters it needs. What none of them has is drawn as shapes. */
private class Fonts(private val doc: PDDocument) : de.rototor.pdfbox.graphics2d.PdfBoxGraphics2DFontTextDrawer() {
    private val known = HashMap<String, org.apache.pdfbox.pdmodel.font.PDFont?>()
    override fun mapFont(font: java.awt.Font, env: de.rototor.pdfbox.graphics2d.IPdfBoxGraphics2DFontTextDrawer.IFontTextDrawerEnv) = known.getOrPut(font.psName) {
        runCatching { org.apache.pdfbox.pdmodel.font.FontMappers.instance().getTrueTypeFont(font.psName, null)?.takeIf { !it.isFallback }?.font?.let { org.apache.pdfbox.pdmodel.font.PDType0Font.load(doc, it, true) } }.getOrNull()
    }
}

/** A canvas whose strokes go to Java's pen for PDFs. */
internal class PenCanvas(private val pen: PdfBoxGraphics2D, override val width: Int, override val height: Int) : android.graphics.Canvas(null, null) {
    private class Kept(val place: AffineTransform, val clip: java.awt.Shape?, val alpha: Float)
    private val kept = ArrayDeque<Kept>()
    /** Layers are only ever used to make everything in them fainter. */
    private var alpha = 1f
    override fun save(): Int { kept.addLast(Kept(pen.transform, pen.clip, alpha)); return kept.size }
    override fun restore() { val last = kept.removeLastOrNull() ?: return; pen.transform = last.place; pen.clip = last.clip; alpha = last.alpha }
    override fun restoreToCount(count: Int) { while (kept.size >= count.coerceAtLeast(1)) restore() }
    override fun saveLayer(r: android.graphics.RectF?, paint: Paint?): Int = save().also { paint?.let { alpha *= it.alpha / 255f } }
    override fun saveLayer(l: Float, t: Float, r: Float, b: Float, paint: Paint?): Int = saveLayer(null, paint)
    override fun concat(m: FloatArray) = pen.transform(AffineTransform(m[0], m[3], m[1], m[4], m[2], m[5]))
    override val place: AffineTransform get() = pen.transform
    override fun clipRect(l: Float, t: Float, r: Float, b: Float): Boolean { pen.clip(java.awt.geom.Rectangle2D.Float(l, t, r - l, b - t)); return true }
    override fun clipPath(path: android.graphics.Path): Boolean { pen.clip(path.awt()); return true }

    private fun java.awt.Color.faint(by: Float) = if (by >= 1f) this else java.awt.Color(red, green, blue, (alpha * by).toInt().coerceIn(0, 255))
    private fun draw(shape: java.awt.Shape, paint: Paint) {
        pen.paint = paint.shader?.awt(alpha * paint.alpha / 255f) ?: java.awt.Color(paint.color, true).faint(alpha)
        val line = { java.awt.BasicStroke(paint.strokeWidth, when (paint.strokeCap) { Paint.Cap.ROUND -> 1; Paint.Cap.SQUARE -> 2; else -> 0 }, when (paint.strokeJoin) { Paint.Join.ROUND -> 1; Paint.Join.BEVEL -> 2; else -> 0 }) }
        if (paint.style != Paint.Style.STROKE) pen.fill(shape)
        if (paint.style != Paint.Style.FILL) { pen.stroke = line(); pen.draw(shape) }
    }
    private val everything get() = java.awt.geom.Rectangle2D.Float(0f, 0f, width.toFloat(), height.toFloat())
    override fun drawColor(color: Int) = draw(everything, Paint().apply { this.color = color })
    override fun drawPaint(paint: Paint) = draw(everything, paint)
    override fun drawRect(l: Float, t: Float, r: Float, b: Float, paint: Paint) = draw(java.awt.geom.Rectangle2D.Float(l, t, r - l, b - t), paint)
    override fun drawRoundRect(l: Float, t: Float, r: Float, b: Float, x: Float, y: Float, paint: Paint) = draw(java.awt.geom.RoundRectangle2D.Float(l, t, r - l, b - t, x * 2, y * 2), paint)
    override fun drawCircle(x: Float, y: Float, radius: Float, paint: Paint) = draw(java.awt.geom.Ellipse2D.Float(x - radius, y - radius, radius * 2, radius * 2), paint)
    override fun drawOval(l: Float, t: Float, r: Float, b: Float, paint: Paint) = draw(java.awt.geom.Ellipse2D.Float(l, t, r - l, b - t), paint)
    override fun drawLine(x0: Float, y0: Float, x1: Float, y1: Float, paint: Paint) = draw(java.awt.geom.Line2D.Float(x0, y0, x1, y1), if (paint.style == Paint.Style.STROKE) paint else Paint(paint).apply { style = Paint.Style.STROKE })
    override fun drawPath(path: android.graphics.Path, paint: Paint) = draw(path.awt(), paint)
    override fun drawArc(r: android.graphics.RectF, start: Float, sweep: Float, wedge: Boolean, paint: Paint) = draw(java.awt.geom.Arc2D.Float(r.left, r.top, r.width(), r.height(), -start, -sweep, if (wedge) 2 else 0), paint)
    override fun drawBitmap(from: Bitmap, part: Rect?, box: android.graphics.RectF, paint: Paint?) {
        val source = if (part == null || part == Rect(0, 0, from.width, from.height)) from else Bitmap.createBitmap(from, part.left, part.top, part.width(), part.height())
        val pixels = IntArray(source.width * source.height).also { source.getPixels(it, 0, source.width, 0, 0, source.width, source.height) }
        val faint = alpha * (paint?.alpha ?: 255) / 255f
        val image = java.awt.image.BufferedImage(source.width, source.height, if (source.hasAlpha()) 2 else 1).apply { setRGB(0, 0, source.width, source.height, pixels, 0, source.width) }
        val before = pen.composite
        if (faint < 1f) pen.composite = java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, faint)
        pen.drawImage(image, AffineTransform(box.width() / source.width, 0f, 0f, box.height() / source.height, box.left, box.top), null)
        pen.composite = before
    }
    override fun drawLine(line: java.awt.font.TextLayout, x: Float, y: Float, color: Int, letters: java.text.AttributedString) {
        val walk = letters.iterator
        val text = StringBuilder().also { var c = walk.first(); while (c != java.text.CharacterIterator.DONE) { it.append(c); c = walk.next() } }.toString()
        // Arabic, Hindi and others join their letters, which a PDF font knows nothing about.
        if (java.text.Bidi.requiresBidi(text.toCharArray(), 0, text.length) || text.any { it.code in 0x0590..0x109F || it.code in 0x1780..0x17FF }) {
            return parts(line, x, y, color, letters) { shape, own, within -> val clip = pen.clip; within?.let(pen::clip); pen.color = java.awt.Color(own, true).faint(alpha); pen.fill(shape); pen.clip = clip }
        }
        pen.color = java.awt.Color(color, true).faint(alpha)
        walk.first()
        pen.drawString(walk, x, y)
    }
}

package com.transformer.anyformat.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import androidx.exifinterface.media.ExifInterface
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.AppError
import com.transformer.anyformat.core.Images
import com.transformer.anyformat.core.NeedsPassword
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.WrongPassword
import java.io.Closeable
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Pages that can be drawn at any size: a PDF, or a picture, which is a single one. See [PaperView]. */
interface Paper : Closeable {
    /** How big every page is, in whatever unit. */
    val pages: List<IntSize>
    /** Beyond this many pixels there's nothing more to see in it. */
    fun finest(n: Int): Int = Int.MAX_VALUE
    val isWhite: Boolean get() = false
    /** Something that moves by itself is drawn instead of pages. */
    val moving: Drawable? get() = null
    suspend fun page(n: Int, width: Int): Bitmap?
    /** Only a [part] of it (0 to 1), for looking closely. */
    suspend fun part(n: Int, part: Rect, width: Int, height: Int): Bitmap?
}

/** Pictures the phone can read by itself. */
object Pictures {
    fun canShow(file: File): Boolean = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(file.path, it) }.outWidth > 0

    /** Covers a square of [side], but long ones don't get out of hand. */
    fun small(source: ImageDecoder.Source, side: Int): Bitmap? = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val (w, h) = info.size.width to info.size.height
        val scale = min(1f, min(side.toFloat() / min(w, h), side * 3f / max(w, h)))
        decoder.setTargetSize(max(1, (w * scale).toInt()), max(1, (h * scale).toInt()))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        // Half a picture is better than none.
        decoder.setOnPartialImageListener { true }
    }
}

class PicturePaper private constructor(private val file: File, size: IntSize, private val whole: Bitmap?, override val moving: Drawable?) : Paper {
    override val pages = listOf(size)
    override fun finest(n: Int) = if (moving != null) 0 else pages[0].width
    override suspend fun page(n: Int, width: Int) = whole

    private var decoder: BitmapRegionDecoder? = null
    private var isClosed = false
    /** How the file has to be turned to stand upright, as the camera wrote it down. */
    private val turn: Int? by lazy {
        when (runCatching { ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)) { 0, 1 -> 0; 3 -> 180; 6 -> 90; 8 -> 270; else -> null }
    }

    override suspend fun part(n: Int, part: Rect, width: Int, height: Int): Bitmap? = withContext(Dispatchers.IO) {
        synchronized(this@PicturePaper) {
            // Mirrored ones are rare enough to stay a little softer.
            val turn = turn ?: return@withContext null
            if (isClosed) return@withContext null
            val source = decoder ?: runCatching { @Suppress("DEPRECATION") BitmapRegionDecoder.newInstance(file.path, false) }.getOrNull()?.also { decoder = it } ?: return@withContext null
            val (w, h) = source.width.toFloat() to source.height.toFloat()
            val raw = when (turn) {
                90 -> Rect(part.top, 1 - part.right, part.bottom, 1 - part.left)
                180 -> Rect(1 - part.right, 1 - part.bottom, 1 - part.left, 1 - part.top)
                270 -> Rect(1 - part.bottom, part.left, 1 - part.top, part.right)
                else -> part
            }
            val area = android.graphics.Rect((raw.left * w).roundToInt(), (raw.top * h).roundToInt(), (raw.right * w).roundToInt(), (raw.bottom * h).roundToInt())
            if (area.width() < 1 || area.height() < 1) return@withContext null
            var step = 1
            while (area.width().toLong() * area.height() / (step * step) > 2L * width * height) step *= 2
            val piece = runCatching { source.decodeRegion(area, BitmapFactory.Options().apply { inSampleSize = step }) }.getOrNull() ?: return@withContext null
            if (turn == 0) piece else Bitmap.createBitmap(piece, 0, 0, piece.width, piece.height, Matrix().apply { postRotate(turn.toFloat()) }, true)
        }
    }
    override fun close() { (moving as? AnimatedImageDrawable)?.stop(); synchronized(this) { isClosed = true; decoder?.recycle(); decoder = null } }

    companion object {
        /** Bigger ones are read smaller, and what's looked at closely is read again. */
        private const val MOST = 8_000_000f
        suspend fun open(file: File): PicturePaper = withContext(Dispatchers.IO) {
            var size = IntSize.Zero
            val drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) { decoder, info, _ ->
                size = IntSize(info.size.width, info.size.height)
                val scale = min(1f, sqrt(MOST / (size.width.toFloat() * size.height)))
                if (scale < 1f) decoder.setTargetSize(max(1, (size.width * scale).toInt()), max(1, (size.height * scale).toInt()))
                decoder.setOnPartialImageListener { true }
            }
            if (drawable is BitmapDrawable) PicturePaper(file, size, drawable.bitmap, null) else PicturePaper(file, size, null, drawable)
        }
    }
}

/** Pictures the phone doesn't know, which the engine reads. Some TIFFs have many pages: they're only read when they come into sight. */
class EnginePaper private constructor(private val file: Images.Pages, private val first: Bitmap) : Paper {
    override val pages = List(file.count) { IntSize(first.width, first.height) }
    override fun finest(n: Int) = first.width
    override suspend fun part(n: Int, part: Rect, width: Int, height: Int): Bitmap? = null
    override suspend fun page(n: Int, width: Int): Bitmap? = if (n == 0) first else withContext(Dispatchers.IO) {
        val page = file.open(n)
        if (page.width == first.width && page.height == first.height) return@withContext page
        // All pages have the same place, so one of another shape stands in the middle of it.
        val scale = min(first.width.toFloat() / page.width, first.height.toFloat() / page.height)
        val out = Bitmap.createBitmap(first.width, first.height, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(page, Matrix().apply { setScale(scale, scale); postTranslate((out.width - page.width * scale) / 2, (out.height - page.height * scale) / 2) }, Paint(Paint.FILTER_BITMAP_FLAG))
        out
    }
    override fun close() {}
    companion object { suspend fun open(file: File): EnginePaper = withContext(Dispatchers.IO) { val pages = Images.pages(file); EnginePaper(pages, pages.open(0)) } }
}

/** The phone draws PDFs itself. What it can't open, because it's locked or damaged, goes through PDFBox. */
class PdfPaper private constructor(private val phone: PdfRenderer?, private val box: PDDocument?, private val scratch: File?) : Paper {
    private var isClosed = false
    override val isWhite get() = true
    override val pages: List<IntSize> = if (phone != null) List(phone.pageCount) { n -> phone.openPage(n).use { IntSize(max(1, it.width), max(1, it.height)) } } else box!!.pages.map { page ->
        val area = page.cropBox
        val size = IntSize(max(1, area.width.toInt()), max(1, area.height.toInt()))
        if (page.rotation % 180 != 0) IntSize(size.height, size.width) else size
    }

    override suspend fun page(n: Int, width: Int): Bitmap? = part(n, Rect(0f, 0f, 1f, 1f), width, max(1, (width.toFloat() * pages[n].height / pages[n].width).roundToInt()))
    override suspend fun part(n: Int, part: Rect, width: Int, height: Int): Bitmap? = withContext(Dispatchers.IO) {
        // Neither of the two can draw several pages at once.
        synchronized(this@PdfPaper) {
            if (isClosed) return@withContext null
            val (w, h) = pages[n].width.toFloat() to pages[n].height.toFloat()
            val scale = width / (part.width * w)
            val bitmap = Bitmap.createBitmap(max(1, width), max(1, height), Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) }
            if (phone != null) phone.openPage(n).use { it.render(bitmap, null, Matrix().apply { setTranslate(-part.left * w, -part.top * h); postScale(scale, scale) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
            else Canvas(bitmap).let { canvas -> canvas.translate(-part.left * w * scale, -part.top * h * scale); PDFRenderer(box!!).renderPageToGraphics(n, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }, canvas, scale) }
            bitmap
        }
    }
    override fun close() = synchronized(this) { if (!isClosed) { isClosed = true; runCatching { phone?.close() }; runCatching { box?.close() }; scratch?.deleteRecursively() } }

    companion object {
        private fun phone(file: File): PdfRenderer {
            // On a computer it's an empty shell that draws nothing.
            if (App.isTested) throw IllegalStateException()
            val handle = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            return try { PdfRenderer(handle) } catch (e: Throwable) { runCatching { handle.close() }; throw e }
        }
        /** Throws [NeedsPassword] or [WrongPassword] for a locked one. */
        suspend fun open(file: File, password: String? = null): PdfPaper = withContext(Dispatchers.IO) {
            if (password == null) try { return@withContext PdfPaper(phone(file), null, null) } catch (_: SecurityException) { throw NeedsPassword() } catch (_: Exception) {} catch (_: LinkageError) {}
            PDFBoxResourceLoader.init(App.context)
            val document = try { PDDocument.load(file, password ?: "", MemoryUsageSetting.setupMixed(32L shl 20).setTempDir(Paths.caches)) } catch (_: InvalidPasswordException) { throw if (password == null) NeedsPassword() else WrongPassword() } catch (_: Exception) { throw AppError("This PDF is damaged.") }
            if (document.numberOfPages == 0) { document.close(); throw AppError("This PDF has no pages.") }
            if (password == null) return@withContext PdfPaper(null, document, null)
            // Without its lock the phone can draw it, which is faster and nicer.
            val scratch = Paths.fresh()
            try {
                val plain = File(scratch, "open.pdf")
                document.isAllSecurityToBeRemoved = true
                document.save(plain)
                val made = PdfPaper(phone(plain), null, scratch)
                document.close()
                made
            } catch (_: Exception) { scratch.deleteRecursively(); PdfPaper(null, document, null) } catch (_: LinkageError) { scratch.deleteRecursively(); PdfPaper(null, document, null) }
        }
    }
}

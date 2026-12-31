package com.transformer.anyformat.core

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File

/** An open PDF: its pages as pictures and as text. */
class Pdf private constructor(internal val doc: PDDocument, private val file: File, private val copy: File?) : AutoCloseable {
    val pageCount: Int = doc.numberOfPages
    /** The phone's own renderer is faster and better, but doesn't open everything. */
    private val opened = lazy { try { PdfRenderer(ParcelFileDescriptor.open(copy ?: file, ParcelFileDescriptor.MODE_READ_ONLY)).let { if (it.pageCount == pageCount) it else { it.close(); null } } } catch (_: Exception) { null } catch (_: LinkageError) { null } }
    private val renderer: PdfRenderer? by opened

    /** On white, [pixels] on its longer side. */
    fun page(n: Int, pixels: Int): Bitmap {
        renderer?.let { r ->
            runCatching {
                r.openPage(n).use { page ->
                    val scale = pixels.toFloat() / maxOf(1, maxOf(page.width, page.height))
                    val bitmap = Bitmap.createBitmap(maxOf(1, (page.width * scale).toInt()), maxOf(1, (page.height * scale).toInt()), Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, Matrix().apply { setScale(scale, scale) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap.setHasAlpha(false)
                    return bitmap
                }
            }
        }
        try {
            val box = doc.getPage(n).cropBox
            return PDFRenderer(doc).renderImage(n, pixels / maxOf(1f, maxOf(box.width, box.height))).apply { setHasAlpha(false) }
        } catch (_: Exception) { throw AppError("Page ${n + 1} couldn't be drawn.") }
    }

    class Line(val text: String, /** Of its letters. */ val size: Float)
    private class Reader : PDFTextStripper() {
        val lines = ArrayList<Line>()
        private val text = StringBuilder()
        private var size = 0f
        override fun writeString(said: String, places: MutableList<TextPosition>) { text.append(said); for (p in places) size = maxOf(size, p.fontSizeInPt) }
        override fun writeWordSeparator() { text.append(' ') }
        override fun writeLineSeparator() { lines += Line(text.toString().trim(), size); text.setLength(0); size = 0f }
        override fun writeParagraphStart() {}
        override fun writeParagraphEnd() {}
        fun finish() { if (text.isNotBlank()) writeLineSeparator() }
    }
    fun lines(n: Int): List<Line> = try { Reader().apply { startPage = n + 1; endPage = n + 1; getText(doc); finish() }.lines } catch (_: Exception) { emptyList() }

    override fun close() { if (opened.isInitialized()) renderer?.close(); doc.close(); copy?.delete() }

    companion object {
        private val ready by lazy { PDFBoxResourceLoader.init(App.context) }
        private fun load(file: File, password: String?): PDDocument {
            ready
            try { return PDDocument.load(file, password ?: "", MemoryUsageSetting.setupTempFileOnly().setTempDir(Paths.caches)) }
            catch (_: InvalidPasswordException) { throw if (password.isNullOrEmpty()) NeedsPassword() else WrongPassword() }
            catch (_: Exception) { throw AppError("This PDF is damaged.") }
        }

        /** Locked ones are opened with the password and kept unlocked in a temporary file while they're in use. */
        fun open(file: File, password: String? = null): Pdf {
            val doc = load(file, password)
            if (doc.numberOfPages == 0) { doc.close(); throw AppError("This PDF is damaged.") }
            if (!doc.isEncrypted) return Pdf(doc, file, null)
            val copy = File.createTempFile("work-", ".pdf", Paths.caches)
            doc.use { it.isAllSecurityToBeRemoved = true; it.save(copy) }
            return Pdf(load(copy, null), file, copy)
        }

        fun join(parts: List<File>, target: File) {
            ready
            val out = PDDocument(MemoryUsageSetting.setupTempFileOnly().setTempDir(Paths.caches))
            val open = ArrayList<Pdf>()
            try {
                val merger = PDFMergerUtility()
                for (part in parts) { val pdf = open(part); open += pdf; merger.appendDocument(out, pdf.doc) }
                out.save(target)
            } catch (e: java.io.IOException) { throw AppError("The PDF couldn't be saved.") } finally { runCatching { out.close() }; open.forEach { it.close() } }
        }
    }
}

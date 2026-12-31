package com.tom_roush.pdfbox.rendering

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.rendering.ImageType

/** Draws pages with Java and hands them over as the pictures the rest of the app knows. */
class PDFRenderer(doc: PDDocument) {
    private val own = org.apache.pdfbox.rendering.PDFRenderer(doc).apply {
        renderingHints = RenderingHints(mapOf(RenderingHints.KEY_ANTIALIASING to RenderingHints.VALUE_ANTIALIAS_ON, RenderingHints.KEY_INTERPOLATION to RenderingHints.VALUE_INTERPOLATION_BICUBIC,
            RenderingHints.KEY_RENDERING to RenderingHints.VALUE_RENDER_QUALITY, RenderingHints.KEY_FRACTIONALMETRICS to RenderingHints.VALUE_FRACTIONALMETRICS_ON, RenderingHints.KEY_STROKE_CONTROL to RenderingHints.VALUE_STROKE_PURE))
        isSubsamplingAllowed = true
    }
    fun renderImage(n: Int, scale: Float): Bitmap = Bitmap.of(own.renderImage(n, scale, ImageType.RGB))
    /** Draws a page where the canvas is, and only what fits on it. */
    fun renderPageToGraphics(n: Int, paint: Paint, canvas: Canvas, scale: Float) {
        val image = BufferedImage(canvas.width, canvas.height, BufferedImage.TYPE_INT_ARGB_PRE)
        val pen = image.createGraphics()
        try {
            pen.color = java.awt.Color(paint.color); pen.fillRect(0, 0, image.width, image.height)
            pen.transform(canvas.place)
            own.renderPageToGraphics(n, pen, scale)
        } finally { pen.dispose() }
        canvas.save(); canvas.setMatrix(null); canvas.drawBitmap(Bitmap.of(image), 0f, 0f, null); canvas.restore()
    }
}

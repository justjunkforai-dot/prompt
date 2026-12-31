package com.transformer.anyformat.pc

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Area
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO

/** Small pictures for places that Windows draws itself: the taskbar, its menus, next to the clock. */
internal object ShellIcons {
    /** How big Windows wants them, depending on the screen. */
    val small: Int get() = runCatching { (16 * java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.defaultTransform.scaleX).toInt() }.getOrDefault(16).coerceIn(16, 64)

    private inline fun picture(size: Int, draw: Graphics2D.() -> Unit): BufferedImage {
        val out = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        out.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE); setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            draw(); dispose()
        }
        return out
    }
    private val light get() = Color(0xF5F5F5); private val dark get() = Color(0x1B1B1B)
    /** In the colour that's visible on the taskbar. */
    fun draw(symbol: Symbol, size: Int, colour: Color = if (Shell.looks.hasDarkTaskbar) light else dark): BufferedImage = picture(size) { scale(size / 16.0, size / 16.0); color = colour; shape(symbol) }
    /** White on a round spot. */
    fun badge(symbol: Symbol, size: Int, colour: Int): BufferedImage = picture(size) {
        scale(size / 16.0, size / 16.0); color = Color(colour, true); fill(Ellipse2D.Double(0.0, 0.0, 16.0, 16.0)); color = Color.WHITE; translate(3.0, 3.0); scale(10 / 16.0, 10 / 16.0); shape(symbol)
    }
    /** A symbol on a dark tile with round corners, for the list of the taskbar. */
    fun tile(symbol: Symbol, size: Int): BufferedImage = picture(size) { val s = size / 32.0; scale(s, s); color = Color(0x1F1F23); fill(RoundRectangle2D.Double(0.0, 0.0, 32.0, 32.0, 9.0, 9.0)); color = light; translate(7.0, 7.0); scale(18 / 16.0, 18 / 16.0); shape(symbol) }
    /** The square in the middle of a picture. */
    fun fit(from: BufferedImage, size: Int): BufferedImage {
        val side = minOf(from.width, from.height)
        var now = from.getSubimage((from.width - side) / 2, (from.height - side) / 2, side, side)
        // In steps: Java makes ugly dots when it shrinks a lot at once.
        while (now.width / 2 >= size) { val half = now; now = picture(half.width / 2) { drawImage(half, 0, 0, half.width / 2, half.width / 2, null) } }
        return picture(size) { drawImage(now, 0, 0, size, size, null) }
    }
    /** A cover with round corners. */
    fun cover(from: BufferedImage, size: Int): BufferedImage = picture(size) { paint = java.awt.TexturePaint(fit(from, size), java.awt.Rectangle(size, size)); fill(RoundRectangle2D.Double(0.0, 0.0, size.toDouble(), size.toDouble(), size / 4.0, size / 4.0)) }

    private fun Graphics2D.shape(symbol: Symbol) {
        fun line(width: Double, vararg p: Double) { stroke = BasicStroke(width.toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); draw(Path2D.Double().apply { moveTo(p[0], p[1]); for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1]) }) }
        /** Three corners, a little round. */
        fun triangle(vararg p: Double) { val t = Path2D.Double().apply { moveTo(p[0], p[1]); lineTo(p[2], p[3]); lineTo(p[4], p[5]); closePath() }; fill(Area(t).apply { add(Area(BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(t))) }) }
        val heart = Path2D.Double().apply { moveTo(8.0, 13.6); curveTo(2.2, 9.6, 1.6, 6.8, 1.6, 5.7); curveTo(1.6, 3.7, 3.1, 2.4, 4.8, 2.4); curveTo(6.2, 2.4, 7.3, 3.1, 8.0, 4.3); curveTo(8.7, 3.1, 9.8, 2.4, 11.2, 2.4); curveTo(12.9, 2.4, 14.4, 3.7, 14.4, 5.7); curveTo(14.4, 6.8, 13.8, 9.6, 8.0, 13.6); closePath() }
        when (symbol) {
            Symbol.Play -> triangle(4.6, 3.0, 13.0, 8.0, 4.6, 13.0)
            Symbol.Pause -> { fill(RoundRectangle2D.Double(3.6, 2.4, 3.2, 11.2, 1.6, 1.6)); fill(RoundRectangle2D.Double(9.2, 2.4, 3.2, 11.2, 1.6, 1.6)) }
            Symbol.Next -> { triangle(3.2, 3.6, 10.2, 8.0, 3.2, 12.4); fill(RoundRectangle2D.Double(11.8, 2.8, 2.0, 10.4, 1.2, 1.2)) }
            Symbol.Previous -> { val before = AffineTransform(transform); translate(16.0, 0.0); scale(-1.0, 1.0); shape(Symbol.Next); transform = before }
            Symbol.Liked -> fill(heart)
            Symbol.Like -> { stroke = BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); draw(heart) }
            Symbol.Search -> { stroke = BasicStroke(1.8f); draw(Ellipse2D.Double(2.4, 2.4, 8.2, 8.2)); line(1.9, 9.8, 9.8, 13.4, 13.4) }
            Symbol.Paste -> { stroke = BasicStroke(1.5f); draw(RoundRectangle2D.Double(3.0, 2.8, 10.0, 11.2, 2.4, 2.4)); fill(RoundRectangle2D.Double(5.4, 1.4, 5.2, 2.9, 1.4, 1.4)) }
            Symbol.Done -> line(2.2, 3.0, 8.4, 6.6, 12.0, 13.2, 4.4)
            Symbol.Problem -> { fill(RoundRectangle2D.Double(6.9, 2.0, 2.2, 7.8, 2.0, 2.0)); fill(Ellipse2D.Double(6.7, 11.4, 2.6, 2.6)) }
            Symbol.Arrow -> { line(2.0, 8.0, 2.6, 8.0, 12.6); line(2.0, 3.8, 8.6, 8.0, 12.8, 12.2, 8.6) }
            Symbol.Music, Symbol.Note -> { fill(Ellipse2D.Double(2.4, 10.2, 4.4, 3.6)); fill(Ellipse2D.Double(9.2, 8.8, 4.4, 3.6)); line(1.5, 6.1, 11.6, 6.1, 3.8, 12.9, 2.2, 12.9, 10.4) }
        }
    }

    /** Several sizes of one picture in the format of Windows' icons. */
    fun ico(all: List<BufferedImage>): ByteArray {
        val pictures = all.map { p -> ByteArrayOutputStream().also { ImageIO.write(p, "png", it) }.toByteArray() }
        val head = ByteBuffer.allocate(6 + 16 * all.size).order(ByteOrder.LITTLE_ENDIAN).putShort(0).putShort(1).putShort(all.size.toShort())
        var at = head.capacity()
        for ((p, data) in all.zip(pictures)) { head.put((p.width and 255).toByte()).put((p.height and 255).toByte()).putShort(0).putShort(1).putShort(32).putInt(data.size).putInt(at); at += data.size }
        return head.array() + pictures.reduce(ByteArray::plus)
    }
    /** As a file that Explorer can show. One name, one picture: files that are there already stay. */
    fun file(name: String, make: (Int) -> BufferedImage): File {
        val file = File(Shell.cache, "$name.ico")
        if (!file.isFile) { val part = File(Shell.cache, "$name.part"); part.writeBytes(ico(listOf(16, 20, 24, 32, 48).map(make))); if (!part.renameTo(file)) part.delete() }
        return file
    }
}

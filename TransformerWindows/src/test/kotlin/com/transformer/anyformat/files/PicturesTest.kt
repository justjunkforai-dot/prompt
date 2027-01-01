package com.transformer.anyformat.files

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

/** Pictures give their memory back at once, and nobody sees a difference. */
class PicturesTest {
    private fun square(side: Int, color: Color) = BufferedImage(side, side, BufferedImage.TYPE_INT_RGB).apply { val pen = createGraphics(); pen.color = color; pen.fillRect(0, 0, side, side); pen.dispose() }
    private fun gif(all: List<BufferedImage>): ByteArray {
        val out = ByteArrayOutputStream(); val writer = ImageIO.getImageWritersByFormatName("gif").next()
        ImageIO.createImageOutputStream(out).use { to -> writer.output = to; writer.prepareWriteSequence(null); for (one in all) writer.writeToSequence(IIOImage(one, null, null), null); writer.endWriteSequence() }
        writer.dispose()
        return out.toByteArray()
    }
    private fun dots(of: Bitmap) = IntArray(of.width * of.height).also { of.getPixels(it, 0, of.width, 0, 0, of.width, of.height) }

    @Test fun `a moving picture painted over the one before looks like one painted from the beginning`() {
        // Each is smaller than the one before, so that something of all of them can be seen.
        val codec = Codec.makeFromData(Data.makeFromBytes(gif(listOf(square(40, Color.RED), square(20, Color.BLUE), square(10, Color.GREEN))))); val about = codec.framesInfo
        assertEquals(3, about.size)
        var last = ImageDecoder.frame(codec, 0)
        for (n in 1..2) {
            val next = ImageDecoder.frameAfter(codec, n, about[n], about[n - 1], last) ?: fail("picture $n has to begin anew")
            assertArrayEquals(dots(ImageDecoder.frame(codec, n)), dots(next), "picture $n")
            last.recycle(); last = next
        }
        val seen = dots(last); assertEquals(3, listOf(seen[0], seen[15 * 40 + 15], seen[30 * 40 + 30]).distinct().size, "all three can be seen")
    }
    @Test fun `a picture that's given back takes no room, and what was made from it stays`() {
        val large = Bitmap.createBitmap(400, 300).apply { eraseColor(-1) }; val small = Bitmap.createScaledBitmap(large, 40, 30, true)
        large.recycle(); large.recycle()
        assertTrue(large.isRecycled); assertEquals(0, large.skia.width); assertEquals(-1, small.getPixel(20, 15))
    }
}

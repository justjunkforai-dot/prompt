package com.transformer.anyformat

import android.graphics.Bitmap
import android.graphics.Color
import com.transformer.anyformat.core.*
import java.io.File
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class PicturesTest : EngineTest() {
    @Test fun everyFormatFromAPhoto() = test { everything(photo(), FileKind.IMAGE) }
    @Test fun everyFormatFromAnSVG() = test { assumeTrue("WebView only exists on phones", WebRenderer.isThere); everything(fixture("sample.svg"), FileKind.IMAGE, setOf("Video", "Documents")) }

    /** Files that open fine but look wrong. */
    @Test fun coloursSurvive() = test {
        val picture = Bitmap.createBitmap(402, 302, Bitmap.Config.ARGB_8888)
        val colours = intArrayOf(Color.rgb(204, 26, 26), Color.rgb(26, 179, 51), Color.rgb(26, 51, 204), Color.rgb(230, 230, 230))
        for (y in 0 until 302) for (x in 0 until 402) picture.setPixel(x, y, colours[x / 201 + y / 151 * 2])
        val png = file("quarters.png", Images.png(picture))
        val wrong = ArrayList<String>()
        suspend fun compare(file: File, name: String) {
            val b = Images.load(file)[0]
            for ((i, want) in colours.withIndex()) {
                val got = b.getPixel(b.width / 4 + i % 2 * b.width / 2, b.height / 4 + i / 2 * b.height / 2)
                if (listOf(16, 8, 0).any { abs((got shr it and 255) - (want shr it and 255)) > 45 }) { wrong += "$name: ${Integer.toHexString(got)} instead of ${Integer.toHexString(want)}"; return }
            }
        }
        for (ext in Images.targets - setOf("pbm", "pgm", "xbm", "wbmp", "fits", "svg")) try { compare(convert(png, ext, "Pictures")[0], ext) } catch (e: Throwable) { wrong += "$ext: ${e.told}" }
        for (ext in listOf("mp4", "mov", "webm", "avi", "wmv", "mpg", "3gp", "gif")) try {
            val folder = Paths.temporary()
            Media.imageToVideo(png, File(folder, "v.$ext"), ext, Quality.best)
            Media.poster(File(folder, "v.$ext"), File(folder, "f.png"))
            compare(File(folder, "f.png"), ext)
        } catch (e: Throwable) { wrong += "$ext: ${e.told}" }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun animatedPicturesKeepMoving() = test {
        for (ext in Media.animationTargets) {
            val file = File(Paths.temporary(), "a.$ext")
            Media.convert(video(), file, ext, Quality.small)
            assertTrue(ext, Converter.groups(FileKind.IMAGE, file).any { it.title == "Animations" })
            for (format in Media.animationTargets) assertTrue("$ext to $format", Images.isAnimated(convert(file, format, "Animations")[0]))
            val film = Native.probe(convert(file, "mp4", "Video")[0].path)!!
            assertTrue("$ext to mp4 lasts ${film.duration}", film.duration in 1.5..2.6)
            assertEquals("$ext to png", 1, convert(file, "png", "Pictures").size)
        }
    }

    /** Lying on its side in the file, with a note to turn it. */
    @Test fun photosAreTurnedTheRightWay() = test {
        val jpeg = photo().readBytes()
        val exif = byteArrayOf(-1, 0xE1.toByte(), 0, 34) + "Exif\u0000\u0000".encodeToByteArray() + LittleEndian().add("II".encodeToByteArray()).add16(42).add32(8).add16(1).add16(0x0112, 3).add32(1).add16(6, 0).add32(0).data
        val turned = file("turned.jpg", jpeg.copyOf(2) + exif + jpeg.copyOfRange(2, jpeg.size))
        val b = Images.load(turned)[0]
        assertEquals(200 to 320, b.width to b.height)
        // The red ground is on the left now.
        assertTrue(Color.red(b.getPixel(10, 160)) > 200 && Color.green(b.getPixel(10, 160)) < 80)
        val png = Images.load(convert(turned, "png", "Pictures")[0])[0]
        assertEquals(200 to 320, png.width to png.height)
        assertEquals(1, Pdf.open(convert(turned, "pdf", "Documents")[0]).use { it.pageCount })
    }

    @Test fun picturesWithSeveralPages() = test {
        val folder = Paths.temporary()
        for (i in 1..3) File(folder, "$i.png").writeBytes(Images.png(drawing(300 + i, 200)))
        val out = File(folder, "pages.tiff")
        val run = ProcessBuilder("python3", "-I", "-c", "import sys\nfrom PIL import Image\np=[Image.open(f) for f in sys.argv[2:]]\np[0].save(sys.argv[1],save_all=True,append_images=p[1:])", out.path, "${folder.path}/1.png", "${folder.path}/2.png", "${folder.path}/3.png").start()
        assumeTrue("Pillow isn't here", run.waitFor() == 0)
        assertEquals(listOf(301, 302, 303), Images.load(out).map { it.width })
        assertEquals(3, Pdf.open(convert(out, "pdf", "Documents")[0]).use { it.pageCount })
        assertEquals(listOf("pages 001.png", "pages 002.png", "pages 003.png"), convert(out, "png", "Pictures").map { it.name })
        val all = File(folder, "all.pdf")
        Converter.combine(listOf(out, photo()), all) {}
        assertEquals(4, Pdf.open(all).use { it.pageCount })
    }

    /** Half a gigabyte of pixels may not end up in memory. */
    @Test fun hugePicturesFit() = test {
        val huge = File(Paths.temporary(), "huge.png")
        Media.ffmpeg(listOf("-filter_complex", "testsrc=s=16000x12000:d=1", "-frames:v", "1", huge.path))
        val b = Images.load(huge)[0]
        println("CHECKED huge picture: ${b.width}x${b.height}")
        assertTrue(b.width.toLong() * b.height <= 100_000_000)
        assertTrue(convert(huge, "jpg", "Pictures")[0].length() > 0)
    }

    @Test fun aPictureThatIsNone() = test {
        try { Images.load(file("broken.png", "not a picture")); fail("opened") } catch (_: AppError) {}
    }
}

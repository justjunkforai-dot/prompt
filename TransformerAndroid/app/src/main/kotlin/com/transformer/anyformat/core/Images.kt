package com.transformer.anyformat.core

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.Base64
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException

/** Reading, drawing and writing pictures. The phone does what it can, FFmpeg most of the rest. */
object Images {
    private val ffmpeg = listOf("tiff", "bmp", "gif", "jp2", "tga", "ppm", "pgm", "pbm", "pam", "pcx", "sgi", "ras", "xbm", "xwd", "qoi", "exr", "hdr", "wbmp", "fits", "dpx", "jls", "pfm", "phm", "apng")
    val targets: List<String> by lazy {
        listOf("jpg", "png", "heic", "webp", "gif", "tiff", "bmp", "avif", "ico", "icns", "svg", "psd").filter { it != "heic" && it != "avif" || StillEncoder.can(it) } + ffmpeg.drop(3)
    }
    /** These can be see-through. The others get a white ground instead of a black one. */
    private val clear = setOf("png", "webp", "gif", "tiff", "ico", "icns", "svg", "psd", "jp2", "tga", "pam", "sgi", "qoi", "exr", "dpx", "apng")
    /** Formats that hold light instead of colours: twice the number is twice as bright. */
    private val linear = setOf("exr", "hdr", "pfm", "phm")

    /** More pixels than this wouldn't fit into the memory of this phone, together with a copy to work on. */
    private val most: Long by lazy {
        val memory = if (!App.hasPhone) 8L shl 30 else ActivityManager.MemoryInfo().also { (App.context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it) }.totalMem
        (memory / 128).coerceIn(12_000_000, 64_000_000)
    }
    private const val LONGEST = 16384
    /** By how much a picture of this size has to shrink. */
    private fun shrink(width: Int, height: Int): Double = minOf(1.0, LONGEST.toDouble() / maxOf(width, height), sqrt(most.toDouble() / (width.toDouble() * height)))

    // MARK: Reading

    /** Pages are opened one at a time: a hundred of them at once wouldn't fit into memory. */
    class Pages(val count: Int, val open: suspend (Int) -> Bitmap)
    private val unreadable get() = AppError("This picture couldn't be read. It may be damaged.")

    /** Every page of a picture file (several for some TIFFs), upright. */
    suspend fun load(file: File): List<Bitmap> = pages(file).let { p -> List(p.count) { p.open(it) } }

    suspend fun pages(file: File): Pages {
        val ext = file.extension.lowercase()
        val head = FileKind.readHead(file, 16)
        if (ext == "svg") return Pages(1) { WebRenderer.svg(file) }
        if (head.size > 8 && (head[0] == 'I'.code.toByte() && head[1] == head[0] && head[2] == 42.toByte() || head[0] == 'M'.code.toByte() && head[1] == head[0] && head[3] == 42.toByte()) && ext in setOf("tif", "tiff", "")) {
            val pages = Tiff.pages(file).ifEmpty { throw unreadable }
            if (pages.size == 1) return Pages(1) { upright(convert(file), pages[0].turn) }
            val copy = File(Paths.temporary(), "pages.tiff")
            return Pages(pages.size) { n -> if (!copy.exists()) Paths.copy(file, copy); Tiff.choose(copy, pages[n]); upright(convert(copy), pages[n].turn) }
        }
        return Pages(1) { decode(file) ?: read(file, ext) }
    }

    /** What the phone opens by itself. */
    fun decode(file: File): Bitmap? = decode(ImageDecoder.createSource(file))
    /** [longest]: no side has more pixels than that. */
    fun decode(data: ByteArray, longest: Int = LONGEST): Bitmap? = decode(ImageDecoder.createSource(ByteBuffer.wrap(data)), longest)
    private fun decode(source: ImageDecoder.Source, longest: Int = LONGEST): Bitmap? = try {
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            // Half a picture is better than none.
            decoder.setOnPartialImageListener { true }
            val by = minOf(shrink(info.size.width, info.size.height), longest.toDouble() / maxOf(info.size.width, info.size.height))
            if (by < 1) decoder.setTargetSize(maxOf(1, (info.size.width * by).toInt()), maxOf(1, (info.size.height * by).toInt()))
        }.let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
    } catch (_: Exception) { null }

    private suspend fun read(file: File, ext: String): Bitmap {
        val head = FileKind.readHead(file, 4)
        if (String(head, Charsets.ISO_8859_1) == "icns") return Icns.read(file.readBytes()) ?: throw unreadable
        try { return convert(file) } catch (e: CancellationException) { throw e } catch (e: AppError) {
            // Cameras put a finished picture into their raw files.
            return preview(file) ?: throw e
        }
    }

    /** What Android doesn't know: FFmpeg turns it into something it does. */
    private suspend fun convert(file: File, before: List<String> = emptyList()): Bitmap {
        val png = File(Paths.temporary(), "image.png")
        val ext = file.extension.lowercase()
        // FFmpeg calls ordinary DPX files linear, which would make them look washed out.
        val filters = arrayListOf(if (ext == "dpx") "setparams=color_trc=iec61966-2-1" else if (ext in linear) "format=gbrpf32le,format=gbrp16le,lutrgb=" + "rgb".map { "$it='maxval*if(lte(val/maxval,0.0031308),val/maxval*12.92,1.055*pow(val/maxval,1/2.4)-0.055)'" }.joinToString(":") + ",setparams=color_trc=iec61966-2-1" else "null")
        filters += "scale='min($LONGEST,min(iw,iw*sqrt($most/(iw*ih))))':-1"
        try { Media.ffmpeg(before + listOf("-i", file.path, "-vf", filters.joinToString(","), "-frames:v", "1", "-update", "1", png.path)) } catch (e: CancellationException) { throw e } catch (_: AppError) { throw unreadable }
        return (decode(png) ?: throw unreadable).also { png.delete() }
    }

    private fun preview(file: File): Bitmap? {
        if (file.length() > 300 shl 20) return null
        val d = file.readBytes()
        var best = -1
        var size = 0L
        for (i in 0 until d.size - 4) if (d[i] == 0xFF.toByte() && d[i + 1] == 0xD8.toByte() && d[i + 2] == 0xFF.toByte()) {
            val (w, h) = measure(d, i) ?: continue
            if (w.toLong() * h > size) { size = w.toLong() * h; best = i }
        }
        return if (best < 0) null else decode(d.copyOfRange(best, d.size))
    }

    /** Eight ways to hold a camera, numbered as in EXIF. */
    private fun upright(bitmap: Bitmap, turn: Int): Bitmap {
        if (turn !in 2..8) return bitmap
        val m = Matrix()
        if (turn == 2 || turn == 5 || turn == 7) m.postScale(-1f, 1f)
        if (turn == 4) m.postScale(1f, -1f)
        when (turn) { 3 -> m.postRotate(180f); 6, 7 -> m.postRotate(90f); 5, 8 -> m.postRotate(270f) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
    }

    /** Width and height of a PNG or a JPEG. Nothing for other things. */
    fun measure(d: ByteArray, from: Int = 0): Pair<Int, Int>? {
        fun u8(at: Int) = d[at].toInt() and 255
        fun u16(at: Int) = (u8(at) shl 8) or u8(at + 1)
        val left = d.size - from
        if (left > 32 && u8(from) == 0x89 && u8(from + 1) == 0x50 && u8(from + 2) == 0x4E && u8(from + 3) == 0x47) return ((u16(from + 16) shl 16) or u16(from + 18) to ((u16(from + 20) shl 16) or u16(from + 22))).takeIf { it.first > 0 && it.second > 0 }
        if (left < 8 || u8(from) != 0xFF || u8(from + 1) != 0xD8) return null
        var at = from + 2
        while (at + 9 < d.size && u8(at) == 0xFF) {
            val mark = u8(at + 1)
            if (mark == 0xFF) { at++; continue }
            if (mark in 0xC0..0xCF && mark != 0xC4 && mark != 0xC8 && mark != 0xCC) return (u16(at + 7) to u16(at + 5)).takeIf { it.first > 0 && it.second > 0 }
            if (mark == 0xD9 || mark == 0xDA) return null
            at += if (mark in 0xD0..0xD8 || mark == 1) 2 else 2 + u16(at + 2)
        }
        return null
    }

    /** Other pictures inside documents become PNGs. */
    fun png(data: ByteArray): ByteArray? = if (data.size < 16) null else decode(data)?.let(::png)
    fun png(bitmap: Bitmap): ByteArray = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    fun jpeg(bitmap: Bitmap, quality: Int): ByteArray {
        val flat = if (bitmap.hasAlpha()) flat(bitmap) else bitmap
        return ByteArrayOutputStream().also { flat.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray().also { if (flat !== bitmap) flat.recycle() }
    }

    /** Whether it moves. */
    fun isAnimated(file: File): Boolean = when (file.extension.lowercase()) {
        "gif" -> runCatching { gifFrames(file) > 1 }.getOrDefault(false)
        "png", "apng" -> { val head = String(FileKind.readHead(file, 1 shl 16), Charsets.ISO_8859_1); val at = head.indexOf("acTL"); at > 0 && at < head.indexOf("IDAT").let { if (it < 0) Int.MAX_VALUE else it } }
        "webp" -> WebpFrames.isAnimated(file)
        else -> false
    }
    private fun gifFrames(file: File): Int = RandomAccessFile(file, "r").use { f ->
        fun table(flags: Int) = if (flags and 0x80 != 0) 3L shl ((flags and 7) + 1) else 0L
        fun skipBlocks() { while (true) { val n = f.readUnsignedByte(); if (n == 0) return; f.seek(f.filePointer + n) } }
        f.seek(10)
        val flags = f.readUnsignedByte()
        f.seek(13 + table(flags))
        var count = 0
        while (count < 2) when (f.readUnsignedByte()) {
            0x21 -> { f.readUnsignedByte(); skipBlocks() }
            0x2C -> { count++; f.seek(f.filePointer + 8); val local = f.readUnsignedByte(); f.seek(f.filePointer + table(local) + 1); skipBlocks() }
            else -> return@use count
        }
        count
    }

    // MARK: Drawing

    private val smooth get() = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    fun flat(bitmap: Bitmap): Bitmap = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE); setHasAlpha(false); Canvas(this).drawBitmap(bitmap, 0f, 0f, null) }

    /** Fits it into the middle of the new size. */
    fun resized(bitmap: Bitmap, width: Int, height: Int, opaque: Boolean = false): Bitmap {
        val scale = minOf(width.toDouble() / bitmap.width, height.toDouble() / bitmap.height)
        val w = maxOf(1.0, bitmap.width * scale)
        val h = maxOf(1.0, bitmap.height * scale)
        // Going down in one big step would skip most of the pixels.
        var source = bitmap
        while (source.width >= w * 2 && source.height >= h * 2) { val half = Bitmap.createScaledBitmap(source, source.width / 2, source.height / 2, true); if (source !== bitmap) source.recycle(); source = half }
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        if (opaque) { out.eraseColor(Color.WHITE); out.setHasAlpha(false) }
        val x = (width - w) / 2
        val y = (height - h) / 2
        Canvas(out).drawBitmap(source, Rect(0, 0, source.width, source.height), RectF(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat()), smooth)
        if (source !== bitmap) source.recycle()
        return out
    }

    // MARK: Writing

    suspend fun write(bitmap: Bitmap, target: File, ext: String, quality: Quality) {
        val see = bitmap.hasAlpha()
        val image = if (see && ext !in clear) flat(bitmap) else bitmap
        val level = when (quality) { Quality.small -> 50; Quality.balanced -> 80; Quality.best -> 95 }
        when (ext) {
            "jpg" -> compress(image, target, Bitmap.CompressFormat.JPEG, level)
            "png" -> compress(image, target, Bitmap.CompressFormat.PNG, 100)
            "webp" -> @Suppress("DEPRECATION") compress(image, target, if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP, level)
            "heic", "avif" -> StillEncoder.write(image, target, ext, level)
            "svg" -> target.writeText("<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" width=\"${image.width}\" height=\"${image.height}\" viewBox=\"0 0 ${image.width} ${image.height}\"><image width=\"${image.width}\" height=\"${image.height}\" xlink:href=\"data:image/png;base64,${Base64.getEncoder().encodeToString(png(image))}\"/></svg>")
            "ico" -> {
                val icons = listOf(16, 32, 48, 256).map { it to png(resized(image, it, it)) }
                val out = LittleEndian().add16(0, 1, icons.size)
                var offset = 6 + 16 * icons.size
                for ((size, png) in icons) { out.add8(size, size, 0, 0).add16(1, 32).add32(png.size, offset); offset += png.size }  // 256 is written as 0
                for ((_, png) in icons) out.add(png)
                target.writeBytes(out.data)
            }
            "icns" -> {
                val icons = listOf("ic07" to 128, "ic08" to 256, "ic09" to 512, "ic10" to 1024).map { (code, size) -> code to png(resized(image, size, size)) }
                DataOutputStream(target.outputStream()).use { out ->
                    out.writeBytes("icns"); out.writeInt(8 + icons.sumOf { it.second.size + 8 })
                    for ((code, png) in icons) { out.writeBytes(code); out.writeInt(png.size + 8); out.write(png) }
                }
            }
            "psd" -> Psd.write(image, target)
            else -> {
                if (ext !in ffmpeg) throw AppError("Pictures can't become .$ext.")
                val temp = File(Paths.temporary(), "in.png")
                compress(image, temp, Bitmap.CompressFormat.PNG, 100)
                val more = when (ext) {
                    "jp2" -> listOf("-q:v", when (quality) { Quality.small -> "12"; Quality.balanced -> "5"; Quality.best -> "1" })
                    "tiff" -> listOf("-compression_algo", "lzw")
                    "gif" -> listOf("-vf", "split[a][b];[a]palettegen=reserve_transparent=${if (see) 1 else 0}[p];[b][p]paletteuse")
                    "apng" -> listOf("-plays", "0")
                    // FFmpeg writes PHM files upside down.
                    in linear -> listOf("-vf", (if (ext == "phm") "vflip," else "") + "format=gbr${if (see && ext == "exr") "a" else ""}p16le,lutrgb=" + "rgb".map { "$it='maxval*if(lte(val/maxval,0.04045),val/maxval/12.92,pow((val/maxval+0.055)/1.055,2.4))'" }.joinToString(":"))
                    else -> emptyList()
                }
                // Moving formats don't know what "update" means.
                Media.ffmpeg(listOf("-i", temp.path) + more + listOf("-frames:v", "1") + (if (ext == "apng" || ext == "gif") emptyList() else listOf("-update", "1")) + target.path)
                temp.delete()
            }
        }
        if (image !== bitmap) image.recycle()
    }
    private fun compress(bitmap: Bitmap, target: File, format: Bitmap.CompressFormat, quality: Int) {
        if (!BufferedOutputStream(target.outputStream()).use { bitmap.compress(format, quality, it) }) throw AppError("This picture couldn't be saved as .${target.extension}.")
    }

    /** One page per picture. A photo that's upright and has ordinary colours goes in bit for bit. */
    suspend fun pdf(count: Int, target: File, page: suspend (Int) -> RichDoc.Block.Picture) {
        PicturePdf(target).use { pdf -> for (i in 0 until count) { val p = page(i); pdf.add(p.data, p.width, p.height) }; pdf.finish() }
    }
    /** As a JPEG for documents. The bitmap is used up. */
    fun page(bitmap: Bitmap): RichDoc.Block.Picture { val (w, h) = bitmap.width to bitmap.height; return RichDoc.Block.Picture(jpeg(bitmap, 92), false, w, h).also { bitmap.recycle() } }
    fun asItIs(file: File): RichDoc.Block.Picture? {
        if (file.extension.lowercase() !in setOf("jpg", "jpeg", "jpe") || file.length() > 60 shl 20) return null
        val d = file.readBytes()
        val (w, h) = measure(d) ?: return null
        val head = String(d, 0, minOf(d.size, 1 shl 17), Charsets.ISO_8859_1)
        if ("ICC_PROFILE" in head || "Adobe" in head || "Exif" in head && turned(file)) return null
        return RichDoc.Block.Picture(d, false, w, h)
    }
    private fun turned(file: File) = runCatching { android.media.ExifInterface(file.path).getAttributeInt("Orientation", 1) != 1 }.getOrDefault(true)
}

/** A PDF of pictures, written page by page. */
private class PicturePdf(target: File) : AutoCloseable {
    private val out = BufferedOutputStream(target.outputStream(), 1 shl 16)
    private var position = 0L
    private val places = ArrayList<Long>(listOf(0L, 0L))
    private val pages = ArrayList<Int>()

    init { write("%PDF-1.4\n%\u00E2\u00E3\u00CF\u00D3\n") }
    private fun write(s: String) = write(s.toByteArray(Charsets.ISO_8859_1))
    private fun write(d: ByteArray) { out.write(d); position += d.size }
    private fun next(): Int { places += position; return places.size }

    fun add(jpeg: ByteArray, width: Int, height: Int) {
        // About the size of a sheet of A4, so that it prints sensibly.
        val scale = minOf(1.0, 842.0 / maxOf(width, height))
        val w = "%.2f".format(java.util.Locale.ROOT, width * scale)
        val h = "%.2f".format(java.util.Locale.ROOT, height * scale)
        val gray = parts(jpeg) == 1
        val image = next()
        write("$image 0 obj\n<</Type/XObject/Subtype/Image/Width $width/Height $height/ColorSpace/${if (gray) "DeviceGray" else "DeviceRGB"}/BitsPerComponent 8/Filter/DCTDecode/Length ${jpeg.size}>>\nstream\n")
        write(jpeg)
        write("\nendstream\nendobj\n")
        val draw = "q $w 0 0 $h 0 0 cm /I Do Q"
        val content = next()
        write("$content 0 obj\n<</Length ${draw.length}>>\nstream\n$draw\nendstream\nendobj\n")
        val page = next()
        write("$page 0 obj\n<</Type/Page/Parent 2 0 R/MediaBox[0 0 $w $h]/Resources<</XObject<</I $image 0 R>>>>/Contents $content 0 R>>\nendobj\n")
        pages += page
    }
    private fun parts(d: ByteArray): Int {
        var at = 2
        while (at + 9 < d.size) { val mark = d[at + 1].toInt() and 255; if (mark in 0xC0..0xCF && mark != 0xC4 && mark != 0xC8 && mark != 0xCC) return d[at + 9].toInt(); at += 2 + ((d[at + 2].toInt() and 255) shl 8 or (d[at + 3].toInt() and 255)) }
        return 3
    }
    fun finish() {
        places[0] = position
        write("1 0 obj\n<</Type/Catalog/Pages 2 0 R>>\nendobj\n")
        places[1] = position
        write("2 0 obj\n<</Type/Pages/Count ${pages.size}/Kids[${pages.joinToString(" ") { "$it 0 R" }}]>>\nendobj\n")
        val start = position
        write("xref\n0 ${places.size + 1}\n0000000000 65535 f \n" + places.joinToString("") { "%010d 00000 n \n".format(java.util.Locale.ROOT, it) })
        write("trailer\n<</Size ${places.size + 1}/Root 1 0 R>>\nstartxref\n$start\n%%EOF\n")
    }
    override fun close() = out.close()
}

/** How many pages a TIFF has, and which way up they are. */
internal object Tiff {
    class Page(val at: Int, /** As in EXIF */ val turn: Int)
    /** FFmpeg opens the first page only. So the page that's wanted becomes the first. */
    fun choose(file: File, page: Page) = RandomAccessFile(file, "rw").use { f -> val isLittle = f.readUnsignedByte() == 'I'.code; f.seek(4); f.writeInt(if (isLittle) Integer.reverseBytes(page.at) else page.at) }
    fun pages(file: File): List<Page> = RandomAccessFile(file, "r").use { f ->
        val isLittle = f.readUnsignedByte() == 'I'.code
        fun u16() = f.readUnsignedShort().let { if (isLittle) Integer.reverseBytes(it) ushr 16 else it }
        fun u32() = f.readInt().let { if (isLittle) Integer.reverseBytes(it) else it }.toLong() and 0xFFFFFFFFL
        val out = ArrayList<Page>()
        val seen = HashSet<Long>()
        try {
            f.seek(4)
            var at = u32()
            while (at > 0 && seen.add(at) && out.size < 5000) {
                f.seek(at)
                val count = u16()
                var turn = 1
                var isThumbnail = false
                for (i in 0 until count) { f.seek(at + 2 + i * 12L); val tag = u16(); f.seek(at + 10 + i * 12L); if (tag == 274) turn = u16() else if (tag == 254) isThumbnail = u32() and 1 == 1L }
                // Small copies of a page aren't pages.
                if (!isThumbnail || out.isEmpty()) out += Page(at.toInt(), turn)
                f.seek(at + 2 + count * 12L)
                at = u32()
            }
        } catch (_: java.io.EOFException) {}
        out
    }
}

/** Icons of a Mac. */
private object Icns {
    suspend fun read(d: ByteArray): Bitmap? {
        val b = ByteBuffer.wrap(d)
        val parts = LinkedHashMap<String, ByteArray>()
        var at = 8
        while (at + 8 <= d.size) { val size = b.getInt(at + 4); if (size < 8 || at + size > d.size) break; parts[String(d, at, 4, Charsets.ISO_8859_1)] = d.copyOfRange(at + 8, at + size); at += size }
        var best: Bitmap? = null
        for (part in parts.values.filter { it.size > 12 }) {
            val isPNG = part[0] == 0x89.toByte() && part[1] == 'P'.code.toByte()
            val isJP2 = String(part, 4, 4, Charsets.ISO_8859_1) == "jP  " || part[0] == 0xFF.toByte() && part[1] == 0x4F.toByte()
            val image = if (isPNG) Images.decode(part) else if (isJP2) { val f = File(Paths.temporary(), "icon.jp2"); f.writeBytes(part); runCatching { Images.load(f)[0] }.getOrNull() } else null
            if (image != null && image.width > (best?.width ?: 0)) best = image
        }
        if (best != null) return best
        for ((color, mask, size) in listOf(Triple("it32", "t8mk", 128), Triple("ih32", "h8mk", 48), Triple("il32", "l8mk", 32), Triple("is32", "s8mk", 16))) {
            val packed = parts[color] ?: continue
            val planes = unpack(if (color == "it32") packed.copyOfRange(4, packed.size) else packed, size * size * 3)
            val clear = parts[mask]
            val n = size * size
            return Bitmap.createBitmap(IntArray(n) { i -> (((clear?.getOrNull(i) ?: -1).toInt() and 255) shl 24) or ((planes[i].toInt() and 255) shl 16) or ((planes[n + i].toInt() and 255) shl 8) or (planes[2 * n + i].toInt() and 255) }, size, size, Bitmap.Config.ARGB_8888)
        }
        return null
    }
    /** All reds, then all greens, then all blues; repeated bytes are squeezed. */
    private fun unpack(d: ByteArray, size: Int): ByteArray {
        if (d.size == size) return d
        val out = ByteArray(size)
        var used = 0
        var i = 0
        while (i < d.size && used < size) {
            val n = d[i++].toInt() and 255
            if (n < 128) { val count = minOf(n + 1, size - used, d.size - i); d.copyInto(out, used, i, i + count); used += count; i += n + 1 }
            else if (i < d.size) { val count = minOf(n - 125, size - used); out.fill(d[i++], used, used + count); used += count }
        }
        return out
    }
}

/** Photoshop files with one layer. */
private object Psd {
    fun write(bitmap: Bitmap, target: File) {
        val w = bitmap.width
        val h = bitmap.height
        if (maxOf(w, h) > 30000) throw AppError("This picture is too large for Photoshop's format.")
        val see = bitmap.hasAlpha()
        val row = IntArray(w)
        /** One channel: how long every row is, and the rows. */
        fun channel(shift: Int): Pair<ShortArray, ByteArray> {
            val sizes = ShortArray(h)
            val out = ByteArrayOutputStream(w * h / 4)
            val line = ByteArray(w)
            for (y in 0 until h) { bitmap.getPixels(row, 0, w, 0, y, w, 1); for (x in 0 until w) line[x] = (row[x] ushr shift).toByte(); val before = out.size(); pack(line, out); sizes[y] = (out.size() - before).toShort() }
            return sizes to out.toByteArray()
        }
        val channels = listOf(16, 8, 0).map(::channel) + if (see) listOf(channel(24)) else emptyList()
        DataOutputStream(BufferedOutputStream(target.outputStream(), 1 shl 16)).use { out ->
            out.writeBytes("8BPS"); out.writeShort(1); out.write(ByteArray(6)); out.writeShort(channels.size); out.writeInt(h); out.writeInt(w); out.writeShort(8); out.writeShort(3)
            out.writeInt(0); out.writeInt(0)
            // Only a layer can be see-through. The whole picture follows once more for programs that don't look at layers.
            if (!see) out.writeInt(0) else {
                val sizes = channels.map { 2 + 2 * h + it.second.size }
                val record = 16 + 2 + 6 * 4 + 12 + 4 + 4 + 4 + 8
                val info = 2 + record + sizes.sum()
                val padding = info and 1
                out.writeInt(4 + info + padding + 4); out.writeInt(info + padding)
                out.writeShort(-1)
                for (n in listOf(0, 0, h, w)) out.writeInt(n)
                out.writeShort(4)
                for ((i, id) in listOf(0, 1, 2, -1).withIndex()) { out.writeShort(id); out.writeInt(sizes[i]) }
                out.writeBytes("8BIMnorm"); out.writeByte(255); out.writeByte(0); out.writeByte(0); out.writeByte(0)
                out.writeInt(4 + 4 + 8); out.writeInt(0); out.writeInt(0); out.writeByte(5); out.writeBytes("Layer"); out.write(ByteArray(2))
                for ((counts, data) in channels) { out.writeShort(1); for (n in counts) out.writeShort(n.toInt()); out.write(data) }
                if (padding == 1) out.writeByte(0)
                out.writeInt(0)
            }
            out.writeShort(1)
            for ((counts, _) in channels) for (n in counts) out.writeShort(n.toInt())
            for ((_, data) in channels) out.write(data)
        }
    }
    /** PackBits: "the next n as they are" or "this one n times". */
    private fun pack(d: ByteArray, out: ByteArrayOutputStream) {
        var i = 0
        while (i < d.size) {
            var same = 1
            while (i + same < d.size && same < 128 && d[i + same] == d[i]) same++
            if (same > 2) { out.write(1 - same); out.write(d[i].toInt()); i += same; continue }
            val start = i
            while (i < d.size && i - start < 128 && !(i + 2 < d.size && d[i] == d[i + 1] && d[i] == d[i + 2])) i++
            out.write(i - start - 1); out.write(d, start, i - start)
        }
    }
}

/** FFmpeg doesn't open WebP files that move, so their frames are taken out by hand. */
internal object WebpFrames {
    fun isAnimated(file: File): Boolean { val d = FileKind.readHead(file, 32); return d.size > 21 && String(d, 8, 8, Charsets.ISO_8859_1) == "WEBPVP8X" && d[20].toInt() and 2 != 0 }

    /** Pictures in [folder] and a list that tells FFmpeg how long each one stays. */
    fun unpack(file: File, folder: File): File {
        val b = Bytes(file.readBytes())
        fun u24(at: Int) = b.u16(at) or (b.u8(at + 2) shl 16)
        val canvas = Bitmap.createBitmap(u24(24) + 1, u24(27) + 1, Bitmap.Config.ARGB_8888)
        val draw = Canvas(canvas)
        val clean = Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR) }
        val list = StringBuilder("ffconcat version 1.0\n")
        var last = ""
        var at = 12
        var count = 0
        while (at + 8 <= b.size) {
            val size = b.i32(at + 4)
            if (size < 0 || at + 8 + size > b.size) break
            if (String(b.d, at, 4, Charsets.ISO_8859_1) == "ANMF") {
                val p = at + 8
                val x = u24(p) * 2; val y = u24(p + 3) * 2; val w = u24(p + 6) + 1; val h = u24(p + 9) + 1
                val flags = b.u8(p + 15)
                val body = b.slice(p + 16, size - 16)
                val hasAlpha = String(body, 0, 4, Charsets.ISO_8859_1) == "ALPH"
                val whole = LittleEndian().add("RIFF".encodeToByteArray()).add32(4 + body.size + if (hasAlpha) 18 else 0).add("WEBP".encodeToByteArray())
                if (hasAlpha) whole.add("VP8X".encodeToByteArray()).add32(10).add8(16, 0, 0, 0, (w - 1) and 255, (w - 1) shr 8 and 255, (w - 1) shr 16, (h - 1) and 255, (h - 1) shr 8 and 255, (h - 1) shr 16)
                val frame = Images.decode(whole.add(body).data) ?: throw AppError("This picture couldn't be read. It may be damaged.")
                val box = Rect(x, y, x + w, y + h)
                if (flags and 2 != 0) draw.drawRect(box, clean)
                draw.drawBitmap(frame, null, box, null)
                last = "f%05d.png".format(java.util.Locale.ROOT, count++)
                File(folder, last).writeBytes(Images.png(canvas))
                list.append("file $last\nduration ${maxOf(20, u24(p + 12)) / 1000.0}\n")
                if (flags and 1 != 0) draw.drawRect(box, clean)
                frame.recycle()
            }
            at += 8 + size + (size and 1)
        }
        // The last one counts only when something comes after it.
        return File(folder, "list.ffconcat").apply { writeText(list.append("file $last\n").toString()) }
    }
}

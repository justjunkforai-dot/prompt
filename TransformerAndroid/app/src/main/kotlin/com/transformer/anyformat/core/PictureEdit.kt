package com.transformer.anyformat.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/** A part of a picture, from 0 to 1 in both directions, or in pixels. */
data class Area(val x: Double, val y: Double, val width: Double, val height: Double) {
    val right get() = x + width
    val bottom get() = y + height
}
data class Extent(val width: Double, val height: Double)

/** What's to be done to a picture. It's mirrored and turned first, then straightened, then cut out, then made smaller. */
data class PictureEdit(
    /** Quarter turns clockwise. More than a full turn counts on, so that it can be seen turning in one direction. */
    val turns: Int = 0,
    val isMirrored: Boolean = false,
    /** Degrees clockwise. The picture grows with it, so that no corner stays empty. */
    val tilt: Double = 0.0,
    /** The part that stays, seen from the top left of the turned picture. */
    val crop: Area = whole,
    /** In pixels. Null: as many as there are. */
    val width: Int? = null,
    /** Without place, camera and date. */
    val isClean: Boolean = false,
) {
    @Suppress("EnumEntryName") enum class Shape(val word: String) { free("Free"), square("Square"), classic("4:3"), wide("16:9") }
    @Suppress("EnumEntryName") enum class Corner(val isLeft: Boolean, val isTop: Boolean) { topLeft(true, true), topRight(false, true), bottomLeft(true, false), bottomRight(false, false) }

    val quarter get() = turns.mod(4)
    val changesPicture get() = quarter != 0 || isMirrored || tilt != 0.0 || crop != whole || width != null

    // MARK: Changing it

    fun turn() = copy(turns = turns + 1, crop = Area(1 - crop.bottom, crop.x, crop.height, crop.width))
    /** Left and right change places on the screen, whichever way the picture is turned. */
    fun mirror() = copy(turns = -turns, isMirrored = !isMirrored, tilt = if (tilt == 0.0) 0.0 else -tilt, crop = crop.copy(x = 1 - crop.right))
    /** The largest frame there's room for, in the middle. */
    fun fit(ratio: Double?): PictureEdit {
        if (ratio == null) return this
        val wide = min(1.0, ratio)
        val high = min(1.0, 1 / ratio)
        return copy(crop = Area((1 - wide) / 2, (1 - high) / 2, wide, high))
    }
    /** The corner across stays where it is. */
    fun drag(corner: Corner, x: Double, y: Double, ratio: Double?): PictureEdit {
        val fixedX = if (corner.isLeft) crop.right else crop.x
        val fixedY = if (corner.isTop) crop.bottom else crop.y
        val roomX = if (corner.isLeft) fixedX else 1 - fixedX
        val roomY = if (corner.isTop) fixedY else 1 - fixedY
        var wide = min(roomX, max(LEAST, if (corner.isLeft) fixedX - x else x - fixedX))
        var high = min(roomY, max(LEAST, if (corner.isTop) fixedY - y else y - fixedY))
        if (ratio != null) {
            wide = max(wide, high * ratio)
            high = wide / ratio
            val shrink = minOf(1.0, roomX / wide, roomY / high)
            wide *= shrink
            high *= shrink
        }
        return copy(crop = Area(if (corner.isLeft) fixedX - wide else fixedX, if (corner.isTop) fixedY - high else fixedY, wide, high))
    }
    /** Moves the frame as far as there's picture. */
    fun slide(start: Area, x: Double, y: Double) = copy(crop = start.copy(x = min(max(0.0, start.x + x), 1 - start.width), y = min(max(0.0, start.y + y), 1 - start.height)))

    // MARK: Sizes

    fun turned(size: Extent) = if (quarter % 2 == 0) size else Extent(size.height, size.width)
    /** How much a tilted picture has to grow to fill its old shape. */
    fun growth(size: Extent): Double {
        if (tilt == 0.0 || size.width <= 0 || size.height <= 0) return 1.0
        val angle = Math.toRadians(abs(tilt))
        return cos(angle) + sin(angle) * max(size.width / size.height, size.height / size.width)
    }
    /** The frame in whole pixels of the turned picture. */
    fun area(size: Extent): Area {
        val full = turned(size)
        val x = round(crop.x * full.width)
        val y = round(crop.y * full.height)
        return Area(x, y, max(1.0, round(crop.right * full.width) - x), max(1.0, round(crop.bottom * full.height) - y))
    }
    /** Width and height of what comes out. */
    fun result(size: Extent): Extent {
        val cut = area(size)
        if (width == null || width <= 0) return Extent(cut.width, cut.height)
        // Making it larger ends where the memory of a phone does.
        val wide = min(width.toDouble(), max(cut.width, round(sqrt(MOST * cut.width / cut.height))))
        return Extent(wide, max(1.0, round(cut.height * wide / cut.width)))
    }

    // MARK: Doing it

    fun draw(image: Bitmap): Bitmap {
        if (!changesPicture) return image
        val size = Extent(image.width.toDouble(), image.height.toDouble())
        val full = turned(size)
        val cut = area(size)
        val out = result(size)
        val made = Bitmap.createBitmap(out.width.toInt(), out.height.toInt(), Bitmap.Config.ARGB_8888)
        made.setHasAlpha(image.hasAlpha())
        // Going down in one big step would skip most of the pixels.
        var source = image
        var scale = out.width / cut.width * growth(full)
        while (scale <= 0.5 && source.width > 1 && source.height > 1) {
            val half = Bitmap.createScaledBitmap(source, source.width / 2, source.height / 2, true)
            if (source !== image) source.recycle()
            source = half
            scale *= 2
        }
        Canvas(made).apply {
            scale((out.width / cut.width).toFloat(), (out.height / cut.height).toFloat())
            translate((full.width / 2 - cut.x).toFloat(), (full.height / 2 - cut.y).toFloat())
            rotate(tilt.toFloat())
            val larger = growth(full).toFloat()
            scale(larger, larger)
            rotate(quarter * 90f)
            if (isMirrored) scale(-1f, 1f)
            // Without smoothing the edge, or it would be a little see-through all around.
            drawBitmap(source, null, RectF((-size.width / 2).toFloat(), (-size.height / 2).toFloat(), (size.width / 2).toFloat(), (size.height / 2).toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        if (source !== image) source.recycle()
        return made
    }

    /** Writes the result into [folder]. The kind of file stays the same when the app can write it. */
    suspend fun save(file: File, folder: File): File {
        val own = file.extension.lowercase()
        val format = mapOf("jpeg" to "jpg", "jpe" to "jpg", "jfif" to "jpg", "heif" to "heic", "tif" to "tiff")[own] ?: own
        val stays = format in Images.targets && format !in setOf("svg", "ico", "icns")
        if (isClean && !changesPicture && stays) {
            val output = File(folder, file.name)
            if (Clean.strip(file, output)) return output
            output.delete()
        }
        val image = draw(Images.load(file)[0])
        val ext = if (stays) format else if (image.hasAlpha()) "png" else "jpg"
        val output = File(folder, if (stays) file.name else Paths.stem(file.name) + "." + ext)
        Images.write(image, output, ext, Quality.best)
        if (!isClean) runCatching { Clean.keep(file, output) }
        return output
    }

    companion object {
        val whole = Area(0.0, 0.0, 1.0, 1.0)
        /** The frame can't get smaller than this part of the picture. */
        const val LEAST = 0.06
        private const val MOST = 40_000_000.0
        /** Width by height, as parts of the picture. Upright pictures get upright frames. */
        fun ratio(shape: Shape, size: Extent): Double? {
            if (size.width <= 0 || size.height <= 0) return null
            val wide = when (shape) { Shape.free -> return null; Shape.square -> 1.0; Shape.classic -> 4.0 / 3; Shape.wide -> 16.0 / 9 }
            return (if (size.width >= size.height) wide else 1 / wide) * size.height / size.width
        }
    }
}

/** What a picture file says about the place, the camera and the time. */
object Clean {
    private val told = listOf(
        "Make", "Model", "Software", "Artist", "Copyright", "ImageDescription", "DateTime", "DateTimeOriginal", "DateTimeDigitized", "OffsetTime", "OffsetTimeOriginal", "OffsetTimeDigitized", "SubSecTime", "SubSecTimeOriginal", "SubSecTimeDigitized",
        "ExposureTime", "FNumber", "ExposureProgram", "PhotographicSensitivity", "ShutterSpeedValue", "ApertureValue", "BrightnessValue", "ExposureBiasValue", "MaxApertureValue", "MeteringMode", "LightSource", "Flash", "FocalLength", "FocalLengthIn35mmFilm",
        "ExposureMode", "WhiteBalance", "DigitalZoomRatio", "SceneCaptureType", "SubjectDistance", "UserComment", "LensMake", "LensModel", "LensSpecification", "BodySerialNumber", "LensSerialNumber", "CameraOwnerName",
        "GPSLatitude", "GPSLatitudeRef", "GPSLongitude", "GPSLongitudeRef", "GPSAltitude", "GPSAltitudeRef", "GPSTimeStamp", "GPSDateStamp", "GPSSpeed", "GPSSpeedRef", "GPSImgDirection", "GPSImgDirectionRef", "GPSDestBearing", "GPSDestBearingRef", "GPSHPositioningError",
    )
    /** Writes the details of one picture into another, whose size and direction may have changed. Only JPEG, PNG and WebP take them. */
    fun keep(from: File, to: File) {
        if (to.extension.lowercase() !in setOf("jpg", "jpeg", "jpe", "jfif", "png", "webp")) return
        val old = ExifInterface(from)
        val all = told.mapNotNull { tag -> old.getAttribute(tag)?.let { tag to it } }
        if (all.isEmpty()) return
        // It writes a copy next to the file. If that goes wrong, the picture is still there.
        ExifInterface(to).apply { for ((tag, value) in all) setAttribute(tag, value); setAttribute(ExifInterface.TAG_ORIENTATION, "1"); saveAttributes() }
    }

    /** Takes everything out but the picture, without compressing it again. Only some formats can do that. */
    fun strip(file: File, output: File): Boolean {
        val done = runCatching {
            RandomAccessFile(file, "r").use { from ->
                output.outputStream().buffered(1 shl 16).use { to ->
                    val head = ByteArray(12).also { from.readFully(it) }
                    from.seek(0)
                    when {
                        head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() -> jpeg(from, to, ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1))
                        // Lying on its side, it would have to be drawn again.
                        ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) > 1 -> false
                        String(head, 1, 3, Charsets.ISO_8859_1) == "PNG" -> png(from, to)
                        String(head, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> webp(from, to)
                        else -> false
                    }
                }
            }
        }.getOrDefault(false)
        return done && FileFacts.tells(output).let { !it.place && it.camera == null }
    }

    private fun copy(from: RandomAccessFile, to: OutputStream, length: Long) {
        val block = ByteArray(1 shl 16)
        var left = length
        while (left > 0) { val n = min(left, block.size.toLong()).toInt(); from.readFully(block, 0, n); to.write(block, 0, n); left -= n }
    }

    private fun jpeg(from: RandomAccessFile, to: OutputStream, way: Int): Boolean {
        from.skipBytes(2)
        to.write(byteArrayOf(-1, 0xD8.toByte()))
        // Which way is up has to stay, or the picture would lie on its side.
        if (way in 2..8) to.write(byteArrayOf(-1, 0xE1.toByte(), 0, 34) + "Exif\u0000\u0000MM\u0000*\u0000\u0000\u0000\u0008\u0000\u0001\u0001\u0012\u0000\u0003\u0000\u0000\u0000\u0001\u0000".toByteArray(Charsets.ISO_8859_1) + byteArrayOf(way.toByte(), 0, 0, 0, 0, 0, 0))
        while (true) {
            if (from.read() != 0xFF) return false
            var mark = from.read()
            while (mark == 0xFF) mark = from.read()
            // What comes after the picture is dropped: small films, for example, that know their place as well.
            if (mark == 0xD9) { to.write(byteArrayOf(-1, 0xD9.toByte())); return true }
            if (mark <= 0) return false
            val length = from.readUnsignedShort()
            if (length < 2) return false
            val part = ByteArray(length - 2).also { from.readFully(it) }
            // The beginning, the colours and how they were encoded belong to the picture.
            val stays = mark !in 0xE0..0xEF && mark != 0xFE || mark == 0xE0 && String(part, 0, min(4, part.size), Charsets.ISO_8859_1) == "JFIF" || mark == 0xEE || mark == 0xE2 && String(part, 0, min(11, part.size), Charsets.ISO_8859_1) == "ICC_PROFILE"
            if (stays) { to.write(byteArrayOf(-1, mark.toByte(), (length shr 8).toByte(), length.toByte())); to.write(part) }
            if (mark == 0xDA) picture(from, to)
        }
    }
    /** Up to the next mark that isn't a part of it. */
    private fun picture(from: RandomAccessFile, to: OutputStream) {
        val block = ByteArray(1 shl 16)
        while (true) {
            val start = from.filePointer
            val n = from.read(block)
            if (n < 2) throw AppError("The picture ends too early.")
            var i = 0
            while (i < n - 1) {
                if (block[i] == 0xFF.toByte()) {
                    val next = block[i + 1].toInt() and 255
                    if (next != 0 && next !in 0xD0..0xD7 && next != 0xFF) { to.write(block, 0, i); from.seek(start + i); return }
                }
                i++
            }
            // The last byte may be the first half of a mark.
            to.write(block, 0, n - 1)
            from.seek(start + n - 1)
        }
    }

    private fun png(from: RandomAccessFile, to: OutputStream): Boolean {
        copy(from, to, 8)
        while (true) {
            val at = from.filePointer
            val length = from.readInt().toLong() and 0xFFFFFFFFL
            val name = ByteArray(4).also { from.readFully(it) }.toString(Charsets.ISO_8859_1)
            if (name in setOf("tEXt", "zTXt", "iTXt", "eXIf", "tIME")) from.seek(at + length + 12) else { from.seek(at); copy(from, to, length + 12) }
            if (name == "IEND") return true
        }
    }

    private fun webp(from: RandomAccessFile, to: OutputStream): Boolean {
        val end = min(from.length(), 8 + (Integer.reverseBytes(from.run { seek(4); readInt() }).toLong() and 0xFFFFFFFFL))
        class Part(val name: String, val at: Long, val long: Long)
        val parts = ArrayList<Part>()
        var at = 12L
        while (at + 8 <= end) {
            from.seek(at)
            val name = ByteArray(4).also { from.readFully(it) }.toString(Charsets.ISO_8859_1)
            val length = Integer.reverseBytes(from.readInt()).toLong() and 0xFFFFFFFFL
            val long = 8 + length + length % 2
            if (name != "EXIF" && name != "XMP ") parts += Part(name, at, min(long, end - at))
            at += long
        }
        val whole = 4 + parts.sumOf { it.long }
        fun little(n: Long) = ByteArray(4) { (n shr (8 * it)).toByte() }
        to.write("RIFF".toByteArray() + little(whole) + "WEBP".toByteArray())
        for (part in parts) {
            from.seek(part.at)
            if (part.name == "VP8X") {
                // It also tells whether there are details.
                val head = ByteArray(part.long.toInt()).also { from.readFully(it) }
                head[8] = (head[8].toInt() and 0b11110011).toByte()
                to.write(head)
            } else copy(from, to, part.long)
        }
        return parts.isNotEmpty()
    }
}

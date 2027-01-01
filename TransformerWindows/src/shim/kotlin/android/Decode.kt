@file:Suppress("unused", "UNUSED_PARAMETER")
package android.graphics

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.max
import org.jetbrains.skia.AnimationDisposalMode
import org.jetbrains.skia.AnimationFrameInfo
import org.jetbrains.skia.Codec
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedOrigin
import org.jetbrains.skia.ImageInfo

/** The way a photo has to be turned to stand upright, as a matrix and whether it lies on its side. */
private fun upright(origin: EncodedOrigin, w: Float, h: Float): Pair<Matrix, Boolean>? {
    fun m(vararg v: Float) = Matrix().apply { setValues(floatArrayOf(*v, 0f, 0f, 1f)) }
    return when (origin) {
        EncodedOrigin.TOP_LEFT -> null
        EncodedOrigin.TOP_RIGHT -> m(-1f, 0f, w, 0f, 1f, 0f) to false
        EncodedOrigin.BOTTOM_RIGHT -> m(-1f, 0f, w, 0f, -1f, h) to false
        EncodedOrigin.BOTTOM_LEFT -> m(1f, 0f, 0f, 0f, -1f, h) to false
        EncodedOrigin.LEFT_TOP -> m(0f, 1f, 0f, 1f, 0f, 0f) to true
        EncodedOrigin.RIGHT_TOP -> m(0f, -1f, h, 1f, 0f, 0f) to true
        EncodedOrigin.RIGHT_BOTTOM -> m(0f, -1f, h, -1f, 0f, w) to true
        EncodedOrigin.LEFT_BOTTOM -> m(0f, 1f, 0f, -1f, 0f, w) to true
        else -> null
    }
}
private fun codec(data: ByteArray): Codec? = try { Codec.makeFromData(Data.makeFromBytes(data)) } catch (_: Exception) { null }

private fun read(codec: Codec, frame: Int, before: Bitmap?): Bitmap {
    val to = before ?: Bitmap(org.jetbrains.skia.Bitmap().also { if (!it.allocPixels(ImageInfo(codec.width, codec.height, ColorType.N32, if (codec.alphaType == ColorAlphaType.OPAQUE) ColorAlphaType.OPAQUE else ColorAlphaType.PREMUL, org.jetbrains.skia.ColorSpace.sRGB))) throw OutOfMemoryError("${codec.width} × ${codec.height} pixels") })
    // What's missing at the end of a half-downloaded photo stays grey, like on the phone.
    try { if (codec.frameCount > 1) codec.readPixels(to.skia, frame) else codec.readPixels(to.skia) } catch (e: Exception) { if ("ncomplete" !in e.message.orEmpty() && "rror in input" !in e.message.orEmpty()) throw IOException(e.message) }
    to.touched()
    return to
}

/** The same picture in another size. The large one was only needed on the way there: a photo takes hundreds of megabytes that Java doesn't see, and a list of covers some gigabytes, until it cleans up. */
private fun smaller(from: Bitmap, w: Int, h: Int): Bitmap = Bitmap.createScaledBitmap(from, w, h, true).also { if (it !== from) from.recycle() }

object BitmapFactory {
    class Options { @JvmField var inJustDecodeBounds = false; @JvmField var inSampleSize = 1; @JvmField var outWidth = -1; @JvmField var outHeight = -1; @JvmField var outMimeType: String? = null; @JvmField var inMutable = false }
    @JvmStatic fun decodeFile(path: String, options: Options? = null): Bitmap? = try { File(path).readBytes().let { decodeByteArray(it, 0, it.size, options) } } catch (_: IOException) { null }
    /** Doesn't turn photos upright, like the original. */
    @JvmStatic fun decodeByteArray(data: ByteArray, offset: Int, length: Int, options: Options? = null): Bitmap? {
        val codec = codec(if (offset == 0 && length == data.size) data else data.copyOfRange(offset, offset + length)) ?: return null
        options?.let { it.outWidth = codec.width; it.outHeight = codec.height; it.outMimeType = "image/" + codec.encodedImageFormat.name.lowercase(); if (it.inJustDecodeBounds) return null }
        val by = max(1, options?.inSampleSize ?: 1)
        return try { read(codec, 0, null).let { if (by == 1) it else smaller(it, max(1, it.width / by), max(1, it.height / by)) } } catch (_: IOException) { null }
    }
}

class ImageDecoder private constructor() {
    class Source internal constructor(internal val read: () -> ByteArray)
    class Size(val width: Int, val height: Int)
    class ImageInfo(val size: Size, val mimeType: String, val isAnimated: Boolean)
    fun interface OnHeaderDecodedListener { fun onHeaderDecoded(decoder: ImageDecoder, info: ImageInfo, source: Source) }
    fun interface OnPartialImageListener { fun onPartialImage(problem: Exception): Boolean }

    var allocator = ALLOCATOR_DEFAULT
    private var target: Size? = null
    fun setTargetSize(w: Int, h: Int) { target = Size(w, h) }
    fun setTargetColorSpace(space: ColorSpace) {}
    fun setOnPartialImageListener(listener: OnPartialImageListener?) {}

    companion object {
        const val ALLOCATOR_DEFAULT = 0
        const val ALLOCATOR_SOFTWARE = 1
        @JvmStatic fun createSource(file: File) = Source { file.readBytes() }
        @JvmStatic fun createSource(data: ByteBuffer) = Source { if (data.hasArray() && data.remaining() == data.array().size) data.array() else ByteArray(data.remaining()).also { data.duplicate().get(it) } }
        @JvmStatic fun createSource(resolver: android.content.ContentResolver, uri: android.net.Uri) = Source { resolver.openInputStream(uri)!!.use { it.readBytes() } }

        private fun <T> decode(source: Source, listener: OnHeaderDecodedListener?, body: (Codec, Size?) -> T): T {
            val codec = codec(source.read()) ?: throw IOException("No picture")
            val lies = upright(codec.encodedOrigin, 1f, 1f)?.second == true
            val size = if (lies) Size(codec.height, codec.width) else Size(codec.width, codec.height)
            val decoder = ImageDecoder()
            listener?.onHeaderDecoded(decoder, ImageInfo(size, "image/" + codec.encodedImageFormat.name.lowercase(), codec.frameCount > 1), source)
            return body(codec, decoder.target?.takeIf { it.width != size.width || it.height != size.height })
        }
        internal fun finished(codec: Codec, raw: Bitmap, target: Size?): Bitmap {
            var now = raw
            upright(codec.encodedOrigin, raw.width.toFloat(), raw.height.toFloat())?.let { (turn, lies) ->
                val new = Bitmap.createBitmap(if (lies) raw.height else raw.width, if (lies) raw.width else raw.height)
                Canvas(new).drawBitmap(raw, turn, null); new.setHasAlpha(raw.hasAlpha()); raw.recycle(); now = new
            }
            return if (target == null) now else smaller(now, target.width, target.height)
        }
        @JvmStatic fun decodeBitmap(source: Source, listener: OnHeaderDecodedListener? = null): Bitmap = decode(source, listener) { codec, target -> finished(codec, read(codec, 0, null), target) }
        @JvmStatic fun decodeDrawable(source: Source, listener: OnHeaderDecodedListener? = null): android.graphics.drawable.Drawable = decode(source, listener) { codec, target ->
            if (codec.frameCount > 1) android.graphics.drawable.AnimatedImageDrawable(codec, target ?: Size(codec.width, codec.height)) else android.graphics.drawable.BitmapDrawable(finished(codec, read(codec, 0, null), target))
        }
        /** One picture of those that move. Nobody draws on it any more, and when Skia knows that, it isn't copied to be shown. */
        internal fun frame(codec: Codec, n: Int): Bitmap = read(codec, n, null).also { it.skia.setImmutable() }
        /**
         * The one after [last], painted over a copy of it. When it has to begin with nothing, Skia paints all of those before it first, every time: the hundredth would take a hundred times as long.
         * Null when that isn't how this one is made.
         */
        internal fun frameAfter(codec: Codec, n: Int, about: AnimationFrameInfo, before: AnimationFrameInfo, last: Bitmap): Bitmap? {
            if (about.requiredFrame !in 0 until n || before.disposalMethod == AnimationDisposalMode.RESTORE_PREVIOUS) return null
            val to = org.jetbrains.skia.Bitmap()
            return try { if (!to.allocPixels(last.skia.imageInfo) || !last.image.readPixels(to)) { to.close(); return null }; codec.readPixels(to, n, n - 1); to.setImmutable(); Bitmap(to) } catch (_: Exception) { to.close(); null }
        }
    }
}

/** Parts of a big picture. Skia can't read only a part of one, so the whole picture stays here while it's looked at closely. */
class BitmapRegionDecoder private constructor(private val whole: Bitmap) {
    val width get() = whole.width
    val height get() = whole.height
    fun decodeRegion(area: Rect, options: BitmapFactory.Options?): Bitmap {
        val by = max(1, options?.inSampleSize ?: 1)
        val out = Bitmap.createBitmap(max(1, area.width() / by), max(1, area.height() / by))
        Canvas(out).drawBitmap(whole, area, RectF(0f, 0f, out.width.toFloat(), out.height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }
    fun recycle() = whole.recycle()
    companion object { @JvmStatic fun newInstance(path: String, share: Boolean): BitmapRegionDecoder? = BitmapFactory.decodeFile(path)?.let { it.skia.setImmutable(); BitmapRegionDecoder(it) } }
}

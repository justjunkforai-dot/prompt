@file:Suppress("unused", "UNUSED_PARAMETER")
package android.graphics

import java.awt.font.TextAttribute
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.Color4f
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterBlurMode
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Gradient
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PaintStrokeCap
import org.jetbrains.skia.PaintStrokeJoin
import org.jetbrains.skia.PathBuilder
import org.jetbrains.skia.PathDirection
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.SamplingMode

// The part of Android's drawing that the app uses, on Skia, which is what Android draws with too.

private typealias SkBitmap = org.jetbrains.skia.Bitmap
private typealias SkImage = org.jetbrains.skia.Image
private typealias SkPaint = org.jetbrains.skia.Paint
private typealias SkRect = org.jetbrains.skia.Rect
private typealias SkShader = org.jetbrains.skia.Shader

// MARK: Shapes

class Point(@JvmField var x: Int = 0, @JvmField var y: Int = 0) { fun set(x: Int, y: Int) { this.x = x; this.y = y } }

data class Rect(@JvmField var left: Int = 0, @JvmField var top: Int = 0, @JvmField var right: Int = 0, @JvmField var bottom: Int = 0) {
    val isEmpty: Boolean get() = left >= right || top >= bottom
    fun exactCenterX() = (left + right) * 0.5f
    fun exactCenterY() = (top + bottom) * 0.5f
    fun width() = right - left
    fun height() = bottom - top
    fun set(l: Int, t: Int, r: Int, b: Int) { left = l; top = t; right = r; bottom = b }
}

data class RectF(@JvmField var left: Float = 0f, @JvmField var top: Float = 0f, @JvmField var right: Float = 0f, @JvmField var bottom: Float = 0f) {
    constructor(r: Rect) : this(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat())
    fun width() = right - left
    fun height() = bottom - top
    fun centerX() = (left + right) / 2
    fun centerY() = (top + bottom) / 2
    fun set(l: Float, t: Float, r: Float, b: Float) { left = l; top = t; right = r; bottom = b }
    fun set(r: RectF) = set(r.left, r.top, r.right, r.bottom)
    fun inset(x: Float, y: Float) { left += x; top += y; right -= x; bottom -= y }
    fun offset(x: Float, y: Float) { left += x; top += y; right += x; bottom += y }
    fun contains(x: Float, y: Float) = x >= left && x < right && y >= top && y < bottom
    internal val skia get() = SkRect(min(left, right), min(top, bottom), max(left, right), max(top, bottom))
}

object Color {
    const val BLACK = -0x1000000
    const val WHITE = -1
    const val TRANSPARENT = 0
    @JvmStatic fun alpha(c: Int) = c ushr 24
    @JvmStatic fun red(c: Int) = c shr 16 and 255
    @JvmStatic fun green(c: Int) = c shr 8 and 255
    @JvmStatic fun blue(c: Int) = c and 255
    @JvmStatic fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b
    @JvmStatic fun rgb(r: Int, g: Int, b: Int) = argb(255, r, g, b)
    @JvmStatic fun parseColor(text: String): Int {
        require(text.startsWith("#") && (text.length == 7 || text.length == 9)) { "Unknown color" }
        return text.drop(1).toLong(16).let { if (text.length == 7) it or 0xFF000000 else it }.toInt()
    }
    @JvmStatic fun RGBToHSV(r: Int, g: Int, b: Int, hsv: FloatArray) {
        val high = maxOf(r, g, b); val low = minOf(r, g, b); val span = (high - low).toFloat()
        hsv[2] = high / 255f
        hsv[1] = if (high == 0) 0f else span / high
        hsv[0] = if (span == 0f) 0f else 60 * when (high) { r -> (g - b) / span + (if (g < b) 6 else 0); g -> (b - r) / span + 2; else -> (r - g) / span + 4 }
    }
    @JvmStatic fun colorToHSV(c: Int, hsv: FloatArray) = RGBToHSV(red(c), green(c), blue(c), hsv)
    @JvmStatic fun HSVToColor(hsv: FloatArray): Int = HSVToColor(255, hsv)
    @JvmStatic fun HSVToColor(alpha: Int, hsv: FloatArray): Int {
        val h = ((hsv[0] % 360) + 360) % 360 / 60; val s = hsv[1].coerceIn(0f, 1f); val v = hsv[2].coerceIn(0f, 1f)
        fun f(n: Int): Int { val k = (n + h) % 6; return ((v - v * s * max(0f, min(min(k, 4 - k), 1f))) * 255 + 0.5f).toInt() }
        return argb(alpha, f(5), f(3), f(1))
    }
}

/** Three rows of three numbers. "set" starts anew, "pre" happens before what's there, "post" after it. */
class Matrix() {
    internal var m = IDENTITY.copyOf()
    constructor(from: Matrix) : this() { set(from) }
    fun reset() { m = IDENTITY.copyOf() }
    fun set(from: Matrix?) { m = from?.m?.copyOf() ?: IDENTITY.copyOf() }
    fun setScale(x: Float, y: Float) { m = scale(x, y, 0f, 0f) }
    fun setScale(x: Float, y: Float, px: Float, py: Float) { m = scale(x, y, px, py) }
    fun setTranslate(x: Float, y: Float) { m = move(x, y) }
    fun setRotate(degrees: Float) { m = turn(degrees, 0f, 0f) }
    fun setRotate(degrees: Float, px: Float, py: Float) { m = turn(degrees, px, py) }
    fun setValues(v: FloatArray) { m = v.copyOf(9) }
    fun getValues(v: FloatArray) { m.copyInto(v) }
    fun preTranslate(x: Float, y: Float) = pre(move(x, y))
    fun preScale(x: Float, y: Float) = pre(scale(x, y, 0f, 0f))
    fun preRotate(degrees: Float) = pre(turn(degrees, 0f, 0f))
    fun preConcat(other: Matrix) = pre(other.m)
    fun postTranslate(x: Float, y: Float) = post(move(x, y))
    fun postScale(x: Float, y: Float) = post(scale(x, y, 0f, 0f))
    fun postScale(x: Float, y: Float, px: Float, py: Float) = post(scale(x, y, px, py))
    fun postRotate(degrees: Float) = post(turn(degrees, 0f, 0f))
    fun postRotate(degrees: Float, px: Float, py: Float) = post(turn(degrees, px, py))
    fun postConcat(other: Matrix) = post(other.m)
    private fun pre(n: FloatArray): Boolean { m = times(m, n); return true }
    private fun post(n: FloatArray): Boolean { m = times(n, m); return true }
    fun mapPoints(p: FloatArray) {
        for (i in 0 until p.size - 1 step 2) {
            val x = p[i]; val y = p[i + 1]; val w = m[6] * x + m[7] * y + m[8]
            p[i] = (m[0] * x + m[1] * y + m[2]) / w; p[i + 1] = (m[3] * x + m[4] * y + m[5]) / w
        }
    }
    fun mapRect(r: RectF): Boolean {
        val p = floatArrayOf(r.left, r.top, r.right, r.top, r.right, r.bottom, r.left, r.bottom); mapPoints(p)
        r.set(minOf(p[0], p[2], min(p[4], p[6])), minOf(p[1], p[3], min(p[5], p[7])), maxOf(p[0], p[2], max(p[4], p[6])), maxOf(p[1], p[3], max(p[5], p[7])))
        return true
    }
    internal val skia get() = Matrix33(m[0], m[1], m[2], m[3], m[4], m[5], m[6], m[7], m[8])
    override fun equals(other: Any?) = other is Matrix && m.contentEquals(other.m)
    override fun hashCode() = m.contentHashCode()

    companion object {
        private val IDENTITY = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        private fun move(x: Float, y: Float) = floatArrayOf(1f, 0f, x, 0f, 1f, y, 0f, 0f, 1f)
        private fun scale(x: Float, y: Float, px: Float, py: Float) = floatArrayOf(x, 0f, px - x * px, 0f, y, py - y * py, 0f, 0f, 1f)
        private fun turn(degrees: Float, px: Float, py: Float): FloatArray {
            val a = Math.toRadians(degrees.toDouble()); val c = cos(a).toFloat(); val s = sin(a).toFloat()
            return floatArrayOf(c, -s, px - c * px + s * py, s, c, py - s * px - c * py, 0f, 0f, 1f)
        }
        internal fun times(a: FloatArray, b: FloatArray) = FloatArray(9) { val r = it / 3 * 3; val c = it % 3; a[r] * b[c] + a[r + 1] * b[c + 3] + a[r + 2] * b[c + 6] }
    }
}

/** Turns flat things in space. The eye is 8 inches of 72 points away, like Android's. */
class Camera {
    private var m = start()
    private val saved = ArrayDeque<DoubleArray>()
    private var far = 8f * 72
    fun save() { saved.addLast(m.copyOf()) }
    fun restore() { m = saved.removeLast() }
    fun setLocation(x: Float, y: Float, z: Float) { far = -z * 72 }
    fun translate(x: Float, y: Float, z: Float) = mix(doubleArrayOf(1.0, 0.0, 0.0, x.toDouble(), 0.0, 1.0, 0.0, y.toDouble(), 0.0, 0.0, 1.0, z.toDouble(), 0.0, 0.0, 0.0, 1.0))
    fun rotateX(degrees: Float) { val a = Math.toRadians(degrees.toDouble()); val c = cos(a); val s = sin(a); mix(doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, c, -s, 0.0, 0.0, s, c, 0.0, 0.0, 0.0, 0.0, 1.0)) }
    fun rotateY(degrees: Float) { val a = Math.toRadians(degrees.toDouble()); val c = cos(a); val s = sin(a); mix(doubleArrayOf(c, 0.0, -s, 0.0, 0.0, 1.0, 0.0, 0.0, s, 0.0, c, 0.0, 0.0, 0.0, 0.0, 1.0)) }
    fun rotateZ(degrees: Float) { val a = Math.toRadians(degrees.toDouble()); val c = cos(a); val s = sin(a); mix(doubleArrayOf(c, -s, 0.0, 0.0, s, c, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0)) }
    private fun mix(n: DoubleArray) { m = DoubleArray(16) { val r = it / 4 * 4; val c = it % 4; m[r] * n[c] + m[r + 1] * n[c + 4] + m[r + 2] * n[c + 8] + m[r + 3] * n[c + 12] } }
    /** Up is up in space, and down on a screen. */
    fun getMatrix(out: Matrix) {
        fun at(r: Int, c: Int) = m[r * 4 + c]
        val d = far.toDouble()
        out.m = doubleArrayOf(at(0, 0), -at(0, 1), at(0, 3), -at(1, 0), at(1, 1), -at(1, 3), at(2, 0) / d, -at(2, 1) / d, 1 + at(2, 3) / d).map { it.toFloat() }.toFloatArray()
    }
    private fun start() = DoubleArray(16) { if (it % 5 == 0) 1.0 else 0.0 }
}

class Path {
    enum class Direction { CW, CCW }
    enum class FillType { WINDING, EVEN_ODD }
    internal val made = PathBuilder()
    var fillType = FillType.WINDING
        set(value) { field = value; made.setFillType(if (value == FillType.EVEN_ODD) org.jetbrains.skia.PathFillMode.EVEN_ODD else org.jetbrains.skia.PathFillMode.WINDING) }
    fun moveTo(x: Float, y: Float) { made.moveTo(x, y) }
    fun lineTo(x: Float, y: Float) { made.lineTo(x, y) }
    fun quadTo(a: Float, b: Float, x: Float, y: Float) { made.quadTo(a, b, x, y) }
    fun cubicTo(a: Float, b: Float, c: Float, d: Float, x: Float, y: Float) { made.cubicTo(a, b, c, d, x, y) }
    fun close() { made.closePath() }
    fun reset() { made.reset() }
    fun addRect(l: Float, t: Float, r: Float, b: Float, way: Direction) { made.addRect(l, t, r, b, way.skia, 0) }
    fun addRect(r: RectF, way: Direction) = addRect(r.left, r.top, r.right, r.bottom, way)
    fun addOval(r: RectF, way: Direction) { made.addOval(r.skia, way.skia, 1) }
    fun addCircle(x: Float, y: Float, radius: Float, way: Direction) { made.addCircle(x, y, radius, way.skia) }
    fun addRoundRect(r: RectF, x: Float, y: Float, way: Direction) { made.addRRect(r.left, r.top, r.right, r.bottom, floatArrayOf(x, y), way.skia, 0) }
    fun addPath(other: Path) { made.addPath(other.made.snapshot(), org.jetbrains.skia.PathAddMode.APPEND) }
    private val Direction.skia get() = if (this == Direction.CW) PathDirection.CLOCKWISE else PathDirection.COUNTER_CLOCKWISE
    internal fun awt(): java.awt.geom.Path2D.Float = java.awt.geom.Path2D.Float(if (fillType == FillType.EVEN_ODD) 0 else 1).also { out ->
        for (s in made.snapshot()) { s ?: continue
            when (s.verb) {
                org.jetbrains.skia.PathVerb.MOVE -> out.moveTo(s.p0!!.x, s.p0!!.y)
                org.jetbrains.skia.PathVerb.LINE -> out.lineTo(s.p1!!.x, s.p1!!.y)
                org.jetbrains.skia.PathVerb.QUAD -> out.quadTo(s.p1!!.x, s.p1!!.y, s.p2!!.x, s.p2!!.y)
                // Close enough to a slice of an ellipse, which is all this is used for.
                org.jetbrains.skia.PathVerb.CONIC -> { val w = s.conicWeight; val k = 4 * w / (3 * (1 + w)); val (a, b, c) = Triple(s.p0!!, s.p1!!, s.p2!!); out.curveTo(a.x + (b.x - a.x) * k, a.y + (b.y - a.y) * k, c.x + (b.x - c.x) * k, c.y + (b.y - c.y) * k, c.x, c.y) }
                org.jetbrains.skia.PathVerb.CUBIC -> out.curveTo(s.p1!!.x, s.p1!!.y, s.p2!!.x, s.p2!!.y, s.p3!!.x, s.p3!!.y)
                org.jetbrains.skia.PathVerb.CLOSE -> out.closePath()
                else -> {}
            }
        }
    }
}

// MARK: Paint

object PorterDuff { enum class Mode(internal val skia: BlendMode) {
    CLEAR(BlendMode.CLEAR), SRC(BlendMode.SRC), SRC_OVER(BlendMode.SRC_OVER), SRC_IN(BlendMode.SRC_IN), SRC_ATOP(BlendMode.SRC_ATOP), DST_IN(BlendMode.DST_IN), DST_OUT(BlendMode.DST_OUT), DST_OVER(BlendMode.DST_OVER), MULTIPLY(BlendMode.MODULATE), SCREEN(BlendMode.SCREEN), ADD(BlendMode.PLUS), OVERLAY(BlendMode.OVERLAY),
} }
class PorterDuffXfermode(internal val mode: PorterDuff.Mode)
open class ColorFilter internal constructor(internal val skia: org.jetbrains.skia.ColorFilter?)
class PorterDuffColorFilter(color: Int, mode: PorterDuff.Mode) : ColorFilter(org.jetbrains.skia.ColorFilter.makeBlend(color, mode.skia))
class BlurMaskFilter(radius: Float, blur: Blur) {
    enum class Blur(internal val skia: FilterBlurMode) { NORMAL(FilterBlurMode.NORMAL), SOLID(FilterBlurMode.SOLID), OUTER(FilterBlurMode.OUTER), INNER(FilterBlurMode.INNER) }
    internal val skia = org.jetbrains.skia.MaskFilter.makeBlur(blur.skia, radius * 0.57735f + 0.5f, true)
}

open class Paint(flags: Int = 0) {
    constructor(from: Paint) : this() { take(from) }
    enum class Align { LEFT, CENTER, RIGHT }
    enum class Style { FILL, STROKE, FILL_AND_STROKE }
    enum class Cap(internal val skia: PaintStrokeCap) { BUTT(PaintStrokeCap.BUTT), ROUND(PaintStrokeCap.ROUND), SQUARE(PaintStrokeCap.SQUARE) }
    enum class Join(internal val skia: PaintStrokeJoin) { MITER(PaintStrokeJoin.MITER), ROUND(PaintStrokeJoin.ROUND), BEVEL(PaintStrokeJoin.BEVEL) }
    class FontMetrics(@JvmField val ascent: Float, @JvmField val descent: Float, @JvmField val leading: Float) { @JvmField val top = ascent; @JvmField val bottom = descent }

    var isAntiAlias = flags and ANTI_ALIAS_FLAG != 0; set(value) { field = value; brush.isAntiAlias = value }
    var isFilterBitmap = flags and FILTER_BITMAP_FLAG != 0
    var color: Int = Color.BLACK; set(value) { field = value; brush.color = value }
    var alpha: Int get() = color ushr 24; set(value) { color = (value.coerceIn(0, 255) shl 24) or (color and 0xFFFFFF) }
    var style = Style.FILL; set(value) { field = value; brush.mode = when (value) { Style.FILL -> PaintMode.FILL; Style.STROKE -> PaintMode.STROKE; else -> PaintMode.STROKE_AND_FILL } }
    var strokeWidth = 0f; set(value) { field = value; brush.strokeWidth = value }
    var strokeCap = Cap.BUTT; set(value) { field = value; brush.strokeCap = value.skia }
    var strokeJoin = Join.MITER; set(value) { field = value; brush.strokeJoin = value.skia }
    var shader: Shader? = null
    var xfermode: PorterDuffXfermode? = null; set(value) { field = value; brush.blendMode = value?.mode?.skia ?: BlendMode.SRC_OVER }
    var colorFilter: ColorFilter? = null; set(value) { field = value; brush.colorFilter = value?.skia }
    var maskFilter: BlurMaskFilter? = null; set(value) { field = value; brush.maskFilter = value?.skia }
    var textSize = 12f
    var textAlign = Align.LEFT
    var isFakeBoldText = false
    var typeface: Typeface? = null
    var hinting = 0
    private val brush: SkPaint by lazy { SkPaint() }
    init { brush.isAntiAlias = isAntiAlias; brush.color = color }

    protected fun take(from: Paint) {
        isAntiAlias = from.isAntiAlias; isFilterBitmap = from.isFilterBitmap; color = from.color; style = from.style; strokeWidth = from.strokeWidth; strokeCap = from.strokeCap; strokeJoin = from.strokeJoin
        shader = from.shader; xfermode = from.xfermode; colorFilter = from.colorFilter; maskFilter = from.maskFilter; textSize = from.textSize; typeface = from.typeface
    }
    fun set(from: Paint) = take(from)
    internal val skia: SkPaint get() = brush.also { it.shader = shader?.skia }
    internal val sampling: SamplingMode get() = if (isFilterBitmap) SMOOTH else HARD

    val font: java.awt.Font get() = (typeface ?: Typeface.DEFAULT).font.deriveFont(textSize)
    val fontMetrics: FontMetrics get() = font.getLineMetrics("Ågj", FRC).let { FontMetrics(-it.ascent, it.descent, it.leading) }
    /** A soft shadow under whatever is drawn with it. */
    fun setShadowLayer(radius: Float, x: Float, y: Float, color: Int) { brush.imageFilter = if (radius <= 0) null else { val soft = radius * 0.57735f + 0.5f; org.jetbrains.skia.ImageFilter.makeDropShadow(x, y, soft, soft, color) } }
    /** Where the letters really are, seen from where they begin. */
    fun getTextBounds(text: String, from: Int, to: Int, box: Rect) {
        val real = font.createGlyphVector(FRC, text.substring(from, to)).visualBounds
        box.set(kotlin.math.floor(real.minX).toInt(), kotlin.math.floor(real.minY).toInt(), kotlin.math.ceil(real.maxX).toInt(), kotlin.math.ceil(real.maxY).toInt())
    }
    fun ascent() = fontMetrics.ascent
    fun descent() = fontMetrics.descent
    fun measureText(text: String): Float = if (text.isEmpty()) 0f else font.getStringBounds(text, FRC).width.toFloat()

    companion object {
        const val ANTI_ALIAS_FLAG = 1
        const val FILTER_BITMAP_FLAG = 2
        const val LINEAR_TEXT_FLAG = 64
        const val SUBPIXEL_TEXT_FLAG = 128
        const val HINTING_OFF = 0
        internal val FRC = java.awt.font.FontRenderContext(null, true, true)
        internal val SMOOTH: SamplingMode = FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE)
        internal val HARD: SamplingMode = FilterMipmap(FilterMode.NEAREST, MipmapMode.NONE)
    }
}

/** Letters come from Java here: it finds a font for every script, and its letters can go into a PDF. */
class Typeface internal constructor(internal val font: java.awt.Font, private val file: java.io.File? = null, private val place: Int = 0) {
    /** The same letters, for text on the screen. */
    internal val forCompose: androidx.compose.ui.text.font.FontFamily by lazy { androidx.compose.ui.text.font.FontFamily(androidx.compose.ui.text.platform.Typeface(file?.let { org.jetbrains.skia.FontMgr.default.makeFromFile(it.path, place) } ?: org.jetbrains.skia.FontMgr.default.matchFamilyStyle(font.family, org.jetbrains.skia.FontStyle.NORMAL)!!)) }
    class Builder(private val file: java.io.File) {
        private var place = 0
        fun setTtcIndex(n: Int) = apply { place = n }
        fun build(): Typeface? = runCatching { Typeface(java.awt.Font.createFonts(file)[place], file, place) }.getOrNull()
    }
    companion object {
        const val NORMAL = 0
        const val BOLD = 1
        const val ITALIC = 2
        const val BOLD_ITALIC = 3
        /** With a stand-in for every letter it doesn't have. */
        internal fun named(names: List<String>, style: Int, size: Float = 12f): java.awt.Font {
            val there = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames.toSet()
            val name = names.firstOrNull { it in there } ?: return java.awt.Font(names.last(), style, 1).deriveFont(size)
            return javax.swing.text.StyleContext.getDefaultStyleContext().getFont(name, style, 1).deriveFont(size)
        }
        @JvmField val DEFAULT = Typeface(named(listOf("Segoe UI", "SansSerif"), 0))
        @JvmField val DEFAULT_BOLD = Typeface(named(listOf("Segoe UI", "SansSerif"), 1))
        @JvmField val MONOSPACE = Typeface(named(listOf("Consolas", "Monospaced"), 0))
        @JvmStatic fun create(from: Typeface?, style: Int) = Typeface((from ?: DEFAULT).font.deriveFont(style))
    }
}

// MARK: Shaders and effects

abstract class Shader {
    enum class TileMode(internal val skia: FilterTileMode) { CLAMP(FilterTileMode.CLAMP), REPEAT(FilterTileMode.REPEAT), MIRROR(FilterTileMode.MIRROR), DECAL(FilterTileMode.DECAL) }
    internal var local: Matrix33? = null
    internal var made: SkShader? = null
    internal val skia: SkShader get() = made ?: make(local ?: Matrix33.IDENTITY).also { made = it }
    protected abstract fun make(local: Matrix33): SkShader
    /** For a PDF, which only knows the simple ones. */
    internal open fun awt(alpha: Float): java.awt.Paint? = null
    protected fun faint(colors: IntArray, by: Float) = Array(colors.size) { val c = colors[it]; java.awt.Color(c shr 16 and 255, c shr 8 and 255, c and 255, ((c ushr 24) * by).toInt().coerceIn(0, 255)) }
    protected fun spread(colors: IntArray, places: FloatArray?): FloatArray { val all = places?.copyOf() ?: FloatArray(colors.size) { it / (colors.size - 1f) }; for (n in 1 until all.size) if (all[n] <= all[n - 1]) all[n] = all[n - 1] + 0.0001f; return all }
    open fun setLocalMatrix(matrix: Matrix?) { local = matrix?.skia; made = null }
}

private fun gradient(colors: IntArray, places: FloatArray?, tile: Shader.TileMode) = Gradient(Gradient.Colors(Array(colors.size) { Color4f(colors[it]) }, places, tile.skia, null), Gradient.Interpolation())
class LinearGradient(private val x0: Float, private val y0: Float, private val x1: Float, private val y1: Float, private val colors: IntArray, private val places: FloatArray?, private val tile: TileMode) : Shader() {
    constructor(x0: Float, y0: Float, x1: Float, y1: Float, from: Int, to: Int, tile: TileMode) : this(x0, y0, x1, y1, intArrayOf(from, to), null, tile)
    override fun awt(alpha: Float) = if (x0 == x1 && y0 == y1) null else java.awt.LinearGradientPaint(x0, y0, x1, y1, spread(colors, places), faint(colors, alpha))
    override fun make(local: Matrix33) = SkShader.makeLinearGradient(x0, y0, x1, y1, gradient(colors, places, tile), local)
}
class RadialGradient(private val x: Float, private val y: Float, private val r: Float, private val colors: IntArray, private val places: FloatArray?, private val tile: TileMode) : Shader() {
    constructor(x: Float, y: Float, r: Float, middle: Int, edge: Int, tile: TileMode) : this(x, y, r, intArrayOf(middle, edge), null, tile)
    override fun awt(alpha: Float) = if (r <= 0) null else java.awt.RadialGradientPaint(x, y, r, spread(colors, places), faint(colors, alpha))
    override fun make(local: Matrix33) = SkShader.makeRadialGradient(x, y, r, gradient(colors, places, tile), local)
}
class SweepGradient(private val x: Float, private val y: Float, private val colors: IntArray, private val places: FloatArray?) : Shader() {
    override fun make(local: Matrix33) = SkShader.makeSweepGradient(x, y, gradient(colors, places, TileMode.CLAMP), local)
}
class BitmapShader(private val bitmap: Bitmap, private val x: TileMode, private val y: TileMode) : Shader() {
    override fun make(local: Matrix33) = bitmap.image.makeShader(x.skia, y.skia, Paint.SMOOTH, local)
}

class RuntimeShader(code: String) : Shader() {
    internal val builder = RuntimeShaderBuilder(RuntimeEffect.makeForShader(code))
    override fun make(local: Matrix33) = builder.makeShader(local)
    private inline fun change(body: RuntimeShaderBuilder.() -> Unit) { builder.body(); made = null }
    fun setFloatUniform(name: String, a: Float) = change { uniform(name, a) }
    fun setFloatUniform(name: String, a: Float, b: Float) = change { uniform(name, a, b) }
    fun setFloatUniform(name: String, a: Float, b: Float, c: Float) = change { uniform(name, a, b, c) }
    fun setFloatUniform(name: String, a: Float, b: Float, c: Float, d: Float) = change { uniform(name, a, b, c, d) }
    fun setFloatUniform(name: String, all: FloatArray) = change { uniform(name, all) }
    fun setIntUniform(name: String, a: Int) = change { uniform(name, a) }
    fun setColorUniform(name: String, color: Int) = change { uniform(name, Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f, Color.alpha(color) / 255f) }
    fun setInputShader(name: String, shader: Shader) = change { child(name, shader.skia) }
}

class RenderEffect internal constructor(val skia: ImageFilter) {
    companion object {
        private fun sigma(radius: Float) = if (radius > 0) radius * 0.57735f + 0.5f else 0f
        @JvmStatic fun createBlurEffect(x: Float, y: Float, edge: Shader.TileMode) = RenderEffect(ImageFilter.makeBlur(sigma(x), sigma(y), edge.skia, null, null))
        /** The inner one first. */
        @JvmStatic fun createChainEffect(outer: RenderEffect, inner: RenderEffect) = RenderEffect(ImageFilter.makeCompose(outer.skia, inner.skia))
        @JvmStatic fun createRuntimeShaderEffect(shader: RuntimeShader, input: String) = RenderEffect(ImageFilter.makeRuntimeShader(shader.builder, input, null))
        @JvmStatic fun createColorFilterEffect(filter: ColorFilter) = RenderEffect(ImageFilter.makeColorFilter(filter.skia, null, null))
    }
}

// MARK: Pictures

class ColorSpace internal constructor(internal val skia: org.jetbrains.skia.ColorSpace) {
    enum class Named { SRGB, DISPLAY_P3 }
    companion object { @JvmStatic fun get(name: Named) = ColorSpace(if (name == Named.SRGB) org.jetbrains.skia.ColorSpace.sRGB else org.jetbrains.skia.ColorSpace.displayP3) }
}

class Bitmap(val skia: SkBitmap) {
    enum class Config { ALPHA_8, ARGB_8888, HARDWARE, RGB_565 }
    enum class CompressFormat(internal val skia: EncodedImageFormat) { JPEG(EncodedImageFormat.JPEG), PNG(EncodedImageFormat.PNG), WEBP(EncodedImageFormat.WEBP), WEBP_LOSSY(EncodedImageFormat.WEBP), WEBP_LOSSLESS(EncodedImageFormat.WEBP) }

    val width: Int get() = skia.width
    val height: Int get() = skia.height
    val config: Config get() = if (skia.colorType == ColorType.ALPHA_8) Config.ALPHA_8 else Config.ARGB_8888
    val byteCount: Int get() = width * height * 4
    val allocationByteCount: Int get() = byteCount
    var isRecycled = false; private set
    private var known: SkImage? = null
    /** For drawing it. The same one until something in it changes, so that it goes to the graphics card only once. */
    internal val image: SkImage get() = known ?: SkImage.makeFromBitmap(skia).also { known = it }
    internal fun touched() { known = null }

    private var isSolid = skia.alphaType == ColorAlphaType.OPAQUE
    fun hasAlpha() = !isSolid
    fun setHasAlpha(value: Boolean) { isSolid = !value }
    /** Gives the dots back right now. Java doesn't see how many there are, and would keep hundreds of megabytes until it happens to clean up. */
    fun recycle() { isRecycled = true; known?.close(); known = null; skia.reset() }
    fun prepareToDraw() {}
    fun eraseColor(color: Int) { skia.erase(color); touched() }
    fun copy(config: Config, mutable: Boolean): Bitmap = createBitmap(width, height).also { new -> Canvas(new).drawBitmap(this, 0f, 0f, SOURCE); new.isSolid = isSolid }
    fun getPixel(x: Int, y: Int): Int = skia.getColor(x, y)
    fun setPixel(x: Int, y: Int, color: Int) = setPixels(intArrayOf(color), 0, 1, x, y, 1, 1)

    fun getPixels(out: IntArray, offset: Int, stride: Int, x: Int, y: Int, w: Int, h: Int) {
        val bytes = skia.readPixels(ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL), w * 4, x, y) ?: throw IllegalStateException("No pixels")
        val from = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        for (row in 0 until h) from.get(row * w, out, offset + row * stride, w)
        if (isSolid) for (row in 0 until h) for (n in offset + row * stride until offset + row * stride + w) out[n] = out[n] or -0x1000000
    }
    fun setPixels(from: IntArray, offset: Int, stride: Int, x: Int, y: Int, w: Int, h: Int) {
        val bytes = ByteArray(w * h * 4)
        val to = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        for (row in 0 until h) to.put(row * w, from, offset + row * stride, w)
        SkImage.makeRaster(ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL), bytes, w * 4).use { part -> org.jetbrains.skia.Canvas(skia).drawImage(part, x.toFloat(), y.toFloat(), SOURCE.skia) }; touched()
    }
    fun compress(format: CompressFormat, quality: Int, out: OutputStream): Boolean {
        val data = image.encodeToData(format.skia, if (format == CompressFormat.PNG || format == CompressFormat.WEBP_LOSSLESS) 100 else quality.coerceIn(1, 100), 1) ?: return false
        out.write(data.bytes); return true
    }
    /** What a shadow looks like: only how solid it is, blurred by the paint. */
    fun extractAlpha(paint: Paint?, offset: IntArray?): Bitmap {
        val out = SkBitmap()
        val at = (if (paint == null) { skia.extractAlpha(out); null } else skia.extractAlpha(out, paint.skia))
        offset?.let { it[0] = at?.x ?: 0; it[1] = at?.y ?: 0 }
        return Bitmap(out)
    }

    companion object {
        /** A picture that Java drew. */
        fun of(image: java.awt.image.BufferedImage): Bitmap = createBitmap(image.getRGB(0, 0, image.width, image.height, null, 0, image.width), image.width, image.height, Config.ARGB_8888).also { it.isSolid = !image.colorModel.hasAlpha() }
        private val SOURCE = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
        @JvmStatic fun createBitmap(w: Int, h: Int, config: Config = Config.ARGB_8888): Bitmap {
            require(w > 0 && h > 0) { "Width and height must be > 0" }
            val new = SkBitmap()
            if (!new.allocPixels(if (config == Config.ALPHA_8) ImageInfo.makeA8(w, h) else ImageInfo(w, h, ColorType.N32, ColorAlphaType.PREMUL, org.jetbrains.skia.ColorSpace.sRGB))) throw OutOfMemoryError("$w × $h pixels")
            new.erase(0)
            return Bitmap(new)
        }
        @JvmStatic fun createBitmap(pixels: IntArray, w: Int, h: Int, config: Config) = createBitmap(w, h).also { it.setPixels(pixels, 0, w, 0, 0, w, h) }
        @JvmStatic fun createBitmap(from: Bitmap, x: Int, y: Int, w: Int, h: Int) = createBitmap(from, x, y, w, h, null, false)
        @JvmStatic fun createBitmap(from: Bitmap, x: Int, y: Int, w: Int, h: Int, matrix: Matrix?, filter: Boolean): Bitmap {
            val area = RectF(0f, 0f, w.toFloat(), h.toFloat()); matrix?.mapRect(area)
            return createBitmap(max(1, Math.round(area.width())), max(1, Math.round(area.height()))).also { new ->
                Canvas(new).apply { translate(-area.left, -area.top); matrix?.let(::concat); drawBitmap(from, Rect(x, y, x + w, y + h), RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(if (filter) Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG else 0)) }
                new.isSolid = from.isSolid && (matrix == null || matrix.m[1] == 0f || matrix.m[0] == 0f)
            }
        }
        @JvmStatic fun createScaledBitmap(from: Bitmap, w: Int, h: Int, filter: Boolean): Bitmap = if (w == from.width && h == from.height) from else createBitmap(w, h).also { new ->
            val target = new.skia.peekPixels()!!
            // Halving looks at every pixel; anything smaller needs the picture in steps, or it flickers.
            from.image.scalePixels(target, if (!filter) Paint.HARD else if (w * 2 < from.width || h * 2 < from.height) FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR) else Paint.SMOOTH, false)
            new.isSolid = from.isSolid; new.touched()
        }
    }
}

/** On a bitmap, on the screen, or anywhere else Skia can draw. The one for PDFs overrides everything. */
open class Canvas internal constructor(private val on: org.jetbrains.skia.Canvas?, private val bitmap: Bitmap?) {
    constructor(bitmap: Bitmap) : this(org.jetbrains.skia.Canvas(bitmap.skia), bitmap)
    constructor(skia: org.jetbrains.skia.Canvas) : this(skia, null)
    private val to: org.jetbrains.skia.Canvas get() { bitmap?.touched(); return on!! }

    open val width: Int get() = bitmap?.width ?: 0
    open val height: Int get() = bitmap?.height ?: 0
    open fun save(): Int = on!!.save()
    open fun restore() { on!!.restore() }
    open fun restoreToCount(count: Int) { on!!.restoreToCount(count) }
    open fun saveLayer(l: Float, t: Float, r: Float, b: Float, paint: Paint?): Int = on!!.saveLayer(l, t, r, b, paint?.skia)
    open fun saveLayer(r: RectF?, paint: Paint?): Int = if (r == null) on!!.saveLayer(null as SkRect?, paint?.skia) else on!!.saveLayer(r.skia, paint?.skia)
    fun translate(x: Float, y: Float) = concat(floatArrayOf(1f, 0f, x, 0f, 1f, y, 0f, 0f, 1f))
    fun scale(x: Float, y: Float) = concat(floatArrayOf(x, 0f, 0f, 0f, y, 0f, 0f, 0f, 1f))
    fun scale(x: Float, y: Float, px: Float, py: Float) = concat(Matrix().apply { setScale(x, y, px, py) })
    fun rotate(degrees: Float) = concat(Matrix().apply { setRotate(degrees) })
    fun rotate(degrees: Float, px: Float, py: Float) = concat(Matrix().apply { setRotate(degrees, px, py) })
    fun concat(matrix: Matrix) = concat(matrix.m)
    protected open fun concat(m: FloatArray) { on!!.concat(Matrix33(m[0], m[1], m[2], m[3], m[4], m[5], m[6], m[7], m[8])) }
    fun clipRect(l: Int, t: Int, r: Int, b: Int) = clipRect(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat())
    fun clipRect(r: RectF) = clipRect(r.left, r.top, r.right, r.bottom)
    fun clipRect(r: Rect) = clipRect(r.left, r.top, r.right, r.bottom)
    open fun clipRect(l: Float, t: Float, r: Float, b: Float): Boolean { on!!.clipRect(l, t, r, b, true); return true }
    open fun clipPath(path: Path): Boolean { on!!.clipPath(path.made.snapshot(), true); return true }

    open fun drawColor(color: Int) { to.drawPaint(SkPaint().also { it.color = color }) }
    open fun drawPaint(paint: Paint) { to.drawPaint(paint.skia) }
    fun drawRect(r: RectF, paint: Paint) = drawRect(r.left, r.top, r.right, r.bottom, paint)
    fun drawRect(r: Rect, paint: Paint) = drawRect(RectF(r), paint)
    open fun drawRect(l: Float, t: Float, r: Float, b: Float, paint: Paint) { to.drawRect(RectF(l, t, r, b).skia, paint.skia) }
    fun drawRoundRect(r: RectF, x: Float, y: Float, paint: Paint) = drawRoundRect(r.left, r.top, r.right, r.bottom, x, y, paint)
    open fun drawRoundRect(l: Float, t: Float, r: Float, b: Float, x: Float, y: Float, paint: Paint) { if (r > l && b > t) to.drawRRect(l, t, r, b, floatArrayOf(max(0f, x), max(0f, y)), paint.skia) }
    open fun drawCircle(x: Float, y: Float, radius: Float, paint: Paint) { to.drawCircle(x, y, radius, paint.skia) }
    open fun drawOval(l: Float, t: Float, r: Float, b: Float, paint: Paint) { to.drawOval(RectF(l, t, r, b).skia, paint.skia) }
    fun drawOval(r: RectF, paint: Paint) = drawOval(r.left, r.top, r.right, r.bottom, paint)
    open fun drawLine(x0: Float, y0: Float, x1: Float, y1: Float, paint: Paint) { to.drawLine(x0, y0, x1, y1, paint.skia) }
    open fun drawPath(path: Path, paint: Paint) { to.drawPath(path.made.snapshot(), paint.skia) }
    open fun drawArc(r: RectF, start: Float, sweep: Float, wedge: Boolean, paint: Paint) { to.drawArc(r.left, r.top, r.right, r.bottom, start, sweep, wedge, paint.skia) }

    fun drawBitmap(from: Bitmap, x: Float, y: Float, paint: Paint?) = drawBitmap(from, null, RectF(x, y, x + from.width, y + from.height), paint)
    fun drawBitmap(from: Bitmap, part: Rect?, box: Rect, paint: Paint?) = drawBitmap(from, part, RectF(box), paint)
    fun drawBitmap(from: Bitmap, matrix: Matrix, paint: Paint?) { save(); concat(matrix); drawBitmap(from, 0f, 0f, paint); restore() }
    open fun drawBitmap(from: Bitmap, part: Rect?, box: RectF, paint: Paint?) {
        if (box.width() == 0f || box.height() == 0f) return
        val source = if (part == null) SkRect(0f, 0f, from.width.toFloat(), from.height.toFloat()) else RectF(part).skia
        to.drawImageRect(from.image, source, box.skia, paint?.sampling ?: Paint.SMOOTH, paint?.skia, true)
    }
    fun drawText(text: String, x: Float, y: Float, paint: Paint) {
        if (text.isEmpty()) return
        val letters = java.text.AttributedString(text).apply { addAttribute(TextAttribute.FONT, paint.font) }
        val line = java.awt.font.TextLayout(letters.iterator, Paint.FRC)
        drawLine(line, when (paint.textAlign) { Paint.Align.LEFT -> x; Paint.Align.CENTER -> x - line.advance / 2; Paint.Align.RIGHT -> x - line.advance }, y, paint.color, letters)
    }
    /** A finished line of letters, with whatever colors are in it. */
    internal open fun drawLine(line: java.awt.font.TextLayout, x: Float, y: Float, color: Int, letters: java.text.AttributedString) = parts(line, x, y, color, letters) { shape, own, within ->
        val brush = SkPaint().also { it.color = own; it.isAntiAlias = true }
        if (within == null) to.drawPath(shape.skia, brush) else { to.save(); to.clipRect(SkRect(within.minX.toFloat(), within.minY.toFloat(), within.maxX.toFloat(), within.maxY.toFloat()), true); to.drawPath(shape.skia, brush); to.restore() }
    }
    /** The line as shapes. When it has several colors every stretch gets the same shape, but only what's within its place counts. */
    protected fun parts(line: java.awt.font.TextLayout, x: Float, y: Float, color: Int, letters: java.text.AttributedString, draw: (java.awt.Shape, Int, java.awt.geom.Rectangle2D?) -> Unit) {
        val at = java.awt.geom.AffineTransform.getTranslateInstance(x.toDouble(), y.toDouble())
        val shape = line.getOutline(at)
        val all = letters.iterator
        if (LOOKS.none { it in all.allAttributeKeys }) return draw(shape, color, null)
        all.first()
        while (all.index < all.endIndex) {
            val from = all.index - all.beginIndex; val until = all.getRunLimit(LOOKS) - all.beginIndex
            val area = at.createTransformedShape(line.getLogicalHighlightShape(from, until))
            (all.getAttribute(TextAttribute.BACKGROUND) as? java.awt.Color)?.let { draw(area, it.rgb, null) }
            val box = area.bounds2D
            // Slanted letters lean out a little.
            val left = if (from == 0) 50 else 0; val right = if (until == all.endIndex - all.beginIndex) 50 else 0
            draw(shape, (all.getAttribute(TextAttribute.FOREGROUND) as? java.awt.Color)?.rgb ?: color, java.awt.geom.Rectangle2D.Double(box.x - left, box.y - 50, box.width + left + right, box.height + 100))
            all.setIndex(until + all.beginIndex)
        }
    }

    /** Where things land that are drawn now. */
    internal open val place: java.awt.geom.AffineTransform get() = on!!.localToDeviceAsMatrix33.mat.let { java.awt.geom.AffineTransform(it[0], it[3], it[1], it[4], it[2], it[5]) }
    fun setMatrix(matrix: Matrix?) { on!!.setMatrix(matrix?.skia ?: Matrix33.IDENTITY) }
    private companion object { val LOOKS = setOf(TextAttribute.FOREGROUND, TextAttribute.BACKGROUND) }
}

/** Java's shapes for Skia. */
internal val java.awt.Shape.skia: org.jetbrains.skia.Path get() {
    val path = PathBuilder()
    val walk = getPathIterator(null)
    path.setFillType(if (walk.windingRule == 0) org.jetbrains.skia.PathFillMode.EVEN_ODD else org.jetbrains.skia.PathFillMode.WINDING)
    val p = FloatArray(6)
    while (!walk.isDone) {
        when (walk.currentSegment(p)) { 0 -> path.moveTo(p[0], p[1]); 1 -> path.lineTo(p[0], p[1]); 2 -> path.quadTo(p[0], p[1], p[2], p[3]); 3 -> path.cubicTo(p[0], p[1], p[2], p[3], p[4], p[5]); else -> path.closePath() }
        walk.next()
    }
    return path.detach()
}

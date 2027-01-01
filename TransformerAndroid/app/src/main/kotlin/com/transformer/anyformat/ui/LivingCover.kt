package com.transformer.anyformat.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import com.transformer.anyformat.music.Beat
import com.transformer.anyformat.music.Tune
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Light in the colours of a cover, as soft pools that drift slowly around each other; behind pages and the big player. [strength] is how bright it may get: 1 is just right for white text. */
@Composable fun CoverGlow(tune: Tune?, modifier: Modifier = Modifier, strength: Float = 1f, dances: Boolean = false) = LivingCover(tune, modifier, strength, dances, runs = !CardState.covers)

/** [source] is where new colours come from, in parts of the size. Without it they fade in. [shade] darkens it from top to bottom.
 *  Everything out of focus is worked out once, and then drawn very small and enlarged: a few turning pictures cost next to nothing that way, even on the largest screens. */
@Composable internal fun LivingCover(tune: Tune?, modifier: Modifier, strength: Float, dances: Boolean, runs: Boolean, source: Offset? = null, shade: Boolean = false) {
    val density = LocalDensity.current.density
    val size = (48 * density).toInt()
    var pools by remember(strength) { mutableStateOf(tune?.let { Faces.ready(it, size) ?: Faces.rough(it) }?.let { Pools.ready(it, strength) }) }
    LaunchedEffect(tune?.art ?: tune?.id, strength) {
        if (tune == null) return@LaunchedEffect
        Pools.of(Faces.load(tune, size), strength)?.let { pools = it }
    }
    val show = remember { LightShow() }
    val from = remember(source) { source }
    LaunchedEffect(pools) { pools?.let { show.change(it, from) } }
    val drifts = runs && !Frames.still && !Frames.saves
    Ticks(drifts || runs && show.isChanging)
    val step = 3 * density
    Spacer(modifier.clipToBounds().layout { measurable, limits ->
        val wide = limits.maxWidth
        val high = limits.maxHeight
        val small = measurable.measure(Constraints.fixed(ceil(wide / step).toInt().coerceAtLeast(1), ceil(high / step).toInt().coerceAtLeast(1)))
        layout(wide, high) { small.placeWithLayer(0, 0) { scaleX = step; scaleY = step; transformOrigin = TransformOrigin(0f, 0f); compositingStrategy = CompositingStrategy.Offscreen; clip = true } }
    }.drawBehind { show.draw(drawContext.canvas.plain, this.size.width, this.size.height, if (drifts) Frames.slow else 0L, dances && drifts, shade) })
}

/** Moves the pools of one cover, and lets the light of the next spread over them. */
private class LightShow {
    private var old: Pools? = null
    private var now by mutableStateOf<Pools?>(null)
    private val spread = Animatable(1f, 0.0001f)
    private var from: Offset? = null
    val isChanging: Boolean get() = spread.isRunning

    suspend fun change(new: Pools, source: Offset?) {
        if (new === now) return
        old = now
        from = if (old == null || Frames.still) null else source
        spread.snapTo(0f)
        now = new
        evenIfStill { spread.animateTo(1f, tween(if (old == null) 500 else 1150, easing = LinearEasing)) }
        old = null
    }

    // Seconds it has been drifting. Never jumps, also not after a rest.
    private var age = 20.0
    private var last = 0L
    /** How much of the light belongs to the music right now. */
    private var heard = 0f
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val mask = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val veil = Paint()
    private val dark = Paint()
    private var darkFor = 0f
    private val box = RectF()

    fun draw(canvas: Canvas, wide: Float, high: Float, time: Long, dances: Boolean, shade: Boolean) {
        val passed = if (time == 0L || last == 0L) 0f else ((time - last) / 1e9f).coerceIn(0f, 0.1f)
        last = time
        age += passed
        heard += ((if (dances && Beat.isLive) 1f else 0f) - heard) * (1 - exp(-passed * 5))
        canvas.drawColor(INK)
        val part = spread.value
        val place = from
        val next = now
        old?.let { scene(canvas, it, wide, high, 1f, dances) }
        if (next != null) {
            if (part >= 1f || old == null && place == null) scene(canvas, next, wide, high, soft(part), dances)
            else if (place == null) scene(canvas, next, wide, high, soft(part), dances)
            else {
                // The new colours spread from the cover over everything, like ink in water, with a soft edge of light in front. Big enough to reach the furthest corner with the part that covers completely.
                val x = place.x * wide
                val y = place.y * high
                val far = hypot(max(place.x, 1 - place.x) * wide, max(place.y, 1 - place.y) * high) / SOLID * 1.04f * mix(0.04f, 1f, GROWS.transform(part))
                box.set(x - far, y - far, x + far, y + far)
                canvas.save()
                canvas.clipRect(box)
                canvas.saveLayer(0f, 0f, wide, high, null)
                scene(canvas, next, wide, high, 1f, dances)
                box.set(x - far, y - far, x + far, y + far)
                canvas.drawBitmap(disc, null, box, mask)
                canvas.restore()
                veil.alpha = (255 * (if (part < 0.18f) 0.55f * part / 0.18f else if (part < 0.55f) mix(0.55f, 0.3f, ramp(part, 0.18f, 0.55f)) else 0.3f * (1 - ramp(part, 0.55f, 0.9f)))).toInt()
                veil.isFilterBitmap = true
                canvas.drawBitmap(ring, null, box, veil)
                canvas.restore()
            }
        }
        if (shade) {
            if (darkFor != high) { darkFor = high; dark.shader = android.graphics.LinearGradient(0f, 0f, 0f, high, 0x1A000000, 0x85000000.toInt(), android.graphics.Shader.TileMode.CLAMP) }
            canvas.drawRect(0f, 0f, wide, high, dark)
        }
    }

    private fun scene(canvas: Canvas, what: Pools, wide: Float, high: Float, light: Float, dances: Boolean) {
        val side = hypot(wide, high)
        paint.alpha = (255 * light).toInt()
        box.set(wide / 2 - side / 2, high / 2 - side / 2, wide / 2 + side / 2, high / 2 + side / 2)
        canvas.drawBitmap(what.base, null, box, paint)
        for (i in what.pools.indices) {
            // An arm that turns around the middle, with a pool of colour at its end.
            val size = side * SIZES[i] / 2
            val way = if (i % 2 == 0) 1 else -1
            val turn = age / TURNS[i] % 1 * way
            val own = age / SPINS[i] % 1 * -way
            val angle = i * PI / 2 + 0.6 + turn * 2 * PI
            val breath = age / BREATHS[i] % 2
            val grown = 0.85f + 0.35f * soft((if (breath > 1) 2 - breath else breath).toFloat())
            // Every pool follows its own part of the sound.
            val beat = if (dances && heard > 0.01f) 1 - heard * (0.38f * (1 - Beat.strength(BANDS[i]))) else 1f
            paint.alpha = (255 * light * beat).toInt()
            canvas.save()
            canvas.translate(wide / 2 + (cos(angle) * side * ARMS[i]).toFloat(), high / 2 + (sin(angle) * side * ARMS[i]).toFloat())
            canvas.rotate(((turn + own) * 360).toFloat())
            canvas.scale(grown, grown)
            box.set(-size, -size, size, size)
            canvas.drawBitmap(what.pools[i], null, box, paint)
            canvas.restore()
        }
    }

    private companion object {
        const val INK = 0xFF090A0B.toInt()
        val SIZES = floatArrayOf(0.95f, 0.8f, 0.9f, 0.7f); val ARMS = floatArrayOf(0.24f, 0.3f, 0.2f, 0.33f)
        val TURNS = doubleArrayOf(44.0, 61.0, 53.0, 78.0); val SPINS = doubleArrayOf(37.0, 49.0, 71.0, 58.0); val BREATHS = doubleArrayOf(13.0, 17.0, 11.0, 15.0)
        val BANDS = intArrayOf(0, 1, 0, 2)
        val GROWS = CubicBezierEasing(0.32f, 0.02f, 0.24f, 1f)
        /** How much of the disc covers completely, seen from its middle. */
        const val SOLID = 0.72f
        val disc by lazy { round { r -> if (r < SOLID) 1f else 1 - soft((r - SOLID) / (1 - SOLID)) } }
        val ring by lazy { round { r -> val away = (r - 0.8f) / 0.13f; 0.5f * exp(-away * away) * (1 - soft((r - 0.9f) / 0.1f)) } }
    }
}

/** White that's as strong at a distance from the middle as it's told. */
internal inline fun round(n: Int = 256, light: (Float) -> Float): Bitmap {
    val half = (n - 1) / 2f
    val pixels = IntArray(n * n) { i -> val r = hypot((i % n - half) / half, (i / n - half) / half); ((light(r).coerceIn(0f, 1f) * 255).toInt() shl 24) or 0xFFFFFF }
    return Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888)
}

/** A cover out of focus: the whole of it, and four round pools from its corners. */
internal class Pools private constructor(
    val base: Bitmap, val pools: List<Bitmap>,
    /** The light that the cover throws on what's behind it, as wide as one and a half covers. */
    val glow: Bitmap?,
    /** The same around a record. */
    val halo: Bitmap?,
    /** One lively colour from every quarter. */
    val tints: List<Color>,
) {
    companion object {
        private const val N = 48
        private data class Key(val image: ImageBitmap?, val strength: Float)
        // Holds on to the pictures too, so that none can be mistaken for another.
        private val made = object : LinkedHashMap<Key, Pools>(24, 0.75f, true) { override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Pools>?) = size > 16 }
        fun ready(image: ImageBitmap?, strength: Float = 1f): Pools? = synchronized(made) { made[Key(image, strength)] }
        suspend fun of(image: ImageBitmap?, strength: Float = 1f): Pools? = ready(image, strength) ?: withContext(Dispatchers.Default) { runCatching { make(image?.asAndroidBitmap(), strength) }.getOrNull() }?.also { synchronized(made) { made[Key(image, strength)] = it } }

        fun make(image: Bitmap?, strength: Float): Pools {
            val pixels = FloatArray(N * N * 3)
            if (image != null) {
                val plain = if (image.config == Bitmap.Config.HARDWARE) image.copy(Bitmap.Config.ARGB_8888, false) else image
                // The middle square, like the cover shows it.
                val side = min(plain.width, plain.height)
                val small = Bitmap.createBitmap(N, N, Bitmap.Config.ARGB_8888)
                Canvas(small).apply { drawColor(0xFF212121.toInt()); drawBitmap(plain, android.graphics.Rect((plain.width - side) / 2, (plain.height - side) / 2, (plain.width + side) / 2, (plain.height + side) / 2), android.graphics.Rect(0, 0, N, N), Paint(Paint.FILTER_BITMAP_FLAG)) }
                val colors = IntArray(N * N)
                small.getPixels(colors, 0, N, 0, 0, N, N)
                for (i in colors.indices) { pixels[i * 3] = (colors[i] shr 16 and 255) / 255f; pixels[i * 3 + 1] = (colors[i] shr 8 and 255) / 255f; pixels[i * 3 + 2] = (colors[i] and 255) / 255f }
            } else {
                // Graphite with a little steel.
                val corners = arrayOf(floatArrayOf(0.25f, 0.26f, 0.285f), floatArrayOf(0.085f, 0.088f, 0.10f), floatArrayOf(0.055f, 0.056f, 0.064f), floatArrayOf(0.17f, 0.18f, 0.205f))
                for (y in 0 until N) for (x in 0 until N) for (c in 0..2) { val u = x / (N - 1f); val v = y / (N - 1f); pixels[(y * N + x) * 3 + c] = mix(mix(corners[0][c], corners[1][c], u), mix(corners[2][c], corners[3][c], u), v) }
            }
            // Livelier colours, but never so bright that white text gets lost on them.
            var light = 0f
            val lively = if (image == null) 1f else 1.45f
            for (i in 0 until N * N) {
                val y = 0.299f * pixels[i * 3] + 0.587f * pixels[i * 3 + 1] + 0.114f * pixels[i * 3 + 2]
                light += y
                for (c in 0..2) pixels[i * 3 + c] = (y + (pixels[i * 3 + c] - y) * lively).coerceIn(0f, 1f)
            }
            light /= N * N
            var glow: Bitmap? = null; var halo: Bitmap? = null
            val tints = ArrayList<Color>()
            if (image != null) {
                val lift = max(1f, min(2.2f, 0.62f / max(light, 0.05f)))
                var bright = FloatArray(pixels.size) { min(1f, pixels[it] * lift) }
                repeat(2) { bright = soften(bright, 4) }
                glow = picture(bright, 0, 0, N, Edge.Square); halo = picture(bright, 0, 0, N, Edge.Ring)
                for ((x, y) in listOf(12 to 12, 36 to 12, 36 to 36, 12 to 36)) {
                    val i = (y * N + x) * 3
                    val most = max(max(bright[i], bright[i + 1]), max(bright[i + 2], 0.05f))
                    tints += Color(bright[i] / most, bright[i + 1] / most, bright[i + 2] / most)
                }
            }
            val limit = 0.36f * strength
            // The eye finds pure red or blue glaring long before it's bright.
            var peak = 0f
            for (i in 0 until N * N) peak += max(pixels[i * 3], max(pixels[i * 3 + 1], pixels[i * 3 + 2])) / (N * N)
            val factor = min(if (light > limit) limit / light else if (image == null) 1f else min(1.25f, limit / max(light, 0.01f)), 0.68f * strength.coerceAtMost(1f) / max(peak, 0.01f)).let { if (image == null) 1f else it }
            var calm = FloatArray(pixels.size) { min(1f, pixels[it] * factor) }
            if (factor < 1) warm(calm)
            repeat(3) { calm = soften(calm, 5) }
            // Each pool shows more than its quarter, so that neighbours share colours.
            val part = N * 5 / 8
            return Pools(picture(calm, 0, 0, N, Edge.None), listOf(0 to 0, N - part to 0, N - part to N - part, 0 to N - part).map { (x, y) -> picture(calm, x, y, part, Edge.Round) }, glow, halo, tints)
        }

        /** Yellow turns into mud when it's dark. A step towards orange, and it still looks like light. */
        private fun warm(pixels: FloatArray) {
            for (i in pixels.indices step 3) {
                val r = pixels[i]; val g = pixels[i + 1]; val b = pixels[i + 2]
                // From orange (0.5) over yellow (1) to the first greens (1.6): how much green there is next to the red.
                if (b >= min(r, g) || r <= b) continue
                val part = (g - b) / (r - b)
                if (part !in 0.45f..1.6f) continue
                val less = if (part < 1) (part - 0.45f) * 0.62f else 0.341f * (1.6f - part) / 0.6f
                pixels[i + 1] = b + (r - b) * (part - less)
            }
        }

        /** The average of the neighbours, first along the rows, then along the columns. */
        private fun soften(pixels: FloatArray, reach: Int): FloatArray {
            var old = pixels
            for (down in 0..1) {
                val new = FloatArray(old.size)
                for (a in 0 until N) for (b in 0 until N) for (c in 0..2) {
                    var sum = 0f
                    for (k in -reach..reach) { val i = (b + k).coerceIn(0, N - 1); sum += old[(if (down == 1) i * N + a else a * N + i) * 3 + c] }
                    new[(if (down == 1) b * N + a else a * N + b) * 3 + c] = sum / (2 * reach + 1)
                }
                old = new
            }
            return old
        }

        private enum class Edge { None, Round, Square, Ring }
        /** Enlarged smoothly, and for pools with an edge that fades to nothing. */
        private fun picture(pixels: FloatArray, left: Int, top: Int, side: Int, edge: Edge): Bitmap {
            val size = 128
            val out = IntArray(size * size)
            for (j in 0 until size) for (i in 0 until size) {
                val u = left + i / (size - 1f) * (side - 1); val v = top + j / (size - 1f) * (side - 1)
                val x0 = u.toInt(); val y0 = v.toInt(); val x1 = min(N - 1, x0 + 1); val y1 = min(N - 1, y0 + 1); val fx = u - x0; val fy = v - y0
                val dx = i / (size - 1f) * 2 - 1; val dy = j / (size - 1f) * 2 - 1
                val alpha = when (edge) {
                    Edge.None -> 1f
                    Edge.Round -> soft(1 - sqrt(dx * dx + dy * dy))
                    Edge.Ring -> soft(1 - max(0f, sqrt(dx * dx + dy * dy) - 0.56f) / 0.44f)
                    // Full behind the cover, which is two thirds as wide, and gone at the edge.
                    Edge.Square -> { val ax = max(0f, abs(dx) - 0.56f); val ay = max(0f, abs(dy) - 0.56f); soft(1 - sqrt(ax * ax + ay * ay) / 0.44f) }
                }
                // A little noise hides the steps between dark shades.
                val noise = ((i * 73 + j * 151 + i * j * 37) and 255) / 255f - 0.5f
                fun color(c: Int) = ((mix(mix(pixels[(y0 * N + x0) * 3 + c], pixels[(y0 * N + x1) * 3 + c], fx), mix(pixels[(y1 * N + x0) * 3 + c], pixels[(y1 * N + x1) * 3 + c], fx), fy) * 255 + noise) + 0.5f).toInt().coerceIn(0, 255)
                out[j * size + i] = ((alpha * 255).toInt() shl 24) or (color(0) shl 16) or (color(1) shl 8) or color(2)
            }
            return Bitmap.createBitmap(out, size, size, Bitmap.Config.ARGB_8888)
        }
    }
}

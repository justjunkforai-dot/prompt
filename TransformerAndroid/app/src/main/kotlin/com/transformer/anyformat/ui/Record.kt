package com.transformer.anyformat.ui

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import androidx.core.graphics.withRotation
import com.transformer.anyformat.music.Player
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Vinyl with the cover on its label, and an arm that wanders inwards as the song goes on. */
internal class Record {
    private var disc: Levels? = null
    private var before: Levels? = null
    /** How far the new record has faded in. */
    private var faded = 1f
    private var angle = 0.0
    private var speed = 0.0
    // The hand
    private var isHeld = false
    private var finger = 0.0
    private var touched = 0L
    private var throwSpeed = 0.0
    /** How far it was turned by hand, in turns of 2 pi. */
    var turned = 0.0; private set
    private val reach = Sprung(REST, 60f, 13f)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val box = RectF()

    fun show(new: Levels, fades: Boolean) {
        before = if (fades) disc else null
        disc = new
        faded = if (before == null) 1f else 0f
        // The arm steps aside for the new record.
        if (before != null) reach.value = REST
    }
    val isEmpty: Boolean get() = disc == null

    /** False when it lies still. */
    fun step(time: Float, plays: Boolean): Boolean {
        val length = Player.clock.length
        val part = if (length > 0) (Player.clock.time / length).coerceIn(0.0, 1.0).toFloat() else 0f
        // The needle waits until the new record lies there.
        reach.aim = if ((plays || isHeld) && faded > 0.72f) 1 + 23 * part else REST
        var moves = reach.step(time)
        if (faded < 1f) { faded = min(1f, faded + time / CHANGE); moves = true; if (faded == 1f) before = null }
        if (isHeld) { throwSpeed *= exp(-time * 9.0); return true }
        // 33 and a third turns a minute.
        val wanted = if (plays) 2 * PI / 1.8 * Player.speed else 0.0
        speed += (wanted - speed) * (1 - exp(-time / if (plays) 0.3 else 0.42))
        if (abs(wanted - speed) < 0.04) speed = wanted
        angle = (angle + speed * time) % (2 * PI)
        return moves || speed != 0.0
    }

    fun grab(x: Float, y: Float, now: Long) { turned = 0.0; throwSpeed = 0.0; speed = 0.0; isHeld = true; finger = atan2(y, x).toDouble(); touched = now }
    fun turn(x: Float, y: Float, now: Long) {
        val new = atan2(y, x).toDouble()
        var way = new - finger
        if (way > PI) way -= 2 * PI else if (way < -PI) way += 2 * PI
        angle += way
        turned += way
        throwSpeed = throwSpeed * 0.6 + way / maxOf(0.004, (now - touched) / 1000.0) * 0.4
        finger = new; touched = now
    }
    /** It keeps the speed of the hand, and finds back to its own. */
    fun release() { isHeld = false; speed = throwSpeed.coerceIn(-30.0, 30.0) }

    /** [shown] is how big it is on the screen in dp, [pixels] the same in pixels, [light] how the lamp is turned. */
    fun draw(canvas: Canvas, side: Float, shown: Float, pixels: Float, light: Float) {
        val half = side / 2
        // One record rolls off to the left, the next one comes rolling in from the right. In the corner there's no room for that.
        val rolls = shown > 150
        val off = if (rolls) ((faded / 0.62f).coerceAtMost(1f)).pow(2.2f) else 0f
        val on = if (rolls) (1 - ((faded - 0.2f) / 0.8f).coerceIn(0f, 1f)).pow(3f) else 0f
        before?.let { if (off < 1f) lay(canvas, it, side, pixels, light, -off * side * 1.4f, 1 - soft(((off - 0.5f) / 0.5f).coerceIn(0f, 1f))) }
        disc?.let { lay(canvas, it, side, pixels, light, on * side * 1.4f, if (rolls) 1 - soft(((on - 0.5f) / 0.5f).coerceIn(0f, 1f)) else faded) }
        // In the corner there's no room for the arm.
        val there = ((shown - 150) / 90).coerceIn(0f, 1f)
        if (there == 0f) return
        val x = side * 0.94f; val y = side * 0.08f
        box.set(x - side * ARM_WIDE / 2, y - side * ARM_HIGH * ARM_PIVOT, x + side * ARM_WIDE / 2, y + side * ARM_HIGH * (1 - ARM_PIVOT))
        paint.alpha = (255 * there).toInt()
        canvas.withRotation(reach.value, x, y) { drawBitmap(Pressing.arm, null, box, paint) }
        paint.alpha = 255
    }

    /** What rolls turns: once around for each time its edge has gone by. */
    private fun lay(canvas: Canvas, disc: Levels, side: Float, pixels: Float, light: Float, x: Float, there: Float) {
        val half = side / 2
        canvas.save()
        canvas.translate(x, 0f)
        canvas.withRotation((angle * 180 / PI).toFloat() + x / half * 57.3f, half, half) { paint.shader = disc.shader(pixels, side); paint.alpha = (255 * there).toInt(); drawCircle(half, half, half * ROUND, paint) }
        paint.shader = null
        box.set(0f, 0f, side, side)
        canvas.withRotation(light * 57.3f, half, half) { drawBitmap(Pressing.gloss, null, box, paint) }
        paint.alpha = 255
        canvas.restore()
    }

    companion object {
        /** How long it takes to change the record. */
        private const val CHANGE = 0.95f
        /** How big the label is, in parts of the width. */
        const val LABEL = 0.2f
        private const val REST = -11f
        private const val ROUND = 0.997f
        // The arm's picture, in parts of the cover, and what it turns around in there.
        const val ARM_WIDE = 0.22f; const val ARM_HIGH = 0.74f; const val ARM_PIVOT = 0.17f
    }
}

/** What records are made of. Drawn once, away from the main thread. */
internal object Pressing {
    private const val N = 1020
    private fun grey(light: Double, alpha: Double = 1.0): Int { val g = (light * 255).toInt(); return ((alpha * 255).toInt() shl 24) or (g shl 16) or (g shl 8) or g }
    private fun pen(color: Int, width: Float = 0f) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.color = color; if (width > 0) { style = Paint.Style.STROKE; strokeWidth = width; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND } }

    /** Vinyl with this label, seen from above. */
    suspend fun disc(cover: Levels): Levels = withContext(Dispatchers.Default) {
        gloss; arm
        Levels(vinyl.copy(Bitmap.Config.ARGB_8888, true).also { image ->
            val canvas = Canvas(image)
            val middle = N / 2f; val radius = N * Record.LABEL
            val label = cover.picture(radius * 2)
            canvas.withClip(Path().apply { addCircle(middle, middle, radius, Path.Direction.CW) }) { drawBitmap(label, Rect(0, 0, label.width, label.height), RectF(middle - radius, middle - radius, middle + radius, middle + radius), pen(-1)) }
            // A pressed edge around the label, and the hole.
            canvas.drawCircle(middle, middle, radius, pen(grey(0.0, 0.55), 5f))
            canvas.drawCircle(middle, middle, radius - 5, pen(grey(1.0, 0.16), 1.5f))
            canvas.drawCircle(middle, middle, 17f, pen(grey(0.75)))
            canvas.drawCircle(middle, middle, 13.5f, pen(grey(0.03)))
        })
    }

    /** The grooves, with the gaps between the songs. */
    private val vinyl: Bitmap by lazy {
        createBitmap(N, N).also { image ->
            val canvas = Canvas(image)
            val middle = N / 2f; val edge = middle - 1
            fun ring(r: Float, light: Double, alpha: Double, width: Float) = canvas.drawCircle(middle, middle, r, pen(grey(light, alpha), width))
            canvas.drawCircle(middle, middle, edge, pen(grey(0.045)))
            var luck = 7
            var r = N * 0.232f
            while (r < edge - 16) {
                luck = luck * 1_103_515_245 + 12345
                ring(r, 1.0, 0.022 + 0.06 * (luck ushr 16 and 255) / 255, 1f)
                r += 2.6f
            }
            for (gap in floatArrayOf(0.292f, 0.351f, 0.402f, 0.449f)) { ring(N * gap, 0.02, 1.0, 5f); ring(N * gap + 3, 1.0, 0.09, 1f) }
            ring(edge - 7, 0.09, 1.0, 9f)
            ring(edge - 1.5f, 1.0, 0.20, 2f)
        }
    }

    /** Two fans of light that stay where the lamp is while the record turns under them. */
    val gloss: Bitmap by lazy {
        val n = 512; val half = n / 2.0
        val bytes = IntArray(n * n)
        for (y in 0 until n) for (x in 0 until n) {
            val dx = x + 0.5 - half; val dy = y + 0.5 - half; val r = sqrt(dx * dx + dy * dy) / n
            if (r <= Record.LABEL + 0.004 || r >= 0.493) continue
            val turn = atan2(dy, dx) + 0.72
            val narrow = abs(cos(turn)).pow(26.0); val wide = abs(cos(turn + 0.12)).pow(6.0); val cross = abs(sin(turn)).pow(40.0)
            val edge = minOf(1.0, (0.493 - r) / 0.012, (r - Record.LABEL - 0.004) / 0.012)
            val light = (narrow * 0.27 + wide * 0.085 + cross * 0.05) * edge * (0.75 + r * 0.6)
            bytes[y * n + x] = ((light * 255).toInt().coerceIn(0, 255) shl 24) or 0xFFFFFF
        }
        Bitmap.createBitmap(bytes, n, n, Bitmap.Config.ARGB_8888)
    }

    /** The arm, pointing straight down, over its own shadow. */
    val arm: Bitmap by lazy {
        val wide = (Record.ARM_WIDE * N).toInt(); val high = (Record.ARM_HIGH * N).toInt()
        val x = wide / 2f; val y = high * Record.ARM_PIVOT; val needle = y + 0.56f * N
        val plain = createBitmap(wide, high)
        Canvas(plain).apply {
            val tube = Path().apply { moveTo(x, y - 62); lineTo(x, y + 330); quadTo(x + 6, y + 440, x - 7, needle - 74) }
            // Dark edges and a bright line along the middle make it round.
            for ((part, light) in listOf(1f to 0.24, 0.78f to 0.52, 0.5f to 0.80, 0.2f to 0.97)) drawPath(tube, pen(grey(light), 13 * part))
            // The weight at its end
            for ((inset, light) in listOf(0f to 0.16, 4f to 0.30, 12f to 0.44, 19f to 0.58)) { val low = min(3f, inset); drawRoundRect(x - 23 + inset, y - 112 + low, x + 23 - inset, y - 50 - low, 5f, 5f, pen(grey(light))) }
            // The head with the needle
            save()
            translate(x - 8, needle - 40)
            rotate(9.2f)
            drawRoundRect(-17f, -38f, 17f, 40f, 7f, 7f, pen(grey(0.10)))
            drawRoundRect(-17f, -38f, 17f, -29f, 3f, 3f, pen(grey(0.86)))
            drawRect(-10f, -20f, 10f, -17.5f, pen(grey(0.32)))
            drawRect(-10f, -12f, 10f, -9.5f, pen(grey(0.32)))
            restore()
            // What it turns on
            for ((r, light) in listOf(40f to 0.20, 36f to 0.34, 24f to 0.13, 17f to 0.72, 12f to 0.90)) drawCircle(x, y, r, pen(grey(light)))
        }
        createBitmap(wide, high).also { whole ->
            val place = IntArray(2)
            val shadow = plain.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(14f, BlurMaskFilter.Blur.NORMAL) }, place)
            Canvas(whole).apply { drawBitmap(shadow, place[0] - 9f, place[1] + 14f, Paint().apply { colorFilter = PorterDuffColorFilter(grey(0.0, 0.6), PorterDuff.Mode.SRC_IN); alpha = 153 }); drawBitmap(plain, 0f, 0f, null) }
        }
    }
}

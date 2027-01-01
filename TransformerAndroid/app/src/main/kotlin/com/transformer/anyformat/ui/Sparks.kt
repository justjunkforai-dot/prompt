package com.transformer.anyformat.ui

import android.graphics.Bitmap
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.PathParser
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** The air above everything: what flies there only shows itself, and never gets in the way of a finger. Places are places in the window, sizes are dp. */
internal object Air {
    /** Something that happens there for some [seconds], after a [wait]. [landed] is called at [lands]. */
    abstract class Act(val seconds: Float, val wait: Float = 0f, private val lands: Float = seconds, private var landed: (() -> Unit)? = null) {
        var start = 0L
        abstract fun draw(canvas: Canvas, time: Float, u: Float)
        internal fun check(time: Float) { if (time >= lands) { val then = landed; landed = null; then?.invoke() } }
    }
    val acts = mutableStateListOf<Act>()
    var now by mutableLongStateOf(0L); private set
    var density = 1f
    /** Where this layer begins in the window. */
    var origin = Offset.Zero
    /** Where the last finger came down. Menus have windows of their own, so it's what opened the menu. */
    var touch: Offset? = null
    var size = IntSize.Zero

    fun put(act: Act) { acts += act }
    /** False when the air is clear again. */
    fun step(time: Long): Boolean {
        now = time
        for (i in acts.indices.reversed()) {
            val act = acts.getOrNull(i) ?: continue
            if (act.start == 0L) act.start = time
            val age = (time - act.start) / 1e9f - act.wait
            act.check(age)
            if (age >= act.seconds) acts.remove(act)
        }
        return acts.isNotEmpty()
    }
}

/** Over everything, untouchable: covers that fly into the queue, hearts, and the number of pictures a second for whoever wants to see it. */
@Composable fun SkyLayer() {
    Air.density = LocalDensity.current.density
    if (Air.acts.isNotEmpty()) LaunchedEffect(Unit) { while (withFrameNanos(Air::step)) { /* it goes on */ } }
    Box(Modifier.fillMaxSize().onPlaced { Air.origin = it.positionInWindow(); Air.size = it.size }.then(Watch)) {
        if (Air.acts.isNotEmpty()) Spacer(Modifier.fillMaxSize().smooth().drawBehind {
            val now = Air.now
            val canvas = drawContext.canvas.plain
            canvas.save()
            canvas.translate(-Air.origin.x, -Air.origin.y)
            for (i in Air.acts.indices) { val act = Air.acts[i]; val time = if (act.start == 0L) 0f else (now - act.start) / 1e9f - act.wait; if (time in 0f..act.seconds) act.draw(canvas, time, density) }
            canvas.restore()
        })
        FrameMeter(Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 2.dp))
    }
}

/** Sees where fingers come down, and lets everybody else have them. */
private object Watch : ModifierNodeElement<Watch.Node>() {
    class Node : Modifier.Node(), PointerInputModifierNode {
        override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
            if (pass == PointerEventPass.Main) return
            for (change in pointerEvent.changes) {
                val isDown = change.pressed && !change.previousPressed
                if (pass == PointerEventPass.Initial) { if (isDown) { Air.touch = change.position + Air.origin; TouchLog.down(change.uptimeMillis, change.position, TouchLog.page()) } }
                else if (change.changedToUpIgnoreConsumed()) TouchLog.up(change.uptimeMillis, change.isConsumed)
                else if (!isDown) TouchLog.move(change.position, change.isConsumed)
            }
        }
        override fun onCancelPointerInput() = TouchLog.lost()
        override fun sharePointerInputWithSiblings() = true
    }
    override fun create() = Node()
    override fun update(node: Node) {}
    override fun InspectorInfo.inspectableProperties() { name = "watch" }
    override fun hashCode() = 7
    override fun equals(other: Any?) = other === this
}

/** Where something is at one moment of its flight. */
private class Pose {
    var x = 0f; var y = 0f; var size = 1f
    /** Turned in the plane of the screen, in degrees. */
    var turn = 0f
    /** Turned around its own upright axis, like a thrown card. */
    var spin = 0f
    var light = 1f
    /** A place on the way from one point to another, around a third. */
    fun curve(from: Offset, bend: Offset, to: Offset, part: Float) { val rest = 1 - part; x = rest * rest * from.x + 2 * rest * part * bend.x + part * part * to.x; y = rest * rest * from.y + 2 * rest * part * bend.y + part * part * to.y }
}

private val quickly = CubicBezierEasing(0.12f, 0.7f, 0.3f, 1f)
/** Light that leaves a place in the shape of what's there: a circle, or a cover with this [corner]. */
private class Ring(private val at: Offset, private val half: Float, private val corner: Float, private val color: Int, private val width: Float, private val from: Float, private val to: Float, seconds: Float) : Air.Act(seconds) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    override fun draw(canvas: Canvas, time: Float, u: Float) {
        val part = quickly.transform(time / seconds)
        val grown = mix(from, to, part)
        val h = half * grown * u
        paint.color = color
        paint.alpha = (255 * 0.9f * (1 - part)).toInt()
        paint.strokeWidth = mix(width, 0.4f, part) * grown * u
        canvas.drawRoundRect(at.x - h, at.y - h, at.x + h, at.y + h, corner * grown * u, corner * grown * u, paint)
    }
}

// MARK: Hearts

/** A heart where the finger was, a shower of small ones, and the big one flies into the button that remembers it. */
internal object Hearts {
    /** The button they fly to. */
    var button: LayoutCoordinates? = null
    fun goal(): Offset? = button?.takeIf { it.isAttached }?.let { it.localToWindow(Offset(it.size.width / 2f, it.size.height / 2f)) }
    private const val POP = 0.5f
    private const val FLIGHT = 0.48f
    private const val SIDE = 104f

    fun burst(at: Offset, to: Offset?, colors: List<Color>, landed: () -> Unit = {}) {
        val u = Air.density
        val tints = colors.take(4).map { vivid(it.toArgb()) }.ifEmpty { listOf(-1) }
        if (Frames.still) return Air.put(Calm(at, tints[0], landed))
        Feel.success()
        Air.put(Shower(tints, at))
        Air.put(Ring(at, 46f, 46f, -1, 9f, 0.35f, 2.3f, 0.62f))
        Air.put(Ring(at, 46f, 46f, tints.last(), 16f, 0.2f, 1.7f, 0.5f))
        Air.put(Big(at, to, tints[0], u, landed))
        Shock.from(at, Color(tints[0]), 0.75f)
    }

    private val shape: Path by lazy { PathParser.createPathFromPathData("M12 21.35l-1.45-1.32C5.4 15.36 2 12.28 2 8.5 2 5.42 4.42 3 7.5 3c1.74 0 3.41.81 4.5 2.09C13.09 3.81 14.76 3 16.5 3 19.58 3 22 5.42 22 8.5c0 3.78-3.4 6.86-8.55 11.54L12 21.35z") }

    private open class Heart(tint: Int, seconds: Float, lands: Float, landed: () -> Unit) : Air.Act(seconds, lands = lands, landed = landed) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, 3f, 0f, 21f, -1, pale(tint), Shader.TileMode.CLAMP) }
        private val glow = Paint().apply { shader = RadialGradient(0f, 0f, SIDE * 1.05f, intArrayOf(tint and 0xFFFFFF or (0x99 shl 24), tint and 0xFFFFFF or (0x2E shl 24), tint and 0xFFFFFF), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP) }
        protected val pose = Pose()
        protected fun show(canvas: Canvas, u: Float) {
            canvas.save()
            canvas.translate(pose.x, pose.y)
            canvas.rotate(pose.turn)
            canvas.scale(pose.size * u, pose.size * u)
            glow.alpha = (255 * pose.light).toInt(); fill.alpha = glow.alpha
            canvas.drawCircle(0f, 0f, SIDE * 1.05f, glow)
            canvas.scale(SIDE / 24, SIDE / 24)
            canvas.translate(-12f, -12.2f)
            canvas.drawPath(shape, fill)
            canvas.restore()
        }
        override fun draw(canvas: Canvas, time: Float, u: Float) = show(canvas, u)
    }
    /** For people who don't want things to move. */
    private class Calm(private val at: Offset, tint: Int, landed: () -> Unit) : Heart(tint, 0.9f, 0.45f, landed) {
        override fun draw(canvas: Canvas, time: Float, u: Float) { pose.x = at.x; pose.y = at.y; pose.light = sin(time / seconds * PI.toFloat()); show(canvas, u) }
    }
    private class Big(private val from: Offset, private val goal: Offset?, tint: Int, u: Float, landed: () -> Unit) : Heart(tint, POP + if (goal == null) 0.75f else FLIGHT, POP + if (goal == null) 0.4f else FLIGHT - 0.03f, landed) {
        private val tilt = (Random.nextFloat() * 11.5f + 5.7f) * if (Random.nextBoolean()) 1 else -1
        private val high = Offset(from.x, from.y - 16 * u)
        private val bend = (goal ?: high).let { Offset(high.x + (it.x - high.x) * 0.3f, max(50 * u, min(high.y, it.y) - 110 * u)) }
        override fun draw(canvas: Canvas, time: Float, u: Float) {
            if (time < POP) {
                // It springs up, a little too big at first.
                val grown = 1 - exp(-9 * time) * cos(17 * time)
                pose.x = from.x; pose.y = from.y - 16 * u * grown; pose.size = max(0.01f, grown); pose.turn = tilt * grown; pose.light = min(1f, time / 0.05f)
            } else if (goal == null) {
                // Nowhere to go: up and away.
                val gone = ((time - POP) / 0.75f).coerceIn(0f, 1f); val lift = soft(gone)
                pose.x = high.x + sin(gone * 5) * 12 * u; pose.y = high.y - 130 * u * lift; pose.size = 1 - 0.3f * lift; pose.turn = tilt * (1 - lift); pose.light = 1 - gone * gone
            } else {
                val gone = ((time - POP) / FLIGHT).coerceIn(0f, 1f); val way = gone.pow(1.9f)
                pose.curve(high, bend, goal, way)
                pose.size = 1 - 0.79f * way; pose.turn = tilt * (1 - way - 2 * sin(gone * PI.toFloat())); pose.light = min(1f, (1 - gone) / 0.1f)
            }
            show(canvas, u)
        }
    }

    /** Only a moment's worth of them, thrown in all directions and pulled down again. */
    private class Shower(private val tints: List<Int>, private val at: Offset) : Air.Act(1.5f) {
        private val n = 60
        private val born = FloatArray(n); private val lives = FloatArray(n); private val angle = FloatArray(n); private val speed = FloatArray(n); private val size = FloatArray(n); private val spin = FloatArray(n)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
        private val hearts = tints.map { PorterDuffColorFilter(it, PorterDuff.Mode.SRC_IN) }
        private val sparks = tints.map { PorterDuffColorFilter(pale(it), PorterDuff.Mode.SRC_IN) }
        private val box = RectF()
        init { for (i in 0 until n) {
            val heart = i % 3 == 0
            fun near(middle: Float, off: Float) = middle * (1 + (Random.nextFloat() * 2 - 1) * off)
            born[i] = Random.nextFloat() * 0.1f; lives[i] = if (heart) 0.95f + (Random.nextFloat() - 0.5f) * 0.7f else near(0.6f, 0.4f); angle[i] = Random.nextFloat() * 2 * PI.toFloat()
            speed[i] = near(if (heart) 250f else 330f, 0.6f); size[i] = near(if (heart) 0.62f else 0.5f, 0.6f); spin[i] = (Random.nextFloat() * 2 - 1) * 143
        } }
        override fun draw(canvas: Canvas, time: Float, u: Float) {
            for (i in 0 until n) {
                val age = time - born[i]
                if (age <= 0f || age >= lives[i]) continue
                val heart = i % 3 == 0
                val x = at.x + (17 + speed[i] * age) * cos(angle[i]) * u
                val y = at.y + ((17 + speed[i] * age) * sin(angle[i]) + 230 * age * age) * u
                val half = size[i] * (1 - 0.55f * age) * (if (heart) 11 else 6) * u
                if (half <= 0f) continue
                paint.alpha = (255 * min(1f - 0.95f * age, (lives[i] - age) / 0.15f).coerceIn(0f, 1f)).toInt()
                paint.colorFilter = (if (heart) hearts else sparks)[i / 3 % tints.size]
                box.set(-half, -half, half, half)
                canvas.save()
                canvas.translate(x, y)
                if (heart) canvas.rotate(spin[i] * age)
                canvas.drawBitmap(if (heart) small else dot, null, box, paint)
                canvas.restore()
            }
        }
    }
    private val small: Bitmap by lazy { Bitmap.createBitmap(66, 66, Bitmap.Config.ARGB_8888).also { Canvas(it).apply { scale(66 / 24f, 66 / 24f); drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1 }) } } }
    private val dot: Bitmap by lazy { round(36) { r -> if (r < 0.25f) 1f else ((1 - r) / 0.75f).coerceIn(0f, 1f) } }

    /** Colours of a dark cover would be lost on its own dark background. */
    private fun vivid(color: Int): Int { val hsv = FloatArray(3); android.graphics.Color.colorToHSV(color, hsv); hsv[1] = min(1f, hsv[1] * 1.1f); hsv[2] = max(0.92f, hsv[2]); return android.graphics.Color.HSVToColor(hsv) }
    /** Halfway to white. */
    private fun pale(color: Int): Int { val hsv = FloatArray(3); android.graphics.Color.colorToHSV(color, hsv); hsv[1] *= 0.5f; hsv[2] = 1f; return android.graphics.Color.HSVToColor(hsv) }
}

// MARK: Covers that fly into the queue

/** Counts the covers that landed in the small player. */
internal object Catch { var count by mutableIntStateOf(0) }

/** Songs that go into the queue really go there: their covers fly into the small player. */
internal object Sky {
    private const val SIDE = 92f

    /** [spot] is where the small player is. */
    fun fly(tunes: List<Tune>, start: Offset?) {
        val spot = CardState.spot ?: return
        if (tunes.isEmpty() || Player.isOpen || Air.size == IntSize.Zero) return
        val u = Air.density
        val goal = MiniFace.cover(spot, u).center
        if (Frames.still) return land(goal)
        val from = start ?: Air.touch ?: Offset(Air.origin.x + Air.size.width / 2f, Air.origin.y + Air.size.height / 2f)
        val seconds = 0.64f + min(0.16f, hypot(goal.x - from.x, goal.y - from.y) / u / 4000)
        tunes.take(3).forEachIndexed { n, tune -> Air.put(Flight(picture(tune), from, goal, n, u, seconds)) }
    }
    private fun land(place: Offset) {
        Feel.land()
        Catch.count++
        Air.put(Ring(place, MiniFace.COVER / 2, MiniFace.CORNER, -1, 5f, 1f, 2.1f, 0.55f))
    }
    /** Whatever size is here already. This is no moment to load anything. */
    private fun picture(tune: Tune): Levels = (Faces.ready(tune, (148 * Air.density).toInt()) ?: Faces.rough(tune))?.let { Levels.ready(it) ?: Levels.quick(it) } ?: Levels.blank

    private class Flight(private val art: Levels, private val from: Offset, private val goal: Offset, private val number: Int, u: Float, seconds: Float) : Air.Act(seconds, number * 0.12f, seconds - 0.05f, { land(goal) }) {
        private val pose = Pose()
        // Each one takes its own way.
        private val bend = Offset(from.x + (goal.x - from.x) * 0.22f + number * 34 * u, max(44 * u, min(from.y, goal.y) + (-130 + number * 26) * u))
        private val way = if (goal.x < from.x) -1 else 1
        private val end = MiniFace.COVER / SIDE
        private val corner = MiniFace.CORNER / end
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x38FFFFFF; strokeWidth = 0.7f }
        private val camera = Camera()
        private val matrix = Matrix()

        private fun pose(part: Float) {
            val gone = soft(part); val arc = sin(gone * PI.toFloat())
            pose.curve(from, bend, goal, gone)
            pose.size = 0.5f + (end - 0.5f) * gone + 0.52f * arc
            pose.turn = 17 * arc * way
            pose.spin = 360 * gone * way
            pose.light = (min(1f, part * 14) * min(1f, (1 - part) * 16)).coerceIn(0f, 1f)
        }
        override fun draw(canvas: Canvas, time: Float, u: Float) {
            // What the eye keeps of something quick.
            for (k in 4 downTo 1) { pose(((time - k * 0.022f) / seconds).coerceIn(0f, 1f)); plate(canvas, u, 0.26f - k * 0.05f, true) }
            pose((time / seconds).coerceIn(0f, 1f))
            plate(canvas, u, 1f, false)
        }
        private fun plate(canvas: Canvas, u: Float, light: Float, isGhost: Boolean) {
            val alpha = (255 * pose.light * light).toInt()
            if (alpha <= 0) return
            canvas.save()
            canvas.translate(pose.x, pose.y)
            canvas.rotate(pose.turn)
            camera.save()
            camera.setLocation(0f, 0f, -7.2f * u)
            camera.rotateY(pose.spin)
            camera.getMatrix(matrix)
            camera.restore()
            canvas.concat(matrix)
            canvas.scale(pose.size * u, pose.size * u)
            canvas.translate(-SIDE / 2, -SIDE / 2)
            if (!isGhost) { paint.alpha = alpha / 2; canvas.drawBitmap(Shadows.square, null, below, paint) }
            paint.shader = art.shader(SIDE * pose.size * u, SIDE)
            paint.alpha = alpha
            canvas.drawRoundRect(0f, 0f, SIDE, SIDE, corner, corner, paint)
            paint.shader = null
            if (!isGhost) canvas.drawRoundRect(0.35f, 0.35f, SIDE - 0.35f, SIDE - 0.35f, corner, corner, edge)
            canvas.restore()
        }
    }
    private val below = RectF(-SIDE / 4, -SIDE / 4 + 10, SIDE * 1.25f, SIDE * 1.25f + 10)
}

/** Puts songs in the queue, and lets their covers fly there. [from] is where the finger was, in the window. */
object Put {
    fun next(tunes: List<Tune>, from: Offset? = null) { show(tunes, from); Player.playNext(tunes) }
    fun last(tunes: List<Tune>, from: Offset? = null) { show(tunes, from); Player.addToQueue(tunes) }
    // With nothing in the queue they start to play instead.
    private fun show(tunes: List<Tune>, from: Offset?) { if (Player.tune != null) Sky.fly(tunes.filter { it.plays }.take(3), from) }
}

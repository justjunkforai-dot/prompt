package com.transformer.anyformat.ui

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.view.Surface
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.core.graphics.createBitmap
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.transformer.anyformat.music.Beat
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Something on a spring, moved on by hand from picture to picture. */
internal class Sprung(var value: Float, var stiff: Float, var damp: Float) {
    private var speed = 0f
    var aim = value
    /** False when it has come to rest. */
    fun step(time: Float): Boolean {
        var left = time
        while (left > 0) {
            val part = min(left, 1 / 240f)
            speed += ((aim - value) * stiff - speed * damp) * part
            value += speed * part
            left -= part
        }
        if (abs(aim - value) >= 0.0006f || abs(speed) >= 0.006f) return true
        value = aim; speed = 0f
        return false
    }
    fun jump() { value = aim; speed = 0f }
}
/** A change over some time, slow at both ends. */
internal class Slide(var value: Float) {
    private var from = value; private var to = value; private var part = 1f; private var long = 1f
    fun go(aim: Float, seconds: Float) { if (aim == to) return; from = value; to = aim; long = seconds; part = 0f }
    fun jump(aim: Float) { from = aim; to = aim; value = aim; part = 1f }
    fun step(time: Float): Boolean { if (part >= 1f) return false; part = min(1f, part + time / long); value = mix(from, to, soft(part)); return true }
}

/** The cover in the big player, as if it was a real thing: it tilts with the phone and under the finger, throws its light on what's behind it, melts into the next one, and turns into a record.
 *  It has one size for everything and is moved around by whoever shows it; [shown] is how wide it is on the screen right now, in dp. */
@Composable internal fun CoverStage(tune: Tune, place: Int, isBig: Boolean, isRecord: Boolean, cuts: Boolean, shown: () -> Float, twice: (Offset, List<Color>) -> Unit, held: () -> Unit, modifier: Modifier = Modifier, size: Int = 1080, /** Whoever brings one along draws the light around the cover too, see [StageGlow]. */ mine: Stage? = null) {
    val stage = mine ?: remember { Stage() }
    val density = LocalDensity.current.density
    val view = LocalView.current
    val plays = Player.isPlaying
    stage.density = density
    LaunchedEffect(tune.art ?: tune.id) { stage.show(tune, place, cuts, size) }
    LaunchedEffect(place) { stage.place = place }
    LaunchedEffect(isBig, plays, isRecord) { stage.look(isBig, plays, isRecord) }
    LaunchedEffect(Unit) { stage.prepare() }
    if (stage.isAwake) LaunchedEffect(Unit) { while (withFrameNanos(stage::step)) { /* it goes on */ } }
    // The beat moves the light around it, and it a little.
    Ticks(isBig && plays && Beat.isLive && !Frames.still)
    val feels = isBig && !Frames.still && !Frames.saves
    if (feels) LifecycleResumeEffect(Unit) {
        val senses = Senses(view.context, { view.display?.rotation ?: 0 }) { x, y -> stage.tilt(x, y) }
        // First it opens, then it starts to feel.
        val begin = Runnable { senses.start() }
        view.postDelayed(begin, 600)
        onPauseOrDispose { view.removeCallbacks(begin); senses.stop(); stage.tilt(0f, 0f) }
    }
    val both by rememberUpdatedState(twice); val hold by rememberUpdatedState(held)
    val whole = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Box(modifier.onPlaced { whole[0] = it }.pointerInput(isBig) {
        if (!isBig) return@pointerInput
        awaitEachGesture {
            val finger = awaitFirstDown()
            val side = this.size.width.toFloat()
            val away = hypot(finger.position.x - side / 2, finger.position.y - side / 2) / side
            if (stage.isRecord && away >= 0.5f) return@awaitEachGesture
            if (stage.isRecord && away > Record.LABEL && stage.grab(finger.position, side, finger.uptimeMillis)) {
                finger.consume()
                try {
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == finger.id } ?: break
                        stage.turn(change.position, side, change.uptimeMillis)
                        change.consume()
                        if (!change.pressed) break
                    }
                } finally { stage.letGo() }
                return@awaitEachGesture
            }
            stage.press(finger.position, side)
            var isTap = false
            try {
                withTimeout(480) {
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == finger.id } ?: break
                        // It's going somewhere: not a tap.
                        if (change.isConsumed || (change.position - finger.position).getDistance() > viewConfiguration.touchSlop) break
                        if (!change.pressed) { change.consume(); isTap = true; break }
                    }
                }
            } catch (_: PointerEventTimeoutCancellationException) {
                stage.letGo()
                Feel.hold()
                hold()
                // The rest of this touch means nothing any more.
                do { val event = awaitPointerEvent(); event.changes.forEach { it.consume() } } while (event.changes.any { it.pressed })
            } finally { stage.letGo() }
            if (isTap && stage.tapped(finger.position, side, finger.uptimeMillis)) both(whole[0]?.takeIf { it.isAttached }?.localToWindow(finger.position) ?: finger.position, stage.tints)
        }
    }) {
        if (mine == null) StageGlow(stage, isBig)
        Spacer(Modifier.fillMaxSize().graphicsLayer {
            stage.moment
            val part = stage.flip.value.coerceIn(-0.2f, 1.2f)
            val alive = isBig && plays && Beat.isLive && !Frames.still
            if (alive) Frames.time
            scaleX = (1 - 0.1f * sin(part.coerceIn(0f, 1f) * PI.toFloat())) * if (alive) 1 + 0.014f * Beat.strength(0) else 1f
            scaleY = scaleX
            rotationY = (part - if (part > 0.5f) 1 else 0) * 180 + stage.leanX.value * 8.6f
            rotationX = -stage.leanY.value * 8.6f
            // As if one looked at it from 850 dp away.
            cameraDistance = 11.8f * density * (this.size.width / density / shown().coerceAtLeast(1f)).coerceAtMost(12f)
        }.drawBehind { stage.moment; stage.draw(drawContext.canvas.nativeCanvas, this.size.width, shown()) })
    }
}

/** The light around the cover, one and a half times as wide. */
@Composable internal fun StageGlow(stage: Stage, isBig: Boolean) {
    val plays = Player.isPlaying
    Spacer(Modifier.fillMaxSize().drawBehind {
        stage.moment
        val light = stage.light.value
        if (light <= 0.004f) return@drawBehind
        val alive = isBig && plays && Beat.isLive && !Frames.still
        if (alive) Frames.time
        val beat = if (alive) Beat.strength(0) else 0f
        stage.drawGlow(drawContext.canvas.nativeCanvas, size.width, light * if (alive) mix(0.5f, 1f, beat) else 0.62f, if (alive) mix(0.95f, 1.09f, beat) else 1f)
    })
}

/** Shadows, blurred once and then only moved around. */
internal object Shadows {
    /** How much wider the picture is than what throws the shadow. */
    const val WIDE = 1.5f
    private fun make(corner: Float) = createBitmap(240, 240).also { Canvas(it).drawRoundRect(40f, 40f, 200f, 200f, corner, corner, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -0x1000000; maskFilter = BlurMaskFilter(20f, BlurMaskFilter.Blur.NORMAL) }) }
    val square by lazy { make(8f) }
    val round by lazy { make(80f) }
}

internal class Stage {
    var density = 1f
    /** Changes with every picture, so that whoever draws it draws again. */
    var moment by mutableIntStateOf(0); private set
    var isAwake by mutableStateOf(false); private set
    var isRecord = false; private set
    private var isBig = false
    private var plays = false
    var place = 0
    private var shownKey: String? = null
    var tints: List<Color> = emptyList(); private set

    private var face = Levels.blank
    private var before: Levels? = null
    /** How far the new cover has come, when it only fades in. */
    private var came = 1f
    private var glow: android.graphics.Bitmap? = null
    private var glowBefore: android.graphics.Bitmap? = null
    private var glowed = 1f
    private var liquid: Liquid? = null
    private var isWarm = false
    private val record = Record()

    // What moves
    val leanX = Sprung(0f, 130f, 15f); val leanY = Sprung(0f, 130f, 15f); val flip = Sprung(0f, 78f, 12.4f)
    val light = Slide(0f)
    private var pressX = 0f; private var pressY = 0f; private var tiltX = 0f; private var tiltY = 0f
    private var last = 0L

    suspend fun prepare() { if (Build.VERSION.SDK_INT >= 33 && liquid == null) { liquid = withContext(Dispatchers.Default) { runCatching { Liquid() }.getOrNull() }; moment++ } }

    // MARK: What it shows

    suspend fun show(tune: Tune, place: Int, cuts: Boolean, size: Int) = coroutineScope {
        val isFirst = shownKey == null
        val way = if (place >= this@Stage.place) 1f else -1f
        shownKey = tune.art ?: tune.id
        this@Stage.place = place
        if (isFirst || cuts) (Faces.ready(tune, size) ?: Faces.rough(tune))?.let { put(Levels.of(it)) } ?: put(Levels.blank)
        else {
            // The old one waits a moment for the new one, so that they can flow into each other.
            launch { Faces.load(tune, size) }
            for (n in 0 until 8) if (Faces.ready(tune, size) == null) delay(45)
            become((Faces.ready(tune, size) ?: Faces.rough(tune))?.let { Levels.of(it) } ?: Levels.blank, way)
        }
        launch { Pools.of(Faces.load(tune, (48 * density).toInt()))?.let { tints = it.tints; glowBefore = glow; glow = it.glow; glowed = 0f; wake() } }
        val found = Faces.load(tune, size)?.let { Levels.of(it) } ?: Levels.blank
        // A sharper one of the same waits until the liquid is still.
        if (Build.VERSION.SDK_INT >= 33 && liquid?.isMelting == true) delay(1000)
        fade(found)
    }

    /** The old cover melts, and the new one flows in. */
    private suspend fun become(new: Levels, way: Float) {
        if (new === face) return
        val flows = liquid
        if (!isBig || isRecord || Frames.still || flows == null || Build.VERSION.SDK_INT < 33 || side <= 0f) return fade(new)
        flows.melt(face.shader(pixels, side), new.shader(pixels, side), way)
        face = new
        wake()
    }

    private fun put(new: Levels) { face = new; before = null; came = 1f; moment++; wake() }
    private suspend fun fade(new: Levels) {
        if (new === face) return
        before = face; face = new; came = 0f
        if (Build.VERSION.SDK_INT >= 33) liquid?.rest()
        wake()
        if (isRecord) press(true)
    }
    /** A record with this cover. */
    private suspend fun press(fades: Boolean) { val label = face; val disc = Pressing.disc(label); if (label === face) { record.show(disc, fades); recorded = label; wake() } }
    private var recorded: Levels? = null

    suspend fun look(big: Boolean, playing: Boolean, asRecord: Boolean) {
        val started = playing && !plays && isBig && big
        light.go(if (big) if (playing) 1f else 0.22f else 0f, if (big) 0.7f else 0.25f)
        isBig = big; plays = playing
        // On its way back into the small player there's less time.
        if (big) { flip.stiff = 78f; flip.damp = 12.4f } else { flip.stiff = 240f; flip.damp = 28f }
        // Pressing play sends a wave through it.
        if (started && !asRecord) ripple(0.5f, 0.5f, 0.55f)
        wake()
        if (asRecord && recorded !== face) press(record.isEmpty.not() && isRecord)
        isRecord = asRecord
        flip.aim = if (asRecord) 1f else 0f
        if (Frames.still) flip.jump()
        wake()
    }

    fun wake() { moment++; if (!isAwake) { last = 0; isAwake = true } }

    /** False when everything lies still. */
    fun step(now: Long): Boolean {
        val time = if (last == 0L) 1 / 120f else ((now - last) / 1e9f).coerceIn(0f, 0.05f)
        last = now
        leanX.aim = (tiltX + pressX).coerceIn(-1f, 1f)
        leanY.aim = (tiltY + pressY).coerceIn(-1f, 1f)
        var moves = leanX.step(time) or leanY.step(time) or flip.step(time) or light.step(time)
        if (came < 1f) { came = min(1f, came + time / FADE); moves = true; if (came == 1f) before = null }
        if (glowed < 1f) { glowed = min(1f, glowed + time / 0.6f); moves = true; if (glowed == 1f) glowBefore = null }
        if (Build.VERSION.SDK_INT >= 33) liquid?.let { if (it.isRunning) { it.step(now); moves = true } }
        if (ringAge < 0.9f) { ringAge += time; moves = true }
        if (isRecord || flip.value > 0.4f) moves = record.step(time, plays && isRecord) or moves
        moment++
        isAwake = moves
        return moves
    }

    // MARK: Drawing

    private var side = 0f
    private var pixels = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x1FFFFFFF }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shift = Matrix()
    private val box = RectF()

    fun drawGlow(canvas: Canvas, side: Float, light: Float, size: Float) {
        val half = side * 0.75f * size
        box.set(side / 2 - half, side / 2 - half, side / 2 + half, side / 2 + half)
        glowBefore?.let { paint.alpha = (255 * light * (1 - glowed)).toInt(); canvas.drawBitmap(it, null, box, paint) }
        glow?.let { paint.alpha = (255 * light * soft(glowed)).toInt(); canvas.drawBitmap(it, null, box, paint) }
        paint.alpha = 255
    }

    fun draw(canvas: Canvas, side: Float, shown: Float) {
        if (side <= 0f) return
        this.side = side
        // Everything in here is in its own size; one dp on the screen is this much of it.
        val dp = side / shown.coerceAtLeast(1f)
        pixels = shown * density
        val part = flip.value
        val isBack = part > 0.5f
        val size = ((shown - 66) / 220).coerceIn(0f, 1f)
        // On its way to being a record, the cover gets round.
        val round = soft(part * 2.2f)
        val plain = (8 + 6 * ((shown - 40) / 200).coerceIn(0f, 1f)) * dp
        val corner = plain + (side / 2 - plain) * round
        if (size > 0.01f) {
            val x = -leanX.value * 12 * dp; val y = (2 + 15 * size - leanY.value * 8) * dp
            val half = side * Shadows.WIDE / 2
            box.set(side / 2 - half + x, side / 2 - half + y, side / 2 + half + x, side / 2 + half + y)
            if (round < 1f) { paint.alpha = (127 * size * (1 - round)).toInt(); canvas.drawBitmap(Shadows.square, null, box, paint) }
            if (round > 0f) { paint.alpha = (127 * size * round).toInt(); canvas.drawBitmap(Shadows.round, null, box, paint) }
            paint.alpha = 255
        }
        if (isBack) return record.draw(canvas, side, shown, pixels, (leanX.value - leanY.value) * 0.5f)
        val flows = liquid
        if (Build.VERSION.SDK_INT >= 33 && flows != null && !isWarm) { isWarm = true; flows.warm(canvas, face.shader(pixels, side)) }
        if (Build.VERSION.SDK_INT >= 33 && flows != null && flows.isRunning) flows.draw(canvas, side, corner) else {
            val old = before
            if (old != null) { paint.shader = old.shader(pixels, side); canvas.drawRoundRect(0f, 0f, side, side, corner, corner, paint) }
            paint.shader = face.shader(pixels, side)
            paint.alpha = if (old == null) 255 else (255 * soft(came)).toInt()
            canvas.drawRoundRect(0f, 0f, side, side, corner, corner, paint)
            paint.shader = null; paint.alpha = 255
        }
        ring(canvas, side, corner)
        // Light runs over it when it's tilted.
        val far = min(1f, hypot(leanX.value, leanY.value))
        if (far > 0.01f) {
            shine.alpha = (255 * far * 0.75f).toInt()
            shift.setScale(side * 2.2f, side * 2.2f)
            shift.postTranslate(side * (0.5f + leanX.value * 0.75f - 1.1f), side * (0.5f + leanY.value * 0.75f - 1.1f))
            GLOSS.setLocalMatrix(shift)
            shine.shader = GLOSS
            canvas.drawRoundRect(0f, 0f, side, side, corner, corner, shine)
        }
        edge.strokeWidth = 0.6f * dp
        canvas.drawRoundRect(0.3f * dp, 0.3f * dp, side - 0.3f * dp, side - 0.3f * dp, corner, corner, edge)
    }

    // Where there are no shaders of one's own, a ring of light has to do.
    private var ringAge = 9f; private var ringX = 0f; private var ringY = 0f; private var ringLight = 0f
    private fun ring(canvas: Canvas, side: Float, corner: Float) {
        if (ringAge >= 0.9f) return
        shift.setScale(side * (0.08f + 1.2f * ringAge), side * (0.08f + 1.2f * ringAge))
        shift.postTranslate(ringX * side, ringY * side)
        RING.setLocalMatrix(shift)
        shine.shader = RING
        shine.alpha = (255 * ringLight * (1 - soft(ringAge / 0.9f))).toInt()
        canvas.drawRoundRect(0f, 0f, side, side, corner, corner, shine)
    }

    // MARK: Fingers

    fun press(place: Offset, side: Float) { if (!Frames.still) { pressX = (place.x / side - 0.5f) * 1.7f; pressY = (place.y / side - 0.5f) * 1.7f; wake() } }
    fun tilt(x: Float, y: Float) { if (abs(x - tiltX) + abs(y - tiltY) < 0.004f) return; tiltX = x; tiltY = y; if (!isAwake) wake() }
    private var scratches = false
    fun letGo() {
        pressX = 0f; pressY = 0f
        if (scratches) {
            scratches = false
            val time = songTime()
            record.release()
            if (abs(record.turned) > 0.06) Player.seek(time)
            Player.hold(false)
        }
        wake()
    }

    private var tappedAt = 0L
    private var tappedPlace = Offset.Zero
    /** True for the second of two quick ones. */
    /** [now]: when the finger came down. How late the app hears of it doesn't matter. */
    fun tapped(place: Offset, side: Float, now: Long): Boolean {
        val isSecond = now - tappedAt < 420 && (place - tappedPlace).getDistance() < 60 * density
        if (!isRecord) ripple(place.x / side, place.y / side, if (isSecond) 1f else 0.75f)
        if (isSecond) tappedAt = 0 else { tappedAt = now; tappedPlace = place; Feel.tap() }
        return isSecond
    }
    private fun ripple(x: Float, y: Float, strength: Float) {
        if (Frames.still || side <= 0f) return
        if (Build.VERSION.SDK_INT >= 33) liquid?.ripple(face.shader(pixels, side), x, y, strength) else { ringAge = 0f; ringX = x; ringY = y; ringLight = strength }
        wake()
    }

    // A real record would need half a minute of turning to get to the chorus.
    private var startedAt = 0.0
    private var ticked = 0
    fun grab(place: Offset, side: Float, now: Long): Boolean {
        if (Player.isLive || Player.isLoading) return false
        scratches = true
        startedAt = Player.now
        ticked = 0
        Player.hold(true)
        Feel.tap()
        record.grab(place.x - side / 2, place.y - side / 2, now)
        wake()
        return true
    }
    fun turn(place: Offset, side: Float, now: Long) {
        record.turn(place.x - side / 2, place.y - side / 2, now)
        val notch = (record.turned / (PI / 10)).roundToInt()
        if (notch != ticked) { ticked = notch; Feel.tick() }
        Player.preview(songTime())
        wake()
    }
    private fun songTime(): Double { val length = Player.clock.length; return (startedAt + record.turned / (2 * PI) * 12).coerceIn(0.0, if (length > 0) length else Double.MAX_VALUE) }

    private companion object {
        const val FADE = 0.4f
        /** Made for a square of 1, and moved to where it's needed. */
        val GLOSS = LinearGradient(0.1f, 0f, 0.9f, 1f, intArrayOf(0x00FFFFFF, 0x00FFFFFF, 0x33FFFFFF, 0x4DFFFFFF, 0x1AFFFFFF, 0x00FFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.38f, 0.47f, 0.5f, 0.56f, 0.64f, 1f), Shader.TileMode.CLAMP)
        val RING = RadialGradient(0f, 0f, 1f, intArrayOf(0x00FFFFFF, 0x00FFFFFF, 0x59FFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.62f, 0.86f, 1f), Shader.TileMode.CLAMP)
    }
}

/** How the phone is held, compared with how it was held a few seconds ago. */
private class Senses(context: Context, private val turned: () -> Int, private val tell: (Float, Float) -> Unit) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensor = manager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: manager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val turn = FloatArray(9)
    private var restX = Float.NaN; private var restY = 0f
    private var last = 0L

    fun start() { sensor?.let { manager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) } }
    fun stop() { manager?.unregisterListener(this) }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    override fun onSensorChanged(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(turn, event.values)
        // Which way is up, seen from the phone.
        val x: Float; val y: Float
        when (turned()) {
            Surface.ROTATION_90 -> { x = -turn[7]; y = turn[6] }
            Surface.ROTATION_180 -> { x = -turn[6]; y = -turn[7] }
            Surface.ROTATION_270 -> { x = turn[7]; y = -turn[6] }
            else -> { x = turn[6]; y = turn[7] }
        }
        val time = if (last == 0L) 0f else (event.timestamp - last) / 1e9f
        last = event.timestamp
        if (restX.isNaN()) { restX = x; restY = y }
        val follow = min(1f, time / 2.5f)
        restX += (x - restX) * follow; restY += (y - restY) * follow
        tell(-(x - restX) * 2.3f, (y - restY) * 2.3f)
    }
}

package com.transformer.anyformat.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.music.Beat
import com.transformer.anyformat.music.Player
import java.util.WeakHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.sin
import kotlinx.coroutines.delay

/** The springs of the player, by how long they take and how much of a bounce is left (1: none). */
internal object Springs {
    fun <T> of(response: Float, damping: Float, near: T? = null): SpringSpec<T> = spring(damping, (2 * PI.toFloat() / response).let { it * it }, near)
    /** The cover, which may bounce a little. */
    val cover = of(0.52f, 0.66f, 0.0005f)
    /** One part of a screen making room for another. */
    val swap = of(0.46f, 0.84f, 0.0005f)
    /** Things under a finger. */
    val touch = of(0.3f, 0.62f, 0.001f)
}
internal fun mix(from: Float, to: Float, part: Float) = from + (to - from) * part
/** How far a value is on its way between two others, from 0 to 1. */
internal fun ramp(value: Float, from: Float, to: Float) = ((value - from) / (to - from)).coerceIn(0f, 1f)
/** The same soft change of light everywhere. */
internal fun <T> fade(milliseconds: Int = 280) = tween<T>(milliseconds, easing = FastOutSlowInEasing)
internal fun soft(part: Float): Float { val t = part.coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

// MARK: Symbols that move

/** Play and pause, flowing into each other: the triangle splits, and its halves straighten up. */
@Composable fun PlayGlyph(isPlaying: Boolean, modifier: Modifier = Modifier, size: Dp = 22.dp, color: Color = Color.White) {
    val part by animateFloatAsState(if (isPlaying) 1f else 0f, Springs.of(0.34f, 0.7f, 0.001f), label = "play")
    val path = remember { Path() }
    Canvas(modifier.size(size)) { playOrPause(path, part, color) }
}

private fun DrawScope.playOrPause(path: Path, part: Float, color: Color) {
    val s = size.minDimension
    fun corner(isFirst: Boolean, playX: Float, playY: Float, pauseX: Float, pauseY: Float) { val x = mix(playX, pauseX, part) * s; val y = mix(playY, pauseY, part) * s; if (isFirst) path.moveTo(x, y) else path.lineTo(x, y) }
    path.rewind()
    corner(true, 0.22f, 0.13f, 0.17f, 0.11f); corner(false, 0.53f, 0.299f, 0.33f, 0.11f); corner(false, 0.53f, 0.701f, 0.33f, 0.89f); corner(false, 0.22f, 0.87f, 0.17f, 0.89f); path.close()
    corner(true, 0.53f, 0.299f, 0.67f, 0.11f); corner(false, 0.90f, 0.5f, 0.83f, 0.11f); corner(false, 0.90f, 0.5f, 0.83f, 0.89f); corner(false, 0.53f, 0.701f, 0.67f, 0.89f); path.close()
    drawPath(path, color)
    // Round corners come from a line around it.
    drawPath(path, color, style = Stroke(s * 0.10f, join = StrokeJoin.Round))
}

/** The two triangles of "next". On every press they move on by one, and a new one follows. [count] goes up with every press. */
@Composable fun SkipGlyph(count: Int, modifier: Modifier = Modifier, size: Dp = 22.dp, back: Boolean = false, color: Color = Color.White) {
    val step = remember { Animatable(0f, 0.001f) }
    LaunchedEffect(count) { if (count > 0) { step.snapTo(0f); step.animateTo(1f, Springs.of(0.42f, 0.76f, 0.001f)) } }
    val path = remember { Path() }
    Canvas(modifier.size(size * 2, size * 1.2f)) {
        val s = size.toPx()
        path.rewind()
        path.rounded(-0.42f * s, -0.45f * s, 0.42f * s, 0f, -0.42f * s, 0.45f * s, 0.11f * s)
        fun triangle(x: Float, grown: Float, light: Float, edge: Float) {
            if (grown < 0.02f || light < 0.01f) return
            translate(center.x + x * s, center.y) { scale(grown, Offset(edge * s * 0.42f, 0f)) { drawPath(path, color, light) } }
        }
        val at = step.value
        val part = at.coerceIn(0f, 1f)
        scale(if (back) -1f else 1f, 1f, center) {
            // At the end the picture is the same as at the start, so nobody sees it begin again.
            triangle(-0.42f - (1 - at) * 0.34f, part, part, -1f)
            triangle(-0.42f + 0.84f * at, 1f, 1f, 0f)
            triangle(0.42f + at * 0.34f, 1 - part, 1 - part, 1f)
        }
    }
}
private fun Path.rounded(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float, round: Float) {
    val x = floatArrayOf(ax, bx, cx); val y = floatArrayOf(ay, by, cy)
    for (n in 0..2) {
        val before = (n + 2) % 3; val after = (n + 1) % 3
        val back = round / hypot(x[before] - x[n], y[before] - y[n]); val on = round / hypot(x[after] - x[n], y[after] - y[n])
        val sx = x[n] + (x[before] - x[n]) * back; val sy = y[n] + (y[before] - y[n]) * back
        if (n == 0) moveTo(sx, sy) else lineTo(sx, sy)
        quadraticTo(x[n], y[n], x[n] + (x[after] - x[n]) * on, y[n] + (y[after] - y[n]) * on)
    }
    close()
}

/** A round glow under the finger, and a spring when it lets go. [pressed] is told when the finger goes down and up, for buttons that do more when they're held. */
@Composable fun GlowButton(label: String, onTap: () -> Unit, modifier: Modifier = Modifier, size: Dp = 76.dp, enabled: Boolean = true, pressed: ((Boolean) -> Unit)? = null, content: @Composable BoxScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val part by animateFloatAsState(if (down) 1f else 0f, if (down) tween(130) else Springs.of(0.44f, 0.58f, 0.001f), label = "glow")
    if (pressed != null) LaunchedEffect(down) { pressed(down) }
    Box(modifier.size(size).clickable(source, null, enabled, label, Role.Button, onTap).semantics { contentDescription = label }.drawBehind {
        val light = part.coerceIn(0f, 1f) * 0.17f
        if (light > 0.002f) drawCircle(Color.White, this.size.minDimension / 2 * mix(1.16f, 0.96f, part), alpha = light)
    }.graphicsLayer { scaleX = 1 - 0.18f * part; scaleY = scaleX; alpha = if (enabled) 1f else 0.4f }, Alignment.Center, content = content)
}

/** Next and previous. Held down, they wind through the song. */
@Composable fun SkipButton(modifier: Modifier = Modifier, back: Boolean = false, size: Dp = 30.dp, room: Dp = 76.dp) {
    var count by remember { mutableIntStateOf(0) }
    var isDown by remember { mutableStateOf(false) }
    val wound = remember { booleanArrayOf(false) }
    LaunchedEffect(isDown) {
        if (!isDown) return@LaunchedEffect
        wound[0] = false
        delay(550)
        while (true) {
            wound[0] = true
            Feel.tick()
            Player.seek(Player.clock.time + if (back) -3 else 3)
            delay(240)
        }
    }
    GlowButton(if (back) "Previous song" else "Next song", {
        if (wound[0]) wound[0] = false else {
            count++
            Feel.tap()
            if (back) Player.previous() else Player.next()
        }
    }, modifier, room, pressed = { isDown = it }) { SkipGlyph(count, size = size, back = back) }
}

/** Bars that dance next to the song that plays, and lie down when it's paused. When the song is known, each one follows its own part of the sound. */
@Composable fun PlayingBars(modifier: Modifier = Modifier, color: Color = Color.White) {
    val moves = Player.isPlaying
    val up = animateFloatAsState(if (moves) 1f else 0f, Springs.of(0.36f, 0.66f, 0.002f), label = "bars")
    val dances = moves && !Frames.still
    Ticks(dances)
    Spacer(modifier.size(17.dp, 16.dp).semantics { contentDescription = if (moves) "Playing" else "Paused" }.drawBehind {
        val time = if (dances) Frames.time / 1e9 else 0.0
        val known = dances && Beat.isLive
        for (n in 0..3) {
            val part = if (!dances) RESTING[n] else if (known) Beat.strength(n) else dream(n, time)
            val high = (3.5f + 11.5f * part * up.value).coerceIn(2.6f, 16f).dp.toPx()
            drawRoundRect(color, Offset(center.x + ((n * 4.6f) - 8.2f).dp.toPx(), center.y - high / 2), Size(2.6.dp.toPx(), high), CornerRadius(1.3.dp.toPx()))
        }
    })
}
private val RESTING = floatArrayOf(0.30f, 0.74f, 0.48f, 0.13f)
/** When nobody knows the beat. All bars everywhere are at the same place. */
private fun dream(n: Int, time: Double): Float {
    val turn = time / 12 * 2 * PI
    val slow = when (n) { 0 -> 6; 1 -> 8; 2 -> 9; else -> 11 }
    val quick = when (n) { 0 -> 10; 1 -> 9; 2 -> 14; else -> 13 }
    return abs(sin(turn * slow + n * 1.7) * 0.6 + sin(turn * quick + n * 3.4) * 0.4).toFloat()
}

// MARK: Text

/** A line that's too long for its place wanders through it, with soft edges. */
@Composable fun Marquee(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.White) {
    val measurer = rememberTextMeasurer(2)
    val direction = LocalLayoutDirection.current
    val whole = remember(text, style, measurer) { measurer.measure(text, style, softWrap = false, maxLines = 1) }
    var room by remember { mutableIntStateOf(0) }
    val gap = 44.dp
    val isLong = room > 0 && whole.size.width > room + 1
    val short = remember(whole, room, isLong) { if (isLong) measurer.measure(text, style, TextOverflow.Ellipsis, softWrap = false, maxLines = 1, constraints = Constraints(maxWidth = room)) else null }
    val gone = remember(text) { Animatable(0f, 0.0001f) }
    val wanders = isLong && !Frames.still
    val fadeIn = remember { Brush.horizontalGradient(listOf(Color.Transparent, Color.Black)) }
    val fadeOut = remember { Brush.horizontalGradient(listOf(Color.Black, Color.Transparent)) }
    if (wanders) LaunchedEffect(gone, whole.size.width, room) {
        gone.snapTo(0f)
        while (true) {
            delay(2600)
            val seconds = (whole.size.width / whole.layoutInput.density.density + 44) / 34
            gone.animateTo(1f, tween((seconds * 1000).toInt(), easing = LinearEasing))
            // The second copy is now where the first one was.
            gone.snapTo(0f)
        }
    }
    Layout({}, modifier.semantics { this.text = AnnotatedString(text) }
        .graphicsLayer { compositingStrategy = if (wanders) CompositingStrategy.Offscreen else CompositingStrategy.Auto; clip = wanders }
        .drawWithContent {
            if (!wanders) {
                val shown = short ?: whole
                return@drawWithContent drawText(shown, color, Offset(if (direction == LayoutDirection.Rtl) size.width - shown.size.width else 0f, 0f))
            }
            val far = whole.size.width + gap.toPx()
            val x = -gone.value * far
            drawText(whole, color, Offset(x, 0f))
            if (x + far < size.width) drawText(whole, color, Offset(x + far, 0f))
            val left = 14.dp.toPx() * ramp(-x, 0f, 6.dp.toPx())
            // A brush spreads over the whole area, so the area has to be as small as the edge.
            if (left > 0.5f) inset(left - 14.dp.toPx(), 0f, size.width - left, 0f) { drawRect(fadeIn, blendMode = BlendMode.DstIn) }
            inset(size.width - 22.dp.toPx(), 0f, 0f, 0f) { drawRect(fadeOut, blendMode = BlendMode.DstIn) }
        }) { _, limits ->
        if (limits.hasBoundedWidth) room = limits.maxWidth
        layout(limits.constrainWidth(whole.size.width), limits.constrainHeight(whole.size.height)) {}
    }
}

// MARK: Waiting

/** Soft light that runs over things that aren't here yet. */
@Composable fun Modifier.shimmer(): Modifier {
    if (Frames.still) return this
    Ticks(true)
    val passing = remember { Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(0.16f), Color.Transparent)) }
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val left = size.width * (-0.8f + 1.9f * ((Frames.time % 1_500_000_000L) / 1.5e9f))
        inset(left, 0f, size.width * 0.3f - left, 0f) { drawRect(passing, blendMode = BlendMode.SrcAtop) }
    }
}

@Suppress("EnumEntryName") enum class SkeletonKind { shelves, rows }
/** The shape of what's coming, instead of a wheel. */
@Composable fun Skeleton(kind: SkeletonKind, modifier: Modifier = Modifier) =
    Spacer(modifier.fillMaxWidth().height(if (kind == SkeletonKind.shelves) 738.dp else 544.dp).semantics { contentDescription = "Loading" }.shimmer().drawBehind {
        val u = 1.dp.toPx()
        fun bone(x: Float, y: Float, wide: Float, high: Float, round: Float = 6f) { if (x * u < size.width) drawRoundRect(Color.White.copy(0.075f), Offset(x * u, y * u), Size(wide * u, high * u), CornerRadius(round * u)) }
        val across = ceil((size.width / u - 20) / 162).toInt()
        if (kind == SkeletonKind.shelves) for (shelf in 0..2) {
            val top = shelf * 256f
            bone(20f, top, 150f, 17f)
            for (n in 0 until across) { val x = 20 + n * 162f; bone(x, top + 31, 148f, 148f, 14f); bone(x, top + 187, 110f, 11f); bone(x, top + 206, 74f, 10f) }
        } else for (n in 0..8) {
            val top = n * 62f
            bone(20f, top, 48f, 48f, 8f); bone(80f, top + 8, floatArrayOf(190f, 150f, 220f)[n % 3], 13f); bone(80f, top + 29, floatArrayOf(110f, 140f, 90f)[n % 3], 10f)
        }
    })

// MARK: Rows

/** When what's on a page came, by the page. */
private val arrivals = WeakHashMap<Any, Long>()
private val nowhere = Any()

/** Things on a page come up one after another when it arrives. [place] counts from the top. Decided once, when a row is made for the first time: what scrolls in later, or comes back, is simply there. */
@Composable fun Modifier.cascades(place: Int, rise: Dp = 30.dp): Modifier {
    val known = rememberSaveable { booleanArrayOf(false) }
    val page = LocalPage.current ?: nowhere
    val part = remember {
        val now = System.nanoTime()
        // The first one is made first: with it something new has come.
        if (!known[0] && place == 0) arrivals[page] = now
        val isNew = !known[0] && place < 13 && now - arrivals.getOrPut(page) { now } < 800_000_000
        known[0] = true
        Animatable(if (isNew) 0f else 1f, 0.001f)
    }
    var isHere by remember { mutableStateOf(part.value == 1f) }
    if (isHere) return this
    LaunchedEffect(Unit) {
        if (Frames.still) evenIfStill { part.animateTo(1f, tween(250)) } else {
            delay(place * 35L)
            part.animateTo(1f, Springs.of(0.52f, 0.78f, 0.001f))
        }
        isHere = true
    }
    return graphicsLayer {
        val at = part.value
        alpha = at.coerceIn(0f, 1f)
        if (!Frames.still) { translationY = (1 - at) * rise.toPx(); scaleX = 0.94f + 0.06f * at; scaleY = scaleX }
    }
}

// MARK: Bars to drag

/** A line that gets thicker under the finger, and stretches like rubber past its ends. When the shape of the song is known ([wave]), the line grows into it, first where the finger is.
 *  [value] is read while drawing, so a bar that moves by itself costs nothing. [held] is where the finger has it, null when there's none. [marks] is a part that's marked. */
@Composable fun StretchBar(value: () -> Float, held: Float?, hold: (Float?) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, wave: () -> FloatArray? = { null }, marks: ClosedFloatingPointRange<Float>? = null, moved: (Float) -> Unit = {}, ended: (Float) -> Unit) {
    val down = held != null
    val touch by animateFloatAsState(if (down) 1f else 0f, Springs.of(0.36f, 0.6f, 0.001f), label = "bar")
    val pull = remember { Animatable(0f, 0.2f) }
    val grown = remember { Animatable(0f, 0.001f) }
    var bars by remember { mutableStateOf<FloatArray?>(null) }
    /** Where the finger came down, or left: there the wave begins. */
    var grip by remember { mutableFloatStateOf(0.5f) }
    var over by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(down) {
        if (bars == null) return@LaunchedEffect
        if (down) grown.animateTo(1f, Springs.of(0.5f, 0.66f, 0.001f)) else {
            grown.animateTo(0f, Springs.of(0.34f, 0.9f, 0.002f))
            // Not before the line is thin again.
            delay(260)
            bars = null
        }
    }
    val last = remember { arrayOf(0f..0f) }
    if (marks != null) last[0] = marks
    val part = last[0]
    val shine by animateFloatAsState(if (marks != null) 1f else 0f, fade(), label = "marks")
    LaunchedEffect(over, down) { if (down) pull.snapTo(over) else pull.animateTo(0f, Springs.of(0.36f, 0.6f, 0.2f)) }
    val now by rememberUpdatedState(value); val shape by rememberUpdatedState(wave); val tell by rememberUpdatedState(hold); val go by rememberUpdatedState(moved); val stop by rememberUpdatedState(ended)
    Spacer(modifier.fillMaxWidth().height(28.dp)
        .then(if (!enabled) Modifier else Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val finger = awaitFirstDown()
                // Nothing around it may move too.
                finger.consume()
                val from = now().coerceIn(0f, 1f)
                var at = from
                var far = 0f
                var isDone = false
                try {
                    grip = from
                    if (bars == null) bars = shape()?.takeIf { it.isNotEmpty() }
                    tell(from)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == finger.id } ?: break
                        far += change.positionChange().x
                        change.consume()
                        if (!change.pressed) break
                        // The bar moves with the finger, it doesn't jump to it.
                        val aim = from + far / size.width
                        val new = aim.coerceIn(0f, 1f)
                        if ((new == 0f || new == 1f) && at != new) Feel.tick()
                        val beyond = (aim - new) * size.width / density
                        val give = 34 * (1 - 1 / (abs(beyond) / 90 + 1))
                        over = if (beyond < 0) -give else give
                        if (at != new) { at = new; tell(new); go(new) }
                    }
                    isDone = true
                    grip = at
                    stop(at)
                } finally { over = 0f; tell(null); if (!isDone) grip = at }
            }
        })
        .drawWithContent { drawContent(); if (shine > 0f) marks(part, shine) }
        .graphicsLayer {
            val far = pull.value
            scaleX = 1 + abs(far) * density / size.width.coerceAtLeast(1f) + 0.018f * touch
            scaleY = 1 - abs(far) / 130
            transformOrigin = TransformOrigin(if (abs(far) < 0.01f) 0.5f else if (far > 0) 0f else 1f, 0.5f)
        }
        .drawBehind {
            val shown = (held ?: value()).coerceIn(0f, 1f)
            val done = size.width * shown
            val light = touch.coerceIn(0f, 1f)
            val full = Color.White.copy(mix(0.78f, 1f, light))
            val rest = Color.White.copy(mix(0.2f, 0.28f, light))
            bars?.let { return@drawBehind waveform(it, grown.value, grip, done, full, rest) }
            val high = mix(LINE, 13f, touch).dp.toPx()
            val top = Offset(0f, center.y - high / 2)
            val round = CornerRadius(high / 2)
            drawRoundRect(rest, top, Size(size.width, high), round)
            if (done > 0) clipped(done) { drawRoundRect(full, top, Size(size.width, high), round) }
        })
}
private inline fun DrawScope.clipped(right: Float, block: DrawScope.() -> Unit) { drawContext.canvas.save(); drawContext.canvas.clipRect(0f, -size.height * 2, right, size.height * 3); block(); drawContext.canvas.restore() }

/** Two posts, and light between them. */
private fun DrawScope.marks(part: ClosedFloatingPointRange<Float>, shine: Float) {
    val from = part.start * size.width; val to = part.endInclusive * size.width
    fun bar(x: Float, wide: Float, high: Float, color: Color, light: Float) = drawRoundRect(color, Offset(x - wide / 2 * density, center.y - high / 2 * density), Size(wide * density, high * density), CornerRadius(wide / 2 * density), alpha = light * shine)
    fun post(x: Float) { bar(x, 6f, 21f, Color.Black, 0.22f); bar(x, 3f, 18f, Color.White, 1f) }
    if (to > from) { drawRect(Color.White, Offset(from, center.y - 6 * density), Size(to - from, 12 * density), 0.34f * shine); post(to) }
    post(from)
}

/** How thick the line is, and how far the loudest part goes above and below it. */
private const val LINE = 6.5f
private const val UP = 26f
private const val DOWN = 13f

/** A song as it looks when one sees its sound. [grown]: 0 is the line, 1 the whole wave. Springs may go a little further. */
private fun DrawScope.waveform(heights: FloatArray, grown: Float, grip: Float, done: Float, full: Color, rest: Color) {
    val step = size.width / heights.size
    val u = 1.dp.toPx()
    fun all(color: Color) {
        for (n in heights.indices) {
            val middle = (n + 0.5f) * step
            // The further away, the later it starts. All of them arrive together.
            val own = (grown * 1.7f - abs(middle / size.width - grip) * 0.7f).coerceIn(0f, maxOf(1f, grown))
            val calm = minOf(1f, own)
            val above = maxOf(1.2f, LINE / 2 + (UP * heights[n] - LINE / 2) * own) * u
            val below = maxOf(1.2f, LINE / 2 + (DOWN * heights[n] - LINE / 2) * own) * u
            val wide = step * (1 - 0.4f * calm)
            // The line has round ends of its own.
            val round = if (n == 0 || n == heights.lastIndex) maxOf(wide / 2 * calm, minOf(wide, LINE * u) / 2 * (1 - calm)) else wide / 2 * calm
            drawRoundRect(color, Offset(middle - wide / 2 - if (calm < 0.02f) 0.3f else 0f, center.y - above), Size(wide + if (calm < 0.02f) 0.6f else 0f, above + below), CornerRadius(round))
        }
    }
    all(rest)
    clipped(done) { all(full) }
}

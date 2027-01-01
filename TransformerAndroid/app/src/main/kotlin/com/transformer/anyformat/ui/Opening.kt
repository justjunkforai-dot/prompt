package com.transformer.anyformat.ui

import android.os.Build
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Wished
import kotlin.math.ln
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow

/** How the app opens: two streams flow in and become the T of the icon, and then one flies through it into the app. It never keeps a finger waiting: what's under it works from the start. */
object Opening {
    var isOver by mutableStateOf(!App.hasPhone); internal set
    /** Seconds since it began. */
    internal var time by mutableFloatStateOf(0f)
    /** The system has already shown the finished T, see values-v31. Then only the flight is left. */
    internal var hasSign = Build.VERSION.SDK_INT >= 31
    internal val comes get() = if (hasSign) 0.10f else 0.52f
    internal const val FLIES = 0.62f
    /** How far the flight is, from 0 to 1. */
    internal val flight get() = if (isOver) 1f else ((time - comes) / FLIES).coerceIn(0f, 1f)
    internal fun end() { isOver = true }
    /** For whoever wants to see it again. */
    fun again() { time = 0f; hasSign = false; isOver = false }
}

/** What's behind the T comes nearer while one flies through it. */
internal fun Modifier.opensUp(): Modifier = if (Opening.isOver) this else graphicsLayer { val near = 1 + 0.16f * (1 - Opening.flight).pow(2.4f); scaleX = near; scaleY = near }

@Composable fun OpeningLayer() {
    if (Opening.isOver) return
    LaunchedEffect(Unit) {
        evenIfStill {
            // The first pictures of an app take their time. It waits until they come quickly, but not for long.
            var last = withFrameNanos { it }; val begin = last; var quick = 0
            while (quick < 2 && last - begin < 450_000_000) { val now = withFrameNanos { it }; if (now - last < 40_000_000) quick++ else quick = 0; last = now }
            // And where drawing takes too long, the app is worth more than its opening.
            val late = last + ((Opening.comes + Opening.FLIES - Opening.time) * 2e9f).toLong()
            while (Opening.time < Opening.comes + Opening.FLIES) {
                val now = withFrameNanos { it }
                if (now > late) break
                // One that's late doesn't make it jump.
                Opening.time += ((now - last) / 1e9f).coerceAtMost(0.034f); last = now
            }
            Opening.end()
        }
    }
    val whole = remember { Path().apply { val other = Path().apply { addPath(Streams.edge); transform(Matrix().apply { translate(1024f, 0f); scale(-1f, 1f) }) }; op(Streams.edge, other, PathOperation.Union) } }
    val hole = remember { Path() }; val move = remember { Matrix() }; val frame = remember { Path() }; val seen = remember { Path() }
    Spacer(Modifier.fillMaxSize().smooth().drawBehind {
        val flight = Opening.flight
        if (Frames.still) { drawRect(Theme.ink, alpha = 1 - flight); return@drawBehind }
        // As large as the system shows it: 209 dp on a phone. A window on a PC has more room.
        val side = max(209.dp.toPx(), minOf(size.minDimension * 0.34f, 340.dp.toPx()))
        if (flight <= 0f) {
            drawRect(Theme.ink)
            val at = Offset((size.width - side) / 2, (size.height - side) / 2)
            if (Opening.hasSign) { if ("no-sign" !in Wished.all) streams(side, at); return@drawBehind }
            val part = (Opening.time / Opening.comes).coerceIn(0f, 1f)
            // One after the other, fast at first.
            fun come(from: Float) = (1 - (1 - ((part - from) / (1 - from)).coerceIn(0f, 1f)).pow(2.6f))
            val left = come(0f); val right = come(0.16f)
            val light = (part * 5).coerceAtMost(1f)
            drawCircle(Brush.radialGradient(listOf(Streams.cool[2].copy(0.30f * light), Color.Transparent), center, side * (0.4f + 0.5f * left)), side * (0.4f + 0.5f * left), center)
            return@drawBehind streams(side, at, left, right, light = light)
        }
        // A little back before the jump, and then faster and faster.
        val unit = side / 1024
        val end = max(size.width, size.height) / 2 / unit / 42
        val back = 1 - 0.10f * kotlin.math.sin((flight / 0.24f).coerceAtMost(1f) * Math.PI.toFloat())
        val grown = exp(ln(end) * ((flight - 0.16f) / 0.84f).coerceIn(0f, 1f).pow(1.9f)) * back
        val scale = unit * grown
        move.reset(); move.translate(center.x, center.y + (470 - 512) * unit); move.scale(scale, scale); move.translate(-512f, -470f)
        // The T becomes fifty times as large as the screen. Only what's on the screen of it is ever given to the graphics card, with a little more around it, so that the glow of the cut isn't seen.
        val more = 48.dp.toPx(); val low = center.y + (470 - 512) * unit
        frame.rewind(); frame.addRect(Rect((-more - center.x) / scale + 512, (-more - low) / scale + 470, (size.width + more - center.x) / scale + 512, (size.height + more - low) / scale + 470))
        seen.op(whole, frame, PathOperation.Intersect)
        hole.rewind(); hole.addPath(seen); hole.transform(move)
        val open = ((flight - 0.10f) / 0.30f).coerceIn(0f, 1f)
        // Everything but the T stays dark.
        hole.fillType = PathFillType.EvenOdd
        hole.addRect(Rect(-2f, -2f, size.width + 2, size.height + 2))
        if ("no-wall" !in Wished.all) drawPath(hole, Theme.ink)
        // The T itself turns from paint into glass.
        if (open < 1f && "no-sign" !in Wished.all) streams(side * grown, Offset(center.x - 512 * scale, center.y + (470 - 512) * unit - 470 * scale), light = 1 - soft(open))
        // And its edge glows in all its colours as it flies by.
        hole.rewind(); hole.addPath(seen); hole.transform(move)
        if ("no-rim" in Wished.all) return@drawBehind
        val rim = open * (1 - flight).pow(0.6f)
        val colors = Streams.cool.take(3) + Streams.warm.take(3).reversed()
        val brush = Brush.horizontalGradient(colors, center.x - 320 * scale.coerceAtMost(size.width / 300), center.x + 320 * scale.coerceAtMost(size.width / 300))
        for ((wide, light) in RIMS) drawPath(hole, brush, rim * light, Stroke(wide.dp.toPx()))
    })
}
private val RIMS = listOf(30f to 0.06f, 16f to 0.12f, 7f to 0.28f, 2.2f to 0.95f)

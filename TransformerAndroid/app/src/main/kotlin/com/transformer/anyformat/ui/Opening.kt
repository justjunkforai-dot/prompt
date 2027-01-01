package com.transformer.anyformat.ui

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.App
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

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
    val gate = remember { if (Build.VERSION.SDK_INT >= 33) runCatching { Gate() }.getOrNull() else null }
    val plain = remember { PlainGate() }
    Spacer(Modifier.fillMaxSize().smooth().drawWithCache {
        // As large as the system shows it: 209 dp on a phone. A window on a PC has more room.
        val side = max(209.dp.toPx(), minOf(size.minDimension * 0.34f, 340.dp.toPx()))
        // It's painted once. In the end it's half as large again, but by then it's nearly glass.
        val dots = (side * 1.25f).roundToInt().coerceIn(1, 1600)
        val sign = ImageBitmap(dots, dots).also { CanvasDrawScope().draw(this, LayoutDirection.Ltr, Canvas(it), Size(dots.toFloat(), dots.toFloat())) { streams(dots.toFloat()) } }
        fun DrawScope.sign(at: Offset, side: Float, light: Float = 1f) =
            withTransform({ translate(at.x, at.y); scale(side / dots, side / dots, Offset.Zero) }) { drawImage(sign, IntOffset.Zero, IntSize(dots, dots), alpha = light, filterQuality = FilterQuality.Medium) }
        onDrawBehind {
            val flight = Opening.flight
            if (Frames.still) { drawRect(Theme.ink, alpha = 1 - flight); return@onDrawBehind }
            if (flight <= 0f) {
                drawRect(Theme.ink)
                val at = Offset((size.width - side) / 2, (size.height - side) / 2)
                if (Opening.hasSign) return@onDrawBehind sign(at, side)
                val part = (Opening.time / Opening.comes).coerceIn(0f, 1f)
                // One after the other, fast at first.
                fun come(from: Float) = (1 - (1 - ((part - from) / (1 - from)).coerceIn(0f, 1f)).pow(2.6f))
                val left = come(0f); val right = come(0.16f)
                val light = (part * 5).coerceAtMost(1f)
                drawCircle(Brush.radialGradient(listOf(Streams.cool[2].copy(0.30f * light), Color.Transparent), center, side * (0.4f + 0.5f * left)), side * (0.4f + 0.5f * left), center)
                return@onDrawBehind streams(side, at, left, right, light = light)
            }
            // A little back before the jump, and then faster and faster.
            val unit = side / 1024
            val end = max(size.width, size.height) / 2 / unit / 42
            val back = 1 - 0.10f * kotlin.math.sin((flight / 0.24f).coerceAtMost(1f) * Math.PI.toFloat())
            val grown = exp(ln(end) * ((flight - 0.16f) / 0.84f).coerceIn(0f, 1f).pow(1.9f)) * back
            val scale = unit * grown
            // The T turns from paint into glass,
            val open = ((flight - 0.10f) / 0.30f).coerceIn(0f, 1f)
            val middle = Offset(center.x, center.y + (470 - 512) * unit)
            // everything but the T stays dark, and its edge glows in all its colours as it flies by.
            if (gate == null) plain.draw(this, middle, scale)
            if (open < 1f) sign(Offset(middle.x - 512 * scale, middle.y - 470 * scale), side * grown, 1 - soft(open))
            val rim = open * (1 - flight).pow(0.6f)
            if (gate == null) return@onDrawBehind plain.rim(this, scale, rim)
            if (Build.VERSION.SDK_INT >= 33) drawIntoCanvas { it.plain.drawRect(0f, 0f, size.width, size.height, gate.paint(middle, scale, 320 * scale.coerceAtMost(size.width / 300), rim, density)) }
        }
    })
}
private val colours = Streams.cool.take(3) + Streams.warm.take(3).reversed()

/** The wall with the T in it, worked out by the graphics card for each dot by itself: how far is it from the edge of the T? So it's equally sharp and equally quick, however large the T becomes. */
@RequiresApi(33) private class Gate {
    private val shader = RuntimeShader(CODE)
    private val paint = Paint()
    init {
        shader.setFloatUniform("ink", Theme.ink.red, Theme.ink.green, Theme.ink.blue)
        colours.forEachIndexed { n, color -> shader.setFloatUniform("c$n", color.red, color.green, color.blue) }
    }
    fun paint(middle: Offset, scale: Float, reach: Float, rim: Float, density: Float): Paint {
        shader.setFloatUniform("middle", middle.x, middle.y)
        shader.setFloatUniform("scale", scale)
        shader.setFloatUniform("reach", reach)
        shader.setFloatUniform("rim", rim)
        shader.setFloatUniform("u", density)
        paint.shader = shader
        return paint
    }
    private companion object {
        // The numbers are those of [Streams]: in from the side, around the corner and down, and the same from the other side.
        const val CODE = """
            uniform float2 middle;
            uniform float scale;
            uniform float reach;
            uniform float rim;
            uniform float u;
            uniform float3 ink;
            uniform float3 c0;
            uniform float3 c1;
            uniform float3 c2;
            uniform float3 c3;
            uniform float3 c4;
            uniform float3 c5;
            float line(float2 p) {
                p.x = 512.0 - abs(p.x - 512.0);
                float across = length(float2(p.x - clamp(p.x, 269.0, 322.0), p.y - 292.0));
                float down = length(float2(p.x - 512.0, p.y - clamp(p.y, 482.0, 739.0)));
                float2 q = p - float2(322.0, 482.0);
                float around = q.x > 0.0 && q.y < 0.0 ? abs(length(q) - 190.0) : 100000.0;
                return min(min(across, down), around);
            }
            half4 main(float2 p) {
                float d = (line((p - middle) / scale + float2(512.0, 470.0)) - 73.0) * scale;
                float wall = clamp(d + 0.5, 0.0, 1.0);
                float e = abs(d) / u;
                // A fine line, and light around it that gets weaker and weaker.
                float fine = clamp((1.3 - e) * u + 0.5, 0.0, 1.0);
                float glow = max(fine, 0.50 * exp(-e * e / 16.0) + 0.20 * exp(-e / 8.0)) * rim * clamp((40.0 - e) / 12.0, 0.0, 1.0);
                float x = clamp((p.x - middle.x) / reach * 0.5 + 0.5, 0.0, 1.0) * 5.0;
                float3 c = mix(c0, c1, clamp(x, 0.0, 1.0));
                c = mix(c, c2, clamp(x - 1.0, 0.0, 1.0));
                c = mix(c, c3, clamp(x - 2.0, 0.0, 1.0));
                c = mix(c, c4, clamp(x - 3.0, 0.0, 1.0));
                c = mix(c, c5, clamp(x - 4.0, 0.0, 1.0));
                // The line itself is nearly white, like a wire that glows.
                c = mix(c, float3(1.0), 0.35 * fine);
                float left = wall * (1.0 - glow);
                return half4(half3(c * glow + ink * left), glow + left);
            }
        """
    }
}

/** The same for phones on which the graphics card can't be told how: Android 12 and older. */
private class PlainGate {
    private val whole by lazy { Path().apply { val other = Path().apply { addPath(Streams.edge); transform(Matrix().apply { translate(1024f, 0f); scale(-1f, 1f) }) }; op(Streams.edge, other, PathOperation.Union) } }
    private val hole = Path(); private val frame = Path(); private val seen = Path()
    private val move = Matrix()
    fun draw(on: DrawScope, middle: Offset, scale: Float) = with(on) {
        // The T becomes fifty times as large as the screen. Only what's on the screen of it is ever given to the graphics card, with a little more around it, so that the glow of the cut isn't seen.
        val more = 48.dp.toPx()
        fun x(at: Float) = (at - middle.x) / scale + 512
        fun y(at: Float) = (at - middle.y) / scale + 470
        frame.rewind(); frame.addRect(Rect(x(-more), y(-more), x(size.width + more), y(size.height + more)))
        seen.op(whole, frame, PathOperation.Intersect)
        move.reset(); move.translate(middle.x, middle.y); move.scale(scale, scale); move.translate(-512f, -470f)
        hole.rewind(); hole.addPath(seen); hole.transform(move)
        hole.fillType = PathFillType.EvenOdd
        hole.addRect(Rect(-2f, -2f, size.width + 2, size.height + 2))
        drawPath(hole, Theme.ink)
    }
    fun rim(on: DrawScope, scale: Float, light: Float) = with(on) {
        hole.rewind(); hole.addPath(seen); hole.transform(move)
        val reach = 320 * scale.coerceAtMost(size.width / 300)
        val brush = Brush.horizontalGradient(colours, center.x - reach, center.x + reach)
        for ((wide, part) in RIMS) along(hole, brush, light * part, wide.dp.toPx())
    }
}
private val RIMS = listOf(30f to 0.06f, 16f to 0.12f, 7f to 0.28f, 2.2f to 0.95f)

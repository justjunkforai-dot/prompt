package com.transformer.anyformat.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform

/**
 * The sign of the app: two streams that become one T. It's the same shape as on the icon (see TransformerWindows/scripts/icon.js),
 * on a field of 1024 by 1024, out of straight lines and quarter circles.
 */
internal object Streams {
    private const val WIDE = 146f; private const val TOP = 292f; private const val ROUND = 190f; private const val LEFT = 269f; private const val LOW = 739f
    val cool = listOf(Color(0xFF35DBFF), Color(0xFF4F7BFF), Color(0xFF8B4DFF), Color(0xFFA24BFF))
    val warm = listOf(Color(0xFFFFA257), Color(0xFFFF4F8B), Color(0xFFC445DE), Color(0xFF8B4DFF))
    private fun brush(colors: List<Color>) = Brush.linearGradient(0f to colors[0], 0.41f to colors[1], 0.8f to colors[2], 1f to colors[3], start = Offset(196f, 260f), end = Offset(512f, 812f))
    private val coolBrush = brush(cool); private val warmBrush = brush(warm)

    /** The way of the left stream: in from the side, around the corner and down. */
    val line: Path = Path().apply { moveTo(LEFT, TOP); lineTo(512 - ROUND, TOP); arcTo(Rect(512 - 2 * ROUND, TOP, 512f, TOP + 2 * ROUND), -90f, 90f, false); lineTo(512f, LOW) }
    /** What the left stream covers once it's all there. */
    val edge: Path = Path().apply {
        val half = WIDE / 2; val x = 512 - ROUND; val y = TOP + ROUND
        fun around(at: Offset, radius: Float) = Rect(at, radius)
        moveTo(LEFT, TOP - half); lineTo(x, TOP - half); arcTo(around(Offset(x, y), ROUND + half), -90f, 90f, false); lineTo(512 + half, LOW)
        arcTo(around(Offset(512f, LOW), half), 0f, 180f, false); lineTo(512 - half, y); arcTo(around(Offset(x, y), ROUND - half), 0f, -90f, false); lineTo(LEFT, TOP + half)
        arcTo(around(Offset(LEFT, TOP), half), 90f, 180f, false); close()
    }
    private val measure by lazy { PathMeasure().apply { setPath(line, false) } }
    private fun piece(to: Path, from: Float, until: Float): Path { to.rewind(); measure.getSegment(measure.length * from, measure.length * until, to, true); return to }
    private val first = Path(); private val second = Path()

    /** [left] and [right] are how far each stream has come, [tail] what has already flown on. */
    fun DrawScope.draw(left: Float, right: Float, tail: Float, wide: Float, light: Float) {
        val round = Stroke(WIDE * wide, cap = StrokeCap.Round)
        if (left > tail) drawPath(if (left >= 1f && tail <= 0f) line else piece(first, tail, left), coolBrush, light, round)
        if (right <= tail) return
        val way = if (right >= 1f && tail <= 0f) line else piece(second, tail, right)
        // The shadow of the right one on the left one.
        if (left > 0.3f && wide == 1f) clipPath(edge) { scale(-1f, 1f, Offset(512f, 0f)) { for (more in shadows) drawPath(way, Color.Black, 0.10f * light, Stroke(WIDE + more, cap = StrokeCap.Round)) } }
        scale(-1f, 1f, Offset(512f, 0f)) { drawPath(way, warmBrush, light, round) }
    }
    private val shadows = floatArrayOf(84f, 60f, 38f, 18f)
}

/** Draws the sign in a square with this [side]. While it's coming, [left] and [right] say how far each stream is. */
internal fun DrawScope.streams(side: Float, at: Offset = Offset.Zero, left: Float = 1f, right: Float = 1f, tail: Float = 0f, wide: Float = 1f, light: Float = 1f) =
    withTransform({ translate(at.x, at.y); scale(side / 1024f, side / 1024f, Offset.Zero) }) { with(Streams) { draw(left, right, tail, wide, light) } }

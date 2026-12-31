package com.transformer.anyformat.ui

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import kotlin.math.cos
import kotlin.math.exp
import kotlinx.coroutines.delay

// Text that comes alive. The graphics chip moves the finished letters, so it's right in every script and never has to be laid out again.

/** Which song's name is new on screen. The same name turning up somewhere else later, like in the big player, just stands there. */
private object Newest {
    private var song = ""
    private var since = 0L
    fun rises(id: String): Boolean {
        val now = System.nanoTime()
        if (id != song) { song = id; since = now }
        return !Frames.still && now - since < 500_000_000
    }
}

/** Written from the right, like Arabic or Hebrew. The first letter decides. */
internal fun isFromTheRight(text: String): Boolean {
    val first = text.firstOrNull { it.isLetter() } ?: return false
    return Character.getDirectionality(first).let { it == Character.DIRECTIONALITY_RIGHT_TO_LEFT || it == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC }
}

/** Room around something for what spills over its edges, without moving anything else. */
internal fun Modifier.spilling(room: Dp, inside: Modifier): Modifier = layout { measurable, limits ->
    val more = room.roundToPx()
    val what = measurable.measure(limits.offset(2 * more, 2 * more).let { if (limits.hasBoundedWidth) it else Constraints(0, Constraints.Infinity, it.minHeight, it.maxHeight) })
    layout(what.width - 2 * more, what.height - 2 * more) { what.place(-more, -more) }
}.then(inside).padding(room)

/** The name of a song that just started rises letter by letter out of a blur. Older versions of Android let it rise in one piece. */
@Composable internal fun Modifier.rises(song: String, text: String, wait: Int = 0): Modifier {
    val part = remember(song, text) { Animatable(if (Newest.rises(song)) 0f else 1f, 0.0001f) }
    var isHere by remember(part) { mutableStateOf(part.value == 1f) }
    if (isHere) return this
    LaunchedEffect(part) { delay(wait.toLong()); part.animateTo(1f, tween(680, easing = LinearEasing)); isHere = true }
    val shader = remember { if (Build.VERSION.SDK_INT >= 33) RisingShader() else null }
    val right = remember(text) { isFromTheRight(text) }
    return spilling(16.dp, Modifier.graphicsLayer {
        val at = part.value
        if (Build.VERSION.SDK_INT >= 33 && shader != null) renderEffect = shader.effect(at, size.width, size.height, 16.dp.toPx(), density, right).asComposeRenderEffect() else {
            val own = (at / 0.7f).coerceAtMost(1f)
            alpha = (own * 2.2f).coerceAtMost(1f)
            translationY = (size.height - 32.dp.toPx()) * 0.6f * exp(-6 * own) * cos(5.5f * own)
        }
    })
}

@RequiresApi(33) private class RisingShader {
    private val shader = RuntimeShader(CODE)
    fun effect(part: Float, wide: Float, high: Float, room: Float, density: Float, right: Boolean): RenderEffect {
        shader.setFloatUniform("part", part)
        shader.setFloatUniform("room", room)
        shader.setFloatUniform("size", wide - 2 * room, high - 2 * room)
        shader.setFloatUniform("reach", 6 * density)
        shader.setFloatUniform("right", if (right) 1f else 0f)
        return RenderEffect.createRuntimeShaderEffect(shader, "text")
    }
    private companion object {
        // Each letter takes a bit more than half of the time, the last one ends with the end.
        const val CODE = """
            uniform shader text;
            uniform float part;
            uniform float room;
            uniform float2 size;
            uniform float reach;
            uniform float right;
            half4 main(float2 p) {
                float along = clamp((p.x - room) / size.x, 0.0, 1.0);
                along = mix(along, 1.0 - along, right);
                float own = clamp((part - 0.42 * along) / 0.58, 0.0, 1.0);
                if (own <= 0.0) return half4(0.0);
                float away = exp(-6.0 * own) * cos(5.5 * own);
                float2 at = float2(p.x, p.y - size.y * 0.6 * away);
                float far = (1.0 - own) * reach;
                half4 sum = text.eval(at) * 2.0;
                for (int n = 0; n < 12; n++) {
                    float turn = float(n) * 2.39996, r = far * sqrt((float(n) + 0.5) / 12.0);
                    sum += text.eval(at + float2(cos(turn), sin(turn)) * r);
                }
                return sum / 14.0 * min(1.0, own * 2.2);
            }
        """
    }
}

/** Light that runs through a line of lyrics when its turn comes. The front of it glows. */
@RequiresApi(33) internal class SweepShader {
    private val shader = RuntimeShader(CODE)
    private val edges = FloatArray(16)

    /** Tells it where the rows of the text are. [room] is the space around it. */
    fun fit(text: TextLayoutResult, room: Float, density: Float, right: Boolean) {
        val rows = minOf(8, text.lineCount)
        for (n in 0 until rows) { edges[2 * n] = text.getLineLeft(n); edges[2 * n + 1] = maxOf(text.getLineRight(n), text.getLineLeft(n) + 1) }
        shader.setFloatUniform("edges", edges)
        shader.setFloatUniform("rows", rows.toFloat())
        shader.setFloatUniform("row", text.size.height / text.lineCount.toFloat())
        shader.setFloatUniform("room", room)
        shader.setFloatUniform("reach", 10 * density)
        shader.setFloatUniform("right", if (right) 1f else 0f)
        shader.setFloatUniform("rest", REST)
    }
    fun effect(part: Float): RenderEffect {
        shader.setFloatUniform("front", part * 1.34f)
        return RenderEffect.createRuntimeShaderEffect(shader, "text")
    }
    private companion object {
        /** How bright the words are that the light hasn't reached: as bright as the lines next to them. */
        const val REST = 0.39f
        const val CODE = """
            uniform shader text;
            uniform float2 edges[8];
            uniform float rows;
            uniform float row;
            uniform float room;
            uniform float reach;
            uniform float right;
            uniform float front;
            uniform float rest;
            half4 main(float2 p) {
                float number = clamp(floor((p.y - room) / row), 0.0, rows - 1.0);
                float2 edge = edges[0];
                for (int n = 1; n < 8; n++) { if (float(n) == number) edge = edges[n]; }
                float along = clamp((p.x - room - edge.x) / (edge.y - edge.x), 0.0, 1.0);
                along = mix(along, 1.0 - along, right);
                float reached = (front - (number + along) / rows) / 0.34;
                half4 c = text.eval(p);
                if (reached <= 0.0) return c * half(rest);
                if (reached >= 1.0) return c;
                c *= half(mix(rest, 1.0, reached * reached * (3.0 - 2.0 * reached)));
                half glow = 0.0;
                for (int n = 0; n < 14; n++) {
                    float turn = float(n) * 2.39996, r = reach * sqrt((float(n) + 0.5) / 14.0);
                    glow += text.eval(p + float2(cos(turn), sin(turn)) * r).a;
                }
                glow = glow / 14.0 * half(0.9 * (1.0 - reached) * min(1.0, reached * 6.0));
                return c + half4(glow) * (1.0 - c.a);
            }
        """
    }
}

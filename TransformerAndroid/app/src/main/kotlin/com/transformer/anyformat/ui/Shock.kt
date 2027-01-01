package com.transformer.anyformat.ui

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import kotlin.math.hypot
import kotlin.math.max

/** A wave that runs through everything on the screen, as if the whole app was the surface of a lake. It bends what it passes, takes its colours apart a little, and carries light. */
object Shock {
    internal class Wave(val at: Offset, val color: Color, val power: Float)
    internal var wave by mutableStateOf<Wave?>(null)
    /** [at] is a place in the window. 1 is a strong one. */
    fun from(at: Offset, color: Color = Color.White, power: Float = 1f) { if (!Frames.still && !isHard && Build.VERSION.SDK_INT >= 33) wave = Wave(at, color, power) }
    const val LONG = 900
    /** It took too long to draw one. */
    internal var isHard = false
}

/** For what's under everything: the waves run through it. While there are none it costs nothing. */
@Composable internal fun Modifier.hasWaves(): Modifier {
    if (Build.VERSION.SDK_INT < 33) return this
    val shader = remember { runCatching { WaveShader() }.getOrNull() } ?: return this
    val part = remember { mutableFloatStateOf(0f) }
    val wave = Shock.wave
    LaunchedEffect(wave) {
        if (wave == null) return@LaunchedEffect
        var count = 0
        val begin = withFrameNanos { it }
        do {
            val age = (withFrameNanos { it } - begin) / 1_000_000
            part.floatValue = (age.toFloat() / Shock.LONG).coerceAtMost(1f); count++
            // A computer without a graphics card has better things to do.
            if (age > 300 && count < 9) { Shock.isHard = true; break }
        } while (age < Shock.LONG)
        part.floatValue = 0f
        if (Shock.wave === wave) Shock.wave = null
    }
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    return onPlaced { place[0] = it }.then(if (wave != null) Modifier.smooth() else Modifier).graphicsLayer {
        val now = wave
        val at = part.floatValue
        if (now != null && at < 1f && size.width > 0) renderEffect = shader.effect(at, place[0]?.takeIf { it.isAttached }?.windowToLocal(now.at) ?: now.at, size.width, size.height, now.color, now.power, density).asComposeRenderEffect()
    }
}

@RequiresApi(33) private class WaveShader {
    private val shader = RuntimeShader(CODE)
    fun effect(part: Float, at: Offset, wide: Float, high: Float, color: Color, power: Float, density: Float): RenderEffect {
        // As far as the corner that's the farthest away.
        val far = hypot(max(at.x, wide - at.x), max(at.y, high - at.y))
        val run = 1 - (1 - part) * (1 - part)
        val high2 = power * (1 - part) * (1 - part) * minOf(1f, part / 0.06f)
        shader.setFloatUniform("size", wide, high)
        shader.setFloatUniform("at", at.x, at.y)
        shader.setFloatUniform("front", run * far * 1.12f)
        shader.setFloatUniform("wide", (54 + 70 * part) * density)
        shader.setFloatUniform("bend", 26 * density * high2)
        shader.setFloatUniform("light", color.red * high2, color.green * high2, color.blue * high2)
        return RenderEffect.createRuntimeShaderEffect(shader, "content")
    }
    private companion object {
        const val CODE = """
            uniform shader content;
            uniform float2 size;
            uniform float2 at;
            uniform float front;
            uniform float wide;
            uniform float bend;
            uniform float3 light;
            half4 main(float2 p) {
                float2 away = p - at;
                float far = length(away);
                float x = (far - front) / wide;
                // Before the front nothing has happened yet, and far behind it the lake is calm again.
                if (x > 2.6 || x < -5.0) return content.eval(p);
                float crest = exp(-x * x);
                float trail = x < 0.0 ? 0.34 * exp(x * 0.9) * sin(x * 3.4) : 0.0;
                float slope = (-x * crest * 2.0 + trail) * bend;
                float2 way = away / max(far, 1.0) * slope;
                float2 low = float2(0.5), top = size - 0.5;
                half4 middle = content.eval(clamp(p + way, low, top));
                half4 c = middle;
                c.r = content.eval(clamp(p + way * 1.34, low, top)).r;
                c.b = content.eval(clamp(p + way * 0.66, low, top)).b;
                float shine = crest * 0.20 + max(0.0, -x) * crest * 0.34;
                c.rgb = c.rgb + half3(light * shine) * c.a;
                return half4(clamp(c.rgb, 0.0, 1.0), c.a);
            }
        """
    }
}

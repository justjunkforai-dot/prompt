package com.transformer.anyformat.ui

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/** What can be seen through glass. Whatever is drawn with [glassSource] ends up in here; glass has to lie outside of it. */
class GlassSource internal constructor(internal val layer: GraphicsLayer) { internal var origin by mutableStateOf(Offset.Zero) }

/** The pane of the screen that glass inside this tree looks at. */
val LocalGlass = compositionLocalOf<GlassSource?> { null }

@Composable fun rememberGlassSource(): GlassSource { val layer = rememberGraphicsLayer(); return remember(layer) { GlassSource(layer) } }

fun Modifier.glassSource(source: GlassSource): Modifier = onGloballyPositioned { source.origin = it.positionInWindow() }.drawWithContent {
    source.layer.record { this@drawWithContent.drawContent() }
    drawLayer(source.layer)
}

/** Floating controls: real glass, which blurs what's behind it and bends it at the rim. Older phones get a dark pane. [smoked] keeps white text readable on something bright. */
fun Modifier.glass(radius: Dp = 22.dp, smoked: Boolean = false, tint: Color = Color.Unspecified): Modifier = composed {
    val shape = RoundedCornerShape(radius)
    val source = LocalGlass.current
    val veil = if (tint != Color.Unspecified) tint else if (smoked) Color(0xFF101114).copy(alpha = 0.72f) else Color(0xFF1C1D21).copy(alpha = 0.42f)
    if (source == null || Build.VERSION.SDK_INT < 31) return@composed clip(shape).background(if (smoked) Color(0xF0141519) else Color(0xE61C1D21)).border(0.7.dp, Theme.edge, shape)
    val pane = rememberGraphicsLayer()
    val density = LocalDensity.current
    var place by remember { mutableStateOf(Offset.Zero) }
    val corner = with(density) { radius.toPx() }
    val blur = with(density) { (if (smoked) 26.dp else 18.dp).toPx() }
    val lens = remember { if (Build.VERSION.SDK_INT >= 33) Lens() else null }
    this.onGloballyPositioned { place = it.positionInWindow() }
        .clip(shape)
        .drawBehind {
            if (size.width < 1 || size.height < 1) return@drawBehind
            pane.renderEffect = (if (Build.VERSION.SDK_INT >= 33 && lens != null) lens.effect(size, corner, blur, density.density) else RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)).asComposeRenderEffect()
            val shift = source.origin - place
            pane.record(size = IntSize(size.width.toInt(), size.height.toInt())) {
                drawRect(Theme.ink)
                translate(shift.x, shift.y) { drawLayer(source.layer) }
            }
            drawLayer(pane)
            drawRect(veil)
        }
        .border(0.7.dp, Theme.edge, shape)
}

/** The rim of thick glass: what's behind it is pulled inwards, more and more towards the edge, and catches some light. */
@RequiresApi(33) private class Lens {
    private val shader = RuntimeShader(CODE)
    private var known: Triple<Size, Float, Float>? = null
    private var effect: RenderEffect? = null

    fun effect(size: Size, radius: Float, blur: Float, density: Float): RenderEffect {
        val wanted = Triple(size, radius, blur)
        effect?.let { if (known == wanted) return it }
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("radius", minOf(radius, size.minDimension / 2))
        shader.setFloatUniform("rim", 16f * density)
        known = wanted
        return RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"), RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)).also { effect = it }
    }

    private companion object {
        const val CODE = """
            uniform shader content;
            uniform float2 size;
            uniform float radius;
            uniform float rim;
            half4 main(float2 p) {
                float2 middle = size * 0.5, side = sign(p - middle), q = abs(p - middle) - middle + radius;
                float inside = -(length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius);
                float near = clamp(1.0 - inside / rim, 0.0, 1.0);
                float2 out_ = q.x > 0.0 && q.y > 0.0 ? normalize(q) : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
                float2 from = p - side * out_ * near * near * near * rim * 1.7;
                half4 c = content.eval(clamp(from, float2(0.5), size - 0.5));
                float light = near * near * near * max(0.0, dot(side * out_, normalize(float2(-0.6, -1.0))));
                float shade = near * near * max(0.0, dot(side * out_, normalize(float2(0.6, 1.0))));
                float grey = dot(c.rgb, half3(0.3, 0.59, 0.11));
                c.rgb = mix(half3(grey), c.rgb, 1.35) + light * 0.20 + shade * 0.05;
                return half4(clamp(c.rgb, 0.0, 1.0), 1.0);
            }
        """
    }
}

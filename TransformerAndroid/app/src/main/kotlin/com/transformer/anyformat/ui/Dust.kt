package com.transformer.anyformat.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import com.transformer.anyformat.core.App
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What's removed turns to dust, and the wind takes it. */
object Dust {
    internal class Thing(val layer: GraphicsLayer) { var place: LayoutCoordinates? = null; /** Its dust is there instead. */ var isGone by mutableStateOf(false) }
    private val things = HashMap<Any, Thing>()
    internal fun knows(id: Any, thing: Thing) { things[id] = thing }
    internal fun forgets(id: Any, thing: Thing) { if (things[id] === thing) things.remove(id) }
    private const val MOST = 9
    /** So long the dust has the place for itself before the rest closes up. */
    private const val GAP = 420L
    private const val LONG = 0.95f

    /** Those that can be seen turn to dust. As soon as there's room to close, it [removes] them for real; that happens in any case. */
    fun away(ids: Collection<Any>, removes: () -> Unit) {
        val seen = if (Frames.still || Build.VERSION.SDK_INT < 33) emptyList() else ids.mapNotNull { things[it] }.filter { it.place?.isAttached == true && it.layer.size.width > 0 }.take(MOST)
        if (seen.isEmpty()) return removes()
        App.scope.launch(Dispatchers.Main) {
            val clouds = ArrayList<Act>()
            try {
                withTimeoutOrNull(160) {
                    for ((n, thing) in seen.withIndex()) {
                        val at = thing.place?.takeIf { it.isAttached }?.localToWindow(Offset.Zero) ?: continue
                        clouds += Act(thing.layer.toImageBitmap().asAndroidBitmap(), at, n * 0.045f)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { /* then it just goes away */ } finally {
                clouds.forEach(Air::put)
                if (clouds.isNotEmpty()) { seen.take(clouds.size).forEach { it.isGone = true }; delay(GAP) }
                removes()
                // If it's still there, or there again, one wants to see it.
                if (clouds.isNotEmpty()) { delay(600); seen.forEach { it.isGone = false } }
            }
        }
    }

    internal class Act(picture: Bitmap, private val at: Offset, private val pause: Float) : Air.Act(LONG + pause) {
        private val wide = picture.width.toFloat(); private val high = picture.height.toFloat()
        private val shader = if (Build.VERSION.SDK_INT >= 33) DustShader(picture) else null
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val box = RectF()
        override fun draw(canvas: Canvas, time: Float, u: Float) {
            if (Build.VERSION.SDK_INT < 33 || shader == null) return
            canvas.save()
            canvas.translate(at.x, at.y)
            // Until it's its turn, it lies there as if nothing had happened.
            paint.shader = shader.at((time - pause).coerceAtLeast(0f) / LONG, wide, high, u)
            box.set(-40 * u, -170 * u, wide + 200 * u, high + 40 * u)
            canvas.drawRect(box, paint)
            canvas.restore()
        }
    }
}

/** Something that can turn to dust, see [Dust.away]. */
@Composable fun Modifier.canCrumble(id: Any): Modifier {
    if (Build.VERSION.SDK_INT < 33) return this
    val layer = rememberGraphicsLayer()
    val thing = remember(layer) { Dust.Thing(layer) }
    DisposableEffect(id, thing) { Dust.knows(id, thing); onDispose { Dust.forgets(id, thing) } }
    return onPlaced { thing.place = it }.drawWithContent {
        // The system keeps what was drawn as a list of steps. Nothing is drawn twice.
        layer.record { this@drawWithContent.drawContent() }
        if (!thing.isGone) drawLayer(layer)
    }
}

@RequiresApi(33) private class DustShader(picture: Bitmap) {
    private val shader = RuntimeShader(CODE)
    private val seed = Random.nextFloat() * 50
    init { shader.setInputShader("content", BitmapShader(picture, Shader.TileMode.DECAL, Shader.TileMode.DECAL)) }
    fun at(part: Float, wide: Float, high: Float, u: Float): RuntimeShader {
        shader.setFloatUniform("part", part)
        shader.setFloatUniform("size", wide, high)
        shader.setFloatUniform("grain", 2.2f * u)
        shader.setFloatUniform("unit", u)
        shader.setFloatUniform("seed", seed)
        return shader
    }
    private companion object {
        // Each grain belongs to one of several winds. So for each place it's enough to ask each wind which grain it would have brought here.
        const val CODE = """
            uniform shader content;
            uniform float part;
            uniform float2 size;
            uniform float grain;
            uniform float unit;
            uniform float seed;
            float chance(float2 p) {
                float2 q = fract(p * float2(0.1031, 0.1030) + 0.137);
                q += dot(q, q.yx + 33.33);
                return fract((q.x + q.y) * q.x);
            }
            float noise(float2 p) {
                float2 i = floor(p), f = fract(p);
                float2 u = f * f * (3.0 - 2.0 * f);
                return mix(mix(chance(i), chance(i + float2(1.0, 0.0)), u.x), mix(chance(i + float2(0.0, 1.0)), chance(i + float2(1.0, 1.0)), u.x), u.y) * 2.0 - 1.0;
            }
            half4 main(float2 p) {
                half4 sum = half4(0.0);
                for (int n = 0; n < 6; n++) {
                    float k = float(n);
                    // It begins on the right and eats its way to the left.
                    float2 from = p;
                    float own = 0.0;
                    for (int again = 0; again < 2; again++) {
                        float along = clamp(from.x / size.x, 0.0, 1.0);
                        float edge = noise(float2(from.y / (26.0 * unit) + seed, 3.0)) * 0.06;
                        own = clamp((part * 1.5 - (1.0 - along) * 0.5 + edge - k * 0.02) / 1.0, 0.0, 1.0);
                        float push = own * own;
                        float2 wind = float2((40.0 + 24.0 * k) * push, -(26.0 + 20.0 * mod(k * 2.0, 5.0)) * push) * unit;
                        float2 whirl = float2(noise(p / (34.0 * unit) + seed + k * 7.0), noise(p / (34.0 * unit) - seed + k * 5.0)) * 30.0 * push * unit;
                        from = p - wind - whirl;
                    }
                    float2 cell = floor(from / grain);
                    if (floor(chance(cell + seed) * 6.0) != k) continue;
                    float2 middle = (cell + 0.5) * grain;
                    float left = 1.0 - own;
                    // First whole, then round, then gone.
                    float round = own <= 0.0 ? 1.0 : clamp((grain * (0.35 + 0.55 * left) * (1.0 - 0.6 * own) - length(from - middle)) / (0.5 * unit) + 0.5, 0.0, 1.0);
                    half4 c = content.eval(own <= 0.0 ? from : middle);
                    float glow = own * left * 1.3;
                    c.rgb = c.rgb + half3(glow) * c.a * 0.5;
                    sum += c * (round * left * left * (3.0 - 2.0 * left));
                }
                return half4(clamp(sum.rgb, 0.0, 1.0), clamp(sum.a, 0.0, 1.0));
            }
        """
    }
}

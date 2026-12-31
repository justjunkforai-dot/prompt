package com.transformer.anyformat.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import kotlin.math.exp
import kotlin.math.pow
import kotlin.random.Random

/** Covers that behave like liquid glass: a new one flows over the old one, and a finger leaves rings like on water. It's drawn by the graphics chip, and only while something moves. */
@RequiresApi(33) internal class Liquid {
    private class Drop(val x: Float, val y: Float, val strength: Float) { var start = 0L }
    private var shader = RuntimeShader(CODE)
    /** For when a cover comes while another one is still on its way: what can be seen then stays as it is in here, and the next one flows over it. */
    private var spare = RuntimeShader(CODE)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val drops = ArrayList<Drop>(MOST)
    private val places = FloatArray(MOST * 4)

    private var old: Shader? = null
    private var new: Shader? = null
    private var start = 0L
    private var seed = 0f
    /** Which way the front runs, and where the lamp is: 1 is to the left. */
    private var side = 1f
    private var melts = false
    /** What it flows over is a picture of an earlier melting. One of those is enough. */
    private var isDeep = false
    private var last = 0L
    val isMelting: Boolean get() = melts
    val isRunning: Boolean get() = melts || drops.isNotEmpty()

    /** The new cover flows over the old one, or over whatever can be seen right now. */
    fun melt(from: Shader, to: Shader, way: Float) {
        var under = from
        val fresh = new
        if (melts && !isDeep) { val still = shader; tell(last); shader = spare; spare = still; under = still; isDeep = true } else { if (melts && fresh != null) under = fresh; isDeep = false }
        drops.clear()
        old = under; new = to
        side = if (way < 0) -1f else 1f
        seed = Random.nextFloat() * 40
        start = 0
        melts = true
    }

    /** Rings from where the finger was. The place goes from 0 to 1, down and to the right. */
    fun ripple(on: Shader, x: Float, y: Float, strength: Float) {
        if (!melts) { old = on; new = on }
        if (drops.size >= MOST) drops.removeAt(0)
        drops += Drop(x, y, strength)
    }

    /** Moves on. False when nothing but the new cover is left. */
    fun step(now: Long): Boolean {
        last = now
        if (melts && start == 0L) start = now
        for (i in drops.indices.reversed()) { val drop = drops[i]; if (drop.start == 0L) drop.start = now; if (now - drop.start >= DROP * 1e9) drops.removeAt(i) }
        if (melts && now - start >= MELT * 1e9) { melts = false; isDeep = false; old = new }
        if (!isRunning) rest()
        return isRunning
    }

    /** Everything is where it should end up. */
    fun rest() { melts = false; isDeep = false; drops.clear(); old = null; new = null; side = 1f }

    fun draw(canvas: Canvas, size: Float, corner: Float) {
        old ?: return
        shader.setFloatUniform("size", size)
        tell(last)
        paint.shader = shader
        canvas.drawRoundRect(0f, 0f, size, size, corner, corner, paint)
    }

    /** Drawn once out of sight: the graphics chip needs a moment to learn it. */
    fun warm(canvas: Canvas, any: Shader) {
        shader.setInputShader("old", any); shader.setInputShader("fresh", any)
        shader.setFloatUniform("size", 100f)
        shader.setFloatUniform("swell", 0f)
        shader.setFloatUniform("count", 0f)
        paint.shader = shader
        canvas.drawRoundRect(20f, 20f, 24f, 24f, 1f, 1f, paint)
    }

    /** What the shader has to know, see there. */
    private fun tell(now: Long) {
        shader.setInputShader("old", old ?: return); shader.setInputShader("fresh", new ?: return)
        shader.setFloatUniform("side", side)
        if (melts) {
            val time = if (start == 0L) 0f else (now - start) / 1e9f
            val part = (time / MELT).coerceIn(0f, 1f)
            val run = 1 - (1 - part).pow(1.4f)
            shader.setFloatUniform("front", -0.33f + 1.72f * run)
            shader.setFloatUniform("time", time)
            shader.setFloatUniform("seed", seed)
            shader.setFloatUniform("swell", soft(part / 0.10f) * (1 - soft((part - 0.72f) / 0.28f)))
            shader.setFloatUniform("moved", 0.10f * run, 0.20f * (1 - soft(part)))
        } else shader.setFloatUniform("swell", -1f)
        shader.setFloatUniform("count", drops.size.toFloat())
        for (n in drops.indices) {
            val drop = drops[n]
            val age = if (drop.start == 0L) 0f else (now - drop.start) / 1e9f
            places[n * 4] = drop.x; places[n * 4 + 1] = drop.y; places[n * 4 + 2] = age
            places[n * 4 + 3] = drop.strength * 0.095f * exp(-age * 2.1f) * soft(age / 0.07f) * (1 - soft((age - 1.35f) / (DROP - 1.35f)))
        }
        shader.setFloatUniform("drops", places)
    }

    companion object {
        const val MELT = 0.95f
        const val DROP = 1.75f
        private const val MOST = 6

        // front: where the liquid's front is. side: which way it runs. swell: how high the wave is (below 0: none). moved: how far the old cover moved, and how far the new one still has to.
        // drops: x, y, age, strength.
        private const val CODE = """
            uniform shader old;
            uniform shader fresh;
            uniform float size;
            uniform float front;
            uniform float side;
            uniform float time;
            uniform float seed;
            uniform float swell;
            uniform float2 moved;
            uniform float count;
            uniform float4 drops[6];

            float chance(float2 p) {
                float2 q = fract(p * float2(0.1031, 0.1030) + 0.137);
                q += dot(q, q.yx + 33.33);
                return fract((q.x + q.y) * q.x);
            }
            float noise(float2 p) {
                float2 i = floor(p), f = fract(p);
                float2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
                float low = mix(chance(i), chance(i + float2(1.0, 0.0)), u.x);
                float high = mix(chance(i + float2(0.0, 1.0)), chance(i + float2(1.0, 1.0)), u.x);
                return mix(low, high, u.y) * 2.0 - 1.0;
            }
            // How far a place is in front of the liquid. Negative: it's covered already.
            float ahead(float2 uv) {
                float along = side > 0.0 ? 1.0 - uv.x : uv.x;
                float lobes = sin(uv.y * 5.4 + seed + time * 2.4) * 0.060 + noise(float2(uv.y * 2.3 + seed, time * 0.9)) * 0.115;
                float folds = noise(float2(uv.y * 4.6 + seed + 7.0, along * 1.6 - time * 1.3 + 9.0)) * 0.045;
                return along - front + lobes + folds + (uv.y - 0.5) * 0.10;
            }
            // How high the liquid stands: a steep lip in front, a long back, small waves behind.
            float height(float d) {
                float lip = d / 0.060, back = d / 0.125;
                float body = d > 0.0 ? exp(-lip * lip) : exp(-back * back);
                float after = d < 0.0 ? (1.0 - cos(d * 30.0)) * exp(d * 5.5) * 0.13 : 0.0;
                return body + after;
            }
            half4 main(float2 p) {
                float2 uv = p / size, slope = float2(0.0);
                float covered = 0.0, shadow = 0.0, lipped = 0.0, line = 0.0;
                float2 oldShift = float2(0.0), freshShift = float2(0.0);
                if (swell >= 0.0) {
                    float d = ahead(uv), e = 0.003;
                    float here = height(d);
                    float right = height(ahead(uv + float2(e, 0.0))), below = height(ahead(uv + float2(0.0, e)));
                    slope = float2(right - here, below - here) / e * swell;
                    covered = 1.0 - smoothstep(-0.0035, 0.0035, d);
                    float behind = max(d, 0.0) / 0.10;
                    shadow = exp(-behind * behind) * (1.0 - covered) * swell;
                    lipped = here * shadow;
                    float thin = (d + 0.004) / 0.0055;
                    line = exp(-thin * thin) * swell;
                    oldShift.x = side * moved.x;
                    freshShift.x = -side * moved.y;
                }
                float2 tilt = slope * 0.085;
                // Rings from where a finger was.
                for (int n = 0; n < 6; n++) {
                    if (float(n) >= count) break;
                    float4 drop = drops[n];
                    float2 away = uv - drop.xy;
                    float far = length(away) + 0.0001, age = drop.z;
                    float x = far - age * 0.62;
                    float width = 0.075 + age * 0.05;
                    float behind = x < 0.0 ? width * 2.4 : width;
                    float hull = exp(-(x * x) / (behind * behind));
                    float wave = 58.0 - age * 14.0;
                    float inside = smoothstep(0.0, 0.05, far);
                    float rise = (-sin(x * wave) * wave - cos(x * wave) * 2.0 * x / (behind * behind)) * hull;
                    float2 push = away / far * rise * drop.w * inside;
                    slope += push;
                    tilt += push * (0.15 + age * 0.16);
                }
                // Glass: it bends what's behind it, and every colour a little differently.
                float2 bend = -slope * 0.0062;
                bend *= 0.16 / (0.16 + length(bend));
                float2 oldAt = uv + oldShift + bend, freshAt = uv + freshShift + bend, split = bend * 0.075;
                float3 after = float3(fresh.eval((freshAt - split) * size).r, fresh.eval(freshAt * size).g, fresh.eval((freshAt + split) * size).b);
                float3 colour = after;
                if (covered < 1.0) {
                    float3 before = float3(old.eval((oldAt - split) * size).r, old.eval(oldAt * size).g, old.eval((oldAt + split) * size).b);
                    // The lip is clear: what's coming shines through it already.
                    before = mix(before * (1.0 - 0.30 * shadow), after, lipped * 0.42);
                    colour = mix(before, after, covered);
                }
                // Light on its surface: a lamp where it's going, and a weaker one behind.
                float3 up = normalize(float3(-tilt, 1.0));
                float2 lamp = float2(side > 0.0 ? -0.82 : 0.82, -0.57);
                float facing = dot(up.xy, lamp), across = dot(up.xy, float2(-lamp.y, lamp.x)) / 0.55;
                float near = (facing - 0.50) / 0.075, gentle = max(facing, 0.0), beyond = max(-facing - 0.18, 0.0);
                float glint = exp(-near * near) * exp(-across * across) * 0.82 + beyond * beyond * 0.55;
                float rim = 1.0 - up.z;
                colour *= 1.0 + facing * 0.18;
                colour += (float3(1.0) - colour) * min(glint + gentle * gentle * 0.20 + rim * rim * 0.10 + line * 0.30, 1.0);
                return half4(half3(clamp(colour, 0.0, 1.0)), 1.0);
            }
        """
    }
}

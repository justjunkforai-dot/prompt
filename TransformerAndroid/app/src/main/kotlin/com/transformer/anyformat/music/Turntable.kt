package com.transformer.anyformat.music

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.provider.Settings
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withRotation
import com.transformer.anyformat.R
import com.transformer.anyformat.core.App
import com.transformer.anyformat.ui.Levels
import com.transformer.anyformat.ui.Pressing
import com.transformer.anyformat.ui.Record
import kotlin.math.roundToInt
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The record player on the home screen. Nobody can move anything in a widget, but its layouts can: each way of moving has one of its own, and as long as the same one
 *  is used, the home screen goes on turning by itself, at its full speed, while pictures and words in it change. So what's remembered here is how everything moves right now. */
internal class Turntable(private val clock: () -> Long = SystemClock::elapsedRealtime) {
    /** [next] and [again] look the same. There are two of them, because only another layout begins anew. */
    @Suppress("EnumEntryName") enum class Way { still, rest, play, next, again }
    /** One moment of it. All pictures are squares of the same place, one over the other. [hand] is which of the arms is in sight: each has another way to go. [lies] is how
     *  the record is turned in its picture. */
    class Look(val way: Way, val disc: Bitmap, val old: Bitmap?, val plate: Bitmap, val light: Bitmap, val arm: Bitmap, val hand: Int, val lies: Float)
    private class Pressed(val song: Board.Song, val picture: Bitmap)

    private val lock = Mutex()
    private var way = Way.still
    private var last: Pressed? = null
    private var turns = false
    /** How the record lies in its picture, and since when it turns from there. */
    private var base = 0f
    private var since = 0L
    private var hand = 0
    private var old: Bitmap? = null
    private var disc: Bitmap? = null
    private var arm: Pair<Float, Bitmap>? = null
    private var plate: Pair<Int, Bitmap>? = null

    /** The same for all sizes, so that it's only sent once. Phones with small screens have little room for the pictures of widgets. */
    private val side = App.context.resources.displayMetrics.let { (minOf(it.widthPixels, it.heightPixels) * 0.55f).roundToInt().coerceIn(320, 620) }
    /** Somebody who doesn't want animations has switched them off for the whole phone. */
    internal var isCalm: () -> Boolean = { Settings.Global.getFloat(App.context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }

    /** What to show now. [now] may have a newer time than the last one; then only the needle has gone on. */
    suspend fun look(now: Board.Now): Look = lock.withLock {
        val before = last; val isSame = before?.song?.id == now.song.id; val plays = now.isPlaying
        val target = if (plays) FIRST + WAY * part(now) else REST
        val from = arm?.first ?: REST
        val pressed = if (isSame && before!!.song.cover === now.song.cover) before else Pressed(now.song, press(now.song))
        val calm = isCalm()
        when {
            calm -> { if (way != Way.still || !isSame) { way = Way.still; base = 0f; disc = null }; old = null }
            isSame && plays == turns -> {}
            before == null -> begin(if (plays) Way.play else Way.still, 0f, target - from)
            // A pause: it runs out, and lies as it happens to lie.
            turns && !plays -> begin(Way.rest, if (isSame) angle() + RUN_OUT else 0f, target - from)
            plays && !turns -> begin(Way.play, if (isSame) angle() else 0f, target - from)
            plays && !isSame -> { val gone = lay(before.picture, angle()); begin(if (way == Way.next) Way.again else Way.next, 0f, 0f); old = gone }
            !isSame -> { base = 0f; disc = null }
        }
        // When it has rolled out of sight it needn't be sent along any more.
        if (old != null && clock() - since > 1500) old = null
        if (pressed !== before) disc = null
        last = pressed; turns = plays
        val picture = disc ?: lay(pressed.picture, base).also { disc = it }
        val needle = arm?.takeIf { kotlin.math.abs(it.first - target) < 0.5f } ?: (target to needle(target)).also { arm = it }
        val under = plate?.takeIf { it.first == now.song.tint } ?: (now.song.tint to ground(now.song.tint)).also { plate = it }
        Look(way, picture, old, under.second, light, needle.second, hand, base)
    }
    private fun begin(new: Way, angle: Float, far: Float) {
        way = new; base = (angle % 360 + 360) % 360; since = clock(); disc = null; old = null
        hand = if (new != Way.play && new != Way.rest) 0 else if (kotlin.math.abs(far) < 20) 0 else if (kotlin.math.abs(far) < 28) 1 else 2
    }
    /** How it lies at this moment, as far as one can know from here. */
    internal fun angle(): Float {
        val time = (clock() - since) / 1000f
        return when (way) { Way.still, Way.rest -> base; Way.play -> base + if (time < 0.7f) 0.5f * SPEED / 0.7f * time * time else SPEED * time - 70; else -> base + SPEED * time } % 360
    }
    private fun part(now: Board.Now) = if (now.length > 0) (now.time / now.length).toFloat().coerceIn(0f, 1f) else 0.3f

    // MARK: Pictures

    private val wide = side * DISC
    private fun pen() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private suspend fun press(song: Board.Song) = Pressing.disc(Levels(song.cover ?: label)).picture(wide)
    private fun lay(record: Bitmap, angle: Float) = createBitmap(side, side).also { image ->
        val middle = side / 2f; val half = wide / 2
        Canvas(image).withRotation(angle, middle, middle) { drawBitmap(record, null, RectF(middle - half, middle - half, middle + half, middle + half), pen()) }
    }
    private val light: Bitmap by lazy {
        val small = (side * 0.7f).roundToInt(); val middle = small / 2f; val half = small * DISC / 2
        createBitmap(small, small).also { Canvas(it).drawBitmap(Pressing.gloss, null, RectF(middle - half, middle - half, middle + half, middle + half), pen()) }
    }
    private fun needle(angle: Float) = createBitmap(side, side).also { image ->
        val x = side * HAND_X; val y = side * HAND_Y
        val box = RectF(x - wide * Record.ARM_WIDE / 2, y - wide * Record.ARM_HIGH * Record.ARM_PIVOT, x + wide * Record.ARM_WIDE / 2, y + wide * Record.ARM_HIGH * (1 - Record.ARM_PIVOT))
        Canvas(image).withRotation(angle, x, y) { drawBitmap(Pressing.arm, null, box, pen()) }
    }
    /** What it lies on, with the cover's light around it. */
    private fun ground(tint: Int): Bitmap {
        val small = (side * 0.6f).roundToInt(); val middle = small / 2f; val record = small * DISC; val image = createBitmap(small, small); val canvas = Canvas(image); val pen = pen()
        val reach = record * 0.60f
        pen.shader = RadialGradient(middle, middle, reach, intArrayOf(tint, (tint and 0xFFFFFF) or 0x99000000.toInt(), tint and 0xFFFFFF), floatArrayOf(0f, 0.80f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(middle, middle, reach, pen)
        pen.shader = null; pen.color = 0x66000000
        canvas.drawCircle(middle, middle, record * 0.5175f, pen)
        pen.style = Paint.Style.STROKE; pen.strokeWidth = maxOf(1f, small * 0.003f); pen.color = 0x26FFFFFF
        canvas.drawCircle(middle, middle, record * 0.5175f, pen)
        return image
    }

    companion object {
        /** Degrees in a second: 33⅓ rounds in a minute. */
        const val SPEED = 200f
        const val RUN_OUT = 100f
        const val REST = -11f; const val FIRST = 1f; const val WAY = 23f
        /** In parts of the square: how large the record is, and where the arm is fixed. The files in res/anim turn around the same place. */
        const val DISC = 0.86f; const val HAND_X = 0.878f; const val HAND_Y = 0.139f

        /** The label of a record without a cover. It has a top and a bottom, so that one can see it turn. */
        val label: Bitmap get() = createBitmap(400, 400).also { image ->
            val canvas = Canvas(image); val side = 400f
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
            paint.shader = LinearGradient(0f, 0f, side, side, intArrayOf(0xFF2760A8.toInt(), 0xFF563BA6.toInt(), 0xFF9E3D68.toInt()), null, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, side, side, paint); paint.shader = null
            App.context.getDrawable(R.drawable.w_note)?.mutate()?.apply { val x = (side * 0.37f).toInt(); val y = (side * 0.12f).toInt(); val size = (side * 0.26f).toInt(); setBounds(x, y, x + size, y + size); alpha = 225; draw(canvas) }
            paint.color = 0xE0FFFFFF.toInt(); paint.textAlign = Paint.Align.CENTER; paint.textSize = side * 0.072f; paint.letterSpacing = 0.1f; paint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            canvas.drawText("TRANSFORMER", side / 2, side * 0.73f, paint)
            paint.color = 0x66FFFFFF; canvas.drawRect(side * 0.32f, side * 0.78f, side * 0.68f, side * 0.784f, paint)
        }
    }
}

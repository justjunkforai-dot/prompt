package com.transformer.anyformat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.compose.runtime.MutableState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune
import com.transformer.anyformat.ui.Air
import com.transformer.anyformat.ui.CardState
import com.transformer.anyformat.ui.Faces
import com.transformer.anyformat.ui.Frames
import java.io.File
import kotlin.math.sin
import org.junit.After
import org.junit.Before

/** Tests of what moves: they stop the time, and put many moments of a movement next to each other into one picture. */
abstract class PlayerFilms : ScreenTest() {
    val songs = listOf(
        Tune("song", "youtube", "a", "Morning Light", "Paper Boats", "UCa", "First Songs", "ALa", art = "0", duration = 214.0),
        Tune("song", "youtube", "b", "Harbour", "Mila Storm", "UCb", "First Songs", "ALb", art = "1", duration = 187.0),
        Tune("song", "youtube", "c", "Night Train to the End of the Line and All the Way Back Home (Extended Version)", "The Long Way Home and Other Travellers feat. Everybody Else", "UCc", "First Songs", "ALc", art = "2", duration = 254.0),
        Tune("song", "youtube", "d", "Paper Moon", "Ada & the Lighthouse", "UCd", "Tides", "ALd", art = "3", duration = 201.0),
        Tune("song", "file", "e.mp3", "Without a cover", "Nobody", duration = 60.0),
    )

    @Before fun before() {
        Faces.painted = { tune -> tune.art?.toIntOrNull()?.let { covers[it % covers.size] } }
        // Thrown covers start songs for real. Without internet that would end in a question, sooner or later.
        Player.askForSong = { _, _, _, _, _ -> kotlinx.coroutines.awaitCancellation() }
        Frames.still = false; Frames.saves = false
        Air.acts.clear()
        CardState.side = CardState.Side.cover; CardState.covers = false; CardState.spot = null
        Player.isOpen = false; Player.notice = null; Player.problem = null; Player.clock.time = 0.0; Player.clock.length = 0.0
        player("queue", emptyList<Player.Entry>()); player("index", 0); player("isPlaying", false); player("showsVideo", false); player("isLive", false); player("format", ""); player("sleep", null); player("isLoading", false)
    }
    private val asks = Player.askForSong
    @After fun after() { Player.askForSong = asks; Faces.painted = null; Frames.still = false }

    /** The player's own values can only be set by the player. */
    @Suppress("UNCHECKED_CAST") fun player(name: String, value: Any?) { (Player::class.java.getDeclaredField("$name\$delegate").apply { isAccessible = true }.get(null) as MutableState<Any?>).value = value }
    fun plays(vararg tunes: Tune = songs.toTypedArray(), at: Int = 0, time: Double = 42.0) {
        player("queue", tunes.mapIndexed { n, tune -> Player.Entry("$n", tune, automatic = n > 2, reason = if (n > 2) "Because you like ${tunes[0].artist}" else null) })
        player("index", at); player("isPlaying", true); player("format", "Opus 160 kbps")
        Player.clock.length = tunes[at].duration ?: 0.0; Player.clock.time = time
    }

    private val seen = ArrayList<Bitmap>()
    /** Remembers what's on screen now for the next [film]; only a part of it, when [part] (left, top, width, height from 0 to 1) is given. */
    fun look(part: List<Double> = listOf(0.0, 0.0, 1.0, 1.0)) {
        val whole = rule.onRoot().captureToImage().asAndroidBitmap()
        Sweep.look(rule, "look ${seen.size}")
        seen += Bitmap.createBitmap(whole, (whole.width * part[0]).toInt(), (whole.height * part[1]).toInt(), (whole.width * part[2]).toInt(), (whole.height * part[3]).toInt())
    }
    fun set(what: () -> Unit) { rule.runOnUiThread(what); rule.waitForIdle() }
    /** Covers, colours and lines come from other threads, which don't follow the test's clock. */
    fun settles() { repeat(9) { go(160); Thread.sleep(20); rule.waitForIdle() } }
    fun go(milliseconds: Long) { rule.mainClock.advanceTimeBy(milliseconds, true) }
    /** All the moments so far next to each other, each one [wide] pixels wide. */
    fun film(name: String, columns: Int = 6, wide: Int = 300) {
        val high = wide * seen[0].height / seen[0].width
        val sheet = Bitmap.createBitmap(columns.coerceAtMost(seen.size) * (wide + 6), ((seen.size + columns - 1) / columns) * (high + 6), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet).apply { drawColor(0xFF808080.toInt()) }
        seen.forEachIndexed { n, image -> canvas.drawBitmap(half(image, wide, high), (n % columns * (wide + 6) + 3).toFloat(), (n / columns * (high + 6) + 3).toFloat(), null) }
        seen.clear()
        val file = File(System.getProperty("shots"), "$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("SHOT ${file.path}")
    }
    private fun half(image: Bitmap, wide: Int, high: Int): Bitmap { var now = image; while (now.width > wide * 2) now = Bitmap.createScaledBitmap(now, now.width / 2, now.height / 2, true); return Bitmap.createScaledBitmap(now, wide, high, true) }

    companion object {
        private fun drawn(draw: Canvas.(Paint) -> Unit): ImageBitmap = Bitmap.createBitmap(900, 900, Bitmap.Config.ARGB_8888).apply { Canvas(this).draw(Paint(Paint.ANTI_ALIAS_FLAG)) }.asImageBitmap()
        private fun Canvas.ground(paint: Paint, top: Long, bottom: Long) { paint.shader = LinearGradient(0f, 0f, 360f, 900f, top.toInt(), bottom.toInt(), Shader.TileMode.CLAMP); drawPaint(paint); paint.shader = null }
        val covers: List<ImageBitmap> by lazy { listOf(
            drawn { p -> ground(p, 0xFFFC8C4D, 0xFFDB386B); p.color = 0xFFFFDB8C.toInt(); drawCircle(450f, 530f, 200f, p); p.color = -1; p.textSize = 90f; p.isFakeBoldText = true; drawText("PAPER BOATS", 120f, 190f, p) },
            drawn { p -> ground(p, 0xFF0D5C85, 0xFF052145); p.color = 0xFF4DDBCC.toInt(); p.style = Paint.Style.STROKE; p.strokeWidth = 14f; for (row in 0 until 7) { val y = 430f + row * 68; drawPath(Path().apply { moveTo(0f, y); for (x in 0..900 step 10) lineTo(x.toFloat(), y + sin(x / 90f + row * 0.9f) * 26) }, p) } },
            drawn { p -> ground(p, 0xFF5C2199, 0xFF140A33); p.color = 0xFFFA5CA8.toInt(); for (line in 0 until 9) drawRoundRect(60f + line * line * 5, 150f + line * 70, 960f, 176f + line * 70, 13f, 13f, p) },
            drawn { p -> ground(p, 0xFFF2F0EA, 0xFFD9CDB8); p.color = 0xFF1F2A44.toInt(); drawCircle(600f, 320f, 170f, p); p.color = 0xFFE4572E.toInt(); drawRect(120f, 560f, 780f, 640f, p); drawRect(120f, 680f, 560f, 760f, p) },
        ) }
    }
}

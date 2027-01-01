package com.transformer.anyformat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.ui.*
import com.transformer.anyformat.music.Tune
import kotlinx.coroutines.launch
import org.junit.Assert.assertTrue
import org.junit.Test

/** The small parts that move, one by one. */
class MotionTest : PlayerFilms() {
    private fun show(content: @Composable BoxScope.() -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent { TransformerTheme { Box(Modifier.fillMaxSize().background(Theme.ink)) { content() } } }
    }

    /** What a pen covers is filled on phones, see [along]. That has to look like the pen itself. */
    @Test fun theSignLooksAsIfItWasDrawnWithAPen() {
        fun paint(draw: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit): IntArray {
            val picture = androidx.compose.ui.graphics.ImageBitmap(400, 400)
            androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(androidx.compose.ui.unit.Density(1f), androidx.compose.ui.unit.LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(picture), androidx.compose.ui.geometry.Size(400f, 400f), draw)
            return IntArray(400 * 400).also { picture.asAndroidBitmap().getPixels(it, 0, 400, 0, 0, 400, 400) }
        }
        fun far(a: IntArray, b: IntArray) = a.indices.sumOf { n -> listOf(0, 8, 16, 24).sumOf { kotlin.math.abs((a[n] shr it and 255) - (b[n] shr it and 255)) } } / (4.0 * a.size)
        val blue = androidx.compose.ui.graphics.SolidColor(Color(0xFF35DBFF))
        val round = androidx.compose.ui.graphics.StrokeCap.Round
        // The thinnest one in the app is four pixels wide on a small screen: ten here.
        for (wide in listOf(10f, 30f, 146f)) {
            fun penned(filled: Boolean) = paint { scale(0.39f, 0.39f, Offset.Zero) { if (filled) along(Streams.line, blue, 0.8f, wide, round) else drawPath(Streams.line, blue, 0.8f, androidx.compose.ui.graphics.drawscope.Stroke(wide, cap = round)) } }
            val old = penned(false); val new = penned(true)
            val difference = far(old, new)
            println("CHECKED a line $wide wide: ${"%.3f".format(difference)} different, and an empty picture ${"%.1f".format(far(old, IntArray(old.size)))}")
            assertTrue("$wide wide: $difference", difference < 0.15 && far(old, IntArray(old.size)) > 20 * difference)
        }
        // And the whole sign is there: blue on the left, orange on the right, and violet below.
        val sign = paint { streams(400f) }
        fun at(x: Int, y: Int) = sign[y * 400 / 1024 * 400 + x * 400 / 1024].let { Triple(it shr 16 and 255, it shr 8 and 255, it and 255) }
        println("CHECKED the sign: ${at(290, 292)} ${at(740, 292)} ${at(512, 720)}")
        assertTrue(at(290, 292).let { it.third > 200 && it.first < 110 })
        assertTrue(at(740, 292).let { it.first > 200 && it.third < 150 })
        assertTrue(at(512, 720).let { it.third > 180 && it.second < 110 })
    }

    @Test fun coverStage() {
        plays()
        var place by mutableIntStateOf(0)
        var record by mutableStateOf(false)
        show {
            LivingCover(songs[place], Modifier.fillMaxSize(), 1f, true, true, Offset(0.5f, 0.4f), true)
            CoverStage(songs[place], place, true, record, false, { 340f }, { at, colors -> Hearts.burst(at, Offset(900f, 1700f), colors) }, { record = !record }, Modifier.align(Alignment.TopCenter).padding(top = 90.dp).size(340.dp).testTag("cover"))
            SkyLayer()
        }
        Thread.sleep(600); go(900)
        val upper = listOf(0.0, 0.0, 1.0, 0.72)
        look(upper)
        place = 1; go(32); Thread.sleep(200)
        repeat(11) { go(if (it == 0) 48 else 96); look(upper) }
        film("motion-melt")
        go(1500)
        rule.onNodeWithTag("cover").performTouchInput { click(Offset(width * 0.3f, height * 0.4f)) }
        repeat(6) { go(144); look(upper) }
        go(1500)
        rule.onNodeWithTag("cover").performTouchInput { doubleClick(Offset(width * 0.4f, height * 0.5f)) }
        repeat(12) { go(80); look(upper) }
        film("motion-touch")
        go(2000)
        rule.onNodeWithTag("cover").performTouchInput { down(Offset(width * 0.8f, height * 0.75f)) }
        repeat(2) { go(200); look(upper) }
        go(120)
        Thread.sleep(500)
        rule.onNodeWithTag("cover").performTouchInput { up() }
        repeat(10) { go(112); look(upper) }
        film("motion-record")
    }

    /** A row that was out of sight is the same one in the same size when somebody scrolls back. Its cover has to be there again. */
    @Test fun coversComeBack() {
        Faces.painted = null; Covers.forget(); Covers.stub = MusicSamples::cover
        val tune = Tune("song", "youtube", "back", "Back", "Nobody", art = "https://lh3.googleusercontent.com/3=w60-h60")
        val list = androidx.compose.foundation.lazy.LazyListState()
        fun isGrey(): Boolean { settles(); val color = rule.onNodeWithTag("cover").captureToImage().asAndroidBitmap().let { it.getPixel(it.width / 4, it.height / 4) }; return listOf(16, 8, 0).map { color shr it and 255 }.let { it.max() < 60 && it.max() - it.min() < 12 } }
        try {
            show { androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(), list) {
                item("first", "first") { CoverView(tune, Modifier.size(120.dp).testTag("cover")) }
                items(40, { it }, { "other" }) { Box(Modifier.fillMaxWidth().height(200.dp)) { Text("$it") } }
            } }
            assertTrue("there was never a cover", !isGrey())
            repeat(3) { round ->
                rule.runOnUiThread { list.requestScrollToItem(30) }; settles()
                rule.onNodeWithTag("cover").assertDoesNotExist()
                rule.runOnUiThread { list.requestScrollToItem(0) }
                assertTrue("the cover didn't come back, round $round", !isGrey())
            }
        } finally { Covers.stub = null; Covers.forget() }
    }

    /** The sharp cover may come at any moment while the record is being made. There's always one in the end, and with that cover. */
    @Test fun recordWithALateCover() {
        Faces.painted = null; Covers.forget()
        var late = 0L
        Covers.stub = { url -> Thread.sleep(late); MusicSamples.cover(url) }
        val without = ArrayList<Long>()
        try {
            for (wait in 0L..240L step 12) kotlinx.coroutines.runBlocking {
                val tune = Tune("song", "youtube", "late$wait", "Late", "Nobody", art = "https://lh3.googleusercontent.com/$wait=w60-h60")
                late = 0; Covers.load(tune, 48); late = wait
                val stage = Stage()
                kotlinx.coroutines.coroutineScope { launch { stage.show(tune, 0, false, 1080) }; launch { stage.look(true, true, true) } }
                if (!stage.isPressed) without += wait
            }
        } finally { Covers.stub = null; Covers.forget() }
        println("CHECKED records with a late cover: without a disc after $without ms")
        assertTrue("$without", without.isEmpty())
    }

    @Test fun glow() {
        var n by mutableIntStateOf(0)
        show { LivingCover(songs[n], Modifier.fillMaxSize(), 1f, true, true, Offset(0.5f, 0.35f), true) }
        Thread.sleep(300); go(900); look()
        for (i in 1..4) { n = i; go(32); Thread.sleep(150); go(300); look(); go(300); look(); go(1500); look() }
        film("motion-glow", 7)
    }

    @Test fun flights() {
        plays()
        show { Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 120.dp).size(388.dp, 58.dp).background(Color.DarkGray)); SkyLayer() }
        go(100)
        CardState.spot = Rect(31f, 1900f, 1050f, 2052f)
        Put.last(songs.take(3), Offset(900f, 500f))
        repeat(12) { go(80); look() }
        film("motion-flights")
    }

    @Test fun parts() {
        plays()
        var on by mutableStateOf(false)
        var count by mutableIntStateOf(0)
        var held by mutableStateOf<Float?>(null)
        val wave = FloatArray(60) { (0.35f + 0.6f * kotlin.math.abs(kotlin.math.sin(it * 0.37f) * kotlin.math.cos(it * 0.11f))).coerceIn(0f, 1f) }
        show {
            Column(Modifier.padding(24.dp).padding(top = 30.dp), Arrangement.spacedBy(22.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) { PlayGlyph(on, size = 60.dp); SkipGlyph(count, size = 40.dp); SkipGlyph(count, size = 40.dp, back = true); PlayingBars() }
                StretchBar({ 0.4f }, held, { held = it }, Modifier.testTag("bar"), wave = { wave }) {}
                Column(Modifier.fillMaxWidth()) {
                    Marquee(songs[2].title, Type.title3, Modifier.rises("x$count", songs[2].title))
                    Marquee("Harbour", Type.title3.copy(fontWeight = FontWeight.Normal), Modifier.rises("x$count", "Harbour", 70), Color.White.copy(0.6f))
                }
                Box(Modifier.fillMaxWidth().height(100.dp)) { Skeleton(SkeletonKind.rows) }
                Column(Modifier.padding(top = 60.dp)) { for (n in 0..4) Text("Row $n comes in", Modifier.cascades(n).fillMaxWidth().background(Color.White.copy(0.1f)).padding(10.dp)) }
            }
        }
        go(32); look()
        repeat(5) { go(64); look() }
        on = true; count = 1
        repeat(6) { go(64); look() }
        rule.onNodeWithTag("bar").performTouchInput { down(center) }
        repeat(4) { go(80); look() }
        rule.onNodeWithTag("bar").performTouchInput { moveBy(Offset(width * 0.3f, 0f)); moveBy(Offset(width * 0.6f, 0f)) }
        go(100); look()
        rule.onNodeWithTag("bar").performTouchInput { up() }
        go(100); look()
        film("motion-parts")
    }
}

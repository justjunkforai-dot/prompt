package com.transformer.anyformat

import androidx.compose.ui.test.onRoot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.Lyrics
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.ui.CardState
import com.transformer.anyformat.ui.LyricFlow
import com.transformer.anyformat.ui.LyricLine
import com.transformer.anyformat.ui.Root
import com.transformer.anyformat.ui.TransformerTheme
import com.transformer.anyformat.ui.Words
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

class LyricsTest : PlayerFilms() {
    private val words = listOf(0.0 to "", 8.0 to "The morning comes in quietly", 11.0 to "through paper boats and glass", 14.0 to "and all the light we kept for later", 17.5 to "is running down the stairs", 21.0 to "♪", 29.0 to "Hold on",
        31.0 to "hold on to the harbour", 34.0 to "till the water learns your name and carries every word of it back home", 39.0 to "Say it slow", 41.5 to "say it like the sea does", 45.0 to "one wave after another", 49.0 to "Oh, morning light",
        52.0 to "don't you wait for me", 55.0 to "I'm already on my way", 60.0 to "שיר של בוקר", 64.0 to "to where the paper boats begin", 70.0 to "The end")
    private fun lyrics(timed: Boolean = true) = Lyrics(words.map { Lyrics.Line(it.first.takeIf { timed }, it.second) }, timed, "LRCLIB")

    private fun starts(time: Double, timed: Boolean = true) {
        Prefs.set("cover-hint", true)
        Words.forget(); Words.stub = { lyrics(timed) }
        plays(time = time)
        CardState.side = CardState.Side.lyrics
        Player.isOpen = true
        rule.mainClock.autoAdvance = false
        rule.setContent { TransformerTheme { Root() } }
        settles()
    }
    private fun at(time: Double) { rule.runOnUiThread { Player.clock.time = time }; rule.waitForIdle() }
    @After fun forgets() { Words.stub = null; Words.forget() }

    @Test fun lines() {
        val lines = LyricLine.from(lyrics())
        // The empty line at the start becomes dots, and so does the break in the middle.
        assertEquals(listOf(0.0, 21.0), lines.filter { it.isDots }.map { it.start })
        assertEquals(listOf(8.0, 29.0), lines.mapNotNull { it.end })
        assertEquals(words.size, lines.size)
        assertEquals(-1, LyricLine.current(lines.drop(1), 3.0))
        assertEquals(1, LyricLine.current(lines, 7.8))
        assertEquals(lines.lastIndex, LyricLine.current(lines, 500.0))
        // A short break is none, and two of them in a row are one.
        val short = LyricLine.from(Lyrics(listOf(1.0 to "a", 3.0 to "", 5.0 to "b", 8.0 to "", 9.0 to "♪", 20.0 to "c").map { Lyrics.Line(it.first, it.second) }, true))
        assertEquals(listOf("a", "b", "", "c"), short.map { it.text })
        assertTrue(LyricLine.from(Lyrics(emptyList(), true)).isEmpty())
    }

    @Test fun springsComeToRest() {
        val lines = List(60) { LyricLine("line $it", it * 3.0) }
        val flow = LyricFlow(lines, List(60) { null }, 36f, 90f, 1500f, 3f)
        flow.begin(4)
        val before = flow.y(6)
        flow.follow(5)
        var steps = 0
        while (flow.push(0.0083f)) { steps++; assertTrue("never rests", steps < 400) }
        assertEquals(flow.height(4) - LyricFlow.ROWS * 3, before - flow.y(6), 0.5f)
        // Lines further down let go later.
        flow.follow(6)
        repeat(10) { flow.push(0.0083f) }
        assertTrue(flow.y(7) - flow.y(6) > flow.y(14) - flow.y(13))
        // A finger moves all of them, and stays in charge until it's told to go back.
        while (flow.push(0.0083f)) steps++
        val y = flow.y(6)
        flow.drag(-300f)
        assertEquals(y - 300, flow.y(6), 1f)
        assertTrue(flow.isFree)
        flow.follow(7)
        while (flow.push(0.0083f)) steps++
        assertEquals(y - 300, flow.y(6), 1f)
        flow.back()
        while (flow.push(0.0083f)) steps++
        assertFalse(flow.isFree)
        assertEquals(y, flow.y(7), 1f)
        // Nothing stays beyond the ends.
        flow.drag(90_000f); assertTrue(flow.isBeyond); flow.rest(); assertFalse(flow.isBeyond)
    }

    @Test fun flows() {
        starts(12.0)
        at(13.79)
        for (n in 0 until 12) { go(16); look(listOf(0.0, 0.1, 1.0, 0.45)) }
        film("lyrics-start", 4, 400)
        at(17.29)
        for (n in 0 until 12) { go(64); look() }
        film("lyrics-flow")
    }

    @Test fun breaks() {
        starts(22.0)
        for (time in listOf(22.0, 24.0, 26.0, 28.0, 28.3, 28.6)) { at(time); go(120); look() }
        at(28.8); for (n in 0 until 6) { go(80); look() }
        film("lyrics-dots")
    }

    @Test fun quiet() {
        starts(35.0)
        look()
        go(5200)
        for (n in 0 until 3) { look(); go(100) }
        go(1200); look()
        rule.onNodeWithTag("now-wake").performTouchInput { click() }
        go(600); look()
        // Reading around, and back.
        rule.onNodeWithTag("lyrics").performTouchInput { down(center); repeat(8) { moveBy(Offset(0f, -60f), 16) }; up() }
        go(300); look()
        go(3600); look()
        for (n in 0 until 4) { go(260); look() }
        film("lyrics-quiet")
        // Below the last line there's nothing, but a tap there brings the buttons back too.
        go(5200)
        rule.onNodeWithTag("now-wake").assertExists()
        rule.onNodeWithTag("lyrics").performTouchInput { click(Offset(width * 0.5f, height * 0.7f)) }
        go(100)
        rule.onNodeWithTag("now-wake").assertDoesNotExist()
    }

    /** Whoever reaches for a button while it fades away means that button, at the place where it was. */
    @Test fun aTapWhileTheyFade() {
        starts(35.0)
        fun place(name: String) = rule.onNodeWithTag(name, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
        val queue = place("now-queue"); val words = place("now-lyrics"); val pause = place("now-toggle")
        val lost = ArrayList<String>()
        fun tap(at: Offset, name: String, late: Long, works: () -> Boolean) {
            set { CardState.side = CardState.Side.lyrics; player("isPlaying", true) }; go(700)
            rule.onNodeWithTag("lyrics").performTouchInput { click(Offset(width * 0.5f, height * 0.7f)) }
            go(5000 + late); rule.onRoot().performTouchInput { click(at) }; go(300)
            if (!works()) lost += "$name after $late ms"
            if (rule.onAllNodesWithTag("now-wake").fetchSemanticsNodes().isNotEmpty()) lost += "$name after $late ms: they went on fading"
        }
        for (late in listOf(-60L, 60L, 140L, 220L, 300L, 380L)) {
            tap(queue, "queue", late) { CardState.side == CardState.Side.queue }
            tap(words, "lyrics", late) { CardState.side == CardState.Side.cover }
            tap(pause, "pause", late) { !Player.isPlaying }
        }
        assertEquals(emptyList<String>(), lost)
        // Long gone: then a touch only brings them back.
        tap(queue, "queue", 1200) { CardState.side == CardState.Side.lyrics }
        assertEquals(emptyList<String>(), lost)
    }

    @Test fun plain() { starts(10.0, timed = false); look(); Words.stub = { Lyrics(emptyList(), false) }; Words.forget(); rule.runOnUiThread { player("index", 1) }; settles(); look(); film("lyrics-plain", 2, 420) }

    /** A line that's held becomes a card. */
    private fun shares(name: String) {
        rule.onNodeWithContentDescription("hold on to the harbour").performTouchInput { longClick() }; settles()
        wait("the card should be drawn") { rule.mainClock.advanceTimeBy(48); rule.onAllNodesWithTag("lyrics-picture").fetchSemanticsNodes().isNotEmpty() }; settles()
        rule.onNodeWithTag("line-hold on to the harbour").assertIsSelected()
        rule.onNodeWithTag("line-hold on to the harbour").performClick()
        rule.onNodeWithTag("line-Hold on").assertIsNotSelected().performClick(); settles()
        rule.onNodeWithTag("line-hold on to the harbour").assertIsSelected()
        rule.onNodeWithTag("line-Hold on").assertIsSelected()
        picture(name)
    }
    @Test fun sharing() {
        starts(32.0)
        val before = Player.now
        shares("music/lyrics-share")
        assertEquals("holding a line isn't jumping to it", before, Player.now, 2.0)
        for (more in listOf("through paper boats and glass", "is running down the stairs", "Say it slow", "say it like the sea does")) if (rule.onAllNodesWithTag("line-$more").fetchSemanticsNodes().isNotEmpty()) rule.onNodeWithTag("line-$more").performClick()
        settles()
        assertTrue(rule.onAllNodes(isSelected() and hasTagLike("line-")).fetchSemanticsNodes().size <= 5)
    }
    private fun hasTagLike(begin: String) = SemanticsMatcher("begins with $begin") { it.config.getOrElseNullable(SemanticsProperties.TestTag) { null }?.startsWith(begin) == true }
    @Config(qualifiers = "w915dp-h412dp-land-420dpi") @Test fun sharingLyingDown() { starts(32.0); shares("music/lyrics-share-land") }
    @Test fun sharingPlainWords() {
        starts(10.0, timed = false)
        rule.onNodeWithText("The morning comes in quietly").performTouchInput { longClick() }; settles()
        rule.onNodeWithTag("line-The morning comes in quietly").assertIsSelected()
        rule.onNodeWithText("Choose up to 5 lines").assertExists()
    }
}

package com.transformer.anyformat

import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.BackEventCompat
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.Equalizer
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.ui.CoverGlow
import com.transformer.anyformat.ui.Faces
import com.transformer.anyformat.ui.Root
import com.transformer.anyformat.ui.TransformerTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What fingers can do with the player. */
class TouchTest : PlayerFilms() {
    private fun starts(isOpen: Boolean = false) {
        Prefs.set("cover-hint", true); Prefs.set("vinyl", false)
        plays()
        Player.isOpen = isOpen
        rule.mainClock.autoAdvance = false
        rule.setContent { TransformerTheme { Root() } }
        settles()
    }
    private fun tag(name: String) = rule.onNodeWithTag(name, useUnmergedTree = true)
    private fun tap(name: String, after: Long = 700) { tag(name).performTouchInput { click() }; go(after); rule.waitForIdle() }

    @Test fun opensAndCloses() {
        starts()
        tag("mini-player").assertContentDescriptionEquals("Now playing: Morning Light")
        tag("mini-player").performTouchInput { swipeUp(centerY, centerY - 700, 160) }
        go(1600); assertTrue("pulled up", Player.isOpen)
        rule.onAllNodesWithTag("mini-player").assertCountEquals(0)
        tap("now-close", 1400); assertFalse("handle", Player.isOpen)
        tap("mini-player", 1400); assertTrue("tapped", Player.isOpen)
        set { rule.activity.onBackPressedDispatcher.onBackPressed() }; go(1400); assertFalse("back", Player.isOpen)
        tap("mini-player", 1400)
        rule.onRoot().performTouchInput { down(Offset(width / 2f, height * 0.25f)); repeat(12) { moveBy(Offset(0f, height * 0.04f), 16) }; up() }
        go(1400); assertFalse("pulled down", Player.isOpen)
        // A little pull is no pull.
        tap("mini-player", 1400)
        rule.onRoot().performTouchInput { down(Offset(width / 2f, height * 0.25f)); repeat(5) { moveBy(Offset(0f, height * 0.01f), 60) }; advanceEventTime(200); up() }
        go(1400); assertTrue("let go early", Player.isOpen)
        // To the side it's the next song, and nothing opens.
        tap("now-close", 1400)
        tag("mini-player").performTouchInput { down(center); repeat(6) { moveBy(Offset(-60f, 0f), 16) }; up() }
        go(900); assertFalse(Player.isOpen)
    }

    /** A thumb slips a little while it taps. That's neither the next song nor nothing. */
    @Test fun slippedTaps() {
        starts()
        val index = Player.index; var opened = 0
        // From there on a phone takes it for a push: 8 dp on real ones, twice as much here.
        val most = android.view.ViewConfiguration.get(rule.activity).scaledTouchSlop.toFloat()
        for (long in listOf(60L, 120L, 200L)) for (slip in listOf(Offset(3f, 1f), Offset(-3f, 1f), Offset(7f, -3f), Offset(-8f, 2f), Offset(-1f, -4f), Offset(9f, 0f))) {
            val whole = slip * rule.density.density + slip / slip.getDistance() * most
            tag("mini-player").performTouchInput { val steps = (long / 10).toInt(); down(center); repeat(steps) { moveBy(whole / steps.toFloat(), 10) }; up() }
            go(1400); assertTrue("slipped by $slip in $long ms", Player.isOpen); assertEquals(index, Player.index); opened++
            tap("now-close", 1400); assertFalse(Player.isOpen)
        }
        println("CHECKED slipped taps on the small player: $opened of 18 opened it")
        // Slowly, to look what's there, and back.
        tag("mini-player").performTouchInput { down(center); repeat(10) { moveBy(Offset(3f * density, 0f), 40) }; up() }
        go(1400); assertFalse("a slow push", Player.isOpen)
    }

    /** The small player opens wherever it's touched, on its cover, too. */
    @Test fun smallPlayerEverywhere() {
        starts()
        val lost = ArrayList<String>(); var all = 0
        for (from in listOf(false, true)) for (x in listOf(4f, 12f, 20f, 30f, 40f, 52f, 70f, 120f, 200f)) for (y in listOf(4f, 14f, 29f, 44f, 54f)) {
            // Its corners are round.
            if (x < 6 && (y < 10 || y > 48)) continue
            val was = Player.isPlaying
            tag("mini-player").performTouchInput { down(Offset(x, y) * density); moveBy(Offset(0.5f, 0.4f) * density, 40); if (from) moveBy(Offset(-4f, -2f) * density, 40); up() }
            go(1400); all++
            if (!Player.isOpen) lost += "$x,$y" else tap("now-close", 1400)
            assertEquals(was, Player.isPlaying)
        }
        println("CHECKED the small player, everywhere: ${lost.size} of $all lost: $lost")
        assertTrue("$lost", lost.isEmpty())
    }

    /** A busy phone passes a whole swipe on in one piece. */
    @Test fun swipesInOnePiece() {
        starts()
        tag("mini-player").performTouchInput { down(center); moveBy(Offset(0f, -900f), 60); up() }
        go(1600); assertTrue("pulled up", Player.isOpen)
        rule.onRoot().performTouchInput { down(Offset(width / 2f, height * 0.25f)); moveBy(Offset(0f, height * 0.5f), 90); up() }
        go(1600); assertFalse("pulled down", Player.isOpen)
    }

    /** The system's way back, held by the finger: it shows where it leads, and can change its mind. */
    @Test fun backWithTheFinger() {
        starts(true)
        val back = rule.activity.onBackPressedDispatcher
        fun at(part: Float) = BackEventCompat(30f, 900f, part, BackEventCompat.EDGE_LEFT)
        look()
        set { back.dispatchOnBackStarted(at(0f)) }
        for (n in 1..6) { set { back.dispatchOnBackProgressed(at(n / 6f)) }; go(32); if (n % 2 == 0) look() }
        assertTrue("only a look", Player.isOpen)
        set { back.dispatchOnBackCancelled() }; go(120); look(); go(1200); look()
        assertTrue("changed its mind", Player.isOpen)
        set { back.dispatchOnBackStarted(at(0f)) }; set { back.dispatchOnBackProgressed(at(0.8f)) }; go(32)
        set { back.onBackPressed() }; for (n in 0..4) { go(70); look() }; go(1200); look()
        assertFalse("went back", Player.isOpen)
        film("back", 6)
    }

    /** Fast fingers are back before the song is out of sight. Each swipe counts, and nothing stays where it doesn't belong. */
    @Test fun manyThrowsInARow() {
        starts()
        val first = Player.index
        fun swipe(name: String?, y: Float) { (if (name != null) tag(name) else rule.onRoot()).performTouchInput { down(if (name != null) center else Offset(width * 0.7f, height * y)); repeat(4) { moveBy(Offset(-width * 0.09f, 0f), 16) }; up() }; go(40) }
        swipe("mini-player", 0f); swipe("mini-player", 0f); go(900)
        assertEquals("in the small player", first + 2, Player.index)
        set { Player.isOpen = true }; go(1600)
        set { player("index", 0) }; go(900)
        swipe(null, 0.3f); swipe(null, 0.3f); swipe(null, 0.3f); go(1500)
        assertEquals("the cover", 3, Player.index)
    }

    /** Thrown to the side, the next one comes in from the other. */
    @Test fun thrownAside() {
        starts(true); look()
        rule.onRoot().performTouchInput { down(Offset(width * 0.7f, height * 0.3f)); repeat(6) { moveBy(Offset(-width * 0.06f, 0f), 16) } }
        go(32); look()
        rule.onRoot().performTouchInput { up() }
        go(96); look(); go(96)
        set { player("index", 1) }
        for (n in 0..4) { go(64); look() }
        settles(); look()
        // Not far enough: it swings back.
        rule.onRoot().performTouchInput { down(Offset(width * 0.7f, height * 0.3f)); repeat(4) { moveBy(Offset(-width * 0.02f, 0f), 60) }; advanceEventTime(200) }
        go(32); look()
        rule.onRoot().performTouchInput { up() }; go(120); look(); go(900); look()
        film("thrown", 6)
        // The small one.
        set { Player.isOpen = false }; settles()
        val low = listOf(0.0, 0.8, 1.0, 0.2); look(low)
        tag("mini-player").performTouchInput { down(center); repeat(5) { moveBy(Offset(-50f, 0f), 16) } }; go(32); look(low)
        tag("mini-player").performTouchInput { up() }; go(64); look(low); go(96)
        set { player("index", 2) }
        for (n in 0..3) { go(64); look(low) }
        settles(); look(low)
        film("thrown-small", 3, 480)
    }

    @Test fun position() {
        starts(true)
        val node = tag("position").fetchSemanticsNode().config
        assertEquals(listOf("Position"), node.getOrNull(SemanticsProperties.ContentDescription))
        assertEquals("0:42 of 3:34", node.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text })
    }

    @Test fun states() {
        starts(true)
        rule.onRoot().performTouchInput { repeat(2) { down(Offset(width / 2f, height * 0.3f)); advanceEventTime(40); up(); advanceEventTime(90) } }
        go(260); look()
        go(900)
        assertTrue("two taps like it", MusicStore.likes(songs[0]))
        tag("like").assertContentDescriptionEquals("Remove from liked"); look()
        rule.onRoot().performTouchInput { down(Offset(width / 2f, height * 0.3f)) }; go(900); rule.onRoot().performTouchInput { up() }
        settles(); assertTrue("held, it becomes a record", Prefs.bool("vinyl")); look()
        // The bar under a finger.
        tag("position").performTouchInput { down(Offset(width * 0.2f, centerY)); repeat(8) { moveBy(Offset(width * 0.05f, 0f), 16) } }
        go(400); look()
        tag("position").performTouchInput { up() }; go(400)
        set { player("showsVideo", true); player("isLoading", true) }; settles(); look()
        set { player("isLoading", false) }
        tap("film", 400); look()
        tap("film-full", 900); look()
        tap("film", 400); look()
        tap("film-full", 900); set { player("showsVideo", false); Equalizer.sings = true }; tap("now-lyrics", 900); settles(); look()
        film("player-states", 4, 400)
        set { Equalizer.sings = false; MusicStore.toggleLike(songs[0]) }
        Prefs.set("vinyl", false)
    }

    @Test fun menus() {
        starts(true)
        tap("now-more", 900); settles()
        for (item in listOf("Equalizer", "Speed", "Sleep timer")) assertEquals(item, 1, rule.onAllNodesWithText(item).fetchSemanticsNodes().size)
        popup("menu-more")
        rule.onAllNodesWithText("Speed").onFirst().performTouchInput { click() }; go(500); popup("menu-speed")
    }
    private fun popup(name: String) = File(System.getProperty("shots"), "$name.png").outputStream().use { rule.onAllNodes(isPopup()).onFirst().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }

    @Test fun problem() {
        starts()
        set { Player.problem = Downloader.Problem("YouTube wants to know that you're not a robot.", true) }
        go(900)
        assertEquals(1, rule.onAllNodesWithText("This didn't play").fetchSemanticsNodes().size)
        // Without internet, the page behind the question has a button of the same name.
        assertEquals(1, rule.onAllNodes(hasText("Try again") and hasAnyAncestor(isDialog())).fetchSemanticsNodes().size)
        rule.onAllNodesWithText("Sign in to YouTube").assertCountEquals(1)
        rule.onAllNodesWithText("OK").onFirst().performTouchInput { click() }; go(600); rule.waitForIdle()
        assertEquals(null, Player.problem)
    }

    /** White letters stay readable, whatever the cover looks like. */
    @Test fun lightIsNeverTooBright() {
        val colors = listOf(Color.WHITE, Color.RED, Color.BLACK, Color.YELLOW, 0xFF7FE0FF.toInt())
        Faces.painted = { tune -> tune.art?.toIntOrNull()?.let { Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(colors[it]) }.asImageBitmap() } }
        var shown by mutableStateOf(songs[0])
        rule.mainClock.autoAdvance = false
        rule.setContent { TransformerTheme { CoverGlow(shown, Modifier.fillMaxSize()) } }
        for (n in colors.indices) {
            set { shown = songs[0].copy(key = "light$n", art = "$n") }; settles(); go(3000)
            val image = rule.onRoot().captureToImage().asAndroidBitmap()
            var most = 0.0
            for (x in 1..19) for (y in 1..39) { val c = image.getPixel(image.width * x / 20, image.height * y / 40); most = maxOf(most, 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) }
            assertTrue("cover $n is as bright as $most", most < 130)
            look()
        }
        film("light", 5, 240)
    }
}

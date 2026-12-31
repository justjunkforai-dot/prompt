package com.transformer.anyformat

import android.graphics.Bitmap
import android.graphics.Color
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
        rule.onAllNodesWithText("Equalizer").onFirst(); rule.onAllNodesWithText("Speed").onFirst()
        popup("menu-more")
        rule.onAllNodesWithText("Speed").onFirst().performTouchInput { click() }; go(500); popup("menu-speed")
    }
    private fun popup(name: String) = File(System.getProperty("shots"), "$name.png").outputStream().use { rule.onAllNodes(isPopup()).onFirst().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }

    @Test fun problem() {
        starts()
        set { Player.problem = Downloader.Problem("YouTube wants to know that you're not a robot.", true) }
        go(900)
        assertEquals(1, rule.onAllNodesWithText("This didn't play").fetchSemanticsNodes().size)
        assertEquals(1, rule.onAllNodesWithText("Try again").fetchSemanticsNodes().size)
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

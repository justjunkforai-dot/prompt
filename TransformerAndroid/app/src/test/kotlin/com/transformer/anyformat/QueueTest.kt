package com.transformer.anyformat

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.ui.CardState
import com.transformer.anyformat.ui.Root
import com.transformer.anyformat.ui.TransformerTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueTest : PlayerFilms() {
    @Test fun queue() {
        Prefs.set("cover-hint", true)
        plays(*(songs + songs.map { it.copy(key = it.key + "2", title = it.title + " II") }).toTypedArray(), at = 1)
        CardState.side = CardState.Side.queue
        Player.isOpen = true
        rule.mainClock.autoAdvance = false
        rule.setContent { TransformerTheme { Root() } }
        repeat(6) { go(400); rule.waitForIdle() }
        look()
        rule.onNodeWithText("Coming up").assertIsDisplayed()
        val handle = rule.onNodeWithContentDescription("Move Paper Moon", useUnmergedTree = true)
        handle.performTouchInput { down(center); moveBy(Offset(0f, -20f)); moveBy(Offset(0f, -30f)) }
        go(200); look()
        for (n in 0 until 3) { handle.performTouchInput { repeat(3) { moveBy(Offset(0f, -28f)) } }; go(130); look() }
        handle.performTouchInput { up() }
        go(100); look()
        go(600)
        rule.onNodeWithText("Without a cover").performTouchInput { down(center); moveBy(Offset(-40f, 0f), 16) }
        for (n in 0 until 4) { rule.onNodeWithText("Without a cover").performTouchInput { repeat(2) { moveBy(Offset(-50f, 0f), 16) } }; go(32); look() }
        rule.onNodeWithText("Without a cover").performTouchInput { up() }
        for (n in 0 until 3) { go(110); look() }
        film("queue", 6)
        picture("queue-big")
    }

    /** One song is put down and the next one taken before the first has landed: the first stays where it was put. What was moved by hand isn't the app's pick any more. */
    @Test fun oneAfterAnother() {
        Prefs.set("cover-hint", true)
        plays(*(songs + songs.map { it.copy(key = it.key + "2", title = it.title + " II") }).toTypedArray(), at = 1)
        CardState.side = CardState.Side.queue
        Player.isOpen = true
        rule.mainClock.autoAdvance = false
        rule.setContent { TransformerTheme { Root() } }
        repeat(6) { go(400); rule.waitForIdle() }
        fun isPick() = Player.comingUp.single { it.tune.title == "Paper Moon" }.automatic
        assertTrue(isPick())
        val first = rule.onNodeWithContentDescription("Move Paper Moon", useUnmergedTree = true)
        first.performTouchInput { down(center); moveBy(Offset(0f, -20f)); moveBy(Offset(0f, -30f)) }
        go(200)
        for (n in 0 until 3) { first.performTouchInput { repeat(3) { moveBy(Offset(0f, -28f)) } }; go(130) }
        first.performTouchInput { up() }
        rule.onNodeWithContentDescription("Move Without a cover", useUnmergedTree = true).performTouchInput { down(center); moveBy(Offset(0f, 20f)); moveBy(Offset(0f, 30f)) }
        go(100)
        assertFalse("the first one was moved", isPick())
        rule.onNodeWithContentDescription("Move Without a cover", useUnmergedTree = true).performTouchInput { up() }
        go(800)
        assertFalse("and it stays there", isPick())
    }
}

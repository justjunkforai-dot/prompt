package com.transformer.anyformat

import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.ui.CardState
import com.transformer.anyformat.ui.Root
import com.transformer.anyformat.ui.TransformerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The small player, the card it grows into, and the big player. */
class PlayerTest : PlayerFilms() {
    private fun starts(at: Int = 0) {
        Prefs.set("cover-hint", true)
        plays(at = at)
        rule.mainClock.autoAdvance = false
        rule.setContent { TransformerTheme { Root() } }
        settles()
    }

    @Test fun opens() {
        starts()
        look()
        rule.onNodeWithTag("mini-player").performTouchInput { click() }
        for (n in 0 until 11) { go(if (n < 7) 48L else 130L); look() }
        film("card-opens")
        assertTrue(Player.isOpen)
        go(1500)
        assertTrue(CardState.covers)
        picture("player")
    }

    @Test fun followsTheFinger() {
        starts()
        set { Player.isOpen = true }
        go(1600)
        rule.onRoot().performTouchInput { down(center.copy(y = height * 0.3f)); for (n in 1..5) moveBy(androidx.compose.ui.geometry.Offset(0f, height * 0.02f)) }
        go(32); look()
        for (n in 0 until 4) { rule.onRoot().performTouchInput { for (m in 1..4) moveBy(androidx.compose.ui.geometry.Offset(0f, height * 0.03f)) }; go(32); look() }
        rule.onRoot().performTouchInput { up() }
        for (n in 0 until 7) { go(48); look() }
        film("card-closes")
        go(1500)
        assertEquals(false, Player.isOpen)
        assertEquals(false, CardState.covers)
    }
}

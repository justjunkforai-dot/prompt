package com.transformer.anyformat

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.Lyrics
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.ui.CardPlan
import com.transformer.anyformat.ui.CardState
import com.transformer.anyformat.ui.Frames
import com.transformer.anyformat.ui.Root
import com.transformer.anyformat.ui.TransformerTheme
import com.transformer.anyformat.ui.Words
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The big player on all kinds of screens. */
class ScreensTest : PlayerFilms() {
    private val lyrics = Lyrics(List(20) { Lyrics.Line(it * 4.0, listOf("The morning comes in quietly", "through paper boats and glass", "and all the light we kept for later is running down the stairs", "Hold on")[it % 4]) }, true, "LRCLIB")
    @After fun forgets() { Words.stub = null; Words.forget() }

    private fun tour(name: String, columns: Int, wide: Int) {
        Prefs.set("cover-hint", true)
        Words.forget(); Words.stub = { lyrics }
        plays(at = 0)
        rule.mainClock.autoAdvance = false
        rule.setContent { TransformerTheme { Root() } }
        settles(); look()
        set { Player.isOpen = true }; go(1600); look()
        set { player("index", 2); Player.repeats = Player.Repeat.one; player("sleep", Player.Sleep.EndOfSong) }; go(1600); look()
        set { player("isPlaying", false) }; go(1000); look()
        set { player("isPlaying", true); CardState.side = CardState.Side.lyrics }; settles(); look()
        go(5000); look()
        set { CardState.side = CardState.Side.queue; Player.notice = "Added to the queue" }; settles(); look()
        set { player("index", 4); CardState.side = CardState.Side.cover; player("isLive", true); player("format", ""); Player.notice = "Harbour doesn't play right now. It was skipped." }; go(1600); look()
        film(name, columns, wide)
        Player.repeats = Player.Repeat.off
    }

    @Test fun phone() = tour("screens-phone", 4, 400)
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun small() = tour("screens-small", 4, 400)
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun smallWithLargeLetters() { RuntimeEnvironment.setFontScale(1.5f); tour("screens-letters", 4, 400); RuntimeEnvironment.setFontScale(1f) }
    @Test @Config(qualifiers = "w800dp-h360dp-land-xhdpi") fun lying() = tour("screens-lying", 2, 900)
    @Test @Config(qualifiers = "w800dp-h1280dp-hdpi") fun tablet() = tour("screens-tablet", 4, 460)
    @Test @Config(qualifiers = "w1280dp-h800dp-land-hdpi") fun tabletLying() = tour("screens-tablet-lying", 2, 900)
    @Test @Config(qualifiers = "w673dp-h841dp-xhdpi") fun fold() = tour("screens-fold", 4, 460)

    /** Without animations, things only fade. */
    @Test fun still() {
        Prefs.set("cover-hint", true)
        Frames.still = true
        plays(at = 0)
        rule.mainClock.autoAdvance = false
        rule.setContent { TransformerTheme { Root() } }
        settles(); look()
        set { Player.isOpen = true }
        for (n in 0 until 5) { go(64); look() }
        go(600); look()
        set { CardState.side = CardState.Side.queue }; go(96); look(); go(600); look()
        set { Player.isOpen = false }; for (n in 0 until 3) { go(96); look() }
        film("screens-still")
    }

    @Test fun nothingOverlaps() {
        val sizes = listOf(Size(320f, 569f), Size(360f, 640f), Size(360f, 800f), Size(412f, 915f), Size(480f, 1040f), Size(673f, 841f), Size(800f, 1280f), Size(600f, 600f), Size(640f, 360f), Size(800f, 360f), Size(915f, 412f), Size(1280f, 800f), Size(1040f, 480f))
        for (size in sizes) for (insets in listOf(Rect(0f, 0f, 0f, 0f), Rect(0f, 48f, 0f, 48f), Rect(0f, 32f, 0f, 24f), Rect(48f, 0f, 48f, 24f))) for (names in listOf(54f, 80f)) for (side in CardState.Side.entries) for (quiet in listOf(false, true)) {
            // Bars at the sides only exist lying down.
            if (insets.left > 0 && size.width <= size.height) continue
            val plan = CardPlan(size, insets, side, quiet, names)
            val about = "$size $insets $names $side $quiet: cover ${plan.cover} names ${plan.names} stage ${plan.stage} controls ${plan.controls}"
            val whole = Rect(insets.left, insets.top, size.width - insets.right, size.height - insets.bottom)
            val away = quiet && side == CardState.Side.lyrics && !plan.lies
            fun inside(what: Rect) = what.left >= whole.left - 0.01f && what.right <= whole.right + 0.01f && what.top >= whole.top - 0.01f && what.bottom <= whole.bottom + 0.01f
            val shown = listOfNotNull(plan.cover, plan.names, plan.controls.takeIf { !away })
            for (one in shown) { assertTrue("outside: $about", inside(one)); assertTrue("empty: $about", one.width > 40 && one.height > 40) }
            for (n in shown.indices) for (m in n + 1 until shown.size) assertTrue("overlap: $about", !shown[n].deflate(0.01f).overlaps(shown[m].deflate(0.01f)))
            if (side != CardState.Side.cover) {
                for (one in shown) assertTrue("the stage is covered: $about", !one.deflate(0.01f).overlaps(plan.stage.deflate(0.01f)))
                assertTrue("no room for lyrics: $about", plan.stage.height >= 90)
            }
            for (button in listOf(plan.previous, plan.toggle, plan.next)) if (!away) assertTrue(about, plan.controls.contains(button))
            assertTrue("buttons too close: $about", plan.toggle.x - plan.previous.x >= (CardPlan.SKIP + CardPlan.TOGGLE) / 2 - 12)
        }
    }
}

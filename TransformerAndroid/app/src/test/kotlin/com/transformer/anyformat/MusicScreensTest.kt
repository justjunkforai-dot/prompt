package com.transformer.anyformat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.Equalizer
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.Fresh
import com.transformer.anyformat.music.Haul
import com.transformer.anyformat.music.MusicHaptics
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Taste
import com.transformer.anyformat.music.Offline
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Transfer
import com.transformer.anyformat.music.Tune
import com.transformer.anyformat.ui.ArtistChoice
import com.transformer.anyformat.ui.ChooseLists
import com.transformer.anyformat.ui.Choosing
import com.transformer.anyformat.ui.Covers
import com.transformer.anyformat.ui.EqualizerSheet
import com.transformer.anyformat.ui.FilingSheet
import com.transformer.anyformat.ui.Go
import com.transformer.anyformat.ui.Library
import com.transformer.anyformat.ui.MusicFront
import com.transformer.anyformat.ui.MusicRoute
import com.transformer.anyformat.ui.MusicSettings
import com.transformer.anyformat.ui.PasteForm
import com.transformer.anyformat.ui.Root
import com.transformer.anyformat.ui.SearchScreen
import com.transformer.anyformat.ui.Searching
import com.transformer.anyformat.ui.SettingsPage
import com.transformer.anyformat.ui.TransformerTheme
import java.time.ZonedDateTime
import java.time.temporal.IsoFields
import org.junit.Assert.assertEquals
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.robolectric.annotation.Config

/** Pictures of the music tab, as it is in the whole app. */
@OptIn(ExperimentalTestApi::class)
class MusicScreensTest : ScreenTest() {
    private var scale by mutableStateOf(1f)

    @Before fun fill() {
        Covers.stub = MusicSamples::cover
        Downloader.stub = { name, about -> MusicSamples.site(name, about.toString()) }
        MusicStore.replace(samples)
        MusicFront.replace(MusicSamples.front)
        page(ForYou.Page("20260101", "202601", 40, MusicSamples.mixes.take(2), MusicSamples.mixes[2], MusicSamples.mixes[3], MusicSamples.songs(16, 2), because = listOf(MusicSamples.because)))
        Library.tab = Library.Tab.music
        Library.music = emptyList()
    }
    @After fun empty() {
        Covers.stub = null; Downloader.stub = null
        MusicStore.replace(MusicStore.Contents()); ForYou.forget(); MusicFront.replace(null)
        Prefs.set("music-part", null); Offline.isChosen = false; Library.music = emptyList()
        set(Player, "queue", emptyList<Player.Entry>()); set(Transfer, "isFinding", false)
    }
    private val samples = MusicStore.Contents(
        liked = MusicSamples.songs(41), recent = MusicSamples.songs(18, 5), saved = List(4) { MusicSamples.album(it) } + MusicSamples.artist(2) + MusicSamples.list(3),
        playlists = listOf(MusicStore.Playlist("p1", "Evening", MusicSamples.songs(12, 3)), MusicStore.Playlist("p2", "A playlist with a name that goes on and on and on", listOf(MusicSamples.foreign, MusicSamples.long) + MusicSamples.songs(2)), MusicStore.Playlist("p3", "Empty one")),
    )

    /** For what only the app itself may set. */
    private fun set(what: Any, name: String, value: Any?) {
        val field = what.javaClass.getDeclaredField(name + "\$delegate")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST") (field.get(what) as MutableState<Any?>).value = value
    }
    private fun number(name: String, value: Int) { val field = Transfer::class.java.getDeclaredField(name + "\$delegate"); field.isAccessible = true; (field.get(Transfer) as androidx.compose.runtime.MutableIntState).intValue = value }
    /** Made today, so that nobody makes a new one. */
    private fun page(new: ForYou.Page) {
        val time = ZonedDateTime.now()
        val week = time.get(IsoFields.WEEK_BASED_YEAR) * 100 + time.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
        set(ForYou, "page", new.copy(day = "${time.year * 10000 + time.monthValue * 100 + time.dayOfMonth}", week = "$week", listens = 100, moment = Taste.moment(System.currentTimeMillis())))
    }

    private fun show(content: @Composable () -> Unit = { Root() }) {
        rule.mainClock.autoAdvance = false
        rule.setContent { TransformerTheme { val density = LocalDensity.current; CompositionLocalProvider(LocalDensity provides Density(density.density, scale)) { content() } } }
        settle()
    }
    /** Lets covers arrive and springs come to rest. */
    private fun settle(times: Int = 40) = repeat(times) { rule.mainClock.advanceTimeBy(48); idle(16); Thread.sleep(6) }
    private fun go(vararg route: MusicRoute) { Go.back(); settle(3); Library.music = route.toList(); settle() }
    /** Moves what's there up by [far] pixels. */
    private fun push(far: Int) {
        rule.onRoot().performTouchInput { down(Offset(width / 2f, height * 0.7f)); repeat(far / 60) { moveBy(Offset(0f, -60f)) }; advanceEventTime(400); up() }
        settle()
    }

    /** The same words once more are a new question, if the last one wasn't answered. */
    @Test fun searchingAgain() {
        val state = Searching()
        var works = false
        Downloader.stub = { name, about -> if (works) MusicSamples.site(name, about.toString()) else """{"error":"The site didn't answer."}""" }
        show { SearchScreen(state) }
        rule.runOnUiThread { state.ask("harbour") }; settle()
        assertEquals("The site didn't answer.", state.problem?.message)
        works = true
        rule.runOnUiThread { state.ask("harbour") }; settle()
        assertEquals(null, state.problem)
        val page = state.page
        assertEquals("the site's answer", false, page == null || page.shelves.any { it.title == "On this phone" })
        rule.runOnUiThread { state.ask("harbour") }; settle()
        assertEquals("what's answered stays as it is", true, state.page === page)
        // Without internet only the phone can be searched, and as soon as there is some the site is asked.
        rule.runOnUiThread { Offline.isChosen = true }; settle()
        assertEquals("what was found stays", true, state.page === page)
        rule.runOnUiThread { state.ask("storm") }; settle()
        assertEquals(listOf("On this phone"), state.page?.shelves?.map { it.title })
        rule.runOnUiThread { Offline.isChosen = false }; settle()
        assertEquals("the connection is back", false, state.page?.shelves.orEmpty().any { it.title == "On this phone" })
        assertEquals(true, state.page != null)
    }

    /** Who searches while suggestions are on their way gets the answer, and not the suggestions over it. */
    @Test fun suggestionsThatComeTooLate() {
        val state = Searching()
        state.text = "mila"
        done { state.suggest() }
        assertEquals("mila storm", state.words.firstOrNull())
        state.text = "milk"; state.words = emptyList()
        Downloader.stub = { name, about -> state.asked = "milk"; MusicSamples.site(name, about.toString()) }
        done { state.suggest() }
        assertEquals(emptyList<String>(), state.words)
    }

    @Test fun front() {
        show()
        picture("music/front")
        Prefs.set("music-part", "library"); settle(); picture("music/library")
        scale = 1.5f; settle(); picture("music/library-big")
        rule.onNodeWithTag("library-Downloads", useUnmergedTree = true).performTouchInput { click() }; settle()
        assertEquals("large tiles can be tapped", 1, Library.music.size)
        Go.back(); settle()
        rule.onNodeWithTag("front").performTouchInput { swipeDown() }; settle()
        rule.onNodeWithTag("music-search", useUnmergedTree = true).performTouchInput { click(); advanceEventTime(90); click() }; settle()
        assertEquals("two quick taps open one page", listOf<MusicRoute>(MusicRoute.Search), Library.music)
        rule.onNodeWithTag("music-field").assertIsFocused()
        Go.back(); settle()
        Prefs.set("music-part", "discover"); settle(); picture("music/front-big")
        scale = 1f
        MusicStore.replace(MusicStore.Contents()); page(ForYou.Page()); settle(); picture("music/front-new")
        MusicFront.replace(null, Downloader.Problem("The site didn't answer. Check your connection and try again.")); settle(); picture("music/front-problem")
        Prefs.set("music-part", "library"); settle(); picture("music/library-new")
    }

    @Test fun offline() {
        Offline.isChosen = true
        show()
        picture("music/offline-empty")
        MusicStore.replace(samples)
        for (n in 0 until 8) MusicStore.downloaded(MusicSamples.song(n), file("song$n.mp3"), "mp3", com.transformer.anyformat.music.SongFormat.mp3)
        Offline.keep("p1", true); Offline.keep("liked", true)
        settle(); picture("music/offline")
        go(MusicRoute.Playlist("p1")); picture("music/offline-playlist")
        go(MusicRoute.Downloads); picture("music/downloads")
    }
    private fun file(name: String) = java.io.File(com.transformer.anyformat.core.Paths.documents, "Music/$name").apply { parentFile!!.mkdirs(); writeText("x") }

    @Test fun pages() {
        set(Player, "queue", listOf(Player.Entry(tune = MusicSamples.song(2))))
        show()
        go(MusicRoute.Page(MusicSamples.album(4))); picture("music/album")
        go(MusicRoute.Page(MusicSamples.artist(1))); picture("music/artist")
        go(MusicRoute.Page(MusicSamples.list(0))); picture("music/list")
        go(MusicRoute.Page(MusicSamples.mood(0))); picture("music/mood")
        go(MusicRoute.Playlist("p2")); picture("music/playlist")
        go(MusicRoute.Playlist("p3")); picture("music/playlist-empty")
        go(MusicRoute.Liked); picture("music/liked")
        go(MusicRoute.Saved); picture("music/saved")
        go(MusicRoute.Files); picture("music/files")
        scale = 1.5f
        go(MusicRoute.Page(MusicSamples.album(4))); picture("music/album-big")
    }

    @Test fun mine() {
        for (n in 0 until 60) ForYou.heard(Taste.Listen(MusicSamples.song(n % 14), System.currentTimeMillis() - n * 3_600_000L * 5, if (n % 7 == 0) 0.1 else 1.0, n % 7 == 0, n % 2 == 0))
        ForYou.blockSong(MusicSamples.song(20)); ForYou.blockArtistOf(MusicSamples.song(5))
        show()
        go(MusicRoute.MixOf("daily1")); picture("music/mix")
        go(MusicRoute.MixOf("releases")); picture("music/releases")
        go(MusicRoute.Taste); picture("music/taste")
        go(MusicRoute.MixOf("gone")); picture("music/mix-gone")
        Fresh.replace(Fresh.Memory(songs = MusicSamples.songs(12, 6).map { Fresh.Arrival(it, System.currentTimeMillis()) }))
        go(MusicRoute.MixOf("fresh")); picture("music/fresh")
        Fresh.replace(Fresh.Memory())
    }

    @Test fun bringing() {
        show()
        go(MusicRoute.Transfer); picture("music/transfer")
        set(Transfer, "isFinding", true); number("done", 128); number("total", 431); set(Transfer, "latest", MusicSamples.songs(3, 5))
        settle(); picture("music/transfer-finding")
        go(MusicRoute.Doubts); picture("music/doubts-none")
        val names = listOf(Tune("song", "match", "a", "Morning light (live at home)", "Paper Boats"), Tune("song", "match", "b", "A song nobody has ever heard of, not even the band", "Somebody"))
        MusicStore.replace(MusicStore.Contents(liked = names))
        set(Transfer, "memory", Transfer.Memory(doubts = listOf(Transfer.Doubt(names[0], MusicSamples.songs(3)), Transfer.Doubt(names[1], emptyList()))))
        settle(); picture("music/doubts")
        set(Transfer, "memory", Transfer.Memory())
    }

    @Config(qualifiers = "w915dp-h412dp-land-420dpi") @Test fun lying() {
        show()
        picture("music/lying-front")
        go(MusicRoute.Page(MusicSamples.artist(1))); picture("music/lying-artist")
        go(MusicRoute.Page(MusicSamples.album(4))); picture("music/lying-album")
        go(MusicRoute.Transfer); picture("music/lying-transfer")
        Prefs.set("music-part", "library"); go(); picture("music/lying-library")
    }

    /** What's in a sheet, without the sheet: that would be a window of its own. */
    @Composable private fun InSheet(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().background(Color(0xFF131417)).padding(top = 60.dp), content = content)
    @Test fun settings() {
        var content by mutableStateOf<@Composable ColumnScope.() -> Unit>({ MusicSettings(SettingsPage.main) {} })
        MusicHaptics.isOn = true
        show { InSheet { content() } }
        picture("music/settings")
        push(1500); picture("music/settings-2")
        push(9000); picture("music/settings-3")
        content = { MusicSettings(SettingsPage.widgets) {} }; settle(); picture("music/widgets")
        Equalizer.isOn = true; Equalizer.bands = listOf(6f, 5f, 2f, -1f, -3f, 0f, 3f, 4f); Equalizer.sings = true
        content = { EqualizerSheet {} }; settle(); picture("music/equalizer")
        scale = 1.5f; settle(); picture("music/equalizer-big")
        content = { MusicSettings(SettingsPage.main) {} }; settle(); picture("music/settings-big")
        Equalizer.isOn = false; Equalizer.sings = false; Equalizer.bands = List(8) { 0f }; MusicHaptics.isOn = false
    }

    @Test fun forms() {
        val state = Choosing()
        val haul = Haul(listOf(Haul.ListOfSongs("a", "Liked songs", MusicSamples.songs(212), true), Haul.ListOfSongs("b", "Roadtrip 2024", MusicSamples.songs(48, 5)), Haul.ListOfSongs("c", "A playlist somebody else made and gave a long name", MusicSamples.songs(100, 9), isWanted = false, note = "Only the first 100 songs of it could be read."), Haul.ListOfSongs("most played", "Your most played", MusicSamples.songs(50, 3))),
            List(5) { MusicSamples.album(it) }, List(7) { MusicSamples.artist(it) }, List(1234) { Taste.Listen(MusicSamples.song(it % 20), 0, 1.0, false, false) })
        var content by mutableStateOf<@Composable ColumnScope.() -> Unit>({ ArtistChoice(state) })
        show { InSheet { content() } }
        state.toggle(MusicSamples.artist(0)); state.toggle(MusicSamples.artist(4)); settle(); picture("music/artists")
        content = { ChooseLists(haul) }; settle(); picture("music/choose")
        content = { PasteForm {} }; settle(); picture("music/paste")
        content = { FilingSheet(MusicSamples.songs(1, 3)) {} }; settle(); picture("music/filing")
    }

    @Test fun finding() {
        MusicStore.searched("neon fields"); MusicStore.searched("songs for a very long drive through the night with the windows open"); MusicStore.searched("mila storm")
        show()
        go(MusicRoute.Search); picture("music/search")
        rule.onNodeWithTag("music-field").performTextInput("mil"); settle(); picture("music/search-words")
        rule.onNodeWithTag("music-field").performImeAction(); settle(); picture("music/search-found")
        rule.onNodeWithContentDescription("More about Harbour").performClick(); settle(); picture("music/search-menu")
    }
}

package com.transformer.anyformat

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune
import com.transformer.anyformat.ui.Covers
import com.transformer.anyformat.ui.Library
import com.transformer.anyformat.ui.MusicFront
import com.transformer.anyformat.ui.MusicRoute
import com.transformer.anyformat.ui.Root
import com.transformer.anyformat.ui.SongPicking
import com.transformer.anyformat.ui.TransformerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.annotation.Config

/** Picking songs, taking things back, parts of a song, details, pictures: the tools around the music. */
class MusicToolsTest : ScreenTest() {
    @Before fun fill() { Covers.forget(); Covers.stub = MusicSamples::cover; Downloader.stub = { name, about -> MusicSamples.site(name, about.toString()) }; MusicStore.replace(MusicStore.Contents()) }
    @After fun empty() { Covers.stub = null; Downloader.stub = null; Library.music = emptyList(); Library.filing = null; MusicStore.replace(MusicStore.Contents()); MusicFront.replace(null); Player.close() }

    private fun tune(name: String) = Tune("song", "youtube", "test-$name", name)
    private fun settle(times: Int = 60) = repeat(times) { rule.mainClock.advanceTimeBy(48); idle(16); Thread.sleep(3) }
    private fun show(vararg route: MusicRoute) { rule.mainClock.autoAdvance = false; Library.tab = Library.Tab.music; Library.music = route.toList(); rule.setContent { TransformerTheme { Root() } }; settle() }
    private fun more() { rule.onNode(hasContentDescription("More") and !hasTestTag("now-more")).performClick(); settle(20) }
    private fun tap(text: String) { rule.onNodeWithText(text).performClick(); settle(20) }
    private fun tapTag(tag: String) { rule.onNodeWithTag(tag).performClick(); settle(20) }

    // MARK: Undo

    @Test fun songsComeBackToTheirPlaces() {
        val songs = "abcdef".map { tune("$it") }
        fun names(gone: String, now: String) = MusicStore.putBack(gone.map { tune("$it").id }.toSet(), songs, now.map { tune("$it") }).joinToString("") { it.title }
        assertEquals("abcdef", names("bc", "adef"))
        assertEquals("abcdef", names("af", "bcde"))
        assertEquals("abcdef", names("abcdef", ""))
        assertEquals("what came in the meantime stays", "xbacdef", names("b", "xacdef"))
        assertEquals("nothing is there twice", "abcdef", names("bc", "acdef"))
        assertEquals("the end may be nearer now", "af", names("f", "a"))
    }

    @Test fun undoInTheLibrary() {
        val songs = (1..4).map { tune("Undo $it") }
        MusicStore.makePlaylist("Before")
        val first = MusicStore.makePlaylist("Undo", songs); MusicStore.makePlaylist("Other")
        val place = MusicStore.all.playlists.indexOfFirst { it.id == first.id }
        Player.say("Removed 2 songs", MusicStore.remove(setOf(songs[0].id, songs[2].id), first.id))
        assertEquals(listOf(songs[1], songs[3]), MusicStore.playlist(first.id)?.tunes)
        assertNotNull(Player.remedy)
        Player.takeBack()
        assertEquals(songs, MusicStore.playlist(first.id)?.tunes)
        assertNull(Player.notice); assertNull(Player.remedy)
        Player.say("Deleted", MusicStore.deletePlaylist(first.id))
        assertNull(MusicStore.playlist(first.id))
        Player.takeBack()
        assertEquals(songs, MusicStore.playlist(first.id)?.tunes)
        assertEquals(place, MusicStore.all.playlists.indexOfFirst { it.id == first.id })
        MusicStore.likeAll(songs)
        assertEquals(songs, MusicStore.all.liked)
        val undo = MusicStore.unlike(setOf(songs[1].id, songs[2].id))
        assertFalse(MusicStore.likes(songs[1]))
        undo.act()
        assertEquals(songs, MusicStore.all.liked)
        Player.say("Something else")
        assertNull("there's nothing to take back any more", Player.remedy)
        // The same song twice: one row goes, and that one comes back.
        MusicStore.change(first.id) { it.copy(tunes = listOf(songs[0], songs[1], songs[0])) }
        val row = MusicStore.removeAt(2, first.id)
        assertEquals(listOf(songs[0], songs[1]), MusicStore.playlist(first.id)?.tunes)
        row.act()
        assertEquals(3, MusicStore.playlist(first.id)?.tunes?.size)
    }

    /** When a song came into the library is only known for those that are in there. */
    @Test fun whenSongsCame() {
        val before = System.currentTimeMillis()
        MusicStore.toggleLike(tune("One"))
        val date = MusicStore.added(tune("One"))!!
        assertTrue(date in before..System.currentTimeMillis())
        MusicStore.makePlaylist("List", listOf(tune("One"), tune("Two")))
        assertEquals("the first time counts", date, MusicStore.added(tune("One")))
        assertNotNull(MusicStore.added(tune("Two")))
        assertNull(MusicStore.added(tune("Three")))
        MusicStore.toggleLike(tune("One"))
        assertNotNull("it's still in the playlist", MusicStore.added(tune("One")))
        MusicStore.deletePlaylist(MusicStore.all.playlists[0].id)
        assertNull(MusicStore.added(tune("One")))
    }

    // MARK: Picking songs

    @Test fun pickingSongs() {
        val songs = "abcd".map { tune("$it") }
        val picking = SongPicking()
        picking.start()
        assertTrue(picking.isOn)
        assertFalse(picking.hasAll(emptyList()))
        picking.toggle(songs[2]); picking.toggle(songs[0])
        assertEquals("in the order of the list", listOf(songs[0], songs[2]), picking.chosen(songs))
        assertEquals("what a search hides isn't touched", listOf(songs[0]), picking.chosen(songs.take(2)))
        picking.toggleAll(songs)
        assertTrue(picking.hasAll(songs))
        picking.toggle(songs[1])
        assertEquals(3, picking.chosen(songs).size)
        picking.toggleAll(songs); picking.toggleAll(songs)
        assertTrue(picking.chosen(songs).isEmpty())
        picking.toggle(songs[1]); picking.stop()
        assertFalse(picking.isOn)
        assertTrue(picking.picked.isEmpty())
    }

    /** The whole way: pick, remove, take it back, and the bars return. */
    @Test fun pickingInAPlaylist() {
        val songs = MusicSamples.songs(12)
        MusicStore.replace(MusicStore.Contents(playlists = listOf(MusicStore.Playlist("p", "Evening", songs))))
        show(MusicRoute.Playlist("p"))
        more(); picture("music/pick-menu"); tap("Select songs"); settle()
        assertTrue(rule.onAllNodesWithText("Music").fetchSemanticsNodes().isEmpty())
        picture("music/pick-none")
        for (song in listOf(songs[0], songs[2])) tapTag("pick-" + song.title)
        rule.onNodeWithTag("picked").assertTextEquals("2 songs · 5 min")
        picture("music/pick-two")
        tapTag("picked-remove"); settle()
        assertEquals(songs - setOf(songs[0], songs[2]), MusicStore.playlist("p")?.tunes)
        picture("music/pick-undo")
        tapTag("undo"); settle()
        assertEquals(songs, MusicStore.playlist("p")?.tunes)
        // Back ends the picking, not the page.
        more(); tap("Select songs"); settle()
        rule.onNodeWithText("Select all").performClick(); settle(10)
        rule.onNodeWithText("Select none").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; settle()
        assertEquals(1, Library.music.size)
        assertFalse(Library.isPicking)
        rule.onNodeWithTag("play-all").assertExists()
    }

    @Test fun pickingInLiked() {
        MusicStore.replace(MusicStore.Contents(liked = MusicSamples.songs(9)))
        show(MusicRoute.Liked)
        more(); tap("Select songs"); settle()
        rule.onNodeWithTag("pick-" + MusicSamples.song(1).title).performTouchInput { down(center); repeat(8) { moveBy(Offset(35f, 0f)) }; up() }; settle(10)
        assertTrue("nothing can be pushed aside meanwhile", Player.queue.isEmpty())
        tap("Select all"); tapTag("picked-download"); picture("music/pick-download")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
    }

    @Config(qualifiers = "w915dp-h412dp-land-420dpi")
    @Test fun pickingLyingDown() {
        show(MusicRoute.Page(MusicSamples.album(4)))
        more(); tap("Select songs"); settle(); tap("Select all"); picture("music/pick-land")
        tapTag("picked-like"); settle()
        assertTrue(MusicStore.all.liked.isNotEmpty())
        rule.onNodeWithContentDescription("Back").assertExists()
    }
}

package com.transformer.anyformat

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import androidx.compose.runtime.MutableState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Beside
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.json
import com.transformer.anyformat.music.ListWriter
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.SoundFacts
import com.transformer.anyformat.music.SoundKind
import com.transformer.anyformat.music.Taste
import com.transformer.anyformat.music.Tune
import com.transformer.anyformat.ui.CardState
import com.transformer.anyformat.ui.Covers
import com.transformer.anyformat.ui.Doors
import com.transformer.anyformat.ui.Library
import com.transformer.anyformat.ui.MusicFront
import com.transformer.anyformat.ui.MusicRoute
import com.transformer.anyformat.ui.Pictures
import com.transformer.anyformat.ui.Root
import com.transformer.anyformat.ui.SongPicking
import com.transformer.anyformat.ui.TransformerTheme
import com.transformer.anyformat.ui.ownCover
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Picking songs, taking things back, parts of a song, details, pictures: the tools around the music. */
class MusicToolsTest : ScreenTest() {
    @Before fun fill() { Player.notice = null; Covers.forget(); Covers.stub = MusicSamples::cover; Downloader.stub = { name, about -> MusicSamples.site(name, about.toString()) }; MusicStore.replace(MusicStore.Contents()) }
    @After fun empty() { Covers.stub = null; Downloader.stub = null; Library.music = emptyList(); Library.filing = null; Library.details = null; MusicStore.replace(MusicStore.Contents()); MusicFront.replace(null); Player.close() }

    private fun tune(name: String) = Tune("song", "youtube", "test-$name", name)
    private fun settle(times: Int = 60) = repeat(times) { rule.mainClock.advanceTimeBy(48); idle(16); Thread.sleep(3) }
    private fun show(vararg route: MusicRoute) { rule.mainClock.autoAdvance = false; Library.tab = Library.Tab.music; Library.music = route.toList(); rule.setContent { TransformerTheme { Root() } }; settle() }
    private fun more() { rule.onNode(hasContentDescription("More") and !hasTestTag("now-more")).performClick(); settle(20) }
    private fun tap(text: String) { rule.onNodeWithText(text).performClick(); settle(20) }
    private fun tapTag(tag: String) { rule.onNodeWithTag(tag).performClick(); settle(20) }

    /** The player's own values can only be set by the player. */
    @Suppress("UNCHECKED_CAST") private fun player(name: String, value: Any?) { (Player::class.java.getDeclaredField("$name\$delegate").apply { isAccessible = true }.get(null) as MutableState<Any?>).value = value }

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
        MusicStore.makePlaylist("List", listOf(tune("One"), tune("Two"), tune("Four").copy(source = "match")))
        assertNull("a name isn't a song yet", MusicStore.added(tune("Four").copy(source = "match")))
        assertEquals("the first time counts", date, MusicStore.added(tune("One")))
        assertNotNull(MusicStore.added(tune("Two")))
        assertNull(MusicStore.added(tune("Three")))
        MusicStore.toggleLike(tune("One"))
        assertNotNull("it's still in the playlist", MusicStore.added(tune("One")))
        MusicStore.deletePlaylist(MusicStore.all.playlists[0].id)
        assertNull(MusicStore.added(tune("One")))
    }

    // MARK: A picture of one's own

    private fun source(data: ByteArray) = ImageDecoder.createSource(ByteBuffer.wrap(data))
    private fun picture(width: Int, height: Int, paint: (Canvas, Paint) -> Unit): ByteArray {
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        paint(Canvas(image), Paint())
        return ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    @Test fun aPictureForAPlaylist() {
        val list = MusicStore.makePlaylist("Picture", MusicSamples.songs(5))
        val wide = picture(900, 500) { canvas, paint -> canvas.drawColor(Color.RED); paint.color = Color.BLUE; canvas.drawRect(200f, 0f, 700f, 500f, paint) }
        val small = done { Pictures.square(source(wide)) }!!
        val image = BitmapFactory.decodeByteArray(small, 0, small.size)
        assertEquals(listOf(600, 600), listOf(image.width, image.height))
        assertTrue("only the middle is left", listOf(3, 300, 596).all { Color.blue(image.getPixel(it, 300)) > 200 })
        assertTrue(small.size < 120_000)
        assertNull(done { Pictures.square(source("no picture".toByteArray())) })
        MusicStore.setPicture(small, list.id)
        val name = MusicStore.playlist(list.id)!!.picture!!
        assertArrayEquals(small, Beside.data("covers", name))
        assertNotNull("it's shown like any other cover", done { Covers.load(ownCover(name), 96) })
        // It moves to another phone with the backup.
        val backup = MusicStore.backup(Taste()).readBytes()
        MusicStore.setPicture(null, list.id)
        assertNull(MusicStore.playlist(list.id)?.picture)
        assertNull(Beside.data("covers", name))
        MusicStore.restore(backup)
        assertEquals(name, MusicStore.playlist(list.id)?.picture)
        assertArrayEquals(small, Beside.data("covers", name))

        show(MusicRoute.Playlist(list.id)); picture("music/own-cover")
        more(); tap("Cover"); picture("music/cover-menu"); tap("Use the songs’ covers"); settle()
        assertNull(MusicStore.playlist(list.id)?.picture)
        more(); rule.onNodeWithText("Choose a cover…").assertExists()
        tap("Share playlist"); picture("music/share-menu"); tap("As text")
        val sent = shadowOf(App.context as Application).nextStartedActivity.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(ListWriter.text(MusicSamples.songs(5)), sent.getStringExtra(Intent.EXTRA_TEXT))
        more(); tap("Share playlist"); tap("For Transformer")
        wait("the file goes to other apps") { shadowOf(App.context as Application).peekNextStartedActivity() != null }
        assertNull(Library.failure)
    }

    /** Playlists from before there were pictures, and those of a newer app. */
    @Test fun oldPlaylistsStillOpen() {
        val old = json.decodeFromString<MusicStore.Contents>("""{"playlists":[{"id":"A1","name":"Old","tunes":[]}],"something new":1}""")
        assertEquals("Old", old.playlists.single().name)
        assertNull(old.playlists.single().picture)
        assertTrue(old.added.isEmpty())
    }

    /** From the library, too, a playlist can go and come back. */
    @Test fun deletingInTheLibrary() {
        MusicStore.replace(MusicStore.Contents(playlists = listOf("One", "Two", "Three").map { MusicStore.Playlist(it, it, MusicSamples.songs(4)) }))
        Prefs.set("music-part", "library")
        show(MusicRoute.Playlist("Two"))
        more(); tap("Delete playlist"); picture("music/delete-question")
        rule.onAllNodesWithText("Delete playlist").onLast().performClick(); settle()
        assertTrue(Library.music.isEmpty())
        assertEquals(listOf("One", "Three"), MusicStore.all.playlists.map { it.name })
        picture("music/deleted-playlist")
        tapTag("undo")
        assertEquals(listOf("One", "Two", "Three"), MusicStore.all.playlists.map { it.name })
    }

    // MARK: Song details

    @Test fun soundInNumbers() {
        assertEquals("Opus · 134 kbps · 48 kHz · Stereo", SoundFacts("Opus", 134_400.0, 48000.0, 2).text)
        assertEquals("WAV · 353 kbps · 22.1 kHz · Mono", SoundFacts.of(SoundKind("PCM", 22_050, 1, 353)).text)
        assertEquals("6 channels", SoundFacts(channels = 6).text)
        assertEquals("", done { SoundFacts.of(File(Paths.fresh(), "nothing.mp3")) }.text)
        assertEquals(listOf("Vorbis", "WAV", "WMAV2"), listOf("vorbis", "pcm_s16le", "wmav2").map(SoundFacts::name))
    }

    @Test fun details() {
        val song = MusicSamples.song(5)
        MusicStore.toggleLike(song); repeat(3) { MusicStore.played(song) }
        show(MusicRoute.Liked)
        rule.onNodeWithTag("tune-" + song.title).performTouchInput { down(center) }; settle(20); rule.onNodeWithTag("tune-" + song.title).performTouchInput { up() }; settle()
        tap("Song details"); settle()
        rule.onNodeWithText("It isn't on this phone. Play it to see how it sounds.").assertExists()
        rule.onNodeWithText("3 times").assertExists()
        rule.onNodeWithTag("detail-Last played").assertDoesNotExist()
        rule.onNodeWithTag("detail-Added").assertExists()
        rule.runOnUiThread {
            player("queue", listOf(Player.Entry(tune = song)))
            player("details", Player.Details(Player.From.internet, "Opus 134 kbps", SoundKind("Opus", 48000, 2, 134), -9.34, null))
        }
        settle(); picture("music/details")
        rule.onNodeWithText("Opus · 134 kbps · 48 kHz · Stereo").assertExists()
        rule.onNodeWithText("-9.3 LUFS").assertExists()
        rule.onNodeWithTag("copy-link").performClick(); settle(10)
        rule.onNodeWithText("Copied").assertExists()
        assertEquals(song.page, Doors.clipboard())
    }

    @Config(qualifiers = "w915dp-h412dp-land-420dpi")
    @Test fun detailsLyingDown() { show(MusicRoute.Liked); rule.runOnUiThread { Library.details = MusicSamples.song(5) }; settle(); picture("music/details-land") }

    // MARK: Repeating a part

    /** From the menu to the marks on the bar. How it sounds is up to PlayingTest. */
    @Test fun repeatingAPart() {
        show()
        val song = MusicSamples.song(3)
        rule.runOnUiThread { player("queue", listOf(Player.Entry(tune = song))); player("format", "Opus 134 kbps"); Player.clock.length = 200.0; Player.clock.time = 60.0; CardState.side = CardState.Side.cover; Player.isOpen = true }; settle()
        fun menu() { rule.onNodeWithTag("now-more").performClick(); settle(20); rule.onNodeWithText("Repeat a part").performScrollTo().performClick(); settle(20) }
        menu(); picture("music/part-menu"); tap("Begin here"); settle()
        assertEquals(Player.Loop(60.0), Player.loop)
        picture("music/part-begins")
        rule.runOnUiThread { Player.clock.time = 95.0 }
        rule.onNodeWithTag("loop").assertHeightIsAtLeast(44.dp).performClick(); settle()
        assertEquals(Player.Loop(60.0, 95.0), Player.loop)
        rule.runOnUiThread { Player.clock.time = 71.0 }; settle(20); picture("music/part")
        rule.onNodeWithContentDescription("Stop repeating the part").performClick(); settle(20)
        assertNull(Player.loop)
        menu(); rule.onNodeWithText("End here").assertDoesNotExist()
    }

    // MARK: The queue

    /** The whole queue becomes a playlist, each song once, without radio stations. */
    @Test fun savingTheQueue() {
        val songs = MusicSamples.songs(7)
        val station = Tune("station", "radio", "r1", "Radio One", url = "https://example.com/stream")
        show()
        val queue = (songs + songs[0] + station).map { Player.Entry(tune = it) }
        rule.runOnUiThread { player("queue", queue); player("index", 2); CardState.side = CardState.Side.queue; Player.isOpen = true }; settle()
        tapTag("queue-save"); picture("music/queue-save")
        tap("Save as a new playlist…"); picture("music/queue-name")
        rule.onNodeWithText("Queue of ", substring = true).assertExists()
        rule.onNodeWithTag("name-field").performTextReplacement("My evening"); settle(5)
        rule.onAllNodesWithText("Save").onLast().performClick(); settle(10)
        assertEquals("My evening" to songs, MusicStore.all.playlists.single().let { it.name to it.tunes })
        assertEquals("Saved as “My evening”", Player.notice)
        tapTag("queue-save"); tap("Add to a playlist…")
        assertEquals(songs, Library.filing)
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

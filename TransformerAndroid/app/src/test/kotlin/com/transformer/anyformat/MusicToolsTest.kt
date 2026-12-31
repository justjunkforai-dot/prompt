package com.transformer.anyformat

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Beside
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.json
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.ListWriter
import com.transformer.anyformat.music.Lyrics
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Replay
import com.transformer.anyformat.music.SoundFacts
import com.transformer.anyformat.music.SoundKind
import com.transformer.anyformat.music.Taste
import com.transformer.anyformat.music.Tune
import com.transformer.anyformat.ui.CardState
import com.transformer.anyformat.ui.Covers
import com.transformer.anyformat.ui.Doors
import com.transformer.anyformat.ui.Library
import com.transformer.anyformat.ui.LyricLine
import com.transformer.anyformat.ui.LyricsPick
import com.transformer.anyformat.ui.MusicFront
import com.transformer.anyformat.ui.MusicRoute
import com.transformer.anyformat.ui.CardPictures
import com.transformer.anyformat.ui.ReplayCard
import com.transformer.anyformat.ui.ReplayRow
import com.transformer.anyformat.ui.Root
import com.transformer.anyformat.ui.SongPicking
import com.transformer.anyformat.ui.TransformerTheme
import com.transformer.anyformat.ui.lyricsCard
import com.transformer.anyformat.ui.ownCover
import com.transformer.anyformat.ui.replayPicture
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
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The phone's pictures. It remembers what was put in last: name and folder. */
class FakePictures : ContentProvider() {
    override fun onCreate() = true
    override fun insert(uri: Uri, values: ContentValues?): Uri? { if (isFull) return null; last = values!!.getAsString("_display_name") to values.getAsString("relative_path"); return Uri.withAppendedPath(uri, "1") }
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?) = null
    override fun getType(uri: Uri) = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    companion object { var last: Pair<String, String>? = null; var isFull = false }
}

/** Picking songs, taking things back, parts of a song, details, pictures: the tools around the music. */
class MusicToolsTest : ScreenTest() {
    @Before fun fill() { Player.notice = null; Covers.forget(); Covers.stub = MusicSamples::cover; Downloader.stub = { name, about -> MusicSamples.site(name, about.toString()) }; MusicStore.replace(MusicStore.Contents()) }
    @After fun empty() { ForYou.forget(); Covers.stub = null; Downloader.stub = null; Library.music = emptyList(); Library.filing = null; Library.details = null; MusicStore.replace(MusicStore.Contents()); MusicFront.replace(null); Player.close() }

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
        val small = done { CardPictures.square(source(wide)) }!!
        val image = BitmapFactory.decodeByteArray(small, 0, small.size)
        assertEquals(listOf(600, 600), listOf(image.width, image.height))
        assertTrue("only the middle is left", listOf(3, 300, 596).all { Color.blue(image.getPixel(it, 300)) > 200 })
        assertTrue(small.size < 120_000)
        assertNull(done { CardPictures.square(source("no picture".toByteArray())) })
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

    // MARK: Looking back

    /** Forty days of music. Only the look back is told about it: nothing is learned from it, and nothing is saved. */
    @Suppress("UNCHECKED_CAST") private fun heard(listens: List<Taste.Listen>) { (ForYou::class.java.getDeclaredField("learned\$delegate").apply { isAccessible = true }.get(null) as MutableState<Taste>).value = Taste(listens) }
    private fun history(): List<Taste.Listen> {
        val days = Replay.Days(); val today = days.day(System.currentTimeMillis())
        return (40 downTo 1).filter { it % 11 != 10 }.flatMap { day -> List(14) { n -> Taste.Listen(MusicSamples.song((n * n + day) % 23), days.begin(today.minusDays(day.toLong())) + 3_600_000L * (if (n % 3 == 0) 8 else 20) + n * 180_000L, if (n % 6 == 5) 0.1 else 1.0, n % 6 == 5, false) } }
    }

    @Test fun lookingBack() {
        heard(history())
        show(MusicRoute.Replay(Replay.Period.week, 1))
        rule.onNodeWithTag("replay-title").assertTextEquals("Last week")
        rule.onNodeWithTag("replay-minutes").assertExists()
        picture("music/replay")
        rule.onNodeWithTag("replay").performTouchInput { swipeUp(height * 0.75f, height * 0.12f, 2500) }; settle()
        tapTag("replay-all-Songs"); settle()
        rule.onNodeWithText("Show fewer").assertExists()
        picture("music/replay-lists")
        rule.onNodeWithTag("replay").performTouchInput { swipeDown(durationMillis = 100) }; settle()
        rule.onNodeWithContentDescription("Later").performClick(); settle(30)
        rule.onNodeWithTag("replay-title").assertTextEquals("This week")
        rule.onNodeWithContentDescription("Later").assertIsNotEnabled()
        tap("All time"); settle(30)
        rule.onNodeWithTag("replay-title").assertTextEquals("All time")
        rule.onNodeWithContentDescription("Earlier").assertDoesNotExist()
        tapTag("replay-share")
        wait("the picture should be drawn") { rule.mainClock.advanceTimeBy(48); rule.onAllNodesWithTag("replay-picture").fetchSemanticsNodes().isNotEmpty() }; settle()
        rule.onNodeWithTag("card-share").assertIsEnabled()
        picture("music/replay-share")
        FakePictures.isFull = true
        Robolectric.setupContentProvider(FakePictures::class.java, MediaStore.AUTHORITY)
        tapTag("card-save"); settle()
        rule.onNodeWithText("It couldn't be saved.", substring = true).assertExists()
        // Now there's room.
        val place = Uri.parse("content://media/external/images/media/1"); val saved = ByteArrayOutputStream()
        FakePictures.isFull = false
        shadowOf(App.context.contentResolver).registerOutputStream(place, saved)
        tapTag("card-save")
        wait("the picture should be saved") { rule.mainClock.advanceTimeBy(48); rule.onAllNodesWithText("Saved").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("It couldn't be saved.", substring = true).assertDoesNotExist()
        assertEquals("Replay All time.png" to "Pictures/Transformer", FakePictures.last)
        assertEquals(1080, BitmapFactory.decodeByteArray(saved.toByteArray(), 0, saved.size()).width)
    }

    @Test fun nothingToLookBackAt() {
        heard(emptyList())
        show(MusicRoute.Replay(Replay.Period.month, 0))
        rule.onNodeWithText("Nothing yet. Play some music and look again.").assertExists()
        rule.onNodeWithTag("replay-share").assertDoesNotExist()
        rule.onNodeWithContentDescription("Earlier").assertIsNotEnabled()
        picture("music/replay-empty")
    }

    @Config(qualifiers = "w915dp-h412dp-land-420dpi")
    @Test fun lookingBackLyingDown() { heard(history()); show(MusicRoute.Replay(Replay.Period.always, 0)); picture("music/replay-land"); tapTag("replay-share"); settle(); picture("music/replay-share-land") }

    /** On Mondays and on the first of the month. */
    @Test fun waysToTheLookBack() {
        heard(history())
        val week = Replay(history(), Replay.Period.week, 1); val month = Replay(history(), Replay.Period.always)
        rule.mainClock.autoAdvance = false; Library.tab = Library.Tab.music; Library.music = emptyList()
        rule.setContent { TransformerTheme { LazyColumn(Modifier.fillMaxSize().padding(top = 60.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) { item { ReplayCard(Replay.Period.week, week) }; item { ReplayCard(Replay.Period.month, month) }; item { ReplayRow(Modifier.padding(horizontal = 20.dp)) } } } }
        settle(); picture("music/replay-ways")
        rule.onNodeWithText("Your last week").assertExists()
        rule.onAllNodesWithTag("replay-card").onFirst().performClick(); settle(5)
        assertEquals(MusicRoute.Replay(Replay.Period.week, 1), Library.music.last())
        Library.music = emptyList()
        tapTag("library-Replay")
        assertEquals(MusicRoute.Replay(Replay.Period.month, 0), Library.music.last())
    }

    private fun keep(image: Bitmap, name: String) = File("../build/shots/music/$name.png").apply { parentFile?.mkdirs() }.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }

    @Test fun pickingLines() {
        val lines = LyricLine.from(Lyrics(List(8) { Lyrics.Line(it * 3.0, "Line $it") }, true))
        assertEquals("one line always stays", listOf("Line 4"), LyricsPick(4).toggle(4)?.text(lines))
        val five = listOf(6, 1, 2, 7).fold(LyricsPick(4)) { pick, n -> pick.toggle(n)!! }
        assertNull("five are enough", five.toggle(3))
        assertEquals("in the order they're sung", listOf("Line 1", "Line 2", "Line 4", "Line 6", "Line 7"), five.text(lines))
        assertEquals(LyricsPick.MOST, five.toggle(1)!!.toggle(3)!!.text(lines).size)
    }

    @Test fun cardsAreDrawn() {
        val look = done { CardPictures.look(MusicSamples.song(2)) }
        assertNotNull(look.cover); assertEquals(4, look.tints.size)
        val replay = Replay(history() + Taste.Listen(MusicSamples.long, System.currentTimeMillis(), 1.0, false, false), Replay.Period.always)
        val full = done { CardPictures.draw(look.tints, replayPicture("30 Dec 2025 – 5 Jan 2026", replay, look)) }
        assertEquals(1080 to 1920, full.width to full.height)
        val little = done { CardPictures.draw(emptyList(), replayPicture("All time", Replay(listOf(Taste.Listen(tune("Heard"), System.currentTimeMillis(), 1.0, false, false)), Replay.Period.always), CardPictures.Look(null, emptyList()))) }
        assertEquals(1080 to 1920, little.width to little.height)
        val one = done { CardPictures.draw(look.tints, lyricsCard(MusicSamples.song(2), listOf("Only one line"), look)) }
        val five = done { CardPictures.draw(emptyList(), lyricsCard(MusicSamples.long, List(4) { "A line that is so long that it doesn't fit" } + "ضوء الصباح على البحر", CardPictures.Look(null, emptyList()))) }
        assertEquals(1080, one.width); assertEquals(1080, five.width)
        assertTrue("it grows with the words", five.height > one.height + 600)
        keep(full, "card-replay"); keep(little, "card-little"); keep(one, "card-line"); keep(five, "card-lines")
    }
}

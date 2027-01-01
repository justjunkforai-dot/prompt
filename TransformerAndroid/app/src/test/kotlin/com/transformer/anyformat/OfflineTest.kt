package com.transformer.anyformat

import android.Manifest
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.Samples
import com.transformer.anyformat.core.hash
import com.transformer.anyformat.core.json
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.LocalMusic
import com.transformer.anyformat.music.Music
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Offline
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.SongCache
import com.transformer.anyformat.music.SongFormat
import com.transformer.anyformat.music.SoundQuality
import com.transformer.anyformat.music.Taste
import com.transformer.anyformat.music.Tune
import com.transformer.anyformat.ui.Library
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What stands in for the phone's own music library. */
class FakeMedia : ContentProvider() {
    companion object {
        /** Path, title, artist, album, milliseconds, seconds. */
        var songs = listOf<List<Any?>>()
        var lists = mapOf<String, List<List<Any?>>>()
        fun begin(songs: List<List<Any?>>, lists: Map<String, List<List<Any?>>> = emptyMap()) {
            this.songs = songs; this.lists = lists
            Robolectric.setupContentProvider(FakeMedia::class.java, MediaStore.AUTHORITY)
            shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.READ_MEDIA_AUDIO)
        }
    }
    override fun onCreate() = true
    override fun query(uri: Uri, columns: Array<out String>?, which: String?, values: Array<out String>?, order: String?): Cursor {
        val answer = MatrixCursor(columns)
        val names = lists.keys.toList()
        if (uri == MediaStore.Audio.Media.EXTERNAL_CONTENT_URI) songs.forEach { answer.addRow(it) }
        else if (uri.lastPathSegment == "playlists") names.forEachIndexed { n, name -> answer.addRow(listOf(n, name)) }
        else lists.getValue(names[uri.pathSegments[uri.pathSegments.size - 2].toInt()]).forEach { answer.addRow(it) }
        return answer
    }
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, which: String?, values: Array<out String>?) = 0
    override fun update(uri: Uri, new: ContentValues?, which: String?, values: Array<out String>?) = 0
}

/** What plays without internet, and how it gets here. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = QuietApp::class)
class OfflineTest {
    private fun tune(key: String, title: String = key) = Tune("song", "youtube", key, title, artist = "Transformer", duration = 4.0)
    private val original = SoundQuality.original
    /** Puts a song into the cache, as if it had been played. */
    private fun play(tune: Tune, size: Int = 1000, days: Double = 0.0): File {
        val file = File(SongCache.folder(tune, original), "song.webm").apply { writeBytes(ByteArray(size)) }
        SongCache.remember(Music.Ready(tune, file = file.path, format = "Opus"), tune, original)
        file.parentFile!!.setLastModified(System.currentTimeMillis() - (days * 86_400_000).toLong())
        return file
    }

    @Before fun begin() {
        Paths.documents.deleteRecursively()
        MusicStore.replace(MusicStore.Contents())
        Offline.network(on = true, mobile = false)
        Offline.isChosen = false
        for (key in Offline.kept) Offline.keep(key, false)
        SongCache.clear()
        Prefs.set("song-cache", null)
        Player.notice = null
    }
    @After fun end() { Downloader.stub = null; Offline.isChosen = false; Offline.network(on = true, mobile = false) }

    // MARK: The cache

    /** An imported name was played before anybody looked it up: the file belongs to the real song afterwards. */
    @Test fun anImportedNameGivesItsFileToTheSong() {
        val name = Tune("song", "match", "test-name", "Name")
        val song = tune("test-song", "Song")
        val file = File(SongCache.folder(name, original), "song.webm").apply { writeText("sound") }
        val ready = SongCache.claim(Music.Ready(song, file = file.path), name, original)
        SongCache.remember(ready, name, original)
        assertEquals("sound", File(ready.file!!).readText())
        assertEquals(ready.file, SongCache.find(song, original)?.file)
        assertNull(SongCache.find(name, original))
        assertEquals(listOf(song.id), SongCache.songs().map { it.id })
        // Played once more under its name, while the song is here: only one file stays.
        val again = File(SongCache.folder(name, original), "song.webm").apply { writeText("again") }
        assertEquals("sound", File(SongCache.claim(Music.Ready(song, file = again.path), name, original).file!!).readText())
        assertFalse(again.exists())
        assertEquals("somebody else's file stays where it is", "/x/y", SongCache.claim(Music.Ready(song, file = "/x/y"), name, original).file)
    }

    @Test fun theOldestGoWhenThereIsNoRoom() {
        Prefs.set("song-cache", 1)
        val files = (0 until 4).map { play(tune("song$it"), 400_000, days = it + 1.0) }
        val empty = SongCache.folder("nothing came").apply { setLastModified(System.currentTimeMillis() - 3 * 86_400_000) }
        assertEquals(listOf("song0", "song1", "song2", "song3"), SongCache.songs().map { it.key })
        assertTrue(SongCache.size > 1_600_000)
        assertNotNull("looking at one makes it young again", SongCache.find(tune("song3"), original))
        SongCache.prune(keeping = listOf(files[2].parentFile!!))
        assertEquals("the one that plays doesn't count", listOf(true, false, true, true), files.map { it.exists() })
        assertFalse(empty.exists())
        SongCache.forget(tune("song0"), original)
        assertFalse(files[0].exists())
        SongCache.clear()
        assertEquals(0, SongCache.size)
        assertTrue(SongCache.songs().isEmpty())
    }

    @Test fun addressesStopWorking() {
        val song = tune("address")
        SongCache.remember(Music.Ready(song, url = "https://x/1"), song, original)
        assertEquals("https://x/1", SongCache.find(song, original)?.url)
        assertTrue("an address isn't a song on the phone", SongCache.songs().isEmpty())
        val station = tune("radio")
        SongCache.remember(Music.Ready(station, url = "https://x/2", live = true), station, original)
        assertNull(SongCache.find(station, original))
        // As the Swift app writes it: the date in seconds since 2001, and an address in a folder that has moved since.
        fun write(date: Long, about: String) = File(File(SongCache.home, hash(song.id + "|original")), "ready.json").writeText("""{"ready":{"item":{"kind":"song","source":"youtube","id":"address","title":"New name"},$about},"date":${(date - 978_307_200_000) / 1000.0},"tune":{"kind":"song","source":"youtube","id":"address","title":"address"}}""")
        write(System.currentTimeMillis() - 3 * 3_600_000, """"url":"https://x/1"""")
        assertNull("after some hours", SongCache.find(song, original))
        write(0, """"file":"/var/mobile/Containers/Data/Application/ABC/Library/Caches/songs/x/song.m4a","format":"AAC","length":4""")
        assertNull(SongCache.find(song, original))
        val file = File(SongCache.folder(song, original), "song.m4a").apply { writeText("sound") }
        assertEquals("only the name counts", file.path, SongCache.find(song, original)?.file)
        assertEquals(listOf("New name"), SongCache.songs().map { it.title })
    }

    // MARK: Without internet

    @Test fun offlineMode() {
        val here = tune("here")
        val away = tune("away")
        play(here)
        assertTrue(Offline.canPlay(away))
        Offline.isChosen = true
        done { Offline.lookNow() }
        assertTrue("what was played is still here", Offline.canPlay(here))
        assertFalse(Offline.canPlay(away))
        assertTrue("the user's own files always are", Offline.canPlay(Tune.file(File("/sdcard/Music/a.mp3"))))
        assertEquals(listOf(here.id), Offline.songs.map { it.id })
        assertTrue(Prefs.bool("offline-mode"))
        val problem = runCatching { done { Music.search("anything", "all") } }.exceptionOrNull()
        assertTrue("no searching while offline: $problem", problem?.message?.contains("Offline mode") == true)
        // Saved ones come first, and nothing comes twice.
        val saved = File(Paths.documents, "Music/here.opus").apply { parentFile!!.mkdirs(); writeText("sound") }
        MusicStore.downloaded(here, saved, "Opus", SongFormat.original)
        assertTrue(Offline.has(here))
        play(tune("other"))
        done { Offline.lookNow() }
        assertEquals(listOf("here", "other"), Offline.songs.map { it.key })
    }

    @Test fun theConnectionComesAndGoes() {
        Offline.network(on = false, mobile = false)
        idle(1000)
        assertFalse("between Wi-Fi and mobile data there's a moment without either", Offline.isOn)
        Offline.network(on = true, mobile = true)
        idle(3000)
        assertFalse(Offline.isOn)
        assertTrue(Offline.isMobile && SoundQuality.isMobile && !Offline.mayFetch)
        Prefs.set("mobile-downloads", true)
        assertTrue(Offline.mayFetch)
        Prefs.set("mobile-downloads", null)
        Offline.network(on = false, mobile = true)
        idle(1700)
        assertTrue(Offline.isOn && !Offline.isChosen && !Offline.mayFetch)
        val problem = runCatching { done { Music.home() } }.exceptionOrNull()
        assertEquals("You're offline. Songs that are on this phone still play.", problem?.message)
        Offline.network(on = true, mobile = false)
        assertTrue(Offline.isConnected && !SoundQuality.isMobile && Offline.mayFetch)
    }

    // MARK: Lists that are kept

    private val asked = ArrayList<String>()
    /** Every song can be fetched, except those called "broken". */
    private fun site(name: String, about: JsonObject): String? = when (name) {
        "music-keep", "music-stock" -> {
            val item = json.decodeFromJsonElement(Tune.serializer(), about.getValue("item"))
            asked += item.key
            if (item.key == "broken") """{"error":"It isn't there."}""" else {
                val file = File(about.getValue("folder").jsonPrimitive.content, "${item.title}.opus").apply { writeText("sound of ${item.title}") }
                """{"file":"${file.path}","format":"Opus 160 kbps","item":${json.encodeToString(item)}}"""
            }
        }
        else -> """{"error":"The site didn't answer."}"""
    }

    @Test fun keepingAPlaylistOnThePhone() {
        Downloader.stub = ::site
        Offline.start()
        val song = tune("kept", "Kept song")
        val list = MusicStore.makePlaylist("Kept list", listOf(song, tune("broken"), Tune("station", "radio", "r", "Radio"), Tune("song", "match", "m", "Only a name")))
        assertNull(MusicStore.file(song))
        Offline.keep(list.id, true)
        wait("the song should be downloaded by itself") { MusicStore.file(song) != null && Library.jobs.isEmpty() }
        assertNull(Library.failure); assertNull(Library.note); assertNull(Library.result)
        assertEquals("Music/Kept list/Kept song.opus", MusicStore.file(song)!!.path)
        assertEquals(4, Offline.lists.single { it.key == list.id }.tunes.size)
        assertTrue(Offline.keeps(list.id) && list.id in Prefs.texts("kept-lists"))
        assertEquals(listOf("kept", "broken"), asked)
        // What's added later comes too. What didn't work isn't tried again.
        MusicStore.add(listOf(tune("later")), list.id)
        wait("the new song should come") { MusicStore.file(tune("later")) != null && Library.jobs.isEmpty() }
        assertEquals(listOf("kept", "broken", "later"), asked)

        // Its folder gets another name: the song is still known.
        val folder = MusicStore.file(song)!!.file.parentFile!!
        Library.rename(folder, "Renamed")
        assertFalse(folder.exists())
        assertNotNull("found under its new address", MusicStore.file(song))

        // Deleted by hand: it doesn't come back, until the user wants the list again.
        MusicStore.removeDownload(song)
        assertTrue(song.id in MusicStore.removed)
        idle(6000); Thread.sleep(100); idle(6000)
        assertTrue(Library.jobs.isEmpty())
        assertNull(MusicStore.file(song))
        assertEquals(3, asked.size)
        Offline.keep(list.id, false)
        assertTrue(Offline.lists.isEmpty())
        Offline.keep(list.id, true)
        wait("asked for again, it should be downloaded again") { MusicStore.file(song) != null && Library.jobs.isEmpty() }

        // Two names for one file are one download.
        val count = MusicStore.downloads.size
        val other = tune("other", "Other name")
        MusicStore.downloaded(other, MusicStore.file(song)!!.file, null, SongFormat.original)
        assertEquals(count, MusicStore.downloads.size)
        assertTrue(MusicStore.downloadNames.containsAll(listOf(song.id, other.id)))
        Library.delete(listOf(MusicStore.file(song)!!.file))
        assertTrue(MusicStore.downloadNames.none { it == song.id || it == other.id })
        MusicStore.wantAgain(listOf(song, other))
    }

    /** "Stop" in the notification ends everything. Nothing starts again behind somebody's back, but a list that's wanted once more comes. */
    @Test fun stoppedListsCanBeWantedAgain() {
        val gate = CountDownLatch(1)
        Downloader.stub = { name, about -> gate.await(20, TimeUnit.SECONDS); site(name, about) }
        val songs = listOf(tune("first"), tune("second"))
        val lists = songs.map { MusicStore.makePlaylist("List of ${it.title}", listOf(it)).id }
        for (id in lists) Offline.keep(id, true)
        wait("both should be in the line") { Library.jobs.size == 2 }
        Library.cancelEverything()
        gate.countDown()
        wait("it should be quiet") { Library.jobs.isEmpty() }
        Offline.sync(after = 0.0)
        idle(5000); Thread.sleep(100); idle(5000)
        assertTrue("it was stopped", Library.jobs.isEmpty() && songs.all { MusicStore.file(it) == null })
        for (id in lists) { Offline.keep(id, false); Offline.keep(id, true) }
        wait("wanted again, both should come") { songs.all { MusicStore.file(it) != null } && Library.jobs.isEmpty() }
    }

    @Test fun mobileDataIsNotUsed() {
        Downloader.stub = ::site
        val song = tune("later", "On Wi-Fi")
        MusicStore.like(listOf(song))
        Offline.network(on = true, mobile = true)
        Offline.keep("liked", true)
        assertEquals("The songs are downloaded as soon as you're on Wi-Fi.", Player.notice)
        idle(5000)
        assertTrue(asked.isEmpty() && Library.jobs.isEmpty())
        Offline.network(on = true, mobile = false)
        wait("on Wi-Fi it comes") { MusicStore.file(song) != null && Library.jobs.isEmpty() }
        assertEquals("Liked songs", Offline.lists.single().name)
    }

    @Test fun smartDownloads() {
        Downloader.stub = ::site
        Prefs.set("smart-downloads", true)
        val often = tune("often")
        ForYou.forget()
        repeat(3) { ForYou.heard(Taste.Listen(often, System.currentTimeMillis() - it * 1000L, 1.0, skipped = false, automatic = false)) }
        done { ForYou.profileNow() }
        Offline.sync(after = 0.0)
        wait("what's played most should be here") { SongCache.find(often, original)?.file != null && !Offline.isStocking }
        assertEquals(listOf("often"), asked)
        wait("and it should be known") { Offline.has(often) }
        Prefs.set("smart-downloads", null)
        ForYou.forget()
    }

    // MARK: The user's own files

    @Test fun musicOnThePhone() {
        val home = Paths.documents
        val mine = File(home, "Songs/note.wav").apply { parentFile!!.mkdirs(); writeBytes(Samples.tone(2.0, 440.0)); setLastModified(5_000_000) }
        File(home, ".hidden").mkdirs(); File(home, ".hidden/a.mp3").writeText("x"); File(home, "text.txt").writeText("x")
        LocalMusic.known = emptyMap()
        assertEquals(listOf("Songs/note.wav"), LocalMusic.find().map { it.key })
        assertFalse(LocalMusic.isAllowed)

        FakeMedia.begin(listOf(
            listOf("/storage/emulated/0/Music/Hello.mp3", "Hello", "Adele", "25", 295_000L, 9_000L),
            listOf("/storage/emulated/0/Rec/voice.m4a", "voice", "<unknown>", "Rec", 0L, 1_000L),
            listOf(mine.path, "A note", "Transformer", "<unknown>", 2_000L, 5_000L),
            listOf(home.path + "/gone.mp3", "Gone", null, null, 1_000L, 6_000L),
        ))
        assertTrue(LocalMusic.isAllowed)
        val found = LocalMusic.find()
        assertEquals("the latest first, and nothing twice", listOf("/storage/emulated/0/Music/Hello.mp3", "Songs/note.wav", "/storage/emulated/0/Rec/voice.m4a"), found.map { it.key })
        assertEquals(Tune("song", "file", "/storage/emulated/0/Music/Hello.mp3", "Hello", artist = "Adele", album = "25", duration = 295.0), LocalMusic.known[found[0].id])
        assertEquals("A note", LocalMusic.known.getValue(found[1].id).title)
        val voice = LocalMusic.known.getValue(found[2].id)
        assertTrue(voice.artist == null && voice.album == null && voice.duration == null)
        val read = done { LocalMusic.read(Tune.file(mine)) }
        assertEquals("note", read.title)
        assertEquals(2.0, read.duration!!, 0.1)
        assertEquals("gone", done { LocalMusic.read(Tune.file(File("/nowhere/gone.mp3"))) }.title)
    }

    /** A file that can't be read is put aside instead of being written over. */
    @Test fun unreadableFilesArePutAside() {
        val folder = Paths.fresh()
        val file = File(folder, "taste.json").apply { writeText("{broken") }
        assertNull(MusicStore.read<Taste>(file))
        assertFalse(file.exists())
        assertTrue(folder.list()!!.single().startsWith("taste-unreadable-"))
    }
}

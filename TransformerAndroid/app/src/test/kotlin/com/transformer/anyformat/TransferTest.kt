package com.transformer.anyformat

import android.app.NotificationManager
import android.net.Uri
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkManager
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.json
import com.transformer.anyformat.core.readJson
import com.transformer.anyformat.music.Arrivals
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.Fresh
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Offline
import com.transformer.anyformat.music.PhoneMusic
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Transfer
import com.transformer.anyformat.music.Tune
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Lists from other apps, and new songs that come by themselves. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = QuietApp::class)
class TransferTest {
    private var links = HashMap<String, List<String>>()
    private var isDown = false
    private val asked = ArrayList<String>()

    private fun song(title: String, artist: String = "Someone", key: String = title.lowercase()) = Tune("song", "youtube", key, title, artist = artist, art = "https://x/$key")
    /** Everything is found, except names with a question mark, and what's called "Nothing". */
    private fun site(name: String, about: JsonObject): String? {
        asked += name
        if (isDown) return """{"error":"The site didn't answer."}"""
        val items = about["items"]?.jsonArray.orEmpty()
        return when (name) {
            "music-match" -> items.joinToString(",", """{"found":[""", "]}") {
                val tune = json.decodeFromJsonElement(Tune.serializer(), it)
                val found = json.encodeToString(song(tune.title, tune.artist ?: "Someone").copy(kind = tune.kind))
                if (tune.title == "Nothing") """{"sure":false,"items":[]}""" else """{"sure":${'?' !in tune.title},"items":[$found]}"""
            }
            "music-link" -> links[about.getValue("url").jsonPrimitive.content]?.let { songs -> """{"title":"List ${songs.size}","shelves":[{"title":"Songs","items":${json.encodeToString(songs.map { song(it) })}}]}""" } ?: """{"error":"This list is private."}"""
            "music-arrivals" -> items.joinToString(",", """{"lists":[""", "]}") { item ->
                val artist = item.jsonObject.getValue("title").jsonPrimitive.content
                val known = item.jsonObject["known"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }
                val songs = links[artist] ?: return@joinToString """{"songs":[]}"""
                """{"known":${json.encodeToString(songs)},"songs":${json.encodeToString(songs.filter { it !in known }.map { song(it, artist) })}}"""
            }
            else -> """{"error":"Not in this test."}"""
        }
    }

    @Before fun begin() {
        Downloader.stub = ::site
        MusicStore.replace(MusicStore.Contents())
        ForYou.forget()
        Offline.isChosen = false
        Offline.network(on = true, mobile = false)
        Transfer.stopReading()
        Transfer.replace(Transfer.Memory())
        Transfer.haul = null; Transfer.problem = null; Transfer.report = null; Player.notice = null
    }
    @After fun end() { wait("nothing should be left over") { !Fresh.isChecking && !ForYou.isWorking && !Transfer.isFinding }; Downloader.stub = null; ForYou.forget() }

    private fun read(vararg files: File) {
        Transfer.read(files.map { Uri.fromFile(it) })
        wait("it should be read") { Transfer.haul != null || Transfer.problem != null }
    }
    private fun bringAll() { val haul = Transfer.haul!!; Transfer.bring(haul, haul.lists.mapTo(HashSet()) { it.id }, albums = true, artists = true, history = true) }
    private fun found() = wait("the songs should be looked up") { !Transfer.isFinding }

    @Test fun whichFilesAreExports() {
        assertTrue(listOf("my_spotify_data.zip", "spotify_playlists.zip", "My Spotify Library.csv").all(Transfer::isExport))
        assertFalse(listOf("photos.zip", "spotify.mp3", "table.csv").any(Transfer::isExport))
    }

    /** A ZIP like the one Spotify sends. */
    @Test fun bringingPlaylistsOver() {
        val mark = "transfer-test"
        val zip = File(Paths.fresh(), "my_spotify_data.zip")
        Offline.isChosen = true  // nothing is looked up meanwhile
        fun bring(vararg songs: String) {
            ZipOutputStream(zip.outputStream()).use { all ->
                fun add(name: String, text: String) { all.putNextEntry(ZipEntry("Spotify Account Data/$name")); all.write(text.encodeToByteArray()) }
                add("Playlist1.json", """{"playlists":[{"name":"$mark","items":[${songs.joinToString(",") { """{"track":{"trackName":"$it","artistName":"$mark"}}""" }}]}]}""")
                add("YourLibrary.json", """{"tracks":[{"artist":"$mark","track":"Liked"}],"albums":[{"artist":"$mark","album":"Whole"}],"artists":[]}""")
                add("ReadMeFirst.txt", "Read this first - it explains everything")
                add("__MACOSX/._Playlist1.json", "junk - junk")
            }
            read(zip)
            assertNull(Transfer.problem)
            assertEquals(setOf("Liked songs", mark), Transfer.haul!!.lists.map { it.name }.toSet())
            bringAll()
            assertNull(Transfer.haul)
        }
        bring("One", "Two", "One")
        assertEquals("2 lists, 3 new songs and 1 album", Transfer.report)
        val list = MusicStore.all.playlists.single()
        assertEquals(listOf("One", "Two"), list.tunes.map { it.title })
        assertTrue(MusicStore.all.liked.any { it.artist == mark } && MusicStore.all.saved.single().kind == "album")

        // Found songs take the names' places, and two names for one song become one.
        val song = song("One", mark)
        MusicStore.found(mapOf(list.tunes[0].id to song))
        assertEquals(listOf("youtube", "match"), MusicStore.playlist(list.id)!!.tunes.map { it.source })

        // The same playlist again: only what's new, in the same place.
        bring("One", "Two", "Three")
        assertEquals(listOf("One", "Two", "Three"), MusicStore.playlist(list.id)!!.tunes.map { it.title })
        assertEquals(1, MusicStore.all.playlists.size)
        assertEquals(1, MusicStore.all.liked.size)
        assertEquals("2 lists, 1 new song and 1 album", Transfer.report)
        MusicStore.found(list.tunes.associate { it.id to song })
        assertEquals(listOf("One", "Three"), MusicStore.playlist(list.id)!!.tunes.map { it.title })

        // What the user takes out doesn't come back with the next look at the other app.
        MusicStore.change(list.id) { one -> one.copy(tunes = one.tunes.filter { it.title != "Three" }) }
        bring("One", "Two", "Three", "Four")
        assertEquals(listOf("One", "Four"), MusicStore.playlist(list.id)!!.tunes.map { it.title })

        // Written down in the way the iPhone does it, the songs before the note.
        val note = File(Paths.support, "transfer.json")
        wait("it should be written down") { note.readJson<Transfer.Memory>()?.lists?.get(mark)?.names?.size == 4 }
        assertEquals(1, File(Paths.support, "music.json").readJson<MusicStore.Contents>()!!.playlists.size)
        assertFalse(Transfer.canSync)

        // A deleted list comes back whole when it's brought again.
        MusicStore.deletePlaylist(list.id)
        bring("One", "Two")
        assertEquals(2, MusicStore.all.playlists.single().tunes.size)
        MusicStore.forget(MusicStore.names.mapTo(HashSet()) { it.id })
        assertTrue(MusicStore.names.isEmpty() && Transfer.doubts.isEmpty())
    }

    @Test fun whatTheIPhoneWroteOpens() {
        val memory = json.decodeFromString<Transfer.Memory>("""{"lists":{"apple 1":{"playlist":"E621E1F8-C36C-495A-93FC-0C247A3E6E5F","isLiked":false,"names":["match:a"]},"Liked songs":{"isLiked":true,"names":[]}},"refused":["apple library"],"synced":757382400,"doubts":[{"name":{"kind":"song","source":"match","id":"n","title":"N"},"options":[{"kind":"song","source":"youtube","id":"y","title":"Y"}]}]}""")
        assertEquals("E621E1F8-C36C-495A-93FC-0C247A3E6E5F", memory.lists.getValue("apple 1").playlist)
        assertEquals(1_735_689_600_000, memory.synced)
        assertEquals("Y", memory.doubts.single().found.single().title)
        assertTrue(""""options":[{""" in json.encodeToString(memory))
        val fresh = json.decodeFromString<Fresh.Memory>("""{"known":{"youtube:UC1":["1","2"]},"songs":[{"tune":{"kind":"song","source":"youtube","id":"y","title":"Y"},"date":757382400,"isStart":false}],"checked":757382400,"seen":-63114076800,"turn":3}""")
        assertEquals(1, fresh.unseen)
        assertEquals(1_735_689_600_000, fresh.songs.single().date)
        assertEquals("nobody has looked yet", json.encodeToString(fresh), json.encodeToString(json.decodeFromString<Fresh.Memory>(json.encodeToString(fresh))))
    }

    @Test fun namesBecomeSongs() {
        val names = (1..14).map { "Someone - Song $it" } + listOf("Someone - Maybe?", "Someone - Perhaps?", "Someone - Or?", "Someone - Nothing")
        Transfer.read(names.joinToString("\n"))
        wait("it should be read") { Transfer.haul != null }
        assertEquals("Pasted songs", Transfer.haul!!.lists.single().name)
        bringAll()
        assertTrue(Transfer.isFinding && Transfer.total == 18)
        found()
        assertEquals(18, Transfer.done)
        val list = MusicStore.all.playlists.single()
        fun tunes() = MusicStore.playlist(list.id)!!.tunes
        assertEquals(14, tunes().count { it.source == "youtube" })
        assertEquals("they stay in their places", "Song 1", tunes()[0].title)
        assertEquals(8, Transfer.latest.size)
        // What isn't sure waits for the user.
        assertEquals(listOf("Maybe?", "Perhaps?", "Or?", "Nothing"), Transfer.doubts.map { it.name.title })
        assertEquals(1, Transfer.doubts[0].found.size)
        Transfer.settle(Transfer.doubts[0], song("Really"))
        assertEquals("Really", tunes()[14].title)
        Transfer.leaveOut(Transfer.doubts.first { it.name.title == "Perhaps?" })
        assertEquals(17, tunes().size)
        Transfer.settleAll()
        assertEquals(listOf("Nothing"), Transfer.doubts.map { it.name.title })
        assertEquals("youtube", tunes().first { it.title == "Or?" }.source)
        Transfer.resume()
        assertFalse("what nobody knows isn't asked for again", Transfer.isFinding)
        MusicStore.deletePlaylist(list.id)
        assertTrue("its list is gone, and so is the question", Transfer.doubts.isEmpty())
    }

    @Test fun findingStopsAndGoesOn() {
        isDown = true
        Transfer.read("A - One\nB - Two")
        wait("it should be read") { Transfer.haul != null }
        bringAll()
        found()
        assertEquals("The site didn't answer.", Transfer.stopped)
        assertEquals(4, asked.count { it == "music-match" })
        isDown = false
        Transfer.resume()
        assertNull(Transfer.stopped)
        found()
        assertTrue(MusicStore.names.isEmpty())
        // Artists from the other app count as liked.
        val artist = Tune("artist", "match", "artist x", "Queen")
        MusicStore.keep(listOf(artist))
        Transfer.resume(again = true)
        found()
        assertEquals(listOf("Queen"), ForYou.taste.starters.map { it.title })
    }

    @Test fun listsBehindLinks() {
        val spotify = "https://open.spotify.com/playlist/abc"
        links[spotify + "?si=1"] = (1..100).map { "S$it" }
        links["https://youtube.com/playlist?list=1"] = listOf("One", "Two")
        Transfer.read("https://open.spotify.com/playlist/abc?si=1 https://youtube.com/playlist?list=1 https://x.com/private")
        wait("it should be read") { Transfer.haul != null }
        assertEquals("One link couldn’t be read. This list is private.", Transfer.problem)
        val haul = Transfer.haul!!
        assertEquals(listOf(spotify, "https://youtube.com/playlist?list=1"), haul.lists.map { it.id })
        assertEquals("Spotify only shows the first 100 songs of a link", haul.lists[0].note)
        Transfer.bring(haul, setOf(haul.lists[1].id), albums = false, artists = false, history = false)
        assertEquals("1 list and 2 new songs", Transfer.report)
        assertTrue(Transfer.canSync)

        // The list grows over there, and one song was taken out here.
        val list = MusicStore.all.playlists.single()
        MusicStore.change(list.id) { it.copy(tunes = it.tunes.drop(1)) }
        links["https://youtube.com/playlist?list=1"] = listOf("One", "Two", "Three")
        done { Transfer.sync() }
        assertEquals("it was looked at a moment ago", 1, MusicStore.playlist(list.id)!!.tunes.size)
        done { Transfer.sync(again = true) }
        assertEquals(listOf("Two", "Three"), MusicStore.playlist(list.id)!!.tunes.map { it.title })
        assertEquals("1 new song from your other app", Player.notice)
        isDown = true
        val before = Transfer.synced
        done { Transfer.sync(again = true) }
        assertEquals("nothing could be read, so it's tried again soon", before, Transfer.synced)
        MusicStore.deletePlaylist(list.id)
        assertFalse(Transfer.canSync)

        Transfer.problem = null
        isDown = false
        Transfer.read("https://x.com/private")
        wait("it can't be read") { Transfer.problem != null }
        assertEquals("This list is private.", Transfer.problem)
        assertNull(Transfer.step)
    }

    @Test fun thePhonesOwnLibrary() {
        fun row(name: String) = listOf<Any?>("/storage/emulated/0/Music/$name.mp3", name, "Artist", "Album", 200_000L, 1_000L)
        Transfer.readPhone()
        assertTrue("nobody can be asked", Transfer.problem!!.contains("Permissions"))
        FakeMedia.begin(emptyList())
        Transfer.problem = null
        Transfer.readPhone()
        wait("there's nothing") { Transfer.problem != null }
        FakeMedia.begin(listOf(row("One"), row("Two"), row("Three")), mapOf("Road trip" to listOf(row("Two"), row("One")), "Favorites" to listOf(row("Three")), "Empty" to emptyList()))
        Transfer.readPhone()
        wait("it should be read") { Transfer.haul != null }
        val haul = Transfer.haul!!
        assertEquals(listOf("Road trip", "Favorites", "Songs on this phone"), haul.lists.map { it.name })
        assertEquals(listOf(true, true, false), haul.lists.map { it.isWanted })
        Transfer.bring(haul, haul.lists.filter { it.isWanted }.mapTo(HashSet()) { it.id }, albums = false, artists = false, history = false)
        val list = MusicStore.all.playlists.single()
        assertEquals(listOf("Two", "One"), list.tunes.map { it.title })
        assertTrue("they play as they are", list.tunes.all { it.source == "file" && it.key.startsWith("/storage") })
        assertEquals(listOf("Three"), MusicStore.all.liked.map { it.title })
        assertFalse("nothing needs to be looked up", Transfer.isFinding)
        // Later there's another list, and a song more in the first one.
        FakeMedia.lists = mapOf("Road trip" to listOf(row("Two"), row("One"), row("Three")), "New one" to listOf(row("One")))
        done { Transfer.sync(again = true) }
        assertEquals(listOf("New one", "Road trip"), MusicStore.all.playlists.map { it.name }.sorted())
        assertEquals(3, MusicStore.playlist(list.id)!!.tunes.size)
        assertEquals("phone library", PhoneMusic.SONGS)
    }

    // MARK: New songs

    /** New songs come in by themselves; what was there when an artist was first looked at isn't news. */
    @Test fun newSongsAreTold() {
        fun artist(name: String) = Tune("artist", "youtube", "UC$name", name)
        val start = 1_800_000_000_000
        val both = listOf(artist("A"), artist("B"))
        val (first, nothing) = Fresh.Memory().take(both, listOf(Arrivals(listOf("1"), listOf(song("Old", "A"))), Arrivals()), start)
        assertTrue(nothing.isEmpty())
        assertEquals(0, first.unseen)
        assertEquals(listOf("Old"), first.songs.map { it.tune.title })
        assertNull("an artist that didn't answer is asked again", first.known["youtube:UCB"])

        val then = first.take(listOf(both[1]), listOf(Arrivals(listOf("7"))), start).first
        val later = start + 86_400_000
        val (memory, new) = then.take(both, listOf(Arrivals(listOf("1", "2"), listOf(song("One", "A"), song("Two", "A"), song("Old (Remastered)", "A"))), Arrivals(listOf("7", "8"), listOf(song("Three", "B")))), later)
        assertEquals(listOf("One", "Three", "Two"), new.map { it.title })
        assertEquals(listOf("One", "Three", "Two", "Old"), memory.songs.map { it.tune.title })
        assertEquals(3, memory.unseen)
        assertEquals(listOf("1", "2"), memory.known["youtube:UCA"])
        val seen = memory.copy(seen = later)
        assertEquals(0, seen.unseen)
        assertTrue(seen.take(both, listOf(Arrivals(listOf("1", "2")), Arrivals(listOf("7", "8"))), later).second.isEmpty())
    }

    @Test fun lookingForNewSongs() {
        Fresh.replace(Fresh.Memory())
        // Thirty artists that are followed, so it takes two questions.
        MusicStore.keep((1..30).map { Tune("artist", "youtube", "UC$it", "Artist $it") })
        for (n in 1..30) links["Artist $n"] = listOf("Old $n")
        done { Fresh.check() }
        assertEquals(2, asked.count { it == "music-arrivals" })
        assertEquals(30, Fresh.memory.known.size)
        assertEquals("New songs from artists you like. Fills itself", Fresh.mix!!.detail)
        assertNull("what was there isn't news", Player.notice)
        done { Fresh.check() }
        assertEquals("not again so soon", 2, asked.size)

        // Now two of them have something new. The app is closed, so there's a notification for those who want it.
        val manager = App.context.getSystemService(NotificationManager::class.java)
        links["Artist 3"] = listOf("Old 3", "Shiny", "Bright")
        done { Fresh.check(again = true) }
        assertEquals(0, manager.activeNotifications.size)
        assertEquals("2 new songs since you last looked", Fresh.mix!!.detail)
        assertEquals("Shiny", Fresh.mix!!.tunes[0].title)
        assertEquals("first when there's something new", "fresh", ForYou.cards.first().id)
        Fresh.look()
        assertEquals(0, Fresh.memory.unseen)
        Prefs.set("fresh-news", true)
        links["Artist 5"] = listOf("Old 5", "Loud")
        links["Artist 3"] = listOf("Old 3", "Shiny", "Bright", "Clear")
        done { Fresh.check(again = true) }
        val note = shadowOf(manager).allNotifications.single()
        assertEquals("New songs from 2 artists", shadowOf(note).contentTitle)
        assertEquals("transformer:show:fresh", shadowOf(note.contentIntent).savedIntent.dataString)
        wait("it should be kept") { File(Paths.support, "fresh.json").readJson<Fresh.Memory>()?.unseen == 2 }
        // An artist who isn't wanted any more.
        ForYou.blockArtistOf(song("Loud", "Artist 5"))
        assertTrue(Fresh.mix!!.tunes.none { it.artist == "Artist 5" })
        Prefs.set("fresh-news", null)
        Fresh.replace(Fresh.Memory())
        assertNull(Fresh.mix)
    }

    @Test fun theAppIsWokenNowAndThen() {
        // On a phone it begins by itself.
        if (!WorkManager.isInitialized()) WorkManager.initialize(App.context, Configuration.Builder().build())
        val manager = WorkManager.getInstance(App.context)
        fun planned() = manager.getWorkInfosForUniqueWork("fresh").get()
        Fresh.plan()
        wait("it should be planned") { planned().isNotEmpty() }
        val id = planned().single().id
        assertEquals(NetworkType.CONNECTED, planned().single().constraints.requiredNetworkType)
        assertEquals(6 * 3_600_000L, planned().single().periodicityInfo!!.repeatIntervalMillis)
        Fresh.plan()
        Thread.sleep(300)
        assertEquals("asking again changes nothing", listOf(id), planned().map { it.id })
        // What happens then.
        Fresh.replace(Fresh.Memory())
        MusicStore.keep(listOf(Tune("artist", "youtube", "UC1", "Artist 1")))
        links["Artist 1"] = listOf("Old")
        done { Fresh.wake() }
        assertEquals(1, Fresh.memory.songs.size)
        Fresh.replace(Fresh.Memory())
    }
}

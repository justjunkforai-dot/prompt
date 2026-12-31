package com.transformer.anyformat

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.media3.common.HeartRating
import androidx.media3.common.MediaItem
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaBrowser
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import androidx.test.core.app.ApplicationProvider
import com.google.common.util.concurrent.ListenableFuture
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.Samples
import com.transformer.anyformat.music.CoverProvider
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.PlayerService
import com.transformer.anyformat.music.SearchDoor
import com.transformer.anyformat.music.Shelves
import com.transformer.anyformat.music.Tune
import com.transformer.anyformat.music.Wishes
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config

/** The player as the lock screen, a car or a watch gets to know it: over a real connection, with real files. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = QuietApp::class)
class ServiceTest {
    private lateinit var folder: File
    private lateinit var service: ServiceController<PlayerService>
    private lateinit var browser: MediaBrowser
    private val app: Application get() = ApplicationProvider.getApplicationContext()

    @Before fun begin() {
        folder = runBlocking { Paths.temporary() }
        Prefs.set("autoplay", false); Prefs.set("crossfade", null)
        MusicStore.replace(MusicStore.Contents()); ForYou.forget()
        File(Paths.support, "queue.json").delete()
        Player.reset()
        Player.start()
        connect()
    }
    @After fun end() {
        Player.reset()
        browser.release()
        idle(100)
        if (PlayerService.alive != null) service.destroy()
        idle(100)
        folder.deleteRecursively(); Downloader.stub = null
    }
    private fun connect() {
        val name = ComponentName(app, PlayerService::class.java)
        service = Robolectric.buildService(PlayerService::class.java).create()
        shadowOf(app).setComponentNameAndServiceForBindService(name, service.get().onBind(Intent(MediaLibraryService.SERVICE_INTERFACE).setComponent(name)))
        browser = get(MediaBrowser.Builder(app, SessionToken(app, name)).buildAsync())
        shadowOf(app).setComponentNameAndServiceForBindService(name, null)
    }
    private fun <T> get(future: ListenableFuture<T>): T { wait("an answer") { future.isDone }; return future.get() }
    private fun inside(id: String): List<MediaItem> = get(browser.getChildren(id, 0, 100, null)).value!!

    private fun song(title: String, artist: String = "Artist of $title", seconds: Int = 20): Tune =
        Tune.file(File(folder, "$title.wav").apply { writeBytes(Samples.tone(seconds.toDouble(), 300.0)) }).copy(title = title, artist = artist, duration = seconds.toDouble())

    @Test fun theControlsGoToOurPlayer() {
        // Long ones: time goes by quickly in here.
        val songs = listOf("One", "Two", "Three").map { song(it, seconds = 300) }
        Player.play(songs)
        wait("it plays") { browser.isPlaying && browser.currentMediaItem != null }
        assertEquals("One", browser.mediaMetadata.title.toString()); assertEquals("Artist of One", browser.mediaMetadata.artist.toString())
        assertEquals(3, browser.mediaItemCount)
        wait("the length") { browser.duration == 300_000L }
        wait("time goes by") { browser.currentPosition > 300 }
        browser.pause()
        wait("it's paused") { !Player.isPlaying }
        browser.play()
        wait("it goes on") { Player.isPlaying }
        browser.seekTo(12_000)
        wait("it jumps") { Player.now >= 12 }
        browser.seekToNext()
        wait("the next one") { Player.tune == songs[1] && browser.currentMediaItemIndex == 1 && browser.mediaMetadata.title.toString() == "Two" }
        browser.seekToPreviousMediaItem()
        wait("back again") { Player.tune == songs[0] }
        browser.seekTo(2, 5000)
        wait("the third") { Player.tune == songs[2] }
        browser.shuffleModeEnabled = true
        wait("mixed") { Player.isShuffled }
        browser.repeatMode = androidx.media3.common.Player.REPEAT_MODE_ONE
        wait("once more") { Player.repeats == Player.Repeat.one }
        browser.setPlaybackSpeed(1.5f)
        wait("faster") { Player.speed == 1.5f }
        Player.speed = 1f; Player.nextRepeat()
        wait("what changes in the app is seen outside") { browser.repeatMode == androidx.media3.common.Player.REPEAT_MODE_OFF && browser.playbackParameters.speed == 1f }
    }

    @Test fun likingFromTheLockScreen() {
        val one = song("One")
        Player.play(listOf(one))
        wait("the buttons") { browser.mediaButtonPreferences.size == 3 }
        assertEquals(listOf("Like", "Shuffle", "Repeat"), browser.mediaButtonPreferences.map { it.displayName.toString() })
        get(browser.sendCustomCommand(SessionCommand("like", Bundle.EMPTY), Bundle.EMPTY))
        assertTrue(MusicStore.likes(one))
        wait("the heart is full") { browser.mediaButtonPreferences.first().displayName == "Remove from liked songs" && (browser.mediaMetadata.userRating as HeartRating).isHeart }
        get(browser.setRating(HeartRating(false)))
        assertFalse(MusicStore.likes(one))
        get(browser.sendCustomCommand(SessionCommand("repeat", Bundle.EMPTY), Bundle.EMPTY))
        assertEquals(Player.Repeat.all, Player.repeats)
        wait("the button says so") { browser.mediaButtonPreferences.any { it.displayName == "Repeats everything" } }
    }

    @Test fun theNotification() {
        Player.play(listOf(song("One"), song("Two")))
        val manager = app.getSystemService(NotificationManager::class.java)
        wait("the notification") { shadowOf(service.get()).lastForegroundNotification != null || manager.activeNotifications.isNotEmpty() }
        val note = shadowOf(service.get()).lastForegroundNotification ?: manager.activeNotifications.first().notification
        assertEquals("One", note.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("Artist of One", note.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals("player", note.channelId)
        println("CHECKED notification: ${note.actions.map { it.title }}")
        assertTrue(note.actions.size >= 4)
        assertEquals("Now playing", manager.getNotificationChannel("player").name.toString())
        Player.close()
        wait("it's gone with the music") { shadowOf(service.get()).isStoppedBySelf }
    }

    @Test fun shelvesForCars() {
        val songs = listOf(song("One"), song("Two"), song("Three"))
        MusicStore.like(songs.take(2))
        val list = MusicStore.makePlaylist("Running", songs)
        assertEquals("root", get(browser.getLibraryRoot(null)).value!!.mediaId)
        assertEquals(listOf("For you", "Liked songs", "Playlists", "On this phone", "Recently played"), inside("root").map { it.mediaMetadata.title.toString() })
        assertEquals(listOf("One", "Two"), inside("liked").map { it.mediaMetadata.title.toString() })
        val playlist = inside("playlists").single()
        assertEquals("Running", playlist.mediaMetadata.title.toString()); assertEquals("3 songs", playlist.mediaMetadata.subtitle.toString())
        assertTrue(playlist.mediaMetadata.isPlayable!! && playlist.mediaMetadata.isBrowsable!!)
        assertEquals("a page at a time", 1, get(browser.getChildren(playlist.mediaId, 1, 2, null)).value!!.size)
        assertEquals(LibraryResult.RESULT_ERROR_BAD_VALUE, get(browser.getChildren("nonsense", 0, 10, null)).resultCode)
        // A tap on the second song plays the whole list from there.
        browser.setMediaItem(inside(playlist.mediaId)[1]); browser.prepare(); browser.play()
        wait("the list plays") { Player.tune?.title == "Two" && Player.isPlaying }
        assertEquals(songs.map { it.id }, Player.queue.map { it.tune.id }); assertEquals(1, Player.index)
        // And the list itself, from the start.
        browser.setMediaItem(MediaItem.Builder().setMediaId("playlist:${list.id}").build()); browser.play()
        wait("from the start") { Player.tune?.title == "One" }
        browser.addMediaItem(inside("liked")[0])
        wait("one more in the queue") { Player.queue.size == 4 && Player.queue.last().tune.title == "One" }
        assertNotNull(get(browser.getItem("liked|${songs[0].id}")).value)
        assertEquals("One", inside("recent").first().mediaMetadata.title.toString())
    }

    @Test fun askedForByVoice() {
        val found = song("Harbour Lights", "Mila Storm")
        val asked = ArrayList<String>()
        Downloader.stub = { name, input -> asked += "$name $input"; if (name == "music-search") """{"shelves":[{"title":"Songs","items":[{"kind":"song","source":"file","id":"${found.key}","title":"Harbour Lights","artist":"Mila Storm"},{"kind":"song","source":"file","id":"other","title":"Harbour Nights","artist":"Else"}]}]}""" else null }
        browser.setMediaItem(MediaItem.Builder().setRequestMetadata(MediaItem.RequestMetadata.Builder().setSearchQuery("harbour lights by mila storm").build()).build()); browser.prepare(); browser.play()
        wait("it plays what was asked for") { Player.tune?.title == "Harbour Lights" && Player.isPlaying }
        assertEquals("one song, and similar ones follow by themselves", 1, Player.queue.size)
        assertEquals(LibraryResult.RESULT_SUCCESS, get(browser.search("harbour", null)).resultCode)
        assertEquals(2, get(browser.getSearchResult("harbour", 0, 10, null)).value!!.size)
        // Something of one's own needs no internet.
        asked.clear()
        MusicStore.makePlaylist("Köchin's Mix!", listOf(song("Pan"), song("Pot")))
        assertEquals(listOf("Pan", "Pot"), done { Wishes.find("Playlist kochin s mix") }.map { it.title })
        MusicStore.like(listOf(found))
        assertEquals(listOf("Harbour Lights"), done { Wishes.find("my liked songs") }.map { it.title })
        assertTrue(asked.isEmpty())
        Player.close()
        Robolectric.buildActivity(SearchDoor::class.java, Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).putExtra("query", "harbour lights")).create().get().let { assertTrue(it.isFinishing) }
        wait("the assistant's door") { Player.isPlaying && Player.tune?.title == "Harbour Lights" }
        assertEquals("transformer:player", shadowOf(app).nextStartedActivity?.dataString ?: "transformer:player")
    }

    @Test fun afterANewStart() {
        Player.play(listOf(song("One"), song("Two")), at = 1)
        wait("it plays") { Player.isPlaying && !Player.isLoading && Player.now > 1 }
        Player.pause(); Player.save()
        val kept = File(Paths.support, "queue.json").readText()
        browser.release(); Player.reset(); idle(1000)
        if (PlayerService.alive != null) service.destroy()
        // The phone was started anew, and somebody presses play on the headphones.
        File(Paths.support, "queue.json").writeText(kept)
        Player.start()
        connect()
        wait("the queue is back") { browser.mediaItemCount == 2 }
        assertEquals("Two", browser.mediaMetadata.title.toString())
        assertFalse(browser.isPlaying)
        assertTrue(browser.currentPosition > 900)
        browser.play()
        wait("on from there") { Player.isPlaying && Player.now > 1.2 && Player.tune?.title == "Two" }
    }

    @Test fun coversOnlyForWhatWasShown() {
        val covers = Robolectric.setupContentProvider(CoverProvider::class.java, "com.transformer.anyformat.covers")
        val tune = song("One").copy(art = "https://example.invalid/a.jpg")
        val link = CoverProvider.link(tune)!!
        assertEquals("content", link.scheme)
        assertEquals(tune, CoverProvider.find(link))
        assertNull(CoverProvider.link(Tune("song", "youtube", "x", "x")))
        assertThrows(FileNotFoundException::class.java) { covers.openFile(Uri.parse("content://com.transformer.anyformat.covers/https%3A%2F%2Fexample.com%2Fsecret"), "r") }
        assertThrows(SecurityException::class.java) { covers.openFile(link, "rw") }
        assertEquals(1, Shelves.words(tune.copy(explicit = true)).extras!!.getLong("android.media.IS_EXPLICIT"))
    }
}

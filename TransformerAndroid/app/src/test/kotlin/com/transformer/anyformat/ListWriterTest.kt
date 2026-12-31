package com.transformer.anyformat

import com.transformer.anyformat.music.ListReader
import com.transformer.anyformat.music.ListWriter
import com.transformer.anyformat.music.Transfer
import com.transformer.anyformat.music.Tune
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Playlists that leave the app, and come back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = QuietApp::class)
class ListWriterTest {
    private val songs = listOf(
        Tune("song", "youtube", "abc123", "Hello, World - Live", "Mila & Tom", "UC1", "One", "MPRE1", "https://example.com/a.jpg", 201.0, explicit = true, number = 3, twin = "xyz"),
        Tune("song", "soundcloud", "77", "“Grüße” 🎈", "Zoë", duration = 95.5, url = "https://soundcloud.com/zoe/gruesse"),
        Tune("station", "radio", "r1", "Radio One", detail = "Jazz", url = "https://example.com/stream"),
        Tune("song", "match", "spotify:track:1", "Only a name", "Somebody", album = "Two", duration = 180.0))

    private fun back(file: File) = ListReader.read(file.readBytes(), file.name)

    @Test fun playlistsComeBackAsTheyWere() {
        val file = ListWriter.file("Summer / 2026: hits?", songs, ListWriter.Kind.json)
        assertEquals("Summer 2026 hits - Transformer playlist.json", file.name)
        assertTrue("the app opens its own playlists as playlists", Transfer.isExport(file.name))
        val list = back(file).lists.single()
        assertEquals("Summer / 2026: hits?", list.name)
        assertEquals("every detail is still there", songs.take(3), list.tunes.take(3))
        assertEquals(listOf("Only a name", "Somebody", "match"), list.tunes.last().let { listOf(it.title, it.artist, it.source) })
    }

    @Test fun filesLeaveAsNames() {
        val file = Tune("song", "file", "Songs/Harbour.wav", "Harbour", "Mila Storm", album = "First Songs", duration = 200.0)
        val tune = back(ListWriter.file("Mine", listOf(file), ListWriter.Kind.json)).lists.first().tunes.first()
        assertEquals("the file isn't on the other phone", "match", tune.source)
        assertEquals(listOf("Harbour", "Mila Storm", "First Songs"), listOf(tune.title, tune.artist, tune.album))
        assertFalse("Songs/Harbour" in ListWriter.json("Mine", listOf(file)))
    }

    @Test fun playlistsForOtherPlayers() {
        val lines = ListWriter.m3u8("Night\nDrive", songs).split("\n")
        assertEquals(listOf("#EXTM3U", "#PLAYLIST:Night Drive", "#EXTINF:201,Mila & Tom - Hello, World - Live", "https://music.youtube.com/watch?v=abc123"), lines.take(4))
        assertEquals("#EXTINF:-1,Radio One", lines[6])
        assertFalse("every song has an address", "" in lines.dropLast(1))
        val list = back(ListWriter.file("Night Drive", songs, ListWriter.Kind.m3u8)).lists.first()
        assertEquals("Night Drive", list.name)
        assertEquals(songs.size, list.tunes.size)
        assertEquals(listOf("“Grüße” 🎈", "Zoë"), list.tunes[1].let { listOf(it.title, it.artist) })
    }

    @Test fun playlistsAsText() {
        assertEquals("Radio One\nSomebody - Only a name", ListWriter.text(songs.takeLast(2)))
        assertEquals("", ListWriter.text(emptyList()))
        // A name of nothing but signs, and one that's far too long.
        assertEquals("Playlist.m3u8", ListWriter.file("../..", emptyList(), ListWriter.Kind.m3u8).name)
        assertTrue(ListWriter.file("🎈".repeat(90), emptyList(), ListWriter.Kind.m3u8).name.length < 90)
    }
}

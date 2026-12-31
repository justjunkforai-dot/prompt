package com.transformer.anyformat

import android.os.Looper
import com.sun.net.httpserver.HttpServer
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.music.Deck
import com.transformer.anyformat.music.Disc
import com.transformer.anyformat.music.ExoDeck
import com.transformer.anyformat.music.Music
import com.transformer.anyformat.music.Stream
import com.transformer.anyformat.music.Tune
import java.io.File
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

/** The real engine with real files. What comes out of the loudspeaker can only be heard on a phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = QuietApp::class)
class ExoDeckTest : Deck.Listener {
    private lateinit var folder: File
    private lateinit var deck: ExoDeck
    private val log = ArrayList<String>()

    @Before fun begin() { folder = runBlocking { Paths.temporary() }; deck = ExoDeck(); deck.listener = this }
    @After fun end() { deck.release(); folder.deleteRecursively() }

    override fun changed(deck: Deck) {}
    override fun ready(deck: Deck, disc: Disc) { log += "ready ${disc.tune.title}" }
    override fun ended(deck: Deck, disc: Disc) { log += "ended ${disc.tune.title}" }
    override fun arrived(deck: Deck, disc: Disc) { log += "arrived ${disc.tune.title}" }
    override fun broke(deck: Deck, disc: Disc, error: Throwable) { log += "broke ${disc.tune.title}: ${error.message}" }
    override fun sought(deck: Deck) { log += "sought" }

    private fun wav(name: String, seconds: Double, pitch: Double): File {
        val rate = 44100; val count = (rate * seconds).toInt()
        val data = ByteBuffer.allocate(44 + count * 4).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + count * 4).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(rate).putInt(rate * 4).putShort(4).putShort(16).put("data".toByteArray()).putInt(count * 4)
        for (n in 0 until count) { val s = (sin(2 * PI * pitch * n / rate) * 9000).toInt().toShort(); data.putShort(s).putShort(s) }
        return File(folder, "$name.wav").apply { writeBytes(data.array()) }
    }
    private fun disc(name: String, seconds: Double, pitch: Double = 300.0) = Disc(Music.Ready(Tune("song", "file", name, name), file = wav(name, seconds, pitch).path), Tune("song", "file", name, name))
    private fun until(what: String, seconds: Int = 20, done: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000
        while (!done()) {
            assertTrue("waited too long: $what; $log at ${deck.time} ${deck.status}", System.currentTimeMillis() < end)
            ShadowSystemClock.advanceBy(10, TimeUnit.MILLISECONDS)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(1)
        }
    }

    @Test fun oneAfterTheOther() {
        val one = disc("One", 2.0); val two = disc("Two", 3.0)
        deck.advances = true
        deck.put(one); deck.line(two); deck.play()
        until("the first") { one.isReady }
        assertEquals(2.0, one.length!!, 0.01)
        assertEquals("PCM", deck.kind!!.codec); assertEquals(44100, deck.kind!!.rate); assertEquals(2, deck.kind!!.channels)
        until("the second") { deck.disc === two && two.isReady }
        until("the end") { deck.status == Deck.Status.paused }
        assertEquals(listOf("ready One", "ended One", "ready Two", "arrived Two", "ended Two"), log)
        // Once more from the start.
        log.clear()
        deck.seek(0.0); deck.play()
        until("it plays again") { deck.time > 0.5 && deck.status == Deck.Status.playing }
        until("the end again") { "ended Two" in log }
        assertEquals(1, log.count { it == "ended Two" })
    }

    @Test fun itWaitsAtTheEnd() {
        val one = disc("One", 1.0); val two = disc("Two", 3.0)
        deck.put(one, at = 0.5); deck.line(two); deck.play()
        until("the end") { "ended One" in log }
        assertTrue(deck.disc === one)
        assertEquals(Deck.Status.paused, deck.status)
        deck.step()
        assertTrue(deck.disc === two)
        deck.play()
        until("the second") { deck.time > 0.3 && two.isReady }
        deck.pause()
        val time = deck.time
        assertEquals(Deck.Status.paused, deck.status)
        deck.seek(2.0)
        assertEquals(2.0, deck.time, 0.01)
        assertTrue(time < 2.9)
        deck.clear()
        assertTrue(deck.disc == null && deck.status == Deck.Status.paused && deck.time == 0.0)
    }

    @Test fun silenceAtTheEndIsLeftOut() {
        val one = disc("One", 6.0).apply { cut = 1.0 }; val two = disc("Two", 2.0)
        deck.advances = true
        deck.put(one); deck.line(two); deck.play()
        until("the second") { deck.disc === two }
        assertEquals(listOf("ended One"), log.filter { "ended" in it })
        until("it plays") { "arrived Two" in log }
        deck.drop(two)
        assertTrue(deck.disc == null)
    }

    @Test fun brokenFiles() {
        val file = File(folder, "bad.mp3").apply { writeText("This isn't a song at all.".repeat(500)) }
        deck.put(Disc(Music.Ready(Tune("song", "file", "Bad", "Bad"), file = file.path), Tune("song", "file", "Bad", "Bad"))); deck.play()
        until("the problem") { log.isNotEmpty() }
        assertEquals("broke Bad: This phone can't play this kind of sound.", log.first())
        val gone = Tune("song", "file", "Gone", "Gone")
        log.clear()
        deck.put(Disc(Music.Ready(gone, file = File(folder, "gone.mp3").path), gone)); deck.play()
        until("the other problem") { log.isNotEmpty() }
        assertEquals("broke Gone: The file isn't there any more.", log.first())
        val good = disc("Good", 1.0)
        deck.put(good); deck.play()
        until("a good one plays after it") { "ended Good" in log }
    }

    @Test fun fromTheInternet() {
        val song = wav("Net", 4.0, 300.0).readBytes()
        var calls = 0
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { call ->
            calls++
            val from = call.requestHeaders.getFirst("Range").removePrefix("bytes=").substringBefore('-').toInt()
            if (call.requestURI.path == "/gone") call.sendResponseHeaders(403, -1) else {
                call.responseHeaders.add("Content-Range", "bytes $from-${song.size - 1}/${song.size}"); call.sendResponseHeaders(206, (song.size - from).toLong())
                call.responseBody.write(song, from, song.size - from)
            }
            call.close()
        }
        server.start()
        try {
            val tune = Tune("song", "youtube", "Net", "Net")
            val base = "http://127.0.0.1:${server.address.port}"
            val stream = Stream.of("$base/song", null, File(folder, "cache").apply { mkdirs() })
            val disc = Disc(Music.Ready(tune, url = "$base/song"), tune, stream)
            deck.put(disc); deck.play()
            until("it plays") { deck.time > 0.5 }
            until("it's here") { stream.file != null }
            assertEquals("song.wav", stream.file!!.name)
            assertEquals(1, calls)
            deck.seek(3.0)
            until("the end") { "ended Net" in log }
            assertFalse(log.any { "broke" in it })
            log.clear()
            deck.put(Disc(Music.Ready(tune, url = "$base/gone"), tune, Stream.of("$base/gone", null)))
            deck.play()
            until("it's refused") { log.any { "broke" in it } }
            assertEquals("broke Net: The site answered with an error (403).", log.first { "broke" in it })
        } finally { server.stop(0) }
    }
}

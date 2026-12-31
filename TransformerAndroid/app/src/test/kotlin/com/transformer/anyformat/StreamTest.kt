package com.transformer.anyformat

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.music.Changed
import com.transformer.anyformat.music.Music
import com.transformer.anyformat.music.Refused
import com.transformer.anyformat.music.Spans
import com.transformer.anyformat.music.Stream
import com.transformer.anyformat.music.Tune
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.util.Collections
import java.util.concurrent.Executors
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Songs from a site that behaves, and from one that doesn't. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = QuietApp::class)
class StreamTest {
    private lateinit var server: HttpServer
    private val pool = Executors.newCachedThreadPool()
    private var song = Random(1).nextBytes(25_000_000).also { it[0] = 0x1A; it[1] = 0x45 }
    private lateinit var folder: File
    private lateinit var base: String
    /** What was asked for: the path and the range. */
    private val asked: MutableList<String> = Collections.synchronizedList(ArrayList())
    private val agents: MutableList<String?> = Collections.synchronizedList(ArrayList())
    /** Answers instead of the usual one when it returns true. */
    @Volatile private var special: (HttpExchange, Int) -> Boolean = { _, _ -> false }

    @Before fun begin() {
        folder = runBlocking { Paths.temporary() }
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = pool
        server.createContext("/") { call ->
            val number = synchronized(asked) { asked += call.requestURI.path + " " + call.requestHeaders.getFirst("Range"); asked.size }
            agents += call.requestHeaders.getFirst("User-Agent")
            try { if (!special(call, number)) answer(call) } catch (_: IOException) {} finally { call.close() }
        }
        server.start()
        base = "http://127.0.0.1:${server.address.port}"
    }
    @After fun end() { server.stop(0); pool.shutdownNow(); folder.deleteRecursively() }

    private fun range(call: HttpExchange): Pair<Int, Int> {
        val (from, to) = call.requestHeaders.getFirst("Range").removePrefix("bytes=").split("-")
        return from.toInt() to minOf(to.toInt() + 1, song.size)
    }
    /** Like a proper site. It hangs up after [cut] bytes, if that's given. */
    private fun answer(call: HttpExchange, cut: Int? = null) {
        val (from, to) = range(call)
        call.responseHeaders.add("Content-Type", "audio/webm; codecs=opus")
        if (from >= song.size) { call.responseHeaders.add("Content-Range", "bytes */${song.size}"); call.sendResponseHeaders(416, -1); return }
        call.responseHeaders.add("Content-Range", "bytes $from-${to - 1}/${song.size}")
        call.sendResponseHeaders(206, (to - from).toLong())
        call.responseBody.write(song, from, cut?.coerceAtMost(to - from) ?: (to - from))
        call.responseBody.flush()
    }
    private fun stream(path: String = "/song", folder: File? = this.folder, renew: (suspend () -> Music.Ready?)? = null) = Stream.of("$base$path", mapOf("User-Agent" to "Tester"), folder, renew)
    private fun read(stream: Stream, from: Int = 0, count: Int? = null): ByteArray {
        val source = stream.factory().createDataSource()
        val out = ByteArrayOutputStream()
        try {
            source.open(DataSpec(Uri.parse("song:x"), from.toLong(), count?.toLong() ?: C.LENGTH_UNSET.toLong()))
            val room = ByteArray(50_000)
            while (count == null || out.size() < count) { val n = source.read(room, 0, room.size); if (n < 0) break; out.write(room, 0, n) }
        } finally { source.close() }
        return out.toByteArray()
    }
    private fun waitFor(what: String, done: () -> Boolean) { val end = System.currentTimeMillis() + 10_000; while (!done()) { assertTrue("waited too long: $what", System.currentTimeMillis() < end); Thread.sleep(20) } }

    @Test fun inPieces() {
        val stream = stream()
        var whole: File? = null
        stream.whenWhole = { whole = it }
        assertArrayEquals(song, read(stream))
        assertEquals(listOf("/song bytes=0-10485759", "/song bytes=10485760-20971519", "/song bytes=20971520-24999999"), asked)
        assertTrue(agents.all { it == "Tester" })
        assertEquals("audio/webm", stream.type)
        assertEquals(1f, stream.share, 0f)
        assertEquals("song.webm", whole!!.name)
        assertArrayEquals(song, whole!!.readBytes())
        assertEquals("nothing else is left lying around", listOf("song.webm"), folder.list()!!.toList())
        // The second time it comes from the phone.
        asked.clear()
        assertArrayEquals(song.copyOfRange(5_000_000, 5_100_000), read(stream, 5_000_000, 100_000))
        assertTrue(asked.isEmpty())
        // Until somebody clears the folder.
        whole!!.delete()
        assertArrayEquals(song.copyOfRange(5_000_000, 5_100_000), read(stream, 5_000_000, 100_000))
        assertEquals(1, asked.size)
    }

    @Test fun jumpingAround() {
        val stream = stream()
        assertArrayEquals(song.copyOfRange(0, 300_000), read(stream, 0, 300_000))
        assertArrayEquals(song.copyOfRange(20_000_000, 25_000_000), read(stream, 20_000_000))
        // What was jumped over comes by itself, without what's here already.
        waitFor("the rest") { stream.file != null }
        assertArrayEquals(song, stream.file!!.readBytes())
        val bytes = asked.sumOf { val (from, to) = it.substringAfter("bytes=").split("-"); to.toLong() - from.toLong() + 1 }
        assertTrue("$asked", asked.size <= 5 && bytes <= 36_000_000)
        assertEquals("/song bytes=${asked.last().substringAfter("=").substringBefore("-")}-19999999", asked.last())
    }

    @Test fun brokenConnections() {
        special = { call, number -> if (number <= 2) { answer(call, cut = 1_000_000); true } else false }
        assertArrayEquals(song, read(stream()))
        assertEquals("on from where it broke", "/song bytes=1000000-11485759", asked[1])
        assertEquals("/song bytes=2000000-12485759", asked[2])
    }

    @Test fun noAnswerAtAll() {
        special = { _, _ -> true }
        val began = System.currentTimeMillis()
        val problem = runCatching { read(stream()) }.exceptionOrNull()
        assertTrue("$problem", problem is IOException)
        assertTrue("it doesn't wait forever", System.currentTimeMillis() - began < 9000)
    }

    @Test fun addressesRunOut() {
        // The second piece isn't given out any more. A new address goes on from there.
        special = { call, number -> if (number >= 2 && call.requestURI.path == "/song") { call.sendResponseHeaders(403, -1); true } else false }
        var renewals = 0
        val stream = stream { renewals++; Music.Ready(Tune("song", "youtube", "x", "x"), url = "$base/new", headers = mapOf("User-Agent" to "Second")) }
        assertArrayEquals(song, read(stream))
        assertEquals(1, renewals)
        assertEquals("/new bytes=10485760-20971519", asked[2])
        assertEquals("Second", agents.last())
        assertArrayEquals(song, stream.file!!.readBytes())
    }

    @Test fun refusedForGood() {
        special = { call, _ -> call.sendResponseHeaders(403, -1); true }
        var renewals = 0
        val problem = runCatching { read(stream { renewals++; Music.Ready(Tune("song", "youtube", "x", "x"), url = "$base/new") }) }.exceptionOrNull()
        assertEquals(403, (problem as Refused).code)
        assertEquals("one try with a new address", 1, renewals)
        assertEquals(2, asked.size)
    }

    @Test fun aBusySite() {
        special = { call, number -> if (number == 1) { call.sendResponseHeaders(503, -1); true } else false }
        val problem = runCatching { read(stream()) }.exceptionOrNull()
        // Opening leaves the waiting to the player; once it plays, a pause is enough.
        if (problem != null) assertArrayEquals(song, read(stream()))
        assertTrue(asked.size >= 2)
    }

    @Test fun anotherVersion() {
        val stream = stream { song = Random(2).nextBytes(9_000_000); Music.Ready(Tune("song", "youtube", "x", "x"), url = "$base/new") }
        read(stream, 0, 1_000_000)
        special = { call, _ -> if (call.requestURI.path == "/song") { call.sendResponseHeaders(410, -1); true } else false }
        assertTrue(runCatching { read(stream, 3_000_000, 1000) }.exceptionOrNull() is Changed)
        assertArrayEquals("from the start, nothing of the old one is left", song, read(stream))
        assertArrayEquals(song, stream.file!!.readBytes())
    }

    @Test fun detoursAndSitesWithoutPieces() {
        song = song.copyOf(3_000_000)
        special = { call, _ ->
            if (call.requestURI.path == "/song") { call.responseHeaders.add("Location", "/there"); call.sendResponseHeaders(302, -1) }
            else { call.sendResponseHeaders(200, song.size.toLong()); call.responseBody.write(song); call.responseBody.flush() }
            true
        }
        val stream = stream()
        assertArrayEquals(song.copyOfRange(2_000_000, 3_000_000), read(stream, 2_000_000))
        assertArrayEquals("what came before is kept as well", song, stream.file!!.readBytes())
        assertEquals(listOf("/song", "/there"), asked.map { it.substringBefore(' ') })
    }

    @Test fun withoutALength() {
        song = song.copyOf(700_000)
        special = { call, _ -> call.sendResponseHeaders(200, 0); call.responseBody.write(song); call.responseBody.close(); true }
        val stream = stream()
        assertArrayEquals(song, read(stream))
        assertArrayEquals(song, stream.file!!.readBytes())
    }

    @Test fun theSameSongAgain() {
        val first = stream()
        read(first, 0, 500_000)
        val second = stream("/again")
        assertSame("what's here stays", first, second)
        read(second, 0, 500_000)
        assertEquals(1, asked.size)
        val loose = stream(folder = null)
        assertArrayEquals(song.copyOfRange(100, 200), read(loose, 100, 100))
        assertNull(loose.file)
    }

    @Test fun kindsAndSpans() {
        val file = File(folder, "x")
        fun kind(vararg bytes: Int, type: String? = null): String { file.writeBytes(ByteArray(20).also { room -> bytes.forEachIndexed { n, b -> room[n] = b.toByte() } }); return Stream.kind(file, type) }
        assertEquals("webm", kind(0x1A, 0x45, 0xDF, 0xA3, type = "audio/mp4"))
        assertEquals("m4a", kind(0, 0, 0, 32, 'f'.code, 't'.code, 'y'.code, 'p'.code))
        assertEquals("aac", kind(0xFF, 0xF1, 0x50)); assertEquals("mp3", kind(0xFF, 0xFB, 0x90)); assertEquals("mp3", kind('I'.code, 'D'.code, '3'.code))
        assertEquals("ogg", kind(1, 2, 3, type = "audio/ogg"))
        val spans = Spans()
        val here = BooleanArray(200)
        val random = Random(3)
        repeat(60) {
            val from = random.nextInt(190); val to = from + random.nextInt(10)
            spans.add(from.toLong(), to.toLong()); for (n in from until to) here[n] = true
            assertEquals(here.count { it }.toLong(), spans.sum)
            val gap = here.indexOfFirst { !it }
            assertEquals(gap.toLong(), spans.gap(200)!!.first)
            for (n in 0 until 200) assertEquals(here[n], spans.end(n.toLong()) > n)
        }
        assertNotNull(spans.gap(200))
    }
}

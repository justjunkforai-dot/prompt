package com.transformer.anyformat

import com.transformer.anyformat.core.Archive
import com.transformer.anyformat.core.Dots
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.WebDesk
import com.transformer.anyformat.core.json
import java.io.File
import java.net.InetAddress
import java.net.Socket
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Collections
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Talks to the app's web server like a browser would, over the machine's connection to itself. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = QuietApp::class)
class WebDeskTest {
    private val above = Paths.fresh()
    private val root = File(above, "home")
    private val events: MutableList<WebDesk.Event> = Collections.synchronizedList(ArrayList())
    private lateinit var desk: WebDesk
    private var port = 0
    private var cookie: String? = null
    private val here = InetAddress.getByName("127.0.0.1")

    @Before fun open() {
        for ((path, text) in mapOf("Notes #1.txt" to "hello", "Music/Töne.mp3" to "sound", ".trash/1/gone.txt" to "secret")) File(root, path).apply { parentFile!!.mkdirs(); writeText(text) }
        Files.createSymbolicLink(File(root, "link").toPath(), above.toPath())
        desk = WebDesk(root, "123456") { events += it }
        desk.secondsPerMistake = 0.02
        desk.open(here, listOf(0))
        port = events.filterIsInstance<WebDesk.Event.Ready>().last().port
    }
    @After fun close() { desk.close(); above.deleteRecursively() }

    private class Said(val status: Int, val fields: Map<String, String>, val body: ByteArray) { val text get() = body.decodeToString() }
    /** By hand, because the ready-made ones don't let through what a browser wouldn't send. */
    private fun ask(path: String, method: String = "GET", body: ByteArray? = null, fields: Map<String, String> = emptyMap()): Said = Socket(here, port).use { way ->
        val all = fields + listOfNotNull(cookie?.let { "Cookie" to it }, body?.let { "Content-Length" to "${it.size}" }, "Host" to "phone")
        way.getOutputStream().run { write(("$method $path HTTP/1.1\r\n" + all.entries.joinToString("") { "${it.key}: ${it.value}\r\n" } + "\r\n").encodeToByteArray()); body?.let { write(it) }; flush() }
        val answer = way.getInputStream().readBytes()
        val text = String(answer, Charsets.ISO_8859_1)
        val end = text.indexOf("\r\n\r\n")
        val lines = text.take(end).split("\r\n")
        val said = lines.drop(1).associate { it.substringBefore(": ") to it.substringAfter(": ") }
        said["Set-Cookie"]?.let { cookie = it.substringBefore(';') }
        Said(lines[0].split(' ')[1].toInt(), said, answer.copyOfRange(end + 4, answer.size)).also { if (method != "HEAD") assertEquals(it.body.size, said["Content-Length"]!!.toInt()) }
    }
    private fun enter(code: String) = ask("/code", "POST", code.encodeToByteArray()).status
    private fun names(path: String) = json.parseToJsonElement(ask(path).text).jsonObject["items"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }.toSet()
    private val arrived get() = events.filterIsInstance<WebDesk.Event.Arrived>().map { it.file.name }

    @Test fun nothingWithoutTheCode() {
        val page = ask("/")
        assertEquals(200, page.status)
        assertTrue("<title>Transformer</title>" in page.text)
        assertFalse("iPhone" in page.text)
        assertTrue(page.fields["Content-Security-Policy"]!!.startsWith("default-src 'none'"))
        for (path in listOf("/list/", "/file/Notes%20%231.txt", "/zip/", "/other")) assertEquals(path, 401, ask(path).status)
        assertEquals(401, ask("/file/a.txt", "PUT", "x".encodeToByteArray()).status)
        assertFalse(File(root, "a.txt").exists())
        cookie = "desk=made-up"
        assertEquals(401, ask("/list/").status)
        assertEquals(listOf(403, 200, 200), listOf(enter("000000"), enter("123 456"), ask("/list/").status))
        assertEquals(listOf(WebDesk.Event.WrongCode(9), WebDesk.Event.Joined), events.filter { it is WebDesk.Event.WrongCode || it is WebDesk.Event.Joined })
    }

    @Test fun tenWrongCodesCloseIt() {
        for (n in 1..9) assertEquals(403, enter("00000$n"))
        assertEquals(429, enter("999999"))
        // Not even the right one helps now.
        Thread.sleep(1500)
        assertNull("nobody answers any more", runCatching { enter("123456") }.getOrNull())
        desk.open(here, listOf(0))
        assertEquals("and it doesn't open again", 1, events.count { it is WebDesk.Event.Ready })
    }

    @Test fun listsAndFiles() {
        enter("123456")
        assertEquals("nothing hidden and no links to elsewhere", setOf("Notes #1.txt", "Music"), names("/list/"))
        assertEquals(setOf("Töne.mp3"), names("/list/Music"))
        val file = ask("/file/Notes%20%231.txt")
        assertEquals("hello", file.text)
        assertEquals("application/octet-stream", file.fields["Content-Type"])
        assertEquals("attachment; filename=\"Notes _1.txt\"; filename*=UTF-8''Notes%20%231.txt", file.fields["Content-Disposition"])
        assertEquals("attachment; filename=\"T_ne.mp3\"; filename*=UTF-8''T%C3%B6ne.mp3", ask("/file/Music/T%C3%B6ne.mp3").fields["Content-Disposition"])
        val part = ask("/file/Notes%20%231.txt", fields = mapOf("Range" to "bytes=1-3"))
        assertEquals(206, part.status)
        assertEquals("ell", part.text)
        assertEquals("bytes 1-3/5", part.fields["Content-Range"])
        assertEquals("another file by now", "hello", ask("/file/Notes%20%231.txt", fields = mapOf("Range" to "bytes=1-3", "If-Range" to "\"old\"")).text)
        val head = ask("/file/Notes%20%231.txt", "HEAD")
        assertEquals(200, head.status)
        assertEquals(0, head.body.size)
        assertEquals("5", head.fields["Content-Length"])
        // No way out of the folder.
        for (path in listOf("/file/..%2F..%2Fetc%2Fpasswd", "/list/..%2F..", "/list/..", "/file/.trash/1/gone.txt", "/file/%2Etrash/1/gone.txt", "/list/.trash", "/list/link", "/zip/link", "/file/Music")) assertEquals(path, 404, ask(path).status)
        assertEquals(400, ask("/list/%zz").status)
        assertNull(desk.place(listOf("a\u0000b")))
        assertEquals(405, ask("/file/Notes%20%231.txt", "DELETE").status)
    }

    @Test fun foldersAsZip() {
        enter("123456")
        for ((path, wanted) in listOf("/zip/Music" to setOf("Music/Töne.mp3"), "/zip/" to setOf("Music/Töne.mp3", "Notes #1.txt"))) {
            val made = ask(path)
            assertEquals(200, made.status)
            val zip = File(above, "a.zip").apply { writeBytes(made.body) }
            assertEquals(path, wanted, Archive.list(zip).filter { !it.isFolder }.map { it.path }.toSet())
        }
        val moves = events.filterIsInstance<WebDesk.Event.Moving>().map { it.move }
        assertEquals("each zip is one thing on the way", 2, moves.map { it.id }.toSet().size)
        assertEquals(moves.map { it.id }.toSet(), events.filterIsInstance<WebDesk.Event.Moved>().map { it.id }.toSet())
    }

    @Test fun filesComingIn() {
        enter("123456")
        // Larger than what's held in memory at a time.
        val big = ByteArray(3_000_000) { (it * 31 shr 3).toByte() }
        for ((path, name) in listOf("/file/big.bin" to "big.bin", "/file/big.bin" to "big 2.bin", "/file/New/Deep/big.bin" to "New/Deep/big.bin")) {
            assertEquals(201, ask(path, "PUT", big).status)
            assertArrayEquals(name, big, File(root, name).readBytes())
        }
        assertEquals(listOf("big.bin", "big 2.bin", "big.bin"), arrived)
        // Names are cleaned, and nothing gets into the hidden places.
        val one = "x".encodeToByteArray()
        assertEquals(listOf(201, 201, 403), listOf(ask("/file/..%2Fevil.txt", "PUT", one).status, ask("/file/.trash/x.txt", "PUT", one).status, ask("/file/link/x.txt", "PUT", one).status))
        assertTrue(File(root, "-evil.txt").exists())
        assertFalse(File(above, "evil.txt").exists() || File(above, "x.txt").exists() || File(root, ".trash/x.txt").exists())
        assertTrue(File(root, "trash/x.txt").exists())
        assertEquals(411, ask("/file/a.txt", "PUT").status)
        assertEquals(507, ask("/file/a.txt", "PUT", fields = mapOf("Content-Length" to "900000000000000")).status)
        // Half a file is worth nothing.
        Socket(here, port).use { it.getOutputStream().write("PUT /file/half.bin HTTP/1.1\r\nCookie: $cookie\r\nContent-Length: 1000\r\n\r\nonly this".encodeToByteArray()); Thread.sleep(200) }
        Thread.sleep(500)
        assertFalse(File(root, "half.bin").exists())
        assertFalse("nothing is left over", File(root, ".arriving").exists())
    }

    @Test fun readingRequests() {
        val request = WebDesk.Request.of("GET /file/My%20Music/a.mp3?x=1 HTTP/1.1\r\nHost: a\r\nCOOKIE: a=b; desk=xyz\r\nContent-Length: 12".encodeToByteArray())!!
        assertEquals("GET", request.method)
        assertEquals(listOf("file", "My Music", "a.mp3"), request.parts)
        assertEquals("xyz", request.pass)
        assertEquals(12L, request.length)
        for (text in listOf("", "GET", "GET / FTP/1.0", "GET http://a/ HTTP/1.1", "hello there you")) assertNull(text, WebDesk.Request.of(text.encodeToByteArray()))
        assertEquals(WebDesk.Stretch.All, WebDesk.stretch(null, 10))
        assertEquals(WebDesk.Stretch.Part(2, 9), WebDesk.stretch("bytes=2-", 10))
        assertEquals(WebDesk.Stretch.Part(2, 9), WebDesk.stretch("bytes=2-50", 10))
        assertEquals(WebDesk.Stretch.Part(7, 9), WebDesk.stretch("bytes=-3", 10))
        assertEquals(WebDesk.Stretch.Impossible, WebDesk.stretch("bytes=10-", 10))
        assertEquals(WebDesk.Stretch.All, WebDesk.stretch("bytes=5-2", 10))
        assertEquals(WebDesk.Stretch.All, WebDesk.stretch("bytes=0-1,4-5", 10))
    }

    @Test fun neverOverMobileData() {
        fun at(address: String) = InetAddress.getByName(address)
        assertEquals(at("192.168.1.5"), WebDesk.best(listOf("rmnet_data0" to at("10.20.30.40"), "tun0" to at("10.8.0.2"), "swlan0" to at("192.168.43.1"), "wlan0" to at("192.168.1.5"))))
        assertEquals("its own hotspot", at("192.168.43.1"), WebDesk.best(listOf("ccmni1" to at("10.20.30.40"), "ap0" to at("192.168.43.1"))))
        assertNull(WebDesk.best(listOf("rmnet_data0" to at("10.20.30.40"), "wlan0" to at("169.254.3.4"), "lo" to at("127.0.0.1"))))
    }

    @Test fun dotsForCameras() {
        val all = listOf("http://192.168.178.123:8080", "http://10.0.0.2:81", "http://255.255.255.255:65535").joinToString("\n\n") { text -> text + "\n" + Dots.code(text).joinToString("\n") { row -> row.joinToString("") { if (it) "#" else "." } } }
        // A real reader (OpenCV) understood these three when they were made.
        assertEquals("9bbbdeef0384e0e4117b7c9ec9d7d6b1142f95c21cf404be682d50b6ecc51055", MessageDigest.getInstance("SHA-256").digest(all.encodeToByteArray()).joinToString("") { "%02x".format(it) })
    }
}

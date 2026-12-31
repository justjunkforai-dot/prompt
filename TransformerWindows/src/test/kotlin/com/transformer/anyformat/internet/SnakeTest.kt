package com.transformer.anyformat.internet

import com.sun.net.httpserver.HttpExchange
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.Host
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Snake
import com.transformer.anyformat.core.json
import com.transformer.anyformat.pc.Bundled
import com.transformer.anyformat.pc.Places
import com.transformer.anyformat.pc.text
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** The real Python with the real downloader in it: scripts/prepare-python.sh linux (or windows) has to have run. The "internet" is a small site in here. */
class SnakeTest {
    private val site = Site()
    private val home get() = site.home
    private fun serve(path: String, answer: HttpExchange.() -> Unit) = site.serve(path, answer)

    @BeforeEach fun begin() = assumeTrue(Bundled.file("python") != null, "scripts/prepare-python.sh hasn't run")
    @AfterEach fun end() { site.close(); Snake.end(); System.clearProperty("compose.application.resources.dir"); Downloader.forgetUpdates() }

    private fun look(address: String, slot: Int = 0): JsonObject = json.parseToJsonElement(Snake.call("look", buildJsonObject { put("url", address) }.toString(), slot)) as JsonObject
    /** The Python that's running. Elsewhere than on Windows the stand-in for the web engine is one, too, but not this one. */
    private fun child(): ProcessHandle = ProcessHandle.current().children().filter { it.info().run { "bridge.py" in commandLine().orElse("") || "pythonw" in command().orElse("") } }.findFirst().get()

    @Test fun everythingItNeedsWorks() = runBlocking {
        val said = Downloader.selfTest()
        println("CHECKED python: $said")
        assertEquals("[2,4] 21", said.text("javascript")); assertTrue(said.text("decrypted")!!.startsWith("secret message")); assertEquals("true", said.text("solver"))
        assertTrue(said.text("python")!!.startsWith("3.13.")); assertTrue(said.text("sites")!!.toInt() > 1500)
        assertEquals("false", Snake.story!!.text("updated"))
    }

    @Test fun sixteenAtOnce() {
        val all = CountDownLatch(16)
        // Nobody gets an answer before all sixteen have asked.
        serve("/page") { all.countDown(); if (!all.await(60, TimeUnit.SECONDS)) error("only some at once"); val n = requestURI.path.substringAfterLast('-'); page("Page $n", "<img src='/picture-$n.jpg' width=900 height=700>") }
        serve("/") { send("image/jpeg", ByteArray(50_000)) }
        val answers = (0 until Host.SLOTS).map { n -> CountDownLatch(1).let { done -> val box = arrayOfNulls<Result<JsonObject>>(1); thread { box[0] = runCatching { look("$home/page-$n", n) }; done.countDown() }; done to box } }
        for ((n, answer) in answers.withIndex()) { assertTrue(answer.first.await(90, TimeUnit.SECONDS), "slot $n"); val said = answer.second[0]!!.getOrThrow(); assertEquals("Page $n", said.text("title"), "$said") }
    }

    @Test fun fetchesIntoStrangeFolders() = runBlocking {
        val film = ByteArray(300_000) { (it * 31).toByte() }
        serve("/film") { page("Grüße aus Köln 😀", "<a href='/notes/r%C3%A9sum%C3%A9%20%F0%9F%98%80.pdf'>Notes</a>") }
        serve("/notes") { send("application/pdf", film) }
        val found = Downloader.look("$home/film")
        assertTrue(found.choices.isNotEmpty())
        var folder = File(Paths.fresh(), "Müller 😀")
        // Longer than Windows used to allow.
        while (folder.path.length < 330) folder = File(folder, "a folder with a rather long name")
        folder.mkdirs()
        val got = Downloader.fetch(found, found.choices.take(1).map { it.id }, folder)
        assertEquals(1, got.files.size); assertTrue(got.files.all { it.exists() && it.path.startsWith(folder.path) }, "${got.files}")
        assertTrue(got.files.first().readBytes().contentEquals(film))
        println("CHECKED fetched into a path of ${got.files.first().path.length} letters: ${got.files.first().name}")
    }

    @Test fun stopsWhenSomebodyWantsItTo() = runBlocking {
        val isThere = CountDownLatch(1); val goOn = CountDownLatch(1)
        serve("/slow") { responseHeaders["Content-Type"] = "text/html"; sendResponseHeaders(200, 0); isThere.countDown(); while (!goOn.await(50, TimeUnit.MILLISECONDS)) { responseBody.write("<p>more</p>".encodeToByteArray()); responseBody.flush() } }
        val job = async(Dispatchers.IO) { Downloader.look("$home/slow") }
        assertTrue(isThere.await(60, TimeUnit.SECONDS))
        val before = System.nanoTime(); job.cancelAndJoin(); val took = (System.nanoTime() - before) / 1e9
        goOn.countDown()
        assertTrue(took < 8, "it took $took s")
        assertTrue(runCatching { job.await() }.exceptionOrNull() is CancellationException)
        // The next one in the same slot has nothing to do with it.
        serve("/quick") { page("Quick", "<img src='/p.jpg' width=900 height=700>") }
        assertEquals("Quick", Downloader.look("$home/quick").title)
        println("CHECKED cancelled after ${"%.2f".format(took)} s")
    }

    @Test fun comesBackAfterACrash() = runBlocking {
        val first = CountDownLatch(1)
        serve("/once") { if (site.asked["/once"] == 1) { first.countDown(); Thread.sleep(20_000) } else page("Second try", "<img src='/p.jpg' width=900 height=700>") }
        val job = async(Dispatchers.IO) { Downloader.look("$home/once") }
        assertTrue(first.await(60, TimeUnit.SECONDS))
        val before = child(); before.destroyForcibly()
        // Looking again does no harm, so nobody notices.
        assertEquals("Second try", job.await().title)
        assertNotEquals(before.pid(), child().pid())
        // A download has to be started again by whoever wants it.
        val busy = CountDownLatch(1)
        serve("/file.pdf") { send("application/pdf", ByteArray(10)) }
        serve("/big.zip") { responseHeaders["Content-Type"] = "application/zip"; sendResponseHeaders(200, 0); busy.countDown(); repeat(400) { responseBody.write(ByteArray(1000)); responseBody.flush(); Thread.sleep(50) } }
        val found = Downloader.look("$home/big.zip")
        val fetch = async(Dispatchers.IO) { runCatching { Downloader.fetch(found, found.choices.take(1).map { it.id }, Paths.fresh()) } }
        assertTrue(busy.await(60, TimeUnit.SECONDS)); delay(300); child().destroyForcibly()
        val problem = fetch.await().exceptionOrNull()
        assertTrue(problem is Downloader.Problem && "try again" in problem.message!!, "$problem")
        assertTrue(Downloader.look("$home/once").choices.isNotEmpty())
    }

    @Test fun saysInWordsWhatIsWrong() {
        for (address in listOf("https://nowhere.invalid/song", "http://127.0.0.1:9/", "nonsense", "$home/not-there")) {
            val problem = runCatching { runBlocking { Downloader.look(address) } }.exceptionOrNull()
            println("CHECKED $address: ${problem?.message}")
            assertTrue(problem is Downloader.Problem && problem.message!!.length in 10..450 && "Traceback" !in problem.message!!, "$address: $problem")
        }
        // The music half of it has words of its own.
        val said = json.parseToJsonElement(Snake.call("music-link", "{\"url\":\"http://127.0.0.1:9/song\"}", 2)) as JsonObject
        println("CHECKED music: ${"$said".take(400)}")
        assertTrue(said.text("error")!!.let { it.length > 20 && "Traceback" !in it }, "$said")
    }

    @Test fun livesInAnyFolder() = runBlocking {
        val real = Bundled.file("python")!!
        val place = File(Paths.fresh(), "Program Files (Müller 😀)")
        place.mkdirs()
        val copy = File(place, "python")
        if (Places.isWindows) real.copyRecursively(copy) else Files.createSymbolicLink(copy.toPath(), real.canonicalFile.toPath())
        System.setProperty("compose.application.resources.dir", place.path)
        assertEquals(copy.path, Bundled.file("python")!!.path)
        assertEquals("[2,4] 21", Downloader.selfTest().text("javascript"))
        // Sites with a real certificate need the list of them, which lies in that folder, too: no answer is fine here, a broken list isn't.
        val problem = runCatching { Downloader.look("https://nowhere.invalid/") }.exceptionOrNull()!!.message!!
        assertFalse("certificate" in problem.lowercase(), problem)
    }

    /** Without V8 the app's own engine does the scripts, and that means the way there and back works. */
    @Test fun asksTheAppForScripts() = runBlocking {
        assumeFalse(Places.isWindows, "needs links to files, which not everybody may make there")
        assumeTrue(runCatching { com.transformer.anyformat.core.Native.probe("") }.exceptionOrNull() !is LinkageError, "the engines aren't there")
        val real = Bundled.file("python")!!.canonicalFile; val place = Paths.fresh(); val copy = File(place, "python/packages").apply { mkdirs() }
        real.listFiles()!!.filter { it.name != "packages" }.forEach { Files.createSymbolicLink(File(copy.parentFile, it.name).toPath(), it.toPath()) }
        File(real, "packages").listFiles()!!.filter { "mini_racer" !in it.name }.forEach { Files.createSymbolicLink(File(copy, it.name).toPath(), it.toPath()) }
        System.setProperty("compose.application.resources.dir", place.path)
        assertEquals("[2,4] 21", Downloader.selfTest().text("javascript"))
    }

    /** What the downloader asks the app for. A small grab.py of our own takes the place of the real one, the way an update does. */
    @Test fun asksTheApp() = runBlocking {
        assumeTrue(runCatching { com.transformer.anyformat.core.Native.probe("") }.exceptionOrNull() !is LinkageError, "the engines aren't there")
        Downloader.updates.mkdirs()
        File(Downloader.updates, "grab.py").writeText("""
            |import _transformer as app
            |def call(name, argument):
            |    if name == 'js': return app.js.__self__.ask(what='js', code=argument)
            |    if name == 'ffmpeg': return str(app.ffmpeg(argument.split('|')))
            |    if name == 'aes': return app.aes_cbc(bytes(16), bytes(16), bytes(16)).hex()
            |    if name == 'progress': app.progress(5, 0.25, argument); return argument
            |    if name == 'print': print(argument); input(); return 'no'
            |    if name == 'start': import subprocess; subprocess.run([argument]); return 'no'
            |""".trimMargin())
        assertEquals("ö 😀 3", Snake.call("js", "console.log('ö 😀', 1 + 2)", 3)); assertEquals("true", Snake.story!!.text("updated"))
        assertTrue("oh no" in runCatching { Snake.call("js", "throw new Error('oh no')", 3) }.exceptionOrNull()!!.message!!)
        val folder = File(Paths.fresh(), "Müller 😀 & Söhne").apply { mkdirs() }; val sound = File(folder, "a tone.m4a"); val wave = File(folder, "a tone.wav").apply { writeBytes(com.transformer.anyformat.core.Samples.song(2, 440.0)) }
        assertEquals("0", Snake.call("ffmpeg", listOf("-i", wave.path, "-c:a", "aac", sound.path).joinToString("|"), 4)); assertTrue(sound.length() > 1000)
        assertNotEquals("0", Snake.call("ffmpeg", listOf("-i", File(folder, "nothing").path, sound.path).joinToString("|"), 4))
        assertEquals("140f0f1011b5223d79587717ffd9ec3a", Snake.call("aes", "", 6))
        val heard = CountDownLatch(1); Downloader.progress.set(5) { part, text -> if (part == 0.25 && text == "läuft 😀\n") heard.countDown() }
        assertEquals("läuft 😀\n", Snake.call("progress", "läuft 😀\n", 5)); assertTrue(heard.await(5, TimeUnit.SECONDS)); Downloader.progress.set(5, null)
        // What a library prints or wants to read doesn't get in between, and nothing starts other programs.
        assertTrue("EOF" in runCatching { Snake.call("print", "{\"answer\": 1}", 7) }.exceptionOrNull()!!.message!!)
        assertTrue("does not start other programs" in runCatching { Snake.call("start", "whoami", 7) }.exceptionOrNull()!!.message!!)
        // A page script of a megabyte, like YouTube's.
        assertEquals("1000000", Snake.call("js", "var a = '${"x".repeat(1_000_000)}'; console.log(a.length)", 3))
    }

    @Test fun aBrokenUpdateIsLeftOut() = runBlocking {
        val broken = File(Downloader.updates, "yt_dlp").apply { mkdirs() }
        File(broken, "__init__.py").writeText("raise RuntimeError('half of it is missing')\n")
        File(Downloader.updates, "yt_dlp-9999.1.1.dist-info").mkdirs()
        assertEquals("[2,4] 21", Downloader.selfTest().text("javascript"))
        assertEquals("false", Snake.story!!.text("updated"))
        Snake.end()
        // One that works is used, and one that's older than the app goes away.
        broken.deleteRecursively(); File(Downloader.updates, "note.txt").writeText("x")
        Downloader.selfTest(); assertEquals("true", Snake.story!!.text("updated"))
        Snake.end(); File(Downloader.updates, "yt_dlp-9999.1.1.dist-info").renameTo(File(Downloader.updates, "yt_dlp-2020.1.1.dist-info"))
        Downloader.selfTest(); assertFalse(Downloader.hasUpdates)
    }

    @Test fun endsWithTheApp() {
        Snake.call("versions", "{}", 1)
        val it = child()
        Snake.end()
        assertFalse(it.isAlive)
    }
}

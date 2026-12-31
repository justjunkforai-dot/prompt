package com.transformer.anyformat.internet

import com.transformer.anyformat.core.Browser
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.WebRenderer
import com.transformer.anyformat.core.XNode
import com.transformer.anyformat.core.json
import com.transformer.anyformat.pc.Bundled
import com.transformer.anyformat.pc.Places
import com.transformer.anyformat.pc.Web
import com.transformer.anyformat.pc.isOn
import com.transformer.anyformat.pc.text
import com.transformer.anyformat.ui.BrowserModel
import com.transformer.anyformat.ui.addressOf
import com.transformer.anyformat.ui.spoken
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.text.PDFTextStripper
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Pages, documents and drawings with a web engine: the real one of Windows, or the one that takes its place (see [Engine]). */
class WebTest {
    private val site = Site()
    private val folder = Paths.fresh()
    private val webs = ArrayList<Web>()
    @BeforeEach fun begin() = Engine.need()
    @AfterEach fun end() { runBlocking { webs.forEach { it.end() } }; site.close(); folder.deleteRecursively() }

    /** What a page has told so far. */
    private class Diary : (String, JsonObject) -> Unit {
        val lines = CopyOnWriteArrayList<Pair<String, JsonObject>>()
        override fun invoke(what: String, more: JsonObject) { lines += what to more }
        suspend fun until(what: String, seconds: Int = 40, test: (JsonObject) -> Boolean = { true }): JsonObject =
            try { withTimeout(seconds * 1000L) { var found: JsonObject? = null; while (found == null) { found = lines.lastOrNull { it.first == what && test(it.second) }?.second; if (found == null) delay(15) }; found } }
            catch (e: Exception) { throw AssertionError("never came: $what. There was only $lines", e) }
    }
    private fun browser() = Web("browse", 60_000) { File(folder, "Müller 😀") }.also { webs += it }
    private suspend fun Web.window(diary: Diary) = open(diary) { put("w", 900); put("h", 700); put("scale", 1.0) }

    // MARK: Documents

    private fun pages(file: File): List<String> = PDDocument.load(file).use { pdf -> (1..pdf.numberOfPages).map { PDFTextStripper().apply { startPage = it; endPage = it }.getText(pdf).trim() } }

    @Test fun printsADocument() = runBlocking {
        val home = File(folder, "Grüße 😀 & more").apply { mkdirs() }
        File(home, "a picture.svg").writeText("<svg xmlns='http://www.w3.org/2000/svg' width='200' height='100'><rect width='200' height='100' fill='#c03'/></svg>")
        val page = File(home, "Brief #1 (50 %).html").apply { writeText("\uFEFF<html><head><style>h2 { page-break-before: always }</style></head><body><h1>Quarterly report</h1><img src='a%20picture.svg'><h2>Zweite Seite: Grüße 你好</h2></body></html>") }
        val target = File(home, "Report 😀.pdf")
        WebRenderer.pdf(page, target)
        val pages = pages(target)
        assertEquals(2, pages.size); assertTrue(pages[0].startsWith("Quarterly report")); assertTrue("Zweite Seite: Grüße" in pages[1], "$pages")
        // The picture next to the document is in it: a big red place.
        val view = WebRenderer.open(page, 800, 600)
        try { val picture = WebRenderer.picture(view, false); val dot = org.jetbrains.skia.Bitmap.makeFromImage(picture); assertTrue((0 until picture.height).any { y -> dot.getColor(100, y) == 0xFFCC0033.toInt() }) } finally { view.close() }
        println("CHECKED printed: ${target.length()} bytes with ${Web.version}")
    }

    /** Windows used to allow only 260 letters. */
    @Test fun deepFolders() = runBlocking {
        var home = folder; while (home.path.length < 300) home = File(home, "a folder with a rather long name"); home.mkdirs()
        File(home, "picture.svg").writeText("<svg xmlns='http://www.w3.org/2000/svg' width='200' height='100'><rect width='200' height='100' fill='#c03'/></svg>")
        val page = File(home, "page.html").apply { writeText("<body style='margin:0'><img src='picture.svg'><p>Deep down</p></body>") }; val target = File(home, "page.pdf")
        val view = WebRenderer.open(page, 400, 300)
        try { assertEquals(0xFFCC0033.toInt(), org.jetbrains.skia.Bitmap.makeFromImage(WebRenderer.picture(view, false)).getColor(50, 50), "the picture next to it is missing") } finally { view.close() }
        WebRenderer.pdf(page, target); assertEquals(listOf("Deep down"), pages(target))
        println("CHECKED a document with a path of ${page.path.length} letters")
    }

    @Test fun nothingGetsInOrOut() = runBlocking {
        site.serve("/") { send("image/png", ByteArray(10)) }
        val secret = File(folder, "secret.txt").apply { writeText("secret") }
        val home = File(folder, "inside").apply { mkdirs() }
        val page = File(home, "page.html").apply { writeText("""<html><head><title>before</title><link rel=stylesheet href="${site.home}/style.css"><style>@import url(${site.home}/more.css); body { background: url(${site.home}/back.png) }</style>
            <meta http-equiv="refresh" content="0;url=${site.home}/away"></head><body onload="document.title='changed'"><script>document.title = 'changed'; new Image().src = '${site.home}/script'; fetch('${site.home}/fetch')</script>
            <img id=a src="${site.home}/picture.png"><img id=b src="${secret.toURI()}"><iframe id=c src="../secret.txt"></iframe><iframe src="${secret.toURI()}"></iframe><iframe src="${site.home}/frame"></iframe><object data="${site.home}/object"></object><p>text</p></body></html>""") }
        val diary = Diary()
        val view = WebRenderer.open(page, 800, 600, hears = diary)
        try {
            delay(1500)
            assertEquals("before", (view.run("document.title") as JsonPrimitive).content, "a script of the document ran")
            assertTrue((view.run("location.href") as JsonPrimitive).content.startsWith(WebRenderer.HOME))
            assertFalse("secret" in "${view.run("(() => { try { return document.getElementById('c').contentDocument.body.innerText } catch (e) { return '' } })()")}")
            assertEquals(emptyMap<String, Int>(), site.asked.toMap(), "it reached the internet")
        } finally { view.close() }
        println("CHECKED documents stay where they are")
    }

    @Test fun manyDocumentsAtOnce() = runBlocking {
        val targets = (1..8).map { n -> async(Dispatchers.IO) { File(folder, "$n.pdf").also { WebRenderer.pdf("<html><body><h1>Document number $n</h1></body></html>", it) } } }.awaitAll()
        for ((n, target) in targets.withIndex()) assertEquals(listOf("Document number ${n + 1}"), pages(target))
    }

    // MARK: Drawings

    private fun drawing(name: String, inside: String) = File(folder, name).apply { writeText("<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" viewBox=\"0 0 200 100\">$inside</svg>") }

    @Test fun drawsWhatSkiaCannot() = runBlocking {
        val file = drawing("text.svg", "<style>.a { fill: #0a0 }</style><rect class=\"a\" x=\"10\" y=\"10\" width=\"80\" height=\"80\"/><text x=\"110\" y=\"60\" font-size=\"40\" fill=\"#00f\">Abc</text>")
        assertFalse(WebRenderer.isPlain(XNode.parse(file.readBytes())!!))
        val bitmap = WebRenderer.svg(file)
        assertEquals(2048, bitmap.width); assertEquals(1024, bitmap.height)
        assertEquals(0xFF00AA00.toInt(), bitmap.getPixel(500, 500)); assertEquals(0, bitmap.getPixel(20, 20), "it's transparent where nothing is")
        assertTrue((1130 until 1900 step 3).any { x -> bitmap.getPixel(x, 540) == 0xFF0000FF.toInt() }, "the words are missing")
    }

    /** The two ways to draw a plain one must not differ. Whatever fails here has to go out of the list of plain things in WebRenderer. */
    @Test fun plainDrawingsLookTheSameEitherWay() = runBlocking {
        val plain = mapOf(
            "shapes" to "<rect x=\"5\" y=\"5\" width=\"40\" height=\"30\" rx=\"6\" fill=\"#f80\" stroke=\"#000\" stroke-width=\"3\"/><circle cx=\"80\" cy=\"30\" r=\"20\" fill=\"rgb(20,90,200)\" fill-opacity=\".5\"/><ellipse cx=\"140\" cy=\"30\" rx=\"30\" ry=\"14\" style=\"fill:#3a3;stroke:red;stroke-width:2\"/><line x1=\"10\" y1=\"60\" x2=\"90\" y2=\"90\" stroke=\"purple\" stroke-width=\"6\" stroke-linecap=\"round\"/><polyline points=\"100,60 120,90 140,60 160,90\" fill=\"none\" stroke=\"teal\" stroke-width=\"4\" stroke-linejoin=\"round\"/><polygon points=\"170,60 195,60 182,95\" fill=\"navy\"/>",
            "paths" to "<path d=\"M10 50C10 10 60 10 60 50S110 90 110 50Q130 10 150 50t40 0V90H10z\" fill=\"#246\" fill-rule=\"evenodd\"/><path d=\"M20 20h30v30h-30zM30 30h10v10h-10z\" fill=\"gold\" fill-rule=\"evenodd\"/><path d=\"M120 20a15 15 0 1 1 30 0a15 10 30 0 1-30 0\" fill=\"none\" stroke=\"#c06\" stroke-width=\"3\" stroke-dasharray=\"6 3\"/>",
            "groups" to "<g transform=\"translate(20 10) rotate(15)\" opacity=\".6\"><rect width=\"60\" height=\"30\" fill=\"#a00\"/><rect x=\"30\" y=\"10\" width=\"60\" height=\"30\" fill=\"#00a\"/></g><g transform=\"scale(1.5) skewX(10)\" fill=\"#0aa\"><circle cx=\"90\" cy=\"40\" r=\"12\"/></g><g transform=\"matrix(1 0 0 1 100 5)\" stroke=\"#111\" fill=\"none\"><rect width=\"20\" height=\"20\"/></g>",
            "colours" to "<defs><linearGradient id=\"a\" x1=\"0\" y1=\"0\" x2=\"1\" y2=\"1\"><stop offset=\"0\" stop-color=\"#f06\"/><stop offset=\"60%\" stop-color=\"#fc0\"/><stop offset=\"1\" stop-color=\"#06f\" stop-opacity=\".3\"/></linearGradient><radialGradient id=\"b\" cx=\"150\" cy=\"50\" r=\"40\" gradientUnits=\"userSpaceOnUse\"><stop offset=\"0\" stop-color=\"white\"/><stop offset=\"1\" stop-color=\"black\"/></radialGradient></defs><rect x=\"5\" y=\"5\" width=\"90\" height=\"90\" fill=\"url(#a)\"/><circle cx=\"150\" cy=\"50\" r=\"40\" fill=\"url(#b)\"/>",
        )
        for ((name, inside) in plain) {
            val data = drawing("$name.svg", inside).readBytes(); val root = XNode.parse(data)!!
            assertTrue(WebRenderer.isPlain(root), name)
            val quick = WebRenderer.drawn(root, data, 2048, 1024); assertNotNull(quick, name)
            // One more element that Skia doesn't know, and the engine does it.
            val slow = WebRenderer.svg(drawing("$name-2.svg", "$inside<style>.x { fill: red }</style>"))
            val small = android.graphics.Bitmap.createScaledBitmap(slow, 200, 100, true); val other = android.graphics.Bitmap.createScaledBitmap(quick!!, 200, 100, true)
            var far = 0; for (y in 0 until 100) for (x in 0 until 200) { val a = small.getPixel(x, y); val b = other.getPixel(x, y); if ((0..24 step 8).maxOf { abs((a ushr it and 255) - (b ushr it and 255)) } > 40) far++ }
            println("CHECKED drawing $name: $far of 20000 points differ")
            assertTrue(far < 40, "$name: $far points are different")
        }
        // What Skia would get wrong must not count as plain.
        for (inside in listOf("fill=\"transparent\"", "fill=\"#f00a\"", "fill=\"hsl(120, 80%, 40%)\"", "fill=\"RED\"", "fill=\"rgb(20 90 200 / 50%)\"", "opacity=\"50%\"", "x=\"2mm\"", "style=\"fill:var(--a)\"", "class=\"a\"", "fill=\"url(#nowhere)\"", "visibility=\"hidden\"", "clip-path=\"url(#a)\"", "something-new=\"1\""))
            assertFalse(WebRenderer.isPlain(XNode.parse("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 9 9\"><rect width=\"9\" height=\"9\" $inside/></svg>")!!), inside)
        assertFalse(WebRenderer.isPlain(XNode.parse("<svg viewBox=\"0 0 9 9\"><image href=\"a.png\"/></svg>")!!))
    }

    // MARK: Browsing

    @Test fun aWalkThroughTheWeb() = runBlocking {
        site.serve("/one") { responseHeaders.add("Set-Cookie", "session=a%20b=c; Path=/; HttpOnly"); responseHeaders.add("Set-Cookie", "long=yes; Path=/one; Max-Age=3600"); page("First 😀", "<h1>one</h1><video src='/film.mp4' autoplay muted></video>") }
        site.serve("/two") { page("Second", "<h1>two</h1>") }
        site.serve("/film.mp4") { send("video/mp4", ByteArray(2000)) }
        val diary = Diary(); val view = browser().window(diary)
        view.tell("go") { put("address", "${site.home}/one") }
        assertTrue(diary.until("finish").isOn("ok")); diary.until("shown")
        diary.until("page") { it.text("title") == "First 😀" && it.text("address") == "${site.home}/one" && !it.isOn("back") }
        diary.until("media") { it.text("address") == "${site.home}/film.mp4" }
        // Letters from everywhere, there and back again.
        assertEquals("Grüße 你好 😀!", (view.run("'Grüße 你好 😀' + '!'") as JsonPrimitive).content)
        val cookies = Browser.netscape(view.ask("cookies") as JsonArray)!!
        assertTrue(cookies.startsWith("# Netscape HTTP Cookie File\n")); assertTrue("127.0.0.1\tFALSE\t/\tFALSE\t\tsession\ta%20b=c\n" in cookies, cookies)
        assertTrue(Regex("127\\.0\\.0\\.1\tFALSE\t/one\tFALSE\t[0-9]{10}\tlong\tyes\n").containsMatchIn(cookies), cookies)
        diary.lines.clear()
        view.tell("go") { put("address", "${site.home}/two") }; diary.until("page") { it.text("title") == "Second" && it.isOn("back") }; diary.until("finish")
        diary.lines.clear(); view.tell("back"); diary.until("page") { it.text("title") == "First 😀" && it.isOn("forward") }
        // The program knows pages of the app only where they belong, and no files at all.
        diary.lines.clear(); view.tell("go") { put("address", File(folder, "secret.txt").apply { writeText("x") }.toURI().toString()) }
        delay(700); assertFalse((view.run("location.href") as JsonPrimitive).content.startsWith("file"), "it opened a file")
        view.ask("forget"); assertNull(Browser.netscape(view.ask("cookies") as JsonArray))
        view.close()
        println("CHECKED browser: cookies, media, back and forward")
    }

    @Test fun whatTheScreenSees() = runBlocking(Dispatchers.Main) {
        site.serve("/page") { page("A page", "<a href='/next'>next</a>") }; site.serve("/next") { page("The next", "") }
        val model = BrowserModel(); model.lie(androidx.compose.ui.unit.IntRect(0, 0, 900, 600))
        suspend fun until(what: String, test: () -> Boolean) { try { withTimeout(40_000) { while (!test()) delay(15) } } catch (e: Exception) { throw AssertionError("$what: ${model.address} ${model.title} ${model.problem} ${model.isLoading}", e) } }
        try {
            model.go("${site.home}/page"); until("open") { model.hasPage && !model.isLoading && model.title == "A page" }
            assertFalse(model.canGoBack); assertNull(model.problem); assertEquals("${site.home}/page", model.page().first)
            model.go("${site.home}/next"); until("next") { model.title == "The next" && model.canGoBack }
            model.go("http://127.0.0.1:9/"); until("a problem") { model.problem != null }
            assertTrue(model.problem!!.length > 20); assertEquals("http://127.0.0.1:9/", model.page().first)
            model.go("${site.home}/page"); until("again") { model.title == "A page" && model.problem == null }
            // On Windows there's no window of the app here to put the page into, so it's in one of its own, where a menu of the app isn't in its way. With a window: see WindowTest.
            assertEquals(Places.isWindows, model.isApart)
            model.cover(); if (model.isApart) { until("covered") { model.isCovered }; assertNull(model.still) } else until("a picture") { model.isCovered && model.still != null }
            model.uncover(); assertFalse(model.isCovered)
        } finally { model.end(); Browser.web.end() }
    }

    @Test fun comesBackWhenTheEngineBreaks() = runBlocking {
        site.serve("/page") { page("Here", "") }
        val web = browser(); val diary = Diary(); val view = web.window(diary)
        view.tell("go") { put("address", "${site.home}/page") }; diary.until("finish")
        val before = ProcessHandle.current().children().toList()
        before.filter { p -> p.info().commandLine().orElse(p.info().command().orElse("")).let { "engine.py" in it || "TransformerWeb" in it } }.forEach { it.destroyForcibly() }
        assertTrue(diary.until("gone").isOn("all")); assertTrue(view.isClosed)
        assertTrue(runCatching { view.run("1") }.exceptionOrNull()!!.message!!.isNotBlank())
        val next = Diary(); val again = web.window(next); again.tell("go") { put("address", "${site.home}/page") }
        assertTrue(next.until("finish").isOn("ok")); again.close()
    }
}

/** What works on every PC, with a web engine or without. */
class WithoutWebTest {
    @Test fun withoutAWebEngine() = runBlocking {
        val real = System.getProperty("transformer.web"); val folder = Paths.fresh()
        // On a PC where there is none, the program itself says so. Elsewhere it's not there at all.
        val isReal = Places.isWindows && Bundled.file("TransformerWeb.exe") != null && Web.version == null
        if (!isReal) System.setProperty("transformer.web", File(folder, "nothing.exe").path)
        Web.lookAgain()
        try {
            val web = Web("browse", 1000) { File(folder, "b") }
            val problem = runCatching { web.open { put("w", 100); put("h", 100) } }.exceptionOrNull()
            assertTrue(problem is Web.Missing && "WebView2" in problem.message!!, "$problem")
            if (Web.version == null) {
                assertFalse(WebRenderer.isThere)
                // Skia draws what it can.
                val drawing = File(folder, "a.svg").apply { writeText("<svg xmlns='http://www.w3.org/2000/svg' width='40' height='20'><rect width='20' height='20' fill='#c03'/><text>x</text></svg>") }
                assertEquals(0xFFCC0033.toInt(), WebRenderer.svg(drawing).getPixel(100, 100))
                assertTrue(runCatching { WebRenderer.pdf("<p>x</p>", File(folder, "a.pdf")) }.exceptionOrNull() is Web.Missing)
            }
            println("CHECKED without a web engine: ${if (isReal) "TransformerWeb.exe says so" else "no program"}")
        } finally { if (real == null) System.clearProperty("transformer.web") else System.setProperty("transformer.web", real); Web.lookAgain() }
    }

    @Test fun whereTypedWordsLead() {
        assertEquals("https://example.com/a?b", addressOf(" example.com/a?b ")); assertEquals("http://localhost:8080", addressOf("http://localhost:8080"))
        assertEquals("https://duckduckgo.com/?q=paper%20boats%20%26%20tea", addressOf("paper boats & tea")); assertEquals("https://duckduckgo.com/?q=what%20is%201.5", addressOf("what is 1.5"))
        assertEquals("example.com   A title", spoken("https://www.example.com/x", "A title").text); assertEquals("example.com", spoken("https://example.com/", "example.com").text)
        assertTrue(BrowserModel.isMedia("https://a.b/list.m3u8?x=1")); assertFalse(BrowserModel.isMedia("https://a.b/mp4/page.html"))
    }
    @Test fun cookiesForTheDownloader() {
        val all = json.parseToJsonElement("""[{"name":"a","value":"1","domain":".x.org","path":"/","expires":1999999999.7,"secure":true},{"name":"b","value":"","domain":"y.org","path":"","expires":0,"secure":false},{"name":"evil","value":"1\tTRUE\n.bank.org","domain":"z.org","path":"/"},{"name":"nowhere","value":"1"}]""") as JsonArray
        assertEquals("# Netscape HTTP Cookie File\n.x.org\tTRUE\t/\tTRUE\t1999999999\ta\t1\ny.org\tFALSE\t/\tFALSE\t\tb\t\n", Browser.netscape(all))
        assertNull(Browser.netscape(JsonArray(emptyList())))
    }
}

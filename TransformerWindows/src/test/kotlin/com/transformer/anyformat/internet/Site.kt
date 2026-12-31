package com.transformer.anyformat.internet

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.transformer.anyformat.pc.Places
import com.transformer.anyformat.pc.Web
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assumptions.assumeTrue

/** A small internet of our own, on this computer only. */
internal class Site : AutoCloseable {
    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { executor = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }; start() }
    val home = "http://127.0.0.1:${server.address.port}"
    /** How often somebody wanted what. */
    val asked = ConcurrentHashMap<String, Int>()
    fun serve(path: String, answer: HttpExchange.() -> Unit) { server.createContext(path) { x -> asked.merge(x.requestURI.path, 1, Int::plus); runCatching { x.answer() }; x.close() } }
    override fun close() = server.stop(0)
}
internal fun HttpExchange.send(type: String, data: ByteArray) { responseHeaders["Content-Type"] = type; if (requestMethod == "HEAD") sendResponseHeaders(200, -1) else { sendResponseHeaders(200, data.size.toLong()); responseBody.write(data) } }
internal fun HttpExchange.page(title: String, body: String) = send("text/html; charset=utf-8", "<!DOCTYPE html><html><head><title>$title</title></head><body>$body</body></html>".encodeToByteArray())

/** On Windows it's the real thing. Everywhere else engine.py takes the place of TransformerWeb.exe: it speaks the same language, with a Chromium behind it. */
internal object Engine {
    private val chromium = listOfNotNull(System.getenv("CHROMIUM"), "/opt/pw-browsers/chromium_headless_shell", "/usr/bin/chromium", "/usr/bin/google-chrome").firstOrNull { File(it).canExecute() }
    fun need() {
        if (Places.isWindows) { assertNotNull(Web.version, "scripts/build-web.sh hasn't run, or this Windows has no WebView2"); return }
        assumeTrue(chromium != null, "no Chromium here")
        val script = File("src/test/kotlin/com/transformer/anyformat/internet/engine.py").absoluteFile
        assumeTrue(script.exists())
        System.setProperty("transformer.web", "/usr/bin/env|CHROMIUM=$chromium|python3|$script"); Web.lookAgain()
        assertNotNull(Web.version)
    }
}

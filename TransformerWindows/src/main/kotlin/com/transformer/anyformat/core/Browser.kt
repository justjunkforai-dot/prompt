package com.transformer.anyformat.core

import com.transformer.anyformat.pc.Web
import com.transformer.anyformat.pc.isOn
import com.transformer.anyformat.pc.text
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive

/** What the built-in browser and the downloader share: who the user is signed in as. */
object Browser {
    private val home get() = File(Paths.support, "browser")
    /** The cookies as they were when the browser was last used, so that the downloader doesn't have to start it. */
    private val kept get() = File(Paths.support, "browser-cookies.txt")
    /** Stays running for a while after it was closed: whoever signs in often opens it twice. */
    internal val web = Web("browse", 60_000) { if (Prefs.bool("browser-forget")) empty(); home }

    /** What Windows' own web engine calls itself. Without one it's what most people have. */
    val agent: String get() {
        val main = (Web.version ?: Prefs.text("browser-version"))?.substringBefore('.')?.takeIf { it.length in 2..4 && it.all(Char::isDigit) } ?: "160"
        if (Web.version != null && Prefs.text("browser-version") != Web.version) Prefs.set("browser-version", Web.version)
        return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$main.0.0.0 Safari/537.36 Edg/$main.0.0.0"
    }

    /** Whether somebody was signed in to YouTube when the browser was last used. */
    fun isMember(): Boolean = export()?.lineSequence().orEmpty().filter { it.substringBefore('\t').endsWith("youtube.com") }.map { it.split('\t').getOrElse(5) { "" } }.toSet().let { "LOGIN_INFO" in it && it.any { name -> name.endsWith("SAPISID") } }

    /** Only phones have to remember every site: here the engine tells all cookies at once. */
    fun visited(@Suppress("UNUSED_PARAMETER") host: String) {}

    /** The browser's cookies in the format download tools read. Nothing when there are none. */
    fun export(): String? = if (!App.hasPhone || Prefs.bool("browser-forget")) null else runCatching { kept.readText() }.getOrNull()?.takeIf { it.isNotBlank() }

    /** Writes down who the user is signed in as right now. */
    internal suspend fun keep(view: Web.View) {
        val all = try { netscape(view.ask("cookies", 10) as? JsonArray ?: return) } catch (e: CancellationException) { throw e } catch (_: Exception) { return }
        if (view.isClosed || Prefs.bool("browser-forget")) return
        withContext(Dispatchers.IO) { runCatching { if (all == null) kept.delete() else if (runCatching { kept.readText() }.getOrNull() != all) kept.writeSafely(all.encodeToByteArray()) } }
    }
    internal fun netscape(cookies: JsonArray): String? {
        val rows = LinkedHashSet<String>()
        for (c in cookies) {
            if (c !is JsonObject) continue
            val name = c.text("name") ?: continue; val value = c.text("value") ?: ""; val domain = c.text("domain")?.ifEmpty { null } ?: continue; val path = c.text("path")?.ifEmpty { null } ?: "/"
            if (listOf(name, value, domain, path).any { text -> text.any { it == '\t' || it == '\n' || it == '\r' } }) continue
            val expires = c["expires"]?.jsonPrimitive?.doubleOrNull?.toLong() ?: 0
            rows += listOf(domain, if (domain.startsWith(".")) "TRUE" else "FALSE", path, if (c.isOn("secure")) "TRUE" else "FALSE", if (expires > 0) expires.toString() else "", name, value).joinToString("\t")
        }
        return if (rows.isEmpty()) null else "# Netscape HTTP Cookie File\n" + rows.joinToString("\n") + "\n"
    }

    /** From now on nobody is signed in anywhere, even if the engine still holds on to its files for a moment. */
    fun signOutEverywhere() {
        Prefs.set("browser-forget", true)
        Paths.support.listFiles { f -> f.name.startsWith("cookies") || f.name == kept.name }?.forEach { it.delete() }
        // With a page open, the page does it: see forget.
        if (!web.isOpen) App.scope.launch(Dispatchers.IO) { web.end(); empty() }
    }
    /** The same, while the browser is open. */
    internal suspend fun forget(view: Web.View) {
        signOutEverywhere()
        view.ask("forget", 30)
        Prefs.set("browser-forget", null)
    }
    /** The engine takes a moment to let go of its files. What's still there then goes the next time the browser is opened, before anything else. */
    private fun empty() {
        for (turn in 1..20) { if (!home.exists() || home.deleteRecursively()) { Prefs.set("browser-forget", null); return }; Thread.sleep(150) }
    }
}

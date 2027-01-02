package com.transformer.anyformat.core

import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebStorage
import androidx.webkit.CookieManagerCompat
import androidx.webkit.WebViewFeature
import java.net.HttpCookie

/** What the built-in browser and the downloader share: who the user is signed in as. */
object Browser {
    /** What Chrome on this phone calls itself. Sites send plain web views a poorer page, or none. */
    val agent: String by lazy {
        val own = runCatching { WebSettings.getDefaultUserAgent(App.context) }.getOrNull() ?: "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36"
        own.replace("; wv", "").replace(Regex(" Version/[\\d.]+"), "").replace(Regex("; Android ([\\d.]+);[^)]*\\)"), "; Android 10; K)")
    }

    /** What the phone's web view calls itself when nobody tells it otherwise. */
    private val own: String? by lazy { runCatching { WebSettings.getDefaultUserAgent(App.context) }.getOrNull() }
    private val strict = setOf("google", "youtube", "youtu", "googleusercontent")
    /** Google looks closely at who is asking and doesn't let anybody sign in whose name doesn't fit the rest. There the web view says what it is. */
    fun agentFor(url: String): String {
        val host = runCatching { java.net.URI(url).host }.getOrNull()?.lowercase() ?: return agent
        return if (host.split('.').dropLast(1).takeLast(2).any { it in strict }) own ?: agent else agent
    }

    /** Whether somebody is signed in to YouTube here. */
    fun isMember(): Boolean = App.hasPhone && runCatching { CookieManager.getInstance().getCookie("https://www.youtube.com/") }.getOrNull().orEmpty().let { "LOGIN_INFO=" in it && "SAPISID=" in it }

    /** Android only tells the cookies of a site one asks for, so the browser notes every site it was on. */
    fun visited(host: String) {
        val known = Prefs.texts("browser-sites")
        if (host.isNotEmpty() && host !in known) Prefs.set("browser-sites", (listOf(host) + known).take(300))
    }

    /** The browser's cookies in the format download tools read. Nothing when there are none. */
    fun export(): String? {
        if (!App.hasPhone) return null
        val sites = Prefs.texts("browser-sites")
        if (sites.isEmpty()) return null
        val manager = runCatching { CookieManager.getInstance() }.getOrNull() ?: return null
        val rows = LinkedHashSet<String>()
        for (site in sites) {
            val url = "https://$site/"
            if (WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO)) {
                for (line in CookieManagerCompat.getCookieInfo(manager, url)) for (c in runCatching { HttpCookie.parse("Set-Cookie: $line") }.getOrDefault(emptyList())) {
                    val domain = c.domain ?: site
                    val expires = if (c.maxAge > 0) System.currentTimeMillis() / 1000 + c.maxAge else 0
                    row(rows, domain, c.domain != null, c.path ?: "/", c.secure, expires, c.name, c.value ?: "")
                }
            } else for (pair in manager.getCookie(url)?.split("; ").orEmpty()) {
                val name = pair.substringBefore('=')
                // The site they belong to isn't told: all of it is the best guess.
                val root = site.split('.').let { if (it.size > 2) it.takeLast(if (it[it.size - 2].length <= 3 && it.size > 3) 3 else 2) else it }.joinToString(".")
                row(rows, ".$root", true, "/", true, 0, name, pair.substringAfter('=', ""))
            }
        }
        return if (rows.isEmpty()) null else "# Netscape HTTP Cookie File\n" + rows.joinToString("\n") + "\n"
    }
    private fun row(rows: MutableSet<String>, domain: String, everywhere: Boolean, path: String, secure: Boolean, expires: Long, name: String, value: String) {
        if ('\t' in name || '\t' in value || '\n' in value) return
        val all = if (everywhere && !domain.startsWith(".")) ".$domain" else domain
        rows += listOf(all, if (all.startsWith(".")) "TRUE" else "FALSE", path, if (secure) "TRUE" else "FALSE", if (expires > 0) expires.toString() else "", name, value).joinToString("\t")
    }

    fun signOutEverywhere() {
        CookieManager.getInstance().apply { removeAllCookies(null); flush() }
        WebStorage.getInstance().deleteAllData()
        Prefs.set("browser-sites", null)
        Paths.support.listFiles { f -> f.name.startsWith("cookies") }?.forEach { it.delete() }
    }
}

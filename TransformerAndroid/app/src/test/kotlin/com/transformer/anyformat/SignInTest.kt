package com.transformer.anyformat

import android.webkit.CookieManager
import android.webkit.WebSettings
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Browser
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.music.Music
import com.transformer.anyformat.music.SoundQuality
import com.transformer.anyformat.music.Tune
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Signing in to YouTube, and what the music does with it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = QuietApp::class)
class SignInTest {
    @After fun clean() { Downloader.stub = null; CookieManager.getInstance().removeAllCookies(null) }

    @Test fun googleIsToldTheTruth() {
        val own = WebSettings.getDefaultUserAgent(App.context)
        for (url in listOf("https://accounts.google.com/ServiceLogin?x=1", "https://www.youtube.com/", "https://accounts.google.co.uk/a", "https://youtu.be/x", "https://m.youtube.com/watch?v=1")) assertEquals(url, own, Browser.agentFor(url))
        for (url in listOf("https://www.instagram.com/", "https://example.com/google.com", "https://duckduckgo.com/?q=youtube", "nonsense")) assertEquals(url, Browser.agent, Browser.agentFor(url))
    }

    @Test fun whoIsSignedIn() {
        val jar = CookieManager.getInstance()
        assertFalse(Browser.isMember())
        jar.setCookie("https://www.youtube.com/", "VISITOR_INFO1_LIVE=x")
        assertFalse("only looked around", Browser.isMember())
        jar.setCookie("https://www.youtube.com/", "SAPISID=a"); jar.setCookie("https://www.youtube.com/", "LOGIN_INFO=b")
        assertTrue(Browser.isMember())
    }

    @Test fun whatStoppedIsAskedForAnotherWay() = runBlocking {
        val asked = ArrayList<JsonObject>()
        Downloader.stub = { _, argument -> asked += argument; """{"item":{"kind":"song","source":"youtube","id":"a","title":"A"},"url":"https://x/y"}""" }
        val tune = Tune(kind = "song", source = "youtube", key = "a", title = "A")
        Music.stopped += tune.id
        repeat(2) { Music.prepare(tune, SoundQuality.original, File("/nowhere"), ahead = false) }
        assertEquals("only the next time", listOf(true, false), asked.map { "again" in it })
    }

    @Test fun theTestSaysWhatHappened() = runBlocking {
        Downloader.stub = { name, _ -> if (name == "music-checkup") """{"steps":[{"way":"quick","seconds":0.4,"error":"no"},{"way":"member","seconds":0.9,"format":"Opus · 130 kbps","begins":0.1,"goes on":0.2}],"signed":true,"engine":"2026.12.12"}""" else null }
        assertEquals("Signed in to YouTube.\n\nQuick way: 0.4 s\nDidn't work: no\n\nQuick, with your account: 0.9 s\nOpus · 130 kbps\nfirst sound after 0.1 s, the rest after 0.2 s\n\nEngine 2026.12.12", Music.checkup().told)
    }
}

package com.transformer.walk

import android.os.SystemClock.sleep
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class MusicWalk : Walk() {
    private fun songs() {
        find(tag("music-search"))
        tap(By.desc("Library"))
        // A slow phone may still be busy with the page when it's touched.
        for (attempt in 1..3) { seek(tag("library-On this phone")).click(); if (has(tag("tune-Harbour"), 12)) return; if (!has(tag("library-On this phone"))) break }
        find(tag("tune-Harbour"))
    }

    /** The user's own songs: works without the internet. */
    @Test fun ownSongs() {
        // On a slow computer the three songs are over before this is, and what would come next doesn't play there.
        start("samples loop")
        find(tag("music-search"))
        tap(By.desc("Library"))
        sleep(1000)
        snap("30-library")
        songs()
        tap(tag("tune-Harbour"))
        find(tag("mini-player"))
        sleep(2000)
        snap("31-own-songs")
        checkApart(tag("mini-player"), By.desc("Music"), By.desc("Files"))
        tap(tag("mini-player"))
        find(tag("now-toggle"))
        sleep(2000)
        snap("32-now-playing")
        checkApart(tag("like"), tag("now-more"), tag("now-previous"), tag("now-toggle"), tag("now-next"), tag("now-queue"), tag("now-lyrics"))
        val before = playing()
        sleep(2000)
        assertTrue("the song goes on: $before", playing() > before)
        tap(tag("like"))
        tap(tag("now-queue"))
        sleep(1000)
        snap("33-queue")
        tap(tag("now-more"))
        find(By.text("Equalizer"))
        snap("34-song-menu")
        tap(By.text("Equalizer"))
        find(tag("equalizer"))
        tap(By.text("Bass boost"))
        sleep(1000)
        snap("35-equalizer")
        phone.pressBack(); sleep(800)
        tap(tag("now-more"))
        seekInMenu("Add to playlist…")
        tap(By.textContains("New playlist"))
        val field = By.clazz("android.widget.EditText")
        find(field).text = "Evening"
        tap(By.text("Create"))
        sleep(1500)
        tap(tag("now-close"))
        find(tag("mini-player"))
        // A swipe skips, and that's all it does.
        sleep(1000)
        // The three songs go round, so on a slow computer it may be any of them by now.
        val song = find(tag("mini-player")).contentDescription
        find(tag("mini-player")).swipe(Direction.LEFT, 0.7f)
        sleep(2000)
        assertFalse("a swipe on the small player shouldn't open the big one", has(tag("now-close")))
        assertFalse("a swipe to the left should skip $song", find(tag("mini-player")).contentDescription == song)
        phone.pressBack()
        seek(tag("playlist-Evening")).click()
        find(tag("play-all"))
        sleep(1000)
        snap("36-playlist")
        tap(By.desc("Files"))
        find(By.desc("Songs"))
        assertTrue("the music goes on in the Files tab", has(tag("mini-player")))
        snap("37-files-with-player")
        // The notification, and playing on with the app out of sight.
        phone.pressHome()
        phone.openNotification()
        sleep(2500)
        snap("38-notification")
        phone.pressBack()
        val state = shell("dumpsys media_session")
        assertTrue("it plays on in the background", Regex("package=$APP[\\s\\S]*?state=(PLAYING|PlaybackState \\{state=(3|PLAYING))").containsMatchIn(state))
    }
    private fun seekInMenu(text: String) { if (!has(By.text(text), 3)) swipe(0.5, 0.75, 0.5, 0.5); tap(By.text(text)) }
    /** Where the song is, as the position bar tells it: "0:07 of 3:20". */
    private fun playing(): Int = find(tag("position")).let { bar -> Regex("(\\d+):(\\d+)").find((bar.contentDescription ?: "") + " " + (bar.text ?: ""))?.let { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() } ?: -1 }

    /** Everything that moves, one after the other. */
    @Test fun motion() {
        start()
        songs()
        frames("start")
        tap(tag("tune-Harbour"))
        find(tag("mini-player"))
        sleep(1000)
        tap(By.desc("More about Night Train"))
        find(By.text("Add to queue"))
        sleep(400)
        snap("70-menu")
        tap(By.text("Add to queue"))
        sleep(1500)
        tap(tag("mini-player"))
        find(tag("now-toggle"))
        sleep(1500)
        frames("opening the player")
        snap("71-player")
        val x = (width * 0.36).toInt()
        val y = (height * 0.32).toInt()
        phone.click(x, y)
        sleep(1200)
        frames("ripple")
        tapTwice(x, y)
        snap("71c-hearts")
        sleep(1500)
        assertTrue("two taps on the cover like the song", has(By.desc("Remove from liked"), 5))
        tap(tag("now-toggle")); sleep(1000); snap("72-paused"); tap(tag("now-toggle"))
        sleep(800)
        tap(tag("now-next"))
        snap("73-melting")
        sleep(2500)
        frames("next song")
        press(x, y, 900)
        sleep(2500)
        snap("73c-record")
        press(width / 2, y, 900)
        sleep(1500)
        // Two taps go back to the song before. On a slow phone the second one would come too late if each of them waited for the screen.
        for (n in 1..4) { if (has(By.text("Harbour"), 2)) break; find(tag("now-previous")).visibleCenter.let { tapTwice(it.x, it.y) }; sleep(2500) }
        tap(tag("now-lyrics"))
        sleep(3000)
        snap("74-lyrics")
        assertFalse("the first song has lyrics", has(By.textContains("No lyrics")))
        sleep(7000)
        snap("75-lyrics-alone")
        frames("lyrics")
        patient(false)
        phone.click(width / 2, (height * 0.4).toInt())
        sleep(600)
        snap("75c-woken")
        tapAwake(tag("now-queue"))
        patient()
        sleep(1500)
        snap("76-queue")
        // Pulled down, it closes.
        tap(tag("now-queue"))
        sleep(1000)
        swipe(0.5, 0.25, 0.5, 0.75)
        assertTrue("pulling closes the player", has(By.desc("Files"), 10))
        snap("77-closed")
        // So does the system's own gesture.
        tap(tag("mini-player")); find(tag("now-toggle")); sleep(800)
        phone.pressBack()
        assertTrue("back closes the player", has(By.desc("Files"), 10))
        scroll(); scroll(false)
        frames("scrolling")
    }

    @Test fun offlineSettingsAndDoors() {
        start("samples offline")
        find(tag("offline-shuffle"))
        sleep(1000)
        snap("60-offline")
        tap(tag("offline-shuffle"))
        find(tag("mini-player"))
        tap(By.desc("Music settings"))
        find(tag("offline-mode"))
        sleep(1000)
        snap("61-music-settings")
        seek(tag("haptics-switch"))
        snap("62-haptics-settings")
        shell("am force-stop $APP")
        link("transformer:search")
        find(tag("music-field"), 40)
        sleep(800)
        snap("63-door")
        // The system's own back button leads out of the search and not out of the app.
        phone.pressBack(); sleep(500); if (!has(tag("music-search"))) phone.pressBack()
        assertTrue("back leads to the front page", has(tag("music-search"), 10))
    }

    /** The place to search in answers to every tap, with and without a song at the bottom, and the keyboard comes each time. */
    @Test fun searchBar() {
        start()
        val missed = ArrayList<String>()
        fun keyboard() = "mInputShown=true" in shell("dumpsys input_method")
        fun comes(what: String) {
            val opened = has(tag("music-field"), 10)
            var up = false
            if (opened) for (n in 1..16) { up = keyboard(); if (up) break; sleep(500) }
            say("search bar, $what: ${if (!opened) "NOT opened" else if (up) "fine" else "NO keyboard"}")
            if (!up) { missed += what; snap("90-search-${missed.size}") }
        }
        fun leave() { for (n in 1..4) { if (has(tag("music-search"), 2) && !has(tag("music-field"))) return; phone.pressBack(); sleep(700) } }
        for (round in 1..2) {
            find(tag("music-search")); tap(tag("music-search")); comes("round $round")
            // Without the keyboard, a tap on the field brings it back.
            phone.pressBack(); sleep(1200)
            if (has(tag("music-field"))) { tap(tag("music-field")); comes("round $round, the field again") }
            leave()
            val at = find(tag("music-search")).visibleCenter
            tapTwice(at.x, at.y); comes("round $round, two quick taps")
            sleep(500); phone.pressBack(); sleep(1000); phone.pressBack(); sleep(1500)
            if (has(tag("music-field"))) missed += "round $round: there was a second page"
            leave()
            // Back, and at once in again.
            tap(tag("music-search")); comes("round $round, before the change of mind")
            phone.pressBack(); sleep(700); phone.pressBack(); sleep(150); phone.click(at.x, at.y); comes("round $round, changed its mind")
            leave()
            if (round == 1) { songs(); tap(tag("tune-Harbour")); find(tag("mini-player")); phone.pressBack(); sleep(800); tap(By.desc("Discover")); scroll(false); sleep(800) }
        }
        assertTrue("the search bar didn't answer: $missed", missed.isEmpty())
    }

    /** Buttons answer right after a list was pushed against its end, and also much later. */
    @Test fun tapsAtTheEnd() {
        shell("settings put system font_scale 1.5")
        val missed = ArrayList<String>()
        try {
            start()
            find(tag("music-search")); tap(By.desc("Library")); find(tag("library-Saved")); sleep(1000)
            for (wait in longArrayOf(0, 150, 400, 1000, 5000)) {
                // Quick, and further than the list goes.
                repeat(3) { phone.swipe(width / 2, height * 7 / 10, width / 2, height * 3 / 10, 6) }
                val at = find(tag("library-Saved")).visibleCenter
                sleep(wait)
                phone.click(at.x, at.y)
                val opened = phone.wait(androidx.test.uiautomator.Until.gone(tag("library-Saved")), 10000) == true
                say("a tap $wait ms after the end of the list: ${if (opened) "fine" else "NOT answered"}")
                if (!opened) missed += "$wait ms" else { phone.pressBack(); find(tag("library-Saved")); sleep(1500) }
            }
        } finally { shell("settings put system font_scale 1.0") }
        assertTrue("taps that did nothing, so long after the end of the list: $missed", missed.isEmpty())
    }

    /** Very large letters, and the phone lying on its side: everything can still be reached. */
    @Test fun bigLettersAndLyingDown() {
        shell("settings put system font_scale 1.5")
        start("samples loop")
        songs()
        tap(tag("tune-Harbour"))
        find(tag("mini-player"))
        snap("69-big-songs")
        phone.pressBack()
        sleep(800)
        snap("69-big-library")
        tap(By.desc("Files"))
        find(By.desc("Projects"))
        snap("70-big-files")
        tap(tag("mini-player"))
        find(tag("now-toggle"))
        sleep(1500)
        snap("72-big-player")
        val controls = arrayOf(tag("like"), tag("now-more"), tag("now-previous"), tag("now-toggle"), tag("now-next"), tag("now-queue"))
        checkApart(*controls)
        shell("settings put system font_scale 1.0")
        phone.setOrientationLeft()
        sleep(3000)
        snap("73-lying-player")
        checkApart(*controls)
        phone.pressBack()
        sleep(1000)
        snap("74-lying-files")
        tap(By.desc("Music"))
        sleep(1000)
        snap("75-lying-music")
    }

    /** The real services. When one of them is down or turns this computer away, that's not the app's fault. */
    @Test fun fromTheInternet() {
        start("empty internet")
        find(tag("music-search"), 30)
        val came = has(tags("card-"), 90) || has(tags("tune-"), 1)
        sleep(5000)
        snap("40-home")
        assumeTrue("the front page came", came)
        tap(tag("music-search"))
        type(tag("music-field"), "daft punk")
        sleep(3000)
        snap("41-suggestions")
        phone.pressEnter()
        assumeTrue("results came", has(tags("tune-"), 60))
        sleep(4000)
        snap("42-results")
        tap(tags("tune-"))
        // YouTube turns away computers like this one. Then the app has to say so, and offer to sign in.
        if (has(By.text("This didn't play"), 45)) {
            snap("45-turned-away")
            say("the site turned this computer away")
            find(By.text("Sign in to YouTube"))
            tap(By.text("OK"))
            goes(By.text("This didn't play"))
            find(tag("mini-player"))
            assumeTrue("the site let this computer play", false)
        }
        find(tag("mini-player"))
        tap(tag("mini-player"))
        find(tag("now-toggle"))
        val plays = has(By.textContains("kbps"), 90)
        sleep(4000)
        snap("46-streaming")
        say("a song from the internet ${if (plays) "plays" else "doesn't play here"}, at ${playing()} s")
        assumeTrue("the site let this computer play", plays)
        tap(tag("now-lyrics"))
        sleep(5000)
        snap("47-lyrics")
    }
}

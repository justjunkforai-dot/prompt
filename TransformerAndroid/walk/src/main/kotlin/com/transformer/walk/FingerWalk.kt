package com.transformer.walk

import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import java.lang.Thread.sleep
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Taps like a person: the finger trembles, rolls a little, comes down near the edge, and comes too early. UiAutomator's own taps lie perfectly
 * still in the middle and wait until nothing moves any more, so they never notice a button that only answers most of the time.
 */
class FingerWalk : Walk() {
    private enum class Way { short, drifts, sideways, jitters, long, edge }
    private val chance = Random(7)
    private val density by lazy { InstrumentationRegistry.getInstrumentation().context.resources.displayMetrics.density }
    private var taps = 0
    private val lost = ArrayList<String>()
    private val slow = ArrayList<String>()

    private fun send(what: Int, down: Long, at: Long, x: Float, y: Float, pressure: Float, size: Float) {
        val wait = at - SystemClock.uptimeMillis()
        if (wait > 0) sleep(wait)
        val finger = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }
        val place = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; this.pressure = pressure; this.size = size }
        val event = MotionEvent.obtain(down, at, what, 1, arrayOf(finger), arrayOf(place), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        InstrumentationRegistry.getInstrumentation().uiAutomation.injectInputEvent(event, false)
        event.recycle()
    }
    private fun touch(place: Rect, way: Way) {
        val (time, far) = when (way) { Way.short -> 45L to 2f; Way.drifts -> 90L to 5f; Way.sideways -> 110L to 6f; Way.jitters -> 150L to 2f; Way.long -> 180L to 3f; Way.edge -> 100L to 5f }
        val angle = when (way) { Way.drifts -> PI / 2; Way.sideways -> 0.0; else -> chance.nextDouble(2 * PI) }
        var x = place.exactCenterX(); var y = place.exactCenterY()
        if (way == Way.edge) { x += cos(angle).toFloat() * (place.width() / 2 - 4 * density); y += sin(angle).toFloat() * (place.height() / 2 - 4 * density) }
        val down = SystemClock.uptimeMillis()
        send(MotionEvent.ACTION_DOWN, down, down, x, y, 0.4f, 0.1f)
        var past = 0L
        while (past < time - 8) {
            past += chance.nextLong(4, 9)
            val part = past.toFloat() / time
            val away = far * density * if (way == Way.jitters) sin(part * 6 * PI).toFloat() else part
            send(MotionEvent.ACTION_MOVE, down, down + past, x + away * cos(angle).toFloat(), y + away * sin(angle).toFloat(), 0.4f + 0.3f * part, 0.1f + 0.1f * part)
        }
        send(MotionEvent.ACTION_UP, down, down + time, x + (if (way == Way.jitters) 0f else far * density * cos(angle).toFloat()), y + (if (way == Way.jitters) 0f else far * density * sin(angle).toFloat()), 0.2f, 0.1f)
    }
    /** Touches it once. [works] has to become true soon; if not, the tap is written down as lost and done again the usual way, so that the walk goes on. */
    private fun answers(name: String, what: BySelector, way: Way, works: () -> Boolean) {
        // The lyrics may have the screen for themselves. Then the first touch only brings the buttons back.
        if (has(tag("now-close"))) { if (has(tag("lyrics"))) { runCatching { phone.click(width / 2, (height * 0.7).toInt()) }; sleep(500) } }
        // Where the phone is slow, they're gone again while the robot still looks.
        var place: Rect? = null
        for (n in 1..5) { place = runCatching { (if (has(tag("now-close")) || has(tag("now-wake"))) awake(what) else find(what)).visibleBounds }.getOrNull(); if (place != null) break }
        if (place == null) place = find(what).visibleBounds
        taps++
        forget()
        touch(place, way)
        // The emulator draws four pictures a second.
        val end = SystemClock.uptimeMillis() + 9000
        while (SystemClock.uptimeMillis() < end) { if (runCatching(works).getOrDefault(false)) return; sleep(80) }
        // The app says what became of the touch. "tap": a button got it, and the robot only doesn't see what it did, or something came in between.
        val fate = touches()
        val got = fate.any { it.startsWith("tap") }
        if (got) slow += "$name ($way)" else lost += "$name ($way)"
        say("finger: $name ${if (got) "was tapped, but the robot sees nothing of it" else "didn't answer"}, $way at $place: ${fate.joinToString("; ").ifEmpty { "the app never heard of it" }}")
        snap("finger-lost-${lost.size + slow.size}")
        if (!runCatching(works).getOrDefault(false)) { phone.findObject(what)?.click(); sleep(1500) }
    }
    /** How long one picture takes here. */
    private val picture by lazy { Regex("50th percentile: ([0-9]+)").find(shell("dumpsys gfxinfo $APP"))?.groupValues?.get(1)?.toLong() ?: 16L }
    private fun done(what: String) {
        say("finger: $what, ${lost.size} of $taps taps lost${if (lost.isEmpty()) "" else ": " + lost.joinToString()}${if (slow.isEmpty()) "" else ", ${slow.size} not seen: " + slow.joinToString()}")
        assertTrue("taps without an answer: $lost", lost.isEmpty())
    }
    private fun songs() {
        find(tag("music-search"))
        patient(false)
        tap(By.desc("Library")); sleep(800)
        seek(tag("library-On this phone")).click()
        find(tag("tune-Harbour"), 40)
    }

    @Test fun buttons() {
        // Otherwise it goes on with songs from the internet after ten minutes, and those don't play on GitHub's computers.
        start("samples loop")
        songs()
        tap(tag("tune-Harbour"))
        find(tag("mini-player"))
        sleep(1500)
        for (way in Way.entries) {
            answers("the small player", tag("mini-player"), way) { has(tag("now-close")) }
            sleep(900)
            for (name in listOf("now-queue", "now-lyrics")) for (on in listOf(true, false)) { answers(if (on) name else "$name again", tag(name), way) { phone.findObject(tag(name))?.let { it.isSelected || it.isChecked } == on }; sleep(700) }
            val before = awake(tag("now-toggle")).contentDescription
            answers("pause", tag("now-toggle"), way) { phone.findObject(tag("now-toggle"))?.contentDescription.let { it != null && it != before } }
            sleep(400)
            answers("play", tag("now-toggle"), way) { phone.findObject(tag("now-toggle"))?.contentDescription == before }
            answers("the song's menu", tag("now-more"), way) { has(By.text("Equalizer")) }
            phone.pressBack(); goes(By.text("Equalizer")); sleep(400)
            answers("the arrow down", tag("now-close"), way) { has(tag("mini-player")) }
            sleep(900)
            answers("the tab Files", By.desc("Files"), way) { has(By.desc("Songs")) }
            answers("the tab Music", By.desc("Music"), way) { has(tag("tune-Harbour")) }
            answers("the way back", By.desc("Back"), way) { has(By.desc("Music settings")) }
            sleep(700)
            answers("Discover", By.desc("Discover"), way) { !has(tag("library-On this phone")) }
            answers("the search bar", tag("music-search"), way) { has(tag("music-field")) }
            sleep(900)
            answers("the way back from the search", By.desc("Back"), way) { has(tag("music-search")) }
            sleep(700)
            answers("the settings", By.desc("Music settings"), way) { !has(tag("music-search")) }
            sleep(600); phone.pressBack(); find(tag("music-search")); sleep(600)
            answers("Library", By.desc("Library"), way) { has(tag("library-Liked songs")) }
            seek(tag("library-On this phone"))
            answers("a tile", tag("library-On this phone"), way) { has(tag("tune-Harbour")) }
            sleep(700)
        }
        done("all buttons")
    }

    /** Somebody has pushed the page up a little. What still looks out from under the header has to answer: it used to be the header that got the touch, and did nothing with it. */
    @Test fun underTheHeader() {
        start()
        for (way in Way.entries) for (far in listOf(22, 34)) {
            val gear = find(By.desc("Music settings")).visibleBounds; val whole = find(tag("music-search")).visibleBounds
            // Slowly, so that it stays where it was left.
            phone.swipe(width / 2, height / 2, width / 2, height / 2 - ((far + 8) * density).toInt(), 60); sleep(1200)
            val place = find(tag("music-search")).visibleBounds
            if (place.top >= whole.top) { say("finger: the page wasn't pushed up"); continue }
            forget(); touch(Rect(place.left, maxOf(place.top, gear.centerY() + (2 * density).toInt()), gear.left - (10 * density).toInt(), place.bottom), way); taps++
            if (!has(tag("music-field"), 9)) { lost += "the search bar, pushed up by ${whole.top - place.top}, $way"; say("finger: the half hidden search bar at $place didn't answer, $way: ${touches().joinToString("; ")}"); snap("finger-half-${lost.size}") } else { sleep(900); tap(By.desc("Back")) }
            find(tag("music-search")); sleep(500)
            phone.swipe(width / 2, height / 2, width / 2, height / 2 + (120 * density).toInt(), 20); sleep(900)
        }
        done("half under the header")
    }

    /** People don't wait until everything has come to rest. Where only a few pictures are drawn in a second, nothing can answer sooner. */
    @Test fun tooEarly() {
        start()
        songs()
        tap(tag("tune-Harbour"))
        sleep(2500)
        val small = find(tag("mini-player")).visibleBounds
        fun open() { find(tag("mini-player"), 10); sleep(1200); phone.findObject(tag("mini-player"))?.click(); find(tag("now-close")); sleep(1500) }
        say("finger: one picture takes $picture ms")
        for (wait in listOf(900L, 700, 500, 400, 300, 200).filter { it >= 3 * picture }) {
            open()
            val arrow = find(tag("now-close")).visibleBounds
            touch(arrow, Way.drifts); sleep(wait); touch(small, Way.drifts); taps++
            sleep(1800)
            if (!has(tag("now-close"))) { lost += "the small player, $wait ms after the big one was closed"; say("finger: the small player didn't answer $wait ms after the big one was closed") } else { tap(tag("now-close")); sleep(1500) }
        }
        tap(By.desc("Back")); sleep(1500)
        val search = find(tag("music-search")).visibleBounds
        for (wait in listOf(900L, 600, 400).filter { it >= 5 * picture }) {
            tap(By.desc("Music settings")); sleep(1800)
            phone.pressBack(); sleep(wait); touch(search, Way.drifts); taps++
            if (!has(tag("music-field"), 4)) { lost += "the search bar, $wait ms after the settings were closed"; say("finger: the search bar didn't answer $wait ms after the settings were closed") } else { tap(By.desc("Back")); sleep(1500) }
        }
        // A menu that fades away has no use for touches any more.
        songs()
        for (wait in listOf(300L, 200, 120).filter { it >= 2 * picture }) {
            tap(By.desc("More about Night Train")); find(By.text("Add to queue")); sleep(900)
            // While the menu is open, Android doesn't say where things under it are. It's still where it was.
            phone.pressBack(); sleep(wait); touch(small, Way.drifts); taps++
            if (!has(tag("now-close"), 5)) { lost += "the small player, $wait ms after a menu was closed"; say("finger: the small player didn't answer $wait ms after a menu was closed") } else { sleep(800); tap(tag("now-close")); sleep(1500) }
        }
        done("too early")
    }

    /** Songs are swiped away faster than they fly off. Each swipe is one song. */
    @Test fun manySwipes() {
        start("samples loop")
        songs()
        tap(tag("tune-Harbour"))
        find(tag("mini-player")); sleep(2000)
        fun song() = phone.findObject(tag("mini-player"))?.contentDescription
        fun flick(place: Rect) {
            val down = SystemClock.uptimeMillis(); val y = place.exactCenterY(); val far = width * 0.4f; val from = width * 0.68f
            send(MotionEvent.ACTION_DOWN, down, down, from, y, 0.5f, 0.1f)
            for (n in 1..5) { sleep(16); send(MotionEvent.ACTION_MOVE, down, SystemClock.uptimeMillis(), from - far * n / 5, y, 0.5f, 0.1f) }
            send(MotionEvent.ACTION_UP, down, SystemClock.uptimeMillis(), from - far, y, 0.5f, 0.1f)
        }
        val small = find(tag("mini-player")).visibleBounds
        val order = arrayListOf(song())
        repeat(2) { flick(small); sleep(2500); order += song() }
        say("finger: one after the other: ${order.joinToString()}")
        assertTrue("each swipe should bring another song: $order", order.toSet().size == 3)
        tap(tag("tune-Harbour")); sleep(2500)
        flick(small); sleep(70); flick(small); taps++; sleep(2500)
        if (song() != order[2]) lost += "one of two quick swipes on the small player: ${song()}"
        tap(tag("tune-Harbour")); sleep(2000)
        tap(tag("mini-player")); find(tag("now-close")); sleep(1500)
        val cover = Rect(0, (height * 0.25f).toInt(), width, (height * 0.35f).toInt())
        flick(cover); sleep(70); flick(cover); taps++; sleep(2500)
        tap(tag("now-close")); find(tag("mini-player")); sleep(800)
        if (song() != order[2]) lost += "one of two quick swipes on the cover: ${song()}"
        done("quick swipes")
    }

    /** The app was taken away by the system and comes back while its music goes on. */
    @Test fun afterRestart() {
        start()
        songs()
        tap(tag("tune-Harbour")); find(tag("mini-player")); sleep(1500)
        repeat(3) {
            phone.pressHome(); sleep(800)
            open()
            find(tag("mini-player"))
            answers("the small player after a new start", tag("mini-player"), Way.drifts) { has(tag("now-close")) }
            sleep(900)
            answers("the arrow down after a new start", tag("now-close"), Way.sideways) { has(tag("mini-player")) }
            sleep(900)
            answers("the tab Files after a new start", By.desc("Files"), Way.jitters) { has(By.desc("Songs")) }
            answers("the tab Music after a new start", By.desc("Music"), Way.edge) { has(By.desc("Music settings")) || has(tag("tune-Harbour")) }
        }
        done("after a new start")
    }
}

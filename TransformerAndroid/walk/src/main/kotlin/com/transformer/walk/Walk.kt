package com.transformer.walk

import android.content.Intent
import android.graphics.Point
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock.sleep
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File
import java.util.regex.Pattern
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith

const val APP = "com.transformer.anyformat"

/** What a person does with the app. Pictures of the screens land in /data/local/tmp/walk. */
@RunWith(AndroidJUnit4::class)
abstract class Walk {
    protected val phone: UiDevice = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    protected val width get() = phone.displayWidth
    protected val height get() = phone.displayHeight
    /** One command, without a shell around it: quotes would arrive as they are. */
    protected fun shell(command: String): String = phone.executeShellCommand(command)

    /** Shows what was on the screen when something went wrong. */
    @get:Rule val watcher = object : TestWatcher() {
        override fun failed(e: Throwable, description: Description) { snap("failed-${description.methodName}"); tell("without what was wanted, in ${description.methodName}") }
    }
    @Before fun awake() { patient(); phone.wakeUp(); shell("wm dismiss-keyguard") }
    /** Before it looks for something, UiAutomator waits until nothing on the screen moves. Lyrics always move, and the buttons beside them are only there for five seconds. */
    protected fun patient(yes: Boolean = true) { androidx.test.uiautomator.Configurator.getInstance().waitForIdleTimeout = if (yes) 10_000 else 300 }
    @After fun end() { phone.setOrientationNatural(); phone.unfreezeRotation(); shell("settings put system font_scale 1.0") }

    /** Starts the app as if it had just been installed. */
    protected fun start(wishes: String = "samples", tab: String? = null) {
        shell("am force-stop $APP")
        shell("pm clear $APP")
        shell("rm -rf /sdcard/Download/Transformer")
        // A moment later the system takes the files of an emptied app away from it, also new ones with the same names.
        for (n in 1..30) { sleep(1000); if (n >= 3 && "files" !in shell("ls /sdcard/Android/data/$APP")) break }
        for (permission in listOf("POST_NOTIFICATIONS", "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "READ_MEDIA_AUDIO")) shell("pm grant $APP android.permission.$permission")
        shell("setprop debug.transformer.start ${wishes.replace(' ', ',')}")
        open()
        // Or it only forgets whose they are, and then the app can't see them any more. The app makes them again whenever it starts. Emptying it again would only bring the system back.
        if ("samples" in wishes) for (n in 1..6) {
            if (samplesStay()) break
            say("the system took the samples away, once more")
            shell("am force-stop $APP"); shell("rm -rf /sdcard/Download/Transformer"); sleep(1500); open()
        }
        tab?.let { tap(By.desc(it)) }
    }
    /** The system writes new files down when it has time, and only then it may take them away: that's worth waiting for, but not forever. */
    private fun samplesStay(): Boolean {
        var fine = 0
        repeat(12) { sleep(1500); when (samplesAreThere()) { false -> return false; true -> if (++fine == 2) return true; null -> fine = 0 } }
        return areMade()
    }
    private val samples = listOf("Budget.csv", "Holiday.zip", "Notes.txt", "Photo.jpg", "Report.docx", "Harbour.wav", "Morning Light.wav", "Night Train.wav")
    private fun areMade(): Boolean { val files = shell("ls -R /sdcard/Download/Transformer"); return samples.all { it in files } }
    /** Nothing when the app hasn't made or the system hasn't written down all of them yet. */
    private fun samplesAreThere(): Boolean? {
        if (!areMade()) return null
        if (android.os.Build.VERSION.SDK_INT < 30) return true
        val rows = shell("content query --uri content://media/external/file --projection _data:owner_package_name").lines().filter { "Download/Transformer/" in it }
        // Files it hasn't written down yet belong to whoever made them. Only those that are somebody else's are lost.
        val areTheirs = samples.any { name -> rows.any { "/$name," in it && APP !in it.substringAfter("owner_package_name=") } }
        if (!areTheirs) return if (samples.all { name -> rows.any { "/$name," in it } }) true else null
        return false.also { say("whose the samples are: " + rows.joinToString(" | ") { row -> row.substringAfter("Transformer/") }.take(900)) }
    }
    protected fun open() {
        // The test before may have left the notifications open.
        shell("cmd statusbar collapse")
        val context = InstrumentationRegistry.getInstrumentation().context
        context.startActivity(context.packageManager.getLaunchIntentForPackage(APP)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        assertTrue("the app opens", phone.wait(Until.hasObject(By.pkg(APP).desc("Music")), 60_000))
    }
    protected fun link(address: String) { shell("am start -W -a android.intent.action.VIEW -d $address $APP") }

    protected fun tag(name: String): BySelector = By.res(name)
    protected fun tags(start: String): BySelector = By.res(Pattern.compile(Pattern.quote(start) + ".*"))
    protected fun find(what: BySelector, seconds: Int = 20): UiObject2 {
        val found = phone.wait(Until.findObject(what), seconds * 1000L)
        assertNotNull("there should be $what", found)
        return found!!
    }
    /** Something in the big player. While the words are sung its buttons go away, also in the moment between looking and touching, and a touch down there brings them back. */
    protected fun awake(what: BySelector, seconds: Int = 20): UiObject2 {
        val end = android.os.SystemClock.uptimeMillis() + seconds * 1000L
        while (android.os.SystemClock.uptimeMillis() < end) {
            phone.findObject(what)?.let { return it }
            runCatching { phone.findObject(tag("now-wake"))?.visibleCenter?.let { phone.click(it.x, it.y) } }
            // Taken at once: on a slow phone they may be asleep again by the time it's looked for a second time.
            phone.wait(Until.findObject(what), 1500)?.let { return it }
        }
        if (!has(what)) say("the buttons didn't come back. Touches: ${touches().takeLast(12).joinToString("; ")}")
        return find(what, 1)
    }
    /** What the app says became of the touches since the last [forget]. "tap": a button got it. */
    protected fun touches(): List<String> = shell("logcat -d -v raw -s TransformerTouch:I").lines().filter { it.isNotBlank() && !it.startsWith("---") }.let { all -> all.drop(all.lastIndexOf(FROM_HERE) + 1) }
    /** Nothing is wiped: what this robot has said so far stands in there too. */
    protected fun forget() { android.util.Log.i("TransformerTouch", FROM_HERE); sleep(60) }
    protected fun has(what: BySelector, seconds: Int = 0): Boolean = if (seconds == 0) phone.hasObject(what) else phone.wait(Until.hasObject(what), seconds * 1000L)
    protected fun goes(what: BySelector, seconds: Int = 10) = assertTrue("$what should be gone", phone.wait(Until.gone(what), seconds * 1000L))
    protected fun tap(what: BySelector, seconds: Int = 20) {
        // It may be drawn anew in the very moment it's touched.
        for (attempt in 1..6) try { return find(what, seconds).click() } catch (e: androidx.test.uiautomator.StaleObjectException) { if (attempt == 6) throw e; sleep(attempt * 120L) }
    }
    /** The same for something that may be asleep, see [awake]. */
    protected fun tapAwake(what: BySelector) {
        for (attempt in 1..6) try { return awake(what).click() } catch (e: androidx.test.uiautomator.StaleObjectException) { if (attempt == 6) throw e; sleep(attempt * 120L) }
    }
    /** Scrolls down until it's there. */
    protected fun seek(what: BySelector, most: Int = 8): UiObject2 {
        repeat(most) { phone.findObject(what)?.let { if (it.visibleBounds.centerY() < height * 0.78) return it }; swipe(0.5, 0.7, 0.5, 0.4); sleep(500) }
        return find(what, 3)
    }
    protected fun hold(what: BySelector) { val at = find(what).visibleCenter; press(at.x, at.y, 900) }
    protected fun press(x: Int, y: Int, milliseconds: Int) { phone.swipe(arrayOf(Point(x, y), Point(x, y)), milliseconds / 5) }
    /** Two taps, as close to each other as a finger makes them, however slow this computer is. */
    protected fun tapTwice(x: Int, y: Int) {
        val begin = android.os.SystemClock.uptimeMillis() - 200
        fun touch(what: Int, down: Long, at: Long) {
            val event = android.view.MotionEvent.obtain(begin + down, begin + at, what, x.toFloat(), y.toFloat(), 0).apply { source = android.view.InputDevice.SOURCE_TOUCHSCREEN }
            InstrumentationRegistry.getInstrumentation().uiAutomation.injectInputEvent(event, true); event.recycle()
        }
        touch(android.view.MotionEvent.ACTION_DOWN, 0, 0); touch(android.view.MotionEvent.ACTION_UP, 0, 40)
        touch(android.view.MotionEvent.ACTION_DOWN, 160, 160); touch(android.view.MotionEvent.ACTION_UP, 160, 200)
    }
    /** From here to there, in parts of the screen. */
    protected fun swipe(x: Double, y: Double, toX: Double, toY: Double, steps: Int = 24) { phone.swipe((width * x).toInt(), (height * y).toInt(), (width * toX).toInt(), (height * toY).toInt(), steps) }
    protected fun scroll(down: Boolean = true) = swipe(0.5, if (down) 0.72 else 0.35, 0.5, if (down) 0.3 else 0.75)
    protected fun type(into: BySelector, text: String) { tap(into); sleep(400); find(into).text = text }

    protected fun snap(name: String) {
        shell("mkdir -p /data/local/tmp/walk")
        shell("screencap -p /data/local/tmp/walk/$name.png")
    }
    protected fun say(text: String) { android.util.Log.i("WALK", text); println("CHECKED $text") }
    protected fun tell(what: String) {
        // Otherwise it waits ten seconds before every single word while music plays: a quarter of an hour for one screen.
        patient(false)
        val names = phone.findObjects(By.pkg(APP)).mapNotNull { one -> runCatching { listOfNotNull(one.resourceName, one.contentDescription, one.text).filter { it.isNotEmpty() }.joinToString("/").takeIf { it.isNotEmpty() } }.getOrNull() }
        say("screen $what: " + names.distinct().joinToString(" | ").take(3000))
    }

    /** Nothing at the bottom of the screen lies on top of something else, or outside of it. */
    protected fun checkApart(vararg names: BySelector) {
        val frames = names.map { it to find(it, 10).visibleBounds }
        for ((n, one) in frames.withIndex()) {
            assertTrue("${one.first} is on the screen", Rect(0, 0, width, height).contains(one.second) && one.second.width() > 8 && one.second.height() > 8)
            for (two in frames.drop(n + 1)) assertFalse("${one.first} and ${two.first} lie on top of each other: ${one.second} ${two.second}", Rect(one.second).apply { inset(2, 2) }.intersect(two.second))
        }
    }
    /** The last line of a long list has to come out above the small player, not under it. */
    protected fun checkEnd(what: String, last: BySelector, bar: BySelector = tag("mini-player")) {
        repeat(6) { scroll() }
        sleep(1000)
        val end = find(last, 5).visibleBounds
        val top = find(bar, 5).visibleBounds.top
        assertTrue("the end of $what is covered: $end, bar at $top", end.bottom <= top + 2)
    }
    /** How evenly the pictures came since the last time. An emulator draws without a graphics chip, so this says little about a real phone. */
    protected fun frames(what: String) {
        val told = shell("dumpsys gfxinfo $APP")
        fun number(name: String) = Regex("$name: ([0-9.]+)").find(told)?.groupValues?.get(1)
        say("frames $what: ${number("Total frames rendered")} drawn, ${number("Janky frames")} late, middle ${number("50th percentile")} ms, 95th ${number("95th percentile")} ms")
        shell("dumpsys gfxinfo $APP reset")
    }
}

private const val FROM_HERE = "from here"

package com.transformer.walk

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock.sleep
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import java.util.regex.Pattern
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The widgets on the phone's real home screen: whether something in them moves can't be seen anywhere else. */
class WidgetWalk : Walk() {
    private fun look(place: Rect): List<Int> {
        val whole = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return emptyList()
        val screen = whole.copy(Bitmap.Config.ARGB_8888, false)
        return buildList { for (y in place.top until place.bottom step 4) for (x in place.left until place.right step 4) if (x in 0 until screen.width && y in 0 until screen.height) add(Color.green(screen.getPixel(x, y))) }
    }
    /** How much is different on average, from 0 to 255, from each look to the next. */
    private fun changes(place: Rect, looks: Int = 7): List<Double> {
        val all = (0 until looks).map { look(place).also { sleep(170) } }
        return all.zipWithNext().map { (a, b) -> if (a.size != b.size || a.isEmpty()) -1.0 else a.indices.sumOf { abs(a[it] - b[it]) } / a.size.toDouble() }
    }
    private val play = By.pkg(APP).desc(Pattern.compile("Play|Pause"))
    /** New ones may land on the page beside the first. */
    private fun onTheHomeScreen(): UiObject2 {
        phone.pressHome(); sleep(1500)
        for (n in 0..3) { if (has(play, 4)) return find(play); snap("page-$n"); swipe(0.85, 0.35, 0.15, 0.35); sleep(1200) }
        // Or on one before it.
        for (n in 4..8) { if (has(play, 2)) return find(play); snap("page-$n"); swipe(0.15, 0.35, 0.85, 0.35); sleep(1200) }
        say("the widgets in use: " + shell("dumpsys appwidget").substringAfter("Widgets:").lines().filter { "provider=" in it || "host" in it || "options" in it || "views" in it }.joinToString(" | ") { it.trim() }.take(1500))
        return find(play, 3)
    }

    @Test fun theRecordTurns() {
        start("samples loop")
        find(tag("music-search")); tap(By.desc("Library"))
        for (attempt in 1..3) { seek(tag("library-On this phone")).click(); if (has(tag("tune-Harbour"), 12)) break }
        tap(tag("tune-Harbour")); find(tag("mini-player")); sleep(1500)
        tap(By.desc("Music"))
        tap(By.desc("Music settings"))
        find(tag("offline-mode"))
        seek(tag("widgets"), 14).click()
        seek(By.desc("Add Record player"))
        sleep(600); snap("90-widgets-page")
        tap(By.desc("Add Record player"))
        // Older ones have the same words above it.
        val yes = By.clickable(true).text(Pattern.compile("(?i)add( to home screen| automatically)?"))
        assumeTrue("this home screen takes no widgets from apps", has(yes, 15))
        sleep(1500); snap("91-may-it")
        patient(false)
        tap(yes); sleep(2500)
        val toggle = onTheHomeScreen()
        var room = toggle
        while (room.parent?.applicationPackage == APP) room = room.parent
        val frame = room.visibleBounds
        sleep(2500); snap("92-record-player")
        // The label in the middle of the record. What the record lies on doesn't turn, so it says where that is.
        // The home screen may just be drawing it anew.
        val plate = checkNotNull((1..5).firstNotNullOfOrNull { runCatching { phone.findObject(By.res(APP, "plate"))?.visibleBounds }.getOrNull() ?: run { sleep(600); null } }) { "there's a record" }
        val x = plate.centerX(); val y = plate.centerY()
        val reach = minOf(plate.width(), plate.height()) / 9
        val label = Rect(x - reach, y - reach, x + reach, y + reach)
        say("the widget is ${frame.width()} × ${frame.height()} at ${frame.left}, ${frame.top}, its record ${plate.width()} × ${plate.height()} at ${plate.left}, ${plate.top}")
        // In a widget that is nearly square the words are below it, and take a good quarter.
        assertTrue("the record is as large as it can be", plate.height() > frame.height() * 0.6)
        assertTrue("it plays", has(By.pkg(APP).desc("Pause"), 10))
        val turning = changes(label)
        say("while it plays the label changes by ${turning.joinToString { "%.1f".format(it) }}")
        for (n in 1..3) { snap("93-turning-$n"); sleep(120) }
        // Ten seconds later, after the line has gone on, it still turns.
        sleep(10_000)
        val later = changes(label); say("ten seconds later by ${later.joinToString { "%.1f".format(it) }}")
        tap(By.pkg(APP).desc("Pause")); assertTrue("it stops", has(By.pkg(APP).desc("Play"), 15))
        sleep(3000); snap("94-paused")
        val still = changes(label, 4); say("when it's paused by ${still.joinToString { "%.1f".format(it) }}")
        tap(By.pkg(APP).desc("Play")); assertTrue("it goes on", has(By.pkg(APP).desc("Pause"), 15)); sleep(1500)
        tap(By.pkg(APP).desc("Next song"))
        for (n in 1..6) snap("95-next-$n")
        sleep(1500); snap("96-the-next-song")
        assertTrue("the record turns while it plays: $turning", turning.count { it > 2 } >= 4)
        assertTrue("it goes on turning: $later", later.count { it > 2 } >= 4)
        assertTrue("it lies still when it's paused: $still", still.all { it in 0.0..0.5 })
        assertTrue("it turns again", changes(label).count { it > 2 } >= 4)
    }
}

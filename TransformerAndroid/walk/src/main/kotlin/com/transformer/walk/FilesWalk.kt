package com.transformer.walk

import android.os.SystemClock.sleep
import androidx.test.uiautomator.By
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilesWalk : Walk() {
    @Test fun openingConvertingAndUnpacking() {
        start("empty", "Files")
        find(By.text("Choose files"))
        snap("1-empty")

        start(tab = "Files")
        tap(By.desc("Report.docx"))
        find(By.desc("Convert"))
        sleep(4000)
        snap("3-document")
        tap(By.desc("Convert"))
        find(By.desc("pdf"))
        sleep(1000)
        snap("4-convert")
        tap(By.desc("pdf"))
        find(By.text("Report.pdf"), 90)
        snap("5-done")
        checkApart(By.desc("Dismiss"), By.desc("Music"), By.desc("Files"))
        tap(By.text("Open"))
        sleep(4000)
        snap("6-pdf")
        phone.pressBack(); sleep(800); if (!has(By.desc("Holiday.zip"))) phone.pressBack()
        tap(By.desc("Holiday.zip"))
        find(By.desc("Extract"))
        snap("7-archive")
        tap(By.desc("Extract"))
        sleep(3000)
        snap("8-extracted")
        phone.pressBack(); sleep(800); if (!has(By.desc("Photo.jpg"))) phone.pressBack()
        // It can lie under the small bar that says what was done.
        seek(By.desc("Photo.jpg")).click()
        sleep(1500)
        snap("9-photo")
        tap(By.desc("Convert"))
        find(By.desc("png"))
        snap("9-photo-formats")
        tap(By.desc("png"))
        find(By.text("Photo.png"), 60)
        phone.pressBack()

        // Picking several files: their buttons get the bottom of the screen for themselves.
        find(By.desc("Dismiss"))
        tap(By.desc("More"))
        tap(By.text("Select"))
        find(By.desc("Move"))
        sleep(800)
        snap("9b-select")
        assertFalse("nothing covers the buttons", has(By.desc("Dismiss")))
        checkApart(By.desc("Convert"), By.desc("Move"), By.desc("Share"), By.desc("Delete"))
        phone.pressBack()
        assertTrue("back ends the choosing, and the result is there again", has(By.desc("Dismiss"), 10))
    }

    @Test fun lookingInsideAZipAndMoving() {
        start(tab = "Files")
        tap(By.desc("Holiday.zip"))
        tap(By.desc("Holiday/itinerary.txt"))
        find(By.textContains("Day 1"))
        snap("10-inside-zip")
        phone.pressBack(); sleep(600); phone.pressBack()
        hold(By.desc("Notes.txt"))
        find(By.text("Move…"))
        snap("11-menu")
        tap(By.text("Move…"))
        find(By.desc("to Projects"))
        sleep(600)
        snap("12-move")
        tap(By.desc("to Projects"))
        goes(By.desc("Notes.txt"))
        tap(By.desc("Projects"))
        find(By.desc("Notes.txt"))
    }

    /** The engines inside the app, without its screens. What needs the internet may be turned away here. */
    @Test fun enginesOnThePhone() {
        start("check")
        val end = System.currentTimeMillis() + 420_000
        while (System.currentTimeMillis() < end && "check done" !in shell("logcat -d -s WALK:I")) sleep(3000)
        val told = shell("logcat -d -s WALK:I").lines().filter { " — " in it }
        val offline = listOf("reads sound", "makes ", "knows 7", "packs", "runs JavaScript", "feels the beat")
        val bad = told.filter { "— NOT" in it && offline.any { name -> name in it } }
        assertTrue("engines that don't work: $bad", bad.isEmpty())
        assertTrue("all of them were tried: ${told.size}", told.size >= 10)
    }

    /** From other apps: shared, opened, and what the system's Files app sees. */
    @Test fun filesFromOutside() {
        start("samples")
        link("transformer:https://example.com/film.mp4")
        find(tag("link"))
        sleep(1500)
        snap("20-link")
        phone.pressBack()
    }
}

package com.transformer.anyformat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import com.transformer.anyformat.core.Archive
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Samples
import com.transformer.anyformat.ui.Everywhere
import com.transformer.anyformat.ui.HexPreview
import com.transformer.anyformat.ui.Library
import com.transformer.anyformat.ui.MediaPreview
import com.transformer.anyformat.ui.Scrubber
import com.transformer.anyformat.ui.TransformerTheme
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

class FilesScreensTest : FilesWalk() {
    @Test fun anEmptyFolder() {
        show()
        for (name in listOf("Choose files", "Choose photos", "empty-link", "Add files", "More")) find(name)
        shoot("empty")
    }
    @Test @Config(fontScale = 1.5f) fun emptyInLargeLetters() { show(); shoot("empty-big") }

    @Test fun theList() {
        fill()
        show()
        for (name in listOf("Projects", "Holiday.zip", "Beach.jpg", "Contract.pdf")) find(name)
        settle(60)
        shoot("list")
        tap("Add files"); shoot("list-add"); find("From Photos"); back(); settle()
        tap("More"); shoot("list-more"); tap("Select")
        tap("Beach.jpg"); tap("Holiday.zip")
        find("2 selected")
        for (name in listOf("Convert", "Move", "Share", "Delete")) find(name)
        shoot("list-select")
        back(); settle()
        assertFalse(has("Select all"))
        assertFalse(Library.isSelecting)
        reach("Notes.txt"); hold("Notes.txt"); shoot("list-menu"); tap("Move…"); find("to Projects"); shoot("move")
        tap("to Projects")
        wait("it's gone") { File(home, "Projects/Notes.txt").isFile && !has("Notes.txt") }
        reach("Projects", up = true); tap("Projects"); find("Notes.txt"); shoot("folder")
        back(); settle()
        reach("Search", up = true); find("Search").performTextInput("plan"); settle(80)
        find("Plan.txt"); shoot("search")
    }
    @Test @Config(fontScale = 1.5f) fun theListInLargeLetters() { fill(); show(); settle(60); shoot("list-big"); tap("More"); tap("Select"); tap("Beach.jpg"); shoot("list-select-big") }
    @Test @Config(qualifiers = "w915dp-h412dp-land-420dpi") fun theListLyingDown() { fill(); show(); settle(60); shoot("list-land"); tap("More"); tap("Select"); tap("Beach.jpg"); shoot("list-select-land") }
    @Test @Config(qualifiers = "w915dp-h412dp-land-420dpi") fun emptyLyingDown() { show(); shoot("empty-land") }

    @Test fun swipesAndQuestions() {
        fill()
        show()
        find("Holiday.zip").performTouchInput { down(center); repeat(12) { moveBy(Offset(-30f, 0f)) }; advanceEventTime(300); up() }
        settle(); shoot("swipe"); tap("Delete"); find("It stays in Recently deleted for 30 days."); shoot("delete"); tap("Cancel")
        assertTrue(File(home, "Holiday.zip").exists())
        find("Holiday.zip").performTouchInput { down(centerLeft + Offset(20f, 0f)); repeat(14) { moveBy(Offset(60f, 0f)) }; advanceEventTime(300); up() }
        wait("it's unpacked") { home.walk().any { it.name == "itinerary.txt" } }
        settle(); shoot("extracted")
    }

    // MARK: Looking into files

    private fun open(name: String, picture: String, seconds: Int = 3) { Library.path = listOf(File(home, name)); settle(seconds * 25); shoot(picture); back(); settle(20); assertTrue("back leads out of $name", Library.path.isEmpty()) }
    @Test fun lookingIntoFiles() {
        fill()
        put("Table.csv", ("Name;City;Amount;Remark\n" + (1..200).joinToString("\n") { "Person $it;City ${it % 7};${it * 13};A remark that is quite long, number $it" }).encodeToByteArray())
        show()
        open("Beach.jpg", "see-picture"); open("Contract.pdf", "see-pdf", 5); open("Budget.xlsx", "see-sheet", 4); open("Table.csv", "see-table"); open("Notes.txt", "see-text")
        open("Harbour.wav", "see-sound", 4); open("Inter.ttf", "see-font"); open("Unknown.xyz", "see-bytes"); open("Report.docx", "see-document", 4)
        File(home, "cube.obj").writeBytes(File(System.getProperty("fixtures"), "cube.obj").readBytes()); Library.changed(); settle()
        open("cube.obj", "see-model")
    }
    @Test fun lookingInsideAZip() {
        fill(); show()
        tap("Holiday.zip"); find("Extract"); find("Holiday/itinerary.txt"); shoot("zip")
        tap("Holiday/itinerary.txt"); find("Day 1: the sea"); find("Done"); shoot("zip-inside")
        back(); settle(); back(); settle()
        find("Beach.jpg")
        tap("Holiday.zip"); tap("Extract")
        wait("it's unpacked") { File(home, "Holiday").walk().any { it.name == "itinerary.txt" } }
    }
    @Test @Config(fontScale = 1.5f) fun lookingInLargeLetters() {
        fill(); show()
        open("Notes.txt", "see-text-big"); open("Holiday.zip", "zip-big"); open("Harbour.wav", "see-sound-big", 4); open("Budget.xlsx", "see-sheet-big", 4)
    }
    @Test @Config(qualifiers = "w915dp-h412dp-land-420dpi") fun lookingLyingDown() {
        fill(); show()
        open("Beach.jpg", "see-picture-land"); open("Harbour.wav", "see-sound-land", 4); open("Holiday.zip", "zip-land"); open("Contract.pdf", "see-pdf-land", 5)
    }
    @Test fun converting() {
        fill(); show()
        tap("Beach.jpg"); tap("Convert"); find("png"); settle(); shoot("convert"); tap("png")
        wait("a png") { File(home, "Beach.png").length() > 0 }
        find("Beach.png"); shoot("converted")
    }
    @Test @Config(fontScale = 1.5f) fun convertingSeveral() {
        fill(); show()
        Library.converting = listOf(File(home, "Beach.jpg"), File(home, "Forest.jpg")); settle(60)
        find("Combine into one PDF"); shoot("convert-big")
    }

    // MARK: Links

    private fun answer(mode: String) = when (mode) {
        "one" -> """{"token":"1","url":"https://example.com/v","site":"example.com","title":"A walk along the harbour in the evening","mode":"one","detail":"Some Channel · 12:04","thumbnail":"https://example.com/a.jpg","choices":[
            {"id":"q1080","label":"1080p","kind":"video","detail":"MP4 · H.264","size":214000000,"recommended":true},{"id":"q2160","label":"2160p","kind":"video","detail":"MP4 · AV1","size":914000000},{"id":"q180","label":"180p","kind":"video","detail":"MP4","size":9000000},{"id":"audio","label":"Only the sound","kind":"audio","detail":"M4A","size":11000000}]}"""
        "many" -> """{"token":"2","url":"https://example.com/album","site":"example.com","title":"Summer","mode":"many","everything":"all","choices":[${(1..24).joinToString(",") { """{"id":"p$it","label":"Picture $it","kind":"${if (it % 5 == 0) "video" else "picture"}"${if (it % 7 == 0) "" else ""","thumbnail":"https://example.com/$it.jpg""""}}""" }}]}"""
        else -> """{"token":"3","url":"https://example.com/someone","site":"example.com","title":"someone","who":"someone","mode":"profile","signIn":true,"choices":[
            {"id":"avatar","label":"Profile picture","kind":"profile","single":true},{"id":"posts","label":"Posts","kind":"profile","url":"https://example.com/someone/posts"},{"id":"reels","label":"Reels","kind":"profile"},{"id":"stories","label":"Stories","kind":"profile"}]}"""
    }
    @Test fun links() {
        var wanted = ""
        Downloader.stub = { name, about -> val text = about.toString(); if (name == "fetch") { wanted = text; """{"files":[],"saved":0}""" } else if ("bad" in text) """{"error":"This page needs you to sign in.","browser":true}""" else answer(if ("album" in text) "many" else if ("someone" in text) "profile" else "one") }
        show()
        tap("empty-link"); find("link"); shoot("link")
        for ((address, picture, name) in listOf(Triple("https://example.com/v", "link-one", "choice-q180"), Triple("https://example.com/album", "link-many", "Download 0"), Triple("https://bad.example.com", "link-problem", "Open in the browser"), Triple("https://example.com/someone", "link-profile", "choice-avatar"))) {
            Library.linking = null; settle(); Library.linking = address
            if (picture == "link-many") { find("24 found"); settle(); tap("Picture 1"); tap("Picture 5"); find("Download 2") } else find(name)
            settle(40); shoot(picture)
        }
        tap("choice-posts"); find("download-part"); shoot("link-part")
        tap("Newest 100"); tap("download-part")
        wait("it's asked for") { wanted.isNotEmpty() }
        assertTrue(wanted, "\"count\":100" in wanted && "\"onlyNew\":true" in wanted && "posts" in wanted)
        assertTrue(Library.linking == null)
    }
    @Test @Config(fontScale = 1.5f) fun linksInLargeLetters() {
                Downloader.stub = { _, about -> answer(if ("someone" in about.toString()) "profile" else "one") }
        show()
        Library.linking = "https://example.com/v"; find("choice-q180"); settle(40); shoot("link-one-big")
        Library.linking = null; settle(); Library.linking = "https://example.com/someone"; find("choice-posts"); settle(); tap("choice-posts"); find("download-part"); shoot("link-part-big")
        tap("Back"); tap("Open the browser"); find("Address or search".takeIf(::has) ?: "Close the browser"); shoot("browser")
    }

    @Test fun locksAndSwiping() {
        fill()
        done { withContext(Dispatchers.IO) { Archive.create(File(home, "Secret.7z"), listOf(File(home, "Beach.jpg")), "7z", "key") {} } }
        File(System.getProperty("fixtures"), "locked.rar").copyTo(File(home, "Locked.rar"))
        show()
        open("Secret.7z", "zip-locked"); open("Locked.rar", "rar-locked")
        Library.path = listOf(File(home, "Beach.jpg")); settle(60)
        rule.onAllNodes(isRoot())[0].performTouchInput { down(center); up() }; settle(20)
        shoot("see-picture-bare"); assertTrue(Library.isSelecting)
        rule.onAllNodes(isRoot())[0].performTouchInput { down(center); repeat(10) { moveBy(Offset(-width * 0.07f, 0f)) }; up() }; settle(40)
        shoot("see-picture-next")
        back(); settle(20); if (Library.path.isNotEmpty()) { back(); settle(20) }
        assertFalse(Library.isSelecting)
    }
    /** A folder has a size, but nobody can read its bytes. Files of other apps can be like that. */
    @Test fun bytesThatCantBeRead() {
        val closed = File(home, "Closed").apply { mkdirs() }
        assertTrue(closed.length() > 0)
        rule.mainClock.autoAdvance = false
        rule.setContent { TransformerTheme { HexPreview(closed, PaddingValues(0.dp)) } }
        find("This file couldn't be read.")
    }

    /** The handle at the edge of a long text lets every finger through, until it can be seen. */
    @Test fun theHandleIsNotInTheWay() {
        var taps = 0; var jumps = 0
        var moves by mutableStateOf(false)
        rule.mainClock.autoAdvance = false
        rule.setContent { TransformerTheme { Box(Modifier.fillMaxSize().testTag("all")) {
            Box(Modifier.fillMaxSize().clickable { taps++ })
            Scrubber({ 0.5f }, { moves }, PaddingValues(0.dp)) { jumps++ }
        } } }
        settle(5)
        fun drag() { rule.onNodeWithTag("all").performTouchInput { down(Offset(width - 30f, height / 2f)); up() }; settle(5); rule.onNodeWithTag("all").performTouchInput { down(Offset(width - 30f, height / 2f)); moveBy(Offset(0f, 90f)); up() }; settle(5) }
        drag()
        assertTrue("what's below gets the tap: $taps", taps > 0 && jumps == 0)
        moves = true; settle(10)
        taps = 0; drag()
        assertTrue("now it's the handle: $taps, $jumps", taps == 0 && jumps > 0)
        moves = false; settle(60)
        jumps = 0; drag()
        assertTrue("and it's gone again: $taps, $jumps", taps > 0 && jumps == 0)
    }

    /** After one picture is deleted there's the next one, and after the last one there's the folder. */
    @Test fun deletingWhileLooking() {
        put("Beach.jpg", picture(1)); put("Forest.jpg", picture(4, 1000, 1500)); put("Lake.jpg", picture(5))
        show()
        Library.path = listOf(File(home, "Forest.jpg")); settle(60)
        fun delete() { tap("More"); reachInMenu("Delete"); tap("Delete"); settle(); tap("Delete"); settle(60) }
        for ((gone, next) in listOf("Forest.jpg" to "Lake.jpg", "Lake.jpg" to "Beach.jpg")) {
            find(gone); delete()
            assertFalse(File(home, gone).exists())
            assertTrue("it's still open after $gone", Library.path.isNotEmpty())
            find(next); shoot("see-picture-after-$gone")
        }
        delete()
        assertTrue("nothing is left to look at", Library.path.isEmpty())
    }
    @Test @Config(qualifiers = "w1280dp-h800dp-land-240dpi") fun onATablet() {
        fill()
        show(); settle(40); shoot("tablet")
        Everywhere.places = listOf(Everywhere.Place("This phone", File("/storage/emulated/0"), false), Everywhere.Place("USB stick", File("/storage/1234"), true)); settle(); reach("This phone"); find("USB stick"); shoot("tablet-places")
        open("Notes.txt", "tablet-text"); open("Holiday.zip", "tablet-zip")
        Library.linking = ""; settle(); shoot("tablet-link")
        Everywhere.places = emptyList()
    }

    /** No computer plays films for Android, but the buttons over them can be seen: here a sound poses as one. */
    @Test fun film() = filming("film")
    @Test @Config(qualifiers = "w915dp-h412dp-land-420dpi") fun filmLyingDown() = filming("film-land")
    private fun filming(name: String) {
        val file = put("Film.wav", Samples.song(20, 262.0))
        put("Film.srt", "1\n00:00:00,000 --> 00:00:30,000\nHello there, and welcome\n".encodeToByteArray())
        rule.mainClock.autoAdvance = false
        rule.setContent { TransformerTheme { MediaPreview(file, true, Paths.fresh(), false, {}, {}, PaddingValues(top = 60.dp, bottom = 20.dp), null, { null }) { throw AssertionError(it) } } }
        settle(60); shoot("see-$name")
        rule.onAllNodes(isRoot())[0].performTouchInput { down(center); up() }; settle(12); shoot("see-$name-tapped")
    }
}

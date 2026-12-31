package com.transformer.anyformat

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.performTouchInput
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.Trash
import com.transformer.anyformat.ui.Library
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

/** The screens for single files, from the menus that lead to them. */
class FileToolsScreensTest : FilesWalk() {
    // MARK: Recently deleted

    @Test fun deletedAndBack() {
        fill(); show()
        for (name in listOf("Beach.jpg", "Projects", "Contract.pdf")) { reach(name, up = name == "Projects"); hold(name); reachInMenu("Delete"); tap("Delete"); find("It stays in Recently deleted for 30 days."); tap("Delete"); wait("$name is gone") { !File(home, name).exists() } }
        reach("Recently deleted"); find("3 items"); shoot("trash-door"); tap("Recently deleted")
        find("30 days left"); shoot("trash")
        tap("restore Beach.jpg"); wait("it's back") { File(home, "Beach.jpg").isFile }
        settle(); assertFalse(has("restore Beach.jpg"))
        tap("More for Contract.pdf"); shoot("trash-menu"); tap("Delete now"); find("Delete “Contract.pdf” for good?"); shoot("trash-question"); tap("Delete for good")
        wait("only one is left") { Trash.shared.items().size == 1 }
        settle(); tap("Empty"); tap("Delete for good"); find("There's nothing in here."); shoot("trash-empty")
        back(); settle(); assertFalse(has("Recently deleted")); assertTrue(has("Search"))
    }
    @Test @Config(fontScale = 1.5f) fun deletedInLargeLetters() {
        fill(); Trash.shared.put(File(home, "Projects/Old/Plan.txt")); Trash.shared.put(File(home, "Lake at night.jpg")); show()
        Library.path = listOf(Trash.shared.home); settle(60); shoot("trash-big")
    }

    // MARK: Copies, pins and facts

    @Test fun pinsGridAndInfo() {
        fill(); show()
        reach("Lake at night.jpg"); hold("Lake at night.jpg"); shoot("keep-menu"); reachInMenu("Pin to the top"); tap("Pin to the top")
        reach("Lake at night.jpg", up = true); assertTrue(has("Lake at night.jpg")); shoot("pinned")
        find("Holiday.zip").performTouchInput { down(center); repeat(11) { moveBy(Offset(30f, 0f)) }; advanceEventTime(300); up() }
        settle(); shoot("pin-swipe"); tap("Pin"); assertTrue(Library.isPinned(File(home, "Holiday.zip")))
        tap("More"); tap("Grid"); settle(60); shoot("grid")
        hold("Beach.jpg"); reachInMenu("Duplicate"); tap("Duplicate"); wait("a copy") { File(home, "Beach 2.jpg").isFile }
        Library.result = null; settle()
        hold("Beach.jpg"); reachInMenu("Info"); tap("Info"); find("info Name"); settle(); shoot("info"); tap("info-hash"); find("info SHA-256"); settle(10); shoot("info-hash")
        tap("info Picture"); back(); settle()
        tap("More"); tap("Select"); tap("Beach.jpg"); shoot("grid-select"); tap("Done")
        tap("More"); tap("List"); settle(); assertTrue(has("Search"))
    }
    @Test @Config(fontScale = 1.5f) fun gridAndInfoInLargeLetters() {
        fill(); Prefs.set("files-grid", true); Library.togglePin(File(home, "Beach.jpg")); show(); settle(60); shoot("grid-big")
        Library.informing = File(home, "Harbour.wav"); find("info Bit rate"); settle(60); shoot("info-big")
    }
    @Test @Config(qualifiers = "w915dp-h412dp-land-420dpi") fun gridLyingDown() { fill(); Prefs.set("files-grid", true); show(); settle(60); shoot("grid-land") }
}

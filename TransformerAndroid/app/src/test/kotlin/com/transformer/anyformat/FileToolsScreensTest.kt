package com.transformer.anyformat

import com.transformer.anyformat.core.Trash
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
        com.transformer.anyformat.ui.Library.path = listOf(Trash.shared.home); settle(60); shoot("trash-big")
    }
}

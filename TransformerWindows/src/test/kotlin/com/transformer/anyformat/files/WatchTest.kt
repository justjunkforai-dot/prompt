package com.transformer.anyformat.files

import com.transformer.anyformat.core.Watch
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WatchTest {
    private fun waitFor(what: String, holds: () -> Boolean) { repeat(100) { if (holds()) return; Thread.sleep(50) }; assertTrue(holds(), what) }

    @Test fun whatOthersPutInIsSeen() {
        val folder = createTempDirectory("watched").toFile(); val told = AtomicInteger(); val watch = Watch(folder) { told.incrementAndGet() }
        try {
            File(folder, "one.txt").writeText("1"); waitFor("a new file") { told.get() == 1 }
            File(folder, "one.txt").renameTo(File(folder, "two.txt")); waitFor("a new name") { told.get() == 2 }
            File(folder, "two.txt").delete(); waitFor("a file is gone") { told.get() == 3 }
            // Many at once are told once.
            repeat(200) { File(folder, "$it.txt").writeText("$it") }; waitFor("many files") { told.get() == 4 }
            Thread.sleep(900); assertEquals(4, told.get())
        } finally { watch.close(); folder.deleteRecursively() }
    }
    /** A long download doesn't keep it from being told. */
    @Test fun somethingThatNeverEndsIsToldNowAndThen() {
        val folder = createTempDirectory("watched").toFile(); val told = AtomicInteger(); val watch = Watch(folder, quiet = 200, longest = 500) { told.incrementAndGet() }
        try { val file = File(folder, "film.part"); repeat(30) { file.appendText("more"); Thread.sleep(50) }; assertTrue(told.get() in 1..5, "told ${told.get()} times") } finally { watch.close(); folder.deleteRecursively() }
    }
    /** Windows alone: what happens further down counts, too. */
    @Test fun foldersInsideAreWatched() {
        if (!System.getProperty("os.name").startsWith("Windows")) return
        val folder = createTempDirectory("watched").toFile(); val deep = File(folder, "a/b").apply { mkdirs() }; val told = AtomicInteger(); val watch = Watch(folder) { told.incrementAndGet() }
        try { File(deep, "one.txt").writeText("1"); waitFor("a file further down") { told.get() > 0 } } finally { watch.close(); folder.deleteRecursively() }
    }
}

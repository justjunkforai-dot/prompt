package com.transformer.anyformat

import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Trash
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.SongFormat
import com.transformer.anyformat.music.Tune
import com.transformer.anyformat.ui.Folders
import com.transformer.anyformat.ui.Library
import java.io.File
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The trash, the private folder and the small tools for single files. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = QuietApp::class)
class FileToolsTest {
    private val work = Paths.fresh()
    @After fun clean() { work.deleteRecursively(); Library.failure = null; Library.path = emptyList() }
    private fun write(text: String, file: File) = file.apply { parentFile!!.mkdirs(); writeText(text) }

    // MARK: Recently deleted

    @Test fun trash() {
        val trash = Trash(work)
        assertTrue(trash.items().isEmpty())
        val file = write("one", File(work, "A/B/x.txt"))
        val item = trash.put(file)
        assertEquals("A/B", item.folder)
        assertEquals("A/B/x.txt", item.path)
        assertFalse(file.exists())
        assertFalse("nobody sees where it is", Folders.list(work, "name")!!.any { it.name == ".trash" })
        assertFalse(trash.takes(trash.file(item)))
        // The folder is made again.
        File(work, "A").deleteRecursively()
        assertEquals("x.txt", trash.restore(item).name)
        assertEquals("one", file.readText())
        assertTrue(trash.items().isEmpty())
        // Two of the same name, and a third in the old place.
        trash.put(file)
        write("two", file)
        trash.put(file)
        write("three", file)
        for (old in trash.items()) trash.restore(old)
        assertEquals(setOf("x.txt", "x 2.txt", "x 3.txt"), file.parentFile!!.list()!!.toSet())
    }

    /** Files from anywhere on the phone can be deleted here. */
    @Test fun trashRemembersPlacesOutside() {
        val trash = Trash(File(work, "home").apply { mkdirs() })
        val file = write("far", File(work, "Camera/far.jpg"))
        val item = trash.put(file)
        assertEquals(file.parent, item.folder)
        assertEquals(file, trash.restore(trash.items().single()))
        assertEquals("far", file.readText())
    }

    @Test fun trashForgetsAfterThirtyDays() {
        val trash = Trash(work)
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        trash.put(write("old", File(work, "old.txt")), now = now - day * 61 / 2)
        val new = trash.put(write("new", File(work, "new.txt")), now = now - day * 59 / 2)
        assertEquals(1, Trash.left(new, now))
        trash.clean(now)
        assertEquals(listOf("new.txt"), trash.items().map { it.name })
        assertEquals("one folder and the list", 2, trash.home.list()!!.size)
        // Without its list it's all still there.
        File(trash.home, "index.json").delete()
        trash.clean(now)
        assertEquals(listOf("new.txt"), trash.items().map { it.name })
        trash.remove(trash.items())
        assertTrue(trash.items().isEmpty())
    }

    /** A song that's deleted is gone from the music, and it's back with the file. */
    @Test fun deletedSongsComeBack() {
        val tune = Tune(kind = "song", source = "youtube", key = "trash-${UUID.randomUUID()}", title = "Paper Boats")
        val folder = File(Paths.documents, "Trash test")
        val file = write("sound", File(folder, "Paper Boats.m4a"))
        MusicStore.downloaded(tune, file, "m4a", SongFormat.m4a)
        Library.delete(listOf(folder))
        assertNull(MusicStore.file(tune))
        assertTrue(tune.id in MusicStore.removed)
        val item = Trash.shared.items().first { it.name == "Trash test" }
        write("in the way", folder)
        Library.restore(listOf(item))
        assertNull(Library.failure)
        assertEquals("Trash test 2/Paper Boats.m4a", MusicStore.file(tune)?.path)
        assertFalse(tune.id in MusicStore.removed)
        for (name in listOf("Trash test", "Trash test 2")) File(Paths.documents, name).let { MusicStore.deleted(it); MusicStore.wantAgain(listOf(tune)); it.deleteRecursively() }
    }
}

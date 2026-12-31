package com.transformer.anyformat.files

import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Trash
import com.transformer.anyformat.music.Tune
import java.io.File
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** Phones write "/" between the names of folders, Windows "\" and a letter for the drive. What the app writes down is the same everywhere. */
class PlacesTest {
    @TempDir lateinit var folder: Path
    private fun file(home: File, name: String) = File(home, name).apply { parentFile.mkdirs(); writeText("x") }

    @Test fun `a song of one's own is found again`() {
        val own = file(Paths.documents, "Music test/Zoë 🎵/a song.mp3"); val far = file(folder.toFile(), "Music/another one.flac")
        try {
            assertEquals("Music test/Zoë 🎵/a song.mp3", Tune.file(own).key)
            assertEquals(far.path, Tune.file(far).key)
            for (one in listOf(own, far)) { val back = Tune.file(one).file!!; assertTrue(back.isFile, "$back"); assertEquals(one.canonicalFile, back.canonicalFile) }
        } finally { File(Paths.documents, "Music test").deleteRecursively() }
    }

    @Test fun `where a file is, seen from a folder`() {
        val home = File(folder.toFile(), "home"); val inside = file(home, "a/b.txt"); val beside = file(folder.toFile(), "home of others/b.txt")
        assertEquals("a/b.txt", Paths.inside(inside, home)); assertEquals("", Paths.inside(home, home)); assertNull(Paths.inside(beside, home)); assertNull(Paths.inside(home, inside))
        // The first folder of a drive has its mark at the end already.
        val top = generateSequence(inside.absoluteFile) { it.parentFile }.last()
        assertEquals(inside.absolutePath.drop(top.path.length).replace(File.separatorChar, '/'), Paths.inside(inside.absoluteFile, top))
        assertTrue(Paths.isWhole(inside.absolutePath)); assertTrue(Paths.isWhole("/storage/emulated/0/a.mp3")); assertFalse(Paths.isWhole("a/b.mp3")); assertFalse(Paths.isWhole(""))
        val own = file(Paths.documents, "places test.txt")
        try { assertTrue(Paths.isOurs(own)); assertFalse(Paths.isOurs(inside)); assertFalse(Paths.isOurs(Paths.documents)) } finally { own.delete() }
    }

    @Test fun `what was deleted goes back to where it was`() {
        val home = File(folder.toFile(), "documents"); val trash = Trash(home)
        for ((one, seen) in listOf(file(home, "a/b/c.txt") to "a/b", file(home, "top.txt") to "", file(folder.toFile(), "elsewhere/d.txt").let { it to it.parent })) {
            val item = trash.put(one); assertEquals(seen, item.folder); assertFalse(one.exists()); one.parentFile.takeIf { it != home }?.delete()
            assertEquals(one.canonicalFile, trash.restore(item).canonicalFile); assertTrue(one.isFile)
        }
    }
}

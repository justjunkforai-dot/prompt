package com.transformer.anyformat

import android.os.Looper
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Cut
import com.transformer.anyformat.core.FileFacts
import com.transformer.anyformat.core.Images
import com.transformer.anyformat.core.Media
import com.transformer.anyformat.core.Native
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Quality
import com.transformer.anyformat.core.Samples
import com.transformer.anyformat.core.Trash
import com.transformer.anyformat.core.Vault
import com.transformer.anyformat.core.cut
import com.transformer.anyformat.core.still
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.SongFormat
import com.transformer.anyformat.music.Tune
import com.transformer.anyformat.ui.Folders
import com.transformer.anyformat.ui.Library
import com.transformer.anyformat.ui.Share
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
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
        Library.togglePin(folder)
        assertTrue(Library.isPinned(folder))
        Library.delete(listOf(folder))
        assertNull(MusicStore.file(tune))
        assertTrue(tune.id in MusicStore.removed)
        assertFalse(Library.isPinned(folder))
        val item = Trash.shared.items().first { it.name == "Trash test" }
        write("in the way", folder)
        Library.restore(listOf(item))
        assertNull(Library.failure)
        assertEquals("Trash test 2/Paper Boats.m4a", MusicStore.file(tune)?.path)
        assertFalse(tune.id in MusicStore.removed)
        for (name in listOf("Trash test", "Trash test 2")) File(Paths.documents, name).let { MusicStore.deleted(it); MusicStore.wantAgain(listOf(tune)); it.deleteRecursively() }
    }

    // MARK: Private

    private fun settle(what: String, until: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (!until()) { if (System.currentTimeMillis() > end) throw AssertionError("waited too long: $what"); shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) } }

    @Test fun privateFolder() {
        val file = write("secret", File(Paths.documents, "Secret test.wav"))
        file.setLastModified(1_600_000_000_000)
        val tune = Tune.file(file)
        MusicStore.like(listOf(tune))
        Library.togglePin(file)
        Library.move(listOf(file), Vault.home)
        val hidden = File(Vault.home, "Secret test.wav")
        settle("it's hidden") { Library.jobs.isEmpty() }
        assertNull(Library.failure)
        assertTrue(hidden.isFile)
        assertEquals("it's as old as before", 1_600_000_000_000, hidden.lastModified())
        assertFalse(file.exists())
        assertTrue(Vault.holds(hidden))
        assertFalse(Vault.holds(file))
        assertNull("the Files app would see it", Paths.inside(Vault.home, Paths.documents))
        assertFalse(MusicStore.all.liked.any { it.id == tune.id })
        assertFalse(Library.isPinned(file))
        assertNull("nothing points to it", Library.result)
        assertEquals("Private", runBlocking { FileFacts.read(hidden) }.first { it.name == "Folder" }.value)
        // It can still be sent by the user's own will.
        assertEquals("content", Share.uri(File(App.context.noBackupFilesDir, "private/a.txt")).scheme)
        // Leaving the app closes whatever shows it.
        Vault.open()
        Library.path = listOf(Vault.home, hidden)
        Library.informing = hidden
        Library.converting = listOf(hidden)
        Library.leavePrivate()
        assertFalse(Vault.isOpen)
        assertTrue(Library.path.isEmpty())
        assertNull(Library.informing)
        assertNull(Library.converting)
        // Choosing files leads out of the app, too, and back to the door.
        Vault.open()
        Library.path = listOf(Vault.home)
        Vault.isExpectingFiles = true
        Library.leavePrivate()
        assertFalse(Vault.isOpen)
        assertEquals(listOf(Vault.home), Library.path)
        Library.path = emptyList()
        Library.move(listOf(hidden), Paths.documents)
        settle("it's back") { Library.jobs.isEmpty() }
        assertEquals("secret", file.readText())
        assertFalse(hidden.exists())
        file.delete()
    }

    // MARK: Pins and facts

    @Test fun pinsFollowTheirFiles() {
        val folder = File(Paths.documents, "Pin test")
        val file = write("a", File(folder, "a.txt"))
        Library.togglePin(file)
        Library.rename(folder, "Pin test, renamed")
        val new = File(Paths.documents, "Pin test, renamed")
        assertTrue(Library.isPinned(File(new, "a.txt")))
        assertFalse(Library.isPinned(file))
        Library.togglePin(File(new, "a.txt"))
        assertFalse(Library.pins.any { it.startsWith("Pin test") })
        assertFalse(Library.canPin(Paths.documents))
        new.deleteRecursively()
    }

    @Test fun facts() = runBlocking {
        val file = write("abc", File(work, "abc.txt"))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", FileFacts.sha256(file))
        val facts = FileFacts.read(file).associate { it.name to it.value }
        assertEquals("abc.txt", facts["Name"])
        assertEquals("Text (TXT)", facts["Kind"])
        assertTrue(facts.containsKey("Changed"))
        assertEquals("4032 × 3024 (12 megapixels)", FileFacts.dimensions(4032, 3024))
        assertEquals("2 files", FileFacts.read(write("d", File(work, "In/d.txt")).also { write("e", File(it.parentFile, "Deep/e.txt")) }.parentFile!!).first { it.name == "Contents" }.value)
        val sound = File(work, "a.wav").apply { writeBytes(Samples.song(3, 330.0)) }
        val heard = FileFacts.read(sound).associate { it.name to it.value }
        assertEquals("Uncompressed (PCM)", heard["Sound"])
        assertEquals("0:06.0", heard["Length"])
    }

    // MARK: Cutting

    @Test fun cutTimes() {
        var cut = Cut.of(12.34)
        assertTrue(cut.isWhole)
        assertTrue(cut.arguments.isEmpty())
        cut = cut.startAt(1.26)
        assertEquals(1.3, cut.start, 0.0001)
        cut = cut.endAt(12.31)
        assertEquals("the very end stays the very end", 12.34, cut.end, 0.0)
        assertEquals(listOf("-ss", "1.30"), cut.arguments)
        cut = cut.endAt(4.0)
        assertEquals(listOf("-ss", "1.30", "-to", "4.00"), cut.arguments)
        // Neither end can pass the other one, or leave the recording.
        cut = cut.endAt(0.0)
        assertEquals(1.8, cut.end, 0.0001)
        cut = cut.startAt(100.0)
        assertEquals(1.3, cut.start, 0.0001)
        cut = cut.startAt(-5.0)
        assertEquals(0.0, cut.start, 0.0)
        cut = cut.endAt(100.0)
        assertTrue(cut.isWhole)
        assertEquals(3.0, cut.atMost(3.0).duration, 0.0001)
        assertEquals(cut, cut.atMost(30.0))
        assertEquals("1:02.5", Cut.text(62.5))
        assertEquals("1:02:05.0", Cut.text(3725.04))
        assertTrue(Cut.pace(0.0) > Cut.pace(-90.0))
    }

    @Test fun cuttingFiles() = runBlocking {
        val video = File(work, "clip.mp4")
        Media.ffmpeg(listOf("-filter_complex", "testsrc=s=321x241:d=6,scale=320:240[v];sine=d=6[a]", "-map", "[v]", "-map", "[a]", "-c:v", "mpeg4", "-g", "12", "-pix_fmt", "yuv420p", "-c:a", "aac", video.path))
        val part = Cut.of(6.0).startAt(1.7).endAt(4.2)
        for (ext in listOf("mp4", "mkv", "mp3", "m4a", "wav", "flac")) {
            val source = if (ext == "mp4") video else File(work, "source.$ext").also { Media.convert(video, it, ext, Quality.balanced) }
            for (exact in listOf(false, true)) {
                val made = Media.cut(source, part, exact, folder = Paths.fresh(work))
                val info = Native.probe(made.path) ?: throw AssertionError("$ext can't be read")
                assertEquals(Paths.stem(source.name) + " cut." + ext, made.name)
                assertEquals("$ext, exact: $exact", 2.5, info.duration, if (exact) 0.15 else 1.0)
                assertEquals(ext in setOf("mp4", "mkv"), info.hasVideo)
                assertTrue(info.hasAudio)
            }
        }
        // Only without its sound.
        val silent = Media.cut(video, Cut.of(6.0), false, sound = false, folder = Paths.fresh(work))
        val info = Native.probe(silent.path)!!
        assertEquals("clip without sound.mp4", silent.name)
        assertFalse(info.hasAudio)
        assertTrue(info.hasVideo)
        assertEquals(6.0, info.duration, 0.2)
        // Encoded again it has to be silent, too.
        assertFalse(Native.probe(Media.cut(video, part, true, sound = false, folder = Paths.fresh(work)).path)!!.hasAudio)

        val ringtone = File(work, "tone.m4r")
        Media.convert(video, ringtone, "m4r", Quality.best, part, true) {}
        assertEquals(2.5, Native.probe(ringtone.path)!!.duration, 0.15)
        for (time in listOf(0.0, 2.5, 6.0)) {
            val still = File(work, "still $time.jpg")
            Media.still(video, time, still)
            assertEquals("at $time", 320, Images.load(still)[0].width)
        }
    }
}

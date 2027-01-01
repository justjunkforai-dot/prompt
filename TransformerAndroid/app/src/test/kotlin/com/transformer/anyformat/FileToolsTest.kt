package com.transformer.anyformat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Looper
import androidx.exifinterface.media.ExifInterface
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.AppError
import com.transformer.anyformat.core.Area
import com.transformer.anyformat.core.Cut
import com.transformer.anyformat.core.Extent
import com.transformer.anyformat.core.FileFacts
import com.transformer.anyformat.core.Images
import com.transformer.anyformat.core.Media
import com.transformer.anyformat.core.Native
import com.transformer.anyformat.core.NeedsPassword
import com.transformer.anyformat.core.PageSource
import com.transformer.anyformat.core.PageStack
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.PictureEdit
import com.transformer.anyformat.core.Quality
import com.transformer.anyformat.core.Samples
import com.transformer.anyformat.core.Trash
import com.transformer.anyformat.core.Vault
import com.transformer.anyformat.core.WrongPassword
import com.transformer.anyformat.core.cut
import com.transformer.anyformat.core.json
import com.transformer.anyformat.core.still
import com.transformer.anyformat.core.writeJson
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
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
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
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

    @Test fun scansHaveGoodNames() = assertEquals("Scan 2026-12-31 at 09.05.pdf", com.transformer.anyformat.ui.Scan.name(java.time.LocalDateTime.of(2026, 12, 31, 9, 5)))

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

    /** When nothing can be written any more, what's thrown away for good has to make room first. */
    @Test fun emptyingTheTrashOfAFullPhone() {
        // The list can be read at the end of this long path, but a new one next to it would have too long a name: like a phone without room.
        var place = work
        while (place.path.length < 3870) place = File(place, "x".repeat(99))
        place = File(place, "x".repeat(4072 - place.path.length)).apply { assertTrue(mkdirs()) }
        val trash = Trash(place)
        val now = System.currentTimeMillis()
        fun fill(date: Long) { write("old", File(trash.home, "a/b")); File(trash.home, "index.json").writeText(json.encodeToString(listOf(Trash.Item("a", "b", "", date)))) }
        fill(now)
        assertThrows(java.io.IOException::class.java) { File(trash.home, "index.json").writeJson(1) }
        trash.remove(trash.items())
        assertFalse("there's room again", File(trash.home, "a").exists())
        assertTrue(trash.items().isEmpty())
        // At the start, too.
        fill(now - 40 * 86_400_000L)
        trash.clean(now)
        assertFalse(File(trash.home, "a").exists())
        write("lost", File(trash.home, "c/d"))
        trash.clean(now)
        assertTrue("it isn't known, but it isn't lost either", File(trash.home, "c/d").isFile)
    }

    /** Music goes on when what plays and what's liked can't be saved. */
    @Test fun savingOnAFullPhone() {
        val loud = ArrayList<Throwable>()
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> loud += error }
        // Where the app's folder was, there's a file: nothing can be made in it.
        val home = Paths.support
        val aside = File(home.parentFile, "aside")
        idle(2000)
        assertTrue(home.renameTo(aside)); home.writeText("")
        val tune = Tune(kind = "song", source = "youtube", key = "full", title = "Full")
        try {
            MusicStore.like(listOf(tune))
            repeat(10) { idle(100); Thread.sleep(20) }
            assertEquals("the library", emptyList<Throwable>(), loud)
            Player.nextRepeat()
            repeat(15) { idle(100); Thread.sleep(20) }
            assertEquals("the queue", emptyList<Throwable>(), loud)
        } finally {
            home.delete(); aside.renameTo(home)
            Thread.setDefaultUncaughtExceptionHandler(before)
            Player.repeats = Player.Repeat.off
            MusicStore.unlike(setOf(tune.id))
        }
        idle(1000); Thread.sleep(100); idle(1000)
        assertTrue("with room it's saved again", File(home, "music.json").isFile)
    }

    // MARK: Moving

    /** A memory card: what goes there has to be copied, and that isn't done while somebody waits for the screen. */
    private fun card() = File("/dev/shm", "card-${UUID.randomUUID()}").apply { assumeTrue(mkdirs() && !write("x", File(work, "probe")).renameTo(File(this, "probe"))) }

    @Test fun movingToAMemoryCard() {
        val card = card()
        try {
            val trip = File(Paths.documents, "Card test")
            val film = File(trip, "Day 1/film.mp4").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(3_000_000) { (it * 31).toByte() }); setLastModified(1_600_000_000_000) }
            write("note", File(trip, "note.txt")); File(trip, "Empty").mkdirs()
            val data = film.readBytes()
            Library.togglePin(trip)
            Library.move(listOf(trip), card)
            assertEquals("it's done on the side", "Moving Card test", Library.jobs.singleOrNull()?.title)
            settle("it's on the card") { Library.jobs.isEmpty() }
            assertNull(Library.failure)
            assertFalse(trip.exists())
            val there = File(card, "Card test")
            assertTrue(data.contentEquals(File(there, "Day 1/film.mp4").readBytes()))
            assertEquals(1_600_000_000_000, File(there, "Day 1/film.mp4").lastModified())
            assertEquals("note", File(there, "note.txt").readText())
            assertTrue(File(there, "Empty").isDirectory)
            assertFalse(Library.isPinned(trip))
            // Back again, next to something of the same name.
            write("other", File(Paths.documents, "Card test"))
            Library.move(listOf(there), Paths.documents)
            settle("it's back") { Library.jobs.isEmpty() }
            val back = File(Paths.documents, "Card test 2")
            assertTrue(File(back, "Day 1/film.mp4").isFile && !there.exists())
            // Within one storage it's only another name, at once.
            val folder = File(Paths.documents, "Card test folder").apply { mkdirs() }
            Library.move(listOf(back), folder)
            assertTrue(Library.jobs.isEmpty() && File(folder, "Card test 2/Day 1/film.mp4").isFile)
        } finally { card.deleteRecursively(); Paths.documents.listFiles()!!.filter { it.name.startsWith("Card test") }.forEach { it.deleteRecursively() } }
    }

    /** Whoever stops in the middle still has everything where it was. */
    @Test fun stoppingOnTheWayToAMemoryCard() {
        val card = card()
        assumeTrue(card.usableSpace > 1_500_000_000)
        val film = File(Paths.documents, "Card film.mp4")
        try {
            // Big enough that nobody is done before it's stopped. There's nothing in it, so it takes no room here.
            java.io.RandomAccessFile(film, "rw").use { it.setLength(1_000_000_000) }
            Library.move(listOf(film), card)
            val job = Library.jobs.single()
            settle("some of it is there") { Library.jobs.single().progress > 0.01 }
            assertTrue("how far it is: ${Library.jobs.single().progress}", Library.jobs.single().progress < 1)
            Library.cancel(job)
            settle("it stopped") { Library.jobs.isEmpty() }
            assertEquals(1_000_000_000, film.length())
            assertEquals("nothing half is left", emptyList<String>(), card.list()!!.toList())
            assertNull(Library.failure)
        } finally { card.deleteRecursively(); film.delete() }
    }

    /** Who lifts a folder and lets go of it right away drops it onto itself. */
    @Test fun aFolderDoesNotGoIntoItself() {
        val folder = File(Paths.documents, "Self test")
        val file = write("a", File(folder, "a.txt")); File(folder, "Inner").mkdirs(); val other = write("b", File(Paths.documents, "Self test b.txt"))
        try {
            Library.move(listOf(folder), folder)
            Library.move(listOf(folder), File(folder, "Inner"))
            settle("nothing happens") { Library.jobs.isEmpty() }
            assertTrue("it's now at ${Paths.documents.walk().filter { it.name == "a.txt" }.map { it.path.length }.toList()}", file.isFile)
            assertEquals(setOf("a.txt", "Inner"), folder.list()!!.toSet())
            Library.move(listOf(folder, other), folder)
            assertEquals("the others still go", setOf("a.txt", "Inner", other.name), folder.list()!!.toSet())
            assertNull(Library.failure)
        } finally { folder.deleteRecursively(); other.delete() }
    }

    /** What can't go to the trash is gone at once, but it may be a lot. */
    @Test fun deletingOnAMemoryCard() {
        val card = card()
        try {
            val folder = File(card, "Many"); write("a", File(folder, "deep/a.txt")); val single = write("b", File(card, "b.txt"))
            val before = Library.version
            Library.delete(listOf(folder, single))
            assertTrue("it's done on the side", single.exists() || folder.exists() || Library.version == before)
            settle("it's gone") { !folder.exists() && !single.exists() && Library.version > before }
            assertNull(Library.failure)
        } finally { card.deleteRecursively() }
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

    // MARK: Pictures

    private fun same(expected: Area, found: Area) { assertEquals(expected.x, found.x, 0.0001); assertEquals(expected.y, found.y, 0.0001); assertEquals(expected.width, found.width, 0.0001); assertEquals(expected.height, found.height, 0.0001) }
    @Test fun cropMaths() {
        val photo = Extent(4000.0, 3000.0)
        var edit = PictureEdit()
        assertFalse(edit.changesPicture)
        assertEquals(photo, edit.result(photo))
        // Frames lie down on wide pictures and stand on tall ones.
        edit = edit.fit(PictureEdit.ratio(PictureEdit.Shape.wide, photo))
        assertEquals(Extent(4000.0, 2250.0), edit.result(photo))
        assertEquals(0.5, edit.crop.y + edit.crop.height / 2, 0.0001)
        edit = edit.fit(PictureEdit.ratio(PictureEdit.Shape.wide, Extent(3000.0, 4000.0)))
        assertEquals(Extent(2250.0, 4000.0), edit.result(Extent(3000.0, 4000.0)))
        edit = edit.fit(PictureEdit.ratio(PictureEdit.Shape.square, photo))
        assertEquals(Extent(3000.0, 3000.0), edit.result(photo))
        // A corner keeps the shape, and stays in the picture.
        val ratio = PictureEdit.ratio(PictureEdit.Shape.square, photo)!!
        edit = edit.drag(PictureEdit.Corner.bottomRight, 0.5, 0.2, ratio)
        assertEquals(ratio, edit.crop.width / edit.crop.height, 0.0001)
        assertEquals(0.125, edit.crop.x, 0.0001)
        edit = edit.drag(PictureEdit.Corner.topLeft, -3.0, -3.0, ratio)
        assertTrue(edit.crop.x >= -0.0001 && edit.crop.y >= -0.0001)
        assertEquals(ratio, edit.crop.width / edit.crop.height, 0.0001)
        edit = edit.drag(PictureEdit.Corner.topLeft, 5.0, 5.0, null)
        assertEquals("never smaller than a finger can hold", PictureEdit.LEAST, edit.crop.width, 0.0001)
        edit = edit.slide(Area(0.2, 0.2, 0.5, 0.5), 9.0, -9.0)
        same(Area(0.5, 0.0, 0.5, 0.5), edit.crop)
        // Turned, the frame shows the same part of the picture.
        edit = edit.turn()
        same(Area(0.5, 0.5, 0.5, 0.5), edit.crop)
        assertEquals(Extent(1500.0, 2000.0), edit.result(photo))
        repeat(3) { edit = edit.turn() }
        assertEquals(0, edit.quarter)
        same(Area(0.5, 0.0, 0.5, 0.5), edit.crop)
        edit = edit.mirror()
        assertEquals(0.0, edit.crop.x, 0.0001)
        edit = edit.mirror()
        assertEquals(0.5, edit.crop.x, 0.0001)
        assertEquals(Extent(500.0, 375.0), edit.copy(width = 500).result(photo))
        assertTrue(edit.copy(width = 1_000_000).result(photo).width < 12_000)
        // Tilted by 45 degrees, a square needs its diagonal.
        assertEquals(Math.sqrt(2.0), edit.copy(tilt = 45.0).growth(Extent(100.0, 100.0)), 0.0001)
    }

    /** Red, green, blue and white in the corners, so that it's clear which way is up. */
    private fun corners(): Bitmap = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888).apply {
        setHasAlpha(false)
        val paint = Paint()
        for ((n, colour) in listOf(Color.RED, Color.GREEN, Color.BLUE, Color.WHITE).withIndex()) { paint.color = colour; Canvas(this).drawRect(n % 2 * 200f, n / 2 * 100f, n % 2 * 200f + 200, n / 2 * 100f + 100, paint) }
    }
    /** The colours in the corners, line by line: "RGBW". */
    private fun look(image: Bitmap) = listOf(0.1 to 0.1, 0.9 to 0.1, 0.1 to 0.9, 0.9 to 0.9).joinToString("") { (x, y) ->
        val pixel = image.getPixel((image.width * x).toInt(), (image.height * y).toInt())
        val (r, g, b) = Triple(Color.red(pixel) > 128, Color.green(pixel) > 128, Color.blue(pixel) > 128)
        if (r && g && b) "W" else if (r) "R" else if (g) "G" else if (b) "B" else "?"
    }

    @Test fun editedPictures() {
        val image = corners()
        assertEquals("RGBW", look(image))
        var edit = PictureEdit().turn()
        var made = edit.draw(image)
        assertEquals(200 to 400, made.width to made.height)
        assertEquals("a quarter turn clockwise", "BRWG", look(made))
        edit = edit.mirror()
        assertEquals("left and right change places as they are on the screen", "RBGW", look(edit.draw(image)))
        made = PictureEdit(crop = Area(0.5, 0.0, 0.5, 0.5)).draw(image)
        assertEquals(200 to 100, made.width to made.height)
        assertEquals("GGGG", look(made))
        made = PictureEdit(tilt = 10.0, width = 100).draw(image)
        assertEquals(100 to 50, made.width to made.height)
        assertEquals("RGBW", look(made))
        for ((x, y) in listOf(0 to 0, 99 to 0, 0 to 49, 99 to 49)) assertEquals("no empty corner", 255, Color.alpha(made.getPixel(x, y)))
    }

    @Test fun placeAndCameraAreRemoved() = runBlocking {
        for (ext in listOf("jpg", "png", "webp")) {
            val photo = File(work, "photo.$ext")
            Images.write(corners(), photo, ext, Quality.best)
            ExifInterface(photo).apply { setLatLong(52.5, 13.4); setAttribute(ExifInterface.TAG_MODEL, "Test camera"); setAttribute(ExifInterface.TAG_F_NUMBER, "1.8"); saveAttributes() }
            assertEquals(FileFacts.Tells(true, "Test camera"), FileFacts.tells(photo))
            // Other changes keep them.
            val turned = PictureEdit().turn().save(photo, Paths.fresh(work))
            assertEquals(FileFacts.Tells(true, "Test camera"), FileFacts.tells(turned))
            assertEquals(52.5, ExifInterface(turned).latLong!![0], 0.001)
            assertEquals("1.8", ExifInterface(turned).getAttribute(ExifInterface.TAG_F_NUMBER))
            assertEquals(200 to 400, Images.load(turned)[0].let { it.width to it.height })
            for (changes in listOf(false, true)) {
                val made = PictureEdit(isClean = true, width = if (changes) 100 else null).save(photo, Paths.fresh(work))
                assertEquals(FileFacts.Tells(false, null), FileFacts.tells(made))
                val bytes = made.readBytes().toString(Charsets.ISO_8859_1)
                assertFalse("$ext, changed: $changes", bytes.contains("Test camera") || bytes.contains("Exif"))
                assertEquals(if (changes) 100 else 400, Images.load(made)[0].width)
                assertEquals("RGBW", look(Images.load(made)[0]))
            }
        }
        // What lies on its side has to be upright afterwards, and films behind the picture have to be gone.
        val lying = File(work, "lying.jpg")
        Images.write(corners(), lying, "jpg", Quality.best)
        ExifInterface(lying).apply { setLatLong(52.5, 13.4); setAttribute(ExifInterface.TAG_ORIENTATION, "6"); saveAttributes() }
        lying.appendBytes("a small film from 52.5, 13.4".encodeToByteArray())
        val made = PictureEdit(isClean = true).save(lying, Paths.fresh(work))
        assertFalse(made.readBytes().toString(Charsets.ISO_8859_1).contains("a small film"))
        assertEquals(6, ExifInterface(made).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
        assertFalse(FileFacts.tells(made).place)
    }

    @Test fun savingOverAFile() {
        for (isPrivate in listOf(false, true)) {
            val folder = if (isPrivate) Vault.home.apply { mkdirs() } else Paths.documents
            val file = write("old", File(folder, "Replace test.txt"))
            val before = Trash.shared.items().size
            val made = Library.replace(file, write("new", File(Paths.fresh(work), "Replace test.txt")))
            assertEquals("Replace test.txt", made.name)
            assertEquals("new", file.readText())
            assertEquals(before + if (isPrivate) 0 else 1, Trash.shared.items().size)
            assertTrue(file.delete())
        }
        Trash.shared.remove(Trash.shared.items().filter { it.name == "Replace test.txt" })
    }

    // MARK: Pages

    @Test fun pageStack() {
        var stack = PageStack().add(3, 0).add(1, 1)
        val ids = stack.pages.map { it.id }
        fun order() = stack.pages.map { "${it.source}${it.number}" }
        stack = stack.move(ids[0], ids[2])
        assertEquals(listOf("01", "02", "00", "10"), order())
        stack = stack.move(ids[3], ids[1])
        assertEquals(listOf("10", "01", "02", "00"), order())
        stack = stack.move(ids[3], 1)
        assertEquals(listOf("01", "10", "02", "00"), order())
        stack = stack.move(ids[1], -1)
        assertEquals("there's nothing before the first one", listOf("01", "10", "02", "00"), order())
        stack = stack.turn(setOf(ids[3])).turn(setOf(ids[3], ids[0]))
        assertEquals(listOf(0, 2, 0, 1), stack.pages.map { it.turns })
        stack = stack.remove(setOf(ids[1], ids[2]))
        assertEquals(listOf("10", "00"), order())
    }

    /** On pages that lie on their side every letter is a line of its own. */
    private fun words(document: PDDocument, page: Int) = PDFTextStripper().apply { startPage = page + 1; endPage = page + 1 }.getText(document).filterNot(Char::isWhitespace)
    @Test fun sortedPages() = runBlocking {
        val one = booklet(File(work, "One.pdf"), 3)
        val two = booklet(File(work, "Two.pdf"), 1)
        val source = PageSource()
        var stack = PageStack()
        for (file in listOf(one, two)) { val (number, count) = source.add(file); stack = stack.add(count, number) }
        val ids = stack.pages.map { it.id }
        stack = stack.move(ids[3], ids[0]).turn(setOf(ids[0])).remove(setOf(ids[1]))
        assertTrue(source.picture(stack.pages[0], 200) != null)
        val made = File(work, "made.pdf")
        val locked = File(work, "locked.pdf")
        val open = File(work, "open.pdf")
        source.write(stack.pages, made)
        PDDocument.load(made).use { document ->
            assertEquals(3, document.numberOfPages)
            assertEquals(listOf("Twopage1", "Onepage1", "Onepage3"), List(3) { words(document, it) })
            assertEquals(listOf(0, 90, 0), List(3) { document.getPage(it).rotation })
            // The links of the first page led to the others. One of them is gone, and nothing of it is left.
            val links = document.getPage(1).annotations.map { it as PDAnnotationLink }
            assertEquals(1, links.size)
            assertEquals(document.getPage(2).cosObject, (links[0].destination as PDPageDestination).page.cosObject)
            assertEquals("no pages that nobody sees", 3, document.document.getObjectsByType(COSName.PAGE).size)
        }
        // With a password, and without it again.
        source.write(stack.pages, locked, "test 1")
        val other = PageSource()
        assertThrows(NeedsPassword::class.java) { runBlocking { other.add(locked) } }
        assertThrows(WrongPassword::class.java) { runBlocking { other.add(locked, "wrong") } }
        assertThrows(AppError::class.java) { runBlocking { source.write(stack.pages, File(work, "no.pdf"), "schön") } }
        val (number, count) = other.add(locked, "test 1")
        assertEquals(3, count)
        other.write(PageStack().add(count, number).pages, open)
        PDDocument.load(open).use { assertFalse(it.isEncrypted); assertEquals("Onepage1", words(it, 1)) }
        // What's still being saved keeps the files open.
        source.keep(); source.leave()
        assertTrue(source.picture(stack.pages[1], 100) != null)
        source.leave(); other.leave()
        assertNull(source.picture(stack.pages[1], 100))
    }
}

package com.transformer.anyformat

import android.content.Intent
import android.content.pm.ProviderInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.CancellationSignal
import android.graphics.Point
import android.provider.DocumentsContract.Document
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Converter
import com.transformer.anyformat.core.FileKind
import com.transformer.anyformat.core.Paper
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.Samples
import com.transformer.anyformat.core.TargetGroup
import com.transformer.anyformat.ui.Doors
import com.transformer.anyformat.ui.FileLook
import com.transformer.anyformat.ui.FilesProvider
import com.transformer.anyformat.ui.Folders
import com.transformer.anyformat.ui.Grid
import com.transformer.anyformat.ui.MainActivity
import com.transformer.anyformat.ui.DownloaderCare
import com.transformer.anyformat.ui.addressOf
import com.transformer.anyformat.ui.shared
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the file screens know, without their looks. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = QuietApp::class)
class FilesTest {
    private val home get() = Paths.documents
    private fun put(name: String, text: String = "x") = File(home, name).apply { parentFile!!.mkdirs(); writeText(text) }
    /** Android's PDF writer is missing here: whatever is set on pages, this one comes out. */
    private class AnyPages(val target: File) : Paper.Sheets {
        override fun begin(width: Int, height: Int) = Canvas(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888))
        override fun end() {}
        override fun finish() { File(System.getProperty("fixtures"), "sample.pdf").copyTo(target, true) }
        override fun close() {}
    }
    @Before fun clean() { Paper.sheets = ::AnyPages; home.listFiles()?.forEach { it.deleteRecursively() } }

    @Test fun folders() {
        put("a10.txt"); put("a2.txt", "long enough"); put("B.txt"); put("Zoo/plan b.txt"); put(".hidden")
        File(home, "a2.txt").setLastModified(1_000_000)
        assertEquals(listOf("Zoo", "a2.txt", "a10.txt", "B.txt"), Folders.list(home, "name")!!.map { it.name })
        assertEquals("a2.txt", Folders.list(home, "date")!!.last().name)
        assertEquals("a2.txt", Folders.list(home, "size")!!.first { it.kind != FileKind.FOLDER }.name)
        assertEquals(listOf("plan b.txt"), done { Folders.below(home, "PLAN") }.map { it.name })
    }

    /** Every sample opens the way it should, and none of them ends in an error. */
    @Test fun everyFileFindsItsView() {
        val expected = mapOf("sample.csv" to "Table", "sample.xlsx" to "Table", "sample.xls" to "Table", "sample.ods" to "Table", "sample.docx" to "Page", "sample.doc" to "Page", "sample.rtf" to "Page", "sample.odt" to "Page", "sample.epub" to "Page",
            "sample.md" to "Page", "sample.html" to "Page", "sample.ipynb" to "Page", "sample.mobi" to "Page", "sample.svg" to "Page", "sample.pptx" to "Sheets", "sample.pdf" to "Sheets", "sample.txt" to "Text", "sample.swift" to "Text", "sample.json" to "Text",
            "sample.xml" to "Text", "sample.yaml" to "Text", "sample.srt" to "Text", "cube.obj" to "Solid", "rar5.rar" to "Contents", "rar4.rar" to "Contents", "sample.cab" to "Contents", "sample.lzh" to "Contents")
        val wrong = ArrayList<String>()
        for (fixture in File(System.getProperty("fixtures")!!).listFiles()!!.sorted()) {
            val file = fixture.copyTo(File(home, fixture.name), true)
            val look = try { look(file).javaClass.simpleName } catch (e: Throwable) { "${e.javaClass.simpleName}: ${e.message}" }
            println("CHECKED ${file.name} opens as $look")
            val wanted = expected[file.name] ?: continue
            if (look != wanted) wrong += "${file.name}: $look instead of $wanted"
        }
        assertEquals(emptyList<String>(), wrong)
    }
    private fun look(file: File, choice: String = "auto", password: String? = null): FileLook = done { withContext(Dispatchers.IO) { Paths.cleaningUp { FileLook.of(file, FileKind.detect(file), choice, password, Paths.fresh(), true) } } }

    @Test fun otherWaysToLook() {
        val file = put("page.html", "<b>Hello</b>")
        assertTrue(look(file, "hex") is FileLook.Bytes)
        assertTrue(look(file, "text") is FileLook.Text)
        val book = File(home, "b.docx").also { File(System.getProperty("fixtures"), "sample.docx").copyTo(it) }
        assertTrue(look(book, "archive") is FileLook.Contents)
        put("tone.wav").writeBytes(Samples.tone(1.0, 440.0))
        assertFalse((look(File(home, "tone.wav")) as FileLook.Playing).isVideo)
    }

    @Test fun tables() {
        val grid = done { withContext(Dispatchers.IO) { Grid.read(put("t.csv", "Name;Amount\n\"a;b\";2\n"), FileKind.TABLE) } }.single()
        assertEquals(listOf(listOf("Name", "Amount"), listOf("a;b", "2")), grid.rows.map { it.toList() })
    }

    @Test fun onlyWhatAllFilesCanBecome() {
        val photo = Converter.groups(FileKind.IMAGE, File("a.jpg")); val song = Converter.groups(FileKind.AUDIO, File("a.mp3"))
        assertEquals(photo, shared(listOf(photo, photo)))
        assertTrue(shared(listOf(photo, song)).none { it.title == photo.first().title })
        assertEquals(listOf(TargetGroup("A", listOf("y"))), shared(listOf(listOf(TargetGroup("A", listOf("x", "y")), TargetGroup("B", listOf("z"))), listOf(TargetGroup("A", listOf("y"))))))
    }

    @Test fun addressesAndSearches() {
        assertEquals("https://example.com/a", addressOf(" example.com/a "))
        assertEquals("http://example.com", addressOf("http://example.com"))
        assertEquals("https://duckduckgo.com/?q=what%20is%20.net", addressOf("what is .net"))
    }
    @Test fun howTheDownloaderIs() {
        val good = """{"javascript":"[2,4] 21","solver":true,"ssl":"OpenSSL","python":"3.13","yt-dlp":"1","gallery-dl":"2","sites":1800}"""
        assertTrue(DownloaderCare.report(Json.parseToJsonElement(good).jsonObject).startsWith("Everything works."))
        assertTrue("page scripts" in DownloaderCare.report(Json.parseToJsonElement(good.replace("21", "20")).jsonObject))
    }

    /** Who deletes the picture on the screen wants to see the others, and not the folder. */
    @Test fun neighboursOfAPicture() {
        val all = listOf("a.jpg", "b.jpg", "c.jpg").map { put(it) }
        put("a.txt")
        Prefs.set("sort", "name")
        try {
            assertEquals(all, FileLook.neighbours(all[1]))
            all[1].delete()
            assertEquals("those around the one that's gone", listOf(all[0], all[2]), FileLook.neighbours(all[1]))
            val hidden = put(".hidden.jpg")
            assertEquals("one that isn't in the list stays alone", listOf(hidden), FileLook.neighbours(hidden))
            all[0].delete(); all[2].delete()
            assertEquals(emptyList<File>(), FileLook.neighbours(all[1]))
        } finally { Prefs.set("sort", null) }
    }

    /** What another app sent is done once. The list of recent apps starts the app with the same words again. */
    @Test fun whatWasSharedIsTakenOnce() {
        val sent = Intent(Intent.ACTION_SEND).setClass(App.context, MainActivity::class.java).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Look: https://example.com/v")
        // Without this, activities don't know here which screen they're on.
        System.setProperty("robolectric.createActivityContexts", "true")
        try {
            Doors.open(Doors.Way.Files)
            Robolectric.buildActivity(MainActivity::class.java, Intent(sent)).create().use { assertEquals(Doors.Way.Download("https://example.com/v"), Doors.way) }
            Doors.open(Doors.Way.Files)
            Robolectric.buildActivity(MainActivity::class.java, Intent(sent).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)).create().use { assertEquals("nobody sent anything this time", Doors.Way.Files, Doors.way) }
        } finally { System.clearProperty("robolectric.createActivityContexts"); Doors.enter(Doors.Way.Files); idle(1000) }
    }

    /** As the system's Files app does it. */
    @Test fun otherAppsSeeTheFolder() {
        put("Notes.txt", "hello"); put("Projects/Plan.txt")
        val door = Robolectric.buildContentProvider(FilesProvider::class.java).create(ProviderInfo().apply { authority = FilesProvider.AUTHORITY; exported = true; grantUriPermissions = true; readPermission = android.Manifest.permission.MANAGE_DOCUMENTS; writePermission = readPermission }).get()
        fun names(parent: String) = door.queryChildDocuments(parent, null, null as String?).use { all -> generateSequence { if (all.moveToNext()) all.getString(all.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)) else null }.toSet() }
        assertEquals(1, door.queryRoots(null).count)
        assertEquals(setOf("Notes.txt", "Projects"), names("."))
        assertEquals("hello", door.openDocument("Notes.txt", "r", null).use { java.io.FileInputStream(it.fileDescriptor).readBytes().decodeToString() })
        val made = door.createDocument("Projects", "text/plain", "New.txt")
        door.openDocument(made, "w", null).use { java.io.FileOutputStream(it.fileDescriptor).write("written".encodeToByteArray()) }
        assertEquals("written", File(home, "Projects/New.txt").readText())
        assertEquals("Projects/Newer.txt", door.renameDocument(made, "Newer.txt"))
        assertEquals("Newer.txt", door.moveDocument("Projects/Newer.txt", "Projects", "."))
        door.deleteDocument("Newer.txt")
        assertEquals(setOf("Plan.txt"), names("Projects"))
        assertTrue(door.isChildDocument("Projects", "Projects/Plan.txt")); assertFalse(door.isChildDocument("Projects", "Notes.txt"))
        for (bad in listOf("../secret", "Projects/../../x", "nothing")) assertThrows(FileNotFoundException::class.java) { door.queryDocument(bad, null) }
        assertThrows(FileNotFoundException::class.java) { door.deleteDocument(".") }
        assertThrows(FileNotFoundException::class.java) { door.moveDocument("Projects", ".", "Projects") }
        assertEquals(1, door.querySearchDocuments("transformer", "plan", null as Array<String>?).count)
        File(System.getProperty("fixtures"), "sample.pdf").copyTo(File(home, "a.pdf"))
        // Here a pipe is only a file: who reads too early finds nothing in it, or half a picture. A phone waits.
        val small = door.openDocumentThumbnail("a.pdf", Point(200, 200), CancellationSignal()).let { door ->
            generateSequence { Thread.sleep(50); door.parcelFileDescriptor.dup().use { java.io.FileInputStream(it.fileDescriptor).run { channel.position(0); readBytes() } } }.take(100).firstNotNullOfOrNull { if (it.size > 12 && String(it.takeLast(8).take(4).toByteArray(), Charsets.ISO_8859_1) == "IEND") BitmapFactory.decodeByteArray(it, 0, it.size) else null }
        }!!
        assertTrue(small.width in 50..400)
    }
}

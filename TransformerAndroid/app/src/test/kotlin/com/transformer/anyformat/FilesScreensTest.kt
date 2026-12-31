package com.transformer.anyformat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import com.transformer.anyformat.core.Archive
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.Samples
import com.transformer.anyformat.ui.Covers
import com.transformer.anyformat.ui.Everywhere
import com.transformer.anyformat.ui.Library
import com.transformer.anyformat.ui.MediaPreview
import com.transformer.anyformat.ui.Root
import com.transformer.anyformat.ui.TransformerTheme
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.annotation.Config

/** Goes through the Files tab of the whole app the way fingers do, and takes pictures. */
class FilesScreensTest : ScreenTest() {
    private val home get() = Paths.documents
    /** Goes to the front window, as the system does it. */
    private fun back() = rule.runOnUiThread {
        val front = windows().lastOrNull { it.isShown }
        if (front == null) rule.activity.onBackPressedDispatcher.onBackPressed() else for (way in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) front.dispatchKeyEvent(KeyEvent(way, KeyEvent.KEYCODE_BACK))
    }

    @Before fun clean() {
        home.listFiles()?.forEach { it.deleteRecursively() }
        Library.path = emptyList(); Library.tab = Library.Tab.files; Library.isSelecting = false
        Library.linking = null; Library.converting = null; Library.moving = null; Library.result = null; Library.failure = null; Library.note = null
        Prefs.set("sort", "name")
        Covers.stub = { url -> picture(url.hashCode(), 400, 400) }
    }
    @After fun end() { Covers.stub = null; Downloader.stub = null; Prefs.set("sort", null) }

    // MARK: Files that don't exist anywhere else

    /** A landscape in other colours for every number. */
    private fun picture(seed: Int, width: Int = 1500, height: Int = 1000): ByteArray {
        val hue = Math.floorMod(seed * 47, 360).toFloat()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        Canvas(bitmap).apply {
            paint.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), Color.HSVToColor(floatArrayOf(hue, 0.6f, 0.35f)), Color.HSVToColor(floatArrayOf((hue + 50) % 360, 0.55f, 0.95f)), Shader.TileMode.CLAMP)
            drawPaint(paint); paint.shader = null
            paint.color = 0xFFFFE6BF.toInt(); drawCircle(width * 0.7f, height * 0.5f, height * 0.11f, paint)
            for (n in 0..2) { paint.color = Color.HSVToColor(floatArrayOf(hue, 0.5f, 0.3f - n * 0.08f)); val y = height * (0.62f + n * 0.12f)
                val path = android.graphics.Path().apply { moveTo(0f, height.toFloat()); lineTo(0f, y); for (x in 0..20) lineTo(width * x / 20f, y + height * 0.05f * kotlin.math.sin(x * 0.9 + n * 2).toFloat()); lineTo(width.toFloat(), height.toFloat()) }
                drawPath(path, paint) }
        }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
    }
    private fun put(name: String, data: ByteArray) = File(home, name).apply { parentFile!!.mkdirs(); writeBytes(data) }
    private fun fixture(name: String, called: String) = put(called, File(System.getProperty("fixtures"), name).readBytes())
    private fun zip(vararg entries: Pair<String, ByteArray>) = ByteArrayOutputStream().also { out -> ZipOutputStream(out).use { zip -> for ((name, data) in entries) { zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry() } } }.toByteArray()
    private fun fill() {
        put("Projects/Ideas.md", "# Ideas\n\n- One\n- Two\n".encodeToByteArray())
        put("Projects/Old/Plan.txt", "The plan".encodeToByteArray())
        put("Beach.jpg", picture(1)); put("Forest.jpg", picture(4, 1000, 1500)); put("Lake at night.jpg", picture(5))
        fixture("sample.docx", "Report.docx"); fixture("sample.pdf", "Contract.pdf"); fixture("sample.xlsx", "Budget.xlsx"); fixture("sample.swift", "Code.swift")
        put("Notes.txt", ("Shopping\n\nMilk, bread, lemons\n" + (1..60).joinToString("\n") { "Line $it of a longer text that goes on for a while, so that it has to wrap at the end of the screen." }).encodeToByteArray())
        put("Holiday.zip", zip(*(1..6).map { "Holiday/Day $it/IMG_${1000 + it * 7}.jpg" to picture(it, 600, 400) }.toTypedArray(), "Holiday/itinerary.txt" to "Day 1: the sea".encodeToByteArray()))
        put("Harbour.wav", Samples.song(8, 330.0))
        File(System.getProperty("fixtures"), "../../../TransformerAndroid/app/src/main/res/font/inter.ttf").copyTo(File(home, "Inter.ttf"))
        put("Unknown.xyz", ByteArray(3000) { (it * 7).toByte() })
    }

    // MARK: Fingers and eyes

    private fun show() {
        rule.mainClock.autoAdvance = false
        rule.setContent { Root() }
        settle()
    }
    private fun settle(times: Int = 40) = repeat(times) { rule.mainClock.advanceTimeBy(48); idle(16); Thread.sleep(6) }
    /** What lies over the app. */
    @Suppress("UNCHECKED_CAST") private fun windows(): List<View> = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null).let { (it.javaClass.getDeclaredField("mViews").apply { isAccessible = true }.get(it) as List<View>).drop(1) }
    /** Everything that's on the screen: menus, sheets and questions are windows of their own over the app. */
    private fun shoot(name: String) {
        val whole = rule.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, true)
        rule.runOnUiThread {
            for (view in windows()) if (view.isShown) {
                val at = IntArray(2).also(view::getLocationOnScreen)
                val canvas = Canvas(whole)
                val about = view.layoutParams as? WindowManager.LayoutParams
                if (about != null && about.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0) canvas.drawColor(Color.argb((about.dimAmount * 255).toInt(), 0, 0, 0))
                val x = if (view.width < whole.width && about?.gravity == android.view.Gravity.CENTER) (whole.width - view.width) / 2f else at[0].toFloat()
                val y = if (view.height < whole.height && about?.gravity == android.view.Gravity.CENTER) (whole.height - view.height) / 2f else at[1].toFloat()
                canvas.translate(x, y)
                view.draw(canvas)
            }
        }
        File(System.getProperty("shots"), "files/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { whole.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun has(name: String) = rule.onAllNodes(hasContentDescription(name) or hasText(name) or hasTestTag(name)).fetchSemanticsNodes().isNotEmpty()
    private fun find(name: String, seconds: Int = 40): SemanticsNodeInteraction {
        val end = System.currentTimeMillis() + seconds * 1000
        while (!has(name)) { if (System.currentTimeMillis() > end) { shoot("missing-$name"); throw AssertionError("“$name” doesn't come") }; settle(3) }
        val all = rule.onAllNodes(hasContentDescription(name) or hasText(name) or hasTestTag(name))
        return all[all.fetchSemanticsNodes().size - 1]
    }
    private fun tap(name: String) { find(name).performClick(); settle() }
    private fun hold(name: String) { find(name).performTouchInput { down(center); advanceEventTime(700); up() }; settle() }
    /** Scrolls until something is well on the screen. */
    private fun reach(name: String, up: Boolean = false) {
        repeat(14) {
            val high = rule.onAllNodes(isRoot())[0].fetchSemanticsNode().size.height
            val at = rule.onAllNodes(hasContentDescription(name) or hasText(name)).fetchSemanticsNodes().lastOrNull()?.boundsInRoot?.center?.y
            if (at != null && at > high * 0.085f && at < high * 0.74f) return
            rule.onAllNodes(isRoot())[0].performTouchInput { down(Offset(width / 2f, height * (if (up) 0.3f else 0.65f))); repeat(8) { moveBy(Offset(0f, height * (if (up) 0.04f else -0.04f))) }; advanceEventTime(400); up() }
            settle(12)
        }
        throw AssertionError("“$name” isn't anywhere in the list")
    }
    private fun wait(what: String, until: () -> Boolean) { val end = System.currentTimeMillis() + 60_000; while (!until()) { if (System.currentTimeMillis() > end) { shoot("missing"); throw AssertionError("waited too long: $what") }; settle(3) } }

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
        settle(); shoot("swipe"); tap("Delete"); find("This can't be undone."); shoot("delete"); tap("Cancel")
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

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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.Samples
import com.transformer.anyformat.core.Vault
import com.transformer.anyformat.ui.Covers
import com.transformer.anyformat.ui.Library
import com.transformer.anyformat.ui.Owner
import com.transformer.anyformat.ui.Root
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Before
import org.robolectric.annotation.Config

/** Goes through the Files tab of the whole app the way fingers do, and takes pictures. */
abstract class FilesWalk : ScreenTest() {
    protected val home get() = Paths.documents
    /** Goes to the front window, as the system does it. */
    protected fun back() = rule.runOnUiThread {
        val front = windows().lastOrNull { it.isShown }
        if (front == null) rule.activity.onBackPressedDispatcher.onBackPressed() else for (way in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) front.dispatchKeyEvent(KeyEvent(way, KeyEvent.KEYCODE_BACK))
    }

    @Before fun clean() {
        // Robolectric's graphics have to meet Java's buffers here first: another thread can't find them, and everything stops.
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).copyPixelsToBuffer(java.nio.ByteBuffer.allocate(4))
        home.listFiles()?.forEach { it.deleteRecursively() }  // the trash, too
        Library.path = emptyList(); Library.tab = Library.Tab.files; Library.isSelecting = false
        Library.linking = null; Library.converting = null; Library.moving = null; Library.result = null; Library.failure = null; Library.note = null
        Library.informing = null; Library.tool = null
        Vault.close(); Vault.home.deleteRecursively(); Owner.stub = null
        Prefs.set("sort", "name"); Prefs.set("files-grid", null); Prefs.set("pinned-files", null)
        Covers.stub = { url -> picture(url.hashCode(), 400, 400) }
    }
    @After fun end() { Covers.stub = null; Downloader.stub = null; Prefs.set("sort", null) }

    // MARK: Files that don't exist anywhere else

    /** A landscape in other colours for every number. */
    protected fun picture(seed: Int, width: Int = 1500, height: Int = 1000): ByteArray {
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
    protected fun put(name: String, data: ByteArray) = File(home, name).apply { parentFile!!.mkdirs(); writeBytes(data) }
    protected fun fixture(name: String, called: String) = put(called, File(System.getProperty("fixtures"), name).readBytes())
    protected fun zip(vararg entries: Pair<String, ByteArray>) = ByteArrayOutputStream().also { out -> ZipOutputStream(out).use { zip -> for ((name, data) in entries) { zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry() } } }.toByteArray()
    protected fun fill() {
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

    protected fun show() {
        rule.mainClock.autoAdvance = false
        rule.setContent { Root() }
        settle()
    }
    protected fun settle(times: Int = 40) = repeat(times) { rule.mainClock.advanceTimeBy(48); idle(16); Thread.sleep(6) }
    /** What lies over the app. */
    @Suppress("UNCHECKED_CAST") private fun windows(): List<View> = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null).let { (it.javaClass.getDeclaredField("mViews").apply { isAccessible = true }.get(it) as List<View>).drop(1) }
    /** Everything that's on the screen: menus, sheets and questions are windows of their own over the app. */
    protected fun shoot(name: String) {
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
    protected fun has(name: String) = rule.onAllNodes(hasContentDescription(name) or hasText(name) or hasTestTag(name)).fetchSemanticsNodes().isNotEmpty()
    protected fun find(name: String, seconds: Int = 40): SemanticsNodeInteraction {
        val end = System.currentTimeMillis() + seconds * 1000
        while (!has(name)) { if (System.currentTimeMillis() > end) { shoot("missing-$name"); throw AssertionError("“$name” doesn't come") }; settle(3) }
        val all = rule.onAllNodes(hasContentDescription(name) or hasText(name) or hasTestTag(name))
        return all[all.fetchSemanticsNodes().size - 1]
    }
    protected fun tap(name: String) { find(name).performClick(); settle() }
    protected fun hold(name: String) { find(name).performTouchInput { down(center); advanceEventTime(700); up() }; settle() }
    /** Long menus scroll. */
    protected fun reachInMenu(name: String) { repeat(8) {
        val high = rule.onAllNodes(isRoot())[0].fetchSemanticsNode().size.height
        val front = rule.onAllNodes(isRoot())
        val at = rule.onAllNodes(hasContentDescription(name) or hasText(name)).fetchSemanticsNodes().last()
        if (at.boundsInRoot.height > 0) return
        front[front.fetchSemanticsNodes().size - 1].performTouchInput { down(center); repeat(8) { moveBy(Offset(0f, -high * 0.03f)) }; advanceEventTime(400); up() }
        settle(10)
    } }
    /** Scrolls until something is well on the screen. */
    protected fun reach(name: String, up: Boolean = false) {
        var last = -1f
        repeat(14) {
            val high = rule.onAllNodes(isRoot())[0].fetchSemanticsNode().size.height
            val at = rule.onAllNodes(hasContentDescription(name) or hasText(name) or hasTestTag(name)).fetchSemanticsNodes().lastOrNull()?.boundsInRoot?.center?.y
            if (at != null && at > high * 0.085f && at < high * 0.74f) return
            // The end of the list.
            if (at != null && at == last && at < high * 0.9f) return
            last = at ?: -1f
            rule.onAllNodes(isRoot())[0].performTouchInput { down(Offset(width / 2f, height * (if (up) 0.3f else 0.65f))); repeat(8) { moveBy(Offset(0f, height * (if (up) 0.04f else -0.04f))) }; advanceEventTime(400); up() }
            settle(12)
        }
        shoot("missing-$name")
        throw AssertionError("“$name” isn't anywhere in the list")
    }
    protected fun wait(what: String, until: () -> Boolean) { val end = System.currentTimeMillis() + 60_000; while (!until()) { if (System.currentTimeMillis() > end) { shoot("missing"); throw AssertionError("waited too long: $what") }; settle(3) } }
}

/** A PDF with its name and the number of the page on every page. The first one leads to the second and the third. */
internal fun booklet(file: File, count: Int): File {
    PDFBoxResourceLoader.init(App.context)
    PDDocument().use { document ->
        val pages = List(count) { PDPage(PDRectangle(300f, 400f)).also(document::addPage) }
        for ((n, page) in pages.withIndex()) PDPageContentStream(document, page).use {
            it.setNonStrokingColor(40 + n * 53 % 180, 90, 200 - n * 37 % 150); it.addRect(30f, 60f, 240f, 200f); it.fill()
            it.setNonStrokingColor(0, 0, 0); it.beginText(); it.setFont(PDType1Font.HELVETICA_BOLD, 24f); it.newLineAtOffset(30f, 330f); it.showText("${file.nameWithoutExtension} page ${n + 1}"); it.endText()
        }
        for (target in pages.drop(1).take(2)) pages[0].annotations = pages[0].annotations + PDAnnotationLink().apply { rectangle = PDRectangle(30f, 320f, 200f, 30f); destination = PDPageFitDestination().apply { page = target } }
        document.save(file)
    }
    return file
}

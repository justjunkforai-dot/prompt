package com.transformer.anyformat.internet

import androidx.compose.ui.awt.ComposeWindow
import com.transformer.anyformat.core.Browser
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.WebRenderer
import com.transformer.anyformat.pc.Web
import com.transformer.anyformat.pc.text
import com.transformer.anyformat.ui.BrowserScreen
import com.transformer.anyformat.ui.Frame
import java.awt.Color
import java.awt.Robot
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.awt.event.InputEvent
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put
import org.jetbrains.skiko.SkiaLayer
import org.jetbrains.skiko.SkikoRenderDelegate
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/** What only a real Windows with a screen can tell: whether the page of the other program really lies in our window, over what the app draws, and who gets the keys. */
@Tag("windows")
class WindowTest {
    private val robot by lazy { Robot().apply { autoDelay = 30 } }
    private val told = CopyOnWriteArrayList<Pair<String, JsonObject>>()
    private var window: java.awt.Window? = null
    @BeforeEach fun begin() = Engine.need()
    @AfterEach fun end() { SwingUtilities.invokeAndWait { window?.dispose() } }

    private fun until(what: String, seconds: Int = 40, test: () -> Boolean) { val end = System.nanoTime() + seconds * 1_000_000_000L; while (!test()) { if (System.nanoTime() > end) { shot("failed"); throw AssertionError("Waited too long: $what. $told") }; Thread.sleep(40) } }
    private fun shot(name: String) { val file = File(File(System.getProperty("shots") ?: "build/shots").apply { mkdirs() }, "web-$name.png"); ImageIO.write(robot.createScreenCapture(window!!.bounds), "png", file); println("SHOT ${file.name}") }
    private fun isColour(x: Int, y: Int, wanted: Color): Boolean { val at = window!!.locationOnScreen; val c = robot.getPixelColor(at.x + x, at.y + y); return abs(c.red - wanted.red) < 12 && abs(c.green - wanted.green) < 12 && abs(c.blue - wanted.blue) < 12 }
    private fun type(vararg keys: Int) { keys.forEach { robot.keyPress(it) }; keys.reversed().forEach { robot.keyRelease(it) } }

    private val page = "data:text/html,<title>Blue</title><body style='margin:0;background:%230000c8;height:3000px'><input autofocus style='position:absolute;left:10px;top:10px;width:200px;height:40px'>"

    @Test fun aPageInOurWindow() = runBlocking {
        val typed = StringBuffer(); lateinit var layer: SkiaLayer
        SwingUtilities.invokeAndWait {
            layer = SkiaLayer()
            layer.renderDelegate = SkikoRenderDelegate { canvas, _, _, _ -> canvas.clear(0xFF00A000.toInt()); layer.needRender() }
            val frame = JFrame("test"); window = frame; frame.isUndecorated = true; frame.isAlwaysOnTop = true; frame.contentPane.add(layer)
            frame.setBounds(60, 60, 900, 640); frame.isVisible = true
            layer.isFocusable = true; layer.addKeyListener(object : KeyAdapter() { override fun keyTyped(e: KeyEvent) { typed.append(e.keyChar) } })
        }
        until("our own window") { isColour(450, 320, Color(0, 160, 0)) }
        val parent = layer.contentHandle; assertTrue(parent != 0L)
        val web = Web("browse", 1000) { File(Paths.caches, "window-test") }
        val view = web.open({ what, more -> told += what to more }) { put("parent", "$parent"); put("x", 100); put("y", 100); put("w", 600); put("h", 400); put("focus", true) }
        try {
            view.tell("go") { put("address", page) }
            until("the page") { told.any { it.first == "finish" } }
            assertTrue(told.none { it.first == "apart" }, "Windows didn't let the page into our window")
            until("something blue") { isColour(400, 400, Color(0, 0, 200)) }
            Thread.sleep(500)
            // The app goes on drawing, but not over the page, and the page stays in its place.
            for (turn in 1..20) { assertTrue(isColour(400, 400, Color(0, 0, 200)), "the app drew over it"); assertTrue(isColour(50, 50, Color(0, 160, 0)) && isColour(800, 500, Color(0, 160, 0)), "it's too large"); Thread.sleep(20) }
            shot("inside")
            val before = System.nanoTime(); val picture = WebRenderer.picture(view, true); val took = (System.nanoTime() - before) / 1_000_000
            assertEquals(600, picture.width); assertEquals(400, picture.height); val dot = org.jetbrains.skia.Bitmap.makeFromImage(picture).getColor(300, 300)
            assertTrue((dot and 255) in 188..212 && (dot shr 8 and 0xFFFF) < 0x0C0C, "the picture is ${Integer.toHexString(dot)} there"); println("CHECKED a picture of the page took $took ms")
            // Whoever clicks into the page types there.
            val at = window!!.locationOnScreen; robot.mouseMove(at.x + 200, at.y + 130); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK); Thread.sleep(400)
            type(KeyEvent.VK_A); type(KeyEvent.VK_B); Thread.sleep(400)
            assertEquals("ab", (view.run("document.querySelector('input').value") as JsonPrimitive).content)
            // Ctrl+L belongs to the app.
            type(KeyEvent.VK_CONTROL, KeyEvent.VK_L); until("the key") { told.any { it.first == "key" && it.second.text("name") == "address" } }
            view.tell("blur"); Thread.sleep(500); SwingUtilities.invokeAndWait { layer.requestFocusInWindow() }; Thread.sleep(200)
            type(KeyEvent.VK_C); Thread.sleep(400)
            assertEquals("c", typed.toString().filter { it.isLetter() }, "the keys didn't come back to the app"); assertEquals("ab", (view.run("document.querySelector('input').value") as JsonPrimitive).content)
            // Back to the page without the mouse.
            view.tell("focus"); Thread.sleep(500); type(KeyEvent.VK_D); Thread.sleep(400)
            assertEquals("abd", (view.run("document.querySelector('input').value") as JsonPrimitive).content)
            // Out of the way for a menu, and back somewhere else.
            view.tell("place") { put("x", 100); put("y", 100); put("w", 600); put("h", 400); put("shown", false) }; until("our window again") { isColour(400, 400, Color(0, 160, 0)) }
            view.tell("place") { put("x", 300); put("y", 200); put("w", 500); put("h", 400); put("shown", true) }; until("the page again") { isColour(700, 500, Color(0, 0, 200)) && isColour(200, 400, Color(0, 160, 0)) }
            shot("moved")
        } finally { view.close() }
        until("nothing left of it") { isColour(700, 500, Color(0, 160, 0)) }
        web.end()
        println("CHECKED a page of Windows' web engine in our window")
    }

    /** The browser of the app in a window that fits on a small screen, too: GitHub's has 1024 × 768. */
    private fun screen(width: Int, height: Int, body: (Site) -> Unit) = Site().use { site ->
        site.serve("/page") { page("Blue page", "<style>body { margin: 0; background: #0000c8; color: white; height: 3000px }</style><h1>Hello</h1>") }
        site.serve("/red") { page("Red page", "<style>body { margin: 0; background: #c80000; height: 3000px }</style>") }
        SwingUtilities.invokeAndWait {
            val made = ComposeWindow(); window = made; made.isUndecorated = true; made.isAlwaysOnTop = true; made.setBounds(20, 20, width, height); Frame.window = made
            made.setContent { BrowserScreen("${site.home}/page", {}) { _, _, _ -> } }
            made.isVisible = true
        }
        try { until("the page") { isColour(width / 2, height - 200, blue) }; Thread.sleep(800); body(site) }
        finally { SwingUtilities.invokeAndWait { (window as ComposeWindow).setContent {}; Frame.window = null }; Thread.sleep(300); runBlocking { Browser.web.end() } }
    }
    private val blue = Color(0, 0, 200)
    private fun click(x: Int, y: Int) { val at = window!!.locationOnScreen; robot.mouseMove(at.x + x, at.y + y); Thread.sleep(150); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK) }

    @Test fun theWholeScreen() {
        screen(900, 600) {
            assertTrue(isColour(450, 500, blue)); assertTrue(!isColour(450, 12, blue), "it lies over the buttons")
            shot("screen")
            // Another size, as when somebody pulls at the window. All of it has to be on the screen, or there's nothing to see there.
            val all = Toolkit.getDefaultToolkit().screenSize; assertTrue(all.width >= 1000 && all.height >= 700, "$all")
            SwingUtilities.invokeAndWait { window!!.setSize(980, 680) }
            until("the larger page") { isColour(950, 500, blue) && isColour(450, 660, blue) }
            shot("larger")
        }
        println("CHECKED the browser of the app")
    }

    /** The page is a window of its own that lies over everything the app draws. So it has to go when there's a menu, and a picture of it takes its place. */
    @Test fun aMenuOverThePage() {
        screen(900, 600) {
            fun menu() = (70..260 step 6).any { !isColour(900 - 165, it, blue) }
            assertTrue(!menu())
            click(900 - 165, 30); until("the menu", 10) { menu() }; Thread.sleep(400)
            shot("menu")
            assertTrue(menu(), "it didn't stay"); assertTrue(isColour(200, 500, blue), "there's no picture of the page behind it")
            type(KeyEvent.VK_ESCAPE); until("the page without the menu", 10) { !menu() }
        }
        println("CHECKED a menu over the page")
    }

    /** The way from the page to the address field and back, for which the keys go from one program to the other. */
    @Test fun anAddressByHand() {
        screen(900, 600) { site ->
            click(200, 400); Thread.sleep(400)
            click(380, 30); Thread.sleep(600)
            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection("${site.home}/red"), null)
            type(KeyEvent.VK_CONTROL, KeyEvent.VK_A); type(KeyEvent.VK_CONTROL, KeyEvent.VK_V); Thread.sleep(300)
            shot("address")
            type(KeyEvent.VK_ENTER); until("the red page", 20) { isColour(450, 400, Color(200, 0, 0)) }; Thread.sleep(600)
            // The page has the keys now, and knows this one itself.
            type(KeyEvent.VK_ALT, KeyEvent.VK_LEFT); until("the page before", 20) { isColour(450, 400, blue) }
        }
        println("CHECKED an address typed by hand")
    }
}

@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.runtime.tooling.ComposeToolingApi::class)

package com.transformer.anyformat.film

import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.transformer.anyformat.music.Speaker
import java.awt.Canvas
import java.awt.Component
import java.awt.Container
import java.awt.Cursor
import java.awt.EventQueue
import java.awt.KeyboardFocusManager
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.io.BufferedOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.FilterBlurMode
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MaskFilter
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.Path
import org.jetbrains.skia.Picture
import org.jetbrains.skia.PictureRecorder
import org.jetbrains.skia.PixelGeometry
import org.jetbrains.skia.RRect
import org.jetbrains.skia.SurfaceProps
import org.jetbrains.skiko.SkiaLayer

/** The time of the whole app, see src/test/film/clock.c. */
object Clock {
    init { System.load(System.getProperty("film.clock")) }
    @JvmStatic external fun hold()
    @JvmStatic external fun release()
    /** So many nanoseconds after it was held. */
    @JvmStatic external fun at(nanos: Long)
    @JvmStatic external fun truly(): Long
    @JvmStatic external fun nap(micros: Int)
}

/**
 * Films the real app in its real window. A computer without a graphics card draws far fewer than 120 pictures a second, so its clock stands still while it
 * draws: every picture shows exactly the moment it belongs to, and the sound is what the app's own engine mixes for it.
 */
class Studio(private val window: ComposeWindow, private val out: File, private val pace: Int = 120, private val shows: (Double) -> Boolean = { true }) {
    private val canvas: Component = all(window).first { it is Canvas }
    private val width = window.width; private val height = window.height
    private val artists = Executors.newFixedThreadPool(4) { Thread(it, "Artist").apply { isDaemon = true } }
    private val spare = ArrayBlockingQueue<Sheet>(9).apply { repeat(9) { add(Sheet(width, height)) } }
    private val full = LinkedBlockingQueue<Future<Sheet?>>()
    private val sound = BufferedOutputStream(File(out, "sound.f32").outputStream(), 1 shl 20)
    private val mix = FloatArray(RATE / pace * 2)
    private var count = 0L
    private val diary = File(out, "diary.txt").printWriter()
    private val began = Clock.truly()
    private val writer: Thread
    /** Where the mouse is, in points of the window. */
    private var x = width * 0.62; private var y = height * 0.52
    private var held = 0
    private var ring = -1.0
    var seconds = 0.0; private set

    private fun all(one: Component): List<Component> = listOf(one) + ((one as? Container)?.components?.flatMap(::all) ?: emptyList())

    init {
        val film = ProcessBuilder("ffmpeg", "-nostdin", "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "bgr0", "-s", "${width}x$height", "-r", "$pace", "-i", "-",
            "-c:v", "libx264", "-preset", "ultrafast", "-qp", "8", "-pix_fmt", "yuv444p", File(out, "pictures.mkv").path).redirectError(File(out, "ffmpeg.log")).start()
        writer = thread(name = "Film") { film.outputStream.use { to -> while (true) { val sheet = full.take().get() ?: break; to.write(sheet.bytes); spare.put(sheet) } }; film.waitFor() }
        // It draws when it's told to, and never by itself.
        val layer = canvas as? SkiaLayer ?: all(window).filterIsInstance<SkiaLayer>().first()
        EventQueue.invokeAndWait { calm(layer) }
        Speaker.manual(RATE, 2)
        Clock.hold()
    }

    /** What the app's own thread has to do gets done. It may wait for time to go by, so nobody waits for it forever. */
    private fun settle(what: () -> Unit = {}) { val done = CountDownLatch(1); EventQueue.invokeLater { try { what() } finally { done.countDown() } }; if (!done.await(20, TimeUnit.SECONDS)) println("FILM the app is busy at $seconds") }

    /** One picture. */
    private fun frame() {
        count++
        Clock.at(count * 1_000_000_000L / pace); seconds = count / pace.toDouble()
        // Everybody who waited for this moment wakes up, and does something on the app's thread.
        Clock.nap(2500); settle(); Clock.nap(500)
        for (n in 0 until 400) { if (Speaker.hasAll(mix.size / 2)) break; Clock.nap(500) }
        Speaker.mix(mix, mix.size / 2)
        val bytes = ByteBuffer.allocate(mix.size * 4).order(ByteOrder.LITTLE_ENDIAN); mix.forEach(bytes::putFloat); sound.write(bytes.array())
        settle()
        val scene = look(); val at = Pointer(x, y, if (ring < 0) -1.0 else (seconds - ring) / 0.45, canvas.cursor?.type == Cursor.TEXT_CURSOR)
        if (shows(seconds)) { val sheet = spare.take(); full.put(artists.submit<Sheet?> { sheet.draw(scene, at); scene.forEach { it.picture.close() }; sheet }) } else scene.forEach { it.picture.close() }
        if (count % pace == 0L) println("FILM ${seconds.toInt()} s, ${(Clock.truly() - began) / 1_000_000 / count} ms for each picture")
    }

    private fun calm(layer: SkiaLayer) {
        val driver = layer.javaClass.methods.first { it.name.startsWith("getFrameDriver") }.invoke(layer)
        for (field in driver.javaClass.declaredFields) { field.isAccessible = true; val value = field.get(driver) ?: continue; value.javaClass.methods.firstOrNull { it.name == "pause" && it.parameterCount == 0 }?.let { it.isAccessible = true; it.invoke(value); println("FILM paused ${value.javaClass.simpleName}"); return } }
        println("FILM couldn't pause ${driver.javaClass} ${driver.javaClass.declaredFields.map { it.name }}")
    }
    private class Layer(val picture: Picture, val x: Float, val y: Float, val width: Float, val height: Float, val isSmall: Boolean)
    private class Pointer(val x: Double, val y: Double, /** How far the ring around a click has come, 0…1. */ val ring: Double, val writes: Boolean)

    /** Everything the app shows right now: what it draws, not yet the picture itself. Other windows lie on top. */
    private fun look(): List<Layer> {
        val seen = ArrayList<Layer>()
        settle { for (one in listOf<java.awt.Window>(window) + java.awt.Window.getWindows().filter { it !== window && it.isShowing }) for (layer in all(one).filterIsInstance<SkiaLayer>()) {
            val recorder = PictureRecorder(); val wide = layer.width; val high = layer.height
            if (wide < 2 || high < 2) continue
            layer.renderDelegate?.onRender(recorder.beginRecording(org.jetbrains.skia.Rect.makeWH(wide.toFloat(), high.toFloat())), wide, high, System.nanoTime())
            seen += Layer(recorder.finishRecordingAsPicture(), (one.x - window.x).toFloat(), (one.y - window.y).toFloat(), wide.toFloat(), high.toFloat(), one !== window); recorder.close()
        } }
        return seen
    }

    private class Sheet(private val width: Int, height: Int) {
        private val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
        private val bitmap = Bitmap().apply { allocPixels(info) }
        var bytes = ByteArray(0); private set
        fun draw(scene: List<Layer>, at: Pointer) {
            val canvas = org.jetbrains.skia.Canvas(bitmap, SurfaceProps(PixelGeometry.UNKNOWN))
            canvas.clear(0xFF0B0C0E.toInt())
            for (one in scene) { canvas.save(); canvas.translate(one.x, one.y)
                // Windows 11 itself rounds small windows off and gives them a shadow.
                if (one.isSmall) { val shape = RRect.makeXYWH(0f, 0f, one.width, one.height, 9f); Paint().use { it.color = 0x90000000.toInt(); it.maskFilter = MaskFilter.makeBlur(FilterBlurMode.NORMAL, 16f); canvas.drawRRect(shape.offset(0f, 9f).let { s -> RRect.makeXYWH(s.left, s.top, one.width, one.height, 9f) }, it) }; canvas.clipRRect(shape, true) }
                canvas.drawPicture(one.picture); canvas.restore() }
            canvas.mouse(at)
            bytes = bitmap.readPixels(info, width * 4)!!
            canvas.close()
        }
        /** It isn't in what an app draws. */
        private fun org.jetbrains.skia.Canvas.mouse(at: Pointer) = Paint().use { ink ->
            ink.isAntiAlias = true
            val t = at.ring; val x = at.x.toFloat(); val y = at.y.toFloat()
            if (t in 0.0..1.0) { ink.mode = PaintMode.STROKE; ink.strokeWidth = 3f; ink.color = ((0.42 * (1 - t) * 255).toInt() shl 24) or 0xFFFFFF; drawCircle(x, y, (8 + 26 * (1 - (1 - t) * (1 - t))).toFloat(), ink) }
            translate(x, y); scale(1.35f, 1.35f)
            fun shape(text: String, color: Long, line: Float = 0f) { ink.mode = if (line > 0) PaintMode.STROKE else PaintMode.FILL; ink.strokeWidth = line; ink.color = color.toInt(); Path.makeFromSVGString(text).use { drawPath(it, ink) } }
            if (at.writes) { shape("M-3 -8H3M0 -8V8M-3 8H3", 0xA0000000, 2.6f); shape("M-3 -8H3M0 -8V8M-3 8H3", 0xFFFFFFFF, 1.2f) } else {
                val arrow = "M0 0V16.5L3.8 12.9L6.3 18.6L8.8 17.5L6.3 11.9L11.6 11.6Z"
                translate(0.8f, 1.3f); shape(arrow, 0x50000000); translate(-0.8f, -1.3f); shape(arrow, 0xFFFFFFFF); shape(arrow, 0xE6000000, 0.95f)
            }
        }
    }

    // MARK: Hands

    private fun tell(kind: Int, button: Int = 0, clicks: Int = 0) {
        val px = window.x + x.toInt(); val py = window.y + y.toInt(); val mask = held
        EventQueue.invokeLater {
            // A small window in front gets the mouse, and the one it leaves is told.
            val small = java.awt.Window.getWindows().lastOrNull { it !== window && it.isShowing && it.bounds.contains(px, py) }?.let { all(it).filterIsInstance<SkiaLayer>().firstOrNull()?.canvas }
            val now: java.awt.Component = small ?: canvas; val before = under
            fun send(to: java.awt.Component, what: Int) { if (to.isShowing) { val from = to.locationOnScreen; to.dispatchEvent(MouseEvent(to, what, System.currentTimeMillis(), mask, px - from.x, py - from.y, px, py, clicks, false, if (what == kind) button else 0)) } }
            if (before !== now && held == 0) { before?.let { send(it, MouseEvent.MOUSE_EXITED) }; send(now, MouseEvent.MOUSE_ENTERED); under = now }
            send(if (held != 0 && before != null) before else now, kind)
        }
    }
    private var under: java.awt.Component? = null
    private fun moved() = tell(if (held != 0) MouseEvent.MOUSE_DRAGGED else MouseEvent.MOUSE_MOVED)

    fun wait(seconds: Double) { repeat((seconds * pace).toInt()) { frame() } }
    fun note(text: String) { diary.println("%.3f %s".format(seconds, text)); diary.flush(); println("FILM %.2f: %s".format(seconds, text)) }

    /** Like a hand: it starts softly, arrives softly, and never goes quite straight. */
    fun move(toX: Double, toY: Double, time: Double? = null) {
        val fromX = x; val fromY = y; val way = hypot(toX - fromX, toY - fromY)
        if (way < 1) return
        val long = time ?: (0.26 + 0.34 * (way / 900).coerceAtMost(1.3)); val steps = (long * pace).toInt().coerceAtLeast(2)
        val bend = way * 0.055 * (if (toX > fromX) -1 else 1)
        for (n in 1..steps) {
            val t = n.toDouble() / steps; val s = if (t < 0.5) 4 * t * t * t else 1 - Math.pow(-2 * t + 2, 3.0) / 2; val side = sin(s * PI) * bend
            x = fromX + (toX - fromX) * s - (toY - fromY) / way * side; y = fromY + (toY - fromY) * s + (toX - fromX) / way * side
            moved(); frame()
        }
    }
    fun move(name: String, atX: Float = 0.5f, atY: Float = 0.5f, time: Double? = null) { val to = find(name); move((to.left + to.width * atX).toDouble(), (to.top + to.height * atY).toDouble(), time) }
    fun down(button: Int = MouseEvent.BUTTON1) { held = InputEvent.getMaskForButton(button); tell(MouseEvent.MOUSE_PRESSED, button, 1); ring = seconds }
    fun up(button: Int = MouseEvent.BUTTON1) { held = 0; tell(MouseEvent.MOUSE_RELEASED, button, 1); tell(MouseEvent.MOUSE_CLICKED, button, 1) }
    fun click(button: Int = MouseEvent.BUTTON1) { wait(0.07); down(button); wait(0.07); up(button) }
    fun click(name: String, atX: Float = 0.5f, atY: Float = 0.5f) { move(name, atX, atY); click() }
    /** So many clicks of the wheel, one after the other. */
    fun roll(clicks: Int, every: Double = 0.07) { repeat(kotlin.math.abs(clicks)) {
        val px = x.toInt(); val py = y.toInt(); val way = if (clicks > 0) 1 else -1
        EventQueue.invokeLater { canvas.dispatchEvent(MouseWheelEvent(canvas, MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(), 0, px, py, window.x + px, window.y + py, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, way, way.toDouble())) }
        wait(every)
    } }
    private fun key(kind: Int, code: Int, mask: Int, letter: Char) = EventQueue.invokeLater { val to = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner ?: canvas; to.dispatchEvent(KeyEvent(to, kind, System.currentTimeMillis(), mask, code, letter, if (kind == KeyEvent.KEY_TYPED) KeyEvent.KEY_LOCATION_UNKNOWN else KeyEvent.KEY_LOCATION_STANDARD)) }
    fun press(code: Int, ctrl: Boolean = false, alt: Boolean = false) {
        val mask = (if (ctrl) InputEvent.CTRL_DOWN_MASK else 0) or (if (alt) InputEvent.ALT_DOWN_MASK else 0)
        key(KeyEvent.KEY_PRESSED, code, mask, KeyEvent.CHAR_UNDEFINED); wait(0.05); key(KeyEvent.KEY_RELEASED, code, mask, KeyEvent.CHAR_UNDEFINED)
    }
    fun type(text: String, every: Double = 0.085) { for ((n, c) in text.withIndex()) { val code = KeyEvent.getExtendedKeyCodeForChar(c.code); key(KeyEvent.KEY_PRESSED, code, 0, c); key(KeyEvent.KEY_TYPED, 0, 0, c); wait(0.03); key(KeyEvent.KEY_RELEASED, code, 0, c); wait(every - 0.03 + 0.03 * sin(n * 2.3)) } }
    /** On the app's own thread. */
    fun on(what: () -> Unit) = settle(what)

    // MARK: Eyes

    private fun nodes(): List<SemanticsNode> { val found = ArrayList<SemanticsNode>(); settle { fun add(node: SemanticsNode) { found += node; node.children.forEach(::add) }; window.semanticsOwners.forEach { add(it.unmergedRootSemanticsNode) } }; return found }
    private fun SemanticsNode.isCalled(name: String) = config.getOrNull(SemanticsProperties.TestTag) == name || config.getOrNull(SemanticsProperties.ContentDescription)?.any { it == name } == true || config.getOrNull(SemanticsProperties.Text)?.any { it.text == name } == true
    /** What was drawn last is on top: the big player covers the bar with buttons of the same names. */
    fun sees(name: String): Rect? = nodes().filter { it.isCalled(name) }.map { it.boundsInWindow }.lastOrNull { it.width > 1 && it.height > 1 }
    fun find(name: String): Rect { repeat(40) { sees(name)?.let { return it }; wait(0.05) }; throw IllegalStateException("“$name” isn't there. There is: " + names().joinToString(" ")) }
    fun names(): List<String> = nodes().mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) ?: it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }.distinct()

    fun end() { full.put(CompletableFuture.completedFuture(null)); writer.join(); artists.shutdown(); sound.close(); diary.close(); Clock.release() }

    companion object { const val RATE = 48000 }
}

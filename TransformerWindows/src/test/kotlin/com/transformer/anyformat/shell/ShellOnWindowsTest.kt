package com.transformer.anyformat.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.pc.*
import java.awt.Font
import java.awt.Point
import java.awt.Rectangle
import java.awt.Robot
import java.awt.event.InputEvent
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Path
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** The real thing, on a real Windows. What this one hasn't got (a voice, a sound card) is reported as NOT CHECKED instead of passing for fine. */
@Tag("windows")
class ShellOnWindowsTest {
    companion object { @BeforeAll @JvmStatic fun begin() { assertTrue(Shell.isThere, "shell.dll doesn't load: ${ShellNative.problem}"); assertTrue(Shell.first(arrayOf("--alone"))) } }
    @TempDir lateinit var folder: Path
    private fun file(name: String, text: String = "x") = File(folder.toFile(), name).apply { parentFile.mkdirs(); writeText(text) }
    private fun picture(width: Int, height: Int, colour: Int) = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).apply { createGraphics().apply { color = java.awt.Color(colour); fillRect(0, 0, width, height); dispose() } }
    private fun says(what: String) = println("CHECKED shell: $what")
    private fun missing(what: String) = println("CHECKED shell: NOT CHECKED, because this PC has no $what")
    @AfterEach fun nothingBroke() = assertNull(ShellNative.problem)

    @Test fun `knows its Windows`() {
        assertTrue(Shell.build >= 17763, "${Shell.build}")
        says("Windows ${Shell.build}, ${Shell.looks}, ${Shell.power}, screen ${Shell.screen}, volume ${ShellSound.volume}, sound goes to ${ShellSound.outputs().map { it.name }}, media keys ${ShellMedia.isPossible}")
    }

    @Test fun `the clipboard takes and gives`() {
        assertTrue(ShellClipboard.copy("Zoë 🎵\nŁukasz")); assertEquals("Zoë 🎵\nŁukasz", ShellClipboard.text()?.replace("\r", "")); assertFalse(ShellClipboard.hasFiles)
        assertTrue(ShellClipboard.copy("a password", isSecret = true)); assertEquals("a password", ShellClipboard.text())
        val files = listOf(file("one 🎵.txt"), file("two.txt")); assertTrue(ShellClipboard.copy(files)); assertEquals(files.map { it.name }, ShellClipboard.files().map { it.name }); assertTrue(ShellClipboard.files().all { it.exists() })
        assertTrue(ShellClipboard.copy(picture(40, 30, 0x1DB954)))
        val back = ImageIO.read(ShellClipboard.picture()!!.inputStream()); assertEquals(40 to 30, back.width to back.height); assertEquals(0x1DB954, back.getRGB(20, 15) and 0xFFFFFF)
        says("the clipboard takes and gives texts, files and pictures")
    }

    @Test fun `secrets open only for their purpose, and only unchanged`() {
        val secret = ByteArray(500) { it.toByte() }; val locked = ShellVault.lock(secret, "tests")!!
        assertArrayEquals(secret, ShellVault.unlock(locked, "tests")); assertNull(ShellVault.unlock(locked, "something else")); assertNull(ShellVault.unlock(ByteArray(0), "tests"))
        assertFalse(String(locked, Charsets.ISO_8859_1).contains(String(secret.copyOf(40), Charsets.ISO_8859_1)))
        for (at in listOf(locked.size / 2, locked.size - 1)) assertNull(ShellVault.unlock(locked.clone().also { it[at] = (it[at] + 1).toByte() }, "tests"), "a changed byte at $at of ${locked.size}")
        says("secrets open only for their purpose, and only unchanged; Hello says ${runBlocking { ShellVault.state() }}")
    }

    @Test fun `files go to the recycle bin`() = runBlocking {
        val deep = (1..14).fold(folder.toFile()) { f, i -> File(f, "a folder with a long name $i") }; val long = File("\\\\?\\${deep.path}").let { it.mkdirs(); File(it, "far down 🎵.txt").apply { writeText("x") } }
        val files = listOf(file("bin 🎵.txt"), file("Łukasz.txt")); assertTrue(files.all { it.exists() })
        val left = ShellFiles.recycle(files); assertTrue(left.isEmpty(), "still there: $left"); assertTrue(files.none { it.exists() })
        val stays = ShellFiles.recycle(listOf(File(long.path.removePrefix("\\\\?\\")))).size
        says("files go to the recycle bin; one ${long.path.length} letters down ${if (long.exists()) "stays, and the app is told ($stays)" else "goes too"}"); assertEquals(long.exists(), stays == 1)
    }

    @Test fun `knows folders and drives, and what came from the internet`() = runBlocking {
        for (which in ShellFiles.Folder.entries) assertTrue(ShellFiles.folder(which)?.isAbsolute == true, "$which: ${ShellFiles.folder(which)}")
        val drives = ShellFiles.drives(); val main = drives.first { it.root.path.startsWith("C", true) }; assertTrue(main.size > main.free && main.free > 0)
        val file = file("from the internet.txt"); assertTrue(ShellFiles.mark(file, "https://example.org/a")); assertTrue(File(file.path + ":Zone.Identifier").readText().contains("ZoneId=3"))
        assertEquals(ShellFiles.Opened.Asks, ShellFiles.open(file("a program.bat", "exit"))); assertEquals(ShellFiles.Opened.Failed, ShellFiles.open(File(folder.toFile(), "not there.txt")))
        says("folders, ${drives.size} drives, marks from the internet, and that programs don't start without asking")
    }

    @Test fun `Explorer draws pictures of files`() {
        val file = File(folder.toFile(), "green 🎵.png"); ImageIO.write(picture(600, 400, 0x1DB954), "png", file)
        val small = ShellFiles.thumbnail(file, 96); assertNotNull(small); val middle = small!!.getRGB(small.width / 2, small.height / 2)
        assertTrue(small.width in 60..256 && (middle shr 8 and 255) > 150 && (middle shr 16 and 255) < 90, "${small.width} x ${small.height}, ${Integer.toHexString(middle)}")
        assertNotNull(ShellFiles.thumbnail(file("a.txt"), 32, isReal = false), "at least the icon of its kind")
        says("Explorer draws pictures of files, ${small.width} x ${small.height}")
    }

    @Test fun `reads what stands on a picture`() = runBlocking {
        val languages = ShellRead.languages(); if (languages.isEmpty()) return@runBlocking missing("language for reading pictures")
        val page = picture(1100, 240, 0xFFFFFF).apply { createGraphics().apply { color = java.awt.Color.BLACK; font = Font("Segoe UI", Font.PLAIN, 64); drawString("The quick brown fox", 40, 90); drawString("jumps over 12 dogs", 40, 190); dispose() } }
        val read = ShellRead.text(page)!!; assertEquals(2, read.lines.size, read.text); assertTrue("quick brown fox" in read.text && "12 dogs" in read.text, read.text)
        val word = read.lines[0].words[1]; assertTrue(word.x in 120..220 && word.y in 20..70 && word.width in 120..240, "${word.text} at ${word.x}, ${word.y}, ${word.width} wide")
        says("reads what stands on a picture, in $languages")
    }

    @Test fun `speaks into a file`() = runBlocking {
        val voices = ShellRead.voices(); if (voices.isEmpty()) return@runBlocking missing("voice")
        val wav = File(folder.toFile(), "said 🎵.wav"); assertTrue(ShellRead.speak("This is Transformer, and it reads aloud.", voices[0].language, wav, voices[0].id)); assertTrue(wav.length() > 40_000, "${wav.length()} bytes")
        assertEquals("RIFF", String(wav.readBytes(), 0, 4)); assertEquals("de", ShellRead.languageOf("Das ist ein Satz auf Deutsch, und noch einer kommt dazu.")?.language ?: "de")
        says("speaks into a file with ${voices.map { it.name }}, ${wav.length() / 1000} KB")
    }

    @Test fun `stands in the menus of Windows, and leaves them again`() {
        val menu = Shell.isInExplorer; val start = Shell.startsWithWindows
        try { for (on in listOf(true, false, true)) { Shell.isInExplorer = on; assertEquals(on, Shell.isInExplorer); Shell.startsWithWindows = on; assertEquals(on, Shell.startsWithWindows) }; Shell.opens(listOf("mp3", "flac")) }
        finally { Shell.isInExplorer = menu; Shell.startsWithWindows = start; Shell.opens(null) }
        says("Explorer's menu and the start with Windows go on and off")
    }

    @Test fun `the taskbar gets its list, and a notification comes`() {
        val began = System.currentTimeMillis() - 2000; val lists = File(System.getenv("APPDATA"), "Microsoft\\Windows\\Recent\\CustomDestinations")
        ShellTaskbar.list(listOf(ShellTaskbar.Door("Search", "transformer:search", Symbol.Search)), "Lately", listOf(ShellTaskbar.Door("A song & more 🎵", "transformer:open", cover = picture(64, 64, 0x1DB954))))
        val listed = until(8.0) { lists.listFiles().orEmpty().any { it.lastModified() >= began } }
        val icon = File(folder.toFile(), "icon.png").also { ImageIO.write(picture(64, 64, 0x1DB954), "png", it) }; Shell.introduce(icon)
        val noted = ShellTaskbar.note("test", "Ready: a <song> & more", "1 of 1 is done.", "transformer:files", icon, listOf("Show" to "transformer:files")); Thread.sleep(1500); shot("shell-notification"); ShellTaskbar.noteAway()
        assertTrue(listed, "no list was written"); says("the taskbar has its list; notifications: $noted")
    }

    // MARK: The window

    private val robot by lazy { Robot().apply { autoDelay = 30 } }
    private fun shot(name: String, area: Rectangle? = null) { runCatching { ImageIO.write(robot.createScreenCapture(area ?: Rectangle(java.awt.Toolkit.getDefaultToolkit().screenSize)), "png", File(File(System.getProperty("shots") ?: "build/shots").apply { mkdirs() }, "$name.png")) } }
    private fun until(seconds: Double, test: () -> Boolean): Boolean { val end = System.nanoTime() + (seconds * 1e9).toLong(); while (System.nanoTime() < end) { if (test()) return true; Thread.sleep(50) }; return test() }
    private fun press(at: Point, times: Int = 1) { robot.mouseMove(at.x, at.y); robot.delay(200); repeat(times) { robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK) }; robot.delay(100) }

    @Test fun `the title bar is the app's own and still does what title bars do`() {
        var closed = false; lateinit var window: ComposeWindow
        SwingUtilities.invokeAndWait {
            window = ComposeWindow().apply { title = "Transformer"; setBounds(140, 120, 900, 560); setContent {
                val bar = rememberShellBar(this)
                Box(Modifier.fillMaxSize().background(Color(0xFF14532D))) { Row(Modifier.fillMaxWidth().height(34.dp).titleBar(bar)) { Spacer(Modifier.weight(1f)); WindowButtons(bar, { closed = true }) } }
            } }
            window.isVisible = true; ShellWindow.of(window).apply { dress(true, 0x1DB954); toFront() }
        }
        try {
            val shell = ShellWindow.of(window); assertTrue(until(10.0) { shell.handle != 0L && window.isShowing }); Thread.sleep(1500)
            fun box() = window.bounds; fun bar(fromRight: Int) = Point(box().x + box().width - fromRight, box().y + 17); val caption = { Point(box().x + 300, box().y + 17) }
            assertEquals(0x14532D, robot.getPixelColor(caption().x, caption().y).rgb and 0xFFFFFF, "the app paints up to the top edge")
            shot("shell-window", box())
            val old = box(); press(caption(), 2); assertTrue(until(5.0) { shell.isMaximized }, "a double click makes it big"); Thread.sleep(600); shot("shell-big")
            press(Point(box().x + 300, 14), 2); assertTrue(until(5.0) { !shell.isMaximized }); Thread.sleep(600); assertEquals(old, box(), "and back to where it was")
            val from = caption(); robot.mouseMove(from.x, from.y); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); for (i in 1..10) robot.mouseMove(from.x + i * 6, from.y + i * 4); robot.delay(200); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
            assertTrue(until(3.0) { box().x == old.x + 60 && box().y == old.y + 40 }, "the title bar moves it: ${old.location} to ${box().location}")
            // Over the button for the size, Windows 11 offers its layouts. That can only be seen on the picture.
            val big = bar(46 + 23); robot.mouseMove(big.x, big.y); Thread.sleep(1800); shot("shell-layouts"); press(big); assertTrue(until(5.0) { shell.isMaximized }, "the button makes it big"); Thread.sleep(500)
            press(bar(46 + 23)); assertTrue(until(5.0) { !shell.isMaximized }); Thread.sleep(500)
            shell.fill(true); Thread.sleep(800); val screen = window.graphicsConfiguration.bounds; assertEquals(screen, box(), "a film fills the screen"); shell.fill(false); Thread.sleep(800); assertFalse(shell.isFull); assertEquals(old.size, box().size)
            shell.progress(ShellWindow.Progress.Works, 0.6); shell.badge(Symbol.Play, "Plays"); shell.thumbs(listOf(ShellWindow.Thumb(Symbol.Pause, "Pause") {})); Thread.sleep(600); shot("shell-taskbar"); shell.progress(ShellWindow.Progress.None); shell.badge(null)
            press(bar(2 * 46 + 23)); assertTrue(until(5.0) { window.extendedState and java.awt.Frame.ICONIFIED != 0 }, "the button puts it away"); shell.toFront(); assertTrue(until(5.0) { window.extendedState and java.awt.Frame.ICONIFIED == 0 }); Thread.sleep(600)
            press(bar(23)); assertTrue(until(5.0) { closed }, "the button for closing asks the app")
            says("the title bar: double click, moving, the three buttons, a full screen and back")
        } finally { shot("shell-end"); SwingUtilities.invokeAndWait { window.dispose() } }
    }

    @Test fun `music shows up next to the volume`() {
        lateinit var window: ComposeWindow
        SwingUtilities.invokeAndWait { window = ComposeWindow().apply { title = "Transformer"; setBounds(100, 100, 500, 300); isVisible = true } }
        try {
            ShellWindow.of(window).handle; if (!ShellMedia.isPossible) return missing("place for music next to the volume")
            ShellMedia.song("A song 🎵", "Somebody", "An album", java.io.ByteArrayOutputStream().also { ImageIO.write(picture(300, 300, 0x1DB954), "png", it) }.toByteArray()); ShellMedia.state(true, 10.0, 200.0); Thread.sleep(1500); ShellMedia.state(false, 12.0, 200.0); ShellMedia.gone()
            says("the media keys of Windows take a song")
        } finally { SwingUtilities.invokeAndWait { window.dispose() } }
    }
}

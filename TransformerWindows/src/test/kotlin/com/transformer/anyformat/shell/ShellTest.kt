package com.transformer.anyformat.shell

import com.transformer.anyformat.core.AppError
import com.transformer.anyformat.core.Quality
import com.transformer.anyformat.core.Voice
import com.transformer.anyformat.pc.*
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Path
import java.util.Locale
import javax.imageio.ImageIO
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir

/** What doesn't need a Windows: what the app asks of it, and that nothing breaks where there is none. */
class ShellTest {
    @TempDir lateinit var folder: Path
    private fun file(name: String, text: String = "x") = File(folder.toFile(), name).apply { writeText(text) }

    @Test fun `a command line is read the way it was meant`() {
        val song = file("Zoë 🎵 & Łukasz.mp3"); val film = file("a film.mkv")
        val wish = Shell.read(listOf("--convert", song.path, film.path, song.path, "nothing here.txt"))
        assertEquals(listOf(song, film), wish.files); assertTrue(wish.converts); assertFalse(wish.isHidden); assertTrue(wish.links.isEmpty())
        val links = Shell.read(listOf("transformer:search", "HTTPS://example.org/a?b=c", "javascript:alert(1)", "file:///etc/passwd", "ms-settings:sound", "--hidden"))
        assertEquals(listOf("transformer:search", "HTTPS://example.org/a?b=c"), links.links); assertTrue(links.files.isEmpty()); assertTrue(links.isHidden)
        assertTrue(Shell.read(listOf("--walk", folder.toString())).files.isEmpty(), "the folder for the pictures isn't something to open")
        assertTrue(Shell.read(emptyList()).let { it.files.isEmpty() && it.links.isEmpty() && !it.converts && !it.isHidden })
    }

    @Test fun `titles from the internet stay titles in a notification`() {
        val evil = "\"/><image src='https://example.org/x'/> & 🎵 \u0000\u0008\uFFFE"
        val xml = ShellTaskbar.xml(evil, evil, "transformer:open?a=\"&b=<", File(folder.toFile(), "a & b.png"), List(7) { "Button \"$it\"" to "transformer:$it&" }, true)
        val page = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream()).documentElement
        val texts = page.getElementsByTagName("text")
        assertEquals(2, texts.length); assertEquals("\"/><image src='https://example.org/x'/> & 🎵 ", texts.item(0).textContent)
        assertEquals(1, page.getElementsByTagName("image").length); assertEquals("transformer:open?a=\"&b=<", page.getAttribute("launch"))
        assertEquals(5, page.getElementsByTagName("action").length, "Windows shows five at most and drops the whole notification for a sixth")
        assertEquals(0, DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ShellTaskbar.xml("a", "", "", null, emptyList(), false).byteInputStream()).documentElement.getElementsByTagName("actions").length)
    }

    @Test fun `every symbol can be seen in every size`() {
        for (symbol in Symbol.entries) for (size in listOf(16, 20, 24, 32, 48)) {
            val seen = ShellIcons.draw(symbol, size, java.awt.Color.WHITE).dots().count { it ushr 24 > 60 }
            assertTrue(seen > size * size / 25 && seen < size * size * 9 / 10, "$symbol at $size: $seen dots")
        }
        assertEquals(Symbol.entries.size, Symbol.entries.map { ShellIcons.draw(it, 32, java.awt.Color.WHITE).dots().toList() }.distinct().size, "no two look the same")
    }

    @Test fun `an icon file holds its pictures`() {
        val bytes = ShellIcons.ico(listOf(16, 32, 256).map { ShellIcons.tile(Symbol.Music, it) }); val all = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(listOf(0, 1, 3), List(3) { all.short.toInt() })
        for (size in listOf(16, 32, 256)) {
            assertEquals(size % 256, all.get().toInt()); all.position(all.position() + 7); val length = all.int; val at = all.int
            val picture = ImageIO.read(bytes.copyOfRange(at, at + length).inputStream()); assertEquals(size to size, picture.width to picture.height)
        }
        assertEquals(bytes.size, all.getInt(6 + 2 * 16 + 8) + all.getInt(6 + 2 * 16 + 12), "nothing is left over")
        val wide = ShellIcons.fit(BufferedImage(400, 100, BufferedImage.TYPE_INT_RGB), 32); assertEquals(32 to 32, wide.width to wide.height)
    }

    @Test fun `the window for choosing files says what fits`() {
        assertEquals(listOf("All files"), Desk.kinds(emptyList()).map { it.first }); assertEquals(listOf("All files"), Desk.kinds(listOf("image/*", "*/*")).map { it.first })
        assertEquals("PDFs and pictures", Desk.kinds(listOf("application/pdf", "image/*"))[0].first); assertEquals("Pictures and PDFs", Desk.kinds(listOf("image/*", "application/pdf"))[0].first)
        assertEquals("Pictures, videos and music", Desk.kinds(listOf("image/*", "video/*", "audio/*"))[0].first)
        val pictures = Desk.kinds(listOf("image/*"))[0]; assertEquals("Pictures", pictures.first); assertTrue(pictures.second.containsAll(listOf("jpg", "png", "heic")), "${pictures.second}")
        assertTrue(Desk.kinds(listOf("image/*")).last().second.isEmpty(), "there's always a way to all files")
    }

    @Test fun `long texts are read aloud in pieces, and not a word is lost`() {
        val text = List(400) { "This is sentence number $it, and it isn't very long." }.joinToString(" ") + "\n\n" + "word ".repeat(1200) + "x".repeat(4000) + "\n* * *\nEnd."
        val pieces = Voice.pieces(text, 700)
        assertTrue(pieces.all { it.length <= 700 }, "${pieces.maxOf { it.length }}"); assertEquals(text.filter { it.isLetterOrDigit() }, pieces.joinToString("").filter { it.isLetterOrDigit() })
        assertTrue(Voice.pieces("... --- ***").isEmpty()); assertEquals(listOf("One."), Voice.pieces("One."))
    }

    @Test fun `a text becomes a sound file`() = runBlocking {
        val old = Voice.speaker; val said = ArrayList<String>(); var closed = false; val steps = ArrayList<Double>()
        Voice.speaker = { object : Voice.Speaker {
            override val longest = 40
            override suspend fun say(text: String, wav: File) { said += text; wav.writeBytes(wave(0.5)) }
            override fun close() { closed = true }
        } }
        try {
            val target = File(folder.toFile(), "read.mp3")
            Voice.speak("One sentence is here. Another one is here. And a third one.", target, "mp3", Quality.entries.first()) { steps += it }
            assertEquals(listOf("One sentence is here. ", "Another one is here. And a third one."), said); assertTrue(closed); assertTrue(target.length() > 3000, "${target.length()} bytes for one second"); assertEquals(steps.sorted(), steps)
            assertThrows(AppError::class.java) { runBlocking { Voice.speak(" ... ", target, "mp3", Quality.entries.first()) {} } }
        } finally { Voice.speaker = old }
        println("CHECKED a text becomes a sound file")
    }
    private fun wave(seconds: Double): ByteArray {
        val rate = 22050; val samples = (rate * seconds).toInt()
        return ByteBuffer.allocate(44 + samples * 2).order(ByteOrder.LITTLE_ENDIAN).put("RIFF".toByteArray()).putInt(36 + samples * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(samples * 2).also { b -> repeat(samples) { b.putShort((kotlin.math.sin(it * 0.1) * 9000).toInt().toShort()) } }.array()
    }

    /** All of it, one after the other, on a system that isn't Windows. Nothing may happen, and nothing may break. */
    @Test @DisabledOnOs(OS.WINDOWS) fun `without Windows everything is harmless`() = runBlocking {
        val file = file("a.txt"); val picture = BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB)
        assertFalse(Shell.isThere); assertTrue(Shell.first(arrayOf("--alone"))); assertTrue(Shell.first(arrayOf(file.path)), "there's never another one"); assertFalse(Shell.isPreparing)
        assertEquals(Shell.Looks(), Shell.looks); assertEquals(Shell.Power(), Shell.power); assertEquals(Shell.Screen.Free, Shell.screen); assertEquals(0, Shell.build)
        Shell.awake(true); Shell.awake(false); Shell.isInExplorer = true; assertFalse(Shell.isInExplorer); Shell.startsWithWindows = true; assertFalse(Shell.startsWithWindows)
        Shell.opens(listOf("mp3")); Shell.opens(null); Shell.chooseDefaults(); Shell.introduce(file)
        ShellMedia.song("a", "b"); ShellMedia.state(true, 1.0, 2.0); ShellMedia.gone(); assertFalse(ShellMedia.isPossible)
        ShellTaskbar.list(listOf(ShellTaskbar.Door("a", "transformer:a"))); assertFalse(ShellTaskbar.tray(picture, "a")); ShellTaskbar.trayMenu(listOf(ShellTaskbar.Entry("a") {})); ShellTaskbar.trayAway()
        assertFalse(ShellTaskbar.note("a", "b", "c")); ShellTaskbar.noteAway()
        assertTrue(ShellFiles.choose(null, "a").isEmpty()); assertNull(ShellFiles.save(null, "a", "b")); assertNull(ShellFiles.chooseFolder(null, "a"))
        assertFalse(ShellFiles.show(listOf(file))); assertEquals(ShellFiles.Opened.Failed, ShellFiles.open(file)); assertFalse(ShellFiles.openWith(file)); ShellFiles.browse("https://example.org"); assertFalse(ShellFiles.mark(file))
        assertEquals(listOf(file), ShellFiles.recycle(listOf(file)), "what couldn't be thrown away is the answer"); assertTrue(file.exists())
        assertNull(ShellFiles.thumbnail(file, 64)); assertNull(ShellFiles.folder(ShellFiles.Folder.Music)); assertTrue(ShellFiles.drives().isEmpty())
        assertFalse(ShellClipboard.copy("a")); assertFalse(ShellClipboard.copy(listOf(file))); assertFalse(ShellClipboard.copy(picture)); assertNull(ShellClipboard.text()); assertNull(ShellClipboard.picture()); assertTrue(ShellClipboard.files().isEmpty())
        assertNull(ShellSound.volume); ShellSound.set(0.5f); ShellSound.mute(true); assertTrue(ShellSound.outputs().isEmpty()); assertEquals(0, ShellSound.rumble(1f, 1f)); assertFalse(ShellSound.hasController)
        assertNull(ShellVault.lock(ByteArray(3), "a")); assertNull(ShellVault.unlock(ByteArray(3), "a")); assertEquals(ShellVault.Answer.Missing, ShellVault.state())
        assertTrue(ShellRead.languages().isEmpty()); assertNull(ShellRead.text(picture)); assertTrue(ShellRead.voices().isEmpty()); assertNull(ShellRead.languageOf("Hello")); assertFalse(ShellRead.speak("a", Locale.US, file)); assertFalse(ShellRead.canScan()); assertTrue(ShellRead.scan(null, folder.toFile()).isEmpty())
        assertThrows(AppError::class.java) { runBlocking { Voice.speak("Hello there.", File(folder.toFile(), "b.mp3"), "mp3", Quality.entries.first()) {} } }
        assertNull(ShellNative.problem)
        println("CHECKED without Windows everything is harmless")
    }
}

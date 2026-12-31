package com.transformer.anyformat.pc

import java.awt.RenderingHints
import java.awt.Window
import java.awt.image.BufferedImage
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Windows reads what's written in pictures, speaks, and scans paper. All of it happens on this PC; nothing goes to the internet. */
object ShellRead {
    // MARK: Text in pictures

    class Word(val text: String, val x: Int, val y: Int, val width: Int, val height: Int)
    class Line(val words: List<Word>) { val text: String get() = words.joinToString(" ") { it.text } }
    /** [angle]: by how many degrees the text is turned. The places of the words are in dots of the picture. */
    class Page(val lines: List<Line>, val angle: Double) { val text: String get() = lines.joinToString("\n") { it.text } }

    /** Which languages it can read on this PC. More come with the languages in Windows' settings. */
    suspend fun languages(): List<Locale> = withContext(Dispatchers.IO) { known().second }
    private fun known(): Pair<Int, List<Locale>> = ShellNative.ask(0 to emptyList()) { readingLanguages().rows().let { all -> (all.firstOrNull()?.first()?.toIntOrNull() ?: 0) to all.drop(1).map { Locale.forLanguageTag(it[0]) } } }
    /** Nothing: this PC can't. An empty page: nothing is written there. Without a [language] it takes the ones of the user. */
    suspend fun text(picture: BufferedImage, language: Locale? = null): Page? = withContext(Dispatchers.IO) {
        val most = known().first.takeIf { it > 0 } ?: return@withContext null
        // Small letters are read better when they're made bigger, and too big a picture isn't taken at all.
        val long = maxOf(picture.width, picture.height); val by = if (long > most) most.toDouble() / long else if (long < 1000 && long * 2 <= most) 2.0 else 1.0
        val sized = if (by == 1.0) picture else BufferedImage((picture.width * by).roundToInt().coerceAtLeast(1), (picture.height * by).roundToInt().coerceAtLeast(1), BufferedImage.TYPE_INT_RGB).also { to ->
            to.createGraphics().run { color = java.awt.Color.WHITE; fillRect(0, 0, to.width, to.height); setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC); drawImage(picture, 0, 0, to.width, to.height, null); dispose() }
        }
        val rows = ShellNative.ask(null) { readPicture(sized.dots(), sized.width, (language?.toLanguageTag() ?: "").raw) }?.rows() ?: return@withContext null
        fun real(n: String) = (n.toInt() / by).roundToInt()
        Page(rows.drop(1).filter { it.size >= 6 }.groupBy { it[0] }.values.map { line -> Line(line.map { Word(it[5], real(it[1]), real(it[2]), real(it[3]), real(it[4])) }) }, rows.first()[0].toDoubleOrNull() ?: 0.0)
    }

    // MARK: Voices

    class Voice(val id: String, val name: String, val language: Locale, val isFemale: Boolean)
    /** Not on the main thread. */
    fun voices(): List<Voice> = ShellNative.ask(emptyList()) { voices().rows().filter { it.size >= 4 }.map { (id, name, language, kind) -> Voice(id, name, Locale.forLanguageTag(language), kind == "1") } }
    /** Which language a text is in. Nothing when Windows isn't sure. */
    fun languageOf(text: String): Locale? = ShellNative.ask(null) { languageOf(text.take(4000).raw)?.let { Locale.forLanguageTag(String(it)) }?.takeIf { it.language.isNotEmpty() } }
    /** Speaks into a WAV file. Without a [voice] it takes one that knows the language. Not on the main thread. */
    fun speak(text: String, language: Locale, wav: File, voice: String = "", speed: Double = 1.0): Boolean = ShellNative.ask(false) { speak(text.raw, language.toLanguageTag().raw, voice.raw, speed, wav.absolutePath.raw) }
    /** Where one gets more voices. */
    fun voiceSettings() = ShellFiles.browse("ms-settings:speech")

    // MARK: Paper

    /** Whether there's a scanner. The first time this can take seconds. */
    suspend fun canScan(): Boolean = withContext(Dispatchers.IO) { ShellNative.ask(false) { canScan() } }
    /** Windows' own window for scanning. The pages are pictures in [folder]. */
    suspend fun scan(window: Window?, folder: File): List<File> { val owner = ShellWindow.handleOf(window); return withContext(Dispatchers.IO) { folder.mkdirs(); ShellNative.ask(emptyList()) { scan(owner, folder.absolutePath.raw).map { File(String(it)) } } } }
}

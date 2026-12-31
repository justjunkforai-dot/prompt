package com.transformer.anyformat.core

import com.transformer.anyformat.pc.Shell
import com.transformer.anyformat.pc.ShellRead
import java.io.File
import java.text.BreakIterator
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Reads texts aloud into a file, with the voices of Windows. */
object Voice {
    /** Speaks one piece into a WAV file. Tests put something else here. */
    internal var speaker: suspend (language: Locale) -> Speaker = { PcSpeaker.open(it) }
    interface Speaker : AutoCloseable { /** What fits into one go. */ val longest: Int; suspend fun say(text: String, wav: File) }

    /** Long texts are spoken piece by piece: nobody wants to wait for a whole book before anything moves. */
    fun pieces(text: String, longest: Int = 1500): List<String> {
        val out = ArrayList<String>()
        val now = StringBuilder()
        val sentences = BreakIterator.getSentenceInstance()
        sentences.setText(text)
        var from = 0
        while (from < text.length) {
            var to = sentences.following(from).let { if (it == BreakIterator.DONE) text.length else it }
            // A "sentence" without an end, as in tables.
            if (to - from > longest) to = text.lastIndexOf(' ', from + longest).let { if (it > from) it + 1 else from + longest }
            if (now.length + to - from > longest) { out += now.toString(); now.setLength(0) }
            now.append(text, from, to)
            from = to
        }
        if (now.isNotBlank()) out += now.toString()
        return out.filter { piece -> piece.any { it.isLetterOrDigit() } }
    }

    suspend fun speak(text: String, target: File, format: String, quality: Quality, progress: (Double) -> Unit) {
        val whole = text.trim()
        if (whole.none { it.isLetterOrDigit() }) throw AppError("There is no text to read aloud.")
        val folder = Paths.temporary()
        val list = StringBuilder("ffconcat version 1.0\n")
        speaker(ShellRead.languageOf(whole) ?: Locale.getDefault()).use { voice ->
            val pieces = pieces(whole, minOf(1500, voice.longest))
            for ((i, piece) in pieces.withIndex()) {
                currentCoroutineContext().ensureActive()
                voice.say(piece, File(folder, "$i.wav"))
                list.append("file $i.wav\n")
                progress((i + 1.0) / pieces.size * 0.95)
            }
        }
        val parts = File(folder, "list.ffconcat").apply { writeText(list.toString()) }
        Media.convert(parts, target, format, quality)
    }

    private class PcSpeaker(private val voice: ShellRead.Voice) : Speaker {
        override val longest get() = 1500
        override suspend fun say(text: String, wav: File) = withContext(Dispatchers.IO) { if (!ShellRead.speak(text, voice.language, wav, voice.id) || wav.length() < 45) throw AppError("The voice couldn't be recorded.") }
        override fun close() {}

        companion object {
            /** The voice of that country, or at least one that knows the language. Another language would only make noise out of it, so that's the last way out. */
            suspend fun open(language: Locale): Speaker {
                if (!Shell.isThere) throw AppError("Reading aloud needs the voices of Windows.")
                val all = withContext(Dispatchers.IO) { ShellRead.voices() }
                fun one(l: Locale) = all.firstOrNull { it.language.language == l.language && it.language.country == l.country } ?: all.firstOrNull { it.language.language == l.language }
                return PcSpeaker(one(language) ?: one(Locale.getDefault()) ?: all.firstOrNull() ?: throw AppError("This PC has no voice for reading aloud. You can add one in Windows' settings, under Time & language, Speech."))
            }
        }
    }
}

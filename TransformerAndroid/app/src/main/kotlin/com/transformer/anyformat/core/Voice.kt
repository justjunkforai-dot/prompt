package com.transformer.anyformat.core

import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextLanguage
import java.io.File
import java.text.BreakIterator
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

/** Reads texts aloud into a file, with the voice of the phone. */
object Voice {
    /** Speaks one piece into a WAV file. Tests put something else here. */
    internal var speaker: suspend (language: Locale) -> Speaker = { PhoneSpeaker.open(it) }
    interface Speaker : AutoCloseable { /** What fits into one go. */ val longest: Int; suspend fun say(text: String, wav: File) }

    /** Long texts are spoken piece by piece: engines only take so much at once. */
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

    private fun language(text: String): Locale {
        if (App.hasPhone && Build.VERSION.SDK_INT >= 29) runCatching {
            val found = App.context.getSystemService(TextClassificationManager::class.java).textClassifier.detectLanguage(TextLanguage.Request.Builder(text.take(2000)).build())
            if (found.localeHypothesisCount > 0 && found.getConfidenceScore(found.getLocale(0)) > 0.4f) return found.getLocale(0).toLocale()
        }
        return Locale.getDefault()
    }

    suspend fun speak(text: String, target: File, format: String, quality: Quality, progress: (Double) -> Unit) {
        val whole = text.trim()
        if (whole.none { it.isLetterOrDigit() }) throw AppError("There is no text to read aloud.")
        val folder = Paths.temporary()
        val list = StringBuilder("ffconcat version 1.0\n")
        speaker(language(whole)).use { voice ->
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

    private class PhoneSpeaker(private val engine: TextToSpeech) : Speaker {
        override val longest get() = TextToSpeech.getMaxSpeechInputLength() - 100
        override suspend fun say(text: String, wav: File) {
            val done = CompletableDeferred<Boolean>()
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String) {}
                override fun onDone(id: String) { if (id == wav.name) done.complete(true) }
                @Deprecated("Deprecated in Java") override fun onError(id: String) { if (id == wav.name) done.complete(false) }
                override fun onError(id: String, code: Int) { if (id == wav.name) done.complete(false) }
            })
            if (engine.synthesizeToFile(text, null, wav, wav.name) != TextToSpeech.SUCCESS) throw AppError("The voice couldn't be recorded.")
            when (withTimeoutOrNull(180_000) { done.await() }) { true -> if (wav.length() < 45) throw AppError("The voice couldn't be recorded."); false -> throw AppError("The voice couldn't be recorded."); null -> throw AppError("The voice didn't respond.") }
        }
        override fun close() { engine.stop(); engine.shutdown() }

        companion object {
            suspend fun open(language: Locale): Speaker {
                val ready = CompletableDeferred<Boolean>()
                val engine = TextToSpeech(App.context) { ready.complete(it == TextToSpeech.SUCCESS) }
                if (withTimeoutOrNull(20_000) { ready.await() } != true) { engine.shutdown(); throw AppError("This phone has no voice for reading aloud. You can install one in Settings, under Text-to-speech.") }
                for (l in listOf(language, Locale.forLanguageTag(language.language), Locale.getDefault(), Locale.US)) if (engine.setLanguage(l) >= TextToSpeech.LANG_AVAILABLE) break
                return PhoneSpeaker(engine)
            }
        }
    }
}

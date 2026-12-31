package com.transformer.anyformat.core

import android.util.Log
import com.transformer.anyformat.BuildConfig
import com.transformer.anyformat.music.Music
import com.transformer.anyformat.music.SoundQuality
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** Tries every engine on the phone itself and writes down how it went, for :walk. The app that gets installed doesn't have this. */
object SelfCheck {
    fun begin() { if (BuildConfig.SAMPLES && "check" in SampleStart.wishes) App.scope.launch { everything() } }

    private suspend fun everything() {
        val room = Paths.fresh()
        val note = File(room, "note.wav").apply { writeBytes(Samples.song(6, 262.0)) }
        step("reads sound") { "${Native.probe(note.path)}".also { check("hasAudio=true" in it) } }
        for ((name, options) in listOf("opus" to listOf("-c:a", "libopus"), "mp3" to listOf("-c:a", "libmp3lame", "-b:a", "320k"), "m4a" to listOf("-c:a", "aac"), "flac" to emptyList())) step("makes $name") {
            val file = File(room, "note.$name")
            check(withContext(Dispatchers.IO) { Engine.runBlocking { Native.ffmpeg(listOf("ffmpeg", "-y", "-v", "error", "-i", note.path) + options + file.path) } } == 0) { Native.ffmpegProblem() }
            "${file.length() / 1024} KB, ${Native.probe(file.path)?.audioCodec}"
        }
        step("makes a video") {
            val file = File(room, "film.mp4")
            check(withContext(Dispatchers.IO) { Engine.runBlocking { Native.ffmpeg(listOf("ffmpeg", "-y", "-v", "error", "-i", note.path, "-filter_complex", "[0:a]showwaves=s=320x240:mode=line,format=yuv420p[v]", "-map", "[v]", "-map", "0:a", "-c:v", "libx264", "-preset", "veryfast", "-c:a", "aac", file.path)) } } == 0) { Native.ffmpegProblem() }
            "${Native.probe(file.path)}"
        }
        step("knows 7-Zip's formats") {
            val log = File(room, "formats.txt")
            withContext(Dispatchers.IO) { Engine.runBlocking { Native.sevenZip(listOf("7zz", "i"), log.path) } }
            val names = log.readText().substringAfter("Formats:").substringBefore("Codecs:").lines().filter { it.isNotBlank() }
            check(names.size >= 50) { "only ${names.size}" }
            "${names.size} formats"
        }
        step("packs and lists 7z") {
            val file = File(room, "all.7z")
            val log = File(room, "log.txt")
            val made = withContext(Dispatchers.IO) { Engine.runBlocking { Native.sevenZip(listOf("7zz", "a", "-psecret", "-mhe=on", file.path, note.path), log.path) } }
            check(made == 0) { log.readText().takeLast(300) }
            "${file.length() / 1024} KB"
        }
        step("runs JavaScript") { withContext(Dispatchers.IO) { Native.js("console.log([1,2,3].map(x => x * 2).join('-'))") }.trim().also { check(it == "2-4-6") { it } } }
        step("feels the beat") { "${withContext(Dispatchers.IO) { Native.pulse(note.path) }?.size} bytes" }
        // From here on it needs the internet, and sites that talk to this computer.
        step("finds a file behind a link") { Downloader.look("https://raw.githubusercontent.com/python/cpython/main/README.rst").let { "${it.site}: ${it.title}, ${it.choices.size} choices" } }
        step("finds a film") { Downloader.look("https://archive.org/details/BigBuckBunny_124").let { "${it.title}, ${it.choices.size} choices" } }
        var song: com.transformer.anyformat.music.Tune? = null
        step("searches music") { Music.search("daft punk one more time", "songs").songs.let { songs -> song = songs.firstOrNull(); "${songs.size} songs, first: ${song?.title} by ${song?.artist}" } }
        step("knows what to suggest") { Music.words("daft pu").joinToString() }
        step("gets the front page") { Music.home().shelves.joinToString { "${it.title} (${it.items.size})" } }
        song?.let { tune ->
            step("finds the sound of a song") { Music.prepare(tune, SoundQuality.original, room, false).toString().take(400) }
            step("finds lyrics") { Music.lyrics(tune).let { "${it.lines.size} lines from ${it.from}, ${if (it.timed) "timed" else "plain"}" } }
            step("knows what comes next") { "${Music.next(tune).size} songs" }
        }
        room.deleteRecursively()
        Log.i("WALK", "check done")
    }

    private suspend fun step(name: String, body: suspend () -> String) {
        val began = System.nanoTime()
        val told = try { "fine: " + withTimeout(60_000) { body() } } catch (e: Throwable) { "NOT: ${e.javaClass.simpleName} ${e.message?.take(400)}" }
        Log.i("WALK", "$name — $told — ${((System.nanoTime() - began) / 1e6).roundToInt()} ms")
    }
}

package com.transformer.anyformat.engine

import com.transformer.anyformat.engine.Bench.RATE
import com.transformer.anyformat.engine.Bench.disc
import com.transformer.anyformat.engine.Bench.ffmpeg
import com.transformer.anyformat.engine.Bench.hear
import com.transformer.anyformat.engine.Bench.main
import com.transformer.anyformat.engine.Bench.noise
import com.transformer.anyformat.engine.Bench.packed
import com.transformer.anyformat.engine.Bench.send
import com.transformer.anyformat.engine.Bench.side
import com.transformer.anyformat.engine.Bench.tone
import com.transformer.anyformat.engine.Bench.until
import com.transformer.anyformat.engine.Bench.wave
import com.transformer.anyformat.music.Deck
import com.transformer.anyformat.music.PcDeck
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.sin
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class NetTest {
    private val decks = ArrayList<PcDeck>()
    private fun made(diary: Diary = Diary(), work: PcDeck.() -> Unit) = deck(diary, work).also { decks += it }
    @BeforeEach fun quiet() = Bench.manual()
    @AfterEach fun away() { main { decks.forEach { it.release() } } }

    /** A hum with a click at every half second. */
    private fun clicks(name: String, seconds: Int, rate: Int = RATE) = wave(name, rate * seconds, rate) { _, n -> if (n % (rate / 2) < rate / 1000) 0.8 * sin(n * 0.9) else 0.02 * sin(n * 0.05) }
    /** Seconds by which the clicks are off from where the clock says they should be. */
    private fun off(deck: PcDeck, seconds: Double): Double {
        val from = main { deck.time }
        val all = hear((seconds * RATE).toInt()).side()
        assertEquals(from + seconds, main { deck.time }, 0.03)
        val found = ArrayList<Double>()
        var n = 800
        while (n < all.size) { if (abs(all[n]) > 0.25) { found += n / RATE.toDouble() + from; n += RATE / 4 } else n++ }
        assertTrue(found.size >= (seconds * 2).toInt() - 1) { "only ${found.size} clicks" }
        return found.maxOf { abs(it - Math.round(it * 2) / 2.0) }
    }

    @Test fun playsAnAddressToTheSample() {
        val song = wave("net.wav", RATE * 8, value = noise(5)).readBytes()
        Bench.Site { ex, _ -> send(ex, song, "audio/wav") }.use { site ->
            val diary = Diary()
            val deck = made(diary) { put(disc("${site.address}/net.wav")); play() }
            until("ready") { deck.status == Deck.Status.playing }
            val all = hear(RATE)
            for (n in 0 until RATE) for (c in 0..1) assertEquals(Math.round(noise(5)(c, n) * 32768) / 32768f, all[n * 2 + c], 1e-6f)
            assertEquals(8.0, main { deck.disc!!.length!! }, 0.001)
            main { deck.seek(6.5) }
            until("there") { deck.status == Deck.Status.playing }
            hear(RATE * 2)
            until("the end") { diary.lines.last() == "ended ${site.address}/net.wav" }
        }
    }

    @Test fun goesOnWhenTheLineBreaks() {
        val song = packed(clicks("dies.wav", 40), "dies.mp3", "-c:a", "libmp3lame", "-b:a", "320k").readBytes()
        val times = AtomicInteger()
        // Every answer breaks off after a while, and every third one doesn't come at all.
        Bench.Site { ex, _ -> if (times.incrementAndGet() % 3 == 0) ex.sendResponseHeaders(503, -1) else send(ex, song, "audio/mpeg", 300_000) }.use { site ->
            val diary = Diary()
            val deck = made(diary) { put(disc("${site.address}/dies.mp3")); play() }
            until("ready") { deck.status == Deck.Status.playing }
            val most = off(deck, 38.0)
            println("broken off ${times.get()} times, clicks off by ${"%.2f".format(most * 1000)} ms")
            assertTrue(times.get() > 4)
            assertTrue(most < 0.002)
            assertEquals(null, diary.problem)
        }
    }

    @Test fun saysWhenItIsGoneForGood() {
        val song = packed(clicks("half.wav", 20), "halfway.mp3", "-c:a", "libmp3lame", "-b:a", "320k").readBytes()
        val site = Bench.Site { ex, _ -> if (ex.requestHeaders.getFirst("Range")?.removePrefix("bytes=")?.substringBefore('-')?.toInt().let { it == null || it < song.size / 2 }) send(ex, song, "audio/mpeg", song.size / 2) else ex.sendResponseHeaders(403, -1) }
        site.use {
            val diary = Diary()
            val deck = made(diary) { put(disc("${site.address}/half.mp3")); play() }
            until("ready") { deck.status == Deck.Status.playing }
            // What was here already is still played.
            hear(RATE * 9)
            assertEquals(null, diary.problem)
            repeat(300) { if (main { diary.problem == null }) { com.transformer.anyformat.music.Speaker.mix(FloatArray(960), 480); Thread.sleep(5) } }
            until("the news") { diary.problem != null }
            assertEquals("The site answered with an error (403).", diary.problem!!.message)
            assertEquals(10.0, main { deck.time }, 0.4)
            assertEquals(Deck.Status.paused, main { deck.status })
        }
        val diary = Diary()
        made(diary) { put(disc("http://127.0.0.1:1/nothing.mp3")); play() }
        until("the news", 40.0) { diary.problem != null }
        assertEquals("The internet connection was lost.", diary.problem!!.message)
    }

    @Test fun beginsAnewAfterAnError() {
        val song = wave("again.wav", RATE * 60, value = noise(6)).readBytes()
        var isUp = true
        Bench.Site { ex, _ -> if (isUp) send(ex, song, "audio/wav", 2_000_000) else ex.sendResponseHeaders(404, -1) }.use { site ->
            val diary = Diary()
            isUp = true
            val deck = made(diary) { put(disc("${site.address}/again.wav")); play() }
            until("ready") { deck.status == Deck.Status.playing }
            isUp = false
            main { deck.seek(50.0) }
            until("the news") { diary.problem != null }
            assertEquals(50.0, main { deck.time }, 0.01)
            isUp = true
            main { deck.play(); deck.pause(); deck.play() }
            until("ready again") { deck.status == Deck.Status.playing }
            hear(4800)
            assertEquals(50.1, main { deck.time }, 0.01)
        }
    }

    // MARK: Lists of short files

    private fun lists(name: String, seconds: Int, vararg how: String): File {
        val folder = File(Bench.folder, name).apply { mkdirs() }
        // FFmpeg looks for "/" to find the folder, on Windows too.
        ffmpeg("-i", clicks("$name.wav", seconds), "-c:a", "aac", "-b:a", "128k", "-f", "hls", "-hls_time", "4", "-hls_playlist_type", "vod", *how, "-hls_segment_filename", File(folder, if ("single_file" in how) "part.ts" else if ("fmp4" in how) "part%d.m4s" else "part%d.ts").invariantSeparatorsPath, File(folder, "list.m3u8").invariantSeparatorsPath)
        return folder
    }
    private fun serve(folder: File) = Bench.Site { ex, path -> val file = File(folder, path.substringAfterLast('/').substringBefore('?')); if (file.isFile) send(ex, file.readBytes(), if (path.endsWith("m3u8")) "application/vnd.apple.mpegurl" else "video/mp2t") else ex.sendResponseHeaders(404, -1) }

    @Test fun playsLists() {
        val key = File(Bench.folder, "secret.key").apply { writeBytes(ByteArray(16) { (it * 7 + 1).toByte() }) }
        val about = File(Bench.folder, "secret.txt").apply { writeText("secret.key\n${key.path}\n") }
        for ((name, how) in listOf("plain" to emptyArray(), "fresh" to arrayOf("-hls_segment_type", "fmp4"), "single" to arrayOf("-hls_flags", "single_file"), "locked" to arrayOf("-hls_key_info_file", about.path))) {
            val folder = lists(name, 26, *how)
            key.copyTo(File(folder, "secret.key"), true)
            serve(folder).use { site ->
                val diary = Diary()
                val deck = made(diary) { put(disc("${site.address}/list.m3u8")); play() }
                until("$name ready") { deck.status == Deck.Status.playing || diary.problem != null }
                assertEquals(null, diary.problem?.message)
                var most = off(deck, 14.0)
                for (to in listOf(21.25, 5.75)) { main { deck.seek(to) }; until("$name at $to") { deck.status == Deck.Status.playing }; most = maxOf(most, off(deck, 2.0)) }
                println("$name: clicks off by ${"%.2f".format(most * 1000)} ms, length ${main { deck.disc!!.length }}")
                assertTrue(most < 0.03) { "$name is off by $most" }
                assertEquals(26.0, main { deck.disc!!.length!! }, 0.1)
                main { deck.seek(25.0) }
                until("the end is near") { deck.status == Deck.Status.playing }
                hear(RATE * 3 / 2)
                until("$name ends") { diary.lines.last().startsWith("ended") }
                main { deck.release() }
            }
        }
    }

    @Test fun choosesAListAndGoesOnBehindABreak() {
        val one = lists("way1", 8); val two = lists("way2", 8)
        val folder = File(Bench.folder, "ways").apply { mkdirs() }
        for (n in 0..1) { File(one, "part$n.ts").copyTo(File(folder, "a$n.ts"), true); File(two, "part$n.ts").copyTo(File(folder, "b$n.ts"), true) }
        File(folder, "sound.m3u8").writeText("#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\na0.ts\n#EXTINF:4,\na1.ts\n#EXT-X-DISCONTINUITY\n#EXTINF:4,\nb0.ts\n#EXTINF:4,\nb1.ts\n#EXT-X-ENDLIST\n")
        File(folder, "list.m3u8").writeText("#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"One, two\",DEFAULT=YES,URI=\"sound.m3u8\"\n#EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=640x360,CODECS=\"avc1.4d401e,mp4a.40.2\",AUDIO=\"a\"\nnothing.m3u8\n")
        serve(folder).use { site ->
            val diary = Diary()
            val deck = made(diary) { put(disc("${site.address}/list.m3u8")); play() }
            until("ready") { deck.status == Deck.Status.playing || diary.problem != null }
            assertEquals(null, diary.problem?.message)
            assertEquals(16.0, main { deck.disc!!.length!! }, 0.01)
            val most = off(deck, 15.0)
            println("behind a break: off by ${"%.1f".format(most * 1000)} ms")
            assertTrue(most < 0.05)
            main { deck.seek(12.25) }
            until("there") { deck.status == Deck.Status.playing }
            assertTrue(off(deck, 2.0) < 0.05)
        }
    }

    @Test fun playsWhatNeverEnds() {
        val folder = lists("live", 40)
        val parts = AtomicInteger(4)
        Bench.Site { ex, path ->
            if (path.endsWith("m3u8")) { val last = parts.getAndIncrement().coerceAtMost(9); send(ex, "#EXTM3U\n#EXT-X-TARGETDURATION:1\n#EXT-X-MEDIA-SEQUENCE:${last - 4}\n${(last - 4 until last).joinToString("") { "#EXTINF:4,\npart$it.ts\n" }}".toByteArray(), "application/x-mpegurl") }
            else send(ex, File(folder, path.substringAfterLast('/')).readBytes())
        }.use { site ->
            val diary = Diary()
            val deck = made(diary) { put(disc("${site.address}/list.m3u8", live = true)); play() }
            until("ready") { deck.status == Deck.Status.playing || diary.problem != null }
            assertEquals(null, diary.problem?.message)
            assertEquals(null, main { deck.disc!!.length })
            val all = hear(RATE * 16).side()
            assertEquals(16.0, main { deck.time }, 0.01)
            // The clicks go on in the same beat, from one part to the next.
            val found = ArrayList<Int>(); var n = 0
            while (n < all.size) { if (abs(all[n]) > 0.25) { found += n; n += RATE / 4 } else n++ }
            assertTrue(found.size in 31..33 && found.zipWithNext().all { (a, b) -> abs(b - a - RATE / 2) < 100 }) { "$found" }
        }
    }

    @Test fun listensToTheRadio() {
        val song = packed(clicks("radio.wav", 30), "radio.mp3", "-c:a", "libmp3lame", "-b:a", "128k").readBytes()
        val calls = AtomicInteger()
        Bench.Site { ex, path ->
            if (path == "/list.pls") { send(ex, "[playlist]\nFile1=http://${ex.requestHeaders.getFirst("Host")}/air\n".toByteArray(), "audio/x-scpls"); return@Site }
            assertEquals("1", ex.requestHeaders.getFirst("Icy-MetaData"))
            val call = calls.incrementAndGet()
            ex.responseHeaders.add("Content-Type", "audio/mpeg"); ex.responseHeaders.add("icy-metaint", "8000"); ex.sendResponseHeaders(200, 0)
            var at = 0
            // The first connection only lasts for ten seconds.
            for (n in 0 until if (call == 1) 20 else 40) {
                ex.responseBody.write(song, at, 8000); at += 8000
                val words = when (n) { 0 -> "StreamTitle='Paper Boats - Glasshouse';StreamUrl='';"; 10 -> "StreamTitle='Ada Quinn - It's £5 $call';"; else -> "" }.toByteArray(if (call == 1) Charsets.ISO_8859_1 else Charsets.UTF_8)
                ex.responseBody.write((words.size + 15) / 16); ex.responseBody.write(words.copyOf((words.size + 15) / 16 * 16))
            }
            ex.responseBody.flush()
        }.use { site ->
            val diary = Diary()
            val deck = made(diary) { put(disc("${site.address}/list.pls", live = true)); play() }
            until("ready") { deck.status == Deck.Status.playing || diary.problem != null }
            assertEquals(null, diary.problem?.message)
            until("the second title") { deck.screen.mediaMetadata.title.toString().startsWith("Ada Quinn - It's £5") }
            hear(RATE * 20)
            assertEquals(20.0, main { deck.time }, 0.01)
            assertEquals(null, main { deck.disc!!.length })
            assertTrue(calls.get() >= 2)
            main { deck.seek(3.0) }
            hear(4800)
            assertEquals(20.1, main { deck.time }, 0.01)
        }
    }

    @Test fun refusesWhatItCantDo() {
        val diary = Diary()
        made(diary) { put(disc("http://127.0.0.1:1/film.mpd")); play() }
        until("the news") { diary.problem != null }
        assertEquals("This PC can't play this kind of sound.", diary.problem!!.message)
    }
}

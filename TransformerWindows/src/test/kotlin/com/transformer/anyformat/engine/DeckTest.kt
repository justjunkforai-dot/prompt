package com.transformer.anyformat.engine

import com.transformer.anyformat.engine.Bench.RATE
import com.transformer.anyformat.engine.Bench.disc
import com.transformer.anyformat.engine.Bench.hear
import com.transformer.anyformat.engine.Bench.main
import com.transformer.anyformat.engine.Bench.noise
import com.transformer.anyformat.engine.Bench.packed
import com.transformer.anyformat.engine.Bench.settle
import com.transformer.anyformat.engine.Bench.side
import com.transformer.anyformat.engine.Bench.tone
import com.transformer.anyformat.engine.Bench.until
import com.transformer.anyformat.engine.Bench.wave
import com.transformer.anyformat.music.Deck
import com.transformer.anyformat.music.PcDeck
import com.transformer.anyformat.music.Speaker
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class DeckTest {
    private val decks = ArrayList<PcDeck>()
    private fun made(diary: Diary = Diary(), work: PcDeck.() -> Unit) = deck(diary, work).also { decks += it }
    @BeforeEach fun quiet() = Bench.manual()
    @AfterEach fun away() { main { decks.forEach { it.release() } } }

    private fun assertSame(expected: (Int, Int) -> Double, heard: FloatArray, from: Int, to: Int, offset: Int, what: String) {
        for (n in from until to) for (c in 0..1) {
            val right = Math.round(expected(c, n + offset) * 32768) / 32768f
            if (abs(right - heard[n * 2 + c]) > 1e-6f) throw AssertionError("$what: frame $n side $c is ${heard[n * 2 + c]} and not $right")
        }
    }

    @Test fun joinsSongsToTheSample() {
        val lengths = listOf(47_923, 61_007, 33_333)
        val songs = lengths.mapIndexed { n, frames -> wave("join$n.wav", frames, value = noise(n)) }
        val diary = Diary()
        val deck = made(diary) { advances = true; put(disc(songs[0])); line(disc(songs[1])); line(disc(songs[2])); play() }
        until("ready") { deck.status == Deck.Status.playing }
        val all = hear(lengths.sum() + 5000)
        var at = 0
        for ((n, frames) in lengths.withIndex()) {
            for (i in 0 until frames) for (c in 0..1) {
                val right = Math.round(noise(n)(c, i) * 32768) / 32768f
                if (abs(right - all[(at + i) * 2 + c]) > 1e-6f) throw AssertionError("song $n, frame $i, side $c: ${all[(at + i) * 2 + c]} and not $right")
            }
            at += frames
        }
        for (i in at * 2 until all.size) assertEquals(0f, all[i])
        until("the end") { diary.lines.lastOrNull() == "ended join2.wav" }
        assertEquals(listOf("ready join0.wav", "ended join0.wav", "ready join1.wav", "arrived join1.wav", "ended join1.wav", "ready join2.wav", "arrived join2.wav", "ended join2.wav"), diary.lines)
        assertEquals(Deck.Status.paused, main { deck.status })
        assertEquals(lengths[2] / RATE.toDouble(), main { deck.time }, 0.001)
    }

    /** What follows can't be played. The song before it doesn't suffer from that, and it's told when it's over. */
    @Test fun aBrokenOneNextDoesNotStopThisOne() {
        val good = wave("good.wav", 40_000, value = noise(3)); val bad = File(Bench.folder, "bad.mp3").apply { writeBytes(ByteArray(5000) { (it * 7).toByte() }) }
        val diary = Diary()
        val first = disc(good); val second = disc(bad)
        val deck = made(diary) { advances = true; put(first); line(second); play() }
        until("ready") { deck.status == Deck.Status.playing }
        val all = hear(24_000)
        assertTrue(all.any { abs(it) > 0.1f })
        // From here on it can't know whether there's more, so this takes what there is.
        var rest = 0
        fun on() { val part = FloatArray(960); Speaker.mix(part, 480); if (part.any { it != 0f }) rest += 480 }
        until("the news") { on(); diary.lines.any { "broke ${second.tune.title}" in it } }
        assertTrue(rest in 15_360..16_320) { "$rest of 16000 frames were still heard" }
        assertTrue(main { deck.disc } === first && diary.changes.last() == Deck.Status.playing) { "${diary.lines} ${diary.changes}" }
        main { deck.drop(second) }
        until("its end: ${diary.lines}") { on(); "ended ${first.tune.title}" in diary.lines }
        assertEquals(1, diary.lines.count { it == "ended ${first.tune.title}" })
    }

    @Test fun joinsWhatWasPacked() {
        // One long tone, cut in two at an odd place. Where the parts meet, nobody should be able to tell.
        val cut = 100_123; val total = 200_000; val pitch = 331.0
        for ((ending, how) in listOf("flac" to emptyList(), "wav" to emptyList(), "opus" to listOf("-c:a", "libopus", "-b:a", "192k"), "mp3" to listOf("-c:a", "libmp3lame", "-b:a", "320k"), "m4a" to listOf("-c:a", "aac", "-b:a", "256k"))) {
            val parts = listOf(0 to cut, cut to total).mapIndexed { n, (from, to) -> val raw = wave("part$n.wav", to - from, value = tone(pitch, from = from)); if (ending == "wav") raw else packed(raw, "part$n.$ending", *how.toTypedArray()) }
            val diary = Diary()
            val deck = made(diary) { advances = true; put(disc(parts[0])); line(disc(parts[1])); play() }
            until("$ending ready") { deck.status == Deck.Status.playing }
            val all = hear(total + 12_000).side()
            // Kinds that lose something change the beginning and the end of a piece a little. A gap or a jump would be much worse than that.
            val (error, place) = worst(all, pitch, cut - 3000, cut + 3000)
            val end = all.indexOfLast { abs(it) > 0.002 } + 1
            println("$ending: at the seam off by ${"%.4f".format(error)} (frame ${place - cut}), ends ${end - total} frames late")
            // FFmpeg writes the length of an m4a in thousandths of a second. Up to 48 frames of silence are left of that.
            if (ending != "m4a") assertTrue(error < when (ending) { "flac", "wav" -> 0.0001; else -> 0.05 }) { "$ending: off by $error at ${place - cut}" }
            assertTrue(abs(end - total) < if (ending == "m4a") 96 else 2) { "$ending ends ${end - total} frames late" }
            main { deck.release() }
        }
    }
    private fun worst(all: FloatArray, pitch: Double, from: Int, to: Int): Pair<Double, Int> {
        var worst = 0.0; var place = 0
        for (n in from until to) { val e = abs(all[n] - 0.4 * sin(2 * PI * pitch * n / RATE)); if (e > worst) { worst = e; place = n } }
        return worst to place
    }

    @Test fun joinsSongsOfAnotherRate() {
        val cut = 44_103; val total = 100_000; val pitch = 331.0
        val songs = listOf(0 to cut, cut to total).mapIndexed { n, (from, to) -> wave("rate$n.wav", to - from, 44100, value = tone(pitch, 44100, from)) }
        val deck = made { advances = true; put(disc(songs[0])); line(disc(songs[1])); play() }
        until("ready") { deck.status == Deck.Status.playing }
        val frames = (total * 48000L / 44100).toInt()
        val all = hear(frames + 4000).side()
        val (error, place) = worst(all, pitch, 200, frames - 200)
        assertTrue(error < 0.0005) { "off by $error at $place of $frames" }
        assertTrue(abs(all.indexOfLast { abs(it) > 0.002 } - frames) < 60)
    }

    /** Windows ends paths after 260 letters, unless it's asked in the right way. */
    @Test fun playsFromDeepFolders() {
        val raw = wave("deep.wav", RATE * 2, value = noise(4))
        val folder = (1..9).fold(Bench.folder) { at, n -> File(at, "$n ordentlich benannter Ordner 日本 😀") }.apply { mkdirs() }
        val file = raw.copyTo(File(folder, "Lied ä 日本 😀.wav"))
        assertTrue(file.path.length > 300)
        val deck = made { put(disc(file)); play() }
        until("ready") { deck.status == Deck.Status.playing }
        val all = hear(RATE)
        assertTrue(all.any { abs(it) > 0.1f })
        assertEquals(1.0, main { deck.time }, 0.001)
        assertEquals("PCM", com.transformer.anyformat.music.About.of(file.path)!!.sound()!!.codec)
    }

    @Test fun findsPlacesToTheSample() {
        val frames = RATE * 6
        val raw = wave("seek.wav", frames, value = noise(9))
        val flac = packed(raw, "seek.flac")
        for (file in listOf(raw, flac)) {
            val diary = Diary()
            val deck = made(diary) { put(disc(file)); play() }
            until("ready") { deck.status == Deck.Status.playing }
            hear(3000)
            for (to in listOf(1.234567, 4.5, 0.0, 0.01, 5.9, 3.3333)) {
                main { deck.seek(to) }
                assertEquals(to, main { deck.time }, 1e-9)
                until("$to") { deck.status == Deck.Status.playing }
                val all = hear(4000)
                // The first moment comes up softly, and the last one before it goes out.
                val start = (to * RATE).let { Math.rint(it).toInt() }
                val gone = (0..1000).firstOrNull { gone -> (0 until 200).all { n -> val i = gone + 1000 + n; i + start - gone < frames && abs(all[i * 2] - Math.round(noise(9)(0, i + start - gone) * 32768) / 32768f) < 1e-5 } }
                assertTrue(gone != null) { "${file.name} at $to: that's another place" }
                assertEquals(to + (4000 - gone!!) / RATE.toDouble(), main { deck.time }, 0.0001)
            }
            main { deck.release() }
        }
    }

    @Test fun findsPlacesInWhatWasPacked() {
        // Its loudness tells where it is: a hum with a click every half second.
        val raw = wave("clicks.wav", RATE * 20) { _, n -> if (n % (RATE / 2) < 48) 0.8 * sin(n * 0.9) else 0.02 * sin(n * 0.05) }
        for ((ending, how) in listOf("mp3" to listOf("-c:a", "libmp3lame", "-b:a", "192k"), "m4a" to listOf("-c:a", "aac", "-b:a", "192k"), "opus" to listOf("-c:a", "libopus"), "aac" to listOf("-c:a", "aac"))) {
            val file = packed(raw, "clicks.$ending", *how.toTypedArray())
            val deck = made { put(disc(file)); play() }
            until("$ending ready") { deck.status == Deck.Status.playing }
            var most = 0.0
            for (to in listOf(12.75, 3.25, 17.25, 0.75)) {
                main { deck.seek(to) }
                until("$to") { deck.status == Deck.Status.playing }
                val all = hear(RATE / 2).side()
                val from = main { deck.time } - 0.5
                val click = all.indices.first { it > 800 && abs(all[it]) > 0.3 } / RATE.toDouble() + from
                val off = click - Math.round(click * 2) / 2.0
                most = max(most, abs(off))
            }
            println("$ending: finds places to ${"%.2f".format(most * 1000)} ms")
            assertTrue(most < if (ending == "aac") 0.06 else 0.003) { "$ending is off by $most s" }
            main { deck.release() }
        }
    }

    @Test fun changesTheSpeedButNotThePitch() {
        val pitch = 440.0
        val song = wave("speed.wav", RATE * 20, value = tone(pitch))
        for (speed in listOf(0.5f, 0.8f, 1.25f, 1.5f, 2f)) {
            val deck = made { put(disc(song)); this.speed = speed; play() }
            until("ready") { deck.status == Deck.Status.playing }
            hear(RATE / 2)
            val before = main { deck.time }
            val all = hear(RATE * 2).side()
            assertEquals(speed * 2.0, main { deck.time } - before, 0.02, "seconds at $speed")
            // How much of it is this tone, and how even it is.
            var a = 0.0; var b = 0.0; var power = 0.0; var crossings = 0
            for (n in all.indices) { power += all[n] * all[n].toDouble(); if (n > 0 && all[n - 1] < 0 && all[n] >= 0) crossings++ }
            for (n in 0 until 4800) { a += all[n] * cos(2 * PI * pitch * n / RATE); b += all[n] * sin(2 * PI * pitch * n / RATE) }
            assertEquals(pitch, crossings / 2.0, 1.5, "pitch at $speed")
            assertEquals(0.4 / sqrt(2.0), sqrt(power / all.size), 0.01, "loudness at $speed")
            assertTrue(sqrt(a * a + b * b) * 2 / 4800 > 0.36) { "it isn't a clean tone at $speed" }
            val jump = (1 until all.size).maxOf { abs(all[it] - all[it - 1]) }
            assertTrue(jump < 0.4 * 2 * PI * pitch / RATE * 1.5) { "it clicks at $speed: $jump" }
            main { deck.release() }
        }
    }
    @Test fun changesTheSpeedOnTheWay() {
        val song = wave("pace.wav", RATE * 12, value = tone(317.0))
        val next = wave("pace2.wav", RATE * 3, value = tone(317.0))
        val diary = Diary()
        val deck = made(diary) { advances = true; put(disc(song)); line(disc(next)); play() }
        until("ready") { deck.status == Deck.Status.playing }
        var place = 0.0
        for (speed in listOf(1f, 1.3f, 0.7f, 1f, 2f)) {
            main { deck.speed = speed }
            var last = 0f; var jump = 0f
            hear(RATE).side().forEachIndexed { n, it -> if (n > 0) jump = max(jump, abs(it - last)); last = it }
            assertTrue(jump < 0.035) { "clicks at $speed: $jump" }
            place += speed
            assertEquals(place, main { deck.time }, 0.03)
        }
        hear(RATE * 3 + RATE / 2 + 24_000)
        until("the end") { "arrived pace2.wav" in diary.lines }
    }

    @Test fun fadesFromOneDeckToTheOther() {
        val one = wave("one.wav", RATE * 4, value = noise(1)); val two = wave("two.wav", RATE * 4, value = noise(2))
        val a = made { put(disc(one)); play() }; val b = made { volume = 0f; put(disc(two)); pause() }
        until("both") { a.status == Deck.Status.playing }
        hear(RATE)
        main { b.play() }
        until("the second") { b.status == Deck.Status.playing }
        val fade = RATE / 480
        for (n in 0..fade) { main { a.volume = cos(n * PI / 2 / fade).toFloat(); b.volume = sin(n * PI / 2 / fade).toFloat() }; hear(480) }
        main { a.volume = 0f; b.volume = 1f }
        hear(RATE / 2)
        main { a.pause() }
        val start = Math.round(main { b.time } * RATE).toInt()
        val all = hear(RATE)
        assertSame(noise(2), all, 1000, RATE, start, "after the change")
    }

    @Test fun startsAndStopsWithoutClicks() {
        val song = wave("low.wav", RATE * 20, value = tone(60.0, from = 200, loud = 0.8))
        val deck = made { put(disc(song)); play() }
        until("ready") { deck.status == Deck.Status.playing }
        hear(RATE)
        var last = 0f; var jump = 0f; var first = true
        repeat(30) { n ->
            main { if (n % 2 == 0) deck.pause() else deck.play() }
            if (n == 20) main { deck.volume = 0.2f }
            if (n == 25) { main { deck.seek(7.0) }; Thread.sleep(80) }
            for (x in hear(480 * 5 + n * 7).side()) { if (!first) jump = max(jump, abs(x - last)); last = x; first = false }
        }
        assertTrue(jump < 0.02) { "it clicks: $jump" }
        main { deck.pause() }
        val silent = hear(4800)
        assertTrue(silent.takeLast(4000).all { it == 0f })
        val time = main { deck.time }
        hear(4800)
        assertEquals(time, main { deck.time }, 1e-9)
    }

    @Test fun stopsAtTheEndOfASongAndGoesOnFromThere() {
        val songs = (0..1).map { wave("stop$it.wav", RATE, value = noise(20 + it)) }
        val diary = Diary()
        val discs = songs.map { disc(it) }
        val deck = made(diary) { put(discs[0]); line(discs[1]); play() }
        until("ready") { deck.status == Deck.Status.playing }
        assertSame(noise(20), hear(RATE + 9600), 0, RATE, 0, "the first")
        until("ended") { "ended stop0.wav" in diary.lines }
        assertEquals(listOf("ready stop0.wav", "ended stop0.wav"), diary.lines)
        assertTrue(main { deck.disc === discs[0] && deck.status == Deck.Status.paused })
        main { deck.step(); deck.play() }
        assertTrue(main { deck.disc === discs[1] })
        until("the second") { deck.status == Deck.Status.playing }
        assertSame(noise(21), hear(RATE + 4800), 0, RATE, 0, "the second")
        until("ended") { diary.lines.last() == "ended stop1.wav" }
        assertEquals(1, diary.lines.count { it == "ended stop1.wav" })
    }

    @Test fun cutsTheSilenceOffAtTheEnd() {
        val songs = listOf(wave("cut0.wav", RATE * 3, value = noise(30)), wave("cut1.wav", RATE, value = noise(31)))
        val diary = Diary()
        val first = disc(songs[0]).apply { cut = 1.5 }
        val deck = made(diary) { advances = true; put(first); line(disc(songs[1])); play() }
        until("ready") { deck.status == Deck.Status.playing }
        val all = hear(RATE * 5 / 2)
        assertSame(noise(30), all, 0, RATE * 3 / 2, 0, "up to the cut")
        assertSame(noise(31), all, RATE * 3 / 2, RATE * 5 / 2, -RATE * 3 / 2, "after it")
        until("arrived") { "arrived cut1.wav" in diary.lines }
    }

    @Test fun takesTheNextOneOffAgain() {
        val songs = (0..2).map { wave("off$it.wav", RATE / 2, value = noise(40 + it)) }
        val discs = songs.map { disc(it) }
        val deck = made { advances = true; put(discs[0]); line(discs[1]); play() }
        until("ready") { deck.status == Deck.Status.playing }
        hear(4800)
        settle(200)  // the second one is in the ring by now
        main { deck.drop(discs[1]); deck.line(discs[2]) }
        settle(100)
        val all = hear(RATE)
        assertSame(noise(40), all, 0, RATE / 2 - 4800, 4800, "the first")
        assertSame(noise(42), all, RATE / 2 - 4800, RATE - 4800, 4800 - RATE / 2, "the third")
        until("arrived") { deck.disc === discs[2] }
    }

    @Test fun saysWhatIsWrong() {
        val noise = File(Bench.folder, "broken.mp3").apply { writeBytes(ByteArray(50_000) { (it * 7919 shr 3).toByte() }) }
        val empty = File(Bench.folder, "empty.flac").apply { writeBytes(ByteArray(0)) }
        val text = File(Bench.folder, "text.wav").apply { writeText("This isn't a song.") }
        for ((file, words) in listOf(noise to "This PC can't play this kind of sound.", empty to "This PC can't play this kind of sound.", text to "This PC can't play this kind of sound.", File(Bench.folder, "gone.wav") to "The file isn't there any more.")) {
            val diary = Diary()
            val deck = made(diary) { put(disc(file)); play() }
            until(file.name) { diary.problem != null }
            assertEquals(words, diary.problem!!.message, file.name)
            assertEquals(Deck.Status.paused, main { deck.status })
            assertEquals(1, diary.lines.size)
            main { deck.release() }
        }
    }
    @Test fun survivesAScratchInAFile() {
        val whole = packed(wave("whole.wav", RATE * 10, value = tone(440.0)), "scratch.mp3", "-c:a", "libmp3lame", "-b:a", "192k")
        val bytes = whole.readBytes()
        for (n in bytes.size / 2 until bytes.size / 2 + 6000) bytes[n] = (n * 31).toByte()
        val file = File(Bench.folder, "scratched.mp3").apply { writeBytes(bytes) }
        val diary = Diary()
        val deck = made(diary) { put(disc(file)); play() }
        until("ready") { deck.status == Deck.Status.playing }
        val all = hear(RATE * 10).side()
        assertEquals(null, diary.problem)
        assertTrue(all.slice(RATE * 8 until RATE * 9).maxOf { abs(it) } > 0.3f)
        // Cut off in the middle: it ends there.
        val half = File(Bench.folder, "half.mp3").apply { writeBytes(whole.readBytes().copyOf(bytes.size / 2)) }
        val second = Diary()
        val other = made(second) { put(disc(half)); play() }
        until("ready") { other.status == Deck.Status.playing }
        hear(RATE * 6)
        until("the end") { second.lines.last() == "ended half.mp3" }
    }

    @Test fun knowsWhatItPlays() {
        val raw = wave("kind.wav", RATE, 44100, value = tone(440.0))
        for ((ending, how, codec) in listOf(Triple("flac", listOf(), "FLAC"), Triple("mp3", listOf("-c:a", "libmp3lame", "-b:a", "192k"), "MP3"), Triple("m4a", listOf("-c:a", "aac", "-b:a", "128k"), "AAC"), Triple("opus", listOf("-c:a", "libopus"), "Opus"))) {
            val file = packed(raw, "kind.$ending", *how.toTypedArray())
            val deck = made { put(disc(file)) }
            until("known") { deck.kind != null }
            val kind = main { deck.kind }!!
            println("$ending: $kind")
            assertEquals(codec, kind.codec); assertEquals(2, kind.channels)
            assertEquals(if (ending == "opus") 48000 else 44100, kind.rate)
            if (ending == "mp3") assertEquals(192, kind.bitrate)
            until("measured") { deck.disc!!.length != null }
            assertEquals(RATE / 44100.0, main { deck.disc!!.length!! }, 0.06)
            main { deck.release() }
        }
    }
}

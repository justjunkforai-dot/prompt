package com.transformer.anyformat.engine

import com.transformer.anyformat.engine.Bench.RATE
import com.transformer.anyformat.engine.Bench.disc
import com.transformer.anyformat.engine.Bench.main
import com.transformer.anyformat.engine.Bench.noise
import com.transformer.anyformat.engine.Bench.packed
import com.transformer.anyformat.engine.Bench.tone
import com.transformer.anyformat.engine.Bench.until
import com.transformer.anyformat.engine.Bench.wave
import com.transformer.anyformat.music.Deck
import com.transformer.anyformat.music.PcDeck
import com.transformer.anyformat.music.Speaker
import com.transformer.anyformat.pc.Movie
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max
import kotlin.random.Random
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** With a clock that runs by itself, everything at once, and again and again. */
class ManyTest {
    private val decks = ArrayList<PcDeck>()
    @AfterEach fun away() { main { decks.forEach { it.release() } } }

    /** Megabytes that this process has in use, Java's own ones included. */
    private fun memory() = File("/proc/self/status").takeIf { it.exists() }?.readLines()?.first { it.startsWith("VmRSS") }?.filter { it.isDigit() }?.toInt()?.div(1024) ?: 0
    private fun workers() = Thread.getAllStackTraces().keys.filter { it.name in setOf("Feed", "Voice", "Picture") && it.isAlive }.map { it.name }

    /** A loudspeaker that takes what's there, [pace] times as fast as a real one. */
    private fun <T> playing(pace: Int = 8, work: () -> T): T {
        Bench.manual()
        val goes = AtomicBoolean(true)
        val speaker = thread(isDaemon = true) { val part = FloatArray(960); while (goes.get()) { repeat(pace) { Speaker.mix(part, 480) }; Thread.sleep(10) } }
        try { return work() } finally { goes.set(false); speaker.join() }
    }

    @Test fun keepsTimeWithoutADevice() {
        Speaker.manual(0, 0)
        val song = wave("time.wav", RATE * 30, value = tone(200.0))
        val deck = deck { put(disc(song)); play() }.also { decks += it }
        until("sound") { deck.time > 0.1 }
        val device = Speaker.device()
        println("CHECKED the loudspeaker: $device")
        assertTrue(device.isOn && device.rate > 0)
        val begin = System.nanoTime(); val from = main { deck.time }
        var last = from; var most = 0.0; var asked = 0
        while (System.nanoTime() - begin < 4e9) {
            Thread.sleep(4)
            val (time, now) = main { deck.time to System.nanoTime() }
            assertTrue(time >= last) { "time goes back from $last to $time" }
            last = time
            most = max(most, abs(time - from - (now - begin) / 1e9))
            asked++
        }
        println("CHECKED the time is off by at most ${"%.1f".format(most * 1000)} ms in 4 s, asked $asked times")
        assertTrue(most < 0.03)
        // It sleeps, and it wakes up again.
        main { deck.pause() }
        until("sleep") { !Speaker.device().isOn }
        val at = main { deck.time }
        Thread.sleep(300)
        assertEquals(at, main { deck.time }, 1e-9)
        main { deck.play() }
        until("sound") { deck.time > at + 0.2 }
        main { deck.pause() }
        Bench.manual()
    }

    @Test fun survivesTwoHundredThings() {
        val songs = listOf(wave("m0.wav", RATE * 3, value = noise(1)), wave("m1.wav", RATE, 44100, value = tone(440.0)), packed(wave("m2.wav", RATE * 5, value = tone(300.0)), "m2.mp3", "-c:a", "libmp3lame"), packed(wave("m3.wav", RATE * 4, 44100, value = tone(300.0)), "m3.m4a", "-c:a", "aac"),
            packed(wave("m4.wav", RATE * 4, value = tone(200.0)), "m4.opus", "-c:a", "libopus"), File(Bench.folder, "m5.mp3").apply { writeBytes(ByteArray(9000) { (it * 31).toByte() }) }, File(Bench.folder, "m6-gone.flac"), Bench.film("m7.mp4", 60, sound = wave("m7.wav", RATE * 2, value = tone(500.0))))
        val random = Random(4711)
        playing {
            val two = List(2) { deck().also { decks += it } }
            var before = 0
            repeat(4) { round ->
                repeat(200) { n ->
                    val deck = two[random.nextInt(2)]
                    fun one() = songs[random.nextInt(songs.size)].let { disc(it, shows = it.name == "m7.mp4") }
                    val began = System.nanoTime()
                    main {
                        when (random.nextInt(14)) {
                            0, 1 -> deck.put(one(), if (random.nextBoolean()) 0.0 else random.nextDouble(5.0))
                            2, 3 -> deck.line(one())
                            4, 5 -> deck.play()
                            6 -> deck.pause()
                            7, 8 -> deck.seek(random.nextDouble(6.0))
                            9 -> deck.step()
                            10 -> deck.advances = random.nextBoolean()
                            11 -> deck.speed = listOf(0.5f, 1f, 1f, 1.5f, 2f).random(random)
                            12 -> { deck.volume = random.nextFloat(); deck.disc?.let { if (random.nextInt(3) == 0) deck.drop(it) } }
                            else -> if (random.nextInt(4) == 0) deck.clear()
                        }
                        deck.time; deck.status; deck.kind
                    }
                    val took = (System.nanoTime() - began) / 1e6
                    assertTrue(took < 400) { "the main thread was held up for $took ms" }
                    if (random.nextInt(3) == 0) Thread.sleep(random.nextLong(40))
                }
                main { two.forEach { it.clear() } }
                until("readers gone") { "Feed" !in workers() && "Picture" !in workers() }
                System.gc()
                val now = memory()
                println("round $round: $now MB")
                if (round == 0) before = now
                if (round == 3) assertTrue(now - before < 60) { "it grew from $before to $now MB" }
            }
            // It still plays.
            val deck = two[0]
            main { deck.speed = 1f; deck.volume = 1f; deck.put(disc(songs[0])); deck.play() }
            until("sound") { deck.time > 0.5 }
        }
    }

    @Test fun startsAndStopsAtOnce() {
        val song = wave("race.wav", RATE, value = noise(3))
        playing {
            repeat(150) { n -> main { val deck = PcDeck(); deck.put(disc(song)); deck.play(); if (n % 3 == 0) deck.seek(0.5); if (n % 5 == 0) deck.pause(); deck.release(); deck.play(); deck.seek(1.0); deck.time } }
            val more = List(40) { deck { put(disc(song)); play() } }
            until("all") { more.take(30).all { it.status == Deck.Status.playing } || more.first().time > 0 }
            main { more.forEach { it.release() } }
            until("nobody is left") { workers().isEmpty() }
        }
    }

    @Test fun opensAndClosesFilms() {
        val film = Bench.film("many.mp4", 120, sound = wave("many.wav", RATE * 5, value = tone(500.0)))
        playing(1) {
            var before = 0
            repeat(5) { round ->
                repeat(12) { n -> val movie = main { Movie(film).apply { play() } }; if (n % 3 != 0) until("picture") { movie.show!!.look(); movie.hasPicture }; main { movie.scrub(3.0); movie.release() } }
                until("nobody is left") { workers().isEmpty() }
                Thread.sleep(1700); main {}
                System.gc()
                println("round $round: ${memory()} MB")
                if (round == 1) before = memory()
            }
            assertTrue(memory() - before < 60) { "it grew from $before to ${memory()} MB" }
        }
    }
}

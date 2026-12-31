package com.transformer.anyformat.engine

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.transformer.anyformat.engine.Bench.RATE
import com.transformer.anyformat.engine.Bench.disc
import com.transformer.anyformat.engine.Bench.ffmpeg
import com.transformer.anyformat.engine.Bench.film
import com.transformer.anyformat.engine.Bench.hear
import com.transformer.anyformat.engine.Bench.main
import com.transformer.anyformat.engine.Bench.number
import com.transformer.anyformat.engine.Bench.send
import com.transformer.anyformat.engine.Bench.side
import com.transformer.anyformat.engine.Bench.tone
import com.transformer.anyformat.engine.Bench.until
import com.transformer.anyformat.engine.Bench.wave
import com.transformer.anyformat.music.Deck
import com.transformer.anyformat.music.PcDeck
import com.transformer.anyformat.music.Speaker
import com.transformer.anyformat.pc.Movie
import com.transformer.anyformat.pc.MovieView
import com.transformer.anyformat.pc.Show
import com.transformer.anyformat.pc.Tags
import com.transformer.anyformat.pc.facts
import com.transformer.anyformat.pc.frameAt
import java.io.File
import kotlin.math.abs
import kotlin.math.floor
import org.jetbrains.skia.Bitmap
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class FilmTest {
    private val movies = ArrayList<Movie>()
    private val decks = ArrayList<PcDeck>()
    private fun movie(file: File, subtitles: List<File> = emptyList()) = main { Movie(file, subtitles) }.also { movies += it }
    @BeforeEach fun quiet() = Bench.manual()
    @AfterEach fun away() { main { movies.forEach { it.release() }; decks.forEach { it.release() } } }

    private fun seen(show: Show): Int { main { show.look() }; return number(main { show.still() }!!) }
    /** Plays for a while and looks at every step whether the picture is the one that belongs to the sound. */
    private fun follows(show: Show, pace: Int, seconds: Double, off: Double = 0.0, place: () -> Double): Int {
        var wrong = 0
        val pictures = HashSet<Int>()
        hear((seconds * RATE).toInt(), step = 480) {
            Thread.sleep(2)
            val number = seen(show)
            val time = main { place() } - off
            pictures += number
            // What's drawn now is seen a moment later, so it may be the next one already.
            if (number != floor(time * pace + 0.001).toInt() && number != floor((time + 0.016) * pace).toInt()) wrong++
        }
        println("${pictures.size} pictures in $seconds s, $wrong times another one than expected, ${main { show.late }} late")
        return wrong
    }

    @Test fun showsThePictureThatBelongsToTheSound() {
        for ((name, how) in listOf("sync.mp4" to arrayOf("-c:v", "libx264", "-g", "50", "-c:a", "aac"), "sync.mkv" to arrayOf("-c:v", "mpeg4", "-q:v", "3", "-bf", "2", "-c:a", "libopus"), "sync.webm" to arrayOf("-c:v", "libvpx-vp9", "-cpu-used", "8", "-c:a", "libopus"))) {
            val file = film(name, 250, sound = wave("$name.wav", RATE * 10, value = tone(300.0)), how = how)
            val movie = movie(file)
            until("$name opens") { !movie.isWaiting }
            main { movie.look() }
            assertEquals(null, movie.error)
            assertEquals(10.0, main { movie.duration }, 0.1)
            assertEquals(0, seen(movie.show!!))
            assertEquals(IntSize(384, 216), main { movie.size })
            assertTrue(main { !movie.isPlaying && movie.hasPicture })
            main { movie.play() }
            assertTrue(follows(movie.show!!, 25, 3.0) { movie.position } < 8)
            for (to in listOf(7.33, 1.21, 9.9, 0.0, 4.96)) {
                main { movie.seek(to) }
                assertEquals(to, main { movie.position }, 1e-9)
                until("$name at $to") { !movie.isWaiting }
                assertEquals(floor(to * 25 + 0.001).toInt(), seen(movie.show!!), "$name at $to")
            }
            main { movie.speed = 2f }
            assertTrue(follows(movie.show!!, 25, 1.5) { movie.position } < 15)
            assertEquals(4.96 + 3, main { movie.position }, 0.06)
            hear(RATE * 2)
            until("the end") { movie.hasEnded }
            assertTrue(main { !movie.isPlaying && !movie.wantsToPlay && movie.position == movie.duration })
            main { movie.speed = 1f; movie.play() }
            until("again") { movie.isPlaying }
            assertTrue(main { movie.position } < 0.1)
            main { movie.release() }
        }
    }

    @Test fun showsFilmsWithoutSound() {
        val movie = movie(film("silent.mp4", 100))
        until("opens") { !movie.isWaiting }
        main { movie.play() }
        assertTrue(follows(movie.show!!, 25, 2.0) { movie.position } < 5)
        hear(RATE * 2 + 9600)
        until("the end") { movie.hasEnded }
    }

    @Test fun showsWhatIsStillThereWhenTheSoundEnds() {
        val movie = movie(film("short.mp4", 100, sound = wave("short.wav", RATE, value = tone(300.0))))
        until("opens") { !movie.isWaiting }
        main { movie.play() }
        assertTrue(follows(movie.show!!, 25, 3.5) { movie.position } < 8)
        assertEquals(3.5, main { movie.position }, 0.02)
        hear(RATE * 3 / 4)
        until("the end") { movie.hasEnded }
    }

    @Test fun dragsTheBarFluently() {
        val movie = movie(film("drag.mp4", 500, how = arrayOf("-c:v", "libx264", "-g", "125")))
        until("opens") { !movie.isWaiting }
        var worst = 0.0
        for (n in 0 until 120) {
            val began = System.nanoTime()
            main { movie.scrub(n / 120.0 * 19); movie.show!!.look() }
            worst = maxOf(worst, (System.nanoTime() - began) / 1e6)
            Thread.sleep(8)
        }
        main { movie.seek(13.0) }
        until("there") { !movie.isWaiting }
        assertEquals(325, seen(movie.show!!))
        println("the main thread was busy for at most ${"%.1f".format(worst)} ms")
        assertTrue(worst < 60)
    }

    // MARK: Colours

    private fun colour(name: String, y: Int, u: Int, v: Int, vararg how: String, bits: Int = 8, width: Int = 128, height: Int = 96, tags: List<String> = emptyList()): File {
        val raw = File(Bench.folder, "$name.yuv")
        fun plane(value: Int, count: Int) = if (bits == 8) ByteArray(count) { value.toByte() } else ByteArray(count * 2) { (if (it % 2 == 0) value and 255 else value shr 8).toByte() }
        raw.outputStream().buffered().use { out -> repeat(10) { out.write(plane(y, width * height)); out.write(plane(u, width * height / 4)); out.write(plane(v, width * height / 4)) } }
        return File(Bench.folder, name).also { ffmpeg("-f", "rawvideo", "-pix_fmt", if (bits == 8) "yuv420p" else "yuv420p10le", "-s", "${width}x$height", "-r", "10", *tags.toTypedArray(), "-i", raw, *how, it) }
    }
    private fun Bitmap.middle() = getColor(width / 2, height / 2).let { listOf(it shr 16 and 255, it shr 8 and 255, it and 255) }
    private fun near(right: List<Int>, seen: List<Int>, by: Int, what: String) = assertTrue(right.zip(seen).all { (a, b) -> abs(a - b) <= by }) { "$what is $seen and not $right" }

    @Test fun getsTheColoursRight() {
        val x264 = arrayOf("-c:v", "libx264", "-qp", "1"); val hd = listOf("-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709")
        // Red in each of the ways to write it.
        val films = listOf(
            Triple("red709.mp4", colour("red709.mp4", 63, 102, 240, *x264, tags = hd), listOf(255, 0, 0)),
            Triple("red601.mp4", colour("red601.mp4", 81, 90, 240, "-c:v", "libx264", "-qp", "1"), listOf(255, 0, 0)),
            Triple("full.mp4", colour("full.mp4", 54, 99, 255, *x264, tags = hd + listOf("-color_range", "pc")), listOf(255, 0, 0)),
            Triple("deep.mkv", colour("deep.mkv", 63 * 4, 102 * 4, 240 * 4, "-c:v", "ffv1", bits = 10, tags = hd), listOf(255, 0, 0)),
            // Blue has the one of the two colours high and the other one low, the other way round than red.
            Triple("blue.mp4", colour("blue.mp4", 32, 240, 118, *x264, tags = hd), listOf(0, 0, 255)),
            Triple("deepblue.mkv", colour("deepblue.mkv", 32 * 4 + 1, 240 * 4, 118 * 4 + 1, "-c:v", "ffv1", bits = 10, tags = hd), listOf(0, 0, 255)),
            Triple("grey.mp4", colour("grey.mp4", 126, 128, 128, *x264, tags = hd), listOf(128, 128, 128)),
        )
        for (card in listOf(false, true)) for ((name, file, right) in films) {
            Speaker.likeCard(card)
            near(right, frameAt(file, 0.3, 128)!!.middle(), 3, "the still of $name")
            val movie = movie(file)
            until("$name opens") { !movie.isWaiting }
            main { movie.show!!.look() }
            near(right, main { movie.show!!.still() }!!.middle(), 3, "$name (${if (card) "graphics card" else "plain"})")
            main { movie.release() }
        }
        Speaker.likeCard(false)
        // White paper at 203 nits in a bright film is close to white, and its brightest lights are white.
        fun bright(name: String, y: Int) = colour(name, y, 512, 512, "-c:v", "ffv1", bits = 10, tags = listOf("-colorspace", "bt2020nc", "-color_primaries", "bt2020", "-color_trc", "smpte2084"))
        val paper = frameAt(bright("paper.mkv", 64 + (876 * 0.5806).toInt()), 0.0, 128)!!.middle()
        val lamp = frameAt(bright("lamp.mkv", 64 + (876 * 0.7518).toInt()), 0.0, 128)!!.middle()
        val dark = frameAt(bright("dark.mkv", 64 + (876 * 0.2).toInt()), 0.0, 128)!!.middle()
        // The same from a graphics card, with its two numbers side by side.
        Speaker.likeCard(true)
        val movie = movie(File(Bench.folder, "paper.mkv"))
        until("opens") { !movie.isWaiting }
        main { movie.show!!.look() }
        near(paper, main { movie.show!!.still() }!!.middle(), 2, "bright paper from a graphics card")
        Speaker.likeCard(false)
        println("paper $paper, a lamp of 1000 nits $lamp, 2.4 nits $dark")
        assertTrue(paper[0] in 205..245 && lamp[0] in 250..255 && dark[0] in 20..50 && paper.max() - paper.min() < 4)
    }

    @Test fun turnsPicturesUpright() {
        val plain = colour("plain.mp4", 63, 102, 240, "-c:v", "libx264", "-vf", "null", width = 160, height = 96).let { runCatching { it }.getOrNull() }
        assertNotNull(plain)
        val turned = File(Bench.folder, "turned.mp4")
        ffmpeg("-display_rotation", "90", "-i", plain!!, "-c", "copy", turned)
        val wide = File(Bench.folder, "wide.mp4")
        ffmpeg("-i", plain, "-c", "copy", "-aspect", "2:1", wide)
        for ((file, size) in listOf(turned to IntSize(96, 160), wide to IntSize(192, 96))) {
            val movie = movie(file)
            until("opens") { !movie.isWaiting }
            main { movie.show!!.look() }
            assertEquals(size, main { movie.size })
            val still = frameAt(file, 0.2, 80)!!
            assertEquals(80, maxOf(still.width, still.height))
            assertEquals(size.width > size.height, still.width > still.height)
        }
    }

    // MARK: In a window

    @Test fun drawsItselfInAScene() {
        val movie = movie(film("scene.mp4", 200, sound = wave("scene.wav", RATE * 8, value = tone(300.0))))
        until("opens") { !movie.isWaiting }
        val scene = main { ImageComposeScene(600, 600, Density(1f)) { Box(Modifier.fillMaxSize().background(Color.Blue)) { MovieView(movie, Modifier.fillMaxSize(), ContentScale.Fit) } } }
        fun shot(): org.jetbrains.skia.Bitmap { val image = main { scene.render(System.nanoTime()) }; return Bitmap.makeFromImage(image) }
        try {
            repeat(3) { shot(); Thread.sleep(20) }
            main { movie.seek(5.0) }
            until("there") { !movie.isWaiting }
            repeat(5) { shot(); Thread.sleep(40) }
            val picture = shot()
            println("CHECKED films are unpacked by ${if (movie.show!!.isHard) "the graphics card" else "the processor"}, ${movie.show!!.late} pictures came late")
            File(System.getProperty("shots") ?: Bench.folder.path).mkdirs()
            File(System.getProperty("shots") ?: Bench.folder.path, "film.png").writeBytes(org.jetbrains.skia.Image.makeFromBitmap(picture).encodeToData()!!.bytes)
            // 384 × 216 in a square of 600: there's blue above and below.
            assertEquals(0xFF0000FF.toInt(), picture.getColor(300, 60))
            var n = 0
            for (bit in 0 until 12) if (picture.getColor((600 * (bit + 0.5) / 12).toInt(), 300) and 0xFF > 128) n = n or (1 shl bit)
            assertEquals(125, n)
        } finally { main { scene.close() } }
    }

    // MARK: What else belongs to it

    @Test fun readsSubtitles() {
        val srt = File(Bench.folder, "talk.de.srt").apply { writeText("1\n00:00:01,000 --> 00:00:02,000\n<i>Hallo</i>\nWelt\n\n2\n00:00:03,500 --> 00:00:04,000\nTschüss 😀\n") }
        val ass = File(Bench.folder, "talk.ass").apply { writeText("[Script Info]\nScriptType: v4.00+\n\n[V4+ Styles]\nFormat: Name, Fontname, Fontsize\nStyle: Default,Arial,20\n\n[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\nDialogue: 0,0:00:01.50,0:00:02.50,Default,,0,0,0,,{\\b1}Bold{\\b0}, and\\Nbelow\n") }
        val plain = film("base.mp4", 125, sound = wave("base.wav", RATE * 5, value = tone(300.0)))
        val inside = File(Bench.folder, "talk.mkv")
        ffmpeg("-i", plain, "-i", srt, "-i", ass, "-map", "0", "-map", "1", "-map", "2", "-c", "copy", "-metadata:s:s:0", "language=deu", "-metadata:s:s:1", "title=Signs", inside)
        val movie = movie(inside, listOf(srt, ass))
        until("opens") { !movie.isWaiting && movie.texts.size == 4 }
        assertEquals(listOf("de", "Subtitles", "German", "Signs"), main { movie.texts })
        assertEquals(0, movie.text)
        fun at(second: Double, text: Int?) = main { movie.text = text; movie.seek(second) }.let { until("$second") { !movie.isWaiting }; Thread.sleep(80); main { movie.look(); movie.cues } }
        assertEquals(listOf("Hallo\nWelt"), at(1.5, 0))
        assertEquals(emptyList<String>(), at(2.5, 0))
        assertEquals(listOf("Tschüss 😀"), at(3.7, 0))
        assertEquals(listOf("Bold, and\nbelow"), at(2.2, 1))
        assertEquals(listOf("Hallo\nWelt"), at(1.5, 2))
        assertEquals(listOf("Bold, and\nbelow"), at(1.6, 3))
        assertEquals(emptyList<String>(), at(1.5, null))
        val mov = File(Bench.folder, "talk.mp4")
        ffmpeg("-i", plain, "-i", srt, "-map", "0", "-map", "1", "-c", "copy", "-c:s", "mov_text", mov)
        val second = movie(mov)
        until("opens") { !second.isWaiting && second.texts.size == 1 }
        main { second.text = 0; second.seek(3.6) }
        until("there") { !second.isWaiting }
        Thread.sleep(80)
        assertEquals(listOf("Tschüss 😀"), main { second.look(); second.cues })
    }

    @Test fun changesTheLanguage() {
        val one = wave("low.wav", RATE * 6, value = tone(200.0)); val two = wave("high.wav", RATE * 6, value = tone(1000.0))
        val file = File(Bench.folder, "two.mkv")
        ffmpeg("-i", film("mute.mp4", 150), "-i", one, "-i", two, "-map", "0", "-map", "1", "-map", "2", "-c:v", "copy", "-c:a", "flac", "-metadata:s:a:0", "language=eng", "-metadata:s:a:1", "language=fra", file)
        val movie = movie(file)
        until("opens") { !movie.isWaiting }
        assertEquals(listOf("English", "French"), main { movie.sounds })
        assertEquals(0, main { movie.sound })
        main { movie.play() }
        fun pitch() = hear(RATE).side().let { all -> (4801 until all.size).count { all[it - 1] < 0 && all[it] >= 0 } / 0.9 }
        assertEquals(200.0, pitch(), 5.0)
        main { movie.sound = 1 }
        until("the other one") { movie.isPlaying }
        assertEquals(1000.0, pitch(), 5.0)
        assertEquals(2.0, main { movie.position }, 0.05)
    }

    @Test fun saysWhatIsWrong() {
        val file = File(Bench.folder, "notes.mp4").apply { writeText("This isn't a film.") }
        val movie = movie(file)
        until("the news") { movie.error != null }
        assertEquals("This PC can't play this kind of file.", main { movie.error })
        assertTrue(main { !movie.isPlaying && !movie.isWaiting })
        assertEquals(null, frameAt(file, 0.0, 100)); assertEquals(null, facts(file)); assertEquals(null, Tags.read(file.path)); assertEquals(null, Tags.cover(file.path))
    }

    @Test fun knowsWhatIsInAFile() {
        val art = colour("art.png", 63, 102, 240, "-frames:v", "1")
        val folder = File(Bench.folder, "日本 😀").apply { mkdirs() }
        val song = File(folder, "Lied ä 😀.mp3")
        ffmpeg("-i", wave("tags.wav", RATE * 2, value = tone(300.0)), "-i", art, "-map", "0", "-map", "1", "-c:a", "libmp3lame", "-c:v", "copy", "-disposition:v", "attached_pic", "-metadata", "title=Über 日本 😀", "-metadata", "artist=Ada Quinn", "-metadata", "album_artist=Several", "-metadata", "track=3/12", "-metadata", "date=2024", song)
        val tags = Tags.read(song.path)!!
        println(tags)
        assertEquals("Über 日本 😀", tags["title"]); assertEquals("Ada Quinn", tags["artist"]); assertEquals("Several", tags["album_artist"]); assertEquals("3/12", tags["track"]); assertEquals("2024", tags["date"])
        assertEquals(2.0, tags["duration"]!!.toDouble(), 0.1)
        assertArrayEquals(art.readBytes(), Tags.cover(song.path))
        assertEquals(null, Tags.cover(File(Bench.folder, "tags.wav").path))
        val about = facts(song)!!
        assertEquals("MP3", about.sound()!!.codec)
        assertTrue(about.tracks.any { it.isCover })
        val movie = movie(song)
        until("opens") { !movie.isWaiting }
        assertTrue(main { !movie.hasPicture && movie.size == IntSize.Zero && movie.tags["artist"] == "Ada Quinn" })
        val film = film("facts.mp4", 100, sound = File(Bench.folder, "tags.wav"))
        val seen = facts(film)!!
        assertEquals(384, seen.tracks.first { it.kind == "video" }.width); assertEquals(25.0, seen.tracks.first { it.kind == "video" }.pace, 0.01)
        assertEquals(60, number(frameAt(film, 2.4, 384, exact = true)!!))
        val frame = Tags.frame(film.path, 2.4, 100, 100)!!
        assertEquals(100 to 56, frame.width to frame.height)
    }

    @Test fun showsFilmsFromADeck() {
        val file = film("deck.mp4", 200, sound = wave("deck.wav", RATE * 8, value = tone(300.0)))
        val silent = File(Bench.folder, "only.mp4").also { ffmpeg("-i", file, "-map", "0:v", "-c", "copy", it) }
        val sound = File(Bench.folder, "only.m4a").also { ffmpeg("-i", file, "-map", "0:a", "-c", "copy", it) }
        val list = File(Bench.folder, "parts").apply { mkdirs() }
        ffmpeg("-i", file, "-c:v", "libx264", "-force_key_frames", "expr:gte(t,n_forced*2)", "-c:a", "aac", "-f", "hls", "-hls_time", "2", "-hls_playlist_type", "vod", "-hls_segment_filename", File(list, "p%d.ts"), File(list, "list.m3u8"))
        val folder = Bench.folder
        Bench.Site { ex, path -> send(ex, (if ("/parts/" in path) File(list, path.substringAfterLast('/')) else File(folder, path.drop(1))).readBytes()) }.use { site ->
            for ((name, make) in listOf<Pair<String, () -> com.transformer.anyformat.music.Disc>>("a file" to { disc(file, shows = true) }, "an address" to { disc("${site.address}/deck.mp4", shows = true) }, "apart" to { disc("${site.address}/only.mp4", sound = "${site.address}/only.m4a", shows = true) }, "a list" to { disc("${site.address}/parts/list.m3u8", shows = true) })) {
                val diary = Diary()
                val deck = deck(diary) { put(make()); play() }.also { decks += it }
                until("$name is ready") { deck.status == Deck.Status.playing || diary.problem != null }
                assertEquals(null, diary.problem?.message, name)
                val show = main { (deck.screen as PcDeck.Eye).show }!!
                print("$name: ")
                // AAC warms up for 21 ms before it says anything, and a list has no way to tell. Its pictures begin after that.
                val off = if (name == "a list") 1024 / 48000.0 else 0.0
                assertTrue(follows(show, 25, 2.0, off) { deck.time } < 10) { "$name: picture and sound don't belong together" }
                main { deck.seek(5.0) }
                until("$name is there") { deck.status == Deck.Status.playing }
                assertEquals(if (off > 0) 124 else 125, seen(show), name)
                print("$name after a jump: ")
                assertTrue(follows(show, 25, 1.0, off) { deck.time } < 6) { "$name: not after a jump" }
                main { deck.release() }
            }
        }
        // Without wishing for it there's no picture.
        val deck = deck { put(disc(file)); play() }.also { decks += it }
        until("ready") { deck.status == Deck.Status.playing }
        assertEquals(null, main { (deck.screen as PcDeck.Eye).show })
    }
}

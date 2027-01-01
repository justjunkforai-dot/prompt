package com.transformer.anyformat

import com.transformer.anyformat.core.*
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import org.junit.Assert.*
import org.junit.Test

class MediaTest : EngineTest() {
    @Test fun everyFormatFromAVideo() = test { everything(video(), FileKind.VIDEO) }
    @Test fun everyFormatFromASound() = test { everything(sound(), FileKind.AUDIO) }
    @Test fun everyFormatFromSubtitles() = test { everything(fixture("sample.srt"), FileKind.SUBTITLE) }

    @Test fun cancellingStopsAndRecovers() = test {
        val long = File(Paths.temporary(), "long.mp4")
        val job = async { Media.ffmpeg(listOf("-filter_complex", "testsrc=s=1280x720:d=3600", "-c:v", "mpeg4", long.path)) }
        delay(700)
        val before = System.nanoTime()
        job.cancel()
        try { job.await(); fail("not cancelled") } catch (_: CancellationException) {}
        assertTrue("stopping took long", System.nanoTime() - before < 3_000_000_000)
        assertTrue(convert(sound(), "mp3", "Audio")[0].length() > 0)
    }

    /** Films keep their length, their size and their sound; better quality means more bytes. */
    @Test fun nothingGetsLost() = test {
        val film = File(Paths.temporary(), "film.mp4")
        Media.ffmpeg(listOf("-filter_complex", "testsrc2=s=1280x720:d=3:r=30[v];sine=d=3[a]", "-map", "[v]", "-map", "[a]", "-c:v", "mpeg4", "-q:v", "2", "-pix_fmt", "yuv420p", "-c:a", "aac", film.path))
        for (ext in listOf("mp4", "mkv", "webm", "mov")) {
            val sizes = Quality.entries.map { q -> convert(film, ext, "Video", ConvertOptions(q))[0].also { f -> val i = Native.probe(f.path)!!; assertEquals("$ext $q", 3.0, i.duration, 0.3); assertTrue(i.hasAudio) } }
            assertEquals(1280 to 720, Native.probe(sizes[2].path)!!.let { it.width to it.height })
            assertTrue("$ext: ${sizes.map { it.length() }}", sizes[0].length() < sizes[1].length() && sizes[1].length() < sizes[2].length())
        }
    }

    /** Sound that has the right form already is taken out as it is: in a better quality it would only be larger. */
    @Test fun theSoundOfAFilmStaysAsItIs() = test {
        val film = File(Paths.temporary(), "film.mp4")
        Media.ffmpeg(listOf("-filter_complex", "testsrc2=s=320x240:d=3:r=30[v];anoisesrc=d=3:r=44100[a]", "-map", "[v]", "-map", "[a]", "-c:v", "mpeg4", "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "32k", film.path))
        for (ext in listOf("m4a", "m4b", "aac")) {
            val made = convert(film, ext, "Audio", ConvertOptions(Quality.best))[0]
            val info = Native.probe(made.path)!!
            assertEquals("aac", info.audioCodec)
            assertFalse(info.hasVideo)
            if (ext != "aac") assertEquals(ext, 3.0, info.duration, 0.3)
            assertTrue("$ext was made anew: ${made.length()} bytes", made.length() < 45_000)
        }
        assertEquals("mp3", Native.probe(convert(film, "mp3", "Audio")[0].path)!!.audioCodec)
    }

    /** What's cancelled while something else is still working is gone at once. */
    @Test fun cancellingWhileWaiting() = test {
        val folder = Paths.temporary()
        val long = async { Media.ffmpeg(listOf("-filter_complex", "testsrc=s=1280x720:d=3600", "-c:v", "mpeg4", File(folder, "long.mp4").path)) }
        delay(500)
        val next = async { Media.ffmpeg(listOf("-filter_complex", "testsrc=s=320x240:d=1", "-c:v", "mpeg4", File(folder, "next.mp4").path)) }
        delay(300)
        next.cancel()
        val before = System.nanoTime()
        next.join()
        assertTrue("it waited for the other one", System.nanoTime() - before < 2_000_000_000 && long.isActive)
        long.cancel()
        long.join()
    }

    /** Progress goes up, and gets there. */
    @Test fun progressIsToldAlongTheWay() = test {
        val film = File(Paths.temporary(), "film.mp4")
        Media.ffmpeg(listOf("-filter_complex", "testsrc2=s=1280x720:d=12:r=30", "-c:v", "mpeg4", "-pix_fmt", "yuv420p", film.path))
        val seen = ArrayList<Double>()
        Converter.convert(film, FileKind.VIDEO, "webm", "Video", ConvertOptions(Quality.small), Paths.temporary()) { seen += it }
        println("CHECKED progress: ${seen.size} steps up to ${seen.lastOrNull()}")
        assertTrue(seen.size > 3 && seen.zipWithNext().all { (a, b) -> b >= a - 0.001 } && seen.all { it in 0.0..1.0 })
    }

    @Test fun readsAloud() = test {
        val text = (1..40).joinToString(" ") { "This is sentence number $it." }
        val file = file("story.txt", text)
        val made = convert(file, "mp3", "Read aloud")[0]
        assertEquals(text.replace(" ", ""), spoken.joinToString("").replace(" ", ""))
        assertTrue("in ${spoken.size} pieces", spoken.size > 2 && spoken.all { it.length <= 400 })
        val expected = spoken.sumOf { 0.3 + it.length / 100.0 }
        assertTrue("lost some of it", abs(Native.probe(made.path)!!.duration - expected) < 1)
        try { convert(file("dots.txt", "... !!"), "mp3", "Read aloud"); fail("read nothing aloud") } catch (_: AppError) {}
    }
    @Test fun everyVoiceFormat() = test { val file = file("words.txt", "Hello there."); for (format in Converter.groups(FileKind.TEXT, file).first { it.title == "Read aloud" }.formats) assertTrue(format, Native.probe(convert(file, format, "Read aloud")[0].path)!!.hasAudio) }
}

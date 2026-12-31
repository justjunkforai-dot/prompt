package com.transformer.anyformat.engine

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.transformer.anyformat.core.Native
import com.transformer.anyformat.music.Deck
import com.transformer.anyformat.music.Disc
import com.transformer.anyformat.music.Music
import com.transformer.anyformat.music.PcDeck
import com.transformer.anyformat.music.Speaker
import com.transformer.anyformat.music.Tune
import java.io.File
import java.io.OutputStream
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import javax.swing.SwingUtilities
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** What the tests of the engine have in common: songs that are made here, and a loudspeaker that only counts. */
internal object Bench {
    const val RATE = 48000
    val folder: File = File(System.getProperty("java.io.tmpdir"), "engine-${System.nanoTime()}").also { made -> made.mkdirs(); Runtime.getRuntime().addShutdownHook(Thread { made.deleteRecursively() }) }

    /** Where the app would be: on the main thread. */
    fun <T> main(work: () -> T): T {
        if (SwingUtilities.isEventDispatchThread()) return work()
        val out = AtomicReference<Result<T>>()
        SwingUtilities.invokeAndWait { out.set(runCatching(work)) }
        return out.get().getOrThrow()
    }
    fun until(what: String, seconds: Double = 15.0, test: () -> Boolean) {
        val end = System.nanoTime() + (seconds * 1e9).toLong()
        while (!main(test)) { check(System.nanoTime() < end) { "Waited too long: $what" }; Thread.sleep(2) }
    }

    // MARK: Songs

    /** Every place in it sounds different, so that one sample tells where it is from. */
    fun noise(song: Int): (Int, Int) -> Double = { channel, n -> ((((n * 2 + channel) * 1103515245L + song * 7919L) * 2862933555777941757L ushr 40) and 0x3FFF).toDouble() / 32768 - 0.25 }
    fun tone(pitch: Double, rate: Int = RATE, from: Int = 0, loud: Double = 0.4): (Int, Int) -> Double = { _, n -> loud * sin(2 * PI * pitch * (n + from) / rate) }
    fun wave(name: String, frames: Int, rate: Int = RATE, channels: Int = 2, value: (Int, Int) -> Double): File {
        val bytes = ByteBuffer.allocate(44 + frames * channels * 2).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put("RIFF".toByteArray()).putInt(36 + frames * channels * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(channels.toShort()).putInt(rate).putInt(rate * channels * 2).putShort((channels * 2).toShort()).putShort(16)
        bytes.put("data".toByteArray()).putInt(frames * channels * 2)
        for (n in 0 until frames) for (c in 0 until channels) bytes.putShort((value(c, n) * 32768).roundToInt().coerceIn(-32768, 32767).toShort())
        return File(folder, name).apply { writeBytes(bytes.array()) }
    }
    fun ffmpeg(vararg arguments: Any): Int {
        var result = -1
        val worker = Thread(null, { result = Native.ffmpeg(listOf("-y", "-loglevel", "error") + arguments.map { it.toString() }) }, "ffmpeg", 16L shl 20)
        worker.start(); worker.join()
        check(result == 0) { "ffmpeg ${arguments.joinToString(" ")}: ${Native.ffmpegProblem()}" }
        return result
    }
    fun packed(from: File, name: String, vararg how: String): File = File(folder, name).also { ffmpeg("-i", from, *how, it) }

    /** A film whose pictures are numbered: 12 stripes, white for 1 and black for 0. */
    fun film(name: String, pictures: Int, pace: Int = 25, width: Int = 384, height: Int = 216, sound: File? = null, vararg how: String): File {
        val raw = File(folder, "$name.y4m")
        raw.outputStream().buffered(1 shl 20).use { out ->
            out.write("YUV4MPEG2 W$width H$height F$pace:1 Ip A1:1 C420mpeg2\n".toByteArray())
            val colours = ByteArray(width / 2 * (height / 2) * 2) { 128.toByte() }
            val line = ByteArray(width)
            for (n in 0 until pictures) {
                out.write("FRAME\n".toByteArray())
                for (x in 0 until width) line[x] = (if (n shr (x * 12 / width) and 1 == 1) 235 else 16).toByte()
                repeat(height) { out.write(line) }
                out.write(colours)
            }
        }
        val file = File(folder, name)
        ffmpeg("-i", raw, *(sound?.let { arrayOf<Any>("-i", it) } ?: emptyArray<Any>()), *how, file)
        raw.delete()
        return file
    }
    fun number(picture: org.jetbrains.skia.Bitmap): Int { var n = 0; for (bit in 0 until 12) if (picture.getColor((picture.width * (bit + 0.5) / 12).toInt(), picture.height / 2) and 0xFF > 128) n = n or (1 shl bit); return n }

    fun tune(name: String) = Tune("song", "file", name, name)
    fun disc(file: File, shows: Boolean = false) = Disc(Music.Ready(tune(file.name), file = file.path), tune(file.name), shows = shows)
    fun disc(url: String, live: Boolean = false, sound: String? = null, shows: Boolean = false, headers: Map<String, String>? = null) = Disc(Music.Ready(tune(url), url = url, sound = sound, live = if (live) true else null, headers = headers), tune(url), shows = shows)

    // MARK: The loudspeaker

    fun manual(channels: Int = 2, rate: Int = RATE) = Speaker.manual(rate, channels)
    /** The next [frames] that would be heard, once they're ready. */
    fun hear(frames: Int, channels: Int = 2, step: Int = 480, each: () -> Unit = {}): FloatArray {
        val out = FloatArray(frames * channels)
        val part = FloatArray(step * channels)
        var done = 0
        while (done < frames) {
            val n = min(step, frames - done)
            val end = System.nanoTime() + 15_000_000_000
            while (!Speaker.hasAll(n)) { check(System.nanoTime() < end) { "Nothing comes any more after $done frames." }; Thread.sleep(1) }
            Speaker.mix(part, n)
            part.copyInto(out, done * channels, 0, n * channels)
            done += n
            each()
        }
        return out
    }
    fun FloatArray.side(channel: Int = 0, channels: Int = 2) = FloatArray(size / channels) { this[it * channels + channel] }
    /** Waits until everything that was told has arrived. */
    fun settle(milliseconds: Long = 60) { Thread.sleep(milliseconds); main {} }

    // MARK: The internet

    /** A site on this machine. */
    class Site(private val answer: (HttpExchange, String) -> Unit) : AutoCloseable {
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        private val workers = Executors.newCachedThreadPool { Thread(it, "Site").apply { isDaemon = true } }
        val asked = java.util.Collections.synchronizedList(ArrayList<String>())
        init {
            server.executor = workers
            server.createContext("/") { ex -> val path = ex.requestURI.toString(); asked += path; try { answer(ex, path) } catch (_: Exception) {} finally { ex.close() } }
            server.start()
        }
        val address get() = "http://127.0.0.1:${server.address.port}"
        override fun close() { server.stop(0); workers.shutdownNow() }
    }
    /** Answers with a file, or with the part of it that was asked for. [most]: breaks off after so many bytes. */
    fun send(ex: HttpExchange, bytes: ByteArray, type: String = "application/octet-stream", most: Int = Int.MAX_VALUE) {
        val range = ex.requestHeaders.getFirst("Range")?.removePrefix("bytes=")?.split('-')
        val from = range?.get(0)?.toLongOrNull() ?: 0; val to = min(range?.getOrNull(1)?.toLongOrNull() ?: Long.MAX_VALUE, bytes.size - 1L)
        ex.responseHeaders.add("Content-Type", type)
        ex.responseHeaders.add("Accept-Ranges", "bytes")
        if (from >= bytes.size) { ex.sendResponseHeaders(416, -1); return }
        if (range != null) ex.responseHeaders.add("Content-Range", "bytes $from-$to/${bytes.size}")
        val count = to - from + 1
        ex.sendResponseHeaders(if (range != null) 206 else 200, count)
        val out: OutputStream = ex.responseBody
        out.write(bytes, from.toInt(), min(count, most.toLong()).toInt())
        out.flush()
    }
}

/** Writes down what a deck tells. */
internal class Diary : Deck.Listener {
    val lines = ArrayList<String>()
    var problem: Throwable? = null
    val changes = ArrayList<Deck.Status>()
    private fun note(line: String) { check(SwingUtilities.isEventDispatchThread()); lines += line }
    override fun changed(deck: Deck) { check(SwingUtilities.isEventDispatchThread()); if (changes.lastOrNull() != deck.status) changes += deck.status }
    override fun ready(deck: Deck, disc: Disc) = note("ready ${disc.tune.title}")
    override fun ended(deck: Deck, disc: Disc) = note("ended ${disc.tune.title}")
    override fun arrived(deck: Deck, disc: Disc) = note("arrived ${disc.tune.title}")
    override fun broke(deck: Deck, disc: Disc, error: Throwable) { problem = error; note("broke ${disc.tune.title}: ${error.message}") }
    override fun sought(deck: Deck) = note("sought")
}
internal fun deck(diary: Diary = Diary(), work: PcDeck.() -> Unit = {}): PcDeck = Bench.main { PcDeck().apply { listener = diary; work() } }

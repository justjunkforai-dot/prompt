package com.transformer.anyformat.music

import com.transformer.anyformat.core.Native
import java.awt.EventQueue
import java.io.File
import kotlin.concurrent.thread

/**
 * The loudspeaker of the PC and everything that's mixed into it, see native/player.h. It runs in the rate that Windows is set to, follows the headphones when
 * they're plugged in, and sleeps while nothing plays. Numbers that are handed around are places in the memory of the engine: use [Voice] and [Feed].
 */
object Speaker {
    init { Native.toString() }  // loads the engines

    /** Of the whole app, 0…1. Changes softly. */
    @Volatile var volume = 1f; set(value) { field = value; master(value) }

    /** What the device is like right now. */
    data class Device(val rate: Int, val channels: Int, val isOn: Boolean, /** Without a real one, time goes by in silence. */ val isReal: Boolean, /** How long it takes until a sound is heard. */ val delay: Double)
    fun device(): Device { val a = IntArray(5); device(a); return Device(a[0], a[1], a[2] != 0, a[3] != 0, a[4] / 1000.0) }

    private external fun master(volume: Float)
    private external fun device(out: IntArray)
    /** For tests: nothing is heard, and [mix] takes the place of the device. A rate of 0 brings the device back. */
    external fun manual(rate: Int, channels: Int)
    external fun mix(out: FloatArray, frames: Int)
    /** Waits until everyone who plays has that much ready. */
    external fun hasAll(frames: Int): Boolean

    external fun feedNew(path: ByteArray?, source: Source?, shows: Boolean, far: Int, at: Double): Long
    external fun feedRun(feed: Long)
    external fun feedEnd(feed: Long)
    external fun feedAhead(feed: Long): Double
    external fun feedState(feed: Long): Int
    external fun feedLength(feed: Long): Double
    external fun feedSound(feed: Long): Int
    external fun feedChoose(feed: Long, sound: Int)
    external fun feedAbout(feed: Long): ByteArray?
    external fun feedWords(feed: Long, stream: Int, at: Double): ByteArray?

    external fun voiceNew(voice: Voice): Long
    external fun voiceRun(voice: Long)
    external fun voiceEnd(voice: Long)
    external fun voicePut(voice: Long, item: Int, feed: Long, look: Long, at: Double): Int
    external fun voiceLine(voice: Long, item: Int, feed: Long, look: Long): Boolean
    external fun voiceDrop(voice: Long, item: Int): Int
    external fun voiceSeek(voice: Long, item: Int, to: Double, rough: Boolean): Int
    external fun voicePlay(voice: Long, on: Boolean)
    external fun voiceAdvances(voice: Long, on: Boolean)
    external fun voiceVolume(voice: Long, volume: Float)
    external fun voiceSpeed(voice: Long, speed: Float)
    external fun voiceCut(voice: Long, item: Int, end: Double)
    external fun voicePlace(voice: Long, item: Int): Double

    external fun pictureNew(feed: Long): Long
    external fun pictureRun(picture: Long)
    external fun pictureEnd(picture: Long)
    external fun pictureTake(picture: Long, at: Double, out: DoubleArray): Long
    external fun pictureFree(frame: Long)
    /** For tests: pictures come as graphics cards give them. */
    external fun likeCard(on: Boolean)
    external fun pictureHow(picture: Long, out: IntArray)

    external fun still(path: ByteArray, seconds: Double, width: Int, height: Int, exact: Boolean, out: DoubleArray): Long
    external fun about(path: ByteArray): ByteArray?
    external fun cover(path: ByteArray): ByteArray?
    external fun words(path: ByteArray): ByteArray?
}

/** What's in a file, as the engine tells it, see describe() in native/player_facts.c. */
class About(text: String) {
    /** One kind of sound, picture or subtitles in it. */
    class Track(val kind: String, val number: Int, val codec: String, val profile: String, val language: String, val title: String, /** Bits in a second, 0 when it isn't known. */ val bitrate: Long, val isFirst: Boolean, private val rest: List<String>) {
        private fun number(n: Int) = rest.getOrNull(n)?.toDoubleOrNull() ?: 0.0
        val rate get() = number(0).toInt()
        val channels get() = number(1).toInt()
        val width get() = number(0).toInt()
        val height get() = number(1).toInt()
        /** In degrees, clockwise. */
        val turn get() = number(2).toInt()
        val pace get() = number(3)
        val isCover get() = number(4) != 0.0
    }
    val format: String
    val seconds: Double
    val bitrate: Long
    val tags = LinkedHashMap<String, String>()
    val tracks = ArrayList<Track>()

    init {
        var format = ""; var seconds = 0.0; var bitrate = 0L
        for (line in text.lineSequence()) {
            val w = line.split('\t')
            when (w[0]) {
                "file" -> { format = w[1]; seconds = w[2].toDoubleOrNull() ?: 0.0; bitrate = w[3].toLongOrNull() ?: 0 }
                "tag" -> if (w.size > 2) tags[w[1]] = w[2]
                "audio", "video", "text", "pictures" -> if (w.size > 7) tracks += Track(w[0], w[1].toInt(), w[2], w[3], w[4], w[5], w[6].toLongOrNull() ?: 0, w[7] == "1", w.drop(8))
            }
        }
        this.format = format; this.seconds = seconds; this.bitrate = bitrate
    }

    /** The sound with this number, in the words the app uses for it. */
    fun sound(number: Int = -1): SoundKind? {
        val sound = tracks.firstOrNull { it.kind == "audio" && it.number == number } ?: tracks.firstOrNull { it.kind == "audio" && it.isFirst } ?: tracks.firstOrNull { it.kind == "audio" } ?: return null
        // Files with nothing but sound are often only honest about the whole.
        val rate = if (sound.bitrate > 0) sound.bitrate else if (tracks.none { it.kind == "video" && !it.isCover }) bitrate else 0
        return SoundKind(name(sound.codec, sound.profile), sound.rate, sound.channels, (rate / 1000).toInt())
    }

    companion object {
        fun name(codec: String, profile: String = "") = when (codec) {
            "aac" -> if (profile.startsWith("HE-AAC")) "HE-AAC" else "AAC"
            "opus" -> "Opus"; "vorbis" -> "Vorbis"; "mp3", "mp2", "mp1" -> "MP3"; "flac" -> "FLAC"; "alac" -> "ALAC"; "ac3" -> "Dolby Digital"; "eac3" -> "Dolby Digital Plus"; "ac4" -> "Dolby AC-4"
            else -> if (codec.startsWith("pcm_")) "PCM" else codec.uppercase()
        }
        /** Null when it isn't a media file. */
        fun of(path: String): About? = Speaker.about(path.encodeToByteArray())?.let { About(String(it, Charsets.UTF_8)) }
    }
}

/** Reads one file or one address, on a thread of its own, and keeps what was read ahead. */
class Feed private constructor(file: File?, private val source: Source?, shows: Boolean, far: Int, at: Double) {
    constructor(file: File, shows: Boolean, at: Double = 0.0) : this(file, null, shows, 0, at)
    /** From the internet: as much as can be had, so that a gap in the connection doesn't matter. On the mobile network only two minutes. */
    constructor(source: Source, shows: Boolean, at: Double = 0.0) : this(null, source, shows, if (SoundQuality.isMobile) 1 else 2, at)

    var pointer = Speaker.feedNew(file?.path?.encodeToByteArray(), source, shows, far, at); private set
    private val reader = pointer.let { mine -> thread(name = "Feed", isDaemon = true) { source?.thread = Thread.currentThread(); try { Speaker.feedRun(mine) } finally { source?.finish() } } }

    /** What went wrong, as far as it was the connection. */
    val problem: Throwable? get() = source?.problem
    val length: Double get() = if (pointer == 0L) 0.0 else Speaker.feedLength(pointer)
    /** Null until it was opened. */
    fun about(): About? = if (pointer == 0L) null else Speaker.feedAbout(pointer)?.let { About(String(it, Charsets.UTF_8)) }
    val sound: Int get() = if (pointer == 0L) -1 else Speaker.feedSound(pointer)
    /** It was told to go on somewhere else: what it waits for right now doesn't matter any more. */
    fun moved() { source?.nudge() }
    fun end() { if (pointer == 0L) return; source?.stop(); Speaker.feedEnd(pointer); pointer = 0 }
}

/**
 * Plays feeds one after the other, without a gap. Use it on the main thread; that's where [told] is called too. What was on its way when something new was asked
 * for isn't told any more.
 */
class Voice(private val told: (what: Int, item: Int, value: Double) -> Unit) {
    private var pointer = Speaker.voiceNew(this)
    private var epoch = 0
    init { val mine = pointer; thread(name = "Voice", isDaemon = true, priority = Thread.MAX_PRIORITY - 1) { Speaker.voiceRun(mine) } }

    /** Called by the engine, on the thread of the voice. */
    @Suppress("unused") fun tell(what: Int, item: Int, epoch: Int, value: Double) = EventQueue.invokeLater { if (pointer != 0L && epoch == this.epoch) told(what, item, value) }

    fun put(item: Int, feed: Feed?, look: Feed?, at: Double) { epoch = Speaker.voicePut(pointer, item, feed?.pointer ?: 0, look?.pointer ?: 0, at) }
    fun line(item: Int, feed: Feed, look: Feed?) { Speaker.voiceLine(pointer, item, feed.pointer, look?.pointer ?: 0) }
    fun drop(item: Int) { epoch = Speaker.voiceDrop(pointer, item) }
    fun seek(item: Int, to: Double, rough: Boolean = false) { epoch = Speaker.voiceSeek(pointer, item, to, rough) }
    fun play(on: Boolean) = Speaker.voicePlay(pointer, on)
    fun advances(on: Boolean) = Speaker.voiceAdvances(pointer, on)
    fun volume(new: Float) = Speaker.voiceVolume(pointer, new)
    fun speed(new: Float) = Speaker.voiceSpeed(pointer, new)
    fun cut(item: Int, end: Double) = Speaker.voiceCut(pointer, item, end)
    /** The second that's heard right now, below 0 while nothing of this item is. Costs next to nothing. */
    fun place(item: Int) = if (pointer == 0L) -1.0 else Speaker.voicePlace(pointer, item)
    fun end() { if (pointer == 0L) return; Speaker.voiceEnd(pointer); pointer = 0 }

    companion object { const val READY = 0; const val WAITING = 1; const val ARRIVED = 2; const val ENDED = 3; const val BROKE = 4; const val LENGTH = 5 }
}

/** What went wrong, in words for people. [code] is FFmpeg's. */
internal fun problem(code: Int, cause: Throwable?): String {
    val problem = generateSequence(cause) { it.cause }.last0()
    return when {
        problem is Refused -> problem.message!!
        problem is java.io.FileNotFoundException || code == -2 -> "The file isn't there any more."
        problem is java.net.ConnectException || problem is java.net.UnknownHostException || problem is java.net.SocketTimeoutException || problem is java.net.NoRouteToHostException -> "The internet connection was lost."
        problem is Unplayable || cause == null && code != -5 -> "This PC can't play this kind of sound."
        else -> "The sound stopped coming."
    }
}
private fun Sequence<Throwable>.last0() = lastOrNull()

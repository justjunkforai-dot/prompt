package com.transformer.anyformat.core

import java.nio.ByteBuffer

/** What's in a media file, as FFmpeg sees it. */
data class MediaInfo(
    /** A moving (or single) picture. Cover art doesn't count. */
    val hasVideo: Boolean, val hasAudio: Boolean, val width: Int, val height: Int,
    /** Seconds, 0 when unknown. */
    val duration: Double, val format: String, val videoCodec: String, val audioCodec: String,
)

/** The engines, see native/jni.c. Text goes over as UTF-8 bytes, because Java's own way of passing it breaks names with emoji in them. */
object Native {
    init { System.loadLibrary("transformer") }

    /** Called now and then with how far it is. False: stop. */
    fun interface Watcher { fun go(bytes: Long): Boolean }

    fun probe(path: String): MediaInfo? {
        val p = probe(path.utf8)?.text?.split('\t') ?: return null
        return MediaInfo(p[0] == "1", p[1] == "1", p[2].toInt(), p[3].toInt(), p[4].toDoubleOrNull() ?: 0.0, p[5], p[6], p[7])
    }
    /** Puts the sound of one file into another container, bit for bit. */
    fun copySound(input: String, output: String) = copySound(input.utf8, output.utf8) == 0
    /** In LUFS, -100 when that can't be told. Slow. */
    fun loudness(path: String) = loudness(path.utf8)
    /** Five bytes for every fiftieth of a second: bass, low middle, high middle, treble, and how loud it is. Slow. */
    fun pulse(path: String, room: Int = 50 * 3600 * 3) = pulse(path.utf8, room)
    /** One at a time, on a thread with 8 MB of stack: use [Engine] or [Media.ffmpeg]. */
    fun ffmpeg(arguments: List<String>) = ffmpeg(arguments.utf8)
    fun ffmpegProblem() = ffmpegError().text
    /** As above. What it prints goes into the file [log]. */
    fun sevenZip(arguments: List<String>, log: String) = sevenZip(arguments.utf8, log.utf8)
    /** Runs a script and returns what it printed with console.log. Needs a thread with 16 MB of stack. */
    fun js(code: String): String {
        val answer = js(code.utf8)
        val text = String(answer, 1, answer.size - 1, Charsets.UTF_8)
        if (answer[0] != 0.toByte()) throw RuntimeException("JavaScript: " + text.take(300))
        return text
    }

    private external fun probe(path: ByteArray): ByteArray?
    private external fun copySound(input: ByteArray, output: ByteArray): Int
    private external fun loudness(path: ByteArray): Double
    private external fun pulse(path: ByteArray, room: Int): ByteArray?
    private external fun ffmpeg(arguments: Array<ByteArray>): Int
    external fun ffmpegCancel()
    /** Seconds of output so far. */
    external fun ffmpegPosition(): Double
    private external fun ffmpegError(): ByteArray
    private external fun sevenZip(arguments: Array<ByteArray>, log: ByteArray): Int
    external fun sevenZipCancel()
    private external fun js(code: ByteArray): ByteArray

    // MARK: Sound. One "sound" for every stream; it works in place on frames of floats, one channel after the other.

    /** Eight gains in decibels, for 60, 150, 400 Hz, 1, 2.4, 6, 10 and 15 kHz. Takes effect on what's playing. */
    external fun equalizer(decibels: FloatArray, on: Boolean)
    /** How loud the singer is: 1 leaves the song alone, 0 is karaoke. */
    external fun sing(voice: Float)
    external fun soundNew(rate: Int, channels: Int): Long
    external fun soundActive(sound: Long): Boolean
    external fun soundRun(sound: Long, buffer: ByteBuffer, offset: Int, frames: Int)
    external fun soundFree(sound: Long)

    // MARK: Archives (libarchive), see Archive.kt

    external fun readNew(): Long
    fun readOpen(reader: Long, paths: List<String>) = readOpen(reader, paths.utf8)
    private external fun readOpen(reader: Long, paths: Array<ByteArray>): Boolean
    /** 1: there's an entry. 0: that was the last one. -1: something's wrong. */
    external fun readNext(reader: Long): Int
    external fun readIsRaw(reader: Long): Boolean
    external fun readFilters(reader: Long): Int
    external fun readPosition(reader: Long): Long
    external fun readError(reader: Long): ByteArray?
    external fun readFree(reader: Long)
    external fun entryPath(reader: Long): ByteArray?
    external fun entryHardlink(reader: Long): ByteArray?
    /** -1 when it isn't known. */
    external fun entrySize(reader: Long): Long
    /** As in Unix: 0x8000 is a file, 0x4000 a folder. */
    external fun entryType(reader: Long): Int
    external fun entryIsEncrypted(reader: Long): Boolean
    /** 0: done. 1: the watcher said stop. -1: the archive is broken. -2: the file couldn't be written. */
    fun readInto(reader: Long, path: String, watcher: Watcher?) = readInto(reader, path.utf8, watcher)
    private external fun readInto(reader: Long, path: ByteArray, watcher: Watcher?): Int
    /** Formats: zip, 7z, iso, cpio, raw, tar. Filters: gz, bz2, xz, zst, lz, lzma, Z or nothing. 0 when it can't. */
    fun writeNew(path: String, format: String, filter: String) = writeNew(path.utf8, format.utf8, filter.utf8)
    private external fun writeNew(path: ByteArray, format: ByteArray, filter: ByteArray): Long
    /** Answers as [readInto]. The watcher gets how much was added. No source: a folder. */
    fun writeEntry(writer: Long, name: String, size: Long, time: Long, source: String?, watcher: Watcher?) = writeEntry(writer, name.utf8, size, time, source?.utf8, watcher)
    private external fun writeEntry(writer: Long, name: ByteArray, size: Long, time: Long, source: ByteArray?, watcher: Watcher?): Int
    external fun writeError(writer: Long): ByteArray?
    external fun writeClose(writer: Long): Boolean
    external fun writeFree(writer: Long)

    private val String.utf8 get() = encodeToByteArray()
    private val List<String>.utf8 get() = map { it.encodeToByteArray() }.toTypedArray()
    private val ByteArray.text get() = String(this, Charsets.UTF_8)
}

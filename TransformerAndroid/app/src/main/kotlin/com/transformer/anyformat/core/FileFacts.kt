package com.transformer.anyformat.core

import android.graphics.BitmapFactory
import android.text.format.Formatter
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Everything there is to know about a file, ready to be shown and copied. */
object FileFacts {
    data class Fact(val name: String, val value: String)
    /** Whether a picture's file says where it was taken, and with what. */
    data class Tells(val place: Boolean, val camera: String?)

    /** Reads from disk: call off the main thread. */
    suspend fun read(file: File): List<Fact> {
        val kind = FileKind.detect(file)
        val facts = arrayListOf(Fact("Name", file.name), Fact("Kind", describe(file, kind)))
        fun add(name: String, value: String?) { if (!value.isNullOrEmpty()) facts += Fact(name, value) }
        if (kind == FileKind.FOLDER) {
            var files = 0
            var size = 0L
            for (inner in file.walk().onEnter { it == file || !it.name.startsWith(".") }) { currentCoroutineContext().ensureActive(); if (inner.isFile && !inner.name.startsWith(".")) { files++; size += inner.length() } }
            add("Size", bytes(size))
            add("Contents", if (files == 1) "1 file" else "$files files")
        } else add("Size", bytes(file.length()))
        try {
            when (kind) {
                FileKind.IMAGE -> picture(file, ::add)
                FileKind.VIDEO, FileKind.AUDIO -> media(file, ::add)
                FileKind.PDF -> add("Pages", try { Pdf.open(file).use { "${it.pageCount}" } } catch (_: NeedsPassword) { "Locked with a password" })
                else -> {}
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) {}  // what's broken still has a name and a size
        val times = DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT)
        val made = runCatching { Files.readAttributes(file.toPath(), BasicFileAttributes::class.java).creationTime().toMillis() }.getOrDefault(0)
        // Where a phone doesn't remember it, it only repeats the other one.
        if (made > 0 && made < file.lastModified() - 1000) add("Made", times.format(Date(made)))
        add("Changed", times.format(Date(file.lastModified())))
        add("Folder", folder(file))
        return facts
    }

    /** The fingerprint of a file: two files with the same one are the same. Reads a little at a time, so size doesn't matter. */
    suspend fun sha256(file: File): String {
        val hash = MessageDigest.getInstance("SHA-256")
        val chunk = ByteArray(1 shl 18)
        file.inputStream().use { input ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(chunk)
                if (n < 0) break
                hash.update(chunk, 0, n)
            }
        }
        return hash.digest().joinToString("") { "%02x".format(it) }
    }

    fun bytes(size: Long): String { val short = Formatter.formatShortFileSize(App.context, size); return if (size < 1000) short else "$short (${NumberFormat.getIntegerInstance().format(size)} bytes)" }

    private fun describe(file: File, kind: FileKind): String {
        val name = when (kind) {
            FileKind.FOLDER -> return "Folder"
            FileKind.AUDIO -> "Sound"
            FileKind.PDF -> "Document"
            FileKind.MODEL -> "3D model"
            FileKind.SUBTITLE -> "Subtitles"
            FileKind.OTHER -> "File"
            else -> kind.name.lowercase().replaceFirstChar { it.uppercase() }
        }
        return if (file.extension.isEmpty()) name else "$name (${file.extension.uppercase()})"
    }

    private fun folder(file: File): String {
        val parent = file.absoluteFile.parentFile ?: return "/"
        val isPrivate = Vault.holds(file)
        val place = Paths.inside(parent, if (isPrivate) Vault.home else Paths.documents) ?: return parent.path
        val first = if (isPrivate) "Private" else "Transformer"
        return if (place.isEmpty()) first else "$first/$place"
    }

    private suspend fun picture(file: File, add: (String, String?) -> Unit) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0) {
            // Formats that Android doesn't know.
            Native.probe(file.path)?.let { if (it.width > 0) add("Picture", dimensions(it.width, it.height)) }
            return
        }
        val isOnItsSide = (exif(file)?.rotationDegrees ?: 0) % 180 != 0
        add("Picture", if (isOnItsSide) dimensions(bounds.outHeight, bounds.outWidth) else dimensions(bounds.outWidth, bounds.outHeight))
        if (file.extension.lowercase() in setOf("gif", "tif", "tiff")) { val count = Images.pages(file).count; if (count > 1) add("Pictures inside", "$count") }
        val tells = tells(file)
        add("Camera", tells.camera)
        if (tells.place) add("Place", "The file says where it was taken")
    }
    private fun exif(file: File) = runCatching { ExifInterface(file) }.getOrNull()
    fun tells(file: File): Tells {
        val all = exif(file) ?: return Tells(false, null)
        val camera = all.getAttribute(ExifInterface.TAG_MODEL) ?: all.getAttribute(ExifInterface.TAG_LENS_MODEL)
        return Tells(all.getAttribute(ExifInterface.TAG_GPS_LATITUDE) != null, camera?.trim()?.ifEmpty { null })
    }
    fun dimensions(width: Int, height: Int): String {
        val millions = width.toDouble() * height / 1_000_000
        return "$width × $height" + if (millions >= 0.95) String.format(Locale.ROOT, " (%.0f megapixels)", millions) else ""
    }

    private fun media(file: File, add: (String, String?) -> Unit) {
        val info = Native.probe(file.path) ?: return
        if (info.hasVideo) add("Picture", "${info.width} × ${info.height}")
        if (info.duration > 0) add("Length", Cut.text(info.duration))
        if (info.hasVideo) add("Video", codec(info.videoCodec))
        if (info.hasAudio) add("Sound", codec(info.audioCodec))
        if (info.duration > 0) {
            val rate = file.length() * 8 / info.duration / 1000
            add("Bit rate", if (rate >= 10_000) String.format(Locale.ROOT, "%.0f Mbit/s", rate / 1000) else if (rate >= 1000) String.format(Locale.ROOT, "%.1f Mbit/s", rate / 1000) else String.format(Locale.ROOT, "%.0f kbit/s", rate))
        }
    }
    private val codecs = mapOf("h264" to "H.264", "hevc" to "HEVC (H.265)", "av1" to "AV1", "vp8" to "VP8", "vp9" to "VP9", "mpeg4" to "MPEG-4", "prores" to "ProRes", "aac" to "AAC", "mp3" to "MP3", "alac" to "Apple Lossless", "flac" to "FLAC",
        "opus" to "Opus", "vorbis" to "Vorbis", "ac3" to "Dolby Digital", "eac3" to "Dolby Digital Plus")
    private fun codec(name: String) = codecs[name] ?: if (name.startsWith("pcm_")) "Uncompressed (PCM)" else name.uppercase()
}

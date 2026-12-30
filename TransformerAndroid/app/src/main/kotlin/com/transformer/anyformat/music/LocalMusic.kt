package com.transformer.anyformat.music

import android.Manifest
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore.Audio.AudioColumns
import android.provider.MediaStore.Audio.Media
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.FileKind
import com.transformer.anyformat.core.Native
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.ui.Permissions
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The user's own audio files: those in this app's folder, wherever they are in the Files tab, and with permission the music that's on the phone already. */
object LocalMusic {
    /** What's written in the files, by the song's [Tune.id]. */
    @Volatile var known: Map<String, Tune> = emptyMap()

    val permission: String get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    /** Whether music outside of this app's folder is found. */
    val isAllowed: Boolean get() = App.hasPhone && Permissions.has(permission)
    fun ask(then: (Boolean) -> Unit) = Permissions.ask(permission, then = then)

    /** The latest first. Slow: not on the main thread. */
    fun find(): List<Tune> {
        val home = Paths.documents
        val mine = home.walk().onEnter { it == home || !it.name.startsWith(".") }.filter { !it.name.startsWith(".") && FileKind.byName(it.name) == FileKind.AUDIO && it.isFile }.map { Tune.file(it) to it.lastModified() }.toList()
        val here = mine.mapTo(HashSet()) { it.first.id }
        val phone = phone()
        // In its own folder this app sees better what's there.
        val others = phone.filter { it.tune.key.startsWith("/") || it.tune.id in here }
        if (others.isNotEmpty()) known = others.associate { it.tune.id to it.tune } + known
        return (mine + others.filter { it.tune.id !in here }.map { it.tune to it.date }).sortedByDescending { it.second }.map { it.first }
    }

    /** Fills in the name, artist and album written in the file. */
    suspend fun read(tune: Tune): Tune = withContext(Dispatchers.IO) {
        val file = tune.file ?: return@withContext tune
        var read = tune
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(file.path)
            fun text(key: Int): String? = reader.extractMetadata(key)?.trim()?.ifEmpty { null }
            read = tune.copy(
                title = text(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: tune.title, artist = text(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: text(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                album = text(MediaMetadataRetriever.METADATA_KEY_ALBUM), duration = text(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toDoubleOrNull()?.div(1000)?.takeIf { it > 0 } ?: tune.duration,
            )
        } catch (_: Exception) {} finally { runCatching { reader.release() } }
        if (read.duration == null) read = read.copy(duration = Native.probe(file.path)?.duration?.takeIf { it > 0 })
        read
    }

    // MARK: What the phone knows

    class Found(val tune: Tune, /** In milliseconds. */ val date: Long)

    /** Every song on the phone, with its names. Without permission only what this app made. */
    fun phone(): List<Found> = rows(Media.EXTERNAL_CONTENT_URI, "${AudioColumns.IS_MUSIC} != 0", "${AudioColumns.DATE_ADDED} DESC")

    /** Songs in one of the phone's own tables. */
    internal fun rows(table: Uri, which: String?, order: String): List<Found> {
        if (!App.hasPhone) return emptyList()
        val found = ArrayList<Found>()
        val columns = arrayOf(AudioColumns.DATA, AudioColumns.TITLE, AudioColumns.ARTIST, AudioColumns.ALBUM, AudioColumns.DURATION, AudioColumns.DATE_ADDED)
        // Some phones refuse with an error instead of an empty answer.
        runCatching {
            App.context.contentResolver.query(table, columns, which, null, order)?.use { row ->
                while (row.moveToNext()) {
                    val plain = Tune.file(File(row.getString(0) ?: continue))
                    val artist = row.getString(2)?.trim()?.takeIf { it.isNotEmpty() && it != "<unknown>" }
                    found += Found(
                        // Without an artist, the "album" is only the folder's name.
                        plain.copy(title = row.getString(1)?.trim()?.ifEmpty { null } ?: plain.title, artist = artist, album = if (artist == null) null else row.getString(3)?.trim()?.takeIf { it.isNotEmpty() && it != "<unknown>" }, duration = row.getLong(4).takeIf { it > 0 }?.div(1000.0)),
                        row.getLong(5) * 1000,
                    )
                }
            }
        }
        return found
    }
}

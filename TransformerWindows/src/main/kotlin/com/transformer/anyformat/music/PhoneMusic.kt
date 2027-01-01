package com.transformer.anyformat.music

import com.transformer.anyformat.core.AppError
import com.transformer.anyformat.core.decodeText
import com.transformer.anyformat.pc.Places
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The music that's on this PC: everything in the Music folder, and the playlists of other programs (M3U files) that lie there. */
object PhoneMusic {
    const val SONGS = "phone library"

    suspend fun read(): Haul {
        val haul = collect()
        if (haul.isEmpty) throw AppError("There’s no music in your Music folder (${Places.of("Music").path}).")
        return haul
    }

    suspend fun collect(): Haul = withContext(Dispatchers.IO) {
        val saved = MusicStore.all.downloads.values.associateBy({ it.file.path }, { it.tune })
        val all = LocalMusic.phone().map { saved[it.tune.file?.path] ?: it.tune }
        val byPath = all.associateBy { it.file?.path?.lowercase() }
        var haul = Haul()
        Places.of("Music").walk().maxDepth(6).filter { it.extension.lowercase() in setOf("m3u", "m3u8") && it.length() < 5_000_000 }.take(200).forEach { list ->
            val tunes = runCatching { decodeText(list.readBytes()).lines() }.getOrDefault(emptyList()).map { it.trim('\uFEFF', ' ') }.filter { it.isNotEmpty() && !it.startsWith("#") }.mapNotNull { line ->
                val file = if (line.startsWith("file:", true)) runCatching { File(java.net.URI(line)) }.getOrNull() else File(line).let { if (it.isAbsolute) it else File(list.parentFile, line) }
                file?.let { runCatching { it.canonicalPath }.getOrNull() }?.let { byPath[it.lowercase()] ?: File(it).takeIf(File::isFile)?.let(Tune::file) }
            }
            if (tunes.isNotEmpty()) haul += Haul.ListOfSongs("phone playlist ${list.nameWithoutExtension}", list.nameWithoutExtension, tunes, isLiked = list.nameWithoutExtension.lowercase() in setOf("favorites", "favourites", "liked songs"))
        }
        if (all.isNotEmpty()) haul += Haul.ListOfSongs(SONGS, "Songs on this PC", all, isWanted = haul.lists.isEmpty(), note = "Every song in your Music folder")
        haul
    }
}

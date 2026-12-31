package com.transformer.anyformat.music

import android.net.Uri
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.AppError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The phone's own music library, which other apps and computers fill. Its songs are files, so they play as they are. */
object PhoneMusic {
    const val SONGS = "phone library"
    private val liked = setOf("favorite songs", "favourite songs", "liked songs", "favorites", "favourites")

    suspend fun read(): Haul {
        val haul = collect()
        if (haul.isEmpty) throw AppError("There’s no music on this phone that other apps can see. Songs you copy to the phone show up here after a moment.")
        return haul
    }

    suspend fun collect(): Haul = withContext(Dispatchers.IO) {
        // What this app saved is known here under its real name.
        val saved = MusicStore.all.downloads.values.associateBy({ it.file.path }, { it.tune })
        fun tunes(found: List<LocalMusic.Found>) = found.map { one -> one.tune.file?.path?.let { saved[it] } ?: one.tune }
        var haul = Haul()
        for ((id, name) in playlists()) {
            val tunes = tunes(LocalMusic.rows(members(id), null, @Suppress("DEPRECATION") android.provider.MediaStore.Audio.Playlists.Members.PLAY_ORDER))
            // The number in the phone's list changes when the file is written anew, the name doesn't.
            if (tunes.isNotEmpty()) haul += Haul.ListOfSongs("phone playlist $name", name, tunes, isLiked = name.lowercase() in liked)
        }
        val library = tunes(LocalMusic.phone())
        if (library.isNotEmpty()) haul += Haul.ListOfSongs(SONGS, "Songs on this phone", library, isWanted = haul.lists.isEmpty(), note = "Every song that’s on this phone")
        haul
    }

    /** Newer systems make them out of the M3U files on the phone. */
    @Suppress("DEPRECATION")
    private fun playlists(): List<Pair<Long, String>> {
        val found = ArrayList<Pair<Long, String>>()
        runCatching {
            val table = android.provider.MediaStore.Audio.Playlists.EXTERNAL_CONTENT_URI
            App.context.contentResolver.query(table, arrayOf(android.provider.MediaStore.Audio.Playlists._ID, android.provider.MediaStore.Audio.Playlists.NAME), null, null, android.provider.MediaStore.Audio.Playlists.NAME)?.use { row ->
                while (row.moveToNext()) found += row.getLong(0) to (row.getString(1)?.ifBlank { null } ?: "Playlist")
            }
        }
        return found
    }
    @Suppress("DEPRECATION") private fun members(id: Long): Uri = android.provider.MediaStore.Audio.Playlists.Members.getContentUri("external", id)
}

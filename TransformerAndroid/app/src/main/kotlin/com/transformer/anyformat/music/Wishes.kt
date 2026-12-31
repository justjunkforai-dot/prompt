package com.transformer.anyformat.music

import android.os.Bundle
import android.provider.MediaStore
import com.transformer.anyformat.core.AppError
import java.text.Normalizer

/** Plays what somebody asked for outside of the app. */
object Wishes {
    const val EMPTY = "There's nothing in there yet. Play and like some songs first."

    suspend fun play(choice: MusicChoice) {
        // Right after the start nobody has looked yet what's on the phone.
        Player.awake()
        Offline.lookNow()
        val tunes = choice.tunes
        if (tunes.isEmpty()) throw AppError(EMPTY)
        Player.play(tunes, shuffled = choice != MusicChoice.mix && choice != MusicChoice.weekly)
    }
    suspend fun play(mix: Mix) { Player.awake(); Player.play(mix.tunes) }

    /** What a sentence means: something of the user's own first, then a song, with similar ones after it. */
    suspend fun find(text: String, extras: Bundle? = null): List<Tune> {
        Player.awake()
        Offline.lookNow()
        val said = plain(text)
        val focus = extras?.getString(MediaStore.EXTRA_MEDIA_FOCUS).orEmpty()
        if (said.isEmpty()) return MusicChoice.mix.tunes.ifEmpty { MusicChoice.liked.tunes.shuffled() }.ifEmpty { Offline.songs.shuffled() }.ifEmpty { throw AppError(EMPTY) }
        mine(said)?.let { return it }
        if (Offline.isOn) {
            val words = said.split(' ')
            return Offline.songs.filter { tune -> plain(tune.title + " " + tune.artist).let { name -> words.all { it in name } } }.ifEmpty { throw AppError("Nothing on this phone is called “$text”, and you're offline.") }
        }
        val found = Music.search(text, "songs").shelves.flatMap { it.items }.filter { it.plays }
        if (found.isEmpty()) throw AppError("Nothing was found for “$text”.")
        // Whoever asks for an artist wants more than one song.
        if (focus == MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE) { val name = plain(extras?.getString(MediaStore.EXTRA_MEDIA_ARTIST) ?: text); found.filter { name in plain(it.artist ?: "") }.takeIf { it.size > 1 }?.let { return it } }
        return found.take(1)
    }
    /** "my liked songs", "the playlist for running" */
    private fun mine(said: String): List<Tune>? {
        val name = said.removePrefix("my playlist ").removePrefix("the playlist ").removePrefix("playlist ").removeSuffix(" playlist")
        MusicStore.all.playlists.firstOrNull { plain(it.name) == name }?.let { list -> return list.tunes.filter { it.plays }.takeIf { it.isNotEmpty() } }
        MusicChoice.entries.firstOrNull { said in it.names }?.let { choice -> return choice.tunes.takeIf { it.isNotEmpty() }?.let { if (choice == MusicChoice.mix || choice == MusicChoice.weekly) it else it.shuffled() } }
        return ForYou.cards.firstOrNull { !it.isReleases && plain(it.title) == said }?.tunes
    }
    fun plain(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(marks, "").lowercase().replace(signs, " ").trim()
    private val marks = Regex("\\p{Mn}+")
    private val signs = Regex("[^\\p{L}\\p{N}]+")
}

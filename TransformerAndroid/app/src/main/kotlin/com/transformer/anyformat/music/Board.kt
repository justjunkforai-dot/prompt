package com.transformer.anyformat.music

import android.graphics.Bitmap
import com.transformer.anyformat.R
import com.transformer.anyformat.core.Prefs
import kotlin.math.abs

/** What the widgets show. */
data class Board(
    val now: Now? = null, val next: List<Song> = emptyList(), val mixes: List<Mix> = emptyList(), val fresh: List<Song> = emptyList(),
    /** New songs since the user last looked. */
    val unseen: Int = 0,
    /** The buttons that have something to play. */
    val ready: Set<Quick> = emptySet(), val haptics: Boolean = false,
) {
    /** The picture is square and small, [tint] its colour. */
    data class Song(val id: String, val title: String, val artist: String, val cover: Bitmap? = null, val tint: Int = TINT)
    data class Now(
        val song: Song, /** What the user wants. */ val isPlaying: Boolean, /** Something is really heard, so time goes on. */ val isMoving: Boolean, val isLiked: Boolean,
        /** In seconds. */
        val time: Double, /** Nought for radio stations. */ val length: Double, val speed: Float = 1f,
        /** When the song began, on the clock that counts from when the phone was switched on, in milliseconds. */
        val began: Long = 0,
    )
    /** [plays]: whether a tap can play it. Albums are looked at first. */
    data class Mix(val id: String, val title: String, val covers: List<Song>, val plays: Boolean)

    /** Nothing happened between the two except that time went by. */
    fun saysTheSameAs(other: Board): Boolean {
        val mine = now; val theirs = other.now
        if (mine == null || theirs == null || !mine.isMoving || !theirs.isMoving || abs(mine.began - theirs.began) >= 2000) return this == other
        return copy(now = mine.copy(time = theirs.time, began = theirs.began)) == other
    }

    companion object { const val TINT = 0xFF3D4252.toInt() }
}

/** The buttons a widget can have. */
@Suppress("EnumEntryName") enum class Quick(val title: String, val sign: Int, /** What opens when there's nothing to play. */ val door: String) {
    search("Search", R.drawable.sign_search, "search"), mix("My mix", R.drawable.w_play, "music"), liked("Liked", R.drawable.sign_liked, "likes"), link("Paste link", R.drawable.w_link, "paste"),
    phone("Downloads", R.drawable.w_phone, "downloads"), weekly("Discover", R.drawable.w_sparks, "music"), often("Favourites", R.drawable.w_repeat, "music"), files("Files", R.drawable.w_folder, "files");

    val choice: MusicChoice? get() = MusicChoice.entries.firstOrNull { it.name == name }

    companion object {
        val usual = listOf(search, mix, liked, link)
        /** What was chosen for a widget. */
        fun of(widget: Int, count: Int): List<Quick> {
            val chosen = Prefs.texts("widget-$widget").mapNotNull { name -> entries.firstOrNull { it.name == name } }
            return if (chosen.size == count) chosen else if (count == 1) listOf(mix) else usual
        }
        fun choose(widget: Int, buttons: List<Quick>?) = Prefs.set("widget-$widget", buttons?.map { it.name })
    }
}

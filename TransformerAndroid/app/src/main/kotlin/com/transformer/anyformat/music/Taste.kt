package com.transformer.anyformat.music

import com.transformer.anyformat.core.SwiftDate
import kotlinx.serialization.Serializable

/** STUB (helper C), from Taste.swift */
@Serializable data class Taste(
    val listens: List<Listen> = emptyList(), val starters: List<Tune> = emptyList(),
    val blockedSongs: Map<String, String> = emptyMap(), val blockedArtists: Map<String, String> = emptyMap(),
    val offered: Map<String, @Serializable(with = SwiftDate::class) Long> = emptyMap(),
) {
    @Serializable data class Listen(val tune: Tune, @Serializable(with = SwiftDate::class) val date: Long, val share: Double, val skipped: Boolean, val automatic: Boolean)
    class Profile
    companion object {
        fun song(tune: Tune): String = tune.title.lowercase() + "|" + (artists(tune).firstOrNull() ?: "")
        fun artists(tune: Tune): List<String> = (tune.artist ?: "").lowercase().split(',', '&').map { it.trim() }.filter { it.isNotEmpty() }
    }
}

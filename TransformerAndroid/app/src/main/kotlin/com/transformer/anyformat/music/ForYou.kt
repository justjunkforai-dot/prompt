package com.transformer.anyformat.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable

@Serializable data class Mix(val id: String, val title: String, val detail: String, val tunes: List<Tune>) { val isReleases: Boolean get() = tunes.firstOrNull()?.kind == "album" }

/** STUB (helper C), from ForYou.swift */
object ForYou {
    @Serializable data class Page(val mixes: List<Mix> = emptyList(), val weekly: Mix? = null, val because: List<Mix> = emptyList())
    data class Favourite(val tune: Tune, val times: Int)
    var taste by mutableStateOf(Taste()); private set
    var page by mutableStateOf(Page()); private set
    var isWorking by mutableStateOf(false); private set
    var problem by mutableStateOf<String?>(null); private set
    val profile: Taste.Profile get() = Taste.Profile()
    val knowsSomething: Boolean get() = false
    fun save() {}
    fun heard(listen: Taste.Listen) {}
    fun start(artists: List<Tune>) {}
    fun follow(artists: List<Tune>) {}
    fun blockSong(tune: Tune) {}
    fun blockArtistOf(tune: Tune) {}
    fun unblockSong(key: String) {}
    fun unblockArtist(key: String) {}
    fun merge(other: Taste) {}
    fun forget() {}
    val onRepeat: List<Tune> get() = emptyList()
    val rediscover: List<Tune> get() = emptyList()
    /** [since] in milliseconds. */
    fun favourites(since: Long, count: Int): List<Favourite> = emptyList()
    val cards: List<Mix> get() = emptyList()
    fun mix(id: String): Mix? = null
    suspend fun refresh(again: Boolean = false) {}
    /** Songs that go with these, for playlists. */
    suspend fun fitting(tunes: List<Tune>, round: Int, count: Int = 10): List<Tune> = emptyList()
}

// More of music.py, from the end of ForYou.swift
suspend fun Music.related(tunes: List<Tune>): List<List<Tune>> = emptyList()
suspend fun Music.follow(tunes: List<Tune>): List<List<Tune>> = emptyList()
suspend fun Music.releases(artists: List<Tune>): List<List<Tune>> = emptyList()
suspend fun Music.starters(): List<Tune> = emptyList()

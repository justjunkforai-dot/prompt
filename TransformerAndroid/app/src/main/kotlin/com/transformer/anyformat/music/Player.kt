package com.transformer.anyformat.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.Prefs
import java.util.UUID
import kotlinx.serialization.Serializable

/** STUB (helper D), from Player.swift: plays the queue, in the app and in the background. Main thread only. */
object Player {
    @Serializable data class Entry(
        val id: String = UUID.randomUUID().toString().uppercase(), val tune: Tune,
        /** Picked by the app, not by the user. */
        val automatic: Boolean = false,
        /** Why it was picked. */
        val reason: String? = null,
    )
    @Suppress("EnumEntryName") @Serializable enum class Repeat { off, all, one }
    sealed interface Sleep { data class At(val time: Long) : Sleep; data object EndOfSong : Sleep }
    /** The moving parts, kept apart so that only the scrubber is drawn again twice a second. */
    object Clock { var time by mutableDoubleStateOf(0.0); var length by mutableDoubleStateOf(0.0) }

    var queue by mutableStateOf<List<Entry>>(emptyList()); private set
    var index by mutableIntStateOf(0); private set
    /** What the user wants; while loading nothing may be heard yet. */
    var isPlaying by mutableStateOf(false); private set
    var isLoading by mutableStateOf(false); private set
    /** "Opus 160 kbps" */
    var format by mutableStateOf(""); private set
    var isLive by mutableStateOf(false); private set
    var isShuffled by mutableStateOf(false); private set
    var showsVideo by mutableStateOf(false); private set
    var sleep by mutableStateOf<Sleep?>(null); private set
    var repeats by mutableStateOf(Repeat.off)
    var speed by mutableStateOf(1f)
    /** The big player. */
    var isOpen by mutableStateOf(false)
    /** Something to read in passing, like a song that was skipped. */
    var notice by mutableStateOf<String?>(null)
    /** Something that needs an answer. */
    var problem by mutableStateOf<Downloader.Problem?>(null)
    val clock = Clock

    /** What's playing right now, for a picture (PlayerSurface or a TextureView). */
    var engine by mutableStateOf<androidx.media3.common.Player?>(null); private set

    val entry: Entry? get() = queue.getOrNull(index)
    val tune: Tune? get() = entry?.tune
    val comingUp: List<Entry> get() = queue.drop(index + 1)
    val autoplays: Boolean get() = Prefs.bool("autoplay", true)
    val isFading: Boolean get() = false
    /** Exactly where it is, between two ticks of the clock. */
    val now: Double get() = clock.time
    val isBuffering: Boolean get() = isLoading

    /** Brings back the queue from last time. Called once when the app starts. */
    fun start() {}
    fun play(tunes: List<Tune>, at: Int = 0, shuffled: Boolean = false) {}
    fun toggle() { if (isPlaying) pause() else resume() }
    fun resume() {}
    fun pause() {}
    fun next() {}
    fun previous() {}
    /** Really the song before, wherever this one is. */
    fun stepBack() {}
    fun jump(entry: Entry) {}
    fun seek(time: Double) {}
    /** Stops the sound under a finger without pausing, and lets it go on. */
    fun hold(on: Boolean) {}
    /** Shows another time while the sound is held. */
    fun preview(time: Double) {}
    fun playNext(tunes: List<Tune>) {}
    fun addToQueue(tunes: List<Tune>) {}
    /** Places count from the first song after the current one. */
    fun move(from: Int, to: Int) {}
    fun remove(places: Set<Int>) {}
    fun clearComingUp() {}
    fun toggleShuffle() {}
    fun startRadio(tune: Tune) {}
    fun playWithDiscoveries(tunes: List<Tune>) {}
    /** Ends everything and forgets the queue. */
    fun close() {}
    fun connectionChanged() {}
    fun plan(asked: Boolean = false, keep: Int = 0) {}
    fun pickAgain() {}
    fun dropPicks() {}
    fun dropBlocked() {}
    fun crossfadeChanged() {}
    fun say(text: String) { notice = text }
    fun setVideo(on: Boolean) {}
    fun sleepUntil(new: Sleep?) {}
    fun nextRepeat() {}
}

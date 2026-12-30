package com.transformer.anyformat.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** What a song does, fifty times a second. */
class Pulse(val bands: List<FloatArray>, val level: FloatArray, val isWhole: Boolean = true) {
    /** STUB (helper C), from Beat.swift */
    fun wave(count: Int): FloatArray = FloatArray(count)
    companion object {
        const val RATE = 50.0
        /** Slow: not on the main thread. */
        fun read(path: String): Pulse? = null
    }
}

/** STUB (helper C), from Beat.swift: the beat of what's playing, for everything that moves with it. */
object Beat {
    data class Pace(val time: Double, val rate: Double)
    var pulse by mutableStateOf<Pulse?>(null); private set
    /** Goes up when the place in the song changed by a jump, a pause or a new speed. */
    var turn by mutableIntStateOf(0); private set
    /** The player answers where it is; null while nothing is heard. */
    var ask: () -> Pace? = { null }
    var file: String? = null; private set
    val isLive: Boolean get() = false
    val isDeaf: Boolean get() = file == null
    val pace: Pace? get() = null
    /** 0…1, for band 0 (bass) to 3 (treble), right now. Cheap: call it in a draw phase every frame. */
    fun strength(band: Int): Float = 0f
    fun play(new: String?) {}
    fun prepare(next: String) {}
    fun check() {}
}

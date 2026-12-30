package com.transformer.anyformat.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** STUB (helper D), from MusicHaptics.swift: the song, to be felt in the hand. */
object MusicHaptics {
    @Suppress("EnumEntryName") enum class Part(val title: String) { whole("Whole song"), beat("Drums and bass"), voice("Voice and melody") }
    var isOn by mutableStateOf(false)
    var part by mutableStateOf(Part.whole)
    var strength by mutableStateOf(0.7)
    /** Seconds the taps come earlier or later, for Bluetooth. */
    var shift by mutableStateOf(0.0)
    var isFelt by mutableStateOf(false); private set
    /** Whether this phone's motor can do more than buzz. */
    val isPossible: Boolean get() = true
    fun refresh(anew: Boolean = false) {}
    fun prepare() {}
    /** A few seconds to try the settings. */
    fun demonstrate() {}
}

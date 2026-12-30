package com.transformer.anyformat.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** STUB (helper D), from Equalizer.swift */
object Equalizer {
    data class Preset(val name: String, val bands: List<Float>)
    val names = listOf("60", "150", "400", "1k", "2.4k", "6k", "10k", "15k")
    val presets: List<Preset> = emptyList()
    var isOn by mutableStateOf(false)
    var bands by mutableStateOf(List(8) { 0f })
    /** Karaoke: the singer gets quieter. */
    var sings by mutableStateOf(false)
    var voice by mutableStateOf(0.25f)
    val isNeeded: Boolean get() = isOn || sings
    val preset: String? get() = presets.firstOrNull { it.bands == bands }?.name
}

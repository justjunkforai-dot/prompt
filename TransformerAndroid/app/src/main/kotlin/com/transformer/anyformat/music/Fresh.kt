package com.transformer.anyformat.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.transformer.anyformat.core.SwiftDate
import kotlinx.serialization.Serializable

/** STUB (helper C), from Fresh.swift. In the background it's woken by WorkManager. */
object Fresh {
    @Serializable data class Arrival(val tune: Tune, @Serializable(with = SwiftDate::class) val date: Long)
    @Serializable data class Memory(val songs: List<Arrival> = emptyList()) { val unseen: Int get() = 0 }
    var memory by mutableStateOf(Memory()); private set
    var isChecking by mutableStateOf(false); private set
    val mix: Mix? get() = null
    fun look() {}
    suspend fun check(again: Boolean = false, most: Int = 96) {}
    /** Asks the system to wake the app now and then. */
    fun plan() {}
    suspend fun wake() {}
}

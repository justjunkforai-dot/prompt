package com.transformer.anyformat.music

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** STUB (helper C), from Offline.swift */
object Offline {
    var isConnected by mutableStateOf(true); private set
    var isMobile by mutableStateOf(false); private set
    var isChosen by mutableStateOf(false)
    var kept by mutableStateOf<Set<String>>(emptySet()); private set
    var cached by mutableStateOf<List<Tune>>(emptyList()); private set
    var isStocking by mutableStateOf(false); private set
    val isOn: Boolean get() = isChosen || !isConnected
    /** Watches the connection. Called once when the app starts. */
    fun start() {}
    fun has(tune: Tune): Boolean = true
    fun canPlay(tune: Tune): Boolean = !isOn || has(tune)
    val songs: List<Tune> get() = emptyList()
    fun look() {}
    suspend fun lookNow() {}
    fun keeps(key: String): Boolean = key in kept
    fun keep(key: String, on: Boolean) {}
    data class KeptList(val key: String, val name: String, val tunes: List<Tune>)
    val lists: List<KeptList> get() = emptyList()
    val mayFetch: Boolean get() = !isOn
    fun sync(after: Double = 2.0) {}
}

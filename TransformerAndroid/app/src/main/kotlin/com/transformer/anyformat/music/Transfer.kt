package com.transformer.anyformat.music

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable

/** STUB (helper C), from Transfer.swift. The phone's own music library stands in for Apple's: MediaStore (songs, and playlists where the system still has them). */
object Transfer {
    @Serializable data class Doubt(val name: Tune, val found: List<Tune> = emptyList()) { val id: String get() = name.id }
    var haul by mutableStateOf<Haul?>(null)
    var step by mutableStateOf<String?>(null); private set
    var done by mutableIntStateOf(0); private set
    var total by mutableIntStateOf(0); private set
    var isFinding by mutableStateOf(false); private set
    var latest by mutableStateOf<List<Tune>>(emptyList()); private set
    var report by mutableStateOf<String?>(null)
    var stopped by mutableStateOf<String?>(null); private set
    var problem by mutableStateOf<String?>(null)
    val doubts: List<Doubt> get() = emptyList()
    fun readPhone() {}
    fun isExport(name: String): Boolean = false
    fun read(files: List<Uri>) {}
    fun read(text: String) {}
    fun stopReading() {}
    fun bring(haul: Haul, chosen: Set<String>, albums: Boolean, artists: Boolean, history: Boolean) {}
    val canSync: Boolean get() = false
    val synced: Long get() = 0
    suspend fun sync(again: Boolean = false) {}
    fun resume(again: Boolean = false) {}
    fun settle(doubt: Doubt, song: Tune) {}
    fun settleAll() {}
    fun leaveOut(doubt: Doubt) {}
}

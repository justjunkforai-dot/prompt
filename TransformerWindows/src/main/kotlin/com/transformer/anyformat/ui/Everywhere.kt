package com.transformer.anyformat.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.transformer.anyformat.core.App
import com.transformer.anyformat.pc.Places
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The rest of the PC: the folders everybody has, and every drive. */
object Everywhere {
    data class Place(val name: String, val folder: File, val isCard: Boolean)
    var places by mutableStateOf<List<Place>>(emptyList()); internal set

    /** Drives and sticks come and go. */
    suspend fun look() {
        if (App.isTested) return
        val now = withContext(Dispatchers.IO) { runCatching { known() + drives() }.getOrNull() } ?: return
        if (now != places) places = now
    }
    private fun known() = listOf("Desktop", "Downloads", "Documents", "Pictures", "Music", "Videos").map { Place(it, Places.of(it), false) }.filter { it.folder.isDirectory }
    private fun drives(): List<Place> = File.listRoots().orEmpty().mapNotNull { drive ->
        // An empty card reader is there, but has no size.
        if (drive.totalSpace <= 0) return@mapNotNull null
        val letter = drive.path.trimEnd('\\')
        val name = runCatching { Files.getFileStore(drive.toPath()).name() }.getOrNull()?.ifBlank { null }
        Place(if (letter.isEmpty()) "This PC" else "${name ?: "Drive"} ($letter)", drive, true)
    }
    /** Nobody has to be asked here. */
    fun ask() {}
}

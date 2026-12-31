package com.transformer.anyformat.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.transformer.anyformat.core.App
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The rest of the phone, for those who want this app to be a file manager: memory, cards and sticks. Android asks for that separately. */
object Everywhere {
    data class Place(val name: String, val folder: File, val isCard: Boolean)

    private val isAllowed: Boolean get() = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() else Permissions.has(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
    /** Empty until it's allowed. */
    var places by mutableStateOf<List<Place>>(emptyList()); internal set

    /** Cards and sticks come and go. */
    suspend fun look() {
        // While no memory is mounted at all, nobody can tell.
        val now = withContext(Dispatchers.IO) { runCatching { if (isAllowed) mounted() else emptyList() }.getOrNull() } ?: return
        if (now != places) places = now
    }
    private fun mounted(): List<Place> {
        val phone = Environment.getExternalStorageDirectory()
        val cards = App.context.getSystemService(StorageManager::class.java).storageVolumes.filter { !it.isPrimary && it.state == Environment.MEDIA_MOUNTED }.mapNotNull { volume ->
            val folder = if (Build.VERSION.SDK_INT >= 30) volume.directory else volume.uuid?.let { File("/storage/$it") }
            folder?.takeIf { it.isDirectory }?.let { Place(volume.getDescription(App.context) ?: it.name, it, true) }
        }
        return listOf(Place("This phone", phone, false)) + cards
    }

    /** Opens the page of the system where it can be turned on. */
    fun ask() {
        if (Build.VERSION.SDK_INT < 30) return Permissions.ask(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) { Library.changed() }
        val own = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${App.context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { App.context.startActivity(own) }.recoverCatching { App.context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Library.fail("This phone has no page for that. Look in Settings under Apps, Special access, All files access.") }
    }
}

package com.transformer.anyformat.ui

import android.content.ContentValues
import android.os.Build
import android.provider.MediaStore
import com.transformer.anyformat.core.App
import java.io.File

/** The phone's own list of ringtones. */
object Ringtones {
    /** Older phones only let apps write there with a permission: on them the user takes the file from its folder. */
    val hasShelf get() = Build.VERSION.SDK_INT >= 29

    /** Not on the main thread. It's no disaster when it doesn't work: the file itself is there, too. */
    fun add(file: File, name: String) {
        if (Build.VERSION.SDK_INT < 29) return
        val all = App.context.contentResolver
        val about = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Audio.Media.TITLE, name)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
            put(MediaStore.Audio.Media.RELATIVE_PATH, android.os.Environment.DIRECTORY_RINGTONES)
            put(MediaStore.Audio.Media.IS_RINGTONE, 1)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val place = runCatching { all.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, about) }.getOrNull() ?: return
        runCatching {
            all.openOutputStream(place)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            all.update(place, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        }.onFailure { runCatching { all.delete(place, null, null) } }
    }
}

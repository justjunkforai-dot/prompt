package com.transformer.anyformat.ui

import android.content.ContentValues
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.transformer.anyformat.core.App
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Puts a picture where the phone's other pictures are. False when that isn't allowed or didn't work. */
internal suspend fun keepPicture(image: Bitmap, name: String): Boolean = withContext(Dispatchers.IO) {
    try {
        if (Build.VERSION.SDK_INT < 29) {
            @Suppress("DEPRECATION") val file = File(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Transformer").apply { mkdirs() }, "$name ${System.currentTimeMillis()}.png")
            file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            MediaScannerConnection.scanFile(App.context, arrayOf(file.path), null, null)
            return@withContext true
        }
        val store = App.context.contentResolver
        val about = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.png"); put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Transformer")
        }
        val place = store.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, about) ?: return@withContext false
        val done = store.openOutputStream(place)?.use { image.compress(Bitmap.CompressFormat.PNG, 100, it) } == true
        if (!done) store.delete(place, null, null)
        done
    } catch (_: Exception) { false }
}

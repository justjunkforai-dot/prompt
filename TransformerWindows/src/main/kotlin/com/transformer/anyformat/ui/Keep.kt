package com.transformer.anyformat.ui

import android.graphics.Bitmap
import com.transformer.anyformat.pc.Places
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Puts a picture into the Pictures folder. False when that didn't work. */
internal suspend fun keepPicture(image: Bitmap, name: String): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        val folder = File(Places.of("Pictures"), "Transformer").apply { mkdirs() }
        val plain = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").trim().trimEnd('.').ifEmpty { "Picture" }
        val file = generateSequence(1) { it + 1 }.map { File(folder, if (it == 1) "$plain.png" else "$plain $it.png") }.first { !it.exists() }
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }.getOrDefault(false)
}

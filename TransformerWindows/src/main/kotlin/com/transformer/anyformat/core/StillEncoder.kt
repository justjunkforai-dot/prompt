package com.transformer.anyformat.core

import android.graphics.Bitmap
import java.io.File

/** HEIC and AVIF are written by the phone's own video encoder. A PC has none that every app may use for that, so these two can be read but not written. */
internal object StillEncoder {
    fun can(ext: String): Boolean = false
    suspend fun write(bitmap: Bitmap, target: File, ext: String, quality: Int): Unit = throw AppError("${ext.uppercase()} can't be written on this PC.")
}

package com.transformer.anyformat.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object Pictures {
    /** The middle of a picture, as a small JPEG. Null when it can't be read. */
    suspend fun square(source: ImageDecoder.Source, side: Int = 600): ByteArray? = withContext(Dispatchers.IO) {
        try {
            // Photos have many millions of pixels. This keeps no more of them than it takes, and turns them upright.
            val image = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val small = min(info.size.width, info.size.height).toDouble()
                decoder.setTargetSize(max(side, (info.size.width * side / small).toInt()), max(side, (info.size.height * side / small).toInt()))
            }
            val middle = Bitmap.createBitmap(image, (image.width - side) / 2, (image.height - side) / 2, side, side)
            ByteArrayOutputStream().also { middle.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
        } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
    }
}

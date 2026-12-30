package com.transformer.anyformat.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.graphics.PathParser
import androidx.core.graphics.createBitmap
import com.transformer.anyformat.music.Tune
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The covers the player shows. */
internal object Faces {
    /** Tests paint their own. */
    var painted: ((Tune) -> ImageBitmap?)? = null
    fun ready(tune: Tune, size: Int): ImageBitmap? = painted?.invoke(tune) ?: Covers.ready(tune, size)
    fun rough(tune: Tune): ImageBitmap? = painted?.invoke(tune) ?: Covers.rough(tune)
    suspend fun load(tune: Tune, size: Int): ImageBitmap? = painted?.invoke(tune) ?: Covers.load(tune, size)
}

/** A square picture in several sizes, each half as big as the one before: so it's sharp at every size, and never flickers while it shrinks. */
internal class Levels(whole: Bitmap) {
    private val all: List<Bitmap> = buildList {
        add(whole)
        while (last().width > 90) add(Bitmap.createScaledBitmap(last(), last().width / 2, last().height / 2, true))
    }
    private val shaders = all.map { BitmapShader(it, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR) }
    private val matrix = Matrix()
    private var fitted = 0f

    /** The one to show at so many pixels, spread over a square of [side]. */
    fun shader(pixels: Float, side: Float): Shader {
        if (side != fitted) { fitted = side; for (i in all.indices) { matrix.setScale(side / all[i].width, side / all[i].height); shaders[i].setLocalMatrix(matrix) } }
        return shaders[level(pixels)]
    }
    fun picture(pixels: Float): Bitmap = all[level(pixels)]
    private fun level(pixels: Float): Int { var i = 0; while (i < all.lastIndex && all[i + 1].width >= pixels * 0.92f) i++; return i }

    companion object {
        private const val LARGEST = 1080
        /** A note on grey, for songs without a cover. */
        val blank by lazy {
            val n = 720
            Levels(createBitmap(n, n).also { image ->
                val canvas = Canvas(image)
                canvas.drawColor(0xFF212225.toInt())
                canvas.translate(n * 0.27f, n * 0.27f)
                canvas.scale(n * 0.46f / 24, n * 0.46f / 24)
                canvas.drawPath(PathParser.createPathFromPathData("M12 3v10.55c-.59-.34-1.27-.55-2-.55-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4V7h4V3h-6z"), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFC4C6CB.toInt() })
            })
        }
        private val made = object : LinkedHashMap<ImageBitmap, Levels>(8, 0.75f, true) { override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ImageBitmap, Levels>?) = size > 5 }
        fun ready(image: ImageBitmap): Levels? = synchronized(made) { made[image] }
        suspend fun of(image: ImageBitmap): Levels = ready(image) ?: withContext(Dispatchers.Default) { square(image.asAndroidBitmap()) }.also { synchronized(made) { made[image] = it } }

        /** At once, for something small. */
        fun quick(image: ImageBitmap): Levels { val plain = image.asAndroidBitmap(); return square(if (min(plain.width, plain.height) <= 420) plain else Bitmap.createScaledBitmap(plain, plain.width * 420 / min(plain.width, plain.height), plain.height * 420 / min(plain.width, plain.height), true)) }

        /** The middle square, like the cover shows it. */
        private fun square(image: Bitmap): Levels {
            val plain = if (image.config == Bitmap.Config.HARDWARE) image.copy(Bitmap.Config.ARGB_8888, false) else image
            val side = min(plain.width, plain.height)
            val n = min(side, LARGEST).coerceAtLeast(1)
            return Levels(createBitmap(n, n).also { Canvas(it).apply { drawColor(0xFF212225.toInt()); drawBitmap(plain, Rect((plain.width - side) / 2, (plain.height - side) / 2, (plain.width + side) / 2, (plain.height + side) / 2), Rect(0, 0, n, n), Paint(Paint.FILTER_BITMAP_FLAG)) } })
        }
    }
}

package com.transformer.anyformat.ui

import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Beside
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.hash
import com.transformer.anyformat.core.writeSafely
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Offline
import com.transformer.anyformat.music.Tune
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Covers from the internet, from files and from the store next to downloads, kept in memory and on disk. Sizes are in pixels. */
object Covers {
    private class Album(bytes: Int) : LruCache<String, ImageBitmap>(bytes) { override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 }
    private val memory = Album(72 shl 20)
    /** The largest picture there is of every cover, whatever size it was loaded for. */
    private val largest = Album(48 shl 20)
    private val lines = Semaphore(6)
    private val folder get() = File(Paths.caches, "covers")
    /** Tests answer in place of the internet. */
    var stub: ((String) -> ByteArray?)? = null

    /** So that places of nearly the same size share a picture. */
    private val steps = intArrayOf(96, 160, 240, 400, 560, 760, 1200)
    fun step(size: Int): Int = steps.firstOrNull { it >= size } ?: steps.last()

    /** The same picture has the same name, whatever size its address asks for. */
    fun name(tune: Tune): String {
        val art = tune.art ?: return tune.id
        return if ("googleusercontent.com/" in art || "ggpht.com/" in art) art.substringBeforeLast("=w", art) else art
    }
    private fun side(image: ImageBitmap) = minOf(image.width, image.height)

    init {
        // Out of sight, the app has no use for pictures, and Android closes the largest apps first.
        if (App.hasPhone) App.context.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) { if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) forget() }
            override fun onConfigurationChanged(new: Configuration) {}
            @Deprecated("Deprecated in Java") override fun onLowMemory() = forget()
        })
    }
    /** What's in memory. The phone still has them. */
    fun forget() { memory.evictAll(); largest.evictAll() }

    /** Only if it's in memory at this size or bigger. */
    fun ready(tune: Tune, size: Int): ImageBitmap? {
        val name = name(tune)
        val step = step(size)
        // Much bigger ones flicker when they're drawn small, and cost more.
        return memory["$name $step"] ?: largest[name]?.takeIf { side(it) in step..step * 2 }
    }
    /** Any size that's in memory, to begin with. */
    fun rough(tune: Tune): ImageBitmap? = largest[name(tune)]
    /** Whether there's any hope for a picture. */
    fun mayExist(tune: Tune) = tune.art != null || tune.stills(0).isNotEmpty() || tune.source == "file" || tune.id in MusicStore.all.downloads

    suspend fun load(tune: Tune, size: Int): ImageBitmap? {
        ready(tune, size)?.let { return it }
        if (!mayExist(tune)) return null
        val step = step(size)
        return withContext(Dispatchers.IO) {
            inTurn(name(tune)) {
                ready(tune, size) ?: run {
                    // A larger one is already here: no need to ask the internet for a small one.
                    val near = rough(tune)?.takeIf { side(it) >= step }
                    val made = (if (near != null) shrink(near.asAndroidBitmap(), step) else data(tune, step)?.let { decode(it, step) }) ?: return@run null
                    currentCoroutineContext().ensureActive()
                    made.prepareToDraw()
                    keep(tune, step, made.asImageBitmap())
                }
            }
        }
    }
    private fun keep(tune: Tune, step: Int, image: ImageBitmap): ImageBitmap {
        val name = name(tune)
        memory.put("$name $step", image)
        if ((largest[name]?.let(::side) ?: 0) < side(image)) largest.put(name, image)
        return image
    }

    private class Turn { val mutex = Mutex(); var waiting = 0 }
    private val turns = HashMap<String, Turn>()
    /** The same cover is often in several rows at once: it's fetched for the first, and the others find it here. */
    private suspend fun <T> inTurn(name: String, work: suspend () -> T): T {
        val turn = synchronized(turns) { turns.getOrPut(name, ::Turn).also { it.waiting++ } }
        try { return turn.mutex.withLock { work() } } finally { synchronized(turns) { if (--turn.waiting == 0) turns.remove(name) } }
    }

    private suspend fun data(tune: Tune, step: Int): ByteArray? {
        suspend fun still() = tune.stills(step).firstNotNullOfOrNull { fetch(it)?.takeIf(::isPicture) }
        val art = tune.art ?: return (tune.file ?: MusicStore.file(tune)?.file)?.let(::inside) ?: still()
        if (art.startsWith("file:")) return runCatching { File(URI(art)).readBytes() }.getOrNull()
        if (art.startsWith("own:")) return Beside.data("covers", art)
        // What was put next to a download is sharp enough for lists, and for everything when there's nothing better.
        if (step <= KEPT || Offline.isOn) Beside.data("covers", art)?.let { return it }
        val url = tune.cover(step) ?: return null
        // Not every picture exists in every size.
        return fetch(url)?.takeIf(::isPicture) ?: (if (art != url) fetch(art)?.takeIf(::isPicture) else null) ?: Beside.data("covers", art) ?: still()
    }
    /** The cover inside of a song file. */
    private fun inside(file: File): ByteArray? {
        val reader = MediaMetadataRetriever()
        return try { reader.setDataSource(file.path); reader.embeddedPicture } catch (_: Exception) { null } finally { runCatching { reader.release() } }
    }

    private suspend fun fetch(url: String): ByteArray? {
        val file = File(folder, hash(url))
        if (file.isFile) { file.setLastModified(System.currentTimeMillis()); runCatching { return file.readBytes() } }
        if (Offline.isOn) return null
        return lines.withPermit { download(url) }?.also { runCatching { file.writeSafely(it) }; if (written.getAndIncrement() % 200 == 0) tidy() }
    }
    private suspend fun download(url: String): ByteArray? {
        stub?.let { return it(url) }
        if (App.isTested) return null
        val line = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull() ?: return null
        try {
            line.connectTimeout = 12_000
            line.readTimeout = 20_000
            if (line.responseCode != 200) return null
            val out = ByteArrayOutputStream()
            val piece = ByteArray(1 shl 15)
            line.inputStream.use { input ->
                while (true) {
                    val n = input.read(piece)
                    if (n < 0) break
                    out.write(piece, 0, n)
                    // Nobody waits for it any more, or it isn't a cover but something endless.
                    currentCoroutineContext().ensureActive()
                    if (out.size() > 24 shl 20) return null
                }
            }
            return out.toByteArray()
        } catch (_: java.io.IOException) { return null } finally { line.disconnect() }
    }
    private val written = AtomicInteger()
    /** Keeps the covers on disk below 200 MB; those that weren't looked at for the longest time go first. */
    private fun tidy() {
        val files = folder.listFiles().orEmpty().sortedBy { it.lastModified() }
        var all = files.sumOf { it.length() }
        if (all > 200L shl 20) for (file in files) { if (all < 150L shl 20) break; all -= file.length(); file.delete() }
    }

    private fun isPicture(data: ByteArray): Boolean {
        val look = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(data, 0, data.size, look)
        return look.outWidth > 0
    }
    /** Into the graphics chip's own memory where that works, so that scrolling never waits for a picture. */
    private fun decode(data: ByteArray, step: Int): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(data))) { decoder, info, _ ->
            val side = minOf(info.size.width, info.size.height)
            if (side > step) decoder.setTargetSize((info.size.width.toLong() * step / side).toInt(), (info.size.height.toLong() * step / side).toInt())
            if (App.isTested) decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }

    private fun soft(bitmap: Bitmap): Bitmap? = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
    private fun shrink(bitmap: Bitmap, step: Int): Bitmap? = try {
        var now = soft(bitmap)
        // In halves: in one go, fine details would turn into noise.
        while (now != null && minOf(now.width, now.height) > step) {
            val part = maxOf(0.5f, step.toFloat() / minOf(now.width, now.height))
            now = Bitmap.createScaledBitmap(now, (now.width * part).roundToInt().coerceAtLeast(1), (now.height * part).roundToInt().coerceAtLeast(1), true)
        }
        if (bitmap.config == Bitmap.Config.HARDWARE) now?.copy(Bitmap.Config.HARDWARE, false) ?: now else now
    } catch (_: OutOfMemoryError) { null }

    /** For songs that are kept: their cover stays with them, for when there's no internet. */
    suspend fun keep(tune: Tune) = withContext(Dispatchers.IO) {
        val art = tune.art ?: return@withContext
        if (art.startsWith("file:") || art.startsWith("own:") || Beside.data("covers", art) != null) return@withContext
        val data = tune.cover(KEPT)?.let { fetch(it) }?.takeIf(::isPicture) ?: return@withContext
        Beside.keep(data, "covers", art)
    }
    private const val KEPT = 400

    // MARK: Colours

    /** What a cover is made of, dark enough for white text on it. */
    data class Shades(val main: Color, val second: Color, val third: Color)
    private val shades = LruCache<String, Shades>(300)
    fun knownShades(tune: Tune): Shades? = shades[name(tune)]
    suspend fun shades(tune: Tune): Shades? {
        val name = name(tune)
        shades[name]?.let { return it }
        val image = rough(tune) ?: load(tune, 96) ?: return null
        return withContext(Dispatchers.Default) {
            val small = soft(image.asAndroidBitmap())?.let { Bitmap.createScaledBitmap(it, SIDE, SIDE, true) } ?: return@withContext null
            val pixels = IntArray(SIDE * SIDE)
            small.getPixels(pixels, 0, SIDE, 0, 0, SIDE, SIDE)
            mixed(pixels).also { shades.put(name, it) }
        }
    }
    private const val SIDE = 24

    /** The colours that say the most, not the ones that cover the most: a small red thing on a grey wall makes a red page. */
    fun mixed(pixels: IntArray): Shades {
        val hues = 12
        val red = FloatArray(hues + 1); val green = FloatArray(hues + 1); val blue = FloatArray(hues + 1); val worth = FloatArray(hues + 1)
        val hsv = FloatArray(3)
        for (pixel in pixels) {
            android.graphics.Color.colorToHSV(pixel, hsv)
            val vivid = hsv[1] * hsv[2]
            val place = if (vivid < 0.12f) hues else (hsv[0] / 360f * hues).toInt().coerceIn(0, hues - 1)
            val weight = if (place == hues) 0.12f else 0.1f + vivid * vivid * 3f
            red[place] += weight * (pixel shr 16 and 255); green[place] += weight * (pixel shr 8 and 255); blue[place] += weight * (pixel and 255); worth[place] += weight
        }
        fun color(place: Int, light: Float): Color {
            val w = maxOf(0.0001f, worth[place])
            android.graphics.Color.RGBToHSV((red[place] / w).toInt().coerceIn(0, 255), (green[place] / w).toInt().coerceIn(0, 255), (blue[place] / w).toInt().coerceIn(0, 255), hsv)
            if (place != hues) hsv[1] = (hsv[1] * 1.3f).coerceAtMost(0.86f)
            hsv[2] = hsv[2].coerceAtLeast(0.2f)
            val c = Color(android.graphics.Color.HSVToColor(hsv))
            val bright = 0.3f * c.red + 0.59f * c.green + 0.11f * c.blue
            val part = minOf(1f, light / bright)
            return Color(c.red * part, c.green * part, c.blue * part)
        }
        val order = (0..hues).filter { worth[it] > 0 }.sortedByDescending { worth[it] }
        val first = order.firstOrNull() ?: hues
        fun far(a: Int, b: Int) = a == hues || b == hues || minOf((a - b + hues) % hues, (b - a + hues) % hues) > 1
        val total = worth.sum()
        val second = order.firstOrNull { it != first && far(it, first) && worth[it] > total * 0.06f }
        val third = order.firstOrNull { it != first && it != second && (second == null || far(it, second)) && worth[it] > total * 0.05f }
        return Shades(color(first, 0.36f), color(second ?: first, if (second == null) 0.2f else 0.3f), color(third ?: first, if (third == null) 0.46f else 0.34f))
    }
}

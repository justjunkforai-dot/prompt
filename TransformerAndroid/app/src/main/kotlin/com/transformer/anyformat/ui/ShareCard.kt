package com.transformer.anyformat.ui

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.music.Tune
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What a card is made with. Everything is in points: a card is 360 of them wide and has three pixels for each. */
class CardPaper {
    private val measurer = TextMeasurer(createFontFamilyResolver(App.context), LocaleList.current, Density(SCALE, 1f), LayoutDirection.Ltr, 0)

    /** Words in at most so many [lines], made smaller down to [least] of their size when they don't fit. Those that fill the [width] stand on the side where their writing begins. */
    fun words(text: String, size: Float, weight: Int, width: Float, light: Float = 1f, lines: Int = 1, least: Float = 1f, fills: Boolean = false): TextLayoutResult {
        val room = (width * SCALE).toInt()
        var part = 1f
        while (true) {
            val style = TextStyle(Color.White.copy(light), (size * part).sp, FontWeight(weight), fontFamily = Letters, lineHeight = (size * part * 1.2f).sp, textDirection = TextDirection.Content)
            val made = measurer.measure(text, style, TextOverflow.Ellipsis, maxLines = lines, constraints = Constraints(if (fills) room else 0, room))
            if (!made.hasVisualOverflow || part <= least) return made
            part = max(least, part - 0.05f)
        }
    }
    companion object { const val WIDTH = 360f; const val SCALE = 3f }
}
/** How high words are, in points. */
val TextLayoutResult.high: Float get() = size.height / CardPaper.SCALE
val TextLayoutResult.wide: Float get() = size.width / CardPaper.SCALE

/** Draws in points. */
class CardPen(private val page: DrawScope) {
    fun words(text: TextLayoutResult, x: Float, y: Float) = page.drawText(text, topLeft = Offset(x * CardPaper.SCALE, y * CardPaper.SCALE))
    /** The cover, or a note where there's none. */
    fun cover(image: ImageBitmap?, x: Float, y: Float, side: Float, radius: Float, floats: Boolean = false) = with(page) {
        val spot = Rect(Offset(x, y) * CardPaper.SCALE, Size(side, side) * CardPaper.SCALE)
        val round = Path().apply { addRoundRect(RoundRect(spot, androidx.compose.ui.geometry.CornerRadius(radius * CardPaper.SCALE))) }
        if (image == null) {
            drawPath(round, Color.White, 0.12f)
            // A note: two heads, two stems and a beam.
            val u = spot.width / 24
            fun at(a: Float, b: Float) = Offset(spot.left + a * u, spot.top + b * u)
            drawOval(Theme.silver, at(6.6f, 14.6f), Size(4 * u, 3.1f * u)); drawOval(Theme.silver, at(13.4f, 13.2f), Size(4 * u, 3.1f * u))
            drawRect(Color(0xFFDADADA), at(9.7f, 7.6f), Size(0.9f * u, 8.6f * u)); drawRect(Color(0xFFDADADA), at(16.5f, 6.2f), Size(0.9f * u, 8.6f * u))
            drawPath(Path().apply { moveTo(at(9.7f, 7.2f).x, at(9.7f, 7.2f).y); lineTo(at(17.4f, 5.6f).x, at(17.4f, 5.6f).y); lineTo(at(17.4f, 7.9f).x, at(17.4f, 7.9f).y); lineTo(at(9.7f, 9.5f).x, at(9.7f, 9.5f).y); close() }, Color(0xFFE6E6E6))
            return@with
        }
        if (floats) drawContext.canvas.nativeCanvas.drawRoundRect(spot.left, spot.top, spot.right, spot.bottom, radius * CardPaper.SCALE, radius * CardPaper.SCALE, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF222222.toInt(); setShadowLayer(22 * CardPaper.SCALE, 0f, 10 * CardPaper.SCALE, 0x80000000.toInt()) })
        val part = min(image.width, image.height)
        clipPath(round) { drawImage(image, IntOffset((image.width - part) / 2, (image.height - part) / 2), IntSize(part, part), IntOffset(spot.left.roundToInt(), spot.top.roundToInt()), IntSize(ceil(spot.width).toInt(), ceil(spot.height).toInt()), filterQuality = FilterQuality.High) }
    }
}

object CardPictures {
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

    /** Puts a picture where the phone's other pictures are. False when that isn't allowed or didn't work. */
    suspend fun save(image: Bitmap, name: String): Boolean = withContext(Dispatchers.IO) {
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

    /** As a file it keeps its name and every pixel. */
    suspend fun file(image: Bitmap, name: String): File? = withContext(Dispatchers.IO) {
        try { File(Paths.fresh(), "$name.png").also { file -> file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) } } } catch (_: java.io.IOException) { null }
    }

    /** What a card shows of a song: its cover, and one lively colour from every quarter of it. */
    class Look(val cover: ImageBitmap?, val tints: List<Color>)
    suspend fun look(tune: Tune?): Look {
        val cover = tune?.let { Faces.load(it, 560) } ?: return Look(null, emptyList())
        val tints = Pools.of(cover)?.tints.orEmpty()
        // What lies in the graphics chip's memory can't be drawn on paper.
        val soft = cover.asAndroidBitmap().let { image -> if (image.config == Bitmap.Config.HARDWARE) withContext(Dispatchers.Default) { image.copy(Bitmap.Config.ARGB_8888, false) } else image }
        return Look(soft?.asImageBitmap(), tints)
    }

    /** Draws a card in the colours of a cover. [plan] lays it out and says how high it gets, and how the rest is drawn. */
    suspend fun draw(tints: List<Color>, plan: CardPaper.() -> Pair<Float, CardPen.() -> Unit>): Bitmap = withContext(Dispatchers.Default) {
        val (high, content) = CardPaper().plan()
        val size = Size(CardPaper.WIDTH * CardPaper.SCALE, ceil(high * CardPaper.SCALE))
        val image = Bitmap.createBitmap(size.width.toInt(), size.height.toInt(), Bitmap.Config.ARGB_8888)
        CanvasDrawScope().draw(Density(CardPaper.SCALE, 1f), LayoutDirection.Ltr, Canvas(image.asImageBitmap()), size) { light(tints); CardPen(this).content() }
        image
    }

    /** The lively colours of a cover, dark enough for white text. Without a cover it's the same steel as everywhere else. */
    private fun DrawScope.light(tints: List<Color>) {
        drawRect(Theme.ink)
        val far = max(size.width, size.height) * 0.85f
        listOf(Offset.Zero, Offset(size.width, 0f), Offset(size.width, size.height), Offset(0f, size.height)).forEachIndexed { n, corner ->
            val color = tints.getOrNull(n) ?: Color(0.55f, 0.60f, 0.72f)
            drawRect(Brush.radialGradient(listOf(color.copy(if (tints.isEmpty()) 0.16f else 0.62f), color.copy(0f)), corner, far))
        }
        drawRect(Brush.verticalGradient(listOf(Color.Black.copy(0.18f), Color.Black.copy(0.46f))))
    }
}

/** The two things one does with a finished card. [name] is what the picture is called when it's sent. */
@Composable fun CardButtons(image: Bitmap?, name: String, modifier: Modifier = Modifier) = Column(modifier.widthIn(max = 420.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
    val scope = rememberCoroutineScope()
    var isSaved by remember(image) { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }
    var isRefused by remember { mutableStateOf(false) }
    val title = remember(name) { name.replace(Regex("""[/\\:?%*|"<>\p{Cntrl}]"""), "-").take(80).trimEnd { it.isHighSurrogate() } }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SilverButton("Share", Modifier.weight(1f).testTag("card-share"), Icons.Rounded.Share, image != null) { scope.launch { CardPictures.file(image ?: return@launch, title)?.let { Share.files(listOf(it)) } } }
        GlassButton(if (isSaved) "Saved" else "Save", Modifier.weight(1f).testTag("card-save"), if (isSaved) Icons.Rounded.Check else Icons.Rounded.Download, image != null && !isSaved && !isBusy) {
            // It takes a moment, and a second touch would make a second picture.
            isBusy = true
            scope.launch { val done = CardPictures.save(image ?: return@launch, title); isBusy = false; if (done) Feel.success(); isSaved = done; isRefused = !done }
        }
    }
    if (isRefused) Text("It couldn't be saved. Transformer needs to be allowed to add pictures, and there has to be room for them.", style = Type.footnote, color = Theme.second, textAlign = TextAlign.Center)
}

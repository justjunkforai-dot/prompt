package com.transformer.anyformat.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.FileKind
import com.transformer.anyformat.core.Media
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Vault
import com.transformer.anyformat.core.hash
import java.io.File
import java.util.Collections
import java.util.zip.ZipFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Small pictures of files, for lists. They stay in memory and on disk until the file changes. */
object Thumbs {
    private const val SIDE = 192
    /** For the grid. */
    private const val LARGE = 384
    private const val MOST = 60L shl 20
    private val memory = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 16).toInt()) { override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 }
    /** Asked for once, and there was nothing to show. */
    private val without = Collections.synchronizedSet(HashSet<String>())
    private val gate = Semaphore(3)
    private val home: File by lazy {
        File(Paths.caches, "thumbs").apply {
            mkdirs()
            // The oldest go when there are too many.
            var used = 0L
            listFiles().orEmpty().sortedByDescending { it.lastModified() }.forEach { used += it.length(); if (used > MOST) it.delete() }
        }
    }

    fun has(kind: FileKind) = kind in setOf(FileKind.IMAGE, FileKind.VIDEO, FileKind.AUDIO, FileKind.PDF, FileKind.DOCUMENT, FileKind.TABLE, FileKind.FONT, FileKind.ARCHIVE)
    private fun name(item: FileItem, isLarge: Boolean) = if (isLarge) item.picture + "|large" else item.picture
    fun ready(item: FileItem, isLarge: Boolean = false): ImageBitmap? = memory[name(item, isLarge)]

    suspend fun load(item: FileItem, isLarge: Boolean = false): ImageBitmap? {
        val name = name(item, isLarge)
        ready(item, isLarge)?.let { return it }
        if (name in without || !has(item.kind)) return null
        val made = withContext(Dispatchers.IO) { runCatching { kept(item.file, item.kind, name, if (isLarge) LARGE else SIDE) }.onFailure { if (it is CancellationException) throw it }.getOrNull() }
        if (made == null) { without += name; return null }
        return made.asImageBitmap().also { it.prepareToDraw(); memory.put(name, it) }
    }

    /** For other apps, which ask in their own sizes. Not on the main thread. */
    suspend fun bitmap(file: File, side: Int): Bitmap? { val item = FileItem.of(file); return if (has(item.kind)) kept(file, item.kind, "${item.picture}|$side", side) else null }

    private suspend fun kept(file: File, kind: FileKind, name: String, side: Int): Bitmap? {
        // No trace on the disk of what's private.
        if (Vault.holds(file)) return runCatching { quick(file, kind, side) }.getOrNull() ?: slow(file, kind, side)
        val place = File(home, hash("$name|$side"))
        if (place.isFile) BitmapFactory.decodeFile(place.path)?.let { return it }
        // Reading a frame with FFmpeg can wait for a long conversion: that must not hold up the quick ones.
        val made = gate.withPermit { runCatching { quick(file, kind, side) }.getOrNull() } ?: slow(file, kind, side) ?: return null
        val draft = File(home, "${place.name}.${System.nanoTime()}")
        runCatching { draft.outputStream().use { made.compress(if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP, 86, it) }; draft.renameTo(place) }.onFailure { draft.delete() }
        return made
    }

    private suspend fun quick(file: File, kind: FileKind, side: Int): Bitmap? = when (kind) {
        FileKind.IMAGE -> Pictures.small(ImageDecoder.createSource(file), side)
        FileKind.VIDEO -> asked(file) { it.getScaledFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, side * 2, side * 2) }
        FileKind.AUDIO -> asked(file) { it.embeddedPicture }?.let { Pictures.small(ImageDecoder.createSource(java.nio.ByteBuffer.wrap(it)), side) }
        FileKind.PDF -> PdfPaper.open(file).use { it.page(0, side) }
        FileKind.FONT -> letters(file, side)
        else -> inside(file, side)
    }

    private suspend fun slow(file: File, kind: FileKind, side: Int): Bitmap? {
        val pictured = kind == FileKind.VIDEO || kind == FileKind.IMAGE && file.extension.lowercase() !in setOf("svg", "svgz")
        // Android doesn't look for covers in these.
        if (!pictured && !(kind == FileKind.AUDIO && file.extension.lowercase() in setOf("opus", "ogg", "oga", "flac", "wma", "ape", "mka", "wv"))) return null
        return Paths.cleaningUp {
            val png = File(Paths.temporary(), "frame.png")
            try { if (pictured) Media.poster(file, png) else Media.ffmpeg(listOf("-i", file.path, "-map", "0:v:0", "-frames:v", "1", png.path)) } catch (e: CancellationException) { throw e } catch (_: Exception) {}
            if (png.length() > 0) Pictures.small(ImageDecoder.createSource(png), side) else null
        }
    }

    private fun <T> asked(file: File, question: (MediaMetadataRetriever) -> T?): T? {
        val reader = MediaMetadataRetriever()
        return try { reader.setDataSource(file.path); question(reader) } finally { runCatching { reader.release() } }
    }

    /** Office files and e-books often carry a picture of themselves, and comics are nothing else. */
    private fun inside(file: File, side: Int): Bitmap? {
        if (file.extension.lowercase() == "apk") return sign(file, side)
        ZipFile(file).use { zip ->
            fun isPicture(name: String) = FileKind.byName(name) == FileKind.IMAGE && !name.endsWith(".svg", true)
            val entries = zip.entries().asSequence().filter { !it.isDirectory && isPicture(it.name) }.take(4000).toList()
            val best = listOf("docProps/thumbnail.jpeg", "docProps/thumbnail.png", "Thumbnails/thumbnail.png", "QuickLook/Thumbnail.jpg", "preview.jpg").firstNotNullOfOrNull { name -> entries.firstOrNull { it.name == name } }
                ?: when (file.extension.lowercase()) {
                    "epub" -> entries.firstOrNull { "cover" in it.name.lowercase() }
                    "cbz" -> Folders.byName(entries) { it.name }.firstOrNull()
                    else -> null
                } ?: return null
            if (best.size > 40 shl 20) return null
            return Pictures.small(ImageDecoder.createSource(java.nio.ByteBuffer.wrap(zip.getInputStream(best).use { it.readBytes() })), side)
        }
    }
    private fun sign(file: File, side: Int): Bitmap? {
        val packages = App.context.packageManager
        val about = packages.getPackageArchiveInfo(file.path, 0)?.applicationInfo ?: return null
        about.sourceDir = file.path
        about.publicSourceDir = file.path
        val icon = about.loadIcon(packages)
        return Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { icon.setBounds(0, 0, side, side); icon.draw(Canvas(it)) }
    }
    private fun letters(file: File, side: Int): Bitmap? {
        val face = Typeface.Builder(file).build() ?: return null
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE6E6E6.toInt(); typeface = face; textSize = side * 0.5f; textAlign = Paint.Align.CENTER }
        val box = android.graphics.Rect().also { paint.getTextBounds("Aa", 0, 2, it) }
        if (box.isEmpty) return null
        return Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { Canvas(it).drawText("Aa", side / 2f, side / 2f - box.exactCenterY(), paint) }
    }

    fun symbol(kind: FileKind): ImageVector = when (kind) {
        FileKind.FOLDER -> Icons.Rounded.Folder
        FileKind.IMAGE -> Icons.Rounded.Image
        FileKind.VIDEO -> Icons.Rounded.Movie
        FileKind.AUDIO -> Icons.Rounded.Audiotrack
        FileKind.PDF -> Icons.Rounded.PictureAsPdf
        FileKind.DOCUMENT -> Icons.Rounded.Description
        FileKind.TABLE -> Icons.Rounded.TableChart
        FileKind.DATA, FileKind.TEXT -> Icons.Rounded.Code
        FileKind.SUBTITLE -> Icons.Rounded.ClosedCaption
        FileKind.MODEL -> Icons.Rounded.ViewInAr
        FileKind.FONT -> Icons.Rounded.TextFields
        FileKind.ARCHIVE -> Icons.Rounded.FolderZip
        FileKind.OTHER -> @Suppress("DEPRECATION") Icons.Rounded.InsertDriveFile
    }
}

/** An icon in silver instead of plain white. */
@Composable fun SilverIcon(icon: ImageVector, size: Dp, modifier: Modifier = Modifier) = Icon(icon, null, modifier.size(size).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent { drawContent(); drawRect(Theme.silver, blendMode = BlendMode.SrcAtop) }, Color.White)

@Composable fun Thumbnail(item: FileItem, modifier: Modifier = Modifier, isLarge: Boolean = false) {
    var picture by remember(item.picture) { mutableStateOf(Thumbs.ready(item, isLarge)) }
    val light = remember(item.picture) { Animatable(if (picture == null) 0f else 1f) }
    val isThere by remember(item.picture) { derivedStateOf { light.value >= 1f } }
    if (Thumbs.has(item.kind)) LaunchedEffect(item.picture) {
        if (picture == null) picture = Thumbs.load(item, isLarge)
        if (picture != null) light.animateTo(1f, Motion.fade())
    }
    Box(modifier.clip(RoundedCornerShape(11.dp)).background(Color.White.copy(0.08f)), Alignment.Center) {
        val found = picture
        if (!isThere) SilverIcon(Thumbs.symbol(item.kind), if (isLarge) 38.dp else 24.dp, Modifier.graphicsLayer { alpha = 1f - light.value })
        if (found != null) {
            // Pages are shown whole, everything else fills the square.
            val whole = item.kind == FileKind.PDF || item.kind == FileKind.DOCUMENT || item.kind == FileKind.TABLE
            Image(found, null, Modifier.fillMaxSize().graphicsLayer { alpha = light.value }.then(if (whole) Modifier.padding(4.dp) else Modifier), contentScale = if (whole) ContentScale.Fit else ContentScale.Crop)
            if (item.kind == FileKind.VIDEO) Box(Modifier.align(Alignment.BottomEnd).padding(3.dp).size(16.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(0.55f)), Alignment.Center) { Icon(Icons.Rounded.PlayArrow, null, Modifier.size(12.dp), Color.White) }
        }
    }
}

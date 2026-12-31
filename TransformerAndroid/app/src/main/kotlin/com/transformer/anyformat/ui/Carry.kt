package com.transformer.anyformat.ui

import android.content.ClipData
import android.content.ClipDescription
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.net.Uri
import android.view.View
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.rounded.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import java.io.File

/** Hands files to whatever they're dropped on, also in the app next to this one. */
internal fun carry(view: View, files: List<File>) {
    val uris = files.filter { it.isFile }.mapNotNull { runCatching { Share.uri(it) }.getOrNull() }
    val clip = ClipData(ClipDescription(if (files.size == 1) files[0].name else "${files.size} files", files.filter { it.isFile }.map(Share::type).distinct().ifEmpty { listOf("text/plain") }.toTypedArray()),
        if (uris.isEmpty()) ClipData.Item(files.joinToString("\n") { it.name }) else ClipData.Item(uris[0])).apply { for (uri in uris.drop(1)) addItem(ClipData.Item(uri)) }
    // Folders can only be moved around in here.
    val flags = if (uris.isEmpty()) 0 else View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_GLOBAL_URI_READ
    runCatching { view.startDragAndDrop(clip, Ghost(view, if (files.size == 1) files[0].name else "${files.size} files"), Carried(files), flags) }
}
private class Carried(val files: List<File>)

/** The name on a small pane, under the finger. */
private class Ghost(view: View, private val name: String) : View.DragShadowBuilder(view) {
    private val dp = view.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 15 * dp }
    private val text = android.text.TextUtils.ellipsize(name, android.text.TextPaint(paint), 220 * dp, android.text.TextUtils.TruncateAt.MIDDLE).toString()
    private val width = paint.measureText(text) + 36 * dp
    override fun onProvideShadowMetrics(size: Point, touch: Point) { size.set(width.toInt(), (44 * dp).toInt()); touch.set((width / 2).toInt(), (58 * dp).toInt().coerceAtMost((44 * dp).toInt())) }
    override fun onDrawShadow(canvas: Canvas) {
        paint.color = 0xF22B2D32.toInt()
        canvas.drawRoundRect(0f, 0f, width, 44 * dp, 22 * dp, 22 * dp, paint)
        paint.color = android.graphics.Color.WHITE
        canvas.drawText(text, 18 * dp, 22 * dp - (paint.ascent() + paint.descent()) / 2, paint)
    }
}

/** Takes files that are pulled around inside of the app. */
@Composable fun Modifier.takes(over: (Boolean) -> Unit, drop: (List<File>) -> Unit): Modifier {
    val hover by rememberUpdatedState(over)
    val take by rememberUpdatedState(drop)
    val target = remember {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) = hover(true)
            override fun onExited(event: DragAndDropEvent) = hover(false)
            override fun onEnded(event: DragAndDropEvent) = hover(false)
            override fun onDrop(event: DragAndDropEvent): Boolean { hover(false); val files = event.carried ?: return false; take(files); return true }
        }
    }
    return dragAndDropTarget({ it.carried != null }, target)
}
/** Our own files on their way, or nothing when they come from another app. */
val DragAndDropEvent.carried: List<File>? get() = (toAndroidDragEvent().localState as? Carried)?.files

/** Files from other apps can be dropped anywhere on the screen, and so can links. */
@Composable internal fun Modifier.receives(folder: File, over: (Boolean) -> Unit): Modifier {
    val activity = LocalActivity.current
    val target = remember(folder, activity) {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) = over(true)
            override fun onExited(event: DragAndDropEvent) = over(false)
            override fun onEnded(event: DragAndDropEvent) = over(false)
            override fun onDrop(event: DragAndDropEvent): Boolean {
                over(false)
                event.carried?.let { files -> if (files.any { it.parentFile != folder }) Library.move(files, folder); return true }
                val drop = event.toAndroidDragEvent()
                // Lasts as long as this window, which is long enough to copy them.
                activity?.requestDragAndDropPermissions(drop)
                val clip = drop.clipData ?: return false
                val uris = (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
                val files = uris.filter { it.scheme == "content" || it.scheme == "file" }
                val link = uris.map(Uri::toString).firstOrNull { it.startsWith("http") } ?: (0 until clip.itemCount).firstNotNullOfOrNull { n -> clip.getItemAt(n).text?.let { Regex("https?://\\S+").find(it)?.value } }
                if (files.isNotEmpty()) Library.add(files) else if (link != null) Library.linking = link else return false
                Feel.success()
                return true
            }
        }
    }
    return dragAndDropTarget({ true }, target)
}

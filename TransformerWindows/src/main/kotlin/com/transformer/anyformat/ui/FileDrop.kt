@file:OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)

package com.transformer.anyformat.ui

import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.App
import com.transformer.anyformat.music.MusicRoute
import com.transformer.anyformat.music.Player
import java.awt.datatransfer.DataFlavor
import java.io.File
import kotlinx.coroutines.launch

/** Files and links that are dragged into the window, from Explorer or from a browser. */
private object Dropping { var isOver by mutableStateOf(false); var isLink by mutableStateOf(false) }

@Composable internal fun Modifier.takesFiles(): Modifier {
    val target = remember {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) { Dropping.isLink = !event.awtTransferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor); Dropping.isOver = true }
            override fun onExited(event: DragAndDropEvent) { Dropping.isOver = false }
            override fun onEnded(event: DragAndDropEvent) { Dropping.isOver = false }
            override fun onDrop(event: DragAndDropEvent): Boolean {
                Dropping.isOver = false
                val what = event.awtTransferable
                @Suppress("UNCHECKED_CAST") val files = runCatching { what.getTransferData(DataFlavor.javaFileListFlavor) as List<File> }.getOrNull().orEmpty().filter { it.exists() }
                if (files.isNotEmpty()) { bring(files); return true }
                // Browsers bring the address as text, sometimes with the title behind it.
                val text = runCatching { what.getTransferData(DataFlavor.stringFlavor) as String }.getOrNull() ?: return false
                val link = Regex("https?://\\S+").find(text)?.value ?: return false
                Player.isOpen = false
                Doors.open(Doors.Way.Download(link))
                return true
            }
        }
    }
    return dragAndDropTarget({ it.awtTransferable.run { isDataFlavorSupported(DataFlavor.javaFileListFlavor) || isDataFlavorSupported(DataFlavor.stringFlavor) } }, target)
}
/** Files from outside come into the app, and are shown there. */
internal fun bring(files: List<File>) {
    Player.isOpen = false
    if (files.size == 1 && Transfer.isExport(files[0].name)) { Library.tab = Library.Tab.music; Library.music = listOf(MusicRoute.Transfer); App.scope.launch { Transfer.read(files.map(Uri::fromFile)) } }
    else { Library.tab = Library.Tab.files; Library.add(files.map(Uri::fromFile), thenOpen = files.size == 1) }
}

@Composable internal fun FileDropLayer() {
    val part by animateFloatAsState(if (Dropping.isOver) 1f else 0f, Motion.snappy(), label = "drop")
    if (part <= 0.003f) return
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = part.coerceIn(0f, 1f) }.background(Color.Black.copy(0.62f)).padding(22.dp).border(1.5.dp, Color.White.copy(0.5f), RoundedCornerShape(26.dp)), Alignment.Center) {
        Column(Modifier.graphicsLayer { scaleX = 0.94f + 0.06f * part; scaleY = scaleX }, Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
            Icon(if (Dropping.isLink) Icons.Rounded.Link else Icons.Rounded.Download, null, Modifier.size(58.dp), Color.White)
            Text(if (Dropping.isLink) "Drop the link to get what's behind it" else "Drop it to unzip, open or convert it", style = Type.title2)
        }
    }
}

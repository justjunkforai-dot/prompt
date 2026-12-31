package com.transformer.anyformat.ui

import android.net.Uri
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import com.transformer.anyformat.pc.Desk
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.io.File

/** Hands files to whatever they're dropped on: a folder in here, the desktop, a mail. */
internal fun carry(view: android.view.View, files: List<File>) { Carrying.files = files; Desk.drag(Bag(files)) { Carrying.files = null } }

/** What's on its way right now, when it comes from this app. */
internal object Carrying { @Volatile var files: List<File>? = null }

/** Files, the way every program on a PC takes them. */
class Bag(private val files: List<File>) : Transferable {
    override fun getTransferDataFlavors() = arrayOf(DataFlavor.javaFileListFlavor)
    override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.javaFileListFlavor
    override fun getTransferData(flavor: DataFlavor): Any = if (isDataFlavorSupported(flavor)) files else throw java.awt.datatransfer.UnsupportedFlavorException(flavor)
}

private class Target(val over: (Boolean) -> Unit, val drop: (DragAndDropEvent) -> Boolean) : DragAndDropTarget {
    override fun onEntered(event: DragAndDropEvent) = over(true)
    override fun onExited(event: DragAndDropEvent) = over(false)
    override fun onEnded(event: DragAndDropEvent) = over(false)
    override fun onDrop(event: DragAndDropEvent): Boolean { over(false); return drop(event) }
}

/** Takes files that are pulled around inside of the app. */
@Composable fun Modifier.takes(over: (Boolean) -> Unit, drop: (List<File>) -> Unit): Modifier {
    val hover by rememberUpdatedState(over)
    val take by rememberUpdatedState(drop)
    val target = remember { Target({ hover(it) }) { event -> event.carried?.let { take(it); true } == true } }
    return dragAndDropTarget({ it.carried != null }, target)
}
/** Our own files on their way, or nothing when they come from another program. */
val DragAndDropEvent.carried: List<File>? get() = Carrying.files

/** Files from the desktop and from other programs can be dropped anywhere in the window, and so can links. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable internal fun Modifier.receives(folder: File, over: (Boolean) -> Unit): Modifier {
    val hover by rememberUpdatedState(over)
    val target = remember(folder) { Target({ hover(it) }) { event ->
        event.carried?.let { files -> if (files.any { it.parentFile != folder }) Library.move(files, folder); return@Target true }
        val bag = event.awtTransferable
        @Suppress("UNCHECKED_CAST") val files = if (bag.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) runCatching { bag.getTransferData(DataFlavor.javaFileListFlavor) as List<File> }.getOrDefault(emptyList()) else emptyList()
        val link = if (files.isEmpty() && bag.isDataFlavorSupported(DataFlavor.stringFlavor)) runCatching { bag.getTransferData(DataFlavor.stringFlavor) as String }.getOrNull()?.let { Regex("https?://\\S+").find(it)?.value } else null
        if (files.isNotEmpty()) Library.add(files.map(Uri::fromFile)) else if (link != null) Library.linking = link else return@Target false
        true
    } }
    return dragAndDropTarget({ true }, target)
}

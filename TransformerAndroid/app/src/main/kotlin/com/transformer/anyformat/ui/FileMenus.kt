package com.transformer.anyformat.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CopyAll
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.runtime.Composable
import java.io.File

/** Where a file is and how it's kept, for every menu that a file has. */
@Composable fun FileKeeping(file: File, close: () -> Unit) {
    MenuItem("Duplicate", Icons.Rounded.CopyAll) { close(); Library.duplicate(listOf(file)) }
    if (Library.canPin(file)) Library.isPinned(file).let { pinned -> MenuItem(if (pinned) "Unpin" else "Pin to the top", if (pinned) Icons.Rounded.StarOutline else Icons.Rounded.Star) { close(); Library.togglePin(file) } }
    MenuItem("Info", Icons.Rounded.Info) { close(); Library.informing = file }
}

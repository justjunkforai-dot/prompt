package com.transformer.anyformat.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.CopyAll
import androidx.compose.material.icons.rounded.CropRotate
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.runtime.Composable
import com.transformer.anyformat.core.FileKind
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Vault
import java.io.File

/** The screens that change one file, for every menu that a file has. */
@Composable fun FileTools(file: File, kind: FileKind, close: () -> Unit) {
    if (kind == FileKind.VIDEO || kind == FileKind.AUDIO) MenuItem("Cut…", Icons.Rounded.ContentCut) { close(); Library.tool = Tool.Cutting(file) }
    if (kind == FileKind.IMAGE) MenuItem("Edit…", Icons.Rounded.CropRotate) { close(); Library.tool = Tool.Editing(file) }
    if (kind == FileKind.PDF && file.extension.lowercase() == "pdf") MenuItem("Pages…", Icons.Rounded.GridView) { close(); Library.tool = Tool.Sorting(file) }
}

/** Where a file is and how it's kept, for every menu that a file has. */
@Composable fun FileKeeping(file: File, close: () -> Unit) {
    MenuItem("Duplicate", Icons.Rounded.CopyAll) { close(); Library.duplicate(listOf(file)) }
    if (Vault.holds(file)) MenuItem("Move out of Private", Icons.Rounded.LockOpen) { close(); Library.move(listOf(file), Paths.documents) }
    if (Library.canPin(file)) Library.isPinned(file).let { pinned -> MenuItem(if (pinned) "Unpin" else "Pin to the top", if (pinned) Icons.Rounded.StarOutline else Icons.Rounded.Star) { close(); Library.togglePin(file) } }
    if (!Vault.holds(file)) MenuItem("Move to Private", Icons.Rounded.Lock) { close(); Library.move(listOf(file), Vault.home) }
    MenuItem("Info", Icons.Rounded.Info) { close(); Library.informing = file }
}

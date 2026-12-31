package com.transformer.anyformat.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.FileKind

/** A file in the grid: more picture, less text. */
@Composable fun FileTile(item: FileItem, doer: FileDoer, isPinned: Boolean, isPicking: Boolean, isPicked: Boolean, modifier: Modifier = Modifier, menu: @Composable ColumnScope.(() -> Unit) -> Unit) {
    val held = remember { Held() }
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    var isOver by remember { mutableStateOf(false) }
    Box(modifier.drags(item, held, doer)
        .then(if (item.kind == FileKind.FOLDER) Modifier.takes({ isOver = it }) { files -> Library.move(files, item.file); Feel.success() } else Modifier)
        .testTag(item.name)
        .combinedClickable(source, null, onLongClickLabel = "More", onLongClick = { if (!isPicking) { Feel.hold(); held.open() } }) { doer.open(item) }
        .semantics { contentDescription = item.name; stateDescription = if (isPinned) "Pinned, ${item.detail}" else item.detail; if (isPicking) selected = isPicked }
        .pane(18.dp, pressed || isPicked || isOver).then(if (focused || isOver) Modifier.border(1.6.dp, Color.White.copy(0.75f), RoundedCornerShape(18.dp)) else Modifier)) {
        Column(Modifier.fillMaxWidth().padding(8.dp), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) {
            Thumbnail(item, Modifier.fillMaxWidth().height(92.dp), isLarge = true)
            Text(item.name, Modifier.fillMaxWidth(), style = Type.footnote, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            Text(if (item.kind == FileKind.FOLDER) item.detail else sizeText(item.size), style = Type.caption, color = Theme.second, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // On pictures of any colour.
        if (isPicking || isPinned) Box(Modifier.align(Alignment.TopEnd).padding(12.dp).background(Color.Black.copy(0.5f), CircleShape).padding(3.dp)) {
            if (isPicking) Icon(if (isPicked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, Modifier.size(22.dp), if (isPicked) Color.White else Color.White.copy(0.7f))
            else Icon(Icons.Rounded.Star, null, Modifier.size(14.dp), Color.White)
        }
        HeldMenu(held, menu)
    }
}

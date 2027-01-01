package com.transformer.anyformat.ui

import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.Trash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What was deleted in the last 30 days, to get it back or to let it go. */
@Composable fun TrashScreen() {
    var items by remember { mutableStateOf<List<Pair<Trash.Item, FileItem>>?>(null) }
    var gone by remember { mutableStateOf<List<Trash.Item>>(emptyList()) }
    LaunchedEffect(Library.version) { items = withContext(Dispatchers.IO) { Trash.shared.items().map { it to FileItem.of(Trash.shared.file(it)) } } }
    val all = items ?: emptyList()
    val list = rememberLazyGridState()
    Page("Recently deleted", list = list, end = { if (all.isNotEmpty()) GlassWord("Empty") { gone = all.map { it.first } } }) { room ->
        LazyVerticalGrid(GridCells.Adaptive(if (LocalConfiguration.current.fontScale > 1.25f) 480.dp else 340.dp), Modifier.fillMaxSize(), list, contentPadding = room.with(16.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item("about", { GridItemSpan(maxLineSpan) }) { Text("Everything here is deleted for good 30 days after you deleted it.", Modifier.padding(horizontal = 4.dp).padding(bottom = 6.dp), style = Type.footnote, color = Theme.second) }
            items(all, { it.first.id }, contentType = { "file" }) { (item, file) -> TrashRow(item, file, Modifier.animateItem().canCrumble(item.id)) { gone = listOf(item) } }
        }
        if (items?.isEmpty() == true) Box(Modifier.fillMaxSize().padding(room), Alignment.Center) { Text("There's nothing in here.", style = Type.body, color = Theme.second, textAlign = TextAlign.Center) }
    }
    if (gone.isNotEmpty()) Alert(if (gone.size == 1) "Delete “${gone[0].name}” for good?" else "Delete all ${gone.size} items for good?", "This can't be undone.", { gone = emptyList() },
        buttons = gone.let { items -> listOf(AlertButton("Delete for good", strong = true, danger = true) { Dust.away(items.map { it.id }) { Library.empty(items) } }, AlertButton("Cancel")) })
}

@Composable private fun TrashRow(item: Trash.Item, file: FileItem, modifier: Modifier, delete: () -> Unit) = Row(modifier.fillMaxWidth().pane(18.dp).heightIn(min = 66.dp).padding(start = 12.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
    Thumbnail(file, Modifier.size(48.dp))
    Column(Modifier.padding(start = 14.dp).weight(1f), Arrangement.spacedBy(2.dp)) {
        Text(item.name, style = Type.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(detail(item), style = Type.footnote, color = Theme.second, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    Box(Modifier.heightIn(min = 46.dp).widthIn(max = 130.dp).tap { Library.restore(listOf(item)) }.testTag("restore " + item.name).semantics { contentDescription = "Restore ${item.name}" }.padding(horizontal = 10.dp), Alignment.Center) {
        Text("Restore", style = Type.subheadline.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
    }
    var isOpen by remember { mutableStateOf(false) }
    Box {
        IconTap(Icons.Rounded.MoreVert, "More for ${item.name}", size = 20.dp, room = 44.dp, tint = Theme.second) { isOpen = true }
        GlassMenu(isOpen, { isOpen = false }) {
            MenuItem("Restore", Icons.AutoMirrored.Rounded.Undo) { isOpen = false; Library.restore(listOf(item)) }
            MenuItem("Delete now", Icons.Rounded.Delete, danger = true) { isOpen = false; delete() }
        }
    }
}

private fun detail(item: Trash.Item): String {
    val days = Trash.left(item)
    return (if (days == 1) "1 day left" else if (days == 0) "Last day" else "$days days left") + if (item.folder.isEmpty()) "" else " · from “${item.folder.substringAfter("/storage/emulated/0/")}”"
}

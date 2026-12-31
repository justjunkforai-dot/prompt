package com.transformer.anyformat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Vault
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The first line of a sheet: what it's about, and the way out. */
@Composable fun SheetHead(title: String, close: () -> Unit, word: String = "Close", buttons: @Composable RowScope.() -> Unit = {}) = Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(title, Modifier.weight(1f).semantics { heading() }, style = Type.title2, maxLines = 2, overflow = TextOverflow.MiddleEllipsis)
    buttons()
    IconTap(Icons.Rounded.Close, word, onTap = close)
}

private class Goal(val folder: File, val depth: Int)

/** Picks a folder to move files into. */
@Composable fun MoveSheet(files: List<File>, close: () -> Unit) {
    val goals by produceState(emptyList<Goal>(), files) { value = withContext(Dispatchers.IO) { goals(files) } }
    val places = Everywhere.places
    SheetHead(if (files.size == 1) "Move “${files[0].name}”" else "Move ${files.size} items", close, "Cancel")
    LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // Where they came from decides what comes first: a private file mostly goes out, or into another private folder.
        if (files.none(Vault::holds)) item("private") {
            Row(Modifier.widthIn(max = 700.dp).fillMaxWidth().tap(scale = 0.98f) { Library.move(files, Vault.home); Feel.success(); close() }.semantics { contentDescription = "to Private" }.pane(16.dp).heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                SilverIcon(Icons.Rounded.Lock, 22.dp)
                Text("Private", style = Type.body)
            }
        }
        items(goals, { it.folder.path }) { goal ->
            val place = remember(places, goal) { places.firstOrNull { it.folder == goal.folder } }
            Row(Modifier.widthIn(max = 700.dp).fillMaxWidth().tap(scale = 0.98f) { Library.move(files, goal.folder); Feel.success(); close() }.semantics { contentDescription = "to ${goal.folder.name}" }.pane(16.dp).heightIn(min = 54.dp)
                .padding(start = (16 + goal.depth.coerceAtMost(8) * 18).dp, end = 16.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                SilverIcon(if (place != null) if (place.isCard) Icons.Rounded.SdCard else Icons.Rounded.PhoneAndroid else if (goal.folder == Paths.documents) Icons.Rounded.Inventory2 else if (goal.folder == Vault.home) Icons.Rounded.Lock else Icons.Rounded.Folder, 22.dp)
                Text(if (goal.folder == Paths.documents) "Transformer (top level)" else if (goal.folder == Vault.home) "Private" else place?.name ?: goal.folder.name, style = Type.body, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            }
        }
        if (goals.size == 1) item { Text("Make folders with ••• → New folder.", Modifier.padding(top = 12.dp), style = Type.footnote, color = Theme.second) }
    }
}

/** Every folder of the app in tree order, and then the big ones of the phone. A folder can't be moved into itself. */
private fun goals(files: List<File>): List<Goal> {
    val out = ArrayList<Goal>()
    val moving = files.mapTo(HashSet()) { it.path }
    fun below(folder: File, depth: Int, most: Int) {
        if (folder.path in moving || out.size > 3000) return
        out += Goal(folder, depth)
        if (depth < most) Folders.byName(folder.listFiles { f -> f.isDirectory && !f.name.startsWith(".") }.orEmpty().toList()) { it.name }.forEach { if (it != Paths.documents) below(it, depth + 1, most) }
    }
    if (files.any(Vault::holds)) below(Vault.home, 0, 50)
    below(Paths.documents, 0, 50)
    for (place in Everywhere.places) below(place.folder, 0, 2)
    return out
}

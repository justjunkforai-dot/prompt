package com.transformer.anyformat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.Archive
import com.transformer.anyformat.core.ConvertOptions
import com.transformer.anyformat.core.Converter
import com.transformer.anyformat.core.FileKind
import com.transformer.anyformat.core.Quality
import com.transformer.anyformat.core.TargetGroup
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** With several files, offers only what works for all of them. */
fun shared(all: List<List<TargetGroup>>): List<TargetGroup> = all.firstOrNull().orEmpty().mapNotNull { group ->
    val formats = all.drop(1).fold(group.formats) { left, other -> val match = other.firstOrNull { it.title == group.title }?.formats.orEmpty().toSet(); left.filter { it in match } }
    if (formats.isEmpty()) null else TargetGroup(group.title, formats)
}

private const val ARCHIVES = "Archives"
private val lossy = setOf(FileKind.IMAGE, FileKind.VIDEO, FileKind.AUDIO, FileKind.PDF)
private val neverPages = setOf(FileKind.VIDEO, FileKind.AUDIO, FileKind.ARCHIVE, FileKind.FOLDER, FileKind.MODEL, FileKind.OTHER)

@Composable fun ConvertSheet(files: List<File>, close: () -> Unit) {
    var groups by remember(files) { mutableStateOf<List<TargetGroup>?>(null) }
    var kinds by remember(files) { mutableStateOf<List<FileKind>>(emptyList()) }
    var search by remember { mutableStateOf("") }
    var quality by remember { mutableStateOf(Quality.balanced) }
    var password by remember { mutableStateOf("") }
    LaunchedEffect(files) {
        val found = withContext(Dispatchers.IO) { files.map { FileKind.detect(it) } }
        val all = withContext(Dispatchers.IO) { shared(files.zip(found) { file, kind -> Converter.groups(kind, file) }) }
        kinds = found
        groups = all
    }
    val words = search.lowercase().trim('.', ' ')
    val shown = remember(groups, words) { groups.orEmpty().map { group -> if (words.isEmpty()) group else TargetGroup(group.title, group.formats.filter { words in it.lowercase() }) }.filter { it.formats.isNotEmpty() } }

    fun start(format: String, group: String) {
        val options = ConvertOptions(quality, newPassword = password.takeIf { group == ARCHIVES && format in Archive.encryptable && it.isNotEmpty() })
        // Several files into an archive means one archive, unless the format holds a single file or they're already archives.
        if (group == ARCHIVES && (files.size > 1 || kinds.firstOrNull() == FileKind.FOLDER) && format !in Archive.singleFile && !kinds.all { it == FileKind.ARCHIVE }) Library.compress(files, format, options)
        else Library.convert(files, format, group, options)
        Feel.tap()
        close()
    }

    SheetHead(if (files.size == 1) files[0].name else "${files.size} files", close, "Cancel")
    Box(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        Field(search, { search = it }, "Find a format, like png or mp3", icon = Icons.Rounded.Search, keyboard = KeyboardOptions(KeyboardCapitalization.None, false, imeAction = ImeAction.Search)) {
            if (search.isNotEmpty()) IconTap(Icons.Rounded.Close, "Clear", Modifier.height(24.dp), size = 20.dp, room = 34.dp, tint = Theme.second) { search = "" }
        }
    }
    val whole: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    LazyVerticalGrid(GridCells.Adaptive(78.dp), Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 36.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (groups == null) { item("wait", whole) { Box(Modifier.fillMaxWidth().height(200.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(30.dp), Color.White, 2.5.dp) } }; return@LazyVerticalGrid }
        if (words.isEmpty() && files.size > 1 && kinds.none { it in neverPages }) item("one", whole) { SilverButton("Combine into one PDF", Modifier.fillMaxWidth().padding(bottom = 10.dp), Icons.Rounded.PictureAsPdf) { Library.combine(files); close() } }
        if (words.isEmpty() && kinds.any { it in lossy }) item("quality", whole) {
            Column(Modifier.fillMaxWidth().pane(22.dp).padding(16.dp), Arrangement.spacedBy(10.dp)) {
                Text("Quality", style = Type.headline)
                Segments(Quality.entries.map { it to it.title }, quality) { Feel.tick(); quality = it }
                Text(when (quality) { Quality.small -> "Smallest file, visibly simpler."; Quality.balanced -> "Good quality at a sensible size."; Quality.best -> "Closest to the original, larger file." }, style = Type.footnote, color = Theme.second)
            }
        }
        for (group in shown) {
            item("title ${group.title}", whole, "title") { Text(group.title, Modifier.padding(top = 18.dp, bottom = 2.dp).semantics { heading() }, style = Type.title3) }
            if (group.title == ARCHIVES && words.isEmpty()) item("password", whole) { Field(password, { password = it }, "Password for zip or 7z (optional)", Modifier.padding(bottom = 4.dp), keyboard = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), secret = true) }
            items(group.formats, { "${group.title} $it" }, contentType = { "format" }) { format ->
                Box(Modifier.fillMaxWidth().tap(scale = 0.94f) { start(format, group.title) }.semantics { contentDescription = format }.pane(14.dp).heightIn(min = 50.dp).padding(horizontal = 6.dp, vertical = 6.dp), Alignment.Center) {
                    Text(format, style = Type.body.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, autoSize = fitting(Type.body))
                }
            }
        }
        if (shown.isEmpty()) item("none", whole) { Text(if (words.isEmpty()) "These files have no format in common. Convert them one at a time." else "This kind of file can't become “${search.trim()}”.", Modifier.fillMaxWidth().padding(top = 40.dp), style = Type.body, color = Theme.second, textAlign = TextAlign.Center) }
    }
}

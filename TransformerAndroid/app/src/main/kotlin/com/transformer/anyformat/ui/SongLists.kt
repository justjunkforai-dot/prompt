package com.transformer.anyformat.ui

import android.media.MediaMetadataRetriever
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RemoveCircle
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.transformer.anyformat.core.FileKind
import com.transformer.anyformat.core.Native
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Suppress("EnumEntryName") enum class Order(val title: String) {
    own("Own order"), title("Title"), artist("Artist"), album("Album"), longest("Longest"), shortest("Shortest");

    /** Slow for long lists: not on the main thread. What's the same stays in its own order. */
    fun sort(tunes: List<Tune>): List<Tune> {
        fun by(text: (Tune) -> String): List<Tune> {
            // "Part 2" comes before "Part 10".
            val rules = android.icu.text.Collator.getInstance().apply { strength = android.icu.text.Collator.SECONDARY; (this as? android.icu.text.RuleBasedCollator)?.numericCollation = true }
            return tunes.map { it to rules.getCollationKey(text(it)) }.sortedWith { a, b -> a.second.compareTo(b.second) }.map { it.first }
        }
        return when (this) {
            own -> tunes
            title -> by { it.title }
            artist -> by { it.artist ?: "" }
            album -> by { it.album ?: "" }
            longest -> tunes.sortedByDescending { it.duration ?: 0.0 }
            shortest -> tunes.sortedBy { it.duration ?: Double.MAX_VALUE }
        }
    }
}
/** Put in order and sifted, somewhere else than on the main thread. */
@Composable private fun arranged(tunes: List<Tune>, order: Order, filter: String): List<Tune> {
    val wanted = filter.trim()
    var made by remember { mutableStateOf(tunes) }
    LaunchedEffect(tunes, order, wanted) { made = withContext(Dispatchers.Default) { order.sort(tunes).let { all -> if (wanted.isEmpty()) all else all.filter { "${it.title} ${it.line}".contains(wanted, true) } } } }
    return if (order == Order.own && wanted.isEmpty()) tunes else made
}
@Composable internal fun SortItems(order: Order, back: (() -> Unit)? = null, choose: (Order) -> Unit) {
    back?.let { MenuBack("Sort", it) }
    for (one in Order.entries) MenuItem(one.title, chosen = one == order) { Feel.tick(); choose(one) }
}

fun summary(tunes: List<Tune>): String {
    val length = tunes.sumOf { it.duration ?: 0.0 }
    val count = songCount(tunes.size)
    if (length <= 60) return count
    val minutes = (length / 60).toInt()
    return count + " · " + if (minutes >= 60) "${minutes / 60} hr ${minutes % 60} min" else "$minutes min"
}
fun songCount(count: Int) = if (count == 1) "1 song" else "$count songs"

/** The user's own audio files, wherever they are in the Files tab. */
object LocalMusic {
    /** What's written in the files that were read already. */
    val known = mutableStateMapOf<String, Tune>()

    /** Not on the main thread. */
    fun find(): List<Tune> = Paths.documents.walk().onEnter { !it.name.startsWith(".") }.filter { !it.name.startsWith(".") && FileKind.byName(it.name) == FileKind.AUDIO && it.isFile }
        .map { it to it.lastModified() }.sortedByDescending { it.second }.map { Tune.file(it.first) }.toList()

    /** Fills in the name, artist and album written in the file. */
    fun read(tune: Tune): Tune {
        val file = tune.file ?: return tune
        val reader = MediaMetadataRetriever()
        var better = tune
        try {
            reader.setDataSource(file.path)
            fun text(key: Int) = reader.extractMetadata(key)?.trim()?.ifEmpty { null }
            better = tune.copy(title = text(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: tune.title, artist = text(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: text(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                album = text(MediaMetadataRetriever.METADATA_KEY_ALBUM), duration = text(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toDoubleOrNull()?.div(1000)?.takeIf { it > 0 })
        } catch (_: Exception) {} finally { runCatching { reader.release() } }
        return if (better.duration != null) better else better.copy(duration = runCatching { Native.probe(file.path)?.duration }.getOrNull()?.takeIf { it > 0 })
    }
}
/** The user's own files without what was downloaded; null as long as nobody has looked. The names written in them come in one after the other. */
@Composable fun rememberFiles(): List<Tune>? {
    val version = Library.version
    val found by produceState<List<Tune>?>(null, version) {
        val mine = MusicStore.all.downloads.values.mapTo(HashSet()) { it.path }
        val all = withContext(Dispatchers.IO) { LocalMusic.find().filter { it.key !in mine } }
        value = all
        for (tune in all) if (tune.id !in LocalMusic.known) LocalMusic.known[tune.id] = withContext(Dispatchers.IO) { LocalMusic.read(tune) }
    }
    val files = found ?: return null
    return files.map { LocalMusic.known[it.id] ?: it }
}
/** What was downloaded and is still here. Looking at every file takes a moment, so what should be here is shown first. */
@Composable fun rememberDownloads(): List<Tune> {
    val downloads = MusicStore.all.downloads
    val version = Library.version
    var here by remember { mutableStateOf<Pair<Any, List<Tune>>?>(null) }
    LaunchedEffect(downloads, version) { here = downloads to withContext(Dispatchers.IO) { MusicStore.downloads } }
    return here?.takeIf { it.first === downloads }?.second ?: remember(downloads) { downloads.values.sortedByDescending { it.date }.distinctBy { it.path }.map { it.tune } }
}

@Suppress("EnumEntryName") enum class SongsOf(val title: String, val empty: String) {
    fixed("", "There's nothing here."),
    liked("Liked songs", "Tap the heart on a song and it appears here."),
    downloads("Downloads", "Songs you download appear here and play without internet. They're also in the Files tab, in the Music folder."),
    files("On this phone", "Songs you add in the Files tab appear here."),
    recent("Recently played", "Play something first."),
    most("Most played", "Play something first."),
    saved("Saved", "Save albums, artists, playlists and radio stations to find them here."),
}

@Composable fun SongListScreen(kind: SongsOf, title: String = kind.title, given: List<Tune> = emptyList()) {
    val all = MusicStore.all
    val tunes = when (kind) {
        SongsOf.fixed -> given
        SongsOf.liked -> all.liked
        SongsOf.downloads -> rememberDownloads()
        SongsOf.files -> rememberFiles()
        SongsOf.recent -> all.recent
        SongsOf.most -> remember(all.plays, all.recent, all.liked, all.playlists) { MusicStore.mostPlayed }
        SongsOf.saved -> all.saved
    }
    SongList(title, kind, tunes)
}
@Suppress("EnumEntryName") private enum class ListLeaf { all, sort, keep }

/** Null: still looking. */
@Composable private fun SongList(title: String, kind: SongsOf, tunes: List<Tune>?) {
    var filter by rememberSaveable { mutableStateOf("") }
    var order by rememberSaveable { mutableStateOf(Order.own) }
    val list = rememberLazyListState()
    val shown = arranged(tunes.orEmpty(), order, filter)
    val songs = remember(shown) { shown.filter { it.plays } }
    val keys = remember(shown) { keysOf(shown) }
    val hasMany = (tunes?.size ?: 0) > 1
    Page(title, end = {
        if (hasMany || songs.isNotEmpty()) GlassMore { close ->
            var leaf by remember { mutableStateOf(ListLeaf.all) }
            when (leaf) {
                ListLeaf.sort -> SortItems(order, { leaf = ListLeaf.all }) { order = it; close() }
                ListLeaf.keep -> KeepItems(songs, title, { leaf = ListLeaf.all }, close)
                ListLeaf.all -> {
                    if (hasMany) MenuItem("Sort", more = true) { leaf = ListLeaf.sort }
                    if (songs.isNotEmpty()) {
                        MenuItem("Add all to queue", Icons.AutoMirrored.Rounded.QueueMusic) { close(); Put.last(songs) }
                        MenuItem("Add all to playlist…", Icons.AutoMirrored.Rounded.PlaylistAdd) { close(); Library.filing = songs }
                        if (songs.any { it.source != "file" }) MenuItem("Download all", more = true) { leaf = ListLeaf.keep }
                    }
                    if (kind == SongsOf.recent) { MenuLine(); MenuItem("Clear history", Icons.Rounded.Delete, danger = true) { close(); MusicStore.forgetHistory() } }
                }
            }
        }
    }) { pad ->
        LazyColumn(Modifier.fillMaxSize(), list, pad.withSides(4.dp)) {
            if (hasMany) item("find", "find") { Field(filter, { filter = it }, "Find in this list", Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp), Icons.Rounded.Search, end = { if (filter.isNotEmpty()) ClearField { filter = "" } }) }
            if (songs.size > 1) item("play", "play") { PlayButtons(songs, Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp)) }
            if (kind == SongsOf.liked && filter.isBlank() && !tunes.isNullOrEmpty()) item("keep", "keep") { KeepOfflineToggle("liked", tunes, Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp)) }
            tuneRows(shown, keys, songs, after = 1)
        }
        if (tunes == null) Centered { CircularProgressIndicator(Modifier.size(34.dp), Color.White, 3.dp) }
        else if (shown.isEmpty()) Centered { EmptyText(if (filter.isBlank()) kind.empty else "Nothing matches “${filter.trim()}”") }
    }
}

// MARK: Playlists

/** Moves rows of a list with a finger. The one that's held stays under the finger, whatever the others do. */
@Stable class Reorder(private val list: LazyListState, private val scope: CoroutineScope) {
    var held by mutableStateOf<String?>(null); private set
    /** Where the held row should be, from the top of the list. */
    private var top by mutableFloatStateOf(0f)
    private var edge: Job? = null
    /** Called with keys: the first takes the place of the second. */
    var move: (String, String) -> Unit = { _, _ -> }
    var done: () -> Unit = {}

    private fun info(key: String) = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
    /** How far the row is from the place the list has for it. */
    fun shift(key: String): Float = if (key != held) 0f else info(key)?.let { top - it.offset } ?: 0f

    fun start(key: String) {
        top = (info(key) ?: return).offset.toFloat()
        held = key
        Feel.hold()
        // Held at the edge, the list runs on.
        edge = scope.launch { while (true) {
            awaitFrame()
            val me = info(held ?: break) ?: continue
            val room = list.layoutInfo
            val low = room.viewportStartOffset + room.beforeContentPadding; val high = room.viewportEndOffset - room.afterContentPadding
            val push = if (top < low) (top - low) / 9f else if (top + me.size > high) (top + me.size - high) / 9f else 0f
            if (push != 0f) { list.scrollBy(push.coerceIn(-26f, 26f)); swap() }
        } }
    }
    fun drag(by: Float) { top += by; swap() }
    private fun swap() {
        val key = held ?: return
        val me = info(key) ?: return
        val middle = top + me.size / 2f
        val other = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key != key && it.contentType == ROW && middle > it.offset && middle < it.offset + it.size } ?: return
        // Only once it's past the middle of the other: rows of different heights would jump back and forth.
        if (if (other.offset > me.offset) middle < other.offset + other.size / 2f - 1 else middle > other.offset + other.size / 2f + 1) return
        // A list holds on to its first row. Here the place matters, not the row.
        if (me.index == list.firstVisibleItemIndex || other.index == list.firstVisibleItemIndex) list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        Feel.tick()
        move(key, other.key as String)
    }
    fun end() { edge?.cancel(); if (held != null) { held = null; done(); Feel.land() } }
    companion object { const val ROW = "movable" }
}

@Suppress("EnumEntryName") private enum class PlaylistLeaf { all, sort, keep }

@Composable fun PlaylistScreen(id: String) {
    val playlist = MusicStore.playlist(id) ?: return
    var isRenaming by remember { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }
    var isEditing by rememberSaveable { mutableStateOf(false) }
    var order by rememberSaveable { mutableStateOf(Order.own) }
    val list = rememberLazyListState()
    val pull = rememberPull(list)
    val shown = arranged(playlist.tunes, order, "")
    val keys = remember(shown) { keysOf(shown) }
    val fitting = rememberKept { Fitting() }
    LaunchedEffect(fitting.round, playlist.tunes.isEmpty()) { fitting.look(playlist.tunes) }
    Box(Modifier.fillMaxSize()) {
        PageGlow(playlist.tunes.firstOrNull { it.art != null })
        Page(playlist.name, solid = { pull.part(620f) * pull.part(620f) }, end = {
            if (isEditing) Box(Modifier.tap { isEditing = false }.glass(21.dp).heightIn(min = 42.dp).padding(horizontal = 18.dp), Alignment.Center) { Text("Done", style = Type.headline) }
            else GlassMore { close ->
                var leaf by remember { mutableStateOf(PlaylistLeaf.all) }
                when (leaf) {
                    PlaylistLeaf.sort -> SortItems(order, { leaf = PlaylistLeaf.all }) { order = it; close() }
                    PlaylistLeaf.keep -> KeepItems(playlist.tunes, playlist.name, { leaf = PlaylistLeaf.all }, close)
                    PlaylistLeaf.all -> {
                        if (playlist.tunes.isNotEmpty()) {
                            MenuItem("Sort", more = true) { leaf = PlaylistLeaf.sort }
                            MenuItem("Reorder or remove", Icons.Rounded.SwapVert) { close(); order = Order.own; isEditing = true }
                        }
                        MenuItem("Rename", Icons.Rounded.Edit) { close(); isRenaming = true }
                        if (playlist.tunes.isNotEmpty()) {
                            MenuItem("Shuffle with new songs", Icons.Rounded.AutoAwesome) { close(); Feel.tap(); Player.playWithDiscoveries(playlist.tunes) }
                            MenuItem("Play next", Icons.AutoMirrored.Rounded.PlaylistPlay) { close(); Put.next(playlist.tunes) }
                            MenuItem("Add to queue", Icons.AutoMirrored.Rounded.QueueMusic) { close(); Put.last(playlist.tunes) }
                            MenuItem("Download all", more = true) { leaf = PlaylistLeaf.keep }
                        }
                        MenuLine()
                        MenuItem("Delete playlist", Icons.Rounded.Delete, danger = true) { close(); isDeleting = true }
                    }
                }
            }
        }) { pad ->
            if (isEditing) return@Page Editing(playlist, list, pad.withSides(8.dp))
            LazyColumn(Modifier.fillMaxSize().pulled(pull), list, pad.withSides(8.dp)) {
                item("head", "head") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 14.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                        LivelyCover(220.dp, pull) { PlaylistCover(playlist.tunes, it.floats(14.dp).zooms(LocalZoomKey.current, 14.dp), 14.dp) }
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(playlist.name, Modifier.semantics { heading() }, style = Type.title2, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Text(summary(playlist.tunes), style = Type.footnote, color = Theme.second)
                        }
                        PlayButtons(shown, Modifier.widthIn(max = 420.dp))
                        KeepOfflineToggle(id, playlist.tunes, Modifier.widthIn(max = 420.dp))
                    }
                }
                if (playlist.tunes.isEmpty()) item("empty", "empty") {
                    Column(Modifier.fillMaxWidth().padding(24.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
                        Text("Nothing in it yet.", style = Type.body, color = Theme.second)
                        GlassButton("Find songs") { Go.to(MusicRoute.Search) }
                    }
                }
                tuneRows(shown, keys, after = 1) { n -> { close -> MenuItem("Remove from this playlist", Icons.Rounded.RemoveCircleOutline, danger = true) { close(); MusicStore.change(id) { it.copy(tunes = it.tunes - shown[n]) } } } }
                if (playlist.tunes.isNotEmpty()) {
                    item("fitting", "title") {
                        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 26.dp, bottom = 4.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Goes with this playlist", Modifier.weight(1f).semantics { heading() }, style = Type.headline)
                            if (fitting.isLooking) CircularProgressIndicator(Modifier.padding(horizontal = 13.dp).size(18.dp), Color.White, 2.dp) else IconTap(Icons.Rounded.Refresh, "Show others", size = 21.dp) { fitting.round++ }
                        }
                    }
                    if (!fitting.isLooking && fitting.found.isEmpty()) item("none", "none") { Text("Nothing was found right now.", Modifier.padding(horizontal = 20.dp), style = Type.footnote, color = Theme.second) }
                    items(fitting.found, { "fits ${it.id}" }, { "fits" }) { tune ->
                        Row(Modifier.animateItem().asRow(), verticalAlignment = Alignment.CenterVertically) {
                            TuneRow(tune, Modifier.weight(1f), fitting.found)
                            IconTap(Icons.Rounded.AddCircleOutline, "Add ${tune.title}") { Feel.success(); MusicStore.add(listOf(tune), id); fitting.found = fitting.found - tune }
                        }
                    }
                }
            }
        }
    }
    if (isRenaming) NameQuestion("Rename", "Rename", playlist.name, { isRenaming = false }) { name -> name.trim().takeIf { it.isNotEmpty() }?.let { new -> MusicStore.change(id) { it.copy(name = new) } } }
    if (isDeleting) Alert("Delete “${playlist.name}”?", "Downloaded songs stay on your phone.", { isDeleting = false }, buttons = listOf(AlertButton("Delete playlist", danger = true) { Go.back(); MusicStore.deletePlaylist(id) }, AlertButton("Cancel")))
}

/** Songs that would go with a playlist, to add with one tap. */
@Stable private class Fitting {
    var round by mutableStateOf(0)
    var found by mutableStateOf<List<Tune>>(emptyList())
    var isLooking by mutableStateOf(true); private set
    private var shown = -1
    suspend fun look(tunes: List<Tune>) {
        // Coming back from another page isn't a reason to look again.
        if (shown == round || tunes.isEmpty()) return
        isLooking = true
        val new = try { ForYou.fitting(tunes, round) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
        found = new.distinctBy { it.id }
        if (new.isNotEmpty()) shown = round
        isLooking = false
    }
}

@Composable private fun Editing(playlist: MusicStore.Playlist, list: LazyListState, pad: PaddingValues) {
    val scope = rememberCoroutineScope()
    val hand = remember { Reorder(list, scope) }
    // The store hears about it once, when the finger lets go.
    var tunes by remember(playlist.tunes) { mutableStateOf(playlist.tunes) }
    hand.move = { from, to -> tunes = tunes.toMutableList().apply { val new = indexOfFirst { it.id == to }; val old = indexOfFirst { it.id == from }; if (old >= 0 && new >= 0) add(new, removeAt(old)) } }
    hand.done = { val now = tunes; MusicStore.change(playlist.id) { it.copy(tunes = now) } }
    LazyColumn(Modifier.fillMaxSize(), list, pad) {
        item("hint", "hint") { Text(if (tunes.isEmpty()) "Nothing in it yet." else "Drag the handles to change the order.", Modifier.padding(horizontal = 20.dp, vertical = 10.dp), style = Type.footnote, color = Theme.second) }
        items(tunes, { it.id }, { Reorder.ROW }) { tune ->
            val isHeld = hand.held == tune.id
            Row((if (isHeld) Modifier.zIndex(1f) else Modifier.animateItem()).graphicsLayer {
                translationY = hand.shift(tune.id)
                if (hand.held == tune.id) { scaleX = 1.02f; scaleY = 1.02f; shadowElevation = 18.dp.toPx() }
            }.fillMaxWidth().then(if (isHeld) Modifier.padding(horizontal = 8.dp).pane(14.dp, true).padding(horizontal = 0.dp) else Modifier.padding(horizontal = 8.dp)).heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) {
                IconTap(Icons.Rounded.RemoveCircle, "Remove ${tune.title}", tint = Color(0xFFFF6B6B)) { Feel.tap(); MusicStore.change(playlist.id) { it.copy(tunes = it.tunes.filter { one -> one.id != tune.id }) } }
                CoverView(tune, Modifier.padding(start = 4.dp, end = 12.dp).size(44.dp), 8.dp)
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                    Text(tune.title, style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(tune.line, style = Type.footnote, color = Theme.second, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.size(48.dp).pointerInput(tune.id) { detectDragGestures({ hand.start(tune.id) }, hand::end, hand::end) { change, by -> change.consume(); hand.drag(by.y) } }.semantics { contentDescription = "Move ${tune.title}" }, Alignment.Center) { Icon(Icons.Rounded.DragHandle, null, Modifier.size(24.dp), Theme.second) }
            }
        }
    }
}

/** "Add to playlist": contents of a sheet. */
@Composable fun FilingSheet(tunes: List<Tune>, close: () -> Unit) {
    var isNaming by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
        if (tunes.size > 1) item("count") { Text(summary(tunes), Modifier.padding(bottom = 8.dp), style = Type.footnote, color = Theme.second) }
        item("new") {
            Row(Modifier.fillMaxWidth().tap(scale = 0.985f) { isNaming = true }.heightIn(min = 60.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).pane(10.dp), Alignment.Center) { Icon(Icons.Rounded.Add, null, Modifier.size(24.dp), Color.White) }
                Text("New playlist", style = Type.body.copy(fontWeight = FontWeight.Medium))
            }
        }
        items(MusicStore.all.playlists, { it.id }) { list ->
            Row(Modifier.fillMaxWidth().tap(scale = 0.985f) {
                Feel.success()
                val added = MusicStore.add(tunes, list.id)
                Player.say(if (added == 0) "Already in “${list.name}”" else "Added to “${list.name}”")
                close()
            }.testTag("file-" + list.name).heightIn(min = 60.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                PlaylistCover(list.tunes, Modifier.size(48.dp))
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                    Text(list.name, style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(summary(list.tunes), style = Type.footnote, color = Theme.second)
                }
                if (tunes.size == 1 && list.tunes.any { it.id == tunes[0].id }) Icon(Icons.Rounded.Check, "Already in it", Modifier.size(20.dp), Theme.second)
            }
        }
    }
    if (isNaming) NameQuestion("New playlist", "Create", close = { isNaming = false }) { MusicStore.makePlaylist(it, tunes); Player.say("Saved to your playlists"); close() }
}

/** The small cross at the end of a field. There's more to tap than one sees. */
@Composable fun ClearField(onTap: () -> Unit) = Box(Modifier.size(24.dp), Alignment.Center) { IconTap(Icons.Rounded.Cancel, "Clear", Modifier.requiredSize(44.dp), size = 18.dp, tint = Theme.second, onTap = onTap) }

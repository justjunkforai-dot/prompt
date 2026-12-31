@file:OptIn(ExperimentalMaterial3Api::class)

package com.transformer.anyformat.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AirplanemodeActive
import androidx.compose.material.icons.rounded.ArrowCircleDown
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoveToInbox
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.readJson
import com.transformer.anyformat.core.writeJson
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.Fresh
import com.transformer.anyformat.music.Music
import com.transformer.anyformat.music.MusicPage
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Offline
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Shelf
import com.transformer.anyformat.music.Transfer
import com.transformer.anyformat.music.Tune
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The front page as it was the last time, read ahead while the app starts. */
object LastFront {
    val file get() = File(Paths.caches, "music-home.json")
    val page: MusicPage? by lazy { file.readJson<MusicPage>() }
    fun readAhead() { Thread({ page }, "front").start() }
}

/** The front page, kept between visits so it's there at once. */
object MusicFront {
    var page by mutableStateOf(LastFront.page); private set
    var problem by mutableStateOf<Downloader.Problem?>(null); private set
    private var date = 0L
    private var loading: Job? = null

    /** Goes on when the page is left. Whoever comes while it's loading waits for the same answer. */
    suspend fun load(again: Boolean = false) {
        loading?.takeIf { it.isActive }?.let { return it.join() }
        if (Offline.isOn || !again && System.currentTimeMillis() - date < 2 * 3_600_000) return
        problem = null
        App.scope.launch {
            try {
                val new = Music.home()
                page = new
                date = System.currentTimeMillis()
                withContext(Dispatchers.IO) { runCatching { LastFront.file.writeJson(new) } }
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { problem = e.asProblem }
        }.also { loading = it }.join()
    }
    /** For tests and samples. */
    fun replace(new: MusicPage?, wrong: Downloader.Problem? = null) { page = new; problem = wrong; date = if (new == null && wrong == null) 0 else System.currentTimeMillis() }
}

/** The front page of the music tab. */
@Composable fun MusicFrontScreen() {
    val isLibrary = Prefs.text("music-part") == "library"
    val isOffline = Offline.isOn
    val list = rememberLazyListState()
    val pulling = rememberPullToRefreshState()
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    var isRefreshing by remember { mutableStateOf(false) }
    var hasSettings by rememberSaveable { mutableStateOf(false) }
    var isPicking by rememberSaveable { mutableStateOf(false) }
    var isNaming by rememberSaveable { mutableStateOf(false) }
    val hasNoSearch by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }

    LaunchedEffect(owner, isLibrary, isOffline) {
        if (!isLibrary && !isOffline) owner.repeatOnLifecycle(Lifecycle.State.STARTED) { App.scope.launch { ForYou.refresh() }; MusicFront.load() }
    }
    // The app may have been open since yesterday.
    var today by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { today = LocalDate.now() } }
    val occasion = occasion(today)
    val lastTime = rememberLastTime(occasion)
    // Songs that were still being looked up when the app was closed.
    LaunchedEffect(isOffline) { if (!isOffline) App.scope.launch { delay(3000); Transfer.resume() } }

    val files = if (isOffline && !isLibrary) rememberFiles().orEmpty() else emptyList()
    val saved = rememberDownloads()

    Page("Music", back = false, end = {
        if (isOffline) Row(Modifier.tap(scale = 0.94f) { Prefs.set("music-part", "discover"); scope.launch { list.animateScrollToItem(0) } }.testTag("offline-pill").glass(21.dp).heightIn(min = 42.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
            Icon(if (Offline.isConnected) Icons.Rounded.AirplanemodeActive else Icons.Rounded.CloudOff, null, Modifier.size(17.dp), Color.White)
            Text("Offline", style = Type.subheadline.copy(fontWeight = FontWeight.Medium), maxLines = 1)
        }
        AnimatedVisibility(hasNoSearch, enter = fadeIn(Motion.fade()) + scaleIn(Motion.snappy(), 0.6f), exit = fadeOut(Motion.fade()) + scaleOut(Motion.snappy(), 0.6f)) { GlassIcon(Icons.Rounded.Search, "Search") { Go.to(MusicRoute.Search) } }
        GlassIcon(Icons.Rounded.Tune, "Music settings") { hasSettings = true }
    }) { pad ->
        Box(Modifier.fillMaxSize().pullToRefresh(isRefreshing, pulling, enabled = !isLibrary && !isOffline) {
            Feel.tap()
            isRefreshing = true
            scope.launch { try { val mixes = App.scope.launch { ForYou.refresh() }; MusicFront.load(again = true); mixes.join() } finally { isRefreshing = false } }
        }) {
            LazyColumn(Modifier.fillMaxSize().testTag("front"), list, pad.withSides(4.dp)) {
                item("search", "search") { SearchPill(Modifier.padding(horizontal = 20.dp).padding(bottom = 16.dp)) { Go.to(MusicRoute.Search) } }
                item("part", "part") { Segments(listOf(false to "Discover", true to "Library"), isLibrary, Modifier.padding(horizontal = 20.dp).padding(bottom = GAP)) { if (it != isLibrary) { Feel.tick(); Prefs.set("music-part", if (it) "library" else "discover") } } }
                if (isLibrary) libraryParts(saved.size) { isNaming = true }
                else if (isOffline) offlineParts(saved, files)
                else {
                    if (occasion != null && lastTime != null) item("replay", "replay") { ReplayCard(occasion, lastTime) }
                    forYouParts { isPicking = true }
                    if (MusicStore.all.recent.size > 2) item("again", "shelf") { ShelfView(Shelf("Play again", MusicStore.all.recent.take(24)), part(), after = 5) }
                    val page = MusicFront.page
                    if (page == null) item("waiting", "waiting") { Waiting(MusicFront.problem, SkeletonKind.shelves) { App.scope.launch { MusicFront.load(again = true) } } }
                    else itemsIndexed(page.shelves, { n, shelf -> "front $n ${shelf.title}" }, { _, _ -> "shelf" }) { n, shelf -> ShelfView(shelf, part(), after = 8 + n) }
                }
            }
            PullToRefreshDefaults.Indicator(pulling, isRefreshing, Modifier.align(Alignment.TopCenter).padding(top = pad.calculateTopPadding()), Theme.charcoal, Color.White)
        }
    }
    if (hasSettings) Sheet({ hasSettings = false }) { MusicSettingsSheet { hasSettings = false } }
    if (isPicking) ArtistPicker { isPicking = false }
    if (isNaming) NameQuestion("New playlist", "Create", close = { isNaming = false }) { Go.to(MusicRoute.Playlist(MusicStore.makePlaylist(it).id)) }
}

/** Between two parts of the front page. */
internal val GAP = 26.dp
/** For a part of the front page. When something comes in above it, it glides down. */
internal fun LazyItemScope.part(): Modifier = Modifier.animateItem(fadeInSpec = null, placementSpec = Motion.card()).padding(bottom = GAP)

@Composable private fun SearchPill(modifier: Modifier, onTap: () -> Unit) = Row(modifier.fillMaxWidth().tap(scale = 0.98f, onTap = onTap).testTag("music-search").pane(24.dp).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    Icon(Icons.Rounded.Search, null, Modifier.size(21.dp), Theme.second)
    Text("Songs, artists, albums or a link", style = Type.body, color = Theme.second, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

// MARK: Library

private class Tile(val name: String, val icon: ImageVector, val count: Int, val route: MusicRoute)

private fun LazyListScope.libraryParts(downloads: Int, name: () -> Unit) {
    val all = MusicStore.all
    item("tiles", "tiles") {
        Tiles(listOf(
            Tile("Liked songs", Icons.Rounded.Favorite, all.liked.size, MusicRoute.Liked), Tile("Downloads", Icons.Rounded.ArrowCircleDown, downloads, MusicRoute.Downloads),
            Tile("On this phone", Icons.Rounded.PhoneAndroid, 0, MusicRoute.Files), Tile("Recently played", Icons.Rounded.History, all.recent.size, MusicRoute.Recent),
            Tile("Most played", Icons.Rounded.BarChart, 0, MusicRoute.Most), Tile("Saved", Icons.Rounded.Bookmark, all.saved.size, MusicRoute.Saved),
        ))
    }
    item("replay", "replay") { ReplayRow(Modifier.comes(6).padding(horizontal = 20.dp).padding(bottom = 12.dp)) }
    item("offline", "offline") {
        PaneSwitch("Offline mode", "Only plays what's on this phone", Offline.isChosen, Modifier.comes(6).padding(horizontal = 20.dp).padding(bottom = GAP), "offline-switch", Icons.Rounded.AirplanemodeActive) { Offline.isChosen = it }
    }
    item("playlists", "playlists") {
        Column(Modifier.comes(7).padding(bottom = 8.dp), Arrangement.spacedBy(10.dp)) {
            ShelfTitle("Playlists", style = Type.title3)
            Row(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(10.dp)) {
                SmallButton("New", Icons.Rounded.Add, Modifier.weight(1f), name)
                SmallButton("Transfer", Icons.Rounded.MoveToInbox, Modifier.weight(1f).testTag("transfer")) { Go.to(MusicRoute.Transfer) }
            }
            if (all.playlists.isEmpty()) Text("Make a playlist, or bring yours from Apple Music, Spotify and other apps with Transfer.", Modifier.padding(horizontal = 20.dp, vertical = 4.dp), style = Type.footnote, color = Theme.second)
        }
    }
    item("finding", "finding") { FindingCard(Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp)) }
    if (Fresh.mix != null) item("fresh", "list") { FreshRow(Modifier.animateItem().comes(8)) }
    items(all.playlists, { it.id }, { "list" }) { playlist ->
        val spot = rememberSpot()
        ListRow(playlist.name, songCount(playlist.tunes.size), Modifier.animateItem().comes(9 + all.playlists.indexOf(playlist)), "playlist-" + playlist.name, { PlaylistCover(playlist.tunes, it.zooms(spot), picture = playlist.picture) }, items = { close ->
            MenuItem("Play", Icons.Rounded.PlayArrow, enabled = playlist.tunes.isNotEmpty()) { close(); Player.play(playlist.tunes) }
            MenuItem("Shuffle", Icons.Rounded.Shuffle, enabled = playlist.tunes.isNotEmpty()) { close(); Player.play(playlist.tunes, shuffled = true) }
            MenuItem("Add to queue", Icons.AutoMirrored.Rounded.QueueMusic, enabled = playlist.tunes.isNotEmpty()) { close(); Put.last(playlist.tunes) }
            MenuLine()
            MenuItem("Delete playlist", Icons.Rounded.Delete, danger = true) { close(); Player.say("Deleted “${playlist.name}”", MusicStore.deletePlaylist(playlist.id)) }
        }) { Go.to(MusicRoute.Playlist(playlist.id), spot) }
    }
}

@Composable private fun Tiles(tiles: List<Tile>) = BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
    val count = ((maxWidth + 12.dp) / 162.dp).toInt().coerceIn(1, 6).let { if (it in 4..5) 3 else it }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for ((n, row) in tiles.chunked(count).withIndex()) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for ((m, tile) in row.withIndex()) Column(Modifier.weight(1f).comes(n * count + m).tap { Go.to(tile.route) }.testTag("library-" + tile.name).semantics { contentDescription = tile.name + if (tile.count > 0) ", ${tile.count}" else "" }.pane(16.dp).padding(14.dp), Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Icon(tile.icon, null, Modifier.size(22.dp), Color.White)
                    if (tile.count > 0) Text("${tile.count}", style = Type.subheadline.even, color = Theme.second, maxLines = 1)
                }
                Text(tile.name, style = Type.subheadline.copy(fontWeight = FontWeight.Medium), maxLines = 1, autoSize = fitting(Type.subheadline))
            }
            repeat(count - row.size) { Box(Modifier.weight(1f)) }
        }
    }
}

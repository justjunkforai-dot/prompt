package com.transformer.anyformat.ui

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowCircleDown
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.music.Music
import com.transformer.anyformat.music.MusicPage
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Transfer
import com.transformer.anyformat.music.Tune
import kotlinx.coroutines.CancellationException

/** Everything that opens on top of the front page. Another page in the same place begins anew. */
@Composable fun MusicRouteScreen(route: MusicRoute) = key(route) {
    when (route) {
        is MusicRoute.Page -> MusicPageScreen(route.tune.title, route.tune) { Music.open(route.tune) }
        is MusicRoute.Link -> MusicPageScreen("Link", null) { Music.link(route.url) }
        is MusicRoute.ShelfOf -> SongListScreen(SongsOf.fixed, route.title, route.tunes)
        MusicRoute.Search -> SearchScreen()
        is MusicRoute.Playlist -> PlaylistScreen(route.id)
        MusicRoute.Liked -> SongListScreen(SongsOf.liked)
        MusicRoute.Downloads -> SongListScreen(SongsOf.downloads)
        MusicRoute.Files -> SongListScreen(SongsOf.files)
        MusicRoute.Recent -> SongListScreen(SongsOf.recent)
        MusicRoute.Most -> SongListScreen(SongsOf.most)
        MusicRoute.Saved -> SongListScreen(SongsOf.saved)
        is MusicRoute.MixOf -> MixScreen(route.id)
        MusicRoute.Taste -> TasteScreen()
        is MusicRoute.Replay -> ReplayScreen(route.period, route.back)
        MusicRoute.Transfer -> TransferScreen()
        MusicRoute.Doubts -> DoubtsScreen()
    }
}

/** What a page has got so far. */
@Stable internal class Loaded {
    var page by mutableStateOf<MusicPage?>(null)
    var problem by mutableStateOf<Downloader.Problem?>(null)
    var attempt by mutableIntStateOf(0)
    suspend fun load(get: suspend () -> MusicPage) {
        if (page != null) return
        problem = null
        try { page = get() } catch (e: CancellationException) { throw e } catch (e: Throwable) { problem = e.asProblem }
    }
}

/** How many cards of this width fit next to each other, and all of them in rows. */
@Composable internal fun rememberRows(tunes: List<Tune>, width: Dp): List<List<Tune>> {
    val count = maxOf(2, ((width - 24.dp) / 164.dp).toInt())
    return remember(tunes, count) { tunes.chunked(count) }
}
internal fun LazyListScope.cardRows(rows: List<List<Tune>>, after: Int = 0) {
    val count = rows.firstOrNull()?.size ?: return
    itemsIndexed(rows, { n, row -> "cards $n ${row[0].id}" }, { _, _ -> "cards" }) { n, row ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp), Arrangement.spacedBy(16.dp)) {
            row.forEachIndexed { m, tune -> TuneCard(tune, Modifier.weight(1f).comes(after + n * count + m), null) }
            // The last row may not be full, but its cards are as wide as the others.
            repeat(count - row.size) { Box(Modifier.weight(1f)) }
        }
    }
}

/** An album, artist, playlist, mood, or whatever a link leads to. */
@Composable private fun MusicPageScreen(title: String, art: Tune?, load: suspend () -> MusicPage) {
    val loaded = rememberKept { Loaded() }
    LaunchedEffect(loaded.attempt) { loaded.load(load) }
    MusicPageBody(title, art, loaded.page, loaded.problem) { loaded.attempt++ }
}

@Composable internal fun MusicPageBody(title: String, art: Tune?, page: MusicPage?, problem: Downloader.Problem?, retry: () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val isArtist = art?.kind == "artist"
    val isBare = art?.kind == "mood" || art?.kind == "releases"
    val name = page?.title?.ifEmpty { null } ?: title
    val cover = remember(art, page, name) { Tune(art?.kind ?: "playlist", "page", art?.key ?: name, name, art = page?.art ?: art?.art) }
    // Lying down, the name and the play button should still be on the screen.
    val hero = if (maxWidth > maxHeight) maxOf(200.dp, maxHeight * 0.7f) else minOf(460.dp, maxWidth * 1.08f)
    val side = minOf(256.dp, maxHeight * 0.52f)
    val list = rememberLazyListState()
    val pull = rememberPull(list)
    val density = LocalDensity.current
    // From where on the name isn't on the page any more, but in its header.
    val gone = with(density) { (if (isArtist) hero - 150.dp else side + 20.dp).toPx() }
    val soft = with(density) { 48.dp.toPx() }
    val width = maxWidth
    // Songs under a heading lie in shelves. What can be picked are the rows of the page itself.
    val songs = remember(page) { page?.shelves.orEmpty().filter { it.title.isEmpty() }.flatMap { it.items }.filter { it.plays } }
    val picking = rememberPicking()
    if (!isBare) PageGlow(cover.takeIf { it.art != null })
    if (isArtist) HeroPicture(cover, hero, pull)
    Page(name, solid = { if (isBare) 1f else ((pull.up - gone + soft) / soft).coerceIn(0f, 1f) }, begin = if (picking.isOn) ({ PickAll(picking, songs) }) else null, low = { PickingBar(picking, songs, page?.let { folderOf(it, name) } ?: name) }, end = {
        if (picking.isOn) PickDone(picking) else if (page != null) PageButtons(name, art, cover, page, isBare, if (songs.isEmpty()) null else picking::start)
    }) { pad ->
        val moods = page?.shelves.orEmpty().map { if (it.title.isEmpty() && it.items.none(Tune::plays)) rememberRows(it.items, width) else null }
        val keys = remember(page) { page?.shelves.orEmpty().map { keysOf(it.items) } }
        LazyColumn(Modifier.fillMaxSize().pulled(pull), list, pad.withSides(if (isBare || isArtist) 0.dp else 8.dp, !isArtist)) {
            if (isArtist) item("head", "hero") { HeroTitle(cover, page?.detail ?: art.detail, page?.songs.orEmpty(), hero) }
            else if (!isBare) item("head", "head") { Head(name, cover, art, page, side, pull, !picking.isOn) }
            if (page == null) { item("waiting", "waiting") { Waiting(problem, SkeletonKind.rows, retry = retry) }; return@LazyColumn }
            page.shelves.forEachIndexed { n, shelf ->
                val rows = moods.getOrNull(n)
                if (rows != null) cardRows(rows, n * 4)
                else if (shelf.title.isEmpty()) itemsIndexed(shelf.items, { m, _ -> "$n ${keys[n][m]}" }, { _, _ -> "tune" }) { m, tune -> Pickable(tune, picking, Modifier.comes(m).asRow()) { TuneRow(tune, Modifier, shelf.items, art?.kind == "album", !picking.isOn) } }
                else item("shelf $n", "shelf") { ShelfView(shelf, Modifier.padding(top = if (n == 0) 14.dp else 24.dp), stacked = isArtist && n == 0, after = minOf(9, n * 4)) }
            }
            page.about?.let { item("about", "about") { About(it) } }
        }
    }
}

@Composable private fun PageButtons(name: String, art: Tune?, cover: Tune, page: MusicPage, isBare: Boolean, pick: (() -> Unit)?) {
    if (art != null && !isBare && art.kind != "song") {
        val keeps = MusicStore.keeps(art)
        // What's remembered has the page's real name and cover.
        GlassIcon(if (keeps) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, if (keeps) "Remove from library" else "Save to library") { Feel.tap(); MusicStore.toggleSaved(art.copy(title = name, art = art.art ?: page.art)) }
    }
    if (page.songs.isEmpty()) return
    GlassMore { close ->
        var keeps by remember { mutableStateOf(false) }
        if (keeps) return@GlassMore KeepItems(page.songs, folderOf(page, name), { keeps = false }, close)
        if (pick != null) MenuItem("Select songs", Icons.Rounded.CheckCircleOutline) { close(); pick() }
        MenuItem("Play next", Icons.AutoMirrored.Rounded.PlaylistPlay) { close(); Put.next(page.songs) }
        MenuItem("Add to queue", Icons.AutoMirrored.Rounded.QueueMusic) { close(); Put.last(page.songs) }
        MenuItem("Add to playlist…", Icons.AutoMirrored.Rounded.PlaylistAdd) { close(); Library.filing = page.songs }
        MenuItem("Download all", more = true) { keeps = true }
        page.radio?.let { radio -> MenuItem("Radio", Icons.Rounded.Sensors) { close(); Go.to(MusicRoute.Page(Tune("playlist", "youtube", if (radio.startsWith("RD")) radio else "RDAMPL$radio", "$name radio", art = cover.art))) } }
        art?.page?.let { link -> MenuItem("Share link", Icons.Rounded.Share) { close(); Share.text(link) } }
    }
}
private fun folderOf(page: MusicPage, name: String) = listOfNotNull(page.artist, name).joinToString(" - ")

@Composable private fun Head(name: String, cover: Tune, art: Tune?, page: MusicPage?, side: Dp, pull: Pull, hasButtons: Boolean) = Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 14.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
    LivelyCover(side, pull) { CoverView(cover, it.floats(14.dp).zooms(LocalZoomKey.current, 14.dp), 14.dp, art) }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
        Text(name, Modifier.semantics { heading() }, style = Type.title2, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
        page?.artist?.let { artist ->
            val id = page.artistId
            Text(artist, (if (id != null) Modifier.tap { Go.to(MusicRoute.Page(Tune("artist", "youtube", id, artist))) } else Modifier).padding(horizontal = 12.dp, vertical = if (id != null) 8.dp else 2.dp), style = Type.headline.copy(fontWeight = FontWeight.Medium), color = Color.White.copy(0.82f), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        (page?.detail ?: art?.detail)?.let { Text(it, style = Type.footnote, color = Theme.second, textAlign = TextAlign.Center) }
    }
    val songs = page?.songs.orEmpty()
    if (songs.isNotEmpty() && hasButtons) PlayButtons(songs, Modifier.widthIn(max = 420.dp))
    if (page != null && songs.size > 1 && hasButtons) KeepButtons(songs, folderOf(page, name), name) { Transfer.resume(again = true) }
}

/** Download, and save as a playlist: quieter than playing. */
@Composable internal fun KeepButtons(songs: List<Tune>, folder: String, name: String, saved: () -> Unit = {}) = Row(Modifier.widthIn(max = 420.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
    Box(Modifier.weight(1f)) {
        var isOpen by remember { mutableStateOf(false) }
        Quiet("Download", Icons.Rounded.ArrowCircleDown) { isOpen = true }
        GlassMenu(isOpen, { isOpen = false }) { KeepMenuItems(songs, folder) { isOpen = false } }
    }
    Box(Modifier.weight(1f)) { Quiet("Save as playlist", Icons.Rounded.Add) { Feel.success(); MusicStore.makePlaylist(name, songs); Player.say("Saved to your playlists"); saved() } }
}
@Composable private fun Quiet(text: String, icon: ImageVector, onTap: () -> Unit) = Row(Modifier.fillMaxWidth().tap(onTap = onTap).heightIn(min = 44.dp), Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
    Icon(icon, null, Modifier.size(18.dp), Color.White.copy(0.85f))
    Text(text, style = Type.subheadline.copy(fontWeight = FontWeight.Medium), color = Color.White.copy(0.85f), maxLines = 1, autoSize = fitting(Type.subheadline))
}

@Composable private fun About(text: String) = Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 28.dp), Arrangement.spacedBy(8.dp)) {
    var isReading by rememberSaveable { mutableStateOf(false) }
    var isLong by remember { mutableStateOf(false) }
    Text("About", Modifier.semantics { heading() }, style = Type.title3)
    Text(text, style = Type.subheadline, color = Theme.second, maxLines = if (isReading) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis, onTextLayout = { if (it.hasVisualOverflow) isLong = true })
    if (isLong) Text(if (isReading) "Less" else "More", Modifier.tap { isReading = !isReading }.padding(vertical = 10.dp).padding(end = 24.dp), style = Type.subheadline.copy(fontWeight = FontWeight.Medium))
}

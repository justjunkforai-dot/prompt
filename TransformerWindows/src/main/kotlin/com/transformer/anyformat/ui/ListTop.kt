package com.transformer.anyformat.ui

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import com.transformer.anyformat.music.Offline
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune

/** The top of a list of songs: what it is, what plays it, a field to find some of them, and the names of the columns, which sort them. */
internal fun LazyListScope.listTop(title: String, kind: SongsOf, all: List<Tune>?, songs: List<Tune>, filter: String, find: (String) -> Unit, isPicking: Boolean) {
    item("head", "list head") {
        val isTight = LocalRoom.current < 640.dp
        val big = if (isTight) 128.dp else 184.dp
        Row(Modifier.fillMaxWidth().padding(horizontal = side).padding(top = 8.dp, bottom = 24.dp), Arrangement.spacedBy(if (isTight) 20.dp else 28.dp), Alignment.Bottom) {
            KindCover(kind, all.orEmpty(), Modifier.size(big))
            Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                Text(title, Modifier.semantics { heading() }, style = headTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (all == null) "Looking…" else if (all.isEmpty()) "" else summary(all), style = Type.subheadline, color = Theme.second)
                Row(Modifier.fillMaxWidth().padding(top = 14.dp).heightIn(min = 44.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    if (songs.isNotEmpty()) {
                        BigButton("Play", Icons.Rounded.PlayArrow, true, Modifier.testTag("play-all")) { Feel.tap(); Player.play(songs) }
                        if (songs.size > 1) BigButton("Shuffle", Icons.Rounded.Shuffle, false, Modifier.testTag("shuffle-all")) { Feel.tap(); Player.play(songs, shuffled = true) }
                    }
                    if ((all?.size ?: 0) > 1) Box(Modifier.weight(1f), Alignment.CenterEnd) { SlimField(filter, find, "Find in this list", Modifier.widthIn(max = 240.dp)) }
                }
            }
        }
    }
}
internal fun LazyListScope.listColumns(songs: List<Tune>, order: Order, sort: (Order) -> Unit) { if (songs.size > 1) item("columns", "columns") { Columns(order, sort) } }
/** The name comes into the header when the big one has gone. */
internal fun listSolid(list: LazyListState): Float = if (list.firstVisibleItemIndex > 0) 1f else ((list.firstVisibleItemScrollOffset - 90f) / 90f).coerceIn(0f, 1f)

/** A click sorts, a second one turns it around or brings back the own order. They stand where the rows have the same. */
@Composable private fun Columns(order: Order, sort: (Order) -> Unit) = BoxWithConstraints(Modifier.asRow().fillMaxWidth().makesRoom(SongPicking.now)) {
    val isWide = maxWidth >= 620.dp
    Row(Modifier.fillMaxWidth().height(34.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Spacer(Modifier.width(44.dp))
        Row(Modifier.weight(if (isWide) 1.35f else 1f), Arrangement.spacedBy(18.dp)) {
            Column("Title", order == Order.title, true) { sort(if (order == Order.title) Order.own else Order.title) }
            Column("Artist", order == Order.artist, true) { sort(if (order == Order.artist) Order.own else Order.artist) }
        }
        if (isWide) Box(Modifier.weight(0.8f)) { Column("Album", order == Order.album, true) { sort(if (order == Order.album) Order.own else Order.album) } }
        Spacer(Modifier.width(34.dp))
        Box(Modifier.widthIn(min = 38.dp), Alignment.CenterEnd) { Column("Time", order == Order.longest || order == Order.shortest, order == Order.shortest) { sort(if (order == Order.longest) Order.shortest else if (order == Order.shortest) Order.own else Order.longest) } }
        Spacer(Modifier.width(34.dp))
    }
    Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(0.7.dp).background(Color.White.copy(0.08f)))
}
@Composable private fun Column(name: String, isOn: Boolean, isUp: Boolean, onTap: () -> Unit) = Row(Modifier.tap(onTap = onTap).semantics { contentDescription = "Sort by ${name.lowercase()}" }.height(30.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
    Text(name, style = Type.caption.copy(fontWeight = FontWeight.SemiBold), color = if (isOn) Color.White else Theme.third, maxLines = 1, softWrap = false)
    if (isOn) Icon(if (isUp) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, Modifier.size(14.dp), Color.White)
}

/** A field for headers and lists: only as large as it has to be. */
@Composable internal fun SlimField(text: String, change: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    val isOn by source.collectIsFocusedAsState()
    BasicTextField(text, change, modifier.semantics { contentDescription = hint }, textStyle = Type.subheadline.copy(color = Color.White), singleLine = true, cursorBrush = SolidColor(Color.White), interactionSource = source) { field ->
        Row(Modifier.fillMaxWidth().height(38.dp).background(Color.White.copy(if (isOn) 0.13f else 0.08f), CircleShape).border(0.7.dp, Color.White.copy(if (isOn) 0.28f else 0.09f), CircleShape).padding(start = 12.dp, end = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search, null, Modifier.size(17.dp), Theme.second)
            Box(Modifier.weight(1f), Alignment.CenterStart) { if (text.isEmpty()) Text(hint, style = Type.subheadline, color = Theme.third, maxLines = 1, overflow = TextOverflow.Ellipsis); field() }
            if (text.isNotEmpty()) IconTap(Icons.Rounded.Close, "Clear", size = 15.dp, room = 28.dp) { change("") }
        }
    }
}

/** The covers of what's in it, far behind its sign. */
@Composable private fun KindCover(kind: SongsOf, tunes: List<Tune>, modifier: Modifier) {
    val shape = RoundedCornerShape(16.dp)
    val icon: ImageVector = when (kind) {
        SongsOf.liked -> Icons.Rounded.Favorite; SongsOf.downloads -> Icons.Rounded.ArrowCircleDown; SongsOf.files -> Icons.Rounded.LaptopWindows
        SongsOf.recent -> Icons.Rounded.History; SongsOf.most -> Icons.Rounded.BarChart; SongsOf.saved -> Icons.Rounded.Bookmark; SongsOf.fixed -> Icons.AutoMirrored.Rounded.QueueMusic
    }
    Box(modifier.dropShadow(shape, Shadow(44.dp, Color.Black, offset = DpOffset(0.dp, 16.dp), alpha = 0.45f)).clip(shape).background(Color(0xFF1C1D21)), Alignment.Center) {
        if (tunes.any { it.art != null }) PlaylistCover(tunes, Modifier.matchParentSize().blur(26.dp), 0.dp)
        Spacer(Modifier.matchParentSize().background(Brush.linearGradient(listOf(Color.White.copy(0.16f), Color.Black.copy(0.34f)))).border(0.8.dp, Color.White.copy(0.16f), shape))
        Icon(icon, null, Modifier.fillMaxSize(0.42f), Color.White.copy(0.96f))
    }
}

@Composable internal fun OfflineButtons(shuffle: (() -> Unit)?, online: (() -> Unit)?) = Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    shuffle?.let { BigButton("Shuffle everything", Icons.Rounded.Shuffle, true, Modifier.testTag("offline-shuffle"), it) }
    online?.let { BigButton("Turn offline mode off", null, false, Modifier.testTag("go-online"), it) }
}

@Composable internal fun DoneWord(close: () -> Unit) = IconTap(Icons.Rounded.Close, "Close", size = 20.dp, room = 38.dp, tint = Theme.second, onTap = close)

/** Files are shown beside the glass, not under it. */
@Composable internal fun frameRoom(): PaddingValues = LocalEdges.current.let { PaddingValues(start = it.left, end = it.right) }
@Composable internal fun frameBar(): PaddingValues = LocalEdges.current.let { PaddingValues(start = it.left + 18.dp, end = maxOf(it.right + 18.dp, Frame.CAPTIONS + 14.dp)) }

// MARK: Search

/** The same shade as under every header, all the way across the window. */
internal fun Modifier.searchBar(): Modifier = shade(SolidColor(Theme.ink.copy(0.9f)))
internal fun Modifier.searchFade(): Modifier = shade(Brush.verticalGradient(listOf(Theme.ink.copy(0.9f), Color.Transparent)))
internal fun Modifier.shade(brush: Brush): Modifier = drawBehind { drawRect(brush, Offset(-WHOLE, 0f), Size(size.width + 2 * WHOLE, size.height)) }
private const val WHOLE = 4000f

@Composable internal fun SearchWish(ask: (String) -> Unit) {
    val wish = Searches.wanted ?: return
    LaunchedEffect(wish) { Searches.wanted = null; ask(wish) }
}

/** Something to look around in: every mood and kind of music, in colours of their own. */
internal fun LazyListScope.searchIdle() {
    val moods = MusicFront.page?.shelves.orEmpty().flatMap { it.items }.filter { it.kind == "mood" }.distinctBy { it.id }
    if (moods.isEmpty() || Offline.isOn) return
    item("look around", "title") { Text("Look around", Modifier.padding(horizontal = side).padding(top = 22.dp, bottom = 12.dp).semantics { heading() }, style = Type.title3) }
    item("moods", "moods") { Moods(moods) }
}
@Composable internal fun Moods(moods: List<Tune>, modifier: Modifier = Modifier) {
    val count = (LocalRoom.current / 200.dp).toInt().coerceIn(2, 8)
    Column(modifier.padding(horizontal = side), Arrangement.spacedBy(14.dp)) {
        for (row in moods.chunked(count)) Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            for (mood in row) MoodTile(mood, Modifier.weight(1f))
            repeat(count - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}
@Composable private fun MoodTile(mood: Tune, modifier: Modifier) {
    val shape = RoundedCornerShape(16.dp)
    val hue = (mood.title.hashCode() and 0xffff) % 360f
    Box(modifier.tap(scale = 0.97f) { Go.open(mood) }.height(96.dp).clip(shape).background(Brush.linearGradient(listOf(Color.hsl(hue, 0.52f, 0.42f), Color.hsl((hue + 42) % 360, 0.6f, 0.2f)))).border(0.7.dp, Color.White.copy(0.14f), shape).drawBehind {
        // Rings that come in from the corner, like sound.
        for (n in 1..4) drawCircle(Color.White.copy(0.13f - n * 0.025f), size.height * (0.24f + n * 0.21f), Offset(size.width, size.height), style = Stroke(size.height * 0.085f))
    }.padding(14.dp)) { Text(mood.title, style = Type.headline.copy(fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis) }
}

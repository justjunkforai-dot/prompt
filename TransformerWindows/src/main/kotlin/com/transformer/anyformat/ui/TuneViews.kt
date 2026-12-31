package com.transformer.anyformat.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.App
import com.transformer.anyformat.music.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Plays what isn't a song (an album, an artist, a playlist) without opening it. */
object Quick {
    /** What's being fetched right now. */
    var busy by mutableStateOf<String?>(null); private set
    fun play(tune: Tune) {
        if (tune.plays) return Go.tap(tune)
        if (busy != null) return
        busy = tune.id
        App.scope.launch {
            try {
                val songs = Music.open(tune).songs
                if (songs.isEmpty()) Go.to(MusicRoute.Page(tune)) else Player.play(songs)
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { Player.say(e.asProblem.message ?: "That didn't work.") } finally { busy = null }
        }
    }
    /** Whether this is where the music comes from. */
    fun isPlaying(tune: Tune): Boolean = tune.plays && Player.tune?.id == tune.id && Player.isPlaying
}

/** Words that lead somewhere: underlined under the mouse. */
@Composable fun LinkText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Theme.second, onTap: (() -> Unit)?) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Text(text, if (onTap == null) modifier else modifier.pointerHoverIcon(PointerIcon.Hand).clickable(source, null, onClick = onTap), if (hovered && onTap != null) Color.White else color, style = if (hovered && onTap != null) style.copy(textDecoration = TextDecoration.Underline) else style, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** A song in a list: number or cover, name, album, length; what one can do with it comes up under the mouse. [among] are the songs around it, which play after it. */
@Suppress("UNUSED_PARAMETER") @Composable fun TuneRow(tune: Tune, modifier: Modifier = Modifier, among: List<Tune> = emptyList(), numbered: Boolean = false, swipes: Boolean = true, more: (@Composable ColumnScope.(() -> Unit) -> Unit)? = null) {
    val isCurrent = tune.plays && Player.tune?.id == tune.id
    val isKept = tune.id in MusicStore.all.downloads
    val fades = tune.plays && !Offline.canPlay(tune)
    val spot = if (tune.plays) null else rememberSpot()
    val held = remember { Held() }
    val source = remember { MutableInteractionSource() }
    val hovered = source.collectIsHoveredAsState().value || held.isOpen
    val menu: @Composable ColumnScope.(() -> Unit) -> Unit = { close -> TuneMenuItems(tune, close); if (more != null) { MenuLine(); more(close) } }
    BoxWithConstraints(modifier.fillMaxWidth().hoverable(source).graphicsLayer { alpha = if (fades) 0.38f else 1f }) {
        val isWide = maxWidth >= 620.dp
        Row(Modifier.fillMaxWidth().carries(tune).tapOrHold(held, lights = true) { if (isCurrent) Player.toggle() else Go.tap(tune, among, spot) }.testTag("tune-" + tune.title).heightIn(min = 54.dp).padding(vertical = 5.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
            Front(tune, numbered, isCurrent, hovered, spot)
            Column(Modifier.weight(if (isWide && tune.album != null && !numbered) 1.35f else 1f), Arrangement.spacedBy(1.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tune.title, Modifier.weight(1f, fill = false), style = if (isCurrent) current else name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (tune.explicit == true) Icon(Icons.Rounded.Explicit, "Explicit", Modifier.size(13.dp), Theme.second)
                }
                val line = lineOf(tune, numbered)
                if (line.isNotEmpty() || isKept) Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (isKept) Icon(Icons.Rounded.ArrowCircleDown, "Downloaded", Modifier.size(13.dp), Theme.second)
                    val artist = tune.artistPage
                    LinkText(if (tune.plays && !tune.isLive && !line.isNullOrEmpty()) tune.artist ?: line else line, Type.footnote, onTap = artist?.let { { Go.open(it) } })
                }
            }
            if (isWide && tune.plays && !numbered) tune.album?.let { album -> val page = tune.albumPage; LinkText(album, Type.footnote, Modifier.weight(0.8f), onTap = page?.let { { Go.open(it) } }) }
            if (tune.plays && !tune.isLive) {
                val likes = MusicStore.likes(tune)
                // Its place is always there, so that nothing moves when the mouse comes.
                Box(Modifier.size(34.dp), Alignment.Center) { if (hovered || likes) IconTap(if (likes) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (likes) "Remove from liked" else "Like", size = 17.dp, room = 34.dp, tint = if (likes) Color.White else Theme.second) { MusicStore.toggleLike(tune) } }
            }
            val length = tune.duration ?: 0.0
            if (tune.plays) Text(if (length > 0) clockText(length) else "", Modifier.widthIn(min = 38.dp), style = clock, color = Theme.second, maxLines = 1, softWrap = false, textAlign = androidx.compose.ui.text.style.TextAlign.End)
            Box(Modifier.size(34.dp), Alignment.Center) { if (hovered) More("More about ${tune.title}", menu) }
        }
        HeldMenu(held, menu)
    }
}

/** What stands at the beginning of a row. Under the mouse it's the button that plays it. */
@Composable private fun Front(tune: Tune, numbered: Boolean, isCurrent: Boolean, hovered: Boolean, spot: String?) {
    val plays = isCurrent && Player.isPlaying
    val sign: @Composable (Dp) -> Unit = { size ->
        if (Quick.busy == tune.id) CircularProgressIndicator(Modifier.size(size * 0.8f), Color.White, 2.dp)
        else if (hovered && tune.plays) Icon(if (plays) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, Modifier.size(size), Color.White)
        else if (isCurrent) PlayingBars(Modifier.size(size * 0.8f))
    }
    if (numbered && tune.number != null) Box(Modifier.size(30.dp, 44.dp), Alignment.Center) { if (hovered || isCurrent) sign(22.dp) else Text("${tune.number}", style = Type.subheadline.even, color = Theme.second, maxLines = 1, softWrap = false) }
    else Box(Modifier.size(44.dp).zooms(spot, 7.dp)) {
        CoverView(tune, Modifier.fillMaxSize(), 7.dp)
        val dim by animateFloatAsState(if ((hovered && tune.plays) || isCurrent) 1f else 0f, tween(90), label = "dim")
        if (dim > 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = dim }.background(Color.Black.copy(0.55f), if (tune.kind == "artist") CircleShape else RoundedCornerShape(7.dp)), Alignment.Center) { sign(24.dp) }
    }
}
private val name = Type.subheadline.copy(fontWeight = FontWeight.Medium)
private val current = Type.subheadline.copy(fontWeight = FontWeight.Bold)
private val clock = Type.footnote.even

/** Three dots with a menu behind them. */
@Composable fun More(label: String, items: @Composable ColumnScope.(() -> Unit) -> Unit) = Box {
    var isOpen by remember { mutableStateOf<Boolean?>(null) }
    IconTap(Icons.Rounded.MoreHoriz, label, size = 20.dp, room = 34.dp, tint = Theme.second) { isOpen = true }
    isOpen?.let { GlassMenu(it, { isOpen = false }) { items { isOpen = false } } }
}

/** The silver button that comes up on a cover. */
@Composable internal fun PlayDot(shows: Boolean, isPlaying: Boolean, isBusy: Boolean, label: String, modifier: Modifier = Modifier, size: Dp = 44.dp, onTap: () -> Unit) {
    val here by animateFloatAsState(if (shows || isPlaying || isBusy) 1f else 0f, Motion.snappy(), label = "dot")
    if (here > 0.01f) Box(modifier.graphicsLayer { alpha = here.coerceIn(0f, 1f); translationY = (1 - here) * 10.dp.toPx(); val s = 0.8f + 0.2f * here; scaleX = s; scaleY = s; shadowElevation = 12.dp.toPx(); shape = CircleShape }
        .size(size).tap(scale = 0.9f, onTap = onTap).background(Theme.silver, CircleShape).semantics { contentDescription = label }, Alignment.Center) {
        if (isBusy) CircularProgressIndicator(Modifier.size(size * 0.46f), Color.Black, 2.dp) else Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, Modifier.size(size * 0.6f), Color.Black)
    }
}

/** A cover with its name. Under the mouse it lifts, and can be played without opening it. */
@Composable fun TuneCard(tune: Tune, modifier: Modifier = Modifier, width: Dp? = CARD) {
    val spot = rememberSpot()
    val held = remember { Held() }
    val isRound = tune.kind == "artist"
    val source = remember { MutableInteractionSource() }
    val hovered = source.collectIsHoveredAsState().value || held.isOpen
    val lift by animateFloatAsState(if (hovered) 1f else 0f, Motion.snappy(), label = "lift")
    Box(modifier.then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth()).hoverable(source)) {
        Column(Modifier.fillMaxWidth().carries(tune).tapOrHold(held, 0.975f) { Go.tap(tune, spot = spot) }.testTag("card-" + tune.title), Arrangement.spacedBy(9.dp), if (isRound) Alignment.CenterHorizontally else Alignment.Start) {
            Box(Modifier.fillMaxWidth().square().graphicsLayer { translationY = -3.dp.toPx() * lift; shadowElevation = 22.dp.toPx() * lift; shape = if (isRound) CircleShape else RoundedCornerShape(12.dp) }) {
                CoverView(tune, Modifier.fillMaxSize().zooms(spot, if (isRound) 999.dp else 12.dp), 12.dp)
                if (lift > 0.01f && !isRound) Spacer(Modifier.fillMaxSize().graphicsLayer { alpha = lift.coerceIn(0f, 1f) }.clip(RoundedCornerShape(12.dp)).background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color.Black.copy(0.5f))))
                PlayDot(hovered, Quick.isPlaying(tune), Quick.busy == tune.id, "Play ${tune.title}", Modifier.align(Alignment.BottomEnd).padding(10.dp)) { if (Quick.isPlaying(tune)) Player.pause() else Quick.play(tune) }
            }
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp), if (isRound) Alignment.CenterHorizontally else Alignment.Start) {
                Text(tune.title, style = name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val artist = tune.artistPage.takeIf { tune.plays }
                LinkText(tune.line, Type.caption, onTap = artist?.let { { Go.open(it) } })
            }
        }
        HeldMenu(held) { TuneMenuItems(tune, it) }
    }
}
val CARD = 172.dp

/** A title over a part of a page, and the way to all of it. */
@Composable fun ShelfTitle(title: String, modifier: Modifier = Modifier, style: TextStyle = Type.title2, end: @Composable () -> Unit = {}) =
    Row(modifier.fillMaxWidth().padding(start = side, end = side - 4.dp).heightIn(min = 34.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        end()
    }

/** The two arrows of a row that goes on to the side. */
@Composable fun Arrows(list: LazyListState) {
    val scope = rememberCoroutineScope()
    val left by remember(list) { derivedStateOf { list.canScrollBackward } }
    val right by remember(list) { derivedStateOf { list.canScrollForward } }
    if (!left && !right) return
    fun go(way: Int) = scope.launch {
        val room = list.layoutInfo.let { it.viewportSize.width - it.beforeContentPadding - it.afterContentPadding }
        // Whole things only: the next one that was cut off comes first.
        val size = list.layoutInfo.visibleItemsInfo.firstOrNull()?.let { it.size + list.layoutInfo.mainAxisItemSpacing } ?: return@launch
        list.animateScrollBy(way * (room / size).coerceAtLeast(1) * size.toFloat(), androidx.compose.animation.core.spring(1f, 170f))
    }
    Row(Modifier.pane(17.dp)) {
        IconTap(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Earlier", size = 20.dp, room = 34.dp, enabled = left) { go(-1) }
        IconTap(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Further", size = 20.dp, room = 34.dp, enabled = right) { go(1) }
    }
}

/** A row that goes on to the side, under the glass there. */
@Composable internal fun Shelf(title: String, modifier: Modifier = Modifier, after: Int = 0, gap: Dp = 18.dp, end: @Composable () -> Unit = {}, content: @Composable (LazyListState) -> Unit) {
    val list = rememberLazyListState()
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
        if (title.isNotEmpty()) ShelfTitle(title, Modifier.comes(after)) { end(); Arrows(list) }
        content(list)
    }
}
@Composable internal fun SideRow(list: LazyListState, gap: Dp = 18.dp, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) =
    LazyRow(Modifier.fillMaxWidth().bleeds(), list, rowEdges().let { PaddingValues(it.calculateStart(), 6.dp, it.calculateEnd(), 6.dp) }, horizontalArrangement = Arrangement.spacedBy(gap), content = content)

/** A titled part of a page: songs in columns, the rest as covers, moods as pills. [stacked]: songs below each other instead. [together]: the songs belong together and play one after the other. [after]: how many things come in before these. */
@Composable fun ShelfView(shelf: com.transformer.anyformat.music.Shelf, modifier: Modifier = Modifier, stacked: Boolean = false, together: Boolean = true, after: Int = 0) {
    val isMoods = shelf.items.firstOrNull()?.kind == "mood"
    val isSongs = remember(shelf) { shelf.items.count { it.plays } * 2 > shelf.items.size }
    val hasMore = shelf.more != null || shelf.items.size > (if (stacked) 6 else 12) && !isMoods
    val all: @Composable () -> Unit = { if (hasMore) Text("See all", Modifier.tap { Go.to(shelf.more?.let { MusicRoute.Page(it) } ?: MusicRoute.ShelfOf(shelf.title, shelf.items)) }.padding(horizontal = 10.dp, vertical = 7.dp), style = Type.footnote.copy(fontWeight = FontWeight.Medium), color = Theme.second) }
    if (isSongs && stacked) Column(modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        if (shelf.title.isNotEmpty()) ShelfTitle(shelf.title, Modifier.comes(after)) { all() }
        val songs = if (shelf.title.isEmpty()) shelf.items else shelf.items.take(if (LocalRoom.current > 900.dp) 10 else 6)
        // Two columns where there's room.
        val halves = if (LocalRoom.current > 900.dp) listOf(songs.take((songs.size + 1) / 2), songs.drop((songs.size + 1) / 2)) else listOf(songs)
        Row(Modifier.padding(horizontal = side), Arrangement.spacedBy(34.dp)) { halves.forEachIndexed { m, half -> Column(Modifier.weight(1f)) { half.forEachIndexed { n, tune -> TuneRow(tune, Modifier.comes(after + 1 + n + m), if (together) shelf.items else emptyList()) } } } }
        return
    }
    Shelf(shelf.title, modifier, after, end = all) { list ->
        when {
            isMoods -> {
                val columns = remember(shelf) { shelf.items.chunked(3) }
                SideRow(list, 10.dp) { itemsIndexed(columns, { n, _ -> n }) { place, column ->
                    Column(Modifier.width(IntrinsicSize.Max), Arrangement.spacedBy(10.dp)) { column.forEachIndexed { n, mood ->
                        Box((if (place < 6) Modifier.comes(after + 1 + n + place, 14.dp) else Modifier).fillMaxWidth().tap(scale = 0.97f) { Go.to(MusicRoute.Page(mood)) }.pane(12.dp).heightIn(min = 42.dp).padding(horizontal = 18.dp, vertical = 6.dp), Alignment.CenterStart) { Text(mood.title, style = name, maxLines = 1) }
                    } }
                } }
            }
            isSongs -> {
                val columns = remember(shelf) { shelf.items.take(32).chunked(4) }
                val room = LocalRoom.current - SIDE * 2
                val count = (room / 330.dp).toInt().coerceIn(1, 4)
                val wide = (room - 30.dp * (count - 1)) / count
                SideRow(list, 30.dp) { itemsIndexed(columns, { n, column -> "$n ${column[0].id}" }, { _, _ -> "column" }) { place, column ->
                    Column(Modifier.width(wide)) { column.forEachIndexed { n, tune -> TuneRow(tune, if (place < count) Modifier.comes(after + 1 + n + place) else Modifier, if (together) shelf.items else emptyList()) } }
                } }
            }
            else -> {
                val shown = remember(shelf) { shelf.items.take(24).distinctBy { it.id } }
                SideRow(list) { itemsIndexed(shown, { _, tune -> tune.id }, { _, _ -> "card" }) { n, tune -> TuneCard(tune, if (n < 7) Modifier.comes(after + 1 + n, 22.dp) else Modifier) } }
            }
        }
    }
}

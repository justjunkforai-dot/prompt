package com.transformer.anyformat.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowCircleDown
import androidx.compose.material.icons.rounded.Explicit
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Offline
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Shelf
import com.transformer.anyformat.music.Tune

/** A song in a list; [among] are the songs around it, which play after it. [numbered] shows its number instead of the cover. [swipes] is off in rows that scroll sideways. [more] are further things for its menu. */
@Composable fun TuneRow(tune: Tune, modifier: Modifier = Modifier, among: List<Tune> = emptyList(), numbered: Boolean = false, swipes: Boolean = true, more: (@Composable ColumnScope.(() -> Unit) -> Unit)? = null) {
    // When a song begins, the queue and the library change several times in a moment. Only the rows it's about are made again.
    val isCurrent by remember(tune) { derivedStateOf { tune.plays && Player.tune?.id == tune.id } }
    val isKept by remember(tune) { derivedStateOf { tune.id in MusicStore.all.downloads } }
    val fades by remember(tune) { derivedStateOf { tune.plays && !Offline.canPlay(tune) } }
    val spot = if (tune.plays) null else rememberSpot()
    val held = remember { Held() }
    val swipe = rememberSwipe()
    val menu: @Composable ColumnScope.(() -> Unit) -> Unit = { close -> TuneMenuItems(tune, close); if (more != null) { MenuLine(); more(close) } }
    Box(modifier.fillMaxWidth()) {
        SwipeSigns(swipe)
        Row((if (swipes && tune.plays) Modifier.swipes(swipe, tune) else Modifier).graphicsLayer { alpha = if (fades) 0.38f else 1f }.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).tapOrHold(held, 0.982f, lights = true) { if (isCurrent) Player.isOpen = true else Go.tap(tune, among, spot) }.testTag("tune-" + tune.title).padding(vertical = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                if (numbered && tune.number != null) Box(Modifier.size(28.dp, 44.dp), Alignment.Center) {
                    if (isCurrent) Lit { PlayingBars(Modifier.size(18.dp)) } else Text("${tune.number}", style = Type.subheadline.even, color = Theme.second, maxLines = 1, softWrap = false)
                } else Box(Modifier.size(48.dp).zooms(spot, 8.dp)) {
                    CoverView(tune, Modifier.fillMaxSize(), 8.dp)
                    if (isCurrent) Lit { Box(Modifier.fillMaxSize().background(Color.Black.copy(0.55f), RoundedCornerShape(8.dp)), Alignment.Center) { PlayingBars(Modifier.size(20.dp)) } }
                }
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(tune.title, Modifier.weight(1f, fill = false), style = if (isCurrent) current else Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (tune.explicit == true) Icon(Icons.Rounded.Explicit, "Explicit", Modifier.size(14.dp), Theme.second)
                    }
                    val line = lineOf(tune, numbered)
                    if (line.isNotEmpty() || isKept) Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (isKept) Icon(Icons.Rounded.ArrowCircleDown, "Downloaded", Modifier.size(14.dp), Theme.second)
                        Text(line, style = Type.footnote, color = Theme.second, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                val length = tune.duration ?: 0.0
                if (length > 0 && tune.plays) Text(clockText(length), style = clock, color = Theme.third, maxLines = 1, softWrap = false)
            }
            More("More about ${tune.title}", menu)
        }
        HeldMenu(held, menu)
    }
}
private val current = Type.body.copy(fontWeight = FontWeight.SemiBold)
private val clock = Type.footnote.even

/** Comes up softly, for what appears in a row that's already there. */
@Composable private fun Lit(content: @Composable () -> Unit) {
    val light = remember { Animatable(0f) }
    LaunchedEffect(Unit) { light.animateTo(1f, Motion.fade()) }
    Box(Modifier.graphicsLayer { alpha = light.value }) { content() }
}

/** Three dots with a menu behind them. */
@Composable fun More(label: String, items: @Composable ColumnScope.(() -> Unit) -> Unit) = Box {
    // Nothing as long as nobody asked: rows in a list shouldn't carry a menu around.
    var isOpen by remember { mutableStateOf<Boolean?>(null) }
    IconTap(Icons.Rounded.MoreHoriz, label, size = 21.dp, tint = Theme.second) { isOpen = true }
    isOpen?.let { GlassMenu(it, { isOpen = false }) { items { isOpen = false } } }
}

/** A cover with its name, for the rows that scroll sideways. */
@Composable fun TuneCard(tune: Tune, modifier: Modifier = Modifier, width: Dp? = 148.dp) {
    val spot = rememberSpot()
    val held = remember { Held() }
    val isRound = tune.kind == "artist"
    Box(modifier.then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())) {
        Column(Modifier.fillMaxWidth().tapOrHold(held) { Go.tap(tune, spot = spot) }.testTag("card-" + tune.title), Arrangement.spacedBy(7.dp), if (isRound) Alignment.CenterHorizontally else Alignment.Start) {
            CoverView(tune, Modifier.fillMaxWidth().square().zooms(spot, if (isRound) 999.dp else 12.dp), 12.dp)
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp), if (isRound) Alignment.CenterHorizontally else Alignment.Start) {
                Text(tune.title, style = name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(tune.line, style = Type.caption, color = Theme.second, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        HeldMenu(held) { TuneMenuItems(tune, it) }
    }
}
private val name = Type.subheadline.copy(fontWeight = FontWeight.Medium)

/** A title over a part of a page, and the way to all of it. */
@Composable fun ShelfTitle(title: String, modifier: Modifier = Modifier, style: TextStyle = Type.title2, end: @Composable () -> Unit = {}) =
    Row(modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp).heightIn(min = 32.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = style, maxLines = 2, overflow = TextOverflow.Ellipsis)
        end()
    }

/** A titled part of a page: songs in columns, the rest as covers, moods as pills. [stacked]: songs below each other instead. [together]: the songs belong together and play one after the other. [after]: how many things come in before these. */
@Composable fun ShelfView(shelf: Shelf, modifier: Modifier = Modifier, stacked: Boolean = false, together: Boolean = true, after: Int = 0) = Column(modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
    val isMoods = shelf.items.firstOrNull()?.kind == "mood"
    val isSongs = remember(shelf) { shelf.items.count { it.plays } * 2 > shelf.items.size }
    val hasMore = shelf.more != null || shelf.items.size > (if (stacked) 6 else 12) && !isMoods
    if (shelf.title.isNotEmpty()) ShelfTitle(shelf.title, Modifier.comes(after)) {
        if (hasMore) Text("See all", Modifier.tap { Go.to(shelf.more?.let { MusicRoute.Page(it) } ?: MusicRoute.ShelfOf(shelf.title, shelf.items)) }.padding(horizontal = 6.dp, vertical = 12.dp), style = Type.subheadline, color = Theme.second)
    }
    when {
        isMoods -> Moods(shelf.items, after)
        isSongs && stacked -> Column(Modifier.padding(start = 20.dp, end = 10.dp), Arrangement.spacedBy(2.dp)) {
            (if (shelf.title.isEmpty()) shelf.items else shelf.items.take(6)).forEachIndexed { n, tune -> TuneRow(tune, Modifier.comes(after + 1 + n), if (together) shelf.items else emptyList()) }
        }
        isSongs -> Columns(shelf.items, after)
        else -> Cards(shelf.items, after)
    }
}

/** Wide enough to read, and narrow enough that the next one looks in from the side. */
@Composable private fun columnWidth(): Dp = (LocalConfiguration.current.screenWidthDp * 0.78f).coerceIn(250f, 340f).dp

@Composable private fun Columns(tunes: List<Tune>, after: Int) {
    val list = rememberLazyListState()
    val columns = remember(tunes) { tunes.take(24).chunked(4) }
    val width = columnWidth()
    LazyRow(Modifier.fillMaxWidth(), list, PaddingValues(start = 20.dp, end = 20.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), flingBehavior = rememberGlide(list)) {
        itemsIndexed(columns, { n, column -> "$n ${column[0].id}" }, { _, _ -> "column" }) { place, column ->
            Column(Modifier.width(width), Arrangement.spacedBy(2.dp)) { column.forEachIndexed { n, tune -> TuneRow(tune, if (place < 2) Modifier.comes(after + 1 + n + place) else Modifier, tunes, swipes = false) } }
        }
    }
}

@Composable private fun Cards(tunes: List<Tune>, after: Int) {
    val list = rememberLazyListState()
    val shown = remember(tunes) { tunes.take(24).distinctBy { it.id } }
    LazyRow(Modifier.fillMaxWidth(), list, PaddingValues(start = 20.dp, end = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), flingBehavior = rememberGlide(list)) {
        itemsIndexed(shown, { _, tune -> tune.id }, { _, _ -> "card" }) { n, tune -> TuneCard(tune, (if (n < 4) Modifier.comes(after + 1 + n, 22.dp) else Modifier).recedes(list, n)) }
    }
}

@Composable private fun Moods(moods: List<Tune>, after: Int) {
    val columns = remember(moods) { moods.chunked(3) }
    LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        itemsIndexed(columns, { n, _ -> n }) { place, column ->
            Column(Modifier.width(IntrinsicSize.Max), Arrangement.spacedBy(10.dp)) {
                column.forEachIndexed { n, mood ->
                    Box((if (place < 3) Modifier.comes(after + 1 + n + place, 14.dp) else Modifier).fillMaxWidth().tap(scale = 0.96f) { Go.to(MusicRoute.Page(mood)) }.pane(14.dp).heightIn(min = 44.dp).padding(horizontal = 18.dp, vertical = 6.dp), Alignment.CenterStart) { Text(mood.title, style = name, maxLines = 1) }
                }
            }
        }
    }
}

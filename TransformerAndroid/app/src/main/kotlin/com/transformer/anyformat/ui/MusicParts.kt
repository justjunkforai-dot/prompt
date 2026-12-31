package com.transformer.anyformat.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowCircleDown
import androidx.compose.material.icons.rounded.Explicit
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.told
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Offline
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Shelf
import com.transformer.anyformat.music.Tune
import java.util.UUID

/** Where signing in begins. */
const val SIGN_IN = "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fwww.youtube.com%2F"

val Throwable.asProblem: Downloader.Problem get() = this as? Downloader.Problem ?: Downloader.Problem(told)

fun clockText(seconds: Double): String {
    if (!seconds.isFinite() || seconds < 0) return "0:00"
    val s = seconds.toInt()
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
/** Numbers that all have the same width. */
val TextStyle.even: TextStyle get() = copy(fontFeatureSettings = "tnum")

/** What stands below the title of a row. */
fun lineOf(tune: Tune, numbered: Boolean = false): String {
    if (tune.isLive) return tune.detail ?: "Live radio"
    if (!tune.plays) return listOfNotNull(tune.kind.replaceFirstChar(Char::uppercase), if (tune.kind == "artist") null else tune.detail ?: tune.artist).joinToString(" · ")
    val by = if (numbered) tune.artist ?: "" else tune.line
    return if (tune.kind == "video" && tune.detail != null) listOf(by, tune.detail).filter { it.isNotEmpty() }.joinToString(" · ") else by
}

/** A key for a cover that flies: the same when one comes back to the page. */
@Composable fun rememberSpot(): String = rememberSaveable { UUID.randomUUID().toString() }

/** A song in a list; [among] are the songs around it, which play after it. [numbered] shows its number instead of the cover. [swipes] is off in rows that scroll sideways. [more] are further things for its menu. */
@Composable fun TuneRow(tune: Tune, modifier: Modifier = Modifier, among: List<Tune> = emptyList(), numbered: Boolean = false, swipes: Boolean = true, more: (@Composable ColumnScope.(() -> Unit) -> Unit)? = null) {
    val isCurrent = tune.plays && Player.tune?.id == tune.id
    val isKept = tune.id in MusicStore.all.downloads
    val fades = tune.plays && !Offline.canPlay(tune)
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
/** As high as it's wide. */
fun Modifier.square(): Modifier = aspectRatio(1f)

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

/** Only what's on the screen when a page arrives comes up; the rest is just there. */
@Composable fun Modifier.comes(place: Int, rise: Dp = 30.dp): Modifier = if (place < 12) cascades(place, rise) else this

/** Wide enough to read, and narrow enough that the next one looks in from the side. */
@Composable private fun columnWidth(): Dp = (LocalConfiguration.current.screenWidthDp * 0.78f).coerceIn(250f, 340f).dp

@Composable private fun Columns(tunes: List<Tune>, after: Int) {
    val list = rememberLazyListState()
    val columns = remember(tunes) { tunes.take(24).chunked(4) }
    val width = columnWidth()
    LazyRow(Modifier.fillMaxWidth(), list, PaddingValues(start = 20.dp, end = 20.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), flingBehavior = rememberSnapFlingBehavior(list, SnapPosition.Start)) {
        itemsIndexed(columns, { n, column -> "$n ${column[0].id}" }, { _, _ -> "column" }) { place, column ->
            Column(Modifier.width(width), Arrangement.spacedBy(2.dp)) { column.forEachIndexed { n, tune -> TuneRow(tune, if (place < 2) Modifier.comes(after + 1 + n + place) else Modifier, tunes, swipes = false) } }
        }
    }
}

@Composable private fun Cards(tunes: List<Tune>, after: Int) {
    val list = rememberLazyListState()
    val shown = remember(tunes) { tunes.take(24).distinctBy { it.id } }
    LazyRow(Modifier.fillMaxWidth(), list, PaddingValues(start = 20.dp, end = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), flingBehavior = rememberSnapFlingBehavior(list, SnapPosition.Start)) {
        itemsIndexed(shown, { _, tune -> tune.id }, { _, _ -> "card" }) { n, tune -> TuneCard(tune, (if (n < 4) Modifier.comes(after + 1 + n, 22.dp) else Modifier).recedes(list, n)) }
    }
}

/** Steps back a little while it leaves through the side. Read while drawing, so scrolling composes nothing. */
fun Modifier.recedes(list: LazyListState, place: Int): Modifier = graphicsLayer {
    val info = list.layoutInfo
    val me = info.visibleItemsInfo.let { all -> all.getOrNull(place - (all.firstOrNull()?.index ?: 0)) } ?: return@graphicsLayer
    if (me.size == 0) return@graphicsLayer
    val gone = maxOf(info.viewportStartOffset - me.offset, me.offset + me.size - info.viewportEndOffset).coerceIn(0, me.size) / me.size.toFloat()
    val size = 1f - 0.07f * gone
    scaleX = size; scaleY = size
    alpha = 1f - 0.45f * gone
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

/** Play and shuffle, above every list. */
@Composable fun PlayButtons(tunes: List<Tune>, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
    SilverButton("Play", Modifier.weight(1f).testTag("play-all"), Icons.Rounded.PlayArrow, tunes.isNotEmpty()) { Feel.tap(); Player.play(tunes) }
    GlassButton("Shuffle", Modifier.weight(1f).testTag("shuffle-all"), Icons.Rounded.Shuffle, tunes.isNotEmpty()) { Feel.tap(); Player.play(tunes, shuffled = true) }
}

/** Shown while something is fetched, and when it doesn't come. [shape] is what it will look like; without one there's a wheel. */
@Composable fun Waiting(problem: Downloader.Problem?, shape: SkeletonKind? = null, modifier: Modifier = Modifier, retry: () -> Unit) {
    if (problem == null && shape != null) return Skeleton(shape, modifier)
    var isSigningIn by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().heightIn(min = 280.dp).padding(32.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        if (problem == null) return@Column CircularProgressIndicator(Modifier.size(34.dp), Color.White, 3.dp)
        Icon(Icons.Rounded.WifiOff, null, Modifier.size(38.dp), Color.White.copy(0.8f))
        Text(problem.message ?: "That didn't work.", style = Type.subheadline, color = Theme.second, textAlign = TextAlign.Center)
        GlassButton("Try again", onTap = retry)
        if (problem.browser) Text("Sign in to YouTube", Modifier.tap { isSigningIn = true }.padding(12.dp), style = Type.subheadline)
    }
    if (isSigningIn) SignIn { isSigningIn = false; retry() }
}
/** Over everything. */
@Composable fun SignIn(done: () -> Unit) = Dialog(done, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { BrowserScreen(SIGN_IN, done, { _, _, _ -> done() }) }

/** Something quiet in the middle of an empty page. */
@Composable fun EmptyText(text: String, modifier: Modifier = Modifier) = Text(text, modifier.fillMaxWidth().padding(40.dp), style = Type.body, color = Theme.second, textAlign = TextAlign.Center)

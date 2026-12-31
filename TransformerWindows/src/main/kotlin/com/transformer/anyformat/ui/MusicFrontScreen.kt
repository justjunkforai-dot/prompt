package com.transformer.anyformat.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.*
import com.transformer.anyformat.music.Shelf
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Home: what the app thinks one wants to hear right now, on a big screen. */
@Composable fun MusicFrontScreen() {
    val isOffline = Offline.isOn
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }
    var isPicking by rememberSaveable { mutableStateOf(false) }
    val isUp by remember { derivedStateOf { if (list.firstVisibleItemIndex > 0) 1f else (list.firstVisibleItemScrollOffset / 110f).coerceIn(0f, 1f) } }

    // The app may have been open since yesterday.
    var now by remember { mutableStateOf(LocalDate.now() to LocalTime.now().hour) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); now = LocalDate.now() to LocalTime.now().hour } }
    LaunchedEffect(isOffline, Frame.isFront, now.first) { if (!isOffline && Frame.isFront) { App.scope.launch { ForYou.refresh() }; MusicFront.load() } }
    LaunchedEffect(isOffline) { if (!isOffline) App.scope.launch { delay(3000); Transfer.resume() } }
    val occasion = occasion(now.first)
    val lastTime = rememberLastTime(occasion)
    val files = if (isOffline) rememberFiles().orEmpty() else emptyList()
    val saved = rememberDownloads()
    val hello = greeting(now.second)

    Page(hello, back = false, solid = { isUp }, end = {
        if (isOffline) Row(Modifier.tap(scale = 0.94f) { scope.launch { list.animateScrollToItem(0) } }.testTag("offline-pill").glass(19.dp).height(38.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
            Icon(if (Offline.isConnected) Icons.Rounded.AirplanemodeActive else Icons.Rounded.CloudOff, null, Modifier.size(16.dp), Color.White)
            Text("Offline", style = Type.footnote.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
        } else if (isRefreshing || ForYou.isWorking) Box(Modifier.size(38.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(18.dp), Color.White, 2.dp) }
        else GlassIcon(Icons.Rounded.Refresh, "Refresh") {
            isRefreshing = true
            scope.launch { try { val mixes = App.scope.launch { ForYou.refresh() }; MusicFront.load(again = true); mixes.join() } finally { isRefreshing = false } }
        }
    }) { pad ->
        LazyColumn(Modifier.fillMaxSize().testTag("front"), list, PaddingValues(top = pad.calculateTopPadding() - 8.dp, bottom = pad.calculateBottomPadding() + 30.dp)) {
            item("hello", "hello") {
                Row(Modifier.fillMaxWidth().padding(horizontal = side).padding(bottom = 20.dp), Arrangement.SpaceBetween, Alignment.Bottom) {
                    Text(hello, Modifier.comes(0).semantics { heading() }, style = Type.largeTitle.copy(fontSize = 38.sp, lineHeight = 44.sp, letterSpacing = (-0.9).sp), maxLines = 1)
                    Text(now.first.format(day), Modifier.comes(1).padding(bottom = 6.dp), style = Type.subheadline, color = Theme.second, maxLines = 1)
                }
            }
            if (isOffline) { offlineParts(saved, files); return@LazyColumn }
            val cards = ForYou.cards
            if (!ForYou.knowsSomething) item("welcome", "welcome") { Welcome(part().comes(1)) { isPicking = true } }
            else if (cards.any { !it.isReleases && it.tunes.size > 2 }) item("spotlight", "spotlight") { Spotlight(cards.filter { !it.isReleases && it.tunes.size > 2 }.take(5), part().comes(1)) }
            jumps()
            if (occasion != null && lastTime != null) item("replay", "replay") { ReplayCard(occasion, lastTime) }
            if (cards.isNotEmpty()) item("mixes", "mixes") { Mixes(cards) { isPicking = true } }
            else if (ForYou.isWorking) item("working", "working") {
                Row(part().padding(horizontal = side).fillMaxWidth().pane(20.dp).padding(28.dp), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), Color.White, 2.dp)
                    Text("Making your mixes…", style = Type.body, color = Theme.second)
                }
            } else ForYou.problem?.let { problem -> if (ForYou.knowsSomething) item("no mixes", "problem") {
                Column(part().padding(horizontal = side).fillMaxWidth().pane(20.dp).padding(20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                    Text("Your mixes couldn't be made. $problem", style = Type.footnote, color = Theme.second, textAlign = TextAlign.Center)
                    GlassButton("Try again") { App.scope.launch { ForYou.refresh() } }
                }
            } }
            if (ForYou.page.quick.isNotEmpty()) item("quick", "shelf") { ShelfView(Shelf("Quick picks", ForYou.page.quick), part(), after = 6) }
            itemsIndexed(ForYou.page.because, { _, mix -> "because " + mix.id }, { _, _ -> "shelf" }) { n, mix -> ShelfView(Shelf(mix.title, mix.tunes), part(), after = 8 + n) }
            if (MusicStore.all.recent.size > 2) item("again", "shelf") { ShelfView(Shelf("Play again", MusicStore.all.recent.take(24)), part(), after = 9) }
            val page = MusicFront.page
            if (page == null) item("waiting", "waiting") { Waiting(MusicFront.problem, SkeletonKind.shelves) { App.scope.launch { MusicFront.load(again = true) } } }
            else itemsIndexed(page.shelves, { n, shelf -> "front $n ${shelf.title}" }, { _, _ -> "shelf" }) { n, shelf ->
                if (shelf.items.size > 3 && shelf.items.all { it.kind == "mood" }) Column(part(), Arrangement.spacedBy(12.dp)) { ShelfTitle(shelf.title); Moods(shelf.items) }
                else ShelfView(shelf, part(), after = 9 + n)
            }
        }
    }
    if (isPicking) ArtistPicker { isPicking = false }
}
private val day = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)
internal fun greeting(hour: Int) = when (hour) { in 5..11 -> "Good morning"; in 12..17 -> "Good afternoon"; else -> "Good evening" }

/** Which of these lists the music comes from. Two of them can hold the same songs: then it's the one with the same order. */
@Composable internal fun soundingList(lists: List<MusicStore.Playlist>): String? {
    val all = lists.filter { sounds(it.tunes) }
    if (all.size < 2) return all.firstOrNull()?.id
    val queue = Player.queue
    return remember(all, queue) {
        val order = queue.filter { !it.automatic }.map { it.tune.id }
        (all.firstOrNull { list -> val ids = list.tunes.map { it.id }; order.filter { it in ids } == ids.filter { it in order } } ?: all.first()).id
    }
}

/** Whether what plays comes from this list, and not only from another one with some of the same songs. */
@Composable internal fun sounds(tunes: List<Tune>): Boolean {
    if (!Player.isPlaying || tunes.isEmpty()) return false
    val queue = Player.queue
    val isIt = remember(tunes, queue) {
        val ids = tunes.mapTo(HashSet()) { it.id }; val chosen = queue.filter { !it.automatic }
        val both = chosen.count { it.tune.id in ids }
        both >= chosen.size * 0.8 && both >= ids.size * 0.6
    }
    return isIt && Player.tune?.id.let { id -> tunes.any { it.id == id } }
}

// MARK: Spotlight

/** The first thing one sees: a mix in its own light, as wide as the page. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable private fun Spotlight(mixes: List<Mix>, modifier: Modifier) {
    var at by rememberSaveable { mutableIntStateOf(0) }
    val place = at.coerceIn(mixes.indices)
    var ahead by remember { mutableStateOf(true) }
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    // It turns the page by itself, but never while somebody is looking at it closely.
    LaunchedEffect(place, hovered, Frame.isFront, mixes.size) { if (!hovered && Frame.isFront && mixes.size > 1) { delay(9000); ahead = true; at = (place + 1) % mixes.size } }
    fun go(way: Int) { ahead = way > 0; at = (place + way + mixes.size) % mixes.size }
    var mouse by remember { mutableStateOf(Offset(0.5f, 0.5f)) }
    val x by animateFloatAsState(if (hovered) mouse.x - 0.5f else 0f, Springs.of(0.7f, 1f, 0.0005f), label = "x")
    val y by animateFloatAsState(if (hovered) mouse.y - 0.5f else 0f, Springs.of(0.7f, 1f, 0.0005f), label = "y")
    val room = LocalRoom.current
    val high = if (room > 1100.dp) 322.dp else if (room > 760.dp) 292.dp else 256.dp
    val shape = RoundedCornerShape(26.dp)
    val mix = mixes[place]
    val light = remember(mix) { picturesOf(mix).firstOrNull() ?: mix.tunes.first() }
    Box(modifier.padding(horizontal = side).fillMaxWidth().height(high).clip(shape).hoverable(source)
        .onPointerEvent(PointerEventType.Move) { e -> e.changes.firstOrNull()?.position?.let { mouse = Offset(it.x / size.width, it.y / size.height) } }.testTag("spotlight")) {
        Spacer(Modifier.fillMaxSize().background(Theme.charcoal))
        LivingCover(light, Modifier.fillMaxSize(), 1f, sounds(mix.tunes), Frame.isFront && !CardState.covers)
        Spacer(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(0.46f), 0.62f to Color.Black.copy(0.10f), 1f to Color.Transparent)))
        AnimatedContent(place, Modifier.fillMaxSize(), transitionSpec = {
            val way = if (ahead) 1 else -1
            (fadeIn(tween(360, 90)) + slideInHorizontally(Springs.of(0.62f, 0.92f)) { way * it / 9 }) togetherWith (fadeOut(tween(180)) + slideOutHorizontally(tween(220)) { -way * it / 14 })
        }, label = "spotlight") { n ->
            val one = mixes.getOrNull(n) ?: return@AnimatedContent
            Row(Modifier.fillMaxSize().padding(start = 38.dp, end = if (room > 760.dp) 60.dp else 24.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).widthIn(max = 560.dp), Arrangement.spacedBy(9.dp)) {
                    Text(kindOf(one), style = Type.footnote.copy(fontWeight = FontWeight.SemiBold), color = Color.White.copy(0.74f))
                    Text(one.title, style = Type.largeTitle.copy(fontSize = if (room > 1100.dp) 50.sp else 40.sp, lineHeight = if (room > 1100.dp) 55.sp else 45.sp, letterSpacing = (-1.4).sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(one.detail, style = Type.body, color = Color.White.copy(0.78f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        val on = sounds(one.tunes)
                        BigButton(if (on) "Pause" else "Play", if (on) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, true) { if (on) Player.pause() else Player.play(one.tunes) }
                        BigButton("Shuffle", Icons.Rounded.Shuffle, false) { Player.play(one.tunes, shuffled = true) }
                        BigButton("Open", null, false) { Go.to(if (one.id == "fresh") MusicRoute.MixOf("fresh") else MusicRoute.MixOf(one.id)) }
                    }
                }
                if (room > 700.dp) Fan(one, high - 74.dp, { x }, { y })
            }
        }
        if (mixes.size > 1) {
            Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                for (n in mixes.indices) {
                    val wide by animateDpAsState(if (n == place) 26.dp else 7.dp, Motion.snappy(), label = "dot")
                    Box(Modifier.tap(scale = 0.9f) { ahead = n > place; at = n }.padding(vertical = 5.dp).size(wide, 7.dp).background(Color.White.copy(if (n == place) 0.95f else 0.34f), CircleShape).semantics { contentDescription = mixes[n].title })
                }
            }
            val shows by animateFloatAsState(if (hovered) 1f else 0f, tween(160), label = "arrows")
            if (shows > 0.01f) {
                Step(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Earlier", Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 54.dp).graphicsLayer { alpha = shows }) { go(-1) }
                Step(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next", Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 14.dp).graphicsLayer { alpha = shows }) { go(1) }
            }
        }
        Spacer(Modifier.fillMaxSize().border(0.8.dp, Theme.edge, shape))
    }
}
private fun kindOf(mix: Mix) = when {
    mix.id == "fresh" -> "Just out"
    mix.id == "weekly" -> "New every Monday"
    mix.id == "repeat" -> "Again and again"
    mix.id == "rediscover" -> "Long time no hear"
    mix.id.startsWith("daily") -> "Made for you today"
    else -> "Made for you"
}
@Composable private fun Step(icon: ImageVector, label: String, modifier: Modifier, onTap: () -> Unit) = Box(modifier.size(34.dp).tap(scale = 0.88f, onTap = onTap).background(Color.Black.copy(0.28f), CircleShape).semantics { contentDescription = label }, Alignment.Center) { Icon(icon, null, Modifier.size(21.dp), Color.White) }

/** [isLoud] is the silver one: there's only one of it in a place. */
@Composable internal fun BigButton(text: String, icon: ImageVector?, isLoud: Boolean, modifier: Modifier = Modifier, onTap: () -> Unit) =
    Row(modifier.tap(scale = 0.95f, onTap = onTap).then(if (isLoud) Modifier.background(Theme.silver, CircleShape) else Modifier.background(Color.White.copy(0.15f), CircleShape).border(0.7.dp, Color.White.copy(0.16f), CircleShape)).height(44.dp).padding(start = if (icon != null) 16.dp else 20.dp, end = 20.dp).testTag("button-$text"), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
        val ink = if (isLoud) Color.Black else Color.White
        icon?.let { Icon(it, null, Modifier.size(20.dp), ink) }
        Text(text, style = Type.subheadline.copy(fontWeight = FontWeight.SemiBold), color = ink, maxLines = 1)
    }

/** Covers held like cards in a hand. They move a little apart and against the mouse, as things do that lie behind each other. */
@Composable private fun Fan(mix: Mix, side: Dp, x: () -> Float, y: () -> Float) {
    val covers = remember(mix) { picturesOf(mix) }
    Box(Modifier.width(side * 1.42f).fillMaxHeight(), Alignment.Center) {
        for (n in covers.indices.reversed()) {
            val small = 1f - n * 0.13f
            CoverView(covers[n], Modifier.size(side * 0.9f).graphicsLayer {
                val deep = 1f - n * 0.42f
                translationX = (-side.toPx() * 0.14f + n * side.toPx() * 0.26f) + x() * 34.dp.toPx() * deep
                translationY = y() * 22.dp.toPx() * deep
                rotationZ = -4f + n * 7f + x() * 5f * deep
                rotationY = x() * 16f; rotationX = -y() * 12f; cameraDistance = 14f
                scaleX = small; scaleY = small
                shadowElevation = (30 - n * 6).dp.toPx(); shape = RoundedCornerShape(16.dp); clip = false
            }, 16.dp)
        }
    }
}

// MARK: Jump back in

/** Places one often goes to: a small wide tile each, that plays right away. */
private class Jump(val key: String, val name: String, val tunes: List<Tune>, val cover: Tune? = null, val picture: String? = null, val icon: ImageVector? = null, val route: MusicRoute)

private fun jumpsOf(all: MusicStore.Contents): List<Jump> = buildList {
    if (all.liked.isNotEmpty()) add(Jump("liked", "Liked songs", all.liked, icon = Icons.Rounded.Favorite, route = MusicRoute.Liked))
    Fresh.mix?.let { if (it.tunes.isNotEmpty()) add(Jump("fresh", it.title, it.tunes, icon = Icons.Rounded.Bolt, route = MusicRoute.MixOf("fresh"))) }
    for (list in all.playlists.filter { it.tunes.isNotEmpty() }.take(4)) add(Jump("list " + list.id, list.name, list.tunes, picture = list.picture, route = MusicRoute.Playlist(list.id)))
    for (album in all.recent.mapNotNull { it.albumPage?.let { page -> if (page.art == null) page.copy(art = it.art) else page } }.distinctBy { it.id }.take(6)) add(Jump("page " + album.id, album.title, emptyList(), album, route = MusicRoute.Page(album)))
    for (one in all.saved.filter { !it.plays }.take(4)) add(Jump("page " + one.id, one.title, emptyList(), one, route = MusicRoute.Page(one)))
}.distinctBy { it.key }

private fun LazyListScope.jumps() {
    val all = MusicStore.all
    item("jumps", "jumps") {
        val jumps = remember(all.liked, all.playlists, all.recent, all.saved, Fresh.mix) { jumpsOf(all) }
        val count = ((LocalRoom.current - 56.dp) / 262.dp).toInt().coerceIn(2, 5)
        if (jumps.size < 2) return@item
        val shown = jumps.take(count * 2).let { if (it.size > count && it.size % count != 0) it.take(it.size / count * count) else it }
        Column(part().padding(horizontal = side), Arrangement.spacedBy(10.dp)) {
            shown.chunked(count).forEachIndexed { row, line -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                line.forEachIndexed { n, jump -> JumpTile(jump, Modifier.weight(1f).comes(2 + row + n, 14.dp)) }
                repeat(count - line.size) { Spacer(Modifier.weight(1f)) }
            } }
        }
    }
}
@Composable private fun JumpTile(jump: Jump, modifier: Modifier) {
    val source = remember { MutableInteractionSource() }
    val held = remember { Held() }
    val hovered = source.collectIsHoveredAsState().value || held.isOpen
    val light by animateFloatAsState(if (hovered) 1f else 0f, tween(if (hovered) 90 else 220), label = "tile")
    val on = if (jump.cover != null) false else sounds(jump.tunes)
    val spot = rememberSpot()
    Box(modifier.hoverable(source)) {
        Row(Modifier.fillMaxWidth().height(60.dp).rightClick(held).tapOrHold(held, 0.98f) { Go.to(jump.route, spot) }.testTag("jump-" + jump.name).clip(RoundedCornerShape(13.dp)).drawBehind { drawRect(Color.White, alpha = 0.07f + 0.06f * light) }.border(0.7.dp, Theme.edge, RoundedCornerShape(13.dp)), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(60.dp)) {
                if (jump.icon != null) Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color.White.copy(0.30f), Color.White.copy(0.08f)))), Alignment.Center) { Icon(jump.icon, null, Modifier.size(24.dp), Color.White) }
                else if (jump.cover != null) CoverView(jump.cover, Modifier.fillMaxSize().zooms(spot, 0.dp), 0.dp)
                else PlaylistCover(jump.tunes, Modifier.fillMaxSize().zooms(spot, 0.dp), 0.dp, jump.picture)
            }
            Text(jump.name, Modifier.weight(1f).padding(horizontal = 13.dp), style = Type.subheadline.copy(fontWeight = FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Box(Modifier.padding(end = 10.dp).size(38.dp), Alignment.Center) {
                if (on && !hovered) PlayingBars(Modifier.size(18.dp))
                else PlayDot(hovered, on, jump.cover != null && Quick.busy == jump.cover.id, "Play ${jump.name}", size = 38.dp) { if (on) Player.pause() else if (jump.cover != null) Quick.play(jump.cover) else Player.play(jump.tunes) }
            }
        }
        HeldMenu(held) { close ->
            if (jump.cover != null) return@HeldMenu TuneMenuItems(jump.cover, close)
            MenuItem("Play", Icons.Rounded.PlayArrow) { close(); Player.play(jump.tunes) }
            MenuItem("Shuffle", Icons.Rounded.Shuffle) { close(); Player.play(jump.tunes, shuffled = true) }
            MenuItem("Play next", Icons.AutoMirrored.Rounded.PlaylistPlay) { close(); Put.next(jump.tunes) }
            MenuItem("Add to queue", Icons.AutoMirrored.Rounded.QueueMusic) { close(); Put.last(jump.tunes) }
        }
    }
}

// MARK: Mixes

@Composable private fun androidx.compose.foundation.lazy.LazyItemScope.Mixes(cards: List<Mix>, pick: () -> Unit) = Shelf("Made for you", part(), 4, end = {
    More("More about your mixes") { close ->
        MenuItem("Make new mixes", Icons.Rounded.Refresh) { close(); App.scope.launch { ForYou.refresh(again = true) } }
        MenuItem("Your taste", Icons.Rounded.BarChart) { close(); Go.to(MusicRoute.Taste) }
        MenuItem("Choose artists you like", Icons.Rounded.Groups) { close(); pick() }
    }
}) { list -> SideRow(list) { itemsIndexed(cards, { _, mix -> mix.id }, { _, _ -> "mix" }) { n, mix -> MixTile(mix, if (n < 6) Modifier.comes(5 + n, 22.dp) else Modifier) } } }

@Composable internal fun MixTile(mix: Mix, modifier: Modifier = Modifier) {
    val spot = rememberSpot()
    val held = remember { Held() }
    val source = remember { MutableInteractionSource() }
    val hovered = source.collectIsHoveredAsState().value || held.isOpen
    val lift by animateFloatAsState(if (hovered) 1f else 0f, Motion.snappy(), label = "lift")
    val on = sounds(mix.tunes)
    Box(modifier.width(210.dp).hoverable(source)) {
        Column(Modifier.rightClick(held).tapOrHold(held, 0.975f) { Go.to(MusicRoute.MixOf(mix.id), spot) }.testTag("mix-" + mix.id).semantics { contentDescription = "${mix.title}. ${mix.detail}" }, Arrangement.spacedBy(9.dp)) {
            Box(Modifier.size(210.dp).graphicsLayer { translationY = -3.dp.toPx() * lift; shadowElevation = 22.dp.toPx() * lift; shape = RoundedCornerShape(16.dp) }) {
                MixCover(mix, Modifier.fillMaxSize().zooms(spot, 16.dp), 16.dp)
                if (!mix.isReleases) PlayDot(hovered, on, false, "Play ${mix.title}", Modifier.align(Alignment.TopEnd).padding(11.dp)) { if (on) Player.pause() else Player.play(mix.tunes) }
            }
            Text(mix.detail, style = Type.caption, color = Theme.second, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (!mix.isReleases) HeldMenu(held) { close ->
            MenuItem("Play", Icons.Rounded.PlayArrow) { close(); Player.play(mix.tunes) }
            MenuItem("Shuffle", Icons.Rounded.Shuffle) { close(); Player.play(mix.tunes, shuffled = true) }
            MenuItem("Play next", Icons.AutoMirrored.Rounded.PlaylistPlay) { close(); Put.next(mix.tunes) }
            MenuItem("Add to queue", Icons.AutoMirrored.Rounded.QueueMusic) { close(); Put.last(mix.tunes) }
            MenuLine()
            MenuItem("Save as playlist", Icons.Rounded.Add) { close(); MusicStore.makePlaylist(mix.title, mix.tunes); Player.say("Saved to your playlists") }
        }
    }
}

/** The first time: nobody knows yet what one likes. */
@Composable private fun Welcome(modifier: Modifier, pick: () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Row(modifier.padding(horizontal = side).fillMaxWidth().clip(shape).background(Brush.linearGradient(listOf(Color(0xFF34373E), Color(0xFF17181B)))).border(0.8.dp, Theme.edge, shape).padding(38.dp), Arrangement.spacedBy(28.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f).widthIn(max = 620.dp), Arrangement.spacedBy(12.dp)) {
            Text("Make it yours", style = Type.largeTitle.copy(fontSize = 44.sp, lineHeight = 50.sp, letterSpacing = (-1.2).sp))
            Text("Choose a few artists you like. Transformer makes mixes from them and gets better with every song you finish, skip or like. What it learns stays on this PC.", style = Type.body, color = Color.White.copy(0.74f))
            Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(10.dp)) {
                BigButton("Choose artists", Icons.Rounded.AutoAwesome, true, Modifier.testTag("choose-artists"), pick)
                BigButton("Bring my playlists", Icons.Rounded.MoveToInbox, false) { Go.to(MusicRoute.Transfer) }
            }
        }
        if (LocalRoom.current > 760.dp) Mark(Modifier.size(132.dp).graphicsLayer { rotationZ = -8f; shadowElevation = 40.dp.toPx(); this.shape = RoundedCornerShape(36.dp) })
    }
}

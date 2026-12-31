@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.transformer.anyformat.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.music.*
import com.transformer.anyformat.pc.Desk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** One field for everything: a song, an artist, a playlist, a page of the app, or something the app should do. */
object Palette {
    var isOpen by mutableStateOf(false); private set
    fun toggle() { isOpen = !isOpen }
    fun close() { isOpen = false }
    /** Where the mouse was when something was typed. */
    private var mouse: java.awt.Point? = null
    private val now get() = runCatching { java.awt.MouseInfo.getPointerInfo()?.location }.getOrNull()
    internal fun lies() { mouse = now }
    internal val isMoved get() = now != mouse
}

/** One line of it. */
private class Offer(val key: String, val group: String, val title: String, val about: String, val icon: ImageVector? = null, val tune: Tune? = null, val list: MusicStore.Playlist? = null, val keys: String? = null, val act: () -> Unit)

private fun page(route: MusicRoute?) { Player.isOpen = false; Library.tool = null; Zoom.source = null; Library.tab = Library.Tab.music; Library.music = listOfNotNull(route) }

private fun doings(): List<Offer> = buildList {
    fun one(title: String, icon: ImageVector, keys: String? = null, about: String = "", act: () -> Unit) = add(Offer("do $title", "Do", title, about, icon, keys = keys, act = act))
    val tune = Player.tune
    if (tune != null) {
        one(if (Player.isPlaying) "Pause" else "Play", if (Player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Space") { Player.toggle() }
        one("Next song", Icons.Rounded.SkipNext, "Ctrl →") { Player.next() }
        one("Previous song", Icons.Rounded.SkipPrevious, "Ctrl ←") { Player.previous() }
        one(if (MusicStore.likes(tune)) "Remove from liked" else "Like this song", Icons.Rounded.Favorite, "L", tune.title) { MusicStore.toggleLike(tune) }
        one("Lyrics", Icons.Rounded.Lyrics, "Y") { SidePanel.turn(SidePanel.Kind.lyrics) }
        one("Big player", Icons.Rounded.OpenInFull, "F") { Player.isOpen = true }
        one("Equalizer", Icons.Rounded.GraphicEq) { CardState.equalizer = true }
        one("Add this song to a playlist", Icons.AutoMirrored.Rounded.PlaylistAdd) { Library.filing = listOf(tune) }
    }
    one("Shuffle my liked songs", Icons.Rounded.Shuffle) { Doors.open(Doors.Way.Liked) }
    one("Play my mix", Icons.Rounded.AutoAwesome) { Doors.open(Doors.Way.Mix) }
    one(if (Player.isShuffled) "Turn shuffle off" else "Shuffle", Icons.Rounded.Shuffle, "S") { Player.toggleShuffle() }
    one("Queue", Icons.AutoMirrored.Rounded.QueueMusic, "Q") { SidePanel.turn(SidePanel.Kind.queue) }
    one("Mini player", Icons.Rounded.PictureInPictureAlt, "Ctrl M") { MiniWindow.isOpen = true }
    one(if (Desk.isFull) "Leave the whole screen" else "Whole screen", Icons.Rounded.Fullscreen, "F11") { Desk.isFull = !Desk.isFull }
    one("Bring playlists from Spotify and Apple Music", Icons.Rounded.MoveToInbox) { page(MusicRoute.Transfer) }
    one("Get a video, song or picture from a link", Icons.Rounded.Link, "Ctrl V") { Player.isOpen = false; Doors.open(Doors.Way.Paste) }
    one("Add files to unzip or convert", Icons.Rounded.UploadFile, "Ctrl O") { Player.isOpen = false; Library.tab = Library.Tab.files; Pick.files { Library.add(it, thenOpen = true) } }
    one(if (Offline.isChosen) "Turn offline mode off" else "Offline mode", Icons.Rounded.AirplanemodeActive) { Offline.isChosen = !Offline.isChosen }
    one("Home", Icons.Rounded.Home) { page(null) }
    one("Liked songs", Icons.Rounded.Favorite) { page(MusicRoute.Liked) }
    one("Downloads", Icons.Rounded.ArrowCircleDown) { page(MusicRoute.Downloads) }
    one("Recently played", Icons.Rounded.History) { page(MusicRoute.Recent) }
    one("Most played", Icons.Rounded.BarChart) { page(MusicRoute.Most) }
    one("Your taste", Icons.Rounded.Insights) { page(MusicRoute.Taste) }
    one("Replay", Icons.Rounded.AutoAwesome) { page(MusicRoute.Replay(Replay.Period.month, 0)) }
    one("Files", Icons.Rounded.Folder, "Ctrl 2") { Player.isOpen = false; Library.tab = Library.Tab.files }
    one("Settings", Icons.Rounded.Settings, "Ctrl ,") { Settings.isOpen = true }
    one("All keys", Icons.Rounded.Keyboard, "F1") { Keys.showsAll = true }
}

/** How well [text] answers to what was typed: 0 is best, null not at all. Every word has to begin a word in it. */
internal fun fits(text: String, typed: List<String>): Int? {
    if (typed.isEmpty()) return 3
    val low = text.lowercase()
    val words = low.split(' ', '-', '(', '.', '’', '\'', ',').filter { it.isNotEmpty() }
    if (!typed.all { t -> words.any { it.startsWith(t) } }) return null
    return if (low.startsWith(typed.joinToString(" "))) 0 else if (words.first().startsWith(typed[0])) 1 else 2
}

private fun offers(text: String, online: MusicPage?): List<Offer> {
    val typed = text.lowercase().split(' ').filter { it.isNotEmpty() }
    val all = MusicStore.all
    val doings = doings()
    if (typed.isEmpty()) {
        val recent = all.recent.distinctBy { it.id }.take(4).map { song(it, "Played last") }
        return recent + doings.take(9)
    }
    val lists = all.playlists.mapNotNull { p -> fits(p.name, typed)?.let { it to p } }.sortedBy { it.first }.take(4).map { (_, p) -> Offer("list ${p.id}", "Your playlists", p.name, songCount(p.tunes.size), list = p) { page(MusicRoute.Playlist(p.id)) } }
    val mine = (all.liked + all.recent + all.playlists.flatMap { it.tunes } + Offline.songs + LocalMusic.known.values).distinctBy { it.id }.mapNotNull { t -> fits(t.title + " " + t.artist.orEmpty(), typed)?.let { it to t } }.sortedBy { it.first }.take(5).map { song(it.second, "Yours") }
    val saved = all.saved.mapNotNull { t -> fits(t.title + " " + t.artist.orEmpty(), typed)?.let { it to t } }.sortedBy { it.first }.take(3).map { song(it.second, "Yours") }
    val known = (mine + saved).mapTo(HashSet()) { it.tune!!.id }
    val found = online?.shelves.orEmpty().flatMap { it.items }.distinctBy { it.id }.filter { it.id !in known }.take(7).map { song(it, "Everywhere") }
    val does = doings.mapNotNull { d -> fits(d.title, typed)?.let { it to d } }.sortedBy { it.first }.take(5).map { it.second }
    val isLink = text.trim().startsWith("http", true)
    val more = if (isLink) listOf(
        Offer("get", "Link", "Download what's behind this link", text.trim(), Icons.Rounded.Download) { Doors.open(Doors.Way.Download(text.trim())) },
        Offer("listen", "Link", "Play it", text.trim(), Icons.Rounded.PlayArrow) { Doors.open(Doors.Way.Listen(text.trim())) },
    ) else listOf(Offer("search", "Everywhere", "Search for “${text.trim()}”", "Songs, artists, albums, videos and radio", Icons.Rounded.Search) { Searches.open(text.trim()) })
    // Something that's called exactly like that comes before songs.
    val exact = does.filter { it.title.lowercase().startsWith(text.trim().lowercase()) && typed.sumOf { t -> t.length } > 2 }
    return if (isLink) more else exact + lists + mine + saved + found + more + (does - exact.toSet())
}
private fun song(tune: Tune, group: String) = Offer("tune ${tune.id}", group, tune.title, tune.line, tune = tune) { Player.isOpen = Player.isOpen && tune.plays; if (!tune.plays) { Library.tab = Library.Tab.music; Library.tool = null }; Go.tap(tune) }

/** The search page with something already asked. */
object Searches {
    var wanted by mutableStateOf<String?>(null)
    fun open(text: String) { wanted = text; page(MusicRoute.Search) }
}

@Composable internal fun PaletteLayer() {
    val part by animateFloatAsState(if (Palette.isOpen) 1f else 0f, if (Palette.isOpen) Springs.of(0.28f, 0.86f) else Springs.of(0.2f, 1f), label = "palette")
    if (part <= 0.003f && !Palette.isOpen) return
    var typed by remember { mutableStateOf(TextFieldValue()) }
    var online by remember { mutableStateOf<MusicPage?>(null) }
    var isLooking by remember { mutableStateOf(false) }
    var at by remember { mutableIntStateOf(0) }
    val list = rememberLazyListState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Palette.isOpen) { if (Palette.isOpen) { typed = typed.copy(selection = TextRange(0, typed.text.length)); at = 0; focus.requestFocus() } }
    val text = typed.text
    LaunchedEffect(text) {
        at = 0
        Palette.lies()
        val clean = text.trim()
        if (clean.length < 2 || clean.startsWith("http", true) || Offline.isOn) { online = null; isLooking = false; return@LaunchedEffect }
        isLooking = true
        delay(260)
        try { online = Music.search(clean, "all") } catch (e: CancellationException) { throw e } catch (_: Throwable) { online = null }
        isLooking = false
    }
    val all = remember(text, online, MusicStore.all, Player.tune?.id, Player.isPlaying) { offers(text, online) }
    LaunchedEffect(at) { val seen = list.layoutInfo.visibleItemsInfo; if (seen.isNotEmpty() && (seen.none { it.index == at } || seen.last().index == at || seen.first().index == at)) list.animateScrollToItem((at - 3).coerceAtLeast(0)) }
    fun take(offer: Offer) { Palette.close(); offer.act() }
    DisposableEffect(Unit) { Sheets.menus++; onDispose { Sheets.menus-- } }
    val nothing = remember { MutableInteractionSource() }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = part.coerceIn(0f, 1f) }.background(Color.Black.copy(0.42f)).clickable(nothing, null) { Palette.close() }, Alignment.TopCenter) {
        val shape = RoundedCornerShape(22.dp)
        Column(Modifier.padding(top = 92.dp, start = 20.dp, end = 20.dp).widthIn(max = 640.dp).fillMaxWidth().graphicsLayer { val s = 0.96f + 0.04f * part; scaleX = s; scaleY = s; translationY = (1 - part) * -14.dp.toPx() }
            .dropShadow(shape, Shadow(60.dp, Color.Black, offset = DpOffset(0.dp, 24.dp), alpha = 0.6f)).background(Color(0xF517181C), shape).border(0.7.dp, Theme.edge, shape).clickable(nothing, null) {}
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                Palette.lies()
                when (e.key) {
                    Key.Escape -> { if (text.isEmpty()) Palette.close() else typed = TextFieldValue(); true }
                    Key.DirectionDown, Key.Tab -> { if (all.isNotEmpty()) at = (at + 1) % all.size; true }
                    Key.DirectionUp -> { if (all.isNotEmpty()) at = (at + all.size - 1) % all.size; true }
                    Key.Enter, Key.NumPadEnter -> { all.getOrNull(at)?.let(::take); true }
                    else -> false
                }
            }.testTag("palette")) {
            Row(Modifier.fillMaxWidth().height(62.dp).padding(horizontal = 20.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, Modifier.size(24.dp), Theme.second)
                Box(Modifier.weight(1f), Alignment.CenterStart) {
                    if (text.isEmpty()) Text("Play something, go somewhere, do anything", style = Type.title3.copy(fontWeight = FontWeight.Normal), color = Theme.third, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    BasicTextField(typed, { typed = it }, Modifier.fillMaxWidth().focusRequester(focus).testTag("palette-field").semantics { contentDescription = "Find anything" }, textStyle = Type.title3.copy(color = Color.White, fontWeight = FontWeight.Normal), singleLine = true, cursorBrush = SolidColor(Color.White))
                }
                if (isLooking) CircularProgressIndicator(Modifier.size(18.dp), Theme.second, 2.dp) else KeyCap("Esc")
            }
            Spacer(Modifier.fillMaxWidth().height(0.7.dp).background(Color.White.copy(0.09f)))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp), list, PaddingValues(8.dp)) {
                itemsIndexed(all, { _, offer -> offer.key }) { n, offer ->
                    Column(Modifier.fillMaxWidth()) {
                        if (n == 0 || all[n - 1].group != offer.group) Text(offer.group, Modifier.padding(start = 12.dp, top = if (n == 0) 4.dp else 12.dp, bottom = 5.dp), style = Type.caption.copy(fontWeight = FontWeight.SemiBold), color = Theme.third)
                        OfferLine(offer, n == at, { at = n }) { take(offer) }
                    }
                }
            }
        }
    }
}
@Composable private fun OfferLine(offer: Offer, isOn: Boolean, point: () -> Unit, take: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    // The mouse and the arrows move the same light. A mouse that only lies there, while lines come and go under it, wants nothing.
    LaunchedEffect(hovered) { if (hovered && Palette.isMoved) point() }
    Row(Modifier.fillMaxWidth().hoverable(source).onPointerEvent(PointerEventType.Move) { if (Palette.isMoved) point() }.background(if (isOn) Color.White.copy(0.11f) else Color.Transparent, RoundedCornerShape(12.dp)).clickable(source, null, onClick = take).semantics { selected = isOn }.testTag("offer-" + offer.title).heightIn(min = 50.dp).padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Box(Modifier.size(38.dp), Alignment.Center) {
            if (offer.tune != null) CoverView(offer.tune, Modifier.fillMaxSize(), 7.dp)
            else if (offer.list != null) PlaylistCover(offer.list.tunes, Modifier.fillMaxSize(), 7.dp, offer.list.picture)
            else offer.icon?.let { Icon(it, null, Modifier.size(21.dp), Color.White.copy(0.86f)) }
        }
        Column(Modifier.weight(1f)) {
            Text(offer.title, style = Type.subheadline.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (offer.about.isNotEmpty()) Text(offer.about, style = Type.caption, color = Theme.second, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (isOn) KeyCap("Enter") else offer.keys?.let { KeyCap(it) }
    }
}

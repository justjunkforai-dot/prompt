package com.transformer.anyformat.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Path
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.*

/** The glass at the left with everything one owns. */
object SideBar {
    private var chosen by mutableStateOf(Prefs.bool("side-slim"))
    /** A narrow window has no room for the names. */
    var isTight by mutableStateOf(false)
    val isSlim get() = chosen || isTight
    fun toggle() { chosen = !chosen; Prefs.set("side-slim", chosen) }
    val WIDE = 236.dp; val SLIM = 66.dp; val EDGE = 10.dp
}

/** How high a line is. A laptop's window is low, and the playlists shouldn't have to hide. */
private val LocalLine = staticCompositionLocalOf { 38.dp }

private fun open(route: MusicRoute?) { Player.isOpen = false; Library.tool = null; Zoom.source = null; Library.tab = Library.Tab.music; Library.music = listOfNotNull(route) }
private fun isHere(route: MusicRoute?) = Library.tab == Library.Tab.music && (if (route == null) Library.music.isEmpty() else Library.music.firstOrNull() == route)

@Composable internal fun Sidebar(modifier: Modifier = Modifier) {
    val isSlim = SideBar.isSlim
    val width by animateDpAsState(if (isSlim) SideBar.SLIM else SideBar.WIDE, Motion.card(), label = "side")
    val shape = RoundedCornerShape(20.dp)
    var isNaming by remember { mutableStateOf(false) }
    val all = MusicStore.all
    val isLow = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 800.dp
    val list = rememberLazyListState()
    CompositionLocalProvider(LocalLine provides if (isLow) 32.dp else 38.dp) { Column(modifier.width(width).fillMaxHeight().dropShadow(shape, Shadow(30.dp, Color.Black, offset = DpOffset(0.dp, 10.dp), alpha = 0.35f)).glass(20.dp).keepsClicks().testTag("side")) {
        Head(isSlim)
        LazyColumn(Modifier.weight(1f).fillMaxWidth().fadesOut(list), list, contentPadding = PaddingValues(start = 9.dp, end = 9.dp, bottom = 10.dp)) {
            item { Line("Home", Icons.Rounded.Home, isHere(null), isSlim) { open(null) } }
            item { Line("Search", Icons.Rounded.Search, isHere(MusicRoute.Search), isSlim, tag = "side-search") { open(MusicRoute.Search) } }
            if (Fresh.mix != null) item { Line("Just out", Icons.Rounded.Bolt, isHere(MusicRoute.MixOf("fresh")), isSlim) { open(MusicRoute.MixOf("fresh")) } }
            item { Heading("Library", isSlim) }
            item { Line("Liked songs", Icons.Rounded.Favorite, isHere(MusicRoute.Liked), isSlim, all.liked.size, takes = "Like it") { open(MusicRoute.Liked) } }
            item { Line("Downloads", Icons.Rounded.ArrowCircleDown, isHere(MusicRoute.Downloads), isSlim, all.downloads.size) { open(MusicRoute.Downloads) } }
            item { Line("Saved", Icons.Rounded.Bookmark, isHere(MusicRoute.Saved), isSlim, all.saved.size) { open(MusicRoute.Saved) } }
            item { Line("Recently played", Icons.Rounded.History, isHere(MusicRoute.Recent), isSlim) { open(MusicRoute.Recent) } }
            item { Line("Most played", Icons.Rounded.BarChart, isHere(MusicRoute.Most), isSlim) { open(MusicRoute.Most) } }
            item { Line("On this PC", Icons.Rounded.Computer, isHere(MusicRoute.Files), isSlim) { open(MusicRoute.Files) } }
            item { Line("Replay", Icons.Rounded.AutoAwesome, Library.tab == Library.Tab.music && Library.music.firstOrNull() is MusicRoute.Replay, isSlim) { open(MusicRoute.Replay(Replay.Period.month, 0)) } }
            item { Heading("Playlists", isSlim) {
                IconTap(Icons.Rounded.MoveToInbox, "Bring playlists from Spotify and Apple Music", size = 16.dp, room = 28.dp, tint = Theme.second) { open(MusicRoute.Transfer) }
                IconTap(Icons.Rounded.Add, "New playlist", Modifier.testTag("new-playlist"), size = 19.dp, room = 28.dp, tint = Theme.second) { isNaming = true }
            } }
            if (all.playlists.isEmpty() && !isSlim) item {
                Column(Modifier.padding(horizontal = 4.dp, vertical = 4.dp).fillMaxWidth().tap(scale = 0.98f) { open(MusicRoute.Transfer) }.pane(14.dp).padding(13.dp), Arrangement.spacedBy(3.dp)) {
                    Text("Bring yours along", style = Type.footnote.copy(fontWeight = FontWeight.SemiBold))
                    Text("From Spotify, Apple Music and other apps, or start a new one with +.", style = Type.caption, color = Theme.second)
                }
            }
            items(all.playlists, { it.id }) { ListLine(it, isSlim, soundingList(all.playlists) == it.id) }
        }
        Column(Modifier.padding(horizontal = 9.dp).padding(bottom = 9.dp)) {
            Spacer(Modifier.padding(horizontal = 8.dp, vertical = 6.dp).fillMaxWidth().height(0.7.dp).background(Color.White.copy(0.09f)))
            val files = { Player.isOpen = false; Library.tool = null; if (Library.tab == Library.Tab.files) Library.path = emptyList() else Library.tab = Library.Tab.files }
            val link = { Player.isOpen = false; Doors.open(Doors.Way.Paste) }
            val settings = { Settings.isOpen = true }
            val isHere = Library.tab == Library.Tab.files
            if (isLow && !isSlim) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Foot("Files", Icons.Rounded.Folder, isHere, "side-files", files); Foot("Get from a link", Icons.Rounded.Link, false, "side-link", link); Foot("Settings", Icons.Rounded.Settings, false, "side-settings", settings)
            } else {
                Line("Files", Icons.Rounded.Folder, isHere, isSlim, tag = "side-files", onTap = files)
                Line("Get from a link", Icons.Rounded.Link, false, isSlim, tag = "side-link", onTap = link)
                Line("Settings", Icons.Rounded.Settings, false, isSlim, tag = "side-settings", onTap = settings)
            }
        }
    } }
    if (isNaming) NameQuestion("New playlist", "Create", close = { isNaming = false }) { open(MusicRoute.Playlist(MusicStore.makePlaylist(it).id)) }
}

/** Where there's more, the lines fade away instead of being cut. */
private fun Modifier.fadesOut(list: LazyListState): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
    val edge = 26.dp.toPx()
    val above = Brush.verticalGradient(listOf(Color.Transparent, Color.Black), 0f, edge)
    val below = Brush.verticalGradient(listOf(Color.Black, Color.Transparent), size.height - edge, size.height)
    onDrawWithContent {
        drawContent()
        if (list.canScrollBackward) drawRect(above, size = Size(size.width, edge), blendMode = BlendMode.DstIn)
        if (list.canScrollForward) drawRect(below, Offset(0f, size.height - edge), Size(size.width, edge), blendMode = BlendMode.DstIn)
    }
}

/** One of the three at the bottom of a low window. */
@Composable private fun RowScope.Foot(name: String, icon: ImageVector, on: Boolean, tag: String, onTap: () -> Unit) = Box(Modifier.weight(1f)) {
    Hint(name) { SideRow(on, false, tag, name, Modifier, onTap) { Icon(icon, null, Modifier.fillMaxWidth().size(19.dp), if (on) Color.White else Color.White.copy(0.72f)) } }
}

/** The name of the app, and the way to anything. */
@Composable private fun Head(isSlim: Boolean) = Column(Modifier.fillMaxWidth().movesWindow().padding(start = 9.dp, end = 9.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(6.dp)) {
    Row(Modifier.fillMaxWidth().height(40.dp).padding(start = if (isSlim) 0.dp else 8.dp), if (isSlim) Arrangement.Center else Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Hint(if (isSlim) "Show names" else "Hide names", "Ctrl B") { Box(Modifier.size(30.dp).tap(scale = 0.9f) { SideBar.toggle() }.testTag("side-toggle"), Alignment.Center) { Mark(Modifier.size(25.dp)) } }
        if (!isSlim) Text("Transformer", Modifier.weight(1f), style = Type.headline.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp), maxLines = 1, softWrap = false)
    }
    val field = Modifier.fillMaxWidth().tap(scale = 0.985f) { Palette.toggle() }.testTag("side-find").background(Color.Black.copy(0.24f), RoundedCornerShape(11.dp)).border(0.7.dp, Color.White.copy(0.09f), RoundedCornerShape(11.dp)).height(36.dp)
    if (isSlim) Box(field, Alignment.Center) { Icon(Icons.Rounded.Search, "Find or do anything", Modifier.size(18.dp), Theme.second) }
    else Row(field.padding(start = 10.dp, end = 7.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Icon(Icons.Rounded.Search, null, Modifier.size(17.dp), Theme.second)
        Text("Find anything", Modifier.weight(1f), style = Type.subheadline, color = Theme.second, maxLines = 1, softWrap = false)
        KeyCap("Ctrl K")
    }
}
/** A key, as it's printed on the keyboard. */
@Composable internal fun KeyCap(text: String, modifier: Modifier = Modifier) = Text(text, modifier.background(Color.White.copy(0.08f), RoundedCornerShape(5.dp)).border(0.6.dp, Color.White.copy(0.10f), RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 2.dp), Theme.second, style = Type.caption.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium), maxLines = 1, softWrap = false)

/** The sign of the app. */
@Composable internal fun Mark(modifier: Modifier = Modifier) = Spacer(modifier.drawBehind {
    // The same zip as on the desktop and in the taskbar, drawn, so that it's sharp at every size.
    val side = size.minDimension; fun at(x: Float, y: Float) = Offset(side * x, side * y)
    drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF3A3B41), Color(0xFF0E0F12))), cornerRadius = CornerRadius(side * 0.23f))
    drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(0.42f), Color.White.copy(0.10f))), at(0.012f, 0.012f), Size(side * 0.976f, side * 0.976f), CornerRadius(side * 0.22f), style = Stroke(maxOf(1f, side * 0.018f)))
    val metal = Brush.verticalGradient(listOf(Color.White, Color(0xFFB9BBC2)))
    for (n in 0 until 6) drawRoundRect(metal, at(if (n % 2 == 0) 0.36f else 0.51f, 0.14f + n * 0.074f), Size(side * 0.13f, side * 0.062f), CornerRadius(side * 0.02f))
    val pull = Path().apply {
        fillType = PathFillType.EvenOdd
        moveTo(side * 0.44f, side * 0.60f); lineTo(side * 0.56f, side * 0.60f)
        quadraticTo(side * 0.59f, side * 0.60f, side * 0.60f, side * 0.64f); lineTo(side * 0.64f, side * 0.81f)
        quadraticTo(side * 0.65f, side * 0.87f, side * 0.59f, side * 0.87f); lineTo(side * 0.41f, side * 0.87f)
        quadraticTo(side * 0.35f, side * 0.87f, side * 0.36f, side * 0.81f); lineTo(side * 0.40f, side * 0.64f)
        quadraticTo(side * 0.41f, side * 0.60f, side * 0.44f, side * 0.60f); close()
        addRoundRect(RoundRect(Rect(at(0.465f, 0.72f), at(0.535f, 0.81f)), CornerRadius(side * 0.03f)))
    }
    drawPath(pull, metal)
})

@Composable private fun Heading(text: String, isSlim: Boolean, end: @Composable RowScope.() -> Unit = {}) =
    if (isSlim) Spacer(Modifier.padding(horizontal = 12.dp, vertical = 9.dp).fillMaxWidth().height(0.7.dp).background(Color.White.copy(0.10f)))
    else Row(Modifier.fillMaxWidth().padding(start = 11.dp, end = 2.dp, top = if (LocalLine.current < 38.dp) 6.dp else 12.dp).height(30.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = Type.caption.copy(fontWeight = FontWeight.SemiBold), color = Theme.third, maxLines = 1, softWrap = false)
        end()
    }

private val word = Type.subheadline.copy(fontWeight = FontWeight.Medium)

@Composable private fun Line(name: String, icon: ImageVector, on: Boolean, isSlim: Boolean, count: Int = 0, tag: String = "side-" + name.lowercase().replace(' ', '-'), takes: String? = null, onTap: () -> Unit) {
    val place = if (takes != null) Modifier.takesSongs(tag, takes) { songs -> MusicStore.likeAll(songs); CardState.hearts++; Player.say(if (songs.size == 1) "Liked “${songs[0].title}”" else "Liked ${songs.size} songs") } else Modifier
    val row: @Composable () -> Unit = {
        SideRow(on, SongDrag.over == tag, tag, name, place, onTap) {
            Box(Modifier.size(if (isSlim) 48.dp else 24.dp, LocalLine.current), Alignment.Center) { Icon(icon, null, Modifier.size(19.dp), if (on) Color.White else Color.White.copy(0.72f)) }
            if (!isSlim) {
                Text(name, Modifier.weight(1f), style = word, color = if (on) Color.White else Color.White.copy(0.84f), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                if (count > 0) Text("$count", style = Type.caption.even, color = Theme.third, maxLines = 1)
            }
        }
    }
    if (isSlim) Hint(name, content = row) else row()
}

/** One line in the glass. Where one is gets a lighter pane. */
@Composable private fun SideRow(on: Boolean, takes: Boolean, tag: String, name: String, modifier: Modifier, onTap: () -> Unit, held: Held = remember { Held() }, content: @Composable RowScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val light by animateFloatAsState(if (takes) 0.26f else if (on) 0.14f else if (hovered || held.isOpen) 0.07f else 0f, tween(if (hovered || on) 80 else 200), label = "line")
    Row(modifier.fillMaxWidth().hoverable(source).drawBehind { if (light > 0.004f) drawRoundRect(Color.White, cornerRadius = CornerRadius(11.dp.toPx()), alpha = light) }
        .rightClick(held).tapOrHold(held, 0.985f, onTap = onTap).testTag(tag).semantics { selected = on; contentDescription = name }.heightIn(min = LocalLine.current).padding(horizontal = if (SideBar.isSlim) 0.dp else 9.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically, content)
}

@Composable private fun ListLine(playlist: MusicStore.Playlist, isSlim: Boolean, plays: Boolean) {
    val route = MusicRoute.Playlist(playlist.id)
    val held = remember { Held() }
    val key = "list " + playlist.id
    Box {
        val row: @Composable () -> Unit = {
            SideRow(isHere(route), SongDrag.over == key, "playlist-" + playlist.name, playlist.name, Modifier.takesSongs(key, "Add to “${playlist.name}”") { songs ->
                val count = MusicStore.add(songs, playlist.id)
                Player.say(if (count == 0) "It's already in “${playlist.name}”" else "Added to “${playlist.name}”")
            }, { open(route) }, held) {
                Box(Modifier.size(if (isSlim) 48.dp else 30.dp, LocalLine.current + if (LocalLine.current < 38.dp) 4.dp else 2.dp), Alignment.Center) { if (playlist.tunes.isEmpty() && playlist.picture == null) Box(Modifier.size(30.dp).pane(7.dp), Alignment.Center) { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, Modifier.size(16.dp), Theme.second) } else PlaylistCover(playlist.tunes, Modifier.size(30.dp), 7.dp, playlist.picture) }
                if (!isSlim) {
                    Text(playlist.name, Modifier.weight(1f), style = word, color = if (isHere(route)) Color.White else Color.White.copy(0.84f), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    if (plays) PlayingBars(Modifier.size(15.dp))
                }
            }
        }
        if (isSlim) Hint(playlist.name, content = row) else row()
        HeldMenu(held) { close ->
            MenuItem("Play", Icons.Rounded.PlayArrow, enabled = playlist.tunes.isNotEmpty()) { close(); Player.play(playlist.tunes) }
            MenuItem("Shuffle", Icons.Rounded.Shuffle, enabled = playlist.tunes.isNotEmpty()) { close(); Player.play(playlist.tunes, shuffled = true) }
            MenuItem("Add to queue", Icons.AutoMirrored.Rounded.QueueMusic, enabled = playlist.tunes.isNotEmpty()) { close(); Put.last(playlist.tunes) }
            MenuLine()
            MenuItem("Delete playlist", Icons.Rounded.Delete, danger = true) { close(); val here = isHere(route); Player.say("Deleted “${playlist.name}”", MusicStore.deletePlaylist(playlist.id)); if (here) open(null) }
        }
    }
}

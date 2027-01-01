package com.transformer.anyformat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.pc.Back

/** The whole window: pages in the middle, and glass around them. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable fun Root() = TransformerTheme {
    val way = Doors.way
    LaunchedEffect(way) { way?.let(Doors::enter) }
    CoversAhead()
    BackHandler(Trail.hasLess) { Trail.back() }
    val all = rememberGlassSource()
    BoxWithConstraints(Modifier.fillMaxSize().background(Theme.ink)
        // The two buttons at the side of the mouse.
        .onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { event ->
            Keys.isWalking = false; Keys.byMouse = true
            if (Clicks.isSecond()) return@onPointerEvent event.changes.forEach { it.consume() }
            when (event.button) { PointerButton.Back -> Back.go(); PointerButton.Forward -> if (!Player.isOpen && Library.tool == null) Trail.forward(); else -> return@onPointerEvent }
            event.changes.forEach { it.consume() }
        }
        .takesFiles()) {
        val wide = maxWidth
        SideEffect { SideBar.isTight = wide < 980.dp }
        // What lies over everything is glass too, and looks at everything. The picture of it is only kept while there is such a thing.
        Box(Modifier.fillMaxSize().hasWaves().opensUp().then(if (Sheets.open > 0 || Sheets.menus > 0) Modifier.glassSource(all) else Modifier)) {
            Main(wide, Modifier.then(if (Player.isOpen || Library.tool != null) Modifier.clearAndSetSemantics {} else Modifier))
            PlayerCard()
            CompositionLocalProvider(LocalRoom provides wide) { ToolLayer() }
            Captions(Modifier.align(Alignment.TopEnd))
        }
        FileDropLayer()
        DragLayer()
        CompositionLocalProvider(LocalGlass provides all) { PaletteLayer() }
        SkyLayer()
        OpeningLayer()
    }
    PrivateWindow()
    CompositionLocalProvider(LocalGlass provides all) {
        PlayerSheets()
        Questions()
        if (Settings.isOpen) BareSheet({ Settings.isOpen = false }) { leave -> Spacer(Modifier.height(16.dp)); MusicSettingsSheet(leave) }
        if (Keys.showsAll) KeysSheet { Keys.showsAll = false }
    }
}

/** What's set once and then forgotten. */
object Settings { var isOpen by mutableStateOf(false) }

@Composable private fun Main(wide: Dp, modifier: Modifier) {
    val source = rememberGlassSource()
    val density = LocalDensity.current
    val edge = SideBar.EDGE
    val isFilm = FilmStage.isFull
    val side by animateDpAsState((if (SideBar.isSlim) SideBar.SLIM else SideBar.WIDE) + edge, Motion.card(), label = "left")
    val left = if (isFilm) 0.dp else side
    val kind = SidePanel.kind.takeIf { !isFilm }
    // In a narrow window the panel lies over the page.
    val hasRoom = wide - left - SidePanel.WIDE > 480.dp
    val there by animateFloatAsState(if (kind != null) 1f else 0f, Motion.card(), label = "panel")
    val right = if (hasRoom) (SidePanel.WIDE + edge) * there.coerceIn(0f, 1f) else 0.dp
    var bars by remember { mutableIntStateOf(0) }
    val under = if (isFilm) 0.dp else with(density) { bars.toDp() }
    Box(modifier.fillMaxSize().graphicsLayer { alpha = if (CardState.covers) 0f else 1f }) {
        Box(Modifier.fillMaxSize().glassSource(source)) {
            Backdrop()
            // The light of the song reaches into every corner, softly.
            LivingCover(Player.tune, Modifier.fillMaxSize().graphicsLayer { alpha = 0.55f }, 0.42f, false, Frame.isFront && !CardState.covers, Offset(0.5f, 1f), shade = true)
            CompositionLocalProvider(LocalBars provides under, LocalEdges provides Edges(left, right), LocalRoom provides wide - left - right) { Pages() }
            // What scrolls away under the bar gets darker, so that nothing in there fights with it.
            if (under > 0.dp) Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(under + 34.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Theme.ink.copy(0.78f)))))
        }
        // Above the buttons of the pages, which have their own strip behind them.
        Spacer(Modifier.fillMaxWidth().height(10.dp).movesWindow(over = true))
        if (!isFilm) CompositionLocalProvider(LocalGlass provides source) {
            Sidebar(Modifier.padding(start = edge, top = edge, bottom = edge))
            // It comes in from the side, and still shows what it showed while it leaves.
            val last = remember { arrayOf(SidePanel.Kind.queue) }
            if (kind != null) last[0] = kind
            if (there > 0.002f) Panel(last[0], Modifier.align(Alignment.TopEnd).padding(top = 42.dp, bottom = maxOf(under, edge), end = edge).graphicsLayer { translationX = (1 - there) * (SidePanel.WIDE + edge * 2).toPx(); alpha = (there * 1.4f).coerceIn(0f, 1f) })
            Column(Modifier.align(Alignment.BottomEnd).padding(start = left).onSizeChanged { bars = it.height }.padding(horizontal = edge), horizontalAlignment = Alignment.End) {
                Notice(!Player.isOpen, Modifier.padding(bottom = 10.dp).keepsClicks(), Modifier.align(Alignment.CenterHorizontally))
                Box(Modifier.widthIn(max = 420.dp).padding(bottom = if (Library.active.isNotEmpty() || Library.result != null) 10.dp else 0.dp).keepsClicks()) { ActivityBar() }
                if (Player.tune != null) PlayerBar(wide - left - edge * 2, Modifier.padding(bottom = edge))
            }
        }
    }
}

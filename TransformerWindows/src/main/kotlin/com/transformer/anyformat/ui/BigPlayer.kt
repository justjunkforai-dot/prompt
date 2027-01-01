package com.transformer.anyformat.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.*
import com.transformer.anyformat.pc.Desk
import kotlinx.coroutines.delay

/** Shared with the bar: how far the big player is open. */
internal object BigPlayer { var part by mutableFloatStateOf(0f) }

/** The whole window for one song: its light behind everything, the cover, and beside it the words or what's coming up. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable fun PlayerCard() {
    val last = remember { arrayOfNulls<Tune>(1) }
    val tune = Player.tune ?: last[0]
    last[0] = tune
    val scope = rememberCoroutineScope()
    val open = remember { Moving(if (Player.isOpen) 1f else 0f, scope) }
    val isOpen = Player.isOpen && tune != null
    LaunchedEffect(isOpen) {
        CardState.covers = false
        val to = if (isOpen) 1f else 0f
        if (open.value != to) if (Frames.still) open.go(to, tween(220), soft = true) else open.go(to, if (isOpen) Springs.of(0.52f, 0.9f, 0.0004f) else Springs.of(0.42f, 0.96f, 0.0004f))
    }
    val isResting by remember { derivedStateOf { open.value >= 1f && !open.isRunning } }
    LaunchedEffect(isResting) { if (isResting) { delay(400); CardState.covers = true } }
    DisposableEffect(Unit) { onDispose { CardState.covers = false } }
    val part = open.value.coerceIn(0f, 1f)
    SideEffect { BigPlayer.part = part }
    if (tune == null || part == 0f && !isOpen) return
    BoxWithConstraints(Modifier.fillMaxSize().semantics { paneTitle = "Player" }) {
        val u = LocalDensity.current.density
        val whole = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val plan = remember(whole, u) { BigPlan(whole.width / u, whole.height / u) }
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 0.6f * part }.background(Color.Black))
        Box(Modifier.fillMaxSize().smooth().graphicsLayer {
            // It grows out of the bar.
            val from = BarCover.rect.takeIf { it.width > 0 } ?: Rect(0f, whole.height - 90 * u, 80 * u, whole.height)
            val bar = Rect(from.left - 12 * u, from.top - 12 * u, whole.width - 12 * u, from.bottom + 12 * u)
            clip = part < 1f
            shape = if (part < 1f && !Frames.still) Piece(Rect(mix(bar.left, 0f, part), mix(bar.top, 0f, part), mix(bar.right, whole.width, part), mix(bar.bottom, whole.height, part)), mix(24 * u, 10 * u, part)) else RectangleShape
            alpha = if (Frames.still) part else ramp(part, 0f, 0.12f)
        }) { Inside(tune, plan, u, open) }
    }
}
private class Piece(private val rect: Rect, private val corner: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Rounded(RoundRect(rect, CornerRadius(corner)))
}

/** Where everything goes, in dp. The left half belongs to the cover, the right one to the words. */
internal class BigPlan(val wide: Float, val high: Float) {
    /** Too narrow for two halves next to each other: then the words take the place of the cover. */
    val isNarrow = wide < 860
    private val controls = 232f
    val cover = minOf(high - controls - 150f, if (isNarrow) wide - 96f else wide * 0.40f, 620f).coerceAtLeast(minOf(160f, high - 58f - 22f - controls)).coerceAtLeast(36f)
    val block = maxOf(cover, minOf(400f, wide - 60f))
    val top = ((high - cover - controls) / 2).coerceAtLeast(58f)
    /** The middle of the left half, alone and with something beside it. */
    val alone = wide / 2
    val beside = if (isNarrow) wide / 2 else maxOf(block / 2 + 56f, wide * 0.27f)
    val stage = if (isNarrow) Rect(28f, 60f, wide - 28f, high - controls - 20f) else Rect(beside + block / 2 + wide * 0.055f, 0f, wide - wide * 0.045f, high)
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable private fun Inside(tune: Tune, plan: BigPlan, u: Float, open: Moving) {
    val part = open.value.coerceIn(0f, 1f)
    val side = CardState.side
    val hasStage = side != CardState.Side.cover
    val scope = rememberCoroutineScope()
    val aside = remember { Moving(if (hasStage) 1f else 0f, scope) }
    LaunchedEffect(hasStage) { aside.go(if (hasStage) 1f else 0f, Springs.swap) }
    // Whoever only listens doesn't need the buttons. The mouse brings them back.
    var moved by remember { mutableIntStateOf(0) }
    var isQuiet by remember { mutableStateOf(false) }
    LaunchedEffect(moved, Player.isPlaying, Sheets.menus, Player.isOpen, side) { isQuiet = false; if (Player.isPlaying && Player.isOpen && Sheets.menus == 0 && Sheets.open == 0) { delay(3800); isQuiet = true } }
    val quiet by animateFloatAsState(if (isQuiet) 1f else 0f, tween(if (isQuiet) 900 else 200), label = "quiet")
    DisposableEffect(Player.isPlaying && Player.isOpen && Desk.isFull) { val on = Player.isPlaying && Player.isOpen && Desk.isFull; Awake.set("player", on); onDispose { Awake.set("player", false) } }
    val plays by animateFloatAsState(if (Player.isPlaying) 1f else 0f, Springs.cover, label = "breath")
    val vinyl = remember { mutableStateOf(Prefs.bool("vinyl")) }
    val stage = remember { Stage() }
    val film = Player.showsVideo && side == CardState.Side.cover
    val filmed by animateFloatAsState(if (film) 1f else 0f, tween(300), label = "film")
    Box(Modifier.fillMaxSize().onPointerEvent(PointerEventType.Move, PointerEventPass.Initial) { moved++ }.onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { moved++ }
        .pointerHoverIcon(if (isQuiet) nobody else PointerIcon.Default)) {
        LivingCover(tune, Modifier.fillMaxSize(), 1f, true, true, Offset((mix(plan.alone, plan.beside, aside.value)) / plan.wide, (plan.top + plan.cover / 2) / plan.high), shade = true)
        Spacer(Modifier.fillMaxWidth().height(70.dp).movesWindow(over = true))
        val middle = { mix(plan.alone, plan.beside, aside.value) }
        // A narrow window has one place for both.
        val coverLight = { if (plan.isNarrow) 1 - aside.value.coerceIn(0f, 1f) else 1f }
        val from = BarCover.rect
        val coverMove: GraphicsLayerScope.() -> Unit = {
            val at = open.value
            val pause = 1 - plays
            val big = plan.cover * u * (1 - 0.10f * pause)
            val wideNow = mix(from.width.takeIf { it > 0 } ?: big, big, at)
            val x = mix(from.center.x, middle() * u, at); val y = mix(from.center.y, (plan.top + plan.cover / 2) * u, at)
            scaleX = wideNow / (plan.cover * u); scaleY = scaleX
            translationX = x - plan.cover * u / 2; translationY = y - plan.cover * u / 2
            alpha = coverLight() * (1 - filmed)
        }
        Box(Modifier.graphicsLayer(coverMove).requiredSize(plan.cover.dp)) { StageGlow(stage, true) }
        Stage(tune, plan, side, u, Modifier.graphicsLayer { alpha = ramp(part, 0.5f, 1f) })
        Box(Modifier.graphicsLayer(coverMove).requiredSize(plan.cover.dp).clearAndSetSemantics {}) {
            CoverStage(tune, Player.index, Player.isOpen && !film && !(plan.isNarrow && hasStage), vinyl.value, false, { plan.cover * (1 - 0.10f * (1 - plays)) }, { at, colors ->
                if (!MusicStore.likes(tune)) MusicStore.toggleLike(tune)
                Hearts.burst(at, Hearts.goal(), colors) { CardState.hearts++ }
            }, { vinyl.value = !vinyl.value; Prefs.set("vinyl", vinyl.value) }, Modifier.fillMaxSize(), (plan.cover * u).toInt().coerceIn(200, 1400), stage)
        }
        Controls(tune, plan, vinyl, Modifier.graphicsLayer { translationX = (middle() - plan.block / 2) * u; translationY = (plan.top + plan.cover + 22) * u + (1 - part) * 60 * u; alpha = ramp(part, 0.45f, 0.95f) }.requiredWidth(plan.block.dp), { 1 - quiet })
        if (film) Film(tune, plan, Modifier.graphicsLayer { alpha = filmed * ramp(part, 0.6f, 1f) })
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, end = Frame.CAPTIONS + 10.dp).graphicsLayer { alpha = (1 - quiet) * ramp(part, 0.5f, 1f) }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Hint("Back to the app", "Esc") { IconTap(Icons.Rounded.KeyboardArrowDown, "Close the player", Modifier.testTag("now-close"), size = 26.dp, room = 40.dp) { Player.isOpen = false; if (Desk.isFull) Desk.isFull = false } }
            Spacer(Modifier.weight(1f))
            Hint(if (Desk.isFull) "Window" else "Whole screen", "F11") { IconTap(if (Desk.isFull) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, "Whole screen", size = 23.dp, room = 40.dp, tint = Color.White.copy(0.8f)) { Desk.isFull = !Desk.isFull } }
        }
        Notice(Player.isOpen, Modifier, Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp))
    }
}
/** A mouse that can't be seen. */
private val nobody by lazy { PointerIcon(java.awt.Toolkit.getDefaultToolkit().run { runCatching { createCustomCursor(java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB), java.awt.Point(0, 0), "none") }.getOrDefault(java.awt.Cursor.getDefaultCursor()) }) }

/** The words or the queue. Letters are as big as the place for them allows. */
@Composable private fun Stage(tune: Tune, plan: BigPlan, side: CardState.Side, u: Float, modifier: Modifier) {
    val room = plan.stage
    AnimatedContent(side, modifier.at(room, u), transitionSpec = { (fadeIn(tween(300, 80)) + slideInHorizontally(Springs.of(0.5f, 0.88f)) { (70 * u).toInt() }) togetherWith fadeOut(tween(160)) }, label = "stage") { shown ->
        when (shown) {
            CardState.Side.cover -> Spacer(Modifier.fillMaxSize())
            CardState.Side.lyrics -> {
                val size = (room.width / 430f).coerceIn(1f, 1.75f)
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density * size, density.fontScale)) { LyricsView(tune, 0.dp, { 1f }, Unpulled) {} }
            }
            CardState.Side.queue -> Box(Modifier.fillMaxSize().padding(top = if (plan.isNarrow) 0.dp else 74.dp, bottom = if (plan.isNarrow) 0.dp else 30.dp)) { QueueView(Modifier.widthIn(max = 620.dp), Unpulled) }
        }
    }
}

@Composable private fun Controls(tune: Tune, plan: BigPlan, vinyl: MutableState<Boolean>, modifier: Modifier, light: () -> Float) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            val album = tune.albumPage; val artist = tune.artistPage
            Marquee(tune.title, Type.title2, Modifier.testTag("now-title").then(if (album != null) Modifier.tap(scale = 1f) { Go.open(album) } else Modifier).rises(tune.id, tune.title))
            (tune.artist ?: tune.detail)?.takeIf { it.isNotEmpty() }?.let { LinkText(it, Type.body, Modifier.padding(top = 1.dp), Color.White.copy(0.68f), artist?.let { { Go.open(it) } }) }
        }
        if (!tune.isLive) Heart(tune, 24.dp, 44.dp, isBig = true)
        Box {
            IconTap(Icons.Rounded.MoreHoriz, "More", Modifier.testTag("now-more"), size = 24.dp, room = 44.dp, tint = Color.White.copy(0.8f)) { menu = true }
            GlassMenu(menu, { menu = false }) { PlayerMenu(tune, vinyl) { menu = false } }
        }
    }
    Column(Modifier.graphicsLayer { alpha = light() }, horizontalAlignment = Alignment.CenterHorizontally) {
        BarScrubber(Modifier.fillMaxWidth().padding(top = 6.dp), isBig = true)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp).height(74.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Transport(small = false) }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp).height(46.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Toggle(Icons.Rounded.Lyrics, "Lyrics", "Y", CardState.side == CardState.Side.lyrics, 44.dp, 22.dp) { SidePanel.turn(SidePanel.Kind.lyrics) }
            if (tune.source == "youtube" || tune.source == "match" || tune.kind == "video") Toggle(Icons.Rounded.SmartDisplay, "Video", null, Player.showsVideo, 44.dp, 22.dp) { CardState.side = CardState.Side.cover; Player.setVideo(!Player.showsVideo) }
            if (MusicHaptics.isPossible) Toggle(Icons.Rounded.SportsEsports, "Feel it in the controller", null, MusicHaptics.isOn, 44.dp, 22.dp, "now-haptics") { MusicHaptics.isOn = !MusicHaptics.isOn }
            Toggle(Icons.Rounded.Album, if (vinyl.value) "Show the cover" else "Turn it into a record", null, vinyl.value, 44.dp, 22.dp, "now-record") {
                if (Player.showsVideo) Player.setVideo(false)
                vinyl.value = !vinyl.value; Prefs.set("vinyl", vinyl.value)
            }
            Volume(110.dp)
            Hint("Mini player", "Ctrl M", above = true) { IconTap(Icons.Rounded.PictureInPictureAlt, "Mini player", size = 20.dp, room = 44.dp, tint = Color.White.copy(0.62f)) { MiniWindow.isOpen = true } }
            Toggle(Icons.AutoMirrored.Rounded.QueueMusic, "Queue", "Q", CardState.side == CardState.Side.queue, 44.dp, 22.dp) { SidePanel.turn(SidePanel.Kind.queue) }
        }
    }
}

/** Puts something at a place of the big player, in dp. */
private fun Modifier.at(place: Rect, u: Float): Modifier = graphicsLayer { translationX = place.left * u; translationY = place.top * u }.requiredSize(place.width.dp, place.height.dp)

@file:OptIn(ExperimentalComposeUiApi::class)

package com.transformer.anyformat.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.pc.ShellFeed
import com.transformer.anyformat.pc.ShellWindow
import com.transformer.anyformat.pc.ShowView
import java.awt.GraphicsEnvironment
import java.awt.MouseInfo

/** The song in a corner of the screen, over everything else: its cover, and under the mouse its buttons. */
object MiniWindow {
    private var shows by mutableStateOf(false)
    var isOpen: Boolean
        get() = shows
        set(value) { if (value && Player.tune == null) return Player.say("Play something first"); shows = value }
    /** Only a strip, or a square with the whole cover. */
    var isBig by mutableStateOf(Prefs.bool("mini-big", true)); private set
    fun turn() { isBig = !isBig; Prefs.set("mini-big", isBig) }
    val size: DpSize get() = if (isBig) DpSize(300.dp, 300.dp) else DpSize(340.dp, 76.dp)
}

@Composable internal fun MiniPlayerWindow(window: @Composable (@Composable () -> Unit) -> Unit) {
    if (!MiniWindow.isOpen) return
    val size = MiniWindow.size
    // Where it was the last time, unless that screen is gone. The first time it's at the lower right.
    val state = rememberWindowState(position = remember { placeOfMini(size) }, size = size)
    LaunchedEffect(size) {
        // It grows and shrinks from its lower right corner.
        val old = state.size; val at = state.position
        if (old != size && at is WindowPosition.Absolute) state.position = WindowPosition(at.x + old.width - size.width, at.y + old.height - size.height)
        state.size = size
    }
    Window({ MiniWindow.isOpen = false }, state, title = "Transformer mini player", undecorated = true, transparent = false, resizable = false, alwaysOnTop = true, focusable = true, onPreviewKeyEvent = Keys::pressInMini) {
        val own = this.window
        LaunchedEffect(Unit) { own.background = java.awt.Color(12, 13, 15); ShellWindow.of(own).run { dress(); stayOnTop(true) } }
        DisposableEffect(Unit) { onDispose { Prefs.set("mini-at", "${own.x},${own.y}") } }
        window { Mini(own) }
    }
}
private fun placeOfMini(size: DpSize): WindowPosition {
    val screens = runCatching { GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration.bounds } }.getOrDefault(emptyList())
    Prefs.text("mini-at")?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 }?.let { (x, y) ->
        if (screens.any { it.contains(x + 40, y + 20) }) return WindowPosition(x.dp, y.dp)
    }
    val room = runCatching { GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }.getOrNull() ?: return WindowPosition(Alignment.BottomEnd)
    return WindowPosition((room.x + room.width).dp - size.width - 18.dp, (room.y + room.height).dp - size.height - 18.dp)
}

@Composable private fun Mini(window: java.awt.Window) = TransformerTheme {
    val tune = Player.tune
    LaunchedEffect(tune == null) { if (tune == null) MiniWindow.isOpen = false }
    if (tune == null) return@TransformerTheme
    var isOver by remember { mutableStateOf(false) }
    val near by animateFloatAsState(if (isOver) 1f else 0f, tween(if (isOver) 130 else 320), label = "near")
    Box(Modifier.fillMaxSize().background(Color(0xFF0C0D0F))
        .onPointerEvent(PointerEventType.Enter, PointerEventPass.Initial) { isOver = true }.onPointerEvent(PointerEventType.Exit, PointerEventPass.Initial) { isOver = false }
        .pointerInput(window) {
            // The whole of it can be taken and put somewhere else.
            awaitEachGesture {
                if (!isPulled(awaitFirstDown())) return@awaitEachGesture
                val shell = ShellWindow.of(window)
                if (shell.grab()) return@awaitEachGesture
                val from = window.location; val start = MouseInfo.getPointerInfo()?.location ?: return@awaitEachGesture
                while (true) { val change = awaitPointerEvent().changes.first(); if (!change.pressed) break; MouseInfo.getPointerInfo()?.location?.let { window.setLocation(from.x + it.x - start.x, from.y + it.y - start.y) } }
            }
        }.testTag("mini-window")) {
        LivingCover(tune, Modifier.fillMaxSize(), 0.9f, true, true, Offset(0.5f, 0.5f), shade = true)
        if (MiniWindow.isBig) Square(near) else Strip(near)
        Spacer(Modifier.fillMaxSize().border(0.8.dp, Theme.edge, RoundedCornerShape(if (com.transformer.anyformat.pc.Shell.isEleven) 8.dp else 0.dp)))
    }
}

@Composable private fun Square(near: Float) = Box(Modifier.fillMaxSize()) {
    val tune = Player.tune ?: return@Box
    val show = filmNow
    if (Player.showsVideo && show != null) ShowView(show, Modifier.fillMaxSize(), androidx.compose.ui.layout.ContentScale.Fit) { Player.isPlaying }
    else CoverView(tune, Modifier.fillMaxSize(), 0.dp)
    // The words of the song, when nobody wants anything from it.
    Spacer(Modifier.fillMaxSize().graphicsLayer { alpha = near }.background(Brush.verticalGradient(0f to Color.Black.copy(0.55f), 0.35f to Color.Black.copy(0.38f), 1f to Color.Black.copy(0.82f))))
    Column(Modifier.fillMaxSize().graphicsLayer { alpha = near }) {
        Row(Modifier.fillMaxWidth().padding(6.dp)) {
            IconTap(Icons.Rounded.OpenInFull, "Open Transformer", size = 16.dp, room = 32.dp) { ShellFeed.appear(); MiniWindow.isOpen = false }
            Spacer(Modifier.weight(1f))
            IconTap(Icons.Rounded.CloseFullscreen, "Smaller", size = 16.dp, room = 32.dp) { MiniWindow.turn() }
            IconTap(Icons.Rounded.Close, "Close", size = 17.dp, room = 32.dp) { MiniWindow.isOpen = false }
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            SkipButton(back = true, size = 25.dp, room = 52.dp)
            Box(Modifier.size(58.dp).tap(scale = 0.9f) { Player.toggle() }.background(Theme.silver, CircleShape).semantics { contentDescription = if (Player.isPlaying) "Pause" else "Play" }, Alignment.Center) { PlayGlyph(Player.isPlaying, size = 28.dp, color = Color.Black) }
            SkipButton(size = 25.dp, room = 52.dp)
        }
        Spacer(Modifier.weight(0.7f))
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tune.title, style = Type.subheadline.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(tune.artist ?: tune.detail.orEmpty(), style = Type.caption, color = Color.White.copy(0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!tune.isLive) Heart(tune)
        }
        BarScrubber(Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 8.dp))
    }
}

@Composable private fun Strip(near: Float) = Row(Modifier.fillMaxSize().padding(8.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
    val tune = Player.tune ?: return@Row
    CoverView(tune, Modifier.size(60.dp), 8.dp)
    Box(Modifier.weight(1f).fillMaxHeight()) {
        Column(Modifier.fillMaxSize().graphicsLayer { alpha = 1 - near }, Arrangement.Center) {
            Text(tune.title, style = Type.subheadline.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(tune.artist ?: tune.detail.orEmpty(), style = Type.footnote, color = Color.White.copy(0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (near > 0.02f) Row(Modifier.fillMaxSize().graphicsLayer { alpha = near }, Arrangement.SpaceBetween, Alignment.CenterVertically) {
            SkipButton(back = true, size = 19.dp, room = 36.dp)
            IconTap(if (Player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (Player.isPlaying) "Pause" else "Play", size = 28.dp, room = 42.dp) { Player.toggle() }
            SkipButton(size = 19.dp, room = 36.dp)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconTap(Icons.Rounded.OpenInFull, "Bigger", size = 14.dp, room = 28.dp) { MiniWindow.turn() }
                IconTap(Icons.Rounded.Close, "Close", size = 15.dp, room = 28.dp) { MiniWindow.isOpen = false }
            }
        }
    }
}

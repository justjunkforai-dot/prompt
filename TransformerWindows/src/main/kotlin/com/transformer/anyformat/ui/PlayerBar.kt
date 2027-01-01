package com.transformer.anyformat.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.music.*
import com.transformer.anyformat.music.Player.Repeat

/** Where the cover in the bar is, in the window. The big player grows out of it. */
internal object BarCover { var rect by mutableStateOf(Rect.Zero); val SIDE = 54.dp }

/** Always there: what's playing, and everything one does to it without looking. */
@Composable internal fun PlayerBar(room: Dp, modifier: Modifier = Modifier) {
    val last = remember { arrayOfNulls<Tune>(1) }
    val tune = Player.tune ?: last[0] ?: return
    last[0] = tune
    val shape = RoundedCornerShape(24.dp)
    val isNarrow = room < 780.dp
    // Everything between the two ends, without what's left free around it. Small windows with big letters have no room for all five.
    val isTight = (room - 24.dp) * (if (isNarrow) 0.444f else 0.410f) < 236.dp
    Box(modifier.fillMaxWidth().height(78.dp).dropShadow(shape, Shadow(34.dp, Color.Black, offset = DpOffset(0.dp, 12.dp), alpha = 0.45f)).glass(24.dp, smoked = true).keepsClicks().testTag("bar")
        .takesSongs("bar", "Play next") { Put.next(it) }) {
        val lit by animateFloatAsState(if (SongDrag.over == "bar") 0.10f else 0f, label = "drop")
        if (lit > 0f) Spacer(Modifier.fillMaxSize().background(Color.White.copy(lit)))
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Now(tune, Modifier.weight(if (isNarrow) 1f else 0.9f))
            Column(Modifier.weight(if (isNarrow) 1.2f else 1.25f).padding(horizontal = 14.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Transport(small = true, isTight) }
                BarScrubber(Modifier.widthIn(max = 620.dp).fillMaxWidth())
            }
            Row(Modifier.weight(if (isNarrow) 0.5f else 0.9f), Arrangement.End, Alignment.CenterVertically) { Ends(isNarrow) }
        }
    }
}

/** What's playing. The cover opens the big player. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable private fun Now(tune: Tune, modifier: Modifier) = Row(modifier, Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
    val held = remember { Held() }
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val lift by animateFloatAsState(if (hovered) 1f else 0f, Motion.snappy(), label = "cover")
    val u = LocalDensity.current.density
    Box(Modifier.size(BarCover.SIDE).onGloballyPositioned {
        val rect = it.boundsInWindow()
        BarCover.rect = rect
        // Covers that fly into the queue land here.
        CardState.spot = Rect(rect.left - MiniFace.INSET * u, rect.top, rect.right + 300 * u, rect.bottom)
    }.hoverable(source)) {
        Box(Modifier.fillMaxSize().tapOrHold(held, 0.95f) { Player.isOpen = true }.testTag("mini-player").semantics { contentDescription = "Now playing: ${tune.title}" }) {
            // While the big player is there, the cover is up there.
            CoverView(tune, Modifier.fillMaxSize().graphicsLayer { alpha = if (BigPlayer.part > 0f) 0f else 1f }, 11.dp)
            if (lift > 0.01f && BigPlayer.part == 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = lift.coerceIn(0f, 1f) }.background(Color.Black.copy(0.5f), RoundedCornerShape(11.dp)), Alignment.Center) { Icon(Icons.Rounded.OpenInFull, null, Modifier.size(20.dp).graphicsLayer { scaleX = 0.7f + 0.3f * lift; scaleY = scaleX }, Color.White) }
        }
        HeldMenu(held) { TuneMenuItems(tune, it) }
    }
    Column(Modifier.weight(1f, fill = false), Arrangement.spacedBy(1.dp)) {
        val album = tune.albumPage; val artist = tune.artistPage
        Marquee(tune.title, Type.subheadline.copy(fontWeight = FontWeight.SemiBold), Modifier.testTag("bar-title").then(if (album != null) Modifier.tap(scale = 1f) { Go.open(album) } else Modifier).rises(tune.id, tune.title))
        (tune.artist ?: tune.detail)?.takeIf { it.isNotEmpty() }?.let { LinkText(it, Type.footnote, onTap = artist?.let { { Go.open(it) } }) }
    }
    if (!tune.isLive) Heart(tune)
}

/** Jumps when the song is liked. */
@Composable internal fun Heart(tune: Tune, size: Dp = 20.dp, room: Dp = 36.dp, isBig: Boolean = false) {
    val likes = MusicStore.likes(tune)
    val jump = remember { Animatable(1f, 0.001f) }
    val count = CardState.hearts
    val before = remember { intArrayOf(count) }
    LaunchedEffect(count) { if (count != before[0]) { before[0] = count; jump.animateTo(1.34f, tween(90)); jump.animateTo(1f, Springs.of(0.4f, 0.4f, 0.001f)) } }
    Hint(if (likes) "Remove from liked" else "Like", "L", above = true) {
        Box(Modifier.size(room).tap(scale = 0.84f) { MusicStore.toggleLike(tune); if (MusicStore.likes(tune)) CardState.hearts++ }.testTag("like").then(if (isBig) Modifier.onPlaced { Hearts.button = it } else Modifier).semantics { contentDescription = if (likes) "Remove from liked" else "Like" }, Alignment.Center) {
            Icon(if (likes) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, null, Modifier.size(size).graphicsLayer { scaleX = jump.value; scaleY = jump.value }, if (likes) Color.White else Color.White.copy(0.7f))
        }
    }
}

val Repeat.next: Repeat get() = when (this) { Repeat.off -> Repeat.all; Repeat.all -> Repeat.one; Repeat.one -> Repeat.off }

/** Shuffle, back, play, on, repeat. */
@Composable internal fun Transport(small: Boolean, isTight: Boolean = false) {
    val side = if (small) 34.dp else 52.dp
    val glyph = if (small) 18.dp else 24.dp
    if (!isTight) Toggle(Icons.Rounded.Shuffle, "Shuffle", "S", Player.isShuffled, side, glyph) { Player.toggleShuffle() }
    Hint("Previous", "Ctrl ←", above = true) { SkipButton(Modifier.testTag("now-previous"), back = true, size = if (small) 19.dp else 32.dp, room = if (small) 38.dp else 64.dp) }
    Hint(if (Player.isPlaying) "Pause" else "Play", "Space", above = true) {
        val room = if (small) 40.dp else 70.dp
        Box(Modifier.size(room).tap(scale = 0.9f) { Player.toggle() }.testTag("now-toggle").background(Theme.silver, CircleShape).semantics { contentDescription = if (Player.isPlaying) "Pause" else "Play" }, Alignment.Center) {
            if (Player.isBuffering) CircularProgressIndicator(Modifier.size(room * 0.46f), Color.Black, if (small) 2.dp else 3.dp, Color.Black.copy(0.12f)) else PlayGlyph(Player.isPlaying, size = room * 0.46f, color = Color.Black)
        }
    }
    Hint("Next", "Ctrl →", above = true) { SkipButton(Modifier.testTag("now-next"), size = if (small) 19.dp else 32.dp, room = if (small) 38.dp else 64.dp) }
    if (!isTight) Toggle(if (Player.repeats == Repeat.one) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, when (Player.repeats) { Repeat.off -> "Repeat"; Repeat.all -> "Repeats everything"; Repeat.one -> "Repeats this song" }, "R", Player.repeats != Repeat.off, side, glyph) { Player.repeats = Player.repeats.next }
}

/** A small button that's on or off. On, there's a dot under it, so that one doesn't have to guess from the colour. */
@Composable internal fun Toggle(icon: ImageVector, name: String, keys: String?, on: Boolean, room: Dp = 36.dp, size: Dp = 19.dp, tag: String = "now-" + name.lowercase().replace(' ', '-'), onTap: () -> Unit) {
    val part by animateFloatAsState(if (on) 1f else 0f, Motion.snappy(), label = "toggle")
    Hint(name, keys, above = true) {
        Box(Modifier.size(room).tap(scale = 0.86f, onTap = onTap).testTag(tag).semantics { contentDescription = name; selected = on }, Alignment.Center) {
            Icon(icon, null, Modifier.size(size), Color.White.copy(0.62f + 0.38f * part.coerceIn(0f, 1f)))
            if (part > 0.01f) Spacer(Modifier.align(Alignment.BottomCenter).padding(bottom = if (room > 40.dp) 7.dp else 2.5.dp).size(3.5.dp).graphicsLayer { scaleX = part; scaleY = part }.background(Color.White, CircleShape))
        }
    }
}

/** The line of the song with the time at both ends. Under the mouse it grows into the song's own shape. */
@Composable internal fun BarScrubber(modifier: Modifier = Modifier, isBig: Boolean = false) {
    val clock = Player.clock
    val isLive = Player.isLive
    val moves = Player.isPlaying && !Player.isBuffering && !isLive
    var held by remember { mutableStateOf<Float?>(null) }
    fun time() = held?.let { it * clock.length } ?: clock.time
    Ticks(moves && Frame.isFront)
    fun place(time: Double) = (time / clock.length).toFloat().coerceIn(0f, 1f)
    val marks = Player.loop?.takeIf { clock.length > 0 }?.let { place(it.from)..place(it.to ?: it.from) }
    val style = (if (isBig) Type.footnote else Type.caption).copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")
    val gone by remember(isLive) { derivedStateOf { if (isLive) "LIVE" else clockText(time()) } }
    val whole by remember(isLive) { derivedStateOf { if (isLive || clock.length <= 0) "" else clockText(clock.length) } }
    Row(modifier.height(if (isBig) 34.dp else 24.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Text(gone, Modifier.widthIn(min = 36.dp).clearAndSetSemantics {}, Theme.second, style = style, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
        StretchBar({ if (moves) Frames.slow; if (isLive) 1f else if (clock.length > 0) ((if (moves) Player.now else clock.time) / clock.length).toFloat() else 0f }, held, { held = it },
            Modifier.weight(1f).testTag("position").semantics {
                contentDescription = "Position"
                text = AnnotatedString("${clockText(time())} of ${clockText(clock.length)}")
                progressBarRangeInfo = ProgressBarRangeInfo(if (clock.length > 0) (time() / clock.length).toFloat().coerceIn(0f, 1f) else 0f, 0f..1f)
                setProgress { Player.seek(it * clock.length); true }
            }, enabled = !isLive && clock.length > 0, wave = { if (isLive) null else Beat.pulse?.wave(if (isBig) 120 else 90) }, marks = marks) { Player.seek(it * clock.length) }
        Text(whole, Modifier.widthIn(min = 36.dp).clearAndSetSemantics {}, Theme.second, style = style, maxLines = 1, softWrap = false)
    }
}

/** How loud. The wheel turns it too, and a click on the picture silences it. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable internal fun Volume(wide: Dp, modifier: Modifier = Modifier) {
    var held by remember { mutableStateOf<Float?>(null) }
    Row(modifier.onPointerEvent(PointerEventType.Scroll) { event -> val by = event.changes.sumOf { it.scrollDelta.y.toDouble() }.toFloat(); if (by != 0f) { Loud.set(Loud.level - by * 0.04f); event.changes.forEach { it.consume() } } }.testTag("volume").semantics {
        contentDescription = "Volume"
        progressBarRangeInfo = ProgressBarRangeInfo(Loud.level, 0f..1f)
        setProgress { Loud.set(it); true }
    }, verticalAlignment = Alignment.CenterVertically) {
        Hint(if (Loud.isSilent) "Sound on" else "Silence", "M", above = true) { IconTap(if (Loud.isSilent) Icons.AutoMirrored.Rounded.VolumeOff else if (Loud.level < 0.45f) Icons.AutoMirrored.Rounded.VolumeDown else Icons.AutoMirrored.Rounded.VolumeUp, "Silence", size = 20.dp, room = 34.dp, tint = Color.White.copy(0.78f)) { Loud.silence() } }
        if (wide > 0.dp) StretchBar({ Loud.level }, held, { held = it }, Modifier.width(wide), moved = Loud::set) { Loud.set(it) }
    }
}

@Composable private fun RowScope.Ends(isNarrow: Boolean) {
    if (!isNarrow) Toggle(Icons.Rounded.Lyrics, "Lyrics", "Y", SidePanel.kind == SidePanel.Kind.lyrics) { SidePanel.turn(SidePanel.Kind.lyrics) }
    Toggle(Icons.AutoMirrored.Rounded.QueueMusic, "Queue", "Q", SidePanel.kind == SidePanel.Kind.queue) { SidePanel.turn(SidePanel.Kind.queue) }
    if (!isNarrow) Hint("Mini player", "Ctrl M", above = true) { IconTap(Icons.Rounded.PictureInPictureAlt, "Mini player", Modifier.testTag("now-mini"), size = 18.dp, room = 36.dp, tint = Color.White.copy(0.62f)) { MiniWindow.isOpen = true } }
    Spacer(Modifier.width(4.dp))
    Volume(if (isNarrow) 0.dp else 96.dp)
    Spacer(Modifier.width(8.dp))
}

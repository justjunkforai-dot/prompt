package com.transformer.anyformat.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.Flow
import com.transformer.anyformat.music.Player
import kotlin.math.abs

/** A song that comes. The mouse takes it wherever it touches it: up and down it changes its place, to the side it leaves for a playlist. */
@OptIn(ExperimentalFoundationApi::class) @Composable internal fun LazyItemScope.QueueRow(entry: Player.Entry, order: QueueOrder) {
    val isHeld = order.held == entry.id
    val lift = animateFloatAsState(if (isHeld) 1f else 0f, Motion.bouncy(), label = "lift")
    val mine by rememberUpdatedState(entry)
    fun place() = Player.comingUp.indexOfFirst { it.id == mine.id }
    fun shift(by: Int) { val at = place(); if (at >= 0) Player.move(at, at + by) }
    fun remove() = Dust.away(listOf(mine.id)) { val at = place(); if (at >= 0) Player.remove(setOf(at)) }
    Line(entry, (if (isHeld) Modifier else Modifier.animateItem(placementSpec = spring(0.84f, 380f, IntOffset(1, 1)), fadeOutSpec = null)).zIndex(if (isHeld) 1f else 0f)
        .graphicsLayer { translationY = if (isHeld) order.shift(entry.id) else 0f; scaleX = 1 + 0.02f * lift.value; scaleY = scaleX }
        .drawBehind {
            // In the hand it's a pane of its own: what it passes can't shine through.
            val part = lift.value.coerceIn(0f, 1f); if (part <= 0.01f) return@drawBehind
            val out = 8.dp.toPx(); val round = CornerRadius(12.dp.toPx()); val at = Offset(-out, 0f); val room = Size(size.width + 2 * out, size.height)
            drawRoundRect(Color(0xFF2A2C32), at, room, round, alpha = 0.97f * part); drawRoundRect(Color.White, at, room, round, Stroke(0.8.dp.toPx()), 0.18f * part)
        }
        .carries(entry.tune, from = "panel")
        .pointerInput(Unit) {
            awaitEachGesture {
                val first = awaitFirstDown(requireUnconsumed = false)
                if (!currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
                var isMoving = false
                try {
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == first.id } ?: break
                        val way = change.position - first.position
                        if (!isMoving && change.pressed) {
                            if (change.isConsumed) break
                            if (way.getDistance() < 6.dp.toPx()) continue
                            // To the side: that's for a playlist, see [carries].
                            if (abs(way.x) > abs(way.y)) break
                            order.take(mine.id); isMoving = true; order.pull(way.y); change.consume(); continue
                        }
                        if (!change.pressed) { if (isMoving) change.consume(); break }
                        order.pull(change.position.y - change.previousPosition.y); change.consume()
                    }
                } finally { if (isMoving) order.drop() }
            }
        }
        .semantics { customActions = listOf(CustomAccessibilityAction("Move up") { shift(-1); true }, CustomAccessibilityAction("Move down") { shift(1); true }, CustomAccessibilityAction("Remove from the queue") { remove(); true }) }
        .testTag("queued-" + entry.tune.title), isHeld, ::remove)
}

/** What plays now, above everything that comes. In the big player its cover fills half of the window already. */
@Composable internal fun NowRow() {
    if (remember { Player.isOpen }) return
    val tune = Player.tune ?: return
    val menu = remember { Held() }
    Box(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth().tapOrHold(menu, 0.985f) { Player.toggle() }.testTag("queue-now").background(Color.White.copy(0.09f), RoundedCornerShape(14.dp)).border(0.7.dp, Color.White.copy(0.10f), RoundedCornerShape(14.dp)).padding(8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            CoverView(tune, Modifier.size(50.dp), 8.dp)
            Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
                Text(if (Player.isPlaying) "Playing now" else "Paused", color = Theme.second, style = Type.caption, maxLines = 1)
                Text(tune.title, style = Type.subheadline.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                (tune.artist ?: tune.detail)?.takeIf { it.isNotEmpty() }?.let { Text(it, color = Color.White.copy(0.6f), style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            PlayingBars(Modifier.padding(end = 8.dp).size(20.dp))
        }
        HeldMenu(menu) { close -> TuneMenuItems(tune, close) }
    }
}

/** Whether the app goes on by itself when the queue ends, and with what. */
@Composable internal fun AutoplayRow(modifier: Modifier, hasPicks: Boolean) = Column(modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp), Arrangement.spacedBy(10.dp)) {
    val on = Player.autoplays
    fun turn() { Prefs.set("autoplay", !on); if (!on) Player.plan() else Player.dropPicks() }
    Row(Modifier.fillMaxWidth().tap(scale = 0.99f) { turn() }.testTag("now-autoplay").semantics(mergeDescendants = true) { heading() }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Icon(Icons.Rounded.AllInclusive, null, Modifier.size(20.dp), if (on) Color.White else Theme.second)
        Column(Modifier.weight(1f)) {
            Text("Autoplay", style = Type.headline, maxLines = 1)
            Text(if (!on) "The music stops with the queue" else if (hasPicks) "Similar songs play on" else "Similar songs come when the queue ends", color = Color.White.copy(0.5f), style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        SilverSwitch(on, change = null)
    }
    if (on) Segments(Flow.Mood.entries.map { it to it.title }, Flow.Mood.entries.firstOrNull { it.name == Prefs.text("flow-mood") } ?: Flow.Mood.balanced, Modifier.testTag("flow-mood").semantics { contentDescription = "What to play next" }) { Prefs.set("flow-mood", it.name); Player.pickAgain() }
}
/** A song that has been. */
@Composable internal fun PastRow(entry: Player.Entry, modifier: Modifier) = Line(entry, modifier.graphicsLayer { alpha = 0.5f; compositingStrategy = CompositingStrategy.ModulateAlpha }.carries(entry.tune), false, null)

@Composable private fun Line(entry: Player.Entry, modifier: Modifier, isHeld: Boolean, remove: (() -> Unit)?) {
    val tune = entry.tune
    val menu = remember { Held() }
    val source = remember { MutableInteractionSource() }
    val hovered = (source.collectIsHoveredAsState().value || menu.isOpen) && SongDrag.tune == null
    Box(modifier.canCrumble(entry.id).fillMaxWidth().hoverable(source)) {
        Row(Modifier.fillMaxWidth().tapOrHold(menu, lights = !isHeld) { Player.jump(entry) }.heightIn(min = 56.dp).padding(vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.size(44.dp)) {
                CoverView(tune, Modifier.fillMaxSize(), 7.dp)
                val dim by animateFloatAsState(if (hovered && !isHeld) 1f else 0f, tween(90), label = "dim")
                if (dim > 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = dim }.background(Color.Black.copy(0.55f), RoundedCornerShape(7.dp)), Alignment.Center) { Icon(Icons.Rounded.PlayArrow, null, Modifier.size(24.dp), Color.White) }
            }
            Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
                Text(tune.title, style = Type.subheadline.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                (tune.artist ?: tune.detail)?.takeIf { it.isNotEmpty() }?.let { Text(it, color = Color.White.copy(0.6f), style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                entry.reason?.let { Text(it, color = Color.White.copy(0.42f), style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            // Its place is always there, so that nothing moves when the mouse comes.
            Box(Modifier.size(38.dp, 34.dp), Alignment.CenterEnd) {
                val length = tune.duration ?: 0.0
                if (hovered && remove != null) IconTap(Icons.Rounded.Close, "Remove from the queue", size = 17.dp, room = 34.dp, tint = Theme.second, onTap = remove)
                else if (length > 0) Text(clockText(length), color = Theme.third, style = Type.caption.even, maxLines = 1, softWrap = false)
            }
        }
        HeldMenu(menu) { close ->
            if (remove != null) { MenuItem("Remove from the queue", Icons.Rounded.PlaylistRemove) { close(); remove() }; MenuLine() }
            TuneMenuItems(tune, close)
        }
    }
}

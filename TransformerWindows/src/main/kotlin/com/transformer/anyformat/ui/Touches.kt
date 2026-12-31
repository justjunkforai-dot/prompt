package com.transformer.anyformat.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.music.Tune
import kotlin.math.roundToInt

/** Answers where something is on the screen, but only when it's asked: nothing is noted while lists scroll. */
@Stable class Place { internal var node: PlaceNode? = null; fun inWindow(at: Offset): Offset? = node?.takeIf { it.isAttached }?.requireLayoutCoordinates()?.takeIf { it.isAttached }?.localToWindow(at) }
internal class PlaceNode(var place: Place) : Modifier.Node() { override fun onAttach() { place.node = this }; override fun onDetach() { if (place.node == this) place.node = null } }
private data class PlaceElement(val place: Place) : ModifierNodeElement<PlaceNode>() {
    override fun create() = PlaceNode(place)
    override fun update(node: PlaceNode) { node.place = place; place.node = node }
}
fun Modifier.knows(place: Place): Modifier = this then PlaceElement(place)

/** A menu that comes out where the mouse is. */
@Stable class Held {
    var finger = Offset.Zero
    var isOpen by mutableStateOf(false)
    var spot by mutableStateOf<IntOffset?>(null); private set
    fun open() { spot = IntOffset(finger.x.roundToInt(), finger.y.roundToInt()); isOpen = true }
    fun close() { isOpen = false }
}

/** Goes into the same Box as what's clicked. */
@Composable fun BoxScope.HeldMenu(held: Held, items: @Composable ColumnScope.(() -> Unit) -> Unit) {
    val spot = held.spot ?: return
    Box(Modifier.align(AbsoluteAlignment.TopLeft).absoluteOffset { spot }.size(1.dp)) { GlassMenu(held.isOpen, held::close, DpOffset(1.dp, 1.dp)) { items(held::close) } }
}

/** Opens a menu with the right button. */
fun Modifier.rightClick(held: Held, open: () -> Unit = held::open): Modifier = pointerInput(held) {
    awaitEachGesture {
        // The innermost one that has a menu gets it.
        val event = awaitPointerEvent(PointerEventPass.Main)
        if (event.type != PointerEventType.Press || !event.buttons.isSecondaryPressed || event.changes.any { it.isConsumed }) return@awaitEachGesture
        event.changes.forEach { it.consume() }
        held.finger = event.changes.first().position
        open()
    }
}

/** Many people click twice on everything. Here the first click does it already, and the second one isn't meant for whatever came up under the mouse in the meantime. */
internal object Clicks {
    /** What the mouse did, with the time when it did it: that the app was busy in between doesn't matter. */
    private val now get() = java.awt.EventQueue.getCurrentEvent() as? java.awt.event.MouseEvent
    private var opened = 0L
    fun opens() { opened = now?.`when` ?: 0L }
    /** Windows counts, with its owner's own idea of how fast a double click is. */
    fun isSecond() = now?.let { it.clickCount > 1 && it.`when` - opened < 900 } == true
}

/** Gets a pane under the mouse ([lights], for rows) or a little lighter, and opens a menu with the right button. */
fun Modifier.tapOrHold(held: Held, scale: Float = 0.945f, lights: Boolean = false, onTap: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val on = hovered || held.isOpen || focused && Keys.isWalking
    val down = animateFloatAsState(if (pressed) 1f else 0f, if (pressed) tween(80) else Motion.bouncy(), label = "press")
    val light = animateFloatAsState(if (on) 1f else 0f, tween(if (on) 70 else 200), label = "hover")
    rightClick(held)
        .graphicsLayer { val size = 1f - (1f - (if (lights) 0.994f else scale)) * down.value; scaleX = size; scaleY = size; if (!lights && light.value > 0.01f) colorFilter = lit(light.value * 0.6f) }
        .drawBehind { if (lights) rowLight(light.value, down.value) }
        .clickable(source, null, role = Role.Button) { Clicks.opens(); onTap() }
}

/** The pane under a row. */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.rowLight(light: Float, down: Float, from: Float = 0f) {
    val part = maxOf(light * 0.075f, 0.12f * down.coerceIn(0f, 1f), from)
    if (part <= 0.004f) return
    val x = 8.dp.toPx()
    drawRoundRect(Color.White, Offset(-x, 0f), Size(size.width + 2 * x, size.height), CornerRadius(10.dp.toPx()), alpha = part)
}

/** Rows aren't pushed aside with a mouse: that's what the right button and dragging are for. */
@Stable class Swipe
@Composable fun rememberSwipe() = remember { Swipe() }
@Suppress("UNUSED_PARAMETER") @Composable fun Modifier.swipes(swipe: Swipe, tune: Tune): Modifier = this
@Suppress("UNUSED_PARAMETER", "UnusedReceiverParameter") @Composable fun BoxScope.SwipeSigns(swipe: Swipe) {}

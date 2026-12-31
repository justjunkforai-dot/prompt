package com.transformer.anyformat.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.music.Tune
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Answers where something is on the screen, but only when it's asked: nothing is noted while lists scroll. */
@Stable class Place { internal var node: PlaceNode? = null; fun inWindow(at: Offset): Offset? = node?.takeIf { it.isAttached }?.requireLayoutCoordinates()?.takeIf { it.isAttached }?.localToWindow(at) }
internal class PlaceNode(var place: Place) : Modifier.Node() { override fun onAttach() { place.node = this }; override fun onDetach() { if (place.node == this) place.node = null } }
private data class PlaceElement(val place: Place) : ModifierNodeElement<PlaceNode>() {
    override fun create() = PlaceNode(place)
    override fun update(node: PlaceNode) { node.place = place; place.node = node }
}
fun Modifier.knows(place: Place): Modifier = this then PlaceElement(place)

/** A menu that comes out where the finger is. */
@Stable class Held {
    var finger = Offset.Zero
    var isOpen by mutableStateOf(false)
    var spot by mutableStateOf<IntOffset?>(null); private set
    fun open() { spot = IntOffset(finger.x.roundToInt(), finger.y.roundToInt()); isOpen = true }
    fun close() { isOpen = false }
}
/** Goes into the same Box as what's held. */
@Composable fun BoxScope.HeldMenu(held: Held, items: @Composable ColumnScope.(() -> Unit) -> Unit) {
    val spot = held.spot ?: return
    Box(Modifier.align(AbsoluteAlignment.TopLeft).absoluteOffset { spot }.size(1.dp)) { GlassMenu(held.isOpen, held::close, DpOffset(0.dp, 6.dp)) { items(held::close) } }
}

/** Gives way under the finger, and opens a menu when it's held. [lights] is for rows: they get a pane while they're touched. */
fun Modifier.tapOrHold(held: Held, scale: Float = 0.945f, lights: Boolean = false, onTap: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val down = animateFloatAsState(if (pressed) 1f else 0f, if (pressed) tween(120) else Motion.bouncy(), label = "press")
    pointerInput(held) { awaitEachGesture { held.finger = awaitFirstDown(requireUnconsumed = false, PointerEventPass.Initial).position } }
        .graphicsLayer { val size = 1f - (1f - scale) * down.value; scaleX = size; scaleY = size; if (!lights) alpha = 1f - 0.22f * down.value }
        .drawBehind {
            if (!lights || down.value <= 0.01f) return@drawBehind
            val x = 7.dp.toPx(); val y = 1.dp.toPx()
            drawRoundRect(Color.White, Offset(-x, -y), Size(size.width + 2 * x, size.height + 2 * y), CornerRadius(12.dp.toPx()), alpha = 0.09f * down.value.coerceIn(0f, 1f))
        }
        .combinedClickable(source, null, role = Role.Button, onLongClickLabel = "More", onLongClick = { Feel.hold(); held.open() }, onClick = onTap)
}

/** A row that's pushed aside: to the right it plays next, to the left it goes to the end of the queue. */
@Stable class Swipe {
    internal val back = Animatable(0f)
    internal var x by mutableFloatStateOf(0f)
    internal var isActive by mutableStateOf(false)
    /** Far enough that letting go does it. */
    internal var isFar by mutableStateOf(false)
    internal val place = Place()
    internal var finger = Offset.Zero
}
@Composable fun rememberSwipe() = remember { Swipe() }

@Composable fun Modifier.swipes(swipe: Swipe, tune: Tune): Modifier {
    val scope = rememberCoroutineScope()
    val far = with(LocalDensity.current) { 72.dp.toPx() }
    val state = rememberDraggableState { delta ->
        swipe.finger += Offset(delta, 0f)
        // Past the point there's nothing more to win, so it gets heavier.
        swipe.x += if (swipe.isFar && delta * swipe.x > 0) delta * 0.35f else delta
        if (abs(swipe.x) > far != swipe.isFar) { swipe.isFar = !swipe.isFar; if (swipe.isFar) Feel.tick() }
    }
    return knows(swipe.place).draggable(state, Orientation.Horizontal, onDragStarted = { swipe.finger = it; swipe.x = swipe.back.value; swipe.isActive = true }, onDragStopped = {
        val from = swipe.place.inWindow(swipe.finger)
        if (swipe.isFar) { if (swipe.x > 0) Put.next(listOf(tune), from) else Put.last(listOf(tune), from) }
        scope.launch {
            swipe.back.snapTo(swipe.x)
            swipe.back.animateTo(0f, spring(0.78f, 420f)) { swipe.x = value }
            swipe.isActive = false
        }
        swipe.isFar = false
    }).graphicsLayer { translationX = swipe.x }
}

/** What's behind the row while it's pushed aside. */
@Composable fun BoxScope.SwipeSigns(swipe: Swipe) {
    if (!swipe.isActive) return
    val ready = animateFloatAsState(if (swipe.isFar) 1f else 0f, Motion.bouncy(), label = "ready")
    for (left in listOf(true, false)) Box(Modifier.align(if (left) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight).padding(horizontal = 10.dp).graphicsLayer {
        val part = ((if (left) swipe.x else -swipe.x) / 72.dp.toPx()).coerceIn(0f, 1f)
        alpha = part
        val size = 0.6f + 0.28f * part + 0.18f * ready.value
        scaleX = size; scaleY = size
    }.size(42.dp).background(Color.White.copy(0.16f), CircleShape), androidx.compose.ui.Alignment.Center) {
        Box(Modifier.size(42.dp).graphicsLayer { alpha = ready.value.coerceIn(0f, 1f) }.background(Theme.silver, CircleShape))
        Icon(if (left) Icons.AutoMirrored.Rounded.PlaylistPlay else Icons.AutoMirrored.Rounded.PlaylistAdd, null, Modifier.size(24.dp), if (swipe.isFar) Color.Black else Color.White)
    }
}

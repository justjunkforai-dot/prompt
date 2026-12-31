package com.transformer.anyformat.ui

import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

// Real fingers aren't robots: they're round and heavy, come down beside the middle, and roll a little while they lift off.

/** What's smaller than a fingertip answers a little around itself, too; between two of them the nearer one does. Every window needs this for itself. */
@Composable fun Fingers(content: @Composable () -> Unit) {
    val usual = LocalViewConfiguration.current
    CompositionLocalProvider(LocalViewConfiguration provides remember(usual) { usual as? ForFingers ?: ForFingers(usual) }, content = content)
}
private class ForFingers(usual: ViewConfiguration) : ViewConfiguration by usual { override val minimumTouchTargetSize get() = DpSize(56.dp, 56.dp) }

/**
 * For bars that float over a list. Without it the list takes every touch that isn't exactly on a button, because it lies right under the
 * finger and the button only next to it.
 */
fun Modifier.shield(): Modifier = this then Shield
private data object Shield : ModifierNodeElement<Shield.Node>() {
    class Node : Modifier.Node(), PointerInputModifierNode {
        override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {}
        override fun onCancelPointerInput() {}
    }
    override fun create() = Node()
    override fun update(node: Node) {}
    override fun InspectorInfo.inspectableProperties() { name = "shield" }
}
/** A shield keeps taps away from [list], but it can still be pushed from there. */
@Composable internal fun Modifier.pushes(list: ScrollableState?): Modifier {
    if (list == null) return this
    val glide = ScrollableDefaults.flingBehavior()
    return draggable(rememberDraggableState { list.dispatchRawDelta(-it) }, Orientation.Vertical, onDragStarted = { list.stopScroll() }, onDragStopped = { speed -> list.scroll { with(glide) { performFling(-speed) } } })
}

/**
 * Makes something answer to a finger. Everything in the app that can be tapped goes through here.
 *
 * Whatever shrinks or moves while it's pressed must come after this in the chain: otherwise the place that answers shrinks along with it,
 * away from under the finger. And a finger that ends up a little beside it still meant it, as long as nothing else (a list, a slider) went
 * along with it. Compose's own clickable forgets a tap when the finger crosses the edge by the width of a hair.
 */
fun Modifier.press(
    source: MutableInteractionSource? = null, enabled: Boolean = true, label: String? = null, role: Role? = Role.Button,
    holdLabel: String? = "More", feels: Boolean = true, onHold: (() -> Unit)? = null, onTap: () -> Unit,
): Modifier = composed {
    val finger = remember { Finger() }
    val touch = if (onHold == null) Modifier.clickable(source, null, enabled, label, role, onTap)
    else Modifier.combinedClickable(source, null, enabled, label, role, holdLabel, { finger.isMine = false; onHold() }, null, feels, onTap)
    this then Outer(finger, enabled, onHold != null, onTap) then touch then Inner(finger)
}

private class Finger {
    /** It came down here, and nobody has taken it since. */
    var isMine = false
    /** Something smaller in here has it, like the three dots in a row. */
    var isInner = false
    var began = 0L
}

/** The parent of whatever listens: it hears of everything first, and at the end once more. */
private data class Outer(val finger: Finger, val enabled: Boolean, val holds: Boolean, val tap: () -> Unit) : ModifierNodeElement<Outer.Node>() {
    class Node(var finger: Finger, var enabled: Boolean, var holds: Boolean, var tap: () -> Unit) : Modifier.Node(), PointerInputModifierNode, CompositionLocalConsumerModifierNode {
        override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
            val change = pointerEvent.changes.singleOrNull()
            if (change == null || change.type != PointerType.Touch) { finger.isMine = false; return }
            // A list that's still running stops when it's touched. That's no tap.
            if (pass == PointerEventPass.Initial && change.changedToDownIgnoreConsumed()) { finger.isMine = !change.isConsumed; finger.isInner = false; finger.began = change.uptimeMillis }
            if (pass != PointerEventPass.Final || !finger.isMine || change.changedToDownIgnoreConsumed()) return
            // Either it was a tap and is done, or something else goes along with the finger.
            if (change.isConsumed) { finger.isMine = false; return }
            if (!change.changedToUpIgnoreConsumed()) return
            finger.isMine = false
            // Whoever held it that long wanted something else.
            if (holds && change.uptimeMillis - finger.began >= currentValueOf(LocalViewConfiguration).longPressTimeoutMillis) return
            val beyond = with(requireDensity()) { 14.dp.toPx() }
            val at = change.position
            if (enabled && !finger.isInner && at.x > -beyond && at.y > -beyond && at.x < bounds.width + beyond && at.y < bounds.height + beyond) { change.consume(); TouchLog.saved(); tap() }
        }
        override fun onCancelPointerInput() { finger.isMine = false }
    }
    override fun create() = Node(finger, enabled, holds, tap)
    override fun update(node: Node) { node.finger = finger; node.enabled = enabled; node.holds = holds; node.tap = tap }
    override fun InspectorInfo.inspectableProperties() { name = "press" }
}

/** The child of whatever listens: what's taken already when it gets here on its way up was taken by something smaller. */
private data class Inner(val finger: Finger) : ModifierNodeElement<Inner.Node>() {
    class Node(var finger: Finger) : Modifier.Node(), PointerInputModifierNode {
        override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
            if (pass == PointerEventPass.Main && pointerEvent.changes.any { it.changedToDownIgnoreConsumed() && it.isConsumed }) finger.isInner = true
        }
        override fun onCancelPointerInput() {}
    }
    override fun create() = Node(finger)
    override fun update(node: Node) { node.finger = finger }
    override fun InspectorInfo.inspectableProperties() { name = "pressed" }
}

package com.transformer.anyformat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.pc.Desk
import com.transformer.anyformat.pc.Shell
import com.transformer.anyformat.pc.WindowButtons
import com.transformer.anyformat.pc.rememberShellBar
import java.awt.MouseInfo

/** The window's own edge: there's no bar with a title, the app goes up to the very top. */
object Frame {
    /** The room for the three buttons in the corner. */
    val CAPTIONS = 132.dp
    var window by mutableStateOf<java.awt.Frame?>(null)
    var isBig by mutableStateOf(false)
    var isFront by mutableStateOf(true)
    var close: () -> Unit = {}
    fun minimize() { window?.let { it.extendedState = it.extendedState or java.awt.Frame.ICONIFIED } }
    fun toggle() { val w = window ?: return; w.extendedState = if (w.extendedState and java.awt.Frame.MAXIMIZED_BOTH == java.awt.Frame.MAXIMIZED_BOTH) java.awt.Frame.NORMAL else java.awt.Frame.MAXIMIZED_BOTH }
    /** Windows itself takes the window along, with everything that belongs to it: snapping, shaking, other screens. False when it can't. */
    var grab: () -> Boolean = { false }
}

/** Waits until the mouse takes along what it holds. A plain click isn't that: Windows would go on carrying the window when the button is up again by the time it hears of it. */
internal suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.isPulled(first: androidx.compose.ui.input.pointer.PointerInputChange): Boolean {
    while (true) { val now = awaitPointerEvent().changes.first(); if (!now.pressed) return false; if ((now.position - first.position).getDistance() > 3 * density) return true }
}

/**
 * Empty places up there move the window, and two quick clicks make it as big as the screen. The wheel still turns what lies underneath.
 * A strip that lies [over] something keeps every click: nobody can see what has scrolled away under it. Something with buttons in it gets only what they leave.
 */
fun Modifier.movesWindow(over: Boolean = false): Modifier = this then Mover(over)
private data class Mover(val over: Boolean) : ModifierNodeElement<Mover.Node>() {
    class Node(var over: Boolean) : DelegatingNode(), PointerInputModifierNode {
        private val inner = delegate(SuspendingPointerInputModifierNode { moves { over } })
        override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) = inner.onPointerEvent(pointerEvent, pass, bounds)
        override fun onCancelPointerInput() = inner.onCancelPointerInput()
        override fun sharePointerInputWithSiblings() = true
    }
    override fun create() = Node(over)
    override fun update(node: Node) { node.over = over }
    override fun InspectorInfo.inspectableProperties() { name = "movesWindow" }
}
private suspend fun PointerInputScope.moves(over: () -> Boolean) {
    var last = 0L
    awaitEachGesture {
        // What shares a click with its neighbours is asked like a parent: on the way down first, on the way up last.
        val first = awaitFirstDown(pass = if (over()) PointerEventPass.Initial else PointerEventPass.Main)
        if (over()) first.consume()
        if (!currentEvent.buttons.isPrimaryPressed || Desk.isFull) return@awaitEachGesture
        val window = Frame.window ?: return@awaitEachGesture
        if (first.uptimeMillis - last < 400) { last = 0; Frame.toggle(); return@awaitEachGesture }
        last = first.uptimeMillis
        if (!isPulled(first)) return@awaitEachGesture
        last = 0
        if (Frame.grab()) return@awaitEachGesture
        val from = window.location; val mouse = MouseInfo.getPointerInfo()?.location ?: return@awaitEachGesture
        while (true) {
            val change = awaitPointerEvent().changes.first()
            if (!change.pressed) break
            val now = MouseInfo.getPointerInfo()?.location ?: break
            if (!Frame.isBig) window.setLocation(from.x + now.x - mouse.x, from.y + now.y - mouse.y)
        }
    }
}

private enum class CaptionCaption(val says: String) { small("Minimize"), big("Maximize"), away("Close") }

/** Minimize, maximize, close: as thin and as quiet as Windows 11 draws them. */
@Composable internal fun Captions(modifier: Modifier = Modifier) {
    if (Desk.isFull) return
    val window = Frame.window
    // Windows itself knows where they are: it shows its layouts over the middle one.
    if (Shell.isThere && window != null) WindowButtons(rememberShellBar(window), Frame.close, modifier.height(34.dp), width = 44.dp) else Drawn(modifier)
}
@Composable private fun Drawn(modifier: Modifier) = Row(modifier.height(34.dp)) {
    for (one in CaptionCaption.entries) {
        val source = remember { MutableInteractionSource() }
        val hovered by source.collectIsHoveredAsState()
        Box(Modifier.size(44.dp, 34.dp).background(if (!hovered) Color.Transparent else if (one == CaptionCaption.away) Color(0xFFC42B1C) else Color.White.copy(0.10f)).clickable(source, null) {
            when (one) { CaptionCaption.small -> Frame.minimize(); CaptionCaption.big -> Frame.toggle(); CaptionCaption.away -> Frame.close() }
        }.semantics { contentDescription = if (one == CaptionCaption.big && Frame.isBig) "Restore" else one.says }, Alignment.Center) {
            Spacer(Modifier.size(10.dp).drawBehind {
                val ink = Color.White.copy(if (Frame.isFront || hovered) 0.92f else 0.45f); val line = 1.dp.toPx(); val half = line / 2
                when (one) {
                    CaptionCaption.small -> drawLine(ink, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), line)
                    CaptionCaption.big -> if (!Frame.isBig) drawRoundRect(ink, Offset(half, half), Size(size.width - line, size.height - line), CornerRadius(1.6.dp.toPx()), Stroke(line)) else {
                        val small = size.width * 0.78f; val rest = size.width - small
                        drawRoundRect(ink, Offset(half, rest + half), Size(small - line, small - line), CornerRadius(1.6.dp.toPx()), Stroke(line))
                        drawLine(ink, Offset(rest, half), Offset(size.width - half, half), line); drawLine(ink, Offset(size.width - half, half), Offset(size.width - half, small), line)
                    }
                    CaptionCaption.away -> { drawLine(ink, Offset.Zero, Offset(size.width, size.height), line); drawLine(ink, Offset(size.width, 0f), Offset(0f, size.height), line) }
                }
            })
        }
    }
}

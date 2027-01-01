package com.transformer.anyformat.pc

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * A title bar drawn by the app that behaves like Windows' own: moving, snapping, a double click, the layouts over the maximize button, the menu on a right click.
 * Windows has to know what's where, so the parts say so with [titleBar], [barButton] and, for everything else in it that can be clicked, [barHole].
 * The window itself stays a normal one ("undecorated" would take away its shadow, its corners and snapping).
 */
class ShellBar internal constructor(val window: ShellWindow) {
    enum class Button { Minimize, Maximize, Close }
    internal enum class Kind { Bar, Minimize, Maximize, Close, Hole }
    internal var resizable = true
    /** The button under the mouse, and the one it holds. Windows says so itself, see window.cpp. */
    internal var over by mutableStateOf<Button?>(null); private set
    internal var down by mutableStateOf<Button?>(null); private set
    /** What the buttons do. The last ones that came are on top. */
    internal val clicks = ArrayList<(Button) -> Unit>()
    internal fun touched(what: Int) {
        fun one(shift: Int) = Button.entries.getOrNull((what shr shift and 15) - 1)
        over = one(0); down = one(4)
        if (what shr 12 and 1 != 0) presses++
        one(8)?.let { clicks.lastOrNull()?.invoke(it) }
    }
    private val areas = LinkedHashMap<Any, Pair<Kind, Rect>>()
    internal fun put(who: Any, kind: Kind, where: Rect) { areas[who] = kind to where; tell() }
    internal fun drop(who: Any) { if (areas.remove(who) != null) tell() }
    /** Also takes away the bar of Windows, even before there are any buttons. */
    internal fun tell() {
        fun real(r: Rect) = java.awt.Rectangle(r.left.roundToInt(), r.top.roundToInt(), r.width.roundToInt(), r.height.roundToInt())
        fun one(kind: Kind) = areas.values.lastOrNull { it.first == kind && !it.second.isEmpty }?.let { real(it.second) }
        // At least one dot: with none Windows would draw its own again.
        val height = areas.values.filter { it.first == Kind.Bar }.maxOfOrNull { it.second.bottom.roundToInt() }?.coerceAtLeast(1) ?: 1
        window.bar(height, listOf(one(Kind.Minimize), one(Kind.Maximize), one(Kind.Close)), areas.values.filter { it.first == Kind.Hole && !it.second.isEmpty }.map { real(it.second) }, resizable)
    }
    companion object {
        /** Counts what's pressed in title bars. The app doesn't hear of it otherwise, and an open menu has to go. */
        var presses by mutableIntStateOf(0); private set
    }
}
/** One for each window: when a page over another one goes away with its buttons, those below are still known. */
@Composable fun rememberShellBar(window: java.awt.Window, resizable: Boolean = true): ShellBar = remember(window, resizable) { ShellWindow.of(window).bar.also { it.resizable = resizable } }

/** The strip at the top that moves the window. It counts from the top edge down to the lower edge of this. */
fun Modifier.titleBar(bar: ShellBar): Modifier = this then AreaElement(bar, ShellBar.Kind.Bar)
/** Something in the title bar that wants its own clicks: a button, the search field. */
fun Modifier.barHole(bar: ShellBar): Modifier = this then AreaElement(bar, ShellBar.Kind.Hole)
/** One of the three buttons of a window. It lights up and is clicked like every other, and Windows shows its layouts over the one in the middle. */
fun Modifier.barButton(bar: ShellBar, which: ShellBar.Button): Modifier = this then AreaElement(bar, when (which) { ShellBar.Button.Minimize -> ShellBar.Kind.Minimize; ShellBar.Button.Maximize -> ShellBar.Kind.Maximize; ShellBar.Button.Close -> ShellBar.Kind.Close })

private data class AreaElement(val bar: ShellBar, val kind: ShellBar.Kind) : ModifierNodeElement<AreaNode>() {
    override fun create() = AreaNode(bar, kind)
    override fun update(node: AreaNode) { if (node.bar !== bar || node.kind != kind) { node.bar.drop(node); node.bar = bar; node.kind = kind; node.last?.let { bar.put(node, kind, it) } } }
}
private class AreaNode(var bar: ShellBar, var kind: ShellBar.Kind) : Modifier.Node(), GlobalPositionAwareModifierNode {
    var last: Rect? = null
    override fun onGloballyPositioned(coordinates: LayoutCoordinates) { val now = coordinates.boundsInWindow(); if (now != last) { last = now; bar.put(this, kind, now) } }
    override fun onDetach() { last = null; bar.drop(this) }
}

/** The three buttons as Windows 11 draws them. [colour] is that of the lines; [close] ends the app or hides it, whatever the app wants. */
@Composable fun WindowButtons(bar: ShellBar, close: () -> Unit, modifier: Modifier = Modifier, colour: Color = Color.White, width: Dp = 46.dp) {
    val window = bar.window
    val leave by rememberUpdatedState(close)
    val act = remember(window) { { which: ShellBar.Button -> when (which) { ShellBar.Button.Minimize -> window.minimize(); ShellBar.Button.Maximize -> window.maximize(); ShellBar.Button.Close -> leave() } } }
    DisposableEffect(bar, act) { bar.clicks += act; onDispose { bar.clicks -= act } }
    Row(modifier) {
        for (which in ShellBar.Button.entries) {
            val over = bar.over == which && (bar.down == null || bar.down == which); val down = over && bar.down == which
            val isClose = which == ShellBar.Button.Close
            val lit = if (isClose) Color(0xFFC42B1C) else colour
            val ground by animateColorAsState(lit.copy(alpha = if (isClose) (if (down) 0.9f else if (over) 1f else 0f) else if (down) 0.06f else if (over) 0.1f else 0f), tween(if (over) 0 else 120))
            val line = (if (isClose && (over || down)) Color.White else colour).let { if (window.isActive || over) it else it.copy(alpha = 0.45f) }
            val name = when (which) { ShellBar.Button.Minimize -> "Minimize"; ShellBar.Button.Maximize -> if (window.isMaximized) "Restore" else "Maximize"; ShellBar.Button.Close -> "Close" }
            Box(
                Modifier.barButton(bar, which).width(width).fillMaxHeight().background(ground)
                    // For those who use the app without a mouse: the clicks come from Windows.
                    .semantics { contentDescription = name; role = Role.Button; onClick { act(which); true } },
                Alignment.Center,
            ) { val big = window.isMaximized; Canvas(Modifier.size(10.dp)) { glyph(which, big, line) } }
        }
    }
}
/** Lines that hit the dots of the screen exactly, so they're as sharp as Windows' own. */
private fun DrawScope.glyph(which: ShellBar.Button, big: Boolean, colour: Color) {
    val w = floor(1.dp.toPx()).coerceAtLeast(1f); val s = floor(size.width); val h = w / 2; val stroke = Stroke(w); val round = CornerRadius(1.5.dp.toPx())
    when (which) {
        ShellBar.Button.Minimize -> { val y = floor(s / 2) + h; drawLine(colour, Offset(0f, y), Offset(s, y), w) }
        ShellBar.Button.Maximize -> if (!big) drawRoundRect(colour, Offset(h, h), Size(s - w, s - w), round, stroke) else {
            val off = floor(2.dp.toPx())
            drawRoundRect(colour, Offset(h, off + h), Size(s - off - w, s - off - w), round, stroke)
            // The window behind it: only the part that sticks out.
            drawLine(colour, Offset(off + round.x, h), Offset(s - round.x, h), w); drawLine(colour, Offset(s - h, round.x), Offset(s - h, s - off - round.x), w)
            drawArc(colour, 270f, 90f, false, Offset(s - 2 * round.x - h, h), Size(2 * round.x, 2 * round.x), style = stroke)
        }
        ShellBar.Button.Close -> { drawLine(colour, Offset(h, h), Offset(s - h, s - h), w); drawLine(colour, Offset(s - h, h), Offset(h, s - h), w) }
    }
}

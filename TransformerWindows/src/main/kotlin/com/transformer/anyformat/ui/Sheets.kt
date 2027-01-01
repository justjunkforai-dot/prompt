package com.transformer.anyformat.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.transformer.anyformat.pc.ShellBar
import kotlinx.coroutines.launch

/** How many panels and menus can be seen, and how many of them still want keys: what's on its way out doesn't. */
object Sheets {
    var open by mutableIntStateOf(0); var menus by mutableIntStateOf(0)
    /** What has the keys at the moment. Whoever has been told to close is out at once: the next key may come before the next picture. */
    internal class Asker { var isOver = false }
    internal val askers = ArrayList<Asker>()
    val wants: Int get() = askers.count { !it.isOver }
}

/** Counts while [on], or until it's told that it's over. */
@Composable internal fun wantsKeys(on: Boolean): Sheets.Asker {
    val me = remember(on) { Sheets.Asker() }
    DisposableEffect(me) { if (on) Sheets.askers += me; onDispose { Sheets.askers -= me } }
    return me
}

private val dark = Color(0xFF141518)

/** A pane of its own over the window, for as long as [close] hasn't been called. */
@Composable private fun Floating(close: () -> Unit, wide: Dp, modifier: Modifier = Modifier, enter: (() -> Unit)? = null, content: @Composable ColumnScope.(leave: () -> Unit) -> Unit) {
    val here = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var isLeaving by remember { mutableStateOf(false) }
    val keys = wantsKeys(!isLeaving)
    val leave = { if (!isLeaving) { isLeaving = true; keys.isOver = true; scope.launch { here.animateTo(0f, tween(130)); close() } }; Unit }
    DisposableEffect(Unit) { Sheets.open++; onDispose { Sheets.open-- } }
    LaunchedEffect(Unit) { if (!isLeaving) here.animateTo(1f, Motion.snappy()) }
    // Somebody comes in through a door: make room.
    val way = Doors.way
    LaunchedEffect(way) { if (way?.isPlace == true) leave() }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val shape = RoundedCornerShape(24.dp)
    Dialog(leave, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, scrimColor = Color.Transparent, animateTransition = false)) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = here.value.coerceIn(0f, 1f) }.background(Color.Black.copy(0.46f)).clickable(null, null) { if (!Clicks.isSecond()) leave() }, Alignment.Center) {
            Column(modifier.padding(horizontal = 24.dp, vertical = 44.dp).widthIn(max = wide).graphicsLayer { val size = 0.94f + 0.06f * here.value; scaleX = size; scaleY = size; translationY = (1 - here.value) * 14.dp.toPx() }
                .dropShadow(shape, Shadow(60.dp, Color.Black, offset = DpOffset(0.dp, 24.dp), alpha = 0.55f)).glass(24.dp, smoked = true).background(dark.copy(0.35f)).clickable(null, null) {}
                .onKeyEvent { if (enter != null && it.type == KeyEventType.KeyDown && (it.key == Key.Enter || it.key == Key.NumPadEnter)) { if (!isLeaving) { enter(); leave() }; true } else false }
                .focusRequester(focus).focusable()) { content(leave) }
        }
    }
}

/** A panel over the app. [close] is called when it's gone. */
@Composable fun Sheet(close: () -> Unit, title: String? = null, tall: Boolean = true, trailing: @Composable RowScope.() -> Unit = {}, wide: Dp = 600.dp, content: @Composable ColumnScope.() -> Unit) = Floating(close, wide) { leave ->
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 14.dp, top = 14.dp, bottom = 6.dp).heightIn(min = 40.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Text(title ?: "", Modifier.weight(1f).semantics { heading() }, style = Type.title2, maxLines = 1)
        trailing()
        IconTap(Icons.Rounded.Close, "Close", size = 20.dp, room = 38.dp, tint = Theme.second, onTap = leave)
    }
    content()
}

/** For content with a header of its own. */
@Composable internal fun BareSheet(close: () -> Unit, content: @Composable ColumnScope.(leave: () -> Unit) -> Unit) = Floating(close, 640.dp, content = content)

/** On a phone this is for the robot that walks through the app. */
fun Modifier.named(): Modifier = this

private class MenuPlace(private val offset: IntOffset, private val edge: Int, private val from: (TransformOrigin) -> Unit) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        // [edge] is the room for the shadow around the pane.
        val wide = popupContentSize.width - 2 * edge; val high = popupContentSize.height - 2 * edge
        val rest = 8
        val right = anchorBounds.left + offset.x + wide + rest <= windowSize.width || anchorBounds.right - wide < rest
        val x = (if (right) anchorBounds.left + offset.x else anchorBounds.right - wide).coerceIn(rest, maxOf(rest, windowSize.width - wide - rest))
        val below = anchorBounds.bottom + offset.y + high + rest <= windowSize.height || anchorBounds.top - offset.y - high < rest
        val y = (if (below) anchorBounds.bottom + offset.y else anchorBounds.top - offset.y - high).coerceIn(rest, maxOf(rest, windowSize.height - high - rest))
        from(TransformOrigin(if (right) 0f else 1f, if (below) 0f else 1f))
        return IntOffset(x - edge, y - edge)
    }
}

/** A menu that drops out of whatever it's written next to: put both into one Box. */
@Composable fun GlassMenu(open: Boolean, close: () -> Unit, offset: DpOffset = DpOffset(0.dp, 4.dp), content: @Composable ColumnScope.() -> Unit) {
    val here = remember { Animatable(0f) }
    var isThere by remember { mutableStateOf(open) }
    if (open) isThere = true
    LaunchedEffect(open) { if (open) here.animateTo(1f, Motion.snappy()) else { here.animateTo(0f, tween(110)); isThere = false } }
    if (!isThere) return
    DisposableEffect(Unit) { Sheets.menus++; onDispose { Sheets.menus-- } }
    val keys = wantsKeys(open)
    // A press on the title bar closes it, as everywhere in Windows.
    val presses = ShellBar.presses; val before = remember(open) { presses }
    LaunchedEffect(presses) { if (open && presses != before) { keys.isOver = true; close() } }
    val density = LocalDensity.current
    var origin by remember { mutableStateOf(TransformOrigin(0f, 0f)) }
    val room = 28.dp
    val place = remember(offset, density) { with(density) { MenuPlace(IntOffset(offset.x.roundToPx(), offset.y.roundToPx()), room.roundToPx()) { origin = it } } }
    val shape = RoundedCornerShape(15.dp)
    // While it fades, clicks and keys are for what's behind it again.
    Popup(place, { keys.isOver = true; close() }, PopupProperties(focusable = open)) {
        val focus = LocalFocusManager.current
        val scroll: ScrollState = rememberScrollState()
        Box(Modifier.graphicsLayer {
            alpha = here.value.coerceIn(0f, 1f)
            val size = 0.9f + 0.1f * here.value
            val edge = room.toPx()
            scaleX = size; scaleY = size
            if (this.size.width > 0) transformOrigin = TransformOrigin((edge + origin.pivotFractionX * (this.size.width - 2 * edge)) / this.size.width, (edge + origin.pivotFractionY * (this.size.height - 2 * edge)) / this.size.height)
        }.onPreviewKeyEvent {
            if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (it.key) { Key.DirectionDown -> { Keys.isWalking = true; focus.moveFocus(FocusDirection.Next) }; Key.DirectionUp -> { Keys.isWalking = true; focus.moveFocus(FocusDirection.Previous) }; else -> false }
        }.padding(room)) {
            Column(Modifier.dropShadow(shape, Shadow(26.dp, Color.Black, offset = DpOffset(0.dp, 10.dp), alpha = 0.5f)).glass(15.dp, smoked = true).background(dark.copy(0.25f)).width(IntrinsicSize.Max).widthIn(min = 216.dp, max = 330.dp).verticalScroll(scroll).padding(5.dp), content = content)
        }
    }
}

@Composable fun MenuItem(text: String, icon: ImageVector? = null, about: String? = null, chosen: Boolean = false, danger: Boolean = false, enabled: Boolean = true, more: Boolean = false, onTap: () -> Unit) {
    val color = if (danger) Color(0xFFFF7A7A) else Color.White
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    Row(Modifier.graphicsLayer { alpha = if (enabled) 1f else 0.38f }.clickable(source, null, enabled, role = Role.Button, onClick = onTap).fillMaxWidth()
        .background(if (enabled && (hovered || focused && Keys.isWalking)) color.copy(0.13f) else Color.Transparent, RoundedCornerShape(10.dp)).heightIn(min = 36.dp).padding(horizontal = 11.dp, vertical = 6.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
        icon?.let { Icon(it, null, Modifier.size(18.dp), color.copy(0.86f)) }
        Column(Modifier.weight(1f)) {
            Text(text, style = Type.subheadline.copy(fontWeight = FontWeight.Medium), color = color, maxLines = 2)
            about?.let { Text(it, style = Type.caption, color = Theme.second) }
        }
        if (chosen) Icon(Icons.Rounded.Check, "Chosen", Modifier.size(18.dp), color)
        if (more) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), Theme.second)
    }
}

@Composable fun MenuLine() = Box(Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 4.dp).height(0.7.dp).background(Color.White.copy(0.10f)))

/** A question in the middle of the window. The last button is the way out; Enter takes the first. */
@Composable fun Alert(title: String, text: String? = null, close: () -> Unit, content: @Composable (ColumnScope.() -> Unit)? = null, buttons: List<AlertButton> = listOf(AlertButton("OK"))) {
    val first = buttons.firstOrNull { it.strong && it.enabled } ?: buttons.singleOrNull()
    // While it fades away, a second click doesn't do everything a second time.
    var isOver by remember { mutableStateOf(false) }
    Floating(close, 400.dp, enter = first?.let { { it.onTap() } }) { leave ->
        Column(Modifier.padding(24.dp), Arrangement.spacedBy(8.dp)) {
            Text(title, style = Type.title3)
            text?.let { Text(it, style = Type.subheadline, color = Theme.second) }
            content?.invoke(this)
            val word: @Composable (AlertButton, Modifier) -> Unit = { button, room ->
                Box(room.tap(button.enabled) { if (!isOver) { isOver = true; leave(); button.onTap() } }.then(if (button.strong) Modifier.background(Theme.silver, RoundedCornerShape(12.dp)) else Modifier.pane(12.dp)).heightIn(min = 38.dp).padding(horizontal = 18.dp, vertical = 8.dp), Alignment.Center) {
                    Text(button.text, style = Type.subheadline.copy(fontWeight = FontWeight.SemiBold), color = if (button.danger) Color(0xFFFF7A7A) else if (button.strong) Color.Black else Color.White, textAlign = TextAlign.Center)
                }
            }
            // Next to each other as long as there's room, with the one that matters on the right.
            if (buttons.size <= 2 && buttons.sumOf { it.text.length } < 34) Row(Modifier.padding(top = 12.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End)) { for (button in buttons.reversed()) word(button, Modifier) }
            else Column(Modifier.padding(top = 12.dp).fillMaxWidth(), Arrangement.spacedBy(7.dp)) { for (button in buttons) word(button, Modifier.fillMaxWidth()) }
        }
    }
}

data class AlertButton(val text: String, val strong: Boolean = false, val danger: Boolean = false, val enabled: Boolean = true, val onTap: () -> Unit = {})

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.transformer.anyformat.ui

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.PopupProperties

/** How many sheets are up. */
object Sheets { var open by mutableIntStateOf(0) }

/** What slides up over the app. [close] is called when it's gone. A tall one takes the whole height at once. */
@Composable fun Sheet(close: () -> Unit, title: String? = null, tall: Boolean = true, trailing: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = tall)
    DisposableEffect(Unit) { Sheets.open++; onDispose { Sheets.open-- } }
    // Somebody comes in through a door: make room.
    val way = Doors.way
    LaunchedEffect(way) { if (way?.isPlace == true) { state.hide(); close() } }
    MaterialTheme(motionScheme = Settles) { ModalBottomSheet(close, Modifier.named(), sheetState = state, containerColor = Color(0xFF131417), contentColor = Color.White, scrimColor = Color.Black.copy(0.6f), shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
        dragHandle = { Box(Modifier.padding(top = 9.dp, bottom = 5.dp).size(38.dp, 5.dp).background(Color.White.copy(0.26f), CircleShape)) }) {
        title?.let { Fingers {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 2.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(it, Modifier.weight(1f).semantics { heading() }, style = Type.title2)
                trailing()
            }
        } }
        MaterialTheme(motionScheme = usual) { Fingers { content() } }
    } }
}
private val usual = MotionScheme.standard()
/** A sheet takes every touch for itself while it moves. The usual spring does that for a quarter of a second longer than anyone can see: this one stops when it's there. */
private object Settles : MotionScheme by MotionScheme.standard() {
    // Sheets only ever ask for numbers.
    @Suppress("UNCHECKED_CAST") override fun <T> defaultSpatialSpec() = spring(0.95f, 560f, 1.5f) as FiniteAnimationSpec<T>
}

/** Sheets, menus and questions are windows of their own: only with this are the names of what's in them seen from outside, by the robot in :walk. */
fun Modifier.named(): Modifier = semantics { testTagsAsResourceId = true }

/** A menu that drops out of whatever it's written next to: put both into one Box. While it fades, touches are for what's behind it again. */
@Composable fun GlassMenu(open: Boolean, close: () -> Unit, offset: DpOffset = DpOffset(0.dp, 4.dp), content: @Composable ColumnScope.() -> Unit) =
    DropdownMenu(open, close, Modifier.named().widthIn(min = 210.dp, max = 300.dp), offset, properties = PopupProperties(focusable = open), shape = RoundedCornerShape(20.dp), containerColor = Color(0xF51B1C20), border = androidx.compose.foundation.BorderStroke(0.7.dp, Theme.edge), shadowElevation = 18.dp) { Fingers { content() } }

@Composable fun MenuItem(text: String, icon: ImageVector? = null, about: String? = null, chosen: Boolean = false, danger: Boolean = false, enabled: Boolean = true, more: Boolean = false, onTap: () -> Unit) {
    val color = if (danger) Color(0xFFFF6B6B) else Color.White
    Row(Modifier.tap(enabled, scale = 0.98f, onTap = onTap).fillMaxWidth().heightIn(min = 46.dp).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(text, style = Type.body, color = color)
            about?.let { Text(it, style = Type.caption, color = Theme.second) }
        }
        if (chosen) Icon(Icons.Rounded.Check, "Chosen", Modifier.size(20.dp), color)
        if (more) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), Theme.second) else icon?.let { Icon(it, null, Modifier.size(20.dp), color) }
    }
}
@Composable fun MenuLine() = Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).heightIn(min = 0.7.dp, max = 0.7.dp).background(Color.White.copy(0.10f)))

/** A question in the middle of the screen. [buttons] stand below each other, the last one is the way out. */
@Composable fun Alert(title: String, text: String? = null, close: () -> Unit, content: @Composable (ColumnScope.() -> Unit)? = null, buttons: List<AlertButton> = listOf(AlertButton("OK"))) = Dialog(close, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { Fingers {
    // With the usual width, a field for text in here never came to rest.
    Column(Modifier.named().padding(horizontal = 28.dp, vertical = 16.dp).widthIn(max = 330.dp).background(Color(0xFF1B1C20), RoundedCornerShape(28.dp)).border(0.7.dp, Theme.edge, RoundedCornerShape(28.dp)).padding(20.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        Text(title, style = Type.headline, textAlign = TextAlign.Center)
        text?.let { Text(it, style = Type.subheadline, color = Theme.second, textAlign = TextAlign.Center) }
        content?.invoke(this)
        Column(Modifier.padding(top = 6.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            for (button in buttons) Box(Modifier.fillMaxWidth().tap(button.enabled) { close(); button.onTap() }.pane(23.dp).heightIn(min = 46.dp).padding(horizontal = 14.dp, vertical = 8.dp), Alignment.Center) {
                Text(button.text, style = Type.body.copy(fontWeight = if (button.strong) FontWeight.SemiBold else FontWeight.Normal), color = if (button.danger) Color(0xFFFF6B6B) else Color.White, textAlign = TextAlign.Center)
            }
        }
    }
} }
data class AlertButton(val text: String, val strong: Boolean = false, val danger: Boolean = false, val enabled: Boolean = true, val onTap: () -> Unit = {})

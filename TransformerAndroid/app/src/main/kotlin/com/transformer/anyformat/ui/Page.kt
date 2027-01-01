package com.transformer.anyformat.ui

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How much of the bottom belongs to the floating bars, the system's own included: the last thing on every screen ends above it. */
val LocalBars = compositionLocalOf { 0.dp }

/** The frame of every screen: what's in it scrolls away under a floating glass header. Give the padding to the list as contentPadding, so that it begins below the header and ends above the bars.
 *  [solid] is how much of the title and the dark behind it is there: 0 over a big picture, 1 once that has scrolled away. [begin] stands where the way back is, [low] over the lower end. [list] is what can be pushed from the header, too. */
@Composable fun Page(title: String, modifier: Modifier = Modifier, back: Boolean = true, solid: () -> Float = { 1f }, end: @Composable RowScope.() -> Unit = {}, begin: (@Composable () -> Unit)? = null, low: (@Composable () -> Unit)? = null, list: ScrollableState? = null, content: @Composable (PaddingValues) -> Unit) = Box(modifier.fillMaxSize()) {
    val source = rememberGlassSource()
    val top = headerHeight()
    var lowest by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize().glassSource(source)) { content(PaddingValues(top = top + 4.dp, bottom = maxOf(LocalBars.current, with(density) { lowest.toDp() }) + 16.dp)) }
    Spacer(Modifier.fillMaxWidth().height(top + 22.dp).graphicsLayer { alpha = solid() }.background(Brush.verticalGradient(listOf(Theme.ink.copy(0.92f), Theme.ink.copy(0.75f), Color.Transparent))))
    CompositionLocalProvider(LocalGlass provides source) {
        // Nothing can be read any more behind the upper half of the header, so nothing in there answers. In the lower half only the buttons keep a finger
        // for themselves: whatever still shines through there, like half a search field, is tapped as if there were no header.
        val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
        Spacer(Modifier.fillMaxWidth().height(top - 28.dp).shield().pushes(list))
        Row(Modifier.fillMaxWidth().height(top).windowInsetsPadding(sides), verticalAlignment = Alignment.Bottom) {
            if (begin != null || back) Row(Modifier.fillMaxHeight().shield().pushes(list).statusBarsPadding().padding(start = 14.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) { if (begin != null) begin() else GlassIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onTap = Go::back) }
            Text(title, Modifier.weight(1f).height(56.dp).padding(start = if (begin != null || back) 0.dp else 14.dp).wrapContentHeight().graphicsLayer { alpha = solid() }.semantics { heading() }, style = if (back) Type.headline else Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxHeight().shield().pushes(list).statusBarsPadding().padding(start = 10.dp, end = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically, content = end)
        }
        if (low != null) Box(Modifier.align(Alignment.BottomCenter).onSizeChanged { lowest = it.height }.shield()) { low() }
    }
}
/** A round glass button, for headers. */
@Composable fun GlassIcon(icon: ImageVector, label: String, modifier: Modifier = Modifier, onTap: () -> Unit) = Box(modifier.size(42.dp).glass(21.dp), Alignment.Center) { IconTap(icon, label, size = 22.dp, room = 42.dp, onTap = onTap) }
@Composable fun headerHeight(): Dp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 56.dp

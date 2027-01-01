package com.transformer.anyformat.ui

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How much of the bottom belongs to the player: the last thing on every page ends above it. */
val LocalBars = compositionLocalOf { 0.dp }
/** What lies over a page at the left and the right: the glass with the lists on it, and what's coming up. */
@Immutable data class Edges(val left: Dp, val right: Dp)
val LocalEdges = compositionLocalOf { Edges(0.dp, 0.dp) }
/** How wide a page is between them. */
val LocalRoom = compositionLocalOf { 1000.dp }
/** Whether a page is as wide as the window. Then it goes on under the glass, and keeps away from the edges by itself. */
private val LocalWide = compositionLocalOf { false }

/** The lines of a wide page begin and end here. Other pages keep the first 8 of it free themselves, so that what's in them can count with 20, as on a phone. */
val SIDE = 28.dp
private val AIR = 8.dp
/** Where lines begin on the page this is on. */
val side: Dp @Composable get() = if (LocalWide.current) SIDE else SIDE - AIR

/** As wide as the window, whatever the page around it keeps free. For backgrounds, and for rows that disappear under the glass. */
@Composable fun Modifier.bleeds(): Modifier {
    if (LocalWide.current) return this
    val edges = LocalEdges.current
    return layout { what, limits ->
        val left = (edges.left + AIR).roundToPx(); val right = (edges.right + AIR).roundToPx()
        val made = what.measure(limits.copy(minWidth = if (limits.hasFixedWidth) limits.maxWidth + left + right else limits.minWidth, maxWidth = limits.maxWidth + left + right))
        layout(limits.maxWidth, made.height) { made.place(-left, 0) }
    }
}
/** For the row in it: where its first and last thing stand. */
@Composable fun rowEdges(): PaddingValues = LocalEdges.current.let { PaddingValues(start = it.left + SIDE, end = it.right + SIDE) }

/** The frame of every page: what's in it scrolls away under a floating header. [wide] pages go on under the glass at the sides. */
@Composable fun Page(title: String, modifier: Modifier = Modifier, back: Boolean = true, solid: () -> Float = { 1f }, end: @Composable RowScope.() -> Unit = {}, begin: (@Composable () -> Unit)? = null, low: (@Composable () -> Unit)? = null, wide: Boolean = false, @Suppress("UNUSED_PARAMETER") list: ScrollableState? = null, content: @Composable (PaddingValues) -> Unit) = Box(modifier.fillMaxSize()) {
    val source = rememberGlassSource()
    val top = headerHeight()
    var lowest by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val edges = LocalEdges.current
    CompositionLocalProvider(LocalWide provides wide) {
        Box(Modifier.fillMaxSize().then(if (wide) Modifier else Modifier.padding(start = edges.left + AIR, end = edges.right + AIR)).glassSource(source)) { content(PaddingValues(top = top + 4.dp, bottom = maxOf(LocalBars.current, with(density) { lowest.toDp() }) + 20.dp)) }
    }
    Spacer(Modifier.fillMaxWidth().height(top + 26.dp).graphicsLayer { alpha = solid() }.background(Brush.verticalGradient(0f to Theme.ink.copy(0.97f), 0.5f to Theme.ink.copy(0.93f), 0.7f to Theme.ink.copy(0.7f), 1f to Color.Transparent)))
    // Wherever there's no button up here, the window can be taken along.
    Spacer(Modifier.fillMaxWidth().height(top - 14.dp).movesWindow(over = true))
    CompositionLocalProvider(LocalGlass provides source) {
        Row(Modifier.fillMaxWidth().height(top).padding(start = edges.left + SIDE - 6.dp, end = maxOf(edges.right + 18.dp, Frame.CAPTIONS + 14.dp)), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            if (begin != null) begin() else if (back || Trail.hasLess) Ways()
            Text(title, Modifier.weight(1f).padding(start = 6.dp).graphicsLayer { alpha = solid() }.semantics { heading() }, style = Type.headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
            end()
        }
        if (low != null) Box(Modifier.align(Alignment.BottomCenter).padding(start = edges.left, end = edges.right).padding(bottom = LocalBars.current).onSizeChanged { lowest = it.height }) { low() }
    }
}

/** Back and forward, as in a browser. */
@Composable private fun Ways() = Row(Modifier.glass(19.dp)) {
    IconTap(Icons.AutoMirrored.Rounded.ArrowBack, "Back", size = 19.dp, room = 38.dp, enabled = Trail.hasLess, onTap = Trail::back)
    if (Trail.hasMore) IconTap(Icons.AutoMirrored.Rounded.ArrowForward, "Forward", size = 19.dp, room = 38.dp, onTap = Trail::forward)
}

/** A round glass button, for headers. */
@Composable fun GlassIcon(icon: ImageVector, label: String, modifier: Modifier = Modifier, onTap: () -> Unit) =
    Hint(label) { Box(modifier.size(38.dp).glass(19.dp), Alignment.Center) { IconTap(icon, label, size = 20.dp, room = 38.dp, onTap = onTap) } }

@Composable fun headerHeight(): Dp = 60.dp

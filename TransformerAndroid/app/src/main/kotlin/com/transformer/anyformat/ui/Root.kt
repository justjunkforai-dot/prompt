package com.transformer.anyformat.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.music.Player

@Composable fun Root() = TransformerTheme {
    val way = Doors.way
    LaunchedEffect(way) { way?.let(Doors::enter) }
    CoversAhead()
    Box(Modifier.fillMaxSize().background(Theme.ink).semantics { testTagsAsResourceId = true }) {
        Box(Modifier.fillMaxSize().hasWaves().opensUp()) {
            Tabs(Modifier.fillMaxSize().then(if (Player.isOpen || Library.tool != null) Modifier.clearAndSetSemantics {} else Modifier))
            PlayerCard()
            SkyLayer()
            ToolLayer()
        }
        OpeningLayer()
    }
    PrivateWindow()
    PlayerSheets()
    Questions()
}

@Composable private fun Tabs(modifier: Modifier) {
    val source = rememberGlassSource()
    val holder = rememberSaveableStateHolder()
    val density = LocalDensity.current
    var bars by remember { mutableIntStateOf(0) }
    val typing = WindowInsets.imeAnimationTarget.asPaddingValues().calculateBottomPadding() > WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() && Sheets.open == 0
    Box(modifier.graphicsLayer { alpha = if (CardState.covers) 0f else 1f }) {
        Box(Modifier.fillMaxSize().glassSource(source)) {
            Backdrop()
            CompositionLocalProvider(LocalBars provides with(density) { bars.toDp() }) {
                holder.SaveableStateProvider(Library.tab) {
                    if (Library.tab == Library.Tab.music) Stack(Library.music, pop = { Library.music = Library.music.dropLast(1) }, root = { MusicFrontScreen() }) { MusicRouteScreen(it) }
                    else Stack(Library.path, pop = { Library.path = Library.path.dropLast(1) }, root = { FolderScreen(Paths.documents) }) { PlaceScreen(it) }
                }
            }
        }
        // What scrolls away under the bars gets darker, so that nothing in there fights with them.
        Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(with(density) { bars.toDp() } + 30.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Theme.ink.copy(0.85f)))))
        CompositionLocalProvider(LocalGlass provides source) {
            // They'd ride on the keyboard, where the room is needed for what's found.
            if (!typing && !(if (Library.tab == Library.Tab.files) Library.isSelecting else Library.isPicking)) Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 620.dp).fillMaxWidth().onSizeChanged { bars = it.height }.shield().navigationBarsPadding().padding(horizontal = 12.dp).padding(bottom = 6.dp, top = 6.dp), Arrangement.spacedBy(8.dp)) {
                ActivityBar()
                MiniPlayer()
                TabBar()
            } else Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { bars = it.height }.navigationBarsPadding())
        }
    }
}

@Composable private fun TabBar() = Row(Modifier.fillMaxWidth().height(58.dp).glass(29.dp).padding(4.dp)) {
    for ((tab, name, icon) in listOf(Triple(Library.Tab.music, "Music", Icons.Rounded.MusicNote), Triple(Library.Tab.files, "Files", Icons.Rounded.Folder))) {
        val on = Library.tab == tab
        val light by animateFloatAsState(if (on) 1f else 0f, Motion.snappy(), label = "tab")
        Column(Modifier.weight(1f).fillMaxSize().tap(scale = 0.94f) {
            Feel.tick()
            // Once more goes back to where the tab begins.
            if (on) { if (tab == Library.Tab.music) Library.music = emptyList() else Library.path = emptyList() } else Library.tab = tab
        }.clip(CircleShape).background(Color.White.copy(0.13f * light)).semantics { selected = on; contentDescription = name }, Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(icon, null, Modifier.size(23.dp), Color.White.copy(0.55f + 0.45f * light))
            Text(name, style = Type.caption.copy(fontWeight = FontWeight.Medium), color = Color.White.copy(0.55f + 0.45f * light))
        }
    }
}

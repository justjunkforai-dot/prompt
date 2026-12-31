package com.transformer.anyformat.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.background
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.ui.platform.testTag
import com.transformer.anyformat.music.Tune
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How the words under a big cover stand. */
internal val HEAD = TextAlign.Center
internal val headTitle: TextStyle get() = Type.title2

/** How wide a page is, when the place for it is as wide as [whole]. */
@Composable internal fun roomOf(whole: Dp): Dp = whole

/** The top of an album, a playlist or a mix: the cover, what it's called, and what one can do with it. */
@Composable fun PageHead(side: Dp, pull: Pull, cover: @Composable (Modifier) -> Unit, words: @Composable ColumnScope.() -> Unit, buttons: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 14.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
        LivelyCover(side, pull, cover = cover)
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally, words)
        buttons()
    }

/** The top of a list of songs: a field to find some of them, and what plays them. */
@Suppress("UNUSED_PARAMETER") internal fun LazyListScope.listTop(title: String, kind: SongsOf, all: List<Tune>?, songs: List<Tune>, filter: String, find: (String) -> Unit, isPicking: Boolean) {
    if ((all?.size ?: 0) > 1) item("find", "find") { Field(filter, find, "Find in this list", Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp), Icons.Rounded.Search, end = { ClearField(filter.isNotEmpty()) { find("") } }) }
    if (songs.size > 1 && !isPicking) item("play", "play") { PlayButtons(songs, Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp)) }
}
/** The names of the columns, where there are any. */
@Suppress("UNUSED_PARAMETER", "UnusedReceiverParameter") internal fun LazyListScope.listColumns(songs: List<Tune>, order: Order, sort: (Order) -> Unit) {}
/** How much of its header a list of songs shows. */
@Suppress("UNUSED_PARAMETER") internal fun listSolid(list: LazyListState): Float = 1f

@Composable internal fun OfflineButtons(shuffle: (() -> Unit)?, online: (() -> Unit)?) {
    shuffle?.let { SilverButton("Shuffle everything", Modifier.fillMaxWidth().testTag("offline-shuffle"), Icons.Rounded.Shuffle, onTap = it) }
    online?.let { GlassButton("Turn offline mode off", Modifier.fillMaxWidth().testTag("go-online"), onTap = it) }
}

/** What a sheet with a header of its own is closed with. */
@Composable internal fun DoneWord(close: () -> Unit) = Box(Modifier.tap(onTap = close).heightIn(min = 44.dp).padding(horizontal = 10.dp), Alignment.Center) { Text("Done", style = Type.headline) }

/** How far [Frame]'s content and its header stay away from the edges. */
@Composable internal fun frameRoom(): PaddingValues = PaddingValues()
@Composable internal fun frameBar(): PaddingValues = PaddingValues(horizontal = 14.dp)

/** What's found goes by behind the field, so it mustn't shine through. */
internal fun Modifier.searchBar(): Modifier = background(Theme.ink.copy(0.96f))
internal fun Modifier.searchFade(): Modifier = background(Brush.verticalGradient(listOf(Theme.ink.copy(0.96f), Color.Transparent)))
/** A shade from one side of the screen to the other. */
internal fun Modifier.shade(brush: Brush): Modifier = background(brush)
/** Something that somebody wanted to know on another page. */
@Suppress("UNUSED_PARAMETER") @Composable internal fun SearchWish(ask: (String) -> Unit) {}
/** What there is while nobody has asked for anything. */
@Suppress("UnusedReceiverParameter") internal fun LazyListScope.searchIdle() {}

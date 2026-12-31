package com.transformer.anyformat.ui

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

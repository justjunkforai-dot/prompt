package com.transformer.anyformat.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.ui.platform.testTag
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** How the words beside a big cover stand. */
internal val HEAD = TextAlign.Start
internal val headTitle: TextStyle get() = Type.largeTitle.copy(fontSize = 40.sp, lineHeight = 46.sp, letterSpacing = (-0.9).sp)

/** How wide a page is, when the place for it is as wide as [whole]. */
@Suppress("UNUSED_PARAMETER") @Composable internal fun roomOf(whole: Dp): Dp = LocalRoom.current - 16.dp

/** The top of an album, a playlist or a mix: the cover, and beside it what it's called and what one can do with it. */
@Composable fun PageHead(side: Dp, pull: Pull, cover: @Composable (Modifier) -> Unit, words: @Composable ColumnScope.() -> Unit, buttons: @Composable ColumnScope.() -> Unit) {
    val isTight = LocalRoom.current < 640.dp
    val big = if (isTight) 168.dp else minOf(side, 244.dp)
    Row(Modifier.fillMaxWidth().padding(horizontal = com.transformer.anyformat.ui.side).padding(top = 10.dp, bottom = 26.dp), Arrangement.spacedBy(if (isTight) 20.dp else 30.dp), Alignment.Bottom) {
        LivelyCover(big, pull, Modifier.width(big), cover)
        Column(Modifier.weight(1f), Arrangement.spacedBy(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), content = words)
            Column(Modifier.widthIn(max = 460.dp), Arrangement.spacedBy(4.dp), content = buttons)
        }
    }
}

/** Play and shuffle, as wide as their words. */
@Composable fun PlayButtons(tunes: List<Tune>, modifier: Modifier = Modifier) = Row(modifier.heightIn(min = 44.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    if (tunes.isEmpty()) return@Row
    BigButton("Play", Icons.Rounded.PlayArrow, true, Modifier.testTag("play-all")) { Feel.tap(); Player.play(tunes) }
    if (tunes.size > 1) BigButton("Shuffle", Icons.Rounded.Shuffle, false, Modifier.testTag("shuffle-all")) { Feel.tap(); Player.play(tunes, shuffled = true) }
}

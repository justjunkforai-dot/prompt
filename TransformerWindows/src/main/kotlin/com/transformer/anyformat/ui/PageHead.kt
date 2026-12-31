package com.transformer.anyformat.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowCircleDown
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

/** Download, and save as a playlist: quieter than playing. */
@Composable internal fun KeepButtons(songs: List<Tune>, folder: String, name: String, saved: () -> Unit = {}) = Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
    Box {
        var isOpen by remember { mutableStateOf(false) }
        Quiet("Download", Icons.Rounded.ArrowCircleDown) { isOpen = true }
        GlassMenu(isOpen, { isOpen = false }) { KeepMenuItems(songs, folder) { isOpen = false } }
    }
    Quiet("Save as playlist", Icons.Rounded.Add) { Feel.success(); MusicStore.makePlaylist(name, songs); Player.say("Saved to your playlists"); saved() }
}
@Composable private fun Quiet(text: String, icon: ImageVector, onTap: () -> Unit) = Row(Modifier.tap(scale = 0.97f, onTap = onTap).heightIn(min = 38.dp).padding(horizontal = 4.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
    Icon(icon, null, Modifier.size(18.dp), Color.White.copy(0.85f))
    Text(text, style = Type.subheadline.copy(fontWeight = FontWeight.Medium), color = Color.White.copy(0.85f), maxLines = 1, softWrap = false)
}

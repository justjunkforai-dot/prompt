package com.transformer.anyformat.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune

// STUBS (helper F): NowPlaying, PlayerCard, LyricsView, CoverStage, LivingCover, Liquid, Sparks, Rising, Motion. Each goes into a file of its own, and this one goes away.

/** The card that grows from the small player to the whole screen. */
object CardState {
    @Suppress("EnumEntryName") enum class Side { cover, lyrics, queue }
    var side by mutableStateOf(Side.cover)
    /** The big player covers everything: what's behind doesn't have to be drawn. */
    var covers by mutableStateOf(false)
    /** Where the small player is, in the window. The shell keeps it up to date. */
    var spot by mutableStateOf<Rect?>(null)
}
/** Holds the place of the small player at the bottom of the tabs (58 dp high when there's a song, nothing otherwise). The card itself lies over it, see [PlayerCard]. */
@Composable fun MiniPlayer(modifier: Modifier = Modifier) {}
/** Over everything: the small player, and the big one it grows into. */
@Composable fun PlayerCard() {}
/** Sheets and questions that belong to the player: sleep timer, equalizer, playlists, problems. */
@Composable fun PlayerSheets() {}
/** Over everything, untouchable: covers that fly into the queue, hearts. */
@Composable fun SkyLayer() {}
/** Light in the colours of a cover, slowly moving; behind pages and the big player. [strength] 0…1. */
@Composable fun CoverGlow(tune: Tune?, modifier: Modifier = Modifier, strength: Float = 1f, dances: Boolean = false) = Box(modifier)
/** Three small bars that move with the music, for the row that's playing. */
@Composable fun PlayingBars(modifier: Modifier = Modifier, color: Color = Color.White) = Box(modifier)
/** Text that doesn't fit runs through slowly, with soft edges. */
@Composable fun Marquee(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.White) = Text(text, modifier, color, maxLines = 1, style = style)
/** Light passes over things that are still loading. */
@Composable fun Modifier.shimmer(): Modifier = this
@Suppress("EnumEntryName") enum class SkeletonKind { shelves, rows }
@Composable fun Skeleton(kind: SkeletonKind, modifier: Modifier = Modifier) {}
/** Things on a page come up one after another when it arrives. [place] counts from the top. */
@Composable fun Modifier.cascades(place: Int, rise: Dp = 30.dp): Modifier = this
/** Puts songs in the queue, and lets their covers fly there. [from] is where the finger was, in the window. */
object Put {
    fun next(tunes: List<Tune>, from: Offset? = null) { Player.playNext(tunes) }
    fun last(tunes: List<Tune>, from: Offset? = null) { Player.addToQueue(tunes) }
}

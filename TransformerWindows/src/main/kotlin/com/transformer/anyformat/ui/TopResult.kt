package com.transformer.anyformat.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.transformer.anyformat.music.MusicPage
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Shelf
import com.transformer.anyformat.music.Tune

private const val BEST = "Top result"
/** What was most likely meant, and the songs that go beside it. Only where both were found. */
private fun bestOf(page: MusicPage): Pair<Shelf, Shelf>? {
    val best = page.shelves.firstOrNull { it.title == BEST && it.items.isNotEmpty() } ?: return null
    // The songs that come right with the best one belong to it. They're worth more than the general ones.
    val songs = page.shelves.firstOrNull { it.title == "Songs" && it.items.isNotEmpty() } ?: return null
    return best to songs
}
/** Whether a part of what was found stands at the top already. */
internal fun isAtTop(page: MusicPage, shelf: Shelf): Boolean = bestOf(page)?.let { (best, songs) -> shelf === best || shelf === songs } == true

/** The first thing one sees after a search: a big card with what was meant, and the best songs right beside it. */
internal fun LazyListScope.searchTop(page: MusicPage) {
    val (best, songs) = bestOf(page) ?: return
    item("best", "best") {
        if (LocalRoom.current < 760.dp) return@item Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
            ShelfView(best, Modifier.padding(top = 4.dp), stacked = true, together = false)
            ShelfView(songs, stacked = true, together = false, after = 2)
        }
        val beside = remember(best, songs) { (best.items.drop(1).filter { it.plays } + songs.items).distinctBy { it.id }.filter { it.id != best.items[0].id }.take(5) }
        Row(Modifier.fillMaxWidth().padding(horizontal = side).padding(top = 8.dp), Arrangement.spacedBy(30.dp)) {
            Column(Modifier.weight(0.62f).widthIn(max = 460.dp), Arrangement.spacedBy(10.dp)) {
                Title(BEST, Modifier.comes(0))
                BestCard(best.items[0], Modifier.comes(1, 18.dp))
            }
            Column(Modifier.weight(1f)) {
                Row(Modifier.comes(1).fillMaxWidth().padding(bottom = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Title("Songs")
                    if (songs.more != null || songs.items.size > beside.size) Text("See all", Modifier.tap { Go.to(songs.more?.let { MusicRoute.Page(it) } ?: MusicRoute.ShelfOf("Songs", songs.items)) }.padding(horizontal = 10.dp, vertical = 7.dp), style = Type.footnote.copy(fontWeight = FontWeight.SemiBold), color = Theme.second)
                }
                beside.forEachIndexed { n, tune -> TuneRow(tune, Modifier.comes(2 + n)) }
            }
        }
    }
}
@Composable private fun Title(text: String, modifier: Modifier = Modifier) = Box(modifier.heightIn(min = 34.dp), Alignment.CenterStart) { Text(text, Modifier.semantics { heading() }, style = Type.title2, maxLines = 1) }

/** In its own light, like the mixes on the first page. A click opens it, or plays it when it's a song; the silver button plays it in any case. */
@Composable private fun BestCard(tune: Tune, modifier: Modifier) {
    val spot = rememberSpot()
    val held = remember { Held() }
    val source = remember { MutableInteractionSource() }
    val hovered = source.collectIsHoveredAsState().value || held.isOpen
    val lift by animateFloatAsState(if (hovered) 1f else 0f, Motion.snappy(), label = "lift")
    val shape = RoundedCornerShape(20.dp)
    val isRound = tune.kind == "artist"
    // As high as the five songs beside it.
    Box(modifier.fillMaxWidth().height(270.dp).hoverable(source)) {
        Box(Modifier.fillMaxSize().graphicsLayer { shadowElevation = 24.dp.toPx() * lift; this.shape = shape; translationY = -2.dp.toPx() * lift }.clip(shape).background(Theme.charcoal).carries(tune).tapOrHold(held, 0.985f) { Go.tap(tune, spot = spot) }.testTag("best")) {
            LivingCover(tune, Modifier.fillMaxSize(), 1f, Quick.isPlaying(tune), Frame.isFront && !CardState.covers)
            Spacer(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(0.12f), 1f to Color.Black.copy(0.56f))))
            Column(Modifier.fillMaxSize().padding(22.dp), Arrangement.SpaceBetween) {
                Box(Modifier.size(124.dp).graphicsLayer { shadowElevation = 16.dp.toPx(); this.shape = if (isRound) CircleShape else RoundedCornerShape(11.dp) }) { CoverView(tune, Modifier.fillMaxSize().zooms(spot, if (isRound) 999.dp else 11.dp), 11.dp) }
                Column(Modifier.padding(end = 62.dp), Arrangement.spacedBy(4.dp)) {
                    Text(tune.title, style = Type.largeTitle.copy(fontSize = 30.sp, lineHeight = 35.sp, letterSpacing = (-0.7).sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOf(name(tune), tune.line).filter { it.isNotEmpty() }.distinct().joinToString(" · "), style = Type.subheadline, color = Color.White.copy(0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.fillMaxSize().border(0.8.dp, Theme.edge, shape))
        }
        PlayDot(true, Quick.isPlaying(tune), Quick.busy == tune.id, "Play ${tune.title}", Modifier.align(Alignment.BottomEnd).padding(20.dp), 52.dp) { if (Quick.isPlaying(tune)) Player.pause() else Quick.play(tune) }
        HeldMenu(held) { TuneMenuItems(tune, it) }
    }
}
private fun name(tune: Tune) = when (tune.kind) { "artist" -> "Artist"; "album" -> "Album"; "playlist" -> "Playlist"; "song" -> "Song"; "video" -> "Video"; "station" -> "Radio"; else -> "" }

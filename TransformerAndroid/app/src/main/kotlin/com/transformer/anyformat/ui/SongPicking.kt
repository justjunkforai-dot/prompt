package com.transformer.anyformat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.ArrowCircleDown
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.HeartBroken
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune
import kotlin.math.roundToInt

/** Picking several songs of a list. The rows, the buttons at the bottom and the page itself share one of these. */
@Stable class SongPicking {
    var isOn by mutableStateOf(false); private set
    var picked by mutableStateOf<Set<String>>(emptySet()); private set
    /** How far the rows have made room, for all of them together. Only to be read while laying out or drawing. */
    internal val room = Animatable(0f)
    internal val hasRoom by derivedStateOf { room.value > 0f }

    fun start() { picked = emptySet(); isOn = true }
    fun stop() { picked = emptySet(); isOn = false }
    fun toggle(tune: Tune) { picked = if (tune.id in picked) picked - tune.id else picked + tune.id }
    fun hasAll(tunes: List<Tune>) = tunes.isNotEmpty() && tunes.all { it.id in picked }
    fun toggleAll(tunes: List<Tune>) { picked = if (hasAll(tunes)) emptySet() else tunes.mapTo(HashSet()) { it.id } }
    /** In the order of the list. What a search hides isn't touched. */
    fun chosen(tunes: List<Tune>) = tunes.filter { it.id in picked }
}

/** What taking songs away means in a list. [question] is asked first, when it can't be undone. */
class SongRemover(val title: String = "Remove", val icon: ImageVector = Icons.Rounded.RemoveCircleOutline, val question: ((Int) -> String)? = null, val act: (List<Tune>) -> Unit) {
    fun takes(songs: List<Tune>) = Dust.away(songs.map { it.id }) { act(songs) }
}

/** A row that can be picked. While that goes on, a tap does nothing else. */
@Composable fun Pickable(tune: Tune, picking: SongPicking, modifier: Modifier = Modifier, row: @Composable () -> Unit) = Box(modifier.canCrumble(tune.id)) {
    val isOn = picking.isOn
    val isPicked = tune.id in picking.picked
    if (isOn || picking.hasRoom) Box(Modifier.align(Alignment.CenterStart).graphicsLayer { alpha = if (tune.plays) picking.room.value.coerceIn(0f, 1f) else 0f; translationX = -20.dp.toPx() * (1f - picking.room.value) }) {
        Icon(if (isPicked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, Modifier.size(26.dp), Color.White.copy(if (isPicked) 1f else 0.4f))
    }
    Box((if (isOn) Modifier.alpha(if (tune.plays) 1f else 0.38f).clearAndSetSemantics {} else Modifier).layout { content, limits ->
        val aside = (38.dp.toPx() * picking.room.value).roundToInt().coerceAtLeast(0)
        val made = content.measure(limits.copy(minWidth = 0, maxWidth = (limits.maxWidth - aside).coerceAtLeast(0)))
        layout(limits.maxWidth, made.height) { made.placeRelative(aside, 0) }
    }) { row() }
    if (isOn) Box(Modifier.matchParentSize().then(if (tune.plays) Modifier.tap(scale = 1f) { Feel.tick(); picking.toggle(tune) }.testTag("pick-" + tune.title).semantics { contentDescription = listOfNotNull(tune.title, tune.artist).joinToString(", "); selected = isPicked } else Modifier))
}

/** For a page whose songs can be picked: keeps the bars away and lets "back" end it. */
@Composable fun rememberPicking(): SongPicking {
    val picking = rememberKept { SongPicking() }
    val isOn = picking.isOn
    LaunchedEffect(isOn) { picking.room.animateTo(if (isOn) 1f else 0f, Motion.snappy()) }
    DisposableEffect(isOn) { if (isOn) Library.isPicking = true; onDispose { if (isOn) Library.isPicking = false } }
    BackHandler(isOn) { picking.stop() }
    return picking
}

/** Stands where the way back is. */
@Composable fun PickAll(picking: SongPicking, songs: List<Tune>) = PlainWord(if (picking.hasAll(songs)) "Select none" else "Select all") { Feel.tick(); picking.toggleAll(songs) }
@Composable fun PickDone(picking: SongPicking) = PlainWord("Done", FontWeight.SemiBold) { picking.stop() }
@Composable fun PlainWord(text: String, weight: FontWeight = FontWeight.Medium, onTap: () -> Unit) = Box(Modifier.tap(onTap = onTap).glass(21.dp).heightIn(min = 42.dp).padding(horizontal = 18.dp), Alignment.Center) { Text(text, style = Type.headline.copy(fontWeight = weight), maxLines = 1) }

/** What can be done with the picked songs. [folder]: where downloads go, which is the name of the list. */
@Composable fun PickingBar(picking: SongPicking, songs: List<Tune>, folder: String, remover: SongRemover? = null) = AnimatedVisibility(picking.isOn, enter = fadeIn(Motion.fade()) + slideInVertically(Motion.snappy()) { it }, exit = fadeOut(Motion.fade()) + slideOutVertically(Motion.snappy()) { it }) {
    val chosen = remember(picking.picked, songs) { picking.chosen(songs) }
    Column(Modifier.navigationBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp).widthIn(max = 560.dp).fillMaxWidth().glass(26.dp, smoked = true).padding(start = 6.dp, end = 6.dp, top = 11.dp, bottom = 6.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        Text(if (chosen.isEmpty()) "Tap the songs you want" else summary(chosen), Modifier.testTag("picked"), style = Type.footnote.copy(fontWeight = FontWeight.Medium), color = Color.White.copy(0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth()) { PickingButtons(picking, chosen, folder, remover) }
    }
}

@Composable private fun RowScope.PickingButtons(picking: SongPicking, chosen: List<Tune>, folder: String, remover: SongRemover?) {
    val any = chosen.isNotEmpty()
    var isAsking by remember { mutableStateOf(false) }
    var isKeeping by remember { mutableStateOf(false) }
    // The bars come back first, because that's where it's said what happened.
    val finish = { act: () -> Unit -> picking.stop(); act() }
    BarButton("Next", "Play next", Icons.AutoMirrored.Rounded.PlaylistPlay, any) { finish { Put.next(chosen) } }
    BarButton("Queue", "Add to queue", Icons.AutoMirrored.Rounded.QueueMusic, any) { finish { Put.last(chosen) } }
    BarButton("Playlist", "Add to playlist", Icons.AutoMirrored.Rounded.PlaylistAdd, any) { finish { Library.filing = chosen } }
    Box(Modifier.weight(1f)) {
        Row { BarButton("Download", "Download", Icons.Rounded.ArrowCircleDown, any) { isKeeping = true } }
        GlassMenu(isKeeping, { isKeeping = false }) { KeepMenuItems(chosen, folder) { isKeeping = false; picking.stop() } }
    }
    val all = any && chosen.all(MusicStore::likes)
    BarButton(if (all) "Unlike" else "Like", if (all) "Remove from liked" else "Like", if (all) Icons.Rounded.HeartBroken else Icons.Rounded.FavoriteBorder, any) {
        finish {
            val word = if (chosen.size == 1) "“${chosen[0].title}”" else "${chosen.size} songs"
            if (all) Player.say("Unliked $word", MusicStore.unlike(chosen.mapTo(HashSet()) { it.id })) else { MusicStore.likeAll(chosen); Player.say("Liked $word") }
        }
    }
    if (remover == null) return
    BarButton(remover.title, remover.title, remover.icon, any) { if (remover.question == null) finish { remover.takes(chosen) } else isAsking = true }
    if (isAsking && remover.question != null) Alert(remover.question.invoke(chosen.size), close = { isAsking = false }, buttons = listOf(AlertButton(remover.title, danger = true) { finish { remover.takes(chosen) } }, AlertButton("Cancel")))
}

@Composable private fun RowScope.BarButton(word: String, name: String, icon: ImageVector, enabled: Boolean, onTap: () -> Unit) =
    Column(Modifier.weight(1f).tap(enabled, scale = 0.92f) { Feel.tap(); onTap() }.testTag("picked-" + word.lowercase()).clearAndSetSemantics { contentDescription = name }.heightIn(min = 52.dp).padding(horizontal = 2.dp), Arrangement.spacedBy(5.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(23.dp), Color.White)
        // Six buttons in a row leave no room for very large letters.
        Text(word, style = Type.caption.copy(fontWeight = FontWeight.Medium), maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(6.sp, minOf(Type.caption.fontSize.value, 12f).sp, 0.5.sp))
    }

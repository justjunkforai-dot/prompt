package com.transformer.anyformat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Picking several songs of a list, as everywhere on a PC: Ctrl takes one more, Shift everything up to here, Ctrl and A all of them. The rows, the bar and the page itself share one of these. */
@Stable class SongPicking {
    var isOn by mutableStateOf(false); private set
    var picked by mutableStateOf<Set<String>>(emptySet()); private set
    /** How far the rows have made room, for all of them together. Only to be read while laying out or drawing. */
    internal val room = Animatable(0f)
    internal val hasRoom by derivedStateOf { room.value > 0f }
    /** The list as it's shown, and what taking songs away means there. The bar tells. */
    internal var songs: List<Tune> = emptyList()
    internal var folder = ""
    internal var remover: SongRemover? = null
    internal var isAsking by mutableStateOf(false)
    /** From here Shift counts. */
    private var from: String? = null
    /** Begun with a key and the mouse, it ends when nothing is picked any more. */
    private var isLight = false

    fun start() { picked = emptySet(); from = null; isLight = false; isOn = true }
    fun stop() { picked = emptySet(); from = null; isAsking = false; isOn = false }
    fun toggle(tune: Tune) { from = tune.id; picked = if (tune.id in picked) picked - tune.id else picked + tune.id }
    fun hasAll(tunes: List<Tune>) = tunes.isNotEmpty() && tunes.all { it.id in picked }
    fun toggleAll(tunes: List<Tune>) { picked = if (hasAll(tunes)) emptySet() else tunes.mapTo(HashSet()) { it.id } }
    /** In the order of the list. What a search hides isn't touched. */
    fun chosen(tunes: List<Tune>) = tunes.filter { it.id in picked }

    internal fun click(tune: Tune, isWhole: Boolean) {
        if (!tune.plays) return
        if (!isOn) { picked = emptySet(); from = null; isLight = true; isOn = true }
        val a = songs.indexOfFirst { it.id == from }; val b = songs.indexOfFirst { it.id == tune.id }
        if (isWhole && a >= 0 && b >= 0) picked = picked + songs.subList(min(a, b), max(a, b) + 1).filter { it.plays }.map { it.id } else toggle(tune)
        if (isLight && picked.isEmpty()) stop()
    }
    internal fun all() { if (!isOn) { from = null; isLight = true; isOn = true }; picked = songs.filter { it.plays }.mapTo(HashSet()) { it.id } }
    /** What goes along when this one is pulled away. */
    internal fun inHand(tune: Tune): List<Tune> = if (isOn && tune.id in picked) chosen(songs) else emptyList()
    internal fun remove() { val remover = remover ?: return; val gone = chosen(songs); if (gone.isEmpty()) return; if (remover.question == null) { stop(); remover.takes(gone) } else isAsking = true }

    companion object {
        private val open = ArrayList<SongPicking>()
        /** The one of the page that's in front. */
        internal val now: SongPicking? get() = open.lastOrNull()
        internal fun come(one: SongPicking) { open += one }
        internal fun go(one: SongPicking) { open -= one }
    }
}

/** What taking songs away means in a list. [question] is asked first, when it can't be undone. */
class SongRemover(val title: String = "Remove", val icon: ImageVector = Icons.Rounded.RemoveCircleOutline, val question: ((Int) -> String)? = null, val act: (List<Tune>) -> Unit) {
    fun takes(songs: List<Tune>) = Dust.away(songs.map { it.id }) { act(songs) }
}

/** A row that can be picked. While that goes on, a click does nothing else. */
@Composable fun Pickable(tune: Tune, picking: SongPicking, modifier: Modifier = Modifier, row: @Composable () -> Unit) {
    val isOn = picking.isOn
    val isPicked = isOn && tune.id in picking.picked
    val light = animateFloatAsState(if (isPicked) 0.13f else 0f, tween(if (isPicked) 60 else 160), label = "picked")
    Box(modifier.canCrumble(tune.id).drawBehind { rowLight(0f, 0f, light.value) }.pointerInput(tune.id, picking) {
        awaitEachGesture {
            // Before the row hears of it: with one of these keys a click never plays.
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val keys = event.keyboardModifiers
            if (picking.isOn || event.type != PointerEventType.Press || !event.buttons.isPrimaryPressed || !keys.isCtrlPressed && !keys.isShiftPressed) return@awaitEachGesture
            event.changes.forEach { it.consume() }
            picking.click(tune, keys.isShiftPressed)
        }
    }) {
        if (isOn || picking.hasRoom) Box(Modifier.align(Alignment.CenterStart).graphicsLayer { alpha = if (tune.plays) picking.room.value.coerceIn(0f, 1f) else 0f; translationX = -16.dp.toPx() * (1f - picking.room.value) }) {
            Icon(if (isPicked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, Modifier.size(21.dp), Color.White.copy(if (isPicked) 1f else 0.34f))
        }
        Box((if (isOn) Modifier.alpha(if (tune.plays) 1f else 0.38f).clearAndSetSemantics {} else Modifier).makesRoom(picking)) { row() }
        if (isOn) if (tune.plays) Cover(tune, picking, isPicked, Modifier.matchParentSize()) else Box(Modifier.matchParentSize())
    }
}

/** Goes aside for the checks. */
internal fun Modifier.makesRoom(picking: SongPicking?): Modifier = if (picking == null) this else layout { content, limits ->
    val aside = (34.dp.toPx() * picking.room.value).roundToInt().coerceAtLeast(0)
    val wide = (limits.maxWidth - aside).coerceAtLeast(0)
    val made = content.measure(limits.copy(minWidth = minOf(limits.minWidth, wide), maxWidth = wide))
    layout(limits.maxWidth, made.height) { made.placeRelative(aside, 0) }
}

/** Lies over a row while songs are picked: it takes the clicks, pulls away what's picked, and has a menu for all of them. */
@Composable private fun Cover(tune: Tune, picking: SongPicking, isPicked: Boolean, modifier: Modifier) {
    val held = remember { Held() }
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val light = animateFloatAsState(if (hovered) 1f else 0f, tween(if (hovered) 70 else 200), label = "hover")
    Box(modifier.hoverable(source).drawBehind { rowLight(light.value, 0f) }.carries(tune) { picking.inHand(tune) }
        .rightClick(held) { if (tune.id !in picking.picked) picking.click(tune, false); held.open() }
        .pointerInput(tune.id, picking) {
            awaitEachGesture {
                val event = awaitPointerEvent()
                if (event.type != PointerEventType.Press || !event.buttons.isPrimaryPressed) return@awaitEachGesture
                val down = event.changes.first(); val isWhole = event.keyboardModifiers.isShiftPressed
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    // Pulled away.
                    if (change.isConsumed || (change.position - down.position).getDistance() > 9.dp.toPx()) break
                    if (!change.pressed) { change.consume(); picking.click(tune, isWhole); break }
                }
            }
        }.testTag("pick-" + tune.title).semantics { contentDescription = listOfNotNull(tune.title, tune.artist).joinToString(", "); selected = isPicked }) {
        HeldMenu(held) { PickedMenu(picking, it) }
    }
}

/** For a page whose songs can be picked: lets Esc end it. */
@Composable fun rememberPicking(): SongPicking {
    val picking = rememberKept { SongPicking() }
    val isOn = picking.isOn
    LaunchedEffect(isOn) { picking.room.animateTo(if (isOn) 1f else 0f, Motion.snappy()) }
    DisposableEffect(isOn) { if (isOn) Library.isPicking = true; onDispose { if (isOn) Library.isPicking = false } }
    DisposableEffect(picking) { SongPicking.come(picking); onDispose { SongPicking.go(picking) } }
    BackHandler(isOn) { picking.stop() }
    return picking
}

/** Stands where the way back is. */
@Composable fun PickAll(picking: SongPicking, songs: List<Tune>) = PlainWord(if (picking.hasAll(songs)) "Select none" else "Select all") { picking.toggleAll(songs) }
@Composable fun PickDone(picking: SongPicking) = PlainWord("Done", FontWeight.SemiBold) { picking.stop() }
@Composable fun PlainWord(text: String, weight: FontWeight = FontWeight.Medium, onTap: () -> Unit) = Box(Modifier.tap(onTap = onTap).glass(19.dp).height(38.dp).padding(horizontal = 16.dp), Alignment.Center) { Text(text, style = Type.subheadline.copy(fontWeight = weight), maxLines = 1) }

/** What can be done with the picked songs, in glass above the player. [folder]: where downloads go, which is the name of the list. */
@Composable fun PickingBar(picking: SongPicking, songs: List<Tune>, folder: String, remover: SongRemover? = null) {
    SideEffect { picking.songs = songs; picking.folder = folder; picking.remover = remover }
    AnimatedVisibility(picking.isOn, enter = fadeIn(Motion.fade()) + slideInVertically(Motion.snappy()) { it / 2 }, exit = fadeOut(Motion.fade()) + slideOutVertically(Motion.snappy()) { it / 2 }) {
        val chosen = remember(picking.picked, songs) { picking.chosen(songs) }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), Alignment.Center) {
            val isWide = maxWidth > 860.dp
            Row(Modifier.glass(20.dp, smoked = true).height(54.dp).padding(start = 18.dp, end = 9.dp), Arrangement.spacedBy(if (isWide) 4.dp else 0.dp), Alignment.CenterVertically) {
                Text(if (chosen.isEmpty()) "Click the songs you want" else summary(chosen), Modifier.testTag("picked").widthIn(min = 116.dp).padding(end = 10.dp), style = Type.subheadline.even.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
                Buttons(picking, chosen, isWide)
            }
        }
    }
}

@Composable private fun Buttons(picking: SongPicking, chosen: List<Tune>, isWide: Boolean) {
    val any = chosen.isNotEmpty()
    var isKeeping by remember { mutableStateOf(false) }
    val finish = { act: () -> Unit -> picking.stop(); act() }
    Box(Modifier.padding(end = 6.dp)) { Hint("Play these", "Enter", above = true) {
        Box(Modifier.size(36.dp).tap(any, scale = 0.9f) { finish { Player.play(chosen) } }.testTag("picked-play").background(Theme.silver, CircleShape).semantics { contentDescription = "Play these" }, Alignment.Center) { Icon(Icons.Rounded.PlayArrow, null, Modifier.size(23.dp), Color.Black) }
    } }
    BarButton("Play next", Icons.AutoMirrored.Rounded.PlaylistPlay, isWide, any, "picked-next") { finish { Put.next(chosen) } }
    BarButton("Queue", Icons.AutoMirrored.Rounded.QueueMusic, isWide, any, "picked-queue") { finish { Put.last(chosen) } }
    BarButton("Playlist", Icons.AutoMirrored.Rounded.PlaylistAdd, isWide, any, "picked-playlist") { finish { Library.filing = chosen } }
    Box {
        BarButton("Download", Icons.Rounded.ArrowCircleDown, isWide, any, "picked-download") { isKeeping = true }
        GlassMenu(isKeeping, { isKeeping = false }) { KeepMenuItems(chosen, picking.folder) { isKeeping = false; picking.stop() } }
    }
    val all = any && chosen.all(MusicStore::likes)
    BarButton(if (all) "Unlike" else "Like", if (all) Icons.Rounded.HeartBroken else Icons.Rounded.FavoriteBorder, isWide, any, "picked-like") { finish { like(chosen, all) } }
    picking.remover?.let { remover ->
        BarButton(remover.title, remover.icon, isWide, any, "picked-remove", "Del") { picking.remove() }
        if (picking.isAsking && remover.question != null) Alert(remover.question.invoke(chosen.size), close = { picking.isAsking = false }, buttons = listOf(AlertButton(remover.title, danger = true) { finish { remover.takes(chosen) } }, AlertButton("Cancel")))
    }
    Spacer(Modifier.padding(horizontal = 5.dp).size(0.8.dp, 22.dp).background(Color.White.copy(0.14f)))
    Hint("Done", "Esc", above = true) { IconTap(Icons.Rounded.Close, "Done", Modifier.testTag("picked-done"), size = 18.dp, room = 36.dp, tint = Theme.second) { picking.stop() } }
}
private fun like(chosen: List<Tune>, all: Boolean) {
    val word = if (chosen.size == 1) "“${chosen[0].title}”" else "${chosen.size} songs"
    if (all) Player.say("Unliked $word", MusicStore.unlike(chosen.mapTo(HashSet()) { it.id })) else { MusicStore.likeAll(chosen); CardState.hearts++; Player.say("Liked $word") }
}

@Composable private fun BarButton(name: String, icon: ImageVector, isWide: Boolean, enabled: Boolean, tag: String, keys: String? = null, onTap: () -> Unit) {
    val button: @Composable () -> Unit = {
        val source = remember { MutableInteractionSource() }
        val hovered by source.collectIsHoveredAsState()
        Row(Modifier.hoverable(source).tap(enabled, scale = 0.94f, onTap = onTap).testTag(tag).semantics { contentDescription = name }.background(Color.White.copy(if (hovered && enabled) 0.09f else 0f), CircleShape).height(36.dp).padding(horizontal = 10.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(19.dp), Color.White.copy(0.9f))
            if (isWide) Text(name, style = Type.footnote.copy(fontWeight = FontWeight.Medium), maxLines = 1, softWrap = false)
        }
    }
    if (isWide && keys == null) button() else Hint(name, keys, above = true, content = button)
}

/** The same with the right button. */
@Composable private fun PickedMenu(picking: SongPicking, close: () -> Unit) {
    val chosen = remember(picking.picked) { picking.chosen(picking.songs) }
    val all = chosen.isNotEmpty() && chosen.all(MusicStore::likes)
    val finish = { act: () -> Unit -> close(); picking.stop(); act() }
    MenuItem(if (chosen.size == 1) "Play" else "Play ${chosen.size} songs", Icons.Rounded.PlayArrow) { finish { Player.play(chosen) } }
    MenuItem("Play next", Icons.AutoMirrored.Rounded.PlaylistPlay) { finish { Put.next(chosen) } }
    MenuItem("Add to queue", Icons.AutoMirrored.Rounded.QueueMusic) { finish { Put.last(chosen) } }
    MenuLine()
    MenuItem("Add to playlist…", Icons.AutoMirrored.Rounded.PlaylistAdd) { finish { Library.filing = chosen } }
    MenuItem(if (all) "Remove from liked" else "Like", if (all) Icons.Rounded.HeartBroken else Icons.Rounded.FavoriteBorder) { finish { like(chosen, all) } }
    picking.remover?.let { remover -> MenuLine(); MenuItem(remover.title, remover.icon, danger = true) { close(); picking.remove() } }
}

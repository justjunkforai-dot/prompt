package com.transformer.anyformat.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.App
import com.transformer.anyformat.music.Music
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Songs in the hand: they're pulled with the mouse to a playlist, into the queue, or onto the heart. */
internal object SongDrag {
    var tune by mutableStateOf<Tune?>(null); private set
    /** Several of them, when they were picked. */
    var all: List<Tune> = emptyList(); private set
    var at by mutableStateOf(Offset.Zero); private set
    class Goal(val says: String, val take: (List<Tune>) -> Unit) { var rect = Rect.Zero }
    val goals = LinkedHashMap<Any, Goal>()
    /** What it would fall on. */
    var over by mutableStateOf<Any?>(null); private set

    /** Where it was taken from. Back there it isn't dropped once more. */
    private var home: Any? = null
    fun begin(what: Tune, where: Offset, among: List<Tune> = emptyList(), from: Any? = null) { home = from; all = among; tune = what; move(where) }
    fun move(where: Offset) { at = where; over = goals.entries.lastOrNull { where in it.value.rect && it.key != home }?.key }
    fun end(drops: Boolean) {
        val what = tune; val goal = goals[over]; val several = all
        all = emptyList()
        tune = null; over = null
        if (!drops || what == null || goal == null) return
        if (several.isNotEmpty()) { SongPicking.now?.stop(); return goal.take(several) }
        if (what.plays) return goal.take(listOf(what))
        // An album or a playlist brings its songs.
        App.scope.launch {
            try { Music.open(what).songs.let { if (it.isEmpty()) Player.say("There are no songs in it.") else goal.take(it) } } catch (e: CancellationException) { throw e } catch (e: Throwable) { Player.say(e.asProblem.message ?: "That didn't work.") }
        }
    }
}

/** Can be pulled somewhere, maybe [with] others, but not back to where it comes [from]. */
fun Modifier.carries(tune: Tune, from: Any? = null, with: () -> List<Tune> = { emptyList() }): Modifier = if (tune.kind == "artist" || tune.kind == "mood") this else composed {
    val place = remember { Place() }
    knows(place).pointerInput(tune.id) {
        awaitEachGesture {
            val first = awaitFirstDown(requireUnconsumed = false)
            // Under the big player there are still places that take songs, but nobody sees them.
            if (first.type != PointerType.Mouse || !currentEvent.buttons.isPrimaryPressed || Player.isOpen) return@awaitEachGesture
            var isOn = false
            // Seen from the window: a page that scrolls under a hand that's still isn't a pull.
            val start = place.inWindow(first.position)
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == first.id } ?: break
                    if (!isOn && !change.isConsumed && start != null && (place.inWindow(change.position)?.let { (it - start).getDistance() } ?: 0f) > 9.dp.toPx()) { isOn = true; place.inWindow(change.position)?.let { SongDrag.begin(tune, it, with(), from) } }
                    if (isOn) { place.inWindow(change.position)?.let(SongDrag::move); change.consume() }
                    if (!change.pressed) { if (isOn) SongDrag.end(true); isOn = false; break }
                }
            } finally { if (isOn) SongDrag.end(false) }
        }
    }
}

/** Songs can be dropped here. [says] is written on what's in the hand. */
@Composable internal fun Modifier.takesSongs(key: Any, says: String, take: (List<Tune>) -> Unit): Modifier {
    val now by rememberUpdatedState(take)
    val goal = remember(key, says) { SongDrag.Goal(says) { now(it) } }
    DisposableEffect(goal) { SongDrag.goals[key] = goal; onDispose { if (SongDrag.goals[key] === goal) SongDrag.goals -= key } }
    return onGloballyPositioned { goal.rect = it.boundsInWindow() }
}

/** What's in the hand, next to the mouse. */
@Composable internal fun DragLayer() {
    val tune = SongDrag.tune ?: return
    val says = SongDrag.over?.let { SongDrag.goals[it]?.says }
    val here by animateFloatAsState(if (says != null) 1f else 0.92f, Motion.bouncy(), label = "hand")
    Row(Modifier.graphicsLayer { translationX = SongDrag.at.x + 14.dp.toPx(); translationY = SongDrag.at.y + 6.dp.toPx(); scaleX = here; scaleY = here; rotationZ = -2f }.glass(14.dp, smoked = true).padding(6.dp).widthIn(max = 300.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        val several = SongDrag.all
        Box(Modifier.size(38.dp)) {
            // Not more than three can be seen behind each other.
            for (n in minOf(several.size, 3) - 1 downTo 1) several.filter { it.id != tune.id }.getOrNull(n - 1)?.let { CoverView(it, Modifier.fillMaxSize().graphicsLayer { translationX = n * 4.dp.toPx(); rotationZ = n * 7f; alpha = 1f - n * 0.2f }, 8.dp) }
            CoverView(tune, Modifier.fillMaxSize(), 8.dp)
        }
        Column(Modifier.padding(start = if (several.size > 1) 8.dp else 0.dp, end = 10.dp)) {
            Text(if (several.size > 1) "${several.size} songs" else tune.title, style = Type.footnote.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(says ?: "Drop it on a playlist or the queue", style = Type.caption, color = Theme.second, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

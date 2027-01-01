package com.transformer.anyformat.ui

import android.text.format.DateFormat
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.Flow
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What was played, what comes, and what the app picks after that. */
@OptIn(ExperimentalFoundationApi::class) @Composable internal fun QueueView(modifier: Modifier, pulls: NestedScrollConnection) = Column(modifier.fillMaxSize()) {
    val queue = Player.queue
    val index = Player.index
    val past = remember(queue, index) { queue.take(index.coerceIn(0, queue.size)) }
    val coming = remember(queue, index) { queue.drop(index + 1) }
    val list = rememberLazyListState(past.size)
    val order = rememberCoroutineScope().let { scope -> remember { QueueOrder(list, scope) } }
    // While a song is in the hand, the list belongs to the hand.
    val rows = order.rows ?: coming
    order.told = coming
    // From here on, the app picked the songs.
    val own = rows.indexOfFirst { it.automatic }.let { if (it < 0) rows.size else it }

    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp), Arrangement.spacedBy(8.dp)) {
        Pill(Icons.Rounded.Shuffle, "Shuffle", "now-shuffle", Player.isShuffled) { Player.toggleShuffle() }
        Pill(if (Player.repeats == Player.Repeat.one) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, "Repeat", "now-repeat", Player.repeats != Player.Repeat.off, when (Player.repeats) { Player.Repeat.off -> "Off"; Player.Repeat.all -> "All songs"; Player.Repeat.one -> "This song" }) { Player.nextRepeat() }
        Pill(Icons.Rounded.AllInclusive, "Autoplay similar songs", "now-autoplay", Player.autoplays) { val on = !Player.autoplays; Prefs.set("autoplay", on); if (on) Player.plan() else Player.dropPicks() }
    }
    LazyColumn(Modifier.fillMaxSize().testTag("queue").edges().nestedScroll(pulls), list, PaddingValues(12.dp, 6.dp, 12.dp, 34.dp)) {
        items(past, { "was ${it.id}" }, { "row" }) { entry -> Song(entry, Modifier.moves().graphicsLayer { alpha = 0.55f; compositingStrategy = CompositingStrategy.ModulateAlpha }) { Player.jump(entry) } }
        item("coming", "head") {
            Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).moves(), verticalAlignment = Alignment.CenterVertically) {
                Text("Coming up", Modifier.weight(1f).semantics { heading() }, style = Type.headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                SaveQueue()
                if (coming.isNotEmpty()) Text("Clear", Modifier.tap(label = "Clear") { Feel.tap(); Player.clearComingUp() }.padding(horizontal = 8.dp, vertical = 13.dp), Color.White.copy(0.72f), style = Type.subheadline.copy(fontWeight = FontWeight.Medium))
            }
        }
        if (rows.isEmpty()) item("nothing", "nothing") { Text("Nothing else is queued.", Modifier.padding(vertical = 14.dp).moves(), Color.White.copy(0.55f), style = Type.subheadline) }
        rows(rows.take(own), order)
        if (Player.autoplays) item("mood", "mood") { Mood(Modifier.moves(), rows.size > own) }
        rows(rows.drop(own), order)
    }
}

@Composable private fun SaveQueue() {
    var menu by remember { mutableStateOf(false) }
    var isNaming by remember { mutableStateOf(false) }
    val songs = remember(Player.queue) { Player.queue.map { it.tune }.filter { !it.isLive }.distinctBy { it.id } }
    Box {
        Row(Modifier.tap(songs.isNotEmpty()) { Feel.tap(); menu = true }.testTag("queue-save").clearAndSetSemantics { contentDescription = "Save the queue as a playlist" }.heightIn(min = 44.dp).padding(horizontal = 8.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null, Modifier.size(20.dp), Color.White.copy(0.72f))
            Text("Save", color = Color.White.copy(0.72f), style = Type.subheadline.copy(fontWeight = FontWeight.Medium), maxLines = 1)
        }
        GlassMenu(menu, { menu = false }) {
            MenuItem("Save as a new playlist…", Icons.Rounded.Add) { menu = false; isNaming = true }
            MenuItem("Add to a playlist…", Icons.AutoMirrored.Rounded.PlaylistAdd) { menu = false; Library.filing = songs }
        }
    }
    if (isNaming) NameQuestion("Save the queue", "Save", remember { "Queue of " + LocalDate.now().format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(Locale.getDefault(), "dMMMM"))) }, { isNaming = false }, summary(songs)) {
        Feel.success(); Player.say("Saved as “${MusicStore.makePlaylist(it, songs).name}”")
    }
}
private fun LazyListScope.rows(rows: List<Player.Entry>, order: QueueOrder) = items(rows, { it.id }, { "row" }) { Movable(it, order) }

context(item: LazyItemScope) private fun Modifier.moves(): Modifier = with(item) { animateItem(placementSpec = spring(0.84f, 380f, IntOffset(1, 1)), fadeOutSpec = null) }

/** The upper and the lower edge of the list fade out. */
private fun Modifier.edges(): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
    val mask = Brush.verticalGradient(0f to Color.Transparent, 0.03f to Color.Black, 0.9f to Color.Black, 1f to Color.Transparent)
    onDrawWithContent { drawContent(); drawRect(mask, blendMode = BlendMode.DstIn) }
}

@Composable private fun RowScope.Pill(icon: ImageVector, name: String, tag: String, on: Boolean, about: String = if (on) "On" else "Off", action: () -> Unit) {
    val part by animateFloatAsState(if (on) 1f else 0f, Springs.touch, label = "pill")
    Box(Modifier.weight(1f).height(46.dp).testTag(tag).tap(scale = 0.94f) { Feel.tap(); action() }.semantics { contentDescription = name; stateDescription = about; selected = on }, Alignment.Center) {
        Spacer(Modifier.fillMaxWidth().height(38.dp).background(Color.White.copy(0.12f), CircleShape))
        Spacer(Modifier.fillMaxWidth().height(38.dp).graphicsLayer { alpha = part.coerceIn(0f, 1f); scaleX = mix(0.9f, 1f, part); scaleY = scaleX }.background(Color.White.copy(0.9f), CircleShape))
        Icon(icon, null, Modifier.size(21.dp), androidx.compose.ui.graphics.lerp(Color.White, Color.Black, part.coerceIn(0f, 1f)))
    }
}

/** What kind of songs the app adds. */
@Composable private fun Mood(modifier: Modifier, hasPicks: Boolean) = Column(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp)) {
    Row(Modifier.semantics(mergeDescendants = true) { heading() }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Icon(Icons.Rounded.AllInclusive, null, Modifier.size(19.dp), Color.White)
        Text("Autoplay", style = Type.headline, maxLines = 1)
        Text(if (hasPicks) "Similar songs play on" else "Similar songs come when the queue ends", Modifier.weight(1f), Color.White.copy(0.5f), style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Segments(Flow.Mood.entries.map { it to it.title }, Flow.Mood.entries.firstOrNull { it.name == Prefs.text("flow-mood") } ?: Flow.Mood.balanced, Modifier.testTag("flow-mood").semantics { contentDescription = "What to play next" }) {
        Feel.tick(); Prefs.set("flow-mood", it.name); Player.pickAgain()
    }
}

@OptIn(ExperimentalFoundationApi::class) @Composable private fun Song(entry: Player.Entry, modifier: Modifier = Modifier, end: @Composable RowScope.() -> Unit = {}, onTap: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(modifier.canCrumble(entry.id).fillMaxWidth().heightIn(min = 60.dp).press(label = "Play", role = null, onHold = { Feel.hold(); menu = true }) { Feel.tap(); onTap() }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box {
            CoverView(entry.tune, Modifier.size(46.dp), 7.dp)
            GlassMenu(menu, { menu = false }) {
                val place = Player.comingUp.indexOfFirst { it.id == entry.id }
                if (place >= 0) { MenuItem("Remove from the queue", Icons.Rounded.PlaylistRemove) { menu = false; Dust.away(listOf(entry.id)) { val now = Player.comingUp.indexOfFirst { it.id == entry.id }; if (now >= 0) Player.remove(setOf(now)) } }; MenuLine() }
                TuneMenuItems(entry.tune) { menu = false }
            }
        }
        Column(Modifier.weight(1f).padding(vertical = 5.dp)) {
            Text(entry.tune.title, style = Type.subheadline.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            (entry.tune.artist ?: entry.tune.detail)?.takeIf { it.isNotEmpty() }?.let { Text(it, color = Color.White.copy(0.6f), style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            entry.reason?.let { Text(it, color = Color.White.copy(0.42f), style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        end()
    }
}

/** A song that can be taken by its handle and put somewhere else, or thrown out to the left. */
@Composable private fun LazyItemScope.Movable(entry: Player.Entry, order: QueueOrder) {
    val isHeld = order.held == entry.id
    val lift by animateFloatAsState(if (isHeld) 1f else 0f, Springs.touch, label = "lift")
    val scope = rememberCoroutineScope()
    val away = remember { Moving(0f, scope) }
    val mine = rememberUpdatedState(entry)
    fun shift(by: Int) { val place = Player.comingUp.indexOfFirst { it.id == mine.value.id }; if (place >= 0) Player.move(place, place + by) }
    fun remove() { val place = Player.comingUp.indexOfFirst { it.id == mine.value.id }; if (place >= 0) Player.remove(setOf(place)) }
    Box((if (isHeld) Modifier else Modifier.moves()).zIndex(if (isHeld) 1f else 0f)
        .graphicsLayer { translationY = if (isHeld) order.shift(entry.id) else 0f; scaleX = 1 + 0.025f * lift; scaleY = scaleX }
        .semantics { customActions = listOf(CustomAccessibilityAction("Move up") { shift(-1); true }, CustomAccessibilityAction("Move down") { shift(1); true }, CustomAccessibilityAction("Remove from the queue") { remove(); true }) }) {
        // It opens as far as the song is pulled aside.
        Box(Modifier.matchParentSize().drawBehind {
            val wide = (-away.value - 8.dp.toPx()).coerceAtMost(size.width)
            if (wide > 0) drawRoundRect(Color(0xFFE5484D), Offset(size.width - wide, 4.dp.toPx()), Size(wide, size.height - 8.dp.toPx()), CornerRadius(minOf(14.dp.toPx(), wide / 2)), alpha = (wide / 40.dp.toPx()).coerceAtMost(0.85f))
        }, Alignment.CenterEnd) {
            Icon(Icons.Rounded.Delete, null, Modifier.padding(end = 20.dp).size(22.dp).graphicsLayer { val far = ((-away.value - 40.dp.toPx()) / 40.dp.toPx()).coerceIn(0f, 1.15f); scaleX = far; scaleY = far }, Color.White)
        }
        Song(entry, Modifier.graphicsLayer { translationX = away.value }
            .drawBehind {
                // In the hand it's a pane of its own: what it passes can't shine through.
                if (lift <= 0) return@drawBehind
                val out = 8.dp.toPx() * lift; val round = CornerRadius(16.dp.toPx())
                drawRoundRect(Color(0xFF26282E), Offset(-out, 0f), Size(size.width + 2 * out, size.height), round, alpha = 0.97f * lift.coerceIn(0f, 1f))
                drawRoundRect(Color.White, Offset(-out, 0f), Size(size.width + 2 * out, size.height), round, Stroke(0.8.dp.toPx()), 0.16f * lift.coerceIn(0f, 1f))
            }
            .pointerInput(Unit) {
                val tracker = VelocityTracker()
                var isFar = false
                fun over(speed: Float) {
                    if (away.value + speed * 0.12f < -size.width * 0.42f) { Feel.land(); away.go(-size.width * 1.1f, Springs.of(0.28f, 1f, 1f), speed) { remove() } } else away.go(0f, Springs.of(0.36f, 0.8f, 0.5f), speed)
                }
                detectHorizontalDragGestures({ tracker.resetTracking(); isFar = false }, { over(tracker.calculateVelocity().x) }, { over(0f) }) { change, by ->
                    change.consume(); tracker.addPointerInputChange(change)
                    away.set((away.value + by).coerceAtMost(0f))
                    val now = away.value < -size.width * 0.42f
                    if (now != isFar) { isFar = now; Feel.tick() }
                }
            }, end = {
            if (entry.automatic) Icon(Icons.Rounded.AllInclusive, "Added by autoplay", Modifier.size(16.dp), Color.White.copy(0.42f))
            Box(Modifier.size(46.dp).pointerInput(Unit) {
                detectDragGestures({ order.take(mine.value.id) }, { order.drop() }, { order.drop() }) { change, by -> change.consume(); order.pull(by.y) }
            }.semantics { contentDescription = "Move ${entry.tune.title}" }, Alignment.Center) { Icon(Icons.Rounded.DragHandle, null, Modifier.size(22.dp), Color.White.copy(0.5f)) }
        }) { Player.jump(entry) }
    }
}

/** The order of the songs while one of them is in the hand. The player hears of it when it's put down. */
@Stable internal class QueueOrder(private val list: LazyListState, private val scope: CoroutineScope) {
    var held by mutableStateOf<String?>(null); private set
    var rows by mutableStateOf<List<Player.Entry>?>(null); private set
    var told: List<Player.Entry> = emptyList()
    /** Where the upper edge of the song in the hand is, in the list. */
    private var top by mutableFloatStateOf(0f)
    private var pushes: Job? = null
    /** What's still to be said about the song that was put down and is on its way to its place. It's said sooner when the next one is taken, or when the queue is left. */
    private var landing: (() -> Unit)? = null
    private fun land() { val it = landing; landing = null; it?.invoke() }
    private fun row(id: String): LazyListItemInfo? { val shown = list.layoutInfo.visibleItemsInfo; for (n in shown.indices) if (shown[n].key == id) return shown[n]; return null }
    fun shift(id: String): Float = top - (row(id)?.offset?.toFloat() ?: top)

    fun take(id: String) {
        val row = row(id) ?: return
        if (landing != null) { land(); told = Player.comingUp }
        pushes?.cancel()
        Feel.hold()
        rows = told; held = id; top = row.offset.toFloat()
        // Near an edge, the list comes along.
        pushes = scope.launch {
            while (true) withFrameNanos {
                val info = list.layoutInfo
                val high = row(id)?.size ?: return@withFrameNanos
                val room = high * 1.1f
                val over = when { top < info.viewportStartOffset + room -> top - info.viewportStartOffset - room; top + high > info.viewportEndOffset - room -> top + high - info.viewportEndOffset + room; else -> 0f }
                if (over != 0f && list.dispatchRawDelta(over.coerceIn(-room, room) * 0.14f) != 0f) settle()
            }
        }
    }
    fun pull(by: Float) { top += by; settle() }
    /** Makes room where the hand is. */
    private fun settle() {
        val id = held ?: return
        val now = rows ?: return
        val mine = row(id) ?: return
        val middle = top + mine.size / 2f
        val over = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key != id && middle >= it.offset && middle < it.offset + it.size } ?: return
        val from = now.indexOfFirst { it.id == id }
        if (from < 0) return
        // They only give way when their middle has been passed: otherwise two of different height would swap forever.
        val isBelow = over.index > mine.index
        if (if (isBelow) middle < over.offset + over.size / 2f else middle > over.offset + over.size / 2f) return
        if (over.key == "mood") {
            // Across the line between the user's songs and the app's.
            Feel.tick()
            rows = now.toMutableList().apply { set(from, now[from].copy(automatic = isBelow)) }
            return
        }
        val to = now.indexOfFirst { it.id == over.key }
        if (to < 0) return
        Feel.tick()
        // Keeps the list where it is when its first row changes places.
        if (list.firstVisibleItemIndex == minOf(over.index, mine.index)) list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        rows = now.toMutableList().apply { add(to, removeAt(from)) }
    }
    fun drop() {
        val id = held ?: return
        // A song that began in the meantime isn't among those that come any more.
        val left = told.mapTo(HashSet()) { it.id }
        val now = rows?.filter { it.id in left } ?: return
        pushes?.cancel()
        val from = told.indexOfFirst { it.id == id }
        val to = now.indexOfFirst { it.id == id }
        val moves = from >= 0 && (to != from || told[from].automatic && !now[to].automatic)
        val mine = { if (moves) { Feel.land(); Player.move(from, to) }; held = null; rows = null }
        landing = mine
        pushes = scope.launch {
            try {
                val far = shift(id)
                if (abs(far) > 1 && !Frames.still) animate(far, 0f, 0f, Springs.of(0.3f, 0.84f, 0.5f)) { value, _ -> row(id)?.let { top = it.offset + value } }
            } finally { if (landing === mine) land() }
        }
    }
}

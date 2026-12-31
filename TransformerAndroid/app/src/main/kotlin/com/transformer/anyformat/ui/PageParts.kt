package com.transformer.anyformat.ui

import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.transformer.anyformat.music.Tune
import kotlin.math.abs

/** What pages know outlives them for a while: coming back from a song's album, everything is there at once and in its place. */
private val memories = LruCache<String, Any>(40)
@Suppress("UNCHECKED_CAST") @Composable fun <T : Any> rememberKept(make: () -> T): T {
    val key = rememberSpot()
    return remember(key) { memories[key] as T? ?: make().also { memories.put(key, it) } }
}

/** Together with the room that a camera or the system's buttons need at the sides when the phone lies down. */
@Composable fun PaddingValues.withSides(top: Dp = 0.dp, isUnderHeader: Boolean = true): PaddingValues {
    val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal).asPaddingValues()
    val way = LocalLayoutDirection.current
    return PaddingValues(sides.calculateStartPadding(way), (if (isUnderHeader) calculateTopPadding() else 0.dp) + top, sides.calculateEndPadding(way), calculateBottomPadding())
}

@Composable fun PaddingValues.calculateStart(): Dp = calculateStartPadding(LocalLayoutDirection.current)
@Composable fun PaddingValues.calculateEnd(): Dp = calculateEndPadding(LocalLayoutDirection.current)

/** Where rows of songs stand: the three dots at the end bring some room of their own. */
fun Modifier.asRow(): Modifier = padding(start = 20.dp, end = 8.dp)

/** A name for each row. The same song can be on a page twice, and a list that finds two rows with one name falls apart. */
fun keysOf(tunes: List<Tune>): List<String> {
    val times = HashMap<String, Int>(tunes.size * 2)
    return tunes.map { val n = times.merge(it.id, 1, Int::plus)!!; if (n == 1) it.id else "${it.id} #$n" }
}
/** Songs below each other. [keys] come from [keysOf]. */
fun LazyListScope.tuneRows(tunes: List<Tune>, keys: List<String>, among: List<Tune> = tunes, numbered: Boolean = false, after: Int = 0, picking: SongPicking? = null, more: (Int) -> (@Composable ColumnScope.(() -> Unit) -> Unit)? = { null }) =
    itemsIndexed(tunes, { n, _ -> keys[n] }, { _, _ -> "tune" }) { n, tune ->
        val place = Modifier.animateItem().comes(after + n).asRow()
        if (picking == null) TuneRow(tune, place, among, numbered, more = more(n)) else Pickable(tune, picking, place) { TuneRow(tune, Modifier, among, numbered, !picking.isOn, more(n)) }
    }

/** The three dots of a page. */
@Composable fun GlassMore(label: String = "More", items: @Composable ColumnScope.(() -> Unit) -> Unit) = Box {
    var isOpen by remember { mutableStateOf(false) }
    GlassIcon(Icons.Rounded.MoreHoriz, label) { isOpen = true }
    GlassMenu(isOpen, { isOpen = false }) { items { isOpen = false } }
}

/** One of several choices in a row that scrolls. */
@Composable fun Pill(text: String, isOn: Boolean, modifier: Modifier = Modifier, onTap: () -> Unit) =
    Box(modifier.tap(scale = 0.94f, role = Role.Tab) { Feel.tick(); onTap() }.semantics { selected = isOn }.heightIn(min = 44.dp), Alignment.Center) {
        Box(Modifier.background(if (isOn) Theme.silver else quiet, CircleShape).heightIn(min = 34.dp).padding(horizontal = 14.dp, vertical = 6.dp), Alignment.Center) { Text(text, style = Type.subheadline.copy(fontWeight = FontWeight.Medium), color = if (isOn) Color.Black else Color.White, maxLines = 1) }
    }
private val quiet = androidx.compose.ui.graphics.SolidColor(Color.White.copy(0.08f))

/** Something small to tap inside of a pane. */
@Composable fun SmallButton(text: String, icon: ImageVector?, modifier: Modifier = Modifier, onTap: () -> Unit) =
    Row(modifier.tap(scale = 0.96f, onTap = onTap).pane(14.dp).heightIn(min = 46.dp).padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        icon?.let { Icon(it, null, Modifier.size(18.dp), Color.White) }
        Text(text, style = Type.subheadline.copy(fontWeight = FontWeight.Medium), maxLines = 1, autoSize = fitting(Type.subheadline))
    }
/** Letters that get a little smaller before a word would have to be cut off. */
fun fitting(style: TextStyle) = TextAutoSize.StepBased(style.fontSize * 0.68f, style.fontSize, 0.5.sp)

/** A switch on a pane of its own. */
@Composable fun PaneSwitch(title: String, about: String, on: Boolean, modifier: Modifier = Modifier, tag: String = "", icon: ImageVector? = null, change: (Boolean) -> Unit) = Box(modifier.pane(16.dp)) { SwitchRow(title, about, on, tag, icon, change) }
/** The whole line switches, not only the switch. */
@Composable fun SwitchRow(title: String, about: String?, on: Boolean, tag: String = "", icon: ImageVector? = null, change: (Boolean) -> Unit) =
    SettingRow(title, Modifier.testTag(tag).semantics(mergeDescendants = true) { stateDescription = if (on) "On" else "Off" }, about, icon, { Feel.tick(); change(!on) }) { SilverSwitch(on, change = { Feel.tick(); change(it) }) }

/** A part of the settings: its name, a pane, and maybe a word about it. */
@Composable fun Section(title: String?, modifier: Modifier = Modifier, about: String? = null, content: @Composable ColumnScope.() -> Unit) = Column(modifier.fillMaxWidth().padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp)) {
    title?.let { Text(it, Modifier.padding(horizontal = 14.dp).semantics { heading() }, style = Type.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Theme.second) }
    Column(Modifier.fillMaxWidth().pane(20.dp), content = content)
    about?.let { Text(it, Modifier.padding(horizontal = 14.dp), style = Type.footnote, color = Theme.third) }
}
/** One list among others: its picture, its name, and a word about it. [items] are for its menu, when it's held. */
@Composable fun ListRow(name: String, about: String, modifier: Modifier = Modifier, tag: String = "", picture: @Composable (Modifier) -> Unit, end: @Composable RowScope.() -> Unit = { Onward() }, items: (@Composable ColumnScope.(() -> Unit) -> Unit)? = null, onTap: () -> Unit) {
    val held = remember { Held() }
    Box(modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Row((if (items != null) Modifier.tapOrHold(held, 0.982f, lights = true, onTap = onTap) else Modifier.tap(scale = 0.982f, onTap = onTap)).testTag(tag).fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 5.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            picture(Modifier.size(54.dp))
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Text(name, style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(about, style = Type.footnote, color = Theme.second, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            end()
        }
        if (items != null) HeldMenu(held, items)
    }
}
/** Between two lines of a [Section]. */
@Composable fun Line() = Box(Modifier.fillMaxWidth().padding(start = 16.dp).heightIn(min = 0.7.dp, max = 0.7.dp).background(Color.White.copy(0.08f)))
@Composable fun RowScope.Onward() = Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), Theme.third)
/** What's chosen, at the end of a line. */
@Composable fun Chosen(text: String) = Text(text, style = Type.subheadline.even, color = Theme.second, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** A line that lets one choose from a menu. */
@Composable fun <T> ChoiceRow(title: String, choices: List<Pair<T, String>>, chosen: T, modifier: Modifier = Modifier, about: String? = null, choose: (T) -> Unit) = Box(modifier) {
    var isOpen by remember { mutableStateOf(false) }
    val name = choices.firstOrNull { it.first == chosen }?.second ?: ""
    SettingRow(title, Modifier.semantics { stateDescription = name }, about, onTap = { isOpen = true }) { Chosen(name); Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), Theme.third) }
    Box(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp)) { GlassMenu(isOpen, { isOpen = false }) { for ((value, text) in choices) MenuItem(text, chosen = value == chosen) { isOpen = false; Feel.tick(); choose(value) } } }
}

/** A line with something to drag. [done] comes when the finger leaves. */
@Composable fun SliderRow(title: String, text: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, tag: String, about: String? = null, done: () -> Unit = {}, change: (Float) -> Unit) = Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(2.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) { Text(title, Modifier.weight(1f), style = Type.body); Chosen(text) }
    val state = remember(range, steps) { SliderState(value, steps, range) }
    state.value = value
    Slider(state, { if (it != value) { Feel.tick(); change(it) } }, Modifier.testTag(tag).semantics { contentDescription = title; stateDescription = text }, onValueChangeFinished = done,
        colors = SliderDefaults.colors(Color.White, Color.White.copy(0.75f), Color.Transparent, Color.White.copy(0.14f), Color.Transparent),
        thumb = { Box(Modifier.size(22.dp).background(Theme.silver, CircleShape)) },
        track = {
            val part = (value - range.start) / (range.endInclusive - range.start)
            // Something that has a middle fills up from there.
            val middle = if (range.start < 0f) 0.5f else 0f
            Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                val round = CornerRadius(size.height / 2)
                drawRoundRect(Color.White.copy(0.14f), cornerRadius = round)
                val from = minOf(part, middle) * size.width
                drawRoundRect(Color.White.copy(0.75f), Offset(from, 0f), Size(abs(part - middle) * size.width, size.height), round)
            }
        })
    about?.let { Text(it, style = Type.footnote, color = Theme.second) }
}

/** Asks for a name. */
@Composable fun NameQuestion(title: String, button: String, before: String = "", close: () -> Unit, text: String? = null, done: (String) -> Unit) {
    var name by remember { mutableStateOf(before) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val finish = { close(); done(name) }
    Alert(title, text, close, {
        Field(name, { name = it }, "Name", Modifier.padding(top = 4.dp).focusRequester(focus).testTag("name-field"), keyboard = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), actions = KeyboardActions(onDone = { finish() }))
    }, buttons = listOf(AlertButton(button, strong = true) { done(name) }, AlertButton("Cancel")))
}

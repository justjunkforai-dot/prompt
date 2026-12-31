package com.transformer.anyformat.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.Paths
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

// Pieces that several screens of the Files tab are made of.

/** As [Page], for places inside of a file: [leave] says where the arrow leads, and the header can go away ([isBare]) so that a film has the screen for itself. */
@Composable fun Frame(title: String, leave: () -> Unit, modifier: Modifier = Modifier, word: String = "Back", about: String? = null, isBare: Boolean = false, end: @Composable RowScope.() -> Unit = {}, content: @Composable (PaddingValues) -> Unit) = Box(modifier.fillMaxSize()) {
    val source = rememberGlassSource()
    val top = headerHeight()
    Box(Modifier.fillMaxSize().glassSource(source)) { content(PaddingValues(top = top + 4.dp, bottom = LocalBars.current + 16.dp)) }
    AnimatedVisibility(!isBare, enter = fadeIn() + slideInVertically { -it / 2 }, exit = fadeOut() + slideOutVertically { -it / 2 }) {
        Spacer(Modifier.fillMaxWidth().height(top + 22.dp).background(Brush.verticalGradient(listOf(Theme.ink.copy(0.92f), Theme.ink.copy(0.75f), Color.Transparent))))
        CompositionLocalProvider(LocalGlass provides source) {
            Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).height(56.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                GlassIcon(if (word == "Back") Icons.AutoMirrored.Rounded.ArrowBack else Icons.Rounded.Close, word, onTap = leave)
                Column(Modifier.weight(1f)) {
                    Text(title, Modifier.semantics { heading() }, style = Type.headline, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    about?.let { Text(it, style = Type.caption, color = Theme.second, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                end()
            }
        }
    }
}

/** A glass button in a header: words where there's room for them, otherwise only the picture. */
@Composable fun GlassPill(text: String, icon: ImageVector, isShort: Boolean, onTap: () -> Unit) {
    if (isShort) return GlassIcon(icon, text, onTap = onTap)
    Box(Modifier.height(42.dp).glass(21.dp).tap(onTap = onTap).padding(horizontal = 16.dp), Alignment.Center) { Text(text, style = Type.subheadline.copy(fontWeight = FontWeight.SemiBold), maxLines = 1) }
}

/** What a list keeps free: [sides] left and right (more next to a camera), and above and below what the page says. */
@Composable fun PaddingValues.with(sides: Dp, top: Dp = 0.dp, bottom: Dp = 0.dp): PaddingValues {
    val way = LocalLayoutDirection.current
    val edge = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal).asPaddingValues()
    return PaddingValues(edge.calculateStartPadding(way) + sides, calculateTopPadding() + top, edge.calculateEndPadding(way) + sides, calculateBottomPadding() + bottom)
}

@Composable fun Busy(text: String, modifier: Modifier = Modifier) = Centered(modifier) {
    Column(Modifier.padding(32.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
        CircularProgressIndicator(Modifier.size(30.dp), Color.White, 2.5.dp, Color.White.copy(0.12f))
        Text(text, style = Type.subheadline, color = Theme.second, textAlign = TextAlign.Center)
    }
}

/** A handle at the edge of long things, which comes with the first movement and can be pulled. */
@Composable fun BoxScope.Scrubber(part: () -> Float, isMoving: () -> Boolean, room: PaddingValues, hint: () -> String = { "" }, jump: (Float) -> Unit) {
    var isHeld by remember { mutableStateOf(false) }
    var tall by remember { mutableIntStateOf(0) }
    val light = remember { Animatable(0f) }
    val moving by rememberUpdatedState(isMoving)
    val going by rememberUpdatedState(jump)
    val where by rememberUpdatedState(part)
    LaunchedEffect(Unit) { snapshotFlow { isHeld || moving() }.collectLatest { on -> if (on) light.animateTo(1f, tween(120)) else if (light.value > 0) { delay(1100); light.animateTo(0f, Motion.fade()) } } }
    val long = with(LocalDensity.current) { 58.dp.toPx() }
    val thick by animateDpAsState(if (isHeld) 9.dp else 5.dp, Motion.snappy(), label = "handle")
    Box(Modifier.align(Alignment.CenterEnd).padding(top = room.calculateTopPadding(), bottom = room.calculateBottomPadding()).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End)).fillMaxHeight().onSizeChanged { tall = it.height }) {
        Row(Modifier.align(Alignment.TopEnd).graphicsLayer { translationY = where() * (tall - long); alpha = light.value }.height(58.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            if (isHeld) Text(hint(), Modifier.background(Color(0xF0232529), CircleShape).padding(horizontal = 14.dp, vertical = 7.dp), style = Type.footnote.copy(fontWeight = FontWeight.SemiBold))
            Box(Modifier.size(30.dp, 58.dp).pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    // It's not in the way as long as nobody sees it.
                    if (light.value < 0.4f) return@awaitEachGesture
                    down.consume()
                    isHeld = true
                    Feel.tick()
                    val start = where()
                    var way = 0f
                    try {
                        while (true) {
                            // The handle moves along under the finger, so what counts is the way from event to event, plus what the handle did itself.
                            val before = where()
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val room = (tall - long).coerceAtLeast(1f)
                            way = (before - start) * room + change.position.y - down.position.y
                            going((start + way / room).coerceIn(0f, 1f))
                            change.consume()
                        }
                    } finally { isHeld = false }
                }
            }, Alignment.CenterEnd) { Box(Modifier.padding(end = 4.dp).size(thick, 50.dp).background(Color.White.copy(if (isHeld) 0.9f else 0.5f), CircleShape)) }
        }
    }
}

/** Looking for words in a text or a table. */
@Stable class Finder {
    var isOpen by mutableStateOf(false)
    var words by mutableStateOf("")
    var count by mutableIntStateOf(0)
    var at by mutableIntStateOf(0)
    fun close() { isOpen = false; words = "" }
    fun step(by: Int) { if (count > 0) at = (at + by + count) % count }
}
@Composable fun FindBar(finder: Finder, hint: String, room: PaddingValues) = AnimatedVisibility(finder.isOpen, Modifier.padding(room.with(14.dp).let { PaddingValues(it.calculateStartPadding(LocalLayoutDirection.current), room.calculateTopPadding(), it.calculateEndPadding(LocalLayoutDirection.current)) }), enter = fadeIn() + slideInVertically { -it / 3 }, exit = fadeOut() + slideOutVertically { -it / 3 }) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Box(Modifier.background(Color(0xF0141518), CircleShape)) {
        Field(finder.words, { finder.words = it; finder.at = 0 }, hint, Modifier.focusRequester(focus), Icons.Rounded.Search, KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Search), KeyboardActions(onSearch = { finder.step(1) })) {
            if (finder.words.isNotEmpty()) {
                Text(if (finder.count == 0) "Nothing" else "${finder.at + 1} of ${finder.count}", style = Type.footnote, color = Theme.second)
                IconTap(Icons.Rounded.KeyboardArrowUp, "Previous hit", Modifier.height(24.dp), room = 34.dp, enabled = finder.count > 0) { finder.step(-1) }
                IconTap(Icons.Rounded.KeyboardArrowDown, "Next hit", Modifier.height(24.dp), room = 34.dp, enabled = finder.count > 0) { finder.step(1) }
            }
            IconTap(Icons.Rounded.Close, "Close the search", Modifier.height(24.dp), size = 20.dp, room = 34.dp, onTap = finder::close)
        }
    }
}

/** For a new name. Only what's before the ending is chosen, so that typing leaves the ending alone. */
@Composable fun NameField(name: String, change: (String) -> Unit, done: () -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue(name, TextRange(0, Paths.stem(name).length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BasicTextField(value, { value = it; change(it.text) }, Modifier.fillMaxWidth().pane(16.dp).focusRequester(focus).padding(horizontal = 14.dp, vertical = 13.dp).semantics { contentDescription = "Name" }, textStyle = Type.body.copy(color = Color.White), cursorBrush = SolidColor(Color.White),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { done() }), singleLine = true)
}

/** "3 of 12", in passing. */
@Composable fun BoxScope.PassingNote(text: String, isMoving: () -> Boolean, room: PaddingValues) {
    val light = remember { Animatable(0f) }
    val moving by rememberUpdatedState(isMoving)
    LaunchedEffect(Unit) { snapshotFlow { moving() }.collectLatest { on -> if (on) light.animateTo(1f, tween(140)) else { if (light.value == 0f) light.snapTo(1f); delay(1600); light.animateTo(0f, Motion.fade()) } } }
    Text(text, Modifier.align(Alignment.BottomCenter).padding(bottom = room.calculateBottomPadding()).graphicsLayer { alpha = light.value }.background(Color(0xE6191A1D), CircleShape).padding(horizontal = 14.dp, vertical = 7.dp), style = Type.footnote.copy(fontWeight = FontWeight.SemiBold))
}

/** A line of small round choices. */
@Composable fun Chip(text: String, isChosen: Boolean, modifier: Modifier = Modifier, onTap: () -> Unit) = Box(modifier.tap(onTap = onTap).background(if (isChosen) Color.White else Color.White.copy(0.09f), CircleShape).padding(horizontal = 14.dp, vertical = 8.dp).widthIn(min = 24.dp), Alignment.Center) {
    Text(text, style = Type.subheadline.copy(fontWeight = FontWeight.Medium), color = if (isChosen) Color.Black else Color.White, maxLines = 1)
}

/** For something that went wrong or isn't there. */
@Composable fun Notice(icon: ImageVector, text: String, modifier: Modifier = Modifier, title: String? = null, buttons: @Composable () -> Unit = {}) = Centered(modifier) {
    Column(Modifier.widthIn(max = 420.dp).padding(32.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
        SilverIcon(icon, 40.dp)
        title?.let { Text(it, style = Type.headline, textAlign = TextAlign.Center) }
        Text(text, style = Type.subheadline, color = if (title == null) Color.White else Theme.second, textAlign = TextAlign.Center)
        Column(Modifier.padding(top = 6.dp).widthIn(max = 300.dp), Arrangement.spacedBy(10.dp)) { buttons() }
    }
}

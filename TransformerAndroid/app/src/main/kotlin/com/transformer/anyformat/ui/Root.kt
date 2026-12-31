package com.transformer.anyformat.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Vault
import com.transformer.anyformat.music.Player
import java.io.File

/** How much of the bottom belongs to the floating bars, the system's own included: the last thing on every screen ends above it. */
val LocalBars = compositionLocalOf { 0.dp }

@Composable fun Root() = TransformerTheme {
    val way = Doors.way
    LaunchedEffect(way) { way?.let(Doors::enter) }
    Box(Modifier.fillMaxSize().background(Theme.ink).semantics { testTagsAsResourceId = true }) {
        Tabs(Modifier.fillMaxSize().then(if (Player.isOpen || Library.tool != null) Modifier.clearAndSetSemantics {} else Modifier))
        PlayerCard()
        SkyLayer()
        ToolLayer()
    }
    PrivateWindow()
    PlayerSheets()
    Library.converting?.let { Sheet({ Library.converting = null }) { ConvertSheet(it) { Library.converting = null } } }
    Library.moving?.let { Sheet({ Library.moving = null }) { MoveSheet(it) { Library.moving = null } } }
    Library.informing?.let { Sheet({ Library.informing = null }, "Info") { InfoSheet(it) } }
    Library.linking?.let { Sheet({ Library.linking = null }) { LinkSheet(it) { Library.linking = null } } }
    Library.filing?.let { Sheet({ Library.filing = null }, "Add to playlist") { FilingSheet(it) { Library.filing = null } } }
    Library.failure?.let { Alert("Something went wrong", it, { Library.failure = null }) }
    Library.note?.let { Alert("Partly done", it, { Library.note = null }) }
    Library.passwordRequest?.let { PasswordQuestion(it) }
}

@Composable private fun PasswordQuestion(request: Library.PasswordRequest) {
    var password by remember(request) { mutableStateOf("") }
    val open = { Library.passwordAnswered(); request.retry(password) }
    Alert("Password needed", (if (request.wasWrong) "That password didn't work. " else "") + "“${request.name}” is locked.", Library::passwordAnswered, {
        Field(password, { password = it }, "Password", keyboard = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go), actions = KeyboardActions(onGo = { open() }), secret = true)
    }, listOf(AlertButton("Open", strong = true, enabled = password.isNotEmpty()) { request.retry(password) }, AlertButton("Cancel")))
}

/** A place to type in. */
@Composable fun Field(text: String, change: (String) -> Unit, hint: String, modifier: Modifier = Modifier, icon: ImageVector? = null, keyboard: KeyboardOptions = KeyboardOptions.Default, actions: KeyboardActions = KeyboardActions.Default, secret: Boolean = false, lines: Int = 1, end: @Composable () -> Unit = {}) =
    androidx.compose.foundation.text.BasicTextField(text, change, modifier.fillMaxWidth(), textStyle = Type.body.copy(color = Color.White), cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White), keyboardOptions = keyboard, keyboardActions = actions,
        singleLine = lines == 1, maxLines = lines, minLines = lines, visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None) { field ->
        Row(Modifier.pane(if (lines == 1) 23.dp else 16.dp).padding(horizontal = 14.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp), if (lines == 1) Alignment.CenterVertically else Alignment.Top) {
            icon?.let { Icon(it, null, Modifier.size(20.dp), Theme.second) }
            Box(Modifier.weight(1f)) { if (text.isEmpty()) Text(hint, style = Type.body, color = Theme.third, maxLines = lines, overflow = TextOverflow.Ellipsis); field() }
            end()
        }
    }

@Composable private fun Tabs(modifier: Modifier) {
    val source = rememberGlassSource()
    val holder = rememberSaveableStateHolder()
    val density = LocalDensity.current
    var bars by remember { mutableIntStateOf(0) }
    val typing = WindowInsets.imeAnimationTarget.asPaddingValues().calculateBottomPadding() > WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() && Sheets.open == 0
    Box(modifier.graphicsLayer { alpha = if (CardState.covers) 0f else 1f }) {
        Box(Modifier.fillMaxSize().glassSource(source)) {
            Backdrop()
            CompositionLocalProvider(LocalBars provides with(density) { bars.toDp() }) {
                holder.SaveableStateProvider(Library.tab) {
                    if (Library.tab == Library.Tab.music) Stack(Library.music, pop = { Library.music = Library.music.dropLast(1) }, root = { MusicFrontScreen() }) { MusicRouteScreen(it) }
                    else Stack(Library.path, pop = { Library.path = Library.path.dropLast(1) }, root = { FolderScreen(Paths.documents) }) { PlaceScreen(it) }
                }
            }
        }
        // What scrolls away under the bars gets darker, so that nothing in there fights with them.
        Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(with(density) { bars.toDp() } + 30.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Theme.ink.copy(0.85f)))))
        CompositionLocalProvider(LocalGlass provides source) {
            // They'd ride on the keyboard, where the room is needed for what's found.
            if (!typing && !(if (Library.tab == Library.Tab.files) Library.isSelecting else Library.isPicking)) Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 620.dp).fillMaxWidth().onSizeChanged { bars = it.height }.navigationBarsPadding().padding(horizontal = 12.dp).padding(bottom = 6.dp, top = 6.dp), Arrangement.spacedBy(8.dp)) {
                ActivityBar()
                MiniPlayer()
                TabBar()
            } else Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { bars = it.height }.navigationBarsPadding())
        }
    }
}

@Composable private fun TabBar() = Row(Modifier.fillMaxWidth().height(58.dp).glass(29.dp).padding(4.dp)) {
    for ((tab, name, icon) in listOf(Triple(Library.Tab.music, "Music", Icons.Rounded.MusicNote), Triple(Library.Tab.files, "Files", Icons.Rounded.Folder))) {
        val on = Library.tab == tab
        val light by animateFloatAsState(if (on) 1f else 0f, Motion.snappy(), label = "tab")
        Column(Modifier.weight(1f).fillMaxSize().tap(scale = 0.94f) {
            Feel.tick()
            // Once more goes back to where the tab begins.
            if (on) { if (tab == Library.Tab.music) Library.music = emptyList() else Library.path = emptyList() } else Library.tab = tab
        }.clip(CircleShape).background(Color.White.copy(0.13f * light)).semantics { selected = on; contentDescription = name }, Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(icon, null, Modifier.size(23.dp), Color.White.copy(0.55f + 0.45f * light))
            Text(name, style = Type.caption.copy(fontWeight = FontWeight.Medium), color = Color.White.copy(0.55f + 0.45f * light))
        }
    }
}

/** Progress of what's running (a conversion and a download can run side by side), then a pointer to the result. */
@Composable private fun ActivityBar() = Column(Modifier.animateContentSize(Motion.snappy()), Arrangement.spacedBy(8.dp)) {
    val active = Library.active
    for (job in active) Row(Modifier.fillMaxWidth().glass(24.dp, smoked = true).padding(horizontal = 16.dp, vertical = 11.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
            Text(if (job.isPrivate && !Vault.isOpen) "Working on a private file" else job.title, style = Type.subheadline.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            val part by animateFloatAsState(job.progress.toFloat(), label = "progress")
            if (job.progress > 0) LinearProgressIndicator({ part }, Modifier.fillMaxWidth().height(4.dp), Color.White, Color.White.copy(0.18f), gapSize = 0.dp, drawStopIndicator = {}) else LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp), Color.White, Color.White.copy(0.18f), gapSize = 0.dp)
            if (job.detail.isNotEmpty()) Text(job.detail, style = Type.caption, color = Theme.second, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val waiting = Library.jobs.count { it.lane == job.lane } - 1
        if (waiting > 0) Text("+$waiting", style = Type.footnote, color = Theme.second)
        Text("Cancel", Modifier.tap { Library.cancel(job) }.padding(6.dp), style = Type.subheadline.copy(fontWeight = FontWeight.Medium))
    }
    val result = Library.result
    AnimatedVisibility(active.isEmpty() && result != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        val shown = remember { arrayOfNulls<File>(1) }.also { if (result != null) it[0] = result }[0] ?: return@AnimatedVisibility
        Row(Modifier.fillMaxWidth().glass(24.dp, smoked = true).padding(start = 16.dp, end = 6.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CheckCircle, null, Modifier.size(20.dp), Color.White)
            Text(shown.name, Modifier.weight(1f).padding(horizontal = 12.dp), style = Type.subheadline.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            IconTap(Icons.Rounded.Share, "Share", size = 20.dp, room = 40.dp) { Share.files(listOf(shown)) }
            Text("Open", Modifier.tap { Library.open(shown) }.padding(horizontal = 8.dp, vertical = 10.dp), style = Type.subheadline.copy(fontWeight = FontWeight.SemiBold))
            IconTap(Icons.Rounded.Close, "Dismiss", size = 18.dp, room = 40.dp, tint = Theme.second) { Library.result = null }
        }
    }
}

/** The frame of every screen: what's in it scrolls away under a floating glass header. Give the padding to the list as contentPadding, so that it begins below the header and ends above the bars.
 *  [solid] is how much of the title and the dark behind it is there: 0 over a big picture, 1 once that has scrolled away. [begin] stands where the way back is, [low] over the lower end. */
@Composable fun Page(title: String, modifier: Modifier = Modifier, back: Boolean = true, solid: () -> Float = { 1f }, end: @Composable RowScope.() -> Unit = {}, begin: (@Composable () -> Unit)? = null, low: (@Composable () -> Unit)? = null, content: @Composable (PaddingValues) -> Unit) = Box(modifier.fillMaxSize()) {
    val source = rememberGlassSource()
    val top = headerHeight()
    var lowest by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize().glassSource(source)) { content(PaddingValues(top = top + 4.dp, bottom = maxOf(LocalBars.current, with(density) { lowest.toDp() }) + 16.dp)) }
    Spacer(Modifier.fillMaxWidth().height(top + 22.dp).graphicsLayer { alpha = solid() }.background(Brush.verticalGradient(listOf(Theme.ink.copy(0.92f), Theme.ink.copy(0.75f), Color.Transparent))))
    CompositionLocalProvider(LocalGlass provides source) {
        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).height(56.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            if (begin != null) begin() else if (back) GlassIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onTap = Go::back)
            Text(title, Modifier.weight(1f).graphicsLayer { alpha = solid() }.semantics { heading() }, style = if (back) Type.headline else Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            end()
        }
        if (low != null) Box(Modifier.align(Alignment.BottomCenter).onSizeChanged { lowest = it.height }) { low() }
    }
}
/** A round glass button, for headers. */
@Composable fun GlassIcon(icon: ImageVector, label: String, modifier: Modifier = Modifier, onTap: () -> Unit) = Box(modifier.size(42.dp).glass(21.dp), Alignment.Center) { IconTap(icon, label, size = 22.dp, room = 42.dp, onTap = onTap) }
@Composable fun headerHeight(): Dp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 56.dp

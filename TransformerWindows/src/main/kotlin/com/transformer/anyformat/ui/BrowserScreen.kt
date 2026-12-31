package com.transformer.anyformat.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.NoAccounts
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Browser
import com.transformer.anyformat.core.WebRenderer
import com.transformer.anyformat.pc.Desk
import com.transformer.anyformat.pc.Places
import com.transformer.anyformat.pc.Web
import com.transformer.anyformat.pc.isOn
import com.transformer.anyformat.pc.number
import com.transformer.anyformat.pc.text
import java.awt.Container
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import org.jetbrains.skiko.SkiaLayer

/**
 * A small browser for signing in, and for pages whose video only shows up once it plays. It fills whatever it's put into.
 * The page is a window of another program that lies on ours (see [Web]), so nothing of the app can be drawn over it: when there's a menu to show, a picture of the page takes its place.
 */
@Composable fun BrowserScreen(start: String, done: () -> Unit, download: ((url: String, media: List<String>, title: String?) -> Unit)? = null) {
    val model = remember { BrowserModel() }
    val field = remember { FocusRequester() }
    val room = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    val leave = { model.leave(done) }
    val take = { model.take { url, media, title -> download?.invoke(url, media, title) } }
    model.pressed = { name -> when (name) { "address" -> { model.blur(); field.requestFocus() }; "close" -> leave(); "download" -> if (download != null) take() } }
    model.left = { focus.clearFocus() }
    // The app's own keys rest as long as it's open.
    DisposableEffect(model) { Sheets.open++; onDispose { Sheets.open--; model.end() } }
    WantsKeys(true)
    LaunchedEffect(model) { runCatching { room.requestFocus() }; model.go(start) }
    LaunchedEffect(model.film) { if (model.film) { Desk.isFull = true; try { kotlinx.coroutines.awaitCancellation() } finally { Desk.isFull = false } } }
    BackHandler { model.back(leave) }

    Box(Modifier.fillMaxSize().background(Theme.ink).focusRequester(room).focusable().onPreviewKeyEvent { model.press(it, field, focus, leave, if (download != null) take else null) }) {
        Column(Modifier.fillMaxSize()) {
            if (!model.film) Toolbar(model, field, room, leave, if (download != null) take else null)
            Box(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { model.lie(it.boundsInWindow().roundToIntRect()) }) {
                val problem = model.problem
                if (model.isMissing) Notice(Icons.Rounded.Extension, Web.Missing().message!!, title = "Web pages can't be shown yet") {
                    SilverButton("Get it", Modifier.fillMaxWidth(), Icons.Rounded.OpenInBrowser) { Desk.browse("https://developer.microsoft.com/microsoft-edge/webview2/") }
                    GlassButton("Try again", Modifier.fillMaxWidth()) { model.go(model.wanted) }
                } else if (problem != null) Notice(Icons.Rounded.WifiOff, problem, title = "This page didn't open") { GlassButton("Try again", Modifier.fillMaxWidth()) { model.go(model.wanted) } }
                else if (model.isApart) Notice(Icons.AutoMirrored.Rounded.OpenInNew, "It's open in a window of its own. Come back here when you're finished.", title = model.title) { GlassButton("Show the window", Modifier.fillMaxWidth()) { model.focus() } }
                else if (!model.hasPage) Centered { CircularProgressIndicator(Modifier.size(30.dp), Color.White, 2.5.dp, Color.White.copy(0.12f)) }
                model.still?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
            }
        }
        if (!model.film) Captions(Modifier.align(Alignment.TopEnd))
    }
}

@Composable private fun Toolbar(model: BrowserModel, field: FocusRequester, room: FocusRequester, leave: () -> Unit, take: (() -> Unit)?) = Box(Modifier.fillMaxWidth().height(60.dp).movesWindow().pointerInput(Unit) {
    // Whoever clicks up here wants to use the keys up here.
    awaitPointerEventScope { while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) model.blur() }
}) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(start = 18.dp, end = Frame.CAPTIONS + 14.dp)) {
        val isWide = maxWidth > 760.dp
        Row(Modifier.fillMaxSize(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Row(Modifier.glass(19.dp)) {
                BarIcon(model, Icons.Rounded.Close, "Close the browser", "Esc", onTap = leave)
                BarIcon(model, Icons.AutoMirrored.Rounded.ArrowBack, "Back", "Alt  ←", model.canGoBack) { model.tell("back") }
                BarIcon(model, Icons.AutoMirrored.Rounded.ArrowForward, "Forward", "Alt  →", model.canGoForward) { model.tell("forward") }
                if (model.isLoading) BarIcon(model, Icons.Rounded.Close, "Stop") { model.stop() } else BarIcon(model, Icons.Rounded.Refresh, "Reload", "F5") { model.reload() }
            }
            Box(Modifier.weight(1f), Alignment.Center) { AddressField(model, field, room, Modifier.widthIn(max = 720.dp).fillMaxWidth()) }
            if (take != null) Row(Modifier.tap(onTap = take).background(Theme.silver, CircleShape).height(38.dp).padding(horizontal = if (isWide) 16.dp else 12.dp).semantics { contentDescription = "Download" }, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                Icon(Icons.Rounded.Download, null, Modifier.size(18.dp), Color.Black)
                if (isWide || model.media.isNotEmpty()) Text(if (!isWide) "${model.media.size}" else if (model.media.isEmpty()) "Download" else "Download (${model.media.size} found)", color = Color.Black, style = Type.subheadline.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
            } else Box(Modifier.tap(onTap = leave).background(Theme.silver, CircleShape).height(38.dp).padding(horizontal = 20.dp), Alignment.Center) { Text("Done", color = Color.Black, style = Type.subheadline.copy(fontWeight = FontWeight.SemiBold), maxLines = 1) }
            Box(Modifier.glass(19.dp)) {
                BarIcon(model, Icons.Rounded.MoreHoriz, "More") { model.cover() }
                GlassMenu(model.isCovered, { model.uncover() }) {
                    MenuItem("Copy the address", Icons.Rounded.ContentCopy, enabled = model.address.isNotEmpty()) { model.uncover(); Desk.share(model.address) }
                    MenuItem("Open in my browser", Icons.Rounded.OpenInBrowser, enabled = model.address.isNotEmpty()) { model.uncover(); Desk.browse(model.address) }
                    MenuLine()
                    MenuItem("Sign out everywhere", Icons.Rounded.NoAccounts, danger = true) { model.uncover(); model.signOut() }
                }
            }
        }
    }
    LoadingLine(model, Modifier.align(Alignment.BottomCenter))
}

/** The page would cover the little sign below a button, so what the button is for stands in the address field as long as the mouse is on it. */
@Composable private fun BarIcon(model: BrowserModel, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, keys: String? = null, enabled: Boolean = true, onTap: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val isHovered by source.collectIsHoveredAsState()
    LaunchedEffect(isHovered) { if (isHovered) { delay(550); model.hint = label to keys } else if (model.hint?.first == label) model.hint = null }
    DisposableEffect(label) { onDispose { if (model.hint?.first == label) model.hint = null } }
    IconTap(icon, label, Modifier.hoverable(source), size = 19.dp, room = 38.dp, enabled = enabled, onTap = onTap)
}

/** Nobody can say how far a page is. It goes on quickly at first and slowly later, and is finished when it is. */
@Composable private fun LoadingLine(model: BrowserModel, modifier: Modifier) {
    val long = remember { Animatable(0f) }
    val light = remember { Animatable(0f) }
    LaunchedEffect(model.isLoading, model.part) {
        if (model.isLoading) { if (model.part < 0.2f) long.snapTo(0f); light.snapTo(1f); long.animateTo(maxOf(long.value, model.part), tween(400)); long.animateTo(0.92f, tween(14_000, easing = LinearOutSlowInEasing)) }
        else if (light.value > 0f) { long.animateTo(1f, tween(160)); light.animateTo(0f, tween(240)) }
    }
    Spacer(modifier.fillMaxWidth().height(2.dp).drawBehind { drawRect(Color.White.copy(0.07f), topLeft = androidx.compose.ui.geometry.Offset(0f, size.height / 2), size = Size(size.width, size.height / 2)); if (light.value > 0) drawRect(Color.White.copy(0.9f * light.value), size = Size(size.width * long.value, size.height)) })
}

/** Shows where one is; a click makes it a field with the whole address chosen, so that typing replaces it. */
@Composable private fun AddressField(model: BrowserModel, focus: FocusRequester, room: FocusRequester, modifier: Modifier) {
    var text by remember { mutableStateOf(TextFieldValue()) }
    var isTyping by remember { mutableStateOf(false) }
    val source = remember { MutableInteractionSource() }
    val isHovered by source.collectIsHoveredAsState()
    LaunchedEffect(model.address, isTyping) { if (!isTyping) text = TextFieldValue(model.address) else if (text.text == model.address) text = text.copy(selection = TextRange(0, text.text.length)) }
    BasicTextField(text, { text = it }, modifier.testTag("address").focusRequester(focus).hoverable(source).onFocusChanged {
        if (it.isFocused && !isTyping) { model.blur(); text = TextFieldValue(model.address, TextRange(0, model.address.length)) }
        isTyping = it.isFocused; model.isTyping = it.isFocused
    }, textStyle = Type.subheadline.copy(color = if (isTyping) Color.White else Color.Transparent), cursorBrush = SolidColor(Color.White), singleLine = true, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { val typed = text.text; room.requestFocus(); model.go(typed) })) { inner ->
        Row(Modifier.height(38.dp).background(Color.White.copy(if (isTyping) 0.14f else if (isHovered) 0.11f else 0.075f), CircleShape).then(if (isTyping) Modifier else Modifier.pointerHoverIcon(PointerIcon.Default, true)).padding(horizontal = 14.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            val isSafe = model.address.startsWith("https://")
            Icon(if (isTyping || model.address.isEmpty()) Icons.Rounded.Search else if (isSafe) Icons.Rounded.Lock else Icons.Rounded.LockOpen, if (isTyping || model.address.isEmpty()) null else if (isSafe) "Nobody can read along" else "Others can read along", Modifier.size(15.dp), if (isSafe || isTyping) Theme.second else Color(0xFFFFC46B))
            Box(Modifier.weight(1f), Alignment.CenterStart) {
                val hint = model.hint
                if (isTyping) { if (text.text.isEmpty()) Text("Address or search", style = Type.subheadline, color = Theme.third, maxLines = 1) }
                else if (hint != null) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) { Text(hint.first, style = Type.subheadline, color = Color.White, maxLines = 1); hint.second?.let { Text(it, style = Type.subheadline, color = Theme.third, maxLines = 1) } }
                else Text(spoken(model.address, model.title), Modifier.fillMaxWidth(), style = Type.subheadline, color = Theme.second, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                inner()
            }
            // As much as the lock, so that the words are in the middle.
            Spacer(Modifier.size(15.dp))
        }
    }
}
/** The site, brighter than what the page is called. */
internal fun spoken(address: String, title: String?): AnnotatedString = buildAnnotatedString {
    val host = Uri.parse(address).host?.removePrefix("www.") ?: address
    withStyle(SpanStyle(Color.White, fontWeight = FontWeight.Medium)) { append(host) }
    if (!title.isNullOrBlank() && title != host && !address.contains(title, true)) append("   $title")
}

/** Where typed text leads: to an address, or to a search. */
fun addressOf(text: String): String {
    val words = text.trim()
    return if ("://" in words) words else if ("." in words && " " !in words) "https://$words" else "https://duckduckgo.com/?q=" + Uri.encode(words)
}

/** What's going on in the browser. Main thread only. */
@Stable class BrowserModel {
    var address by mutableStateOf("")
        private set
    var title by mutableStateOf<String?>(null)
        private set
    var part by mutableFloatStateOf(0f)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var canGoBack by mutableStateOf(false)
        private set
    var canGoForward by mutableStateOf(false)
        private set
    /** Sound and video files the page has loaded so far. */
    val media = mutableStateListOf<String>()
    var problem by mutableStateOf<String?>(null)
        private set
    /** This PC has no web engine. */
    var isMissing by mutableStateOf(false)
        private set
    /** There's something to see. Before that it would only be white. */
    var hasPage by mutableStateOf(false)
        private set
    /** Windows didn't let the page into our window. */
    var isApart by mutableStateOf(false)
        private set
    /** A video fills the screen. */
    var film by mutableStateOf(false)
        private set
    /** A menu is open, and [still] is what the page looked like before. */
    var isCovered by mutableStateOf(false)
        private set
    var still by mutableStateOf<ImageBitmap?>(null)
        private set
    /** What the button under the mouse does, and its keys. */
    internal var hint by mutableStateOf<Pair<String, String?>?>(null)
    internal var isTyping = false
    /** The last address asked for, which is all there is when it didn't open. */
    var wanted = ""
        private set
    internal var pressed: (String) -> Unit = {}
    /** Somebody clicked into the page. */
    internal var left: () -> Unit = {}

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var view: Web.View? = null
    private var opening: Job? = null
    private var keeping: Job? = null
    private var place = IntRect.Zero
    private val isSeen get() = hasPage && problem == null && !isCovered

    fun go(text: String) {
        if (text.isBlank()) return
        wanted = addressOf(text)
        address = wanted; title = null; problem = null; isMissing = false; isLoading = true; part = 0.1f; media.clear()
        val view = view
        if (view != null && !view.isClosed) { view.tell("go") { put("address", wanted) }; show(); return }
        if (opening?.isActive == true) return
        opening = scope.launch {
            try {
                // Until the first layout there's nowhere to put it.
                withTimeoutOrNull(1000) { while (place.isEmpty) delay(15) }
                val parent = surface()
                val made = Browser.web.open(::hear) {
                    if (parent != 0L || Places.isWindows) { put("parent", "$parent"); put("x", place.left); put("y", place.top) }
                    put("w", maxOf(place.width, 1)); put("h", maxOf(place.height, 1)); put("focus", true)
                }
                this@BrowserModel.view = made
                made.tell("go") { put("address", wanted) }
                show()
            } catch (e: CancellationException) { throw e } catch (_: Web.Missing) { isMissing = true; isLoading = false } catch (e: Exception) { problem = e.message ?: "The page couldn't be opened."; isLoading = false }
        }
    }
    /** What the app draws on, in the words of Windows. Nothing on other systems. */
    private fun surface(): Long {
        if (!Places.isWindows) return 0
        fun find(from: java.awt.Component): SkiaLayer? = from as? SkiaLayer ?: (from as? Container)?.components?.firstNotNullOfOrNull(::find)
        return (listOfNotNull(Frame.window) + java.awt.Window.getWindows().filter { it.isShowing }).firstNotNullOfOrNull(::find)?.let { runCatching { it.contentHandle }.getOrNull() } ?: 0
    }

    // MARK: What the page says

    /** On a thread of the helper. */
    private fun hear(what: String, more: JsonObject) { scope.launch { heard(what, more) } }
    private fun heard(what: String, more: JsonObject) {
        when (what) {
            "start" -> { media.clear(); problem = null; isLoading = true; part = 0.1f; more.text("address")?.takeIf { it.startsWith("http") }?.let { if (it != address) title = null; address = it }; show() }
            "page" -> { more.text("address")?.takeIf { it.startsWith("http") }?.let { address = it }; title = more.text("title")?.takeIf { it.isNotBlank() }; canGoBack = more.isOn("back"); canGoForward = more.isOn("forward") }
            "shown" -> { hasPage = true; part = 0.45f; show() }
            "loaded" -> part = 0.7f
            "finish" -> {
                isLoading = false; part = 1f
                // "Stopped" is what somebody wanted, or the next page is already on its way.
                if (!more.isOn("ok")) reason(more.number("problem") ?: 0, more.number("status") ?: 0)?.let { problem = it; show() }
                if (problem == null) { keep(); scope.launch { look() } }
            }
            "media" -> more.text("address")?.let { url -> val type = more.text("type").orEmpty().lowercase()
                // Players fetch a film in hundreds of small pieces, which are no use to anybody.
                if (isMedia(url) || type == "download" || "mpegurl" in type || "dash+xml" in type) found(url)
                else if ("mp2t" !in type && "segment" !in type && media.none { it.substringBefore('?') == url.substringBefore('?') }) found(url)
            }
            "film" -> { film = more.isOn("on"); if (!film) focus() }
            "key" -> more.text("name")?.let { pressed(it) }
            "focused" -> left()
            "apart" -> isApart = true
            "refused" -> { isLoading = false; if (!hasPage) problem = "This address can't be opened here." }
            "gone", "closed" -> if (view != null) {
                if (what == "closed" && isApart) { pressed("close"); return }
                if (more.isOn("all") || what == "closed") { view = null; isApart = false }
                hasPage = false; film = false; isLoading = false; canGoBack = false; canGoForward = false
                problem = "This page stopped by itself. It may have used up all memory."
            }
        }
    }
    private fun reason(problem: Int, status: Int): String? = when (problem) {
        14 -> null  // it was stopped
        13, 11 -> "There's nothing at this address, or this PC has no internet right now."
        6, 7, 9, 10, 12 -> "The site doesn't answer."
        in 1..5 -> "The site can't prove that it is who it says. Somebody might be listening, so it stays closed."
        // The site has something to say itself, usually about a page that isn't there.
        else -> if (status >= 400) null else "There's nothing at this address, or it isn't allowed to open."
    }
    private fun found(url: String) { if (url.startsWith("http") && url !in media && media.size < 200) media += url }
    /** Players know addresses that never went over the line as a file. */
    private suspend fun look() { ((try { view?.run(PLAYING) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }) as? JsonPrimitive)?.contentOrNull?.split(' ')?.forEach { if (isMedia(it)) found(it) } }
    /** Signing in often goes over several pages in a second. The last one counts. */
    private fun keep() { val view = view ?: return; keeping?.cancel(); keeping = scope.launch { delay(900); Browser.keep(view) } }

    // MARK: What one can do with it

    internal fun lie(where: IntRect) { if (where == place) return; place = where; show() }
    private fun show() { view?.tell("place") { put("x", place.left); put("y", place.top); put("w", maxOf(place.width, 1)); put("h", maxOf(place.height, 1)); put("shown", isSeen || !hasPage && problem == null) } }
    internal fun tell(what: String) { problem = null; view?.tell(what); show() }
    fun reload() { if (problem != null || view == null) go(wanted) else tell("reload") }
    fun stop() { isLoading = false; view?.tell("stop") }
    /** The keys go to the app. */
    fun blur() { view?.tell("blur") }
    /** The keys go to the page. */
    fun focus() { view?.tell("focus") }
    /** Makes room for something of the app where the page is. */
    fun cover() {
        val view = view
        if (view == null || !isSeen || isApart) { isCovered = true; return }
        scope.launch {
            still = withTimeoutOrNull(700) { runCatching { WebRenderer.picture(view, true).toComposeImageBitmap() }.getOrNull() }
            isCovered = true
            // One frame with the picture first, so that nothing flickers.
            delay(32); show()
        }
    }
    fun uncover() { if (!isCovered) return; isCovered = false; show(); scope.launch { delay(120); if (!isCovered) still = null } }
    fun signOut() { val view = view; if (view == null || view.isClosed) Browser.signOutEverywhere() else scope.launch { runCatching { Browser.forget(view) }.onFailure { Library.fail(it.message ?: "That didn't work.") }; reload() } }
    fun leaveFilm() { val view = view ?: return; scope.launch { runCatching { view.run("document.exitFullscreen && document.exitFullscreen(), 0") } } }
    /** Escape, and the button at the side of the mouse. */
    fun back(leave: () -> Unit) { if (film) leaveFilm() else if (isCovered) uncover() else if (canGoBack && problem == null) tell("back") else leave() }

    /** Keys while the app has them. The page knows most of them itself. */
    internal fun press(event: KeyEvent, field: FocusRequester, focus: FocusManager, leave: () -> Unit, take: (() -> Unit)?): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        val ctrl = event.isCtrlPressed && !event.isAltPressed && !event.isShiftPressed; val alt = event.isAltPressed && !event.isCtrlPressed
        when {
            event.key == Key.Escape -> if (isTyping) { focus.clearFocus(); focus() } else if (film) leaveFilm() else if (isCovered) uncover() else if (isLoading && hasPage) stop() else leave()
            alt && event.key == Key.DirectionLeft -> if (canGoBack) tell("back")
            alt && event.key == Key.DirectionRight -> if (canGoForward) tell("forward")
            event.key == Key.F5 || ctrl && event.key == Key.R -> reload()
            ctrl && event.key == Key.L || alt && event.key == Key.D || event.key == Key.F6 -> field.requestFocus()
            ctrl && event.key == Key.W -> leave()
            ctrl && event.key == Key.D && take != null -> take()
            else -> return false
        }
        return true
    }

    /** (address, media the page loaded, page title) */
    fun page(): Triple<String, List<String>, String?> = if (problem == null && hasPage && address.startsWith("http")) Triple(address, media.toList(), title) else Triple(wanted, emptyList(), null)
    /** Whoever comes next reads who's signed in, so that's written down first. */
    fun leave(done: () -> Unit) { val view = view; if (view == null || view.isClosed || !hasPage) done() else scope.launch { keeping?.cancel(); withTimeoutOrNull(1500) { Browser.keep(view) }; done() } }
    internal fun take(go: (String, List<String>, String?) -> Unit) { scope.launch { withTimeoutOrNull(800) { look() }; leave { page().let { go(it.first, it.second, it.third) } } } }
    fun end() {
        val view = view; this.view = null; film = false
        // Without the wish to know anything more from it.
        opening?.cancel(); scope.cancel()
        if (view != null && !view.isClosed) App.scope.launch { withTimeoutOrNull(2000) { Browser.keep(view) }; view.close() }
    }

    companion object {
        private val kinds = Regex("\\.(m3u8|mpd|mp4|m4v|webm|mov|mp3|m4a)(\\?|#|$)", RegexOption.IGNORE_CASE)
        fun isMedia(url: String) = kinds.containsMatchIn(url)
        private const val PLAYING = "[...document.querySelectorAll('video, audio, source')].map(v => v.currentSrc || v.src).filter(u => /^https?:/.test(u)).join(' ')"
    }
}

package com.transformer.anyformat.ui

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.AppError
import com.transformer.anyformat.core.ConvertOptions
import com.transformer.anyformat.core.Converter
import com.transformer.anyformat.core.FileKind
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.WebRenderer
import com.transformer.anyformat.pc.Desk
import com.transformer.anyformat.pc.Web
import java.io.File
import java.util.Base64
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put

/**
 * Documents as pages. Without scripts and without the internet: a file shouldn't tell anybody that it was opened.
 * The web engine draws them where nobody sees it, piece by piece, and the pieces are put together here. So they scroll like everything else in the app, and glass, menus and notes lie over them.
 */
@Composable fun WebPreview(page: WebPageOf, finder: Finder, room: PaddingValues) {
    val model = remember(page) { PaperModel(page) }
    DisposableEffect(model) { onDispose { model.end() } }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.height(room.calculateTopPadding() + if (finder.isOpen) 56.dp else 0.dp))
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = if (model.isClear) 0.dp else 10.dp), Alignment.TopCenter) {
                val plain = model.plain
                if (plain != null) PlainView(plain) else PaperSheet(model, finder)
            }
            // White paper doesn't go under the bars: their glass would be hard to read.
            Spacer(Modifier.height((room.calculateBottomPadding() - 16.dp).coerceAtLeast(0.dp)))
        }
        FindBar(finder, "Find in this document", room)
    }
}

/** Opens a link in the browser of this PC. */
internal fun outside(link: Uri) {
    val address = link.toString()
    when (link.scheme?.lowercase()) {
        "http", "https" -> Desk.browse(address)
        "mailto" -> runCatching { java.awt.Desktop.getDesktop().mail(java.net.URI(address)) }.onFailure { Library.fail("There's no program on this PC for this link.") }
        else -> Library.fail("There's no program on this PC for this link.")
    }
}

/** How a document looks without the web engine: as pages the app has made itself, or as a drawing. */
private sealed interface PlainLook { class Pages(val paper: Paper) : PlainLook; class Drawing(val picture: ImageBitmap) : PlainLook; class Failed(val text: String) : PlainLook }

@Composable private fun PlainView(look: PlainLook) = when (look) {
    is PlainLook.Pages -> Box(Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp))) { PaperView(rememberPaperState(look.paper), "Document") }
    is PlainLook.Drawing -> Image(look.picture, "Drawing", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    is PlainLook.Failed -> Notice(Icons.Rounded.WarningAmber, look.text, title = "This document can't be shown")
}

@Composable private fun PaperSheet(model: PaperModel, finder: Finder) {
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    val across = model.across
    val focus = remember { FocusRequester() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var menu by remember { mutableStateOf<Offset?>(null) }
    var under by remember { mutableStateOf<PaperLink?>(null) }
    val sheet = model.sheet
    val list = sheet?.list ?: remember { LazyListState() }

    LaunchedEffect(model, size, density, model.zoom) {
        if (size.width < 40 || size.height < 40) return@LaunchedEffect
        // While somebody pulls at the window's edge, what's there has to do.
        if (model.sheet != null) delay(140)
        model.arrange(size, density)
    }
    LaunchedEffect(model, sheet) { if (sheet != null) snapshotFlow { list.firstVisibleItemIndex to (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) }.collectLatest { (first, last) -> model.draw(sheet, first, last) } }
    LaunchedEffect(model, sheet, finder.words) { if (sheet != null) { delay(if (finder.words.isEmpty()) 0 else 90); finder.count = model.find(finder.words); if (finder.at >= finder.count) finder.at = 0 } }
    LaunchedEffect(model, model.hits, finder.at) {
        model.current = finder.at
        val now = model.sheet ?: return@LaunchedEffect; val hit = model.hits.getOrNull(finder.at)?.firstOrNull() ?: return@LaunchedEffect
        val top = model.at / now.scale; val tall = size.height / now.scale
        if (hit.top < top + 40 || hit.bottom > top + tall - 60) model.go(((hit.top - tall / 3) * now.scale).roundToInt(), smooth = abs(hit.top - top) < 3 * tall)
        if (across.maxValue > 0) across.animateScrollTo((hit.left * now.scale - size.width / 3).roundToInt().coerceIn(0, across.maxValue))
    }
    DisposableEffect(Unit) { Keys.documents++; onDispose { Keys.documents-- } }
    LaunchedEffect(finder.isOpen) { if (!finder.isOpen) runCatching { focus.requestFocus() } }

    fun point(at: Offset): Offset? { val now = model.sheet ?: return null; return Offset(((at.x + across.value - ((size.width - now.wide) / 2).coerceAtLeast(0)) / now.scale).toFloat(), ((at.y + model.at) / now.scale).toFloat()) }
    fun follow(link: PaperLink) { if (link.goes.startsWith("#")) scope.launch { model.spot(link.goes.drop(1))?.let { model.go(it, smooth = true) } } else outside(Uri.parse(link.goes)) }
    fun copy() { scope.launch { model.marked()?.let { Desk.share(it) } } }
    fun by(pixels: Float) { scope.launch { model.sheet?.list?.animateScrollBy(pixels) } }
    fun press(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        val now = model.sheet ?: return false
        when {
            event.isCtrlPressed && event.key == Key.C -> copy()
            event.isCtrlPressed && event.key == Key.A -> scope.launch { model.markAll() }
            event.isCtrlPressed && event.key == Key.F -> finder.isOpen = true
            event.isCtrlPressed && (event.key == Key.Equals || event.key == Key.Plus || event.key == Key.NumPadAdd) -> model.zoomBy(1)
            event.isCtrlPressed && (event.key == Key.Minus || event.key == Key.NumPadSubtract) -> model.zoomBy(-1)
            event.isCtrlPressed && (event.key == Key.Zero || event.key == Key.NumPad0) -> model.zoomBy(0)
            event.isCtrlPressed -> return false
            event.key == Key.DirectionDown -> by(64 * density)
            event.key == Key.DirectionUp -> by(-64 * density)
            event.key == Key.PageDown || event.key == Key.Spacebar && !event.isShiftPressed -> by(size.height * 0.88f)
            event.key == Key.PageUp || event.key == Key.Spacebar -> by(-size.height * 0.88f)
            event.key == Key.MoveHome -> scope.launch { model.go(0) }
            event.key == Key.MoveEnd -> scope.launch { model.go(now.high) }
            event.key == Key.Escape && model.marks.isNotEmpty() -> model.unmark()
            else -> return false
        }
        return true
    }

    val wide = if (model.isBook) (820 * maxOf(model.zoom, 1f)).dp else 10_000.dp
    Box(Modifier.fillMaxHeight().widthIn(max = wide).fillMaxWidth().clip(RoundedCornerShape(if (model.isClear) 0.dp else 12.dp)).background(if (model.isClear || sheet == null) Color.Transparent else Color.White).onSizeChanged { size = it }
        .focusRequester(focus).focusable().onKeyEvent(::press).semantics { contentDescription = "Document" }
        .pointerHoverIcon(if (under != null) PointerIcon.Hand else if (model.isClear) PointerIcon.Default else PointerIcon.Text)
        .pointerInput(model) {
            // Ctrl and the wheel: bigger and smaller, as everywhere.
            awaitPointerEventScope { while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Scroll && event.keyboardModifiers.isCtrlPressed) { val way = event.changes.first().scrollDelta.y; if (way != 0f) model.zoomBy(if (way < 0) 1 else -1); event.changes.forEach { it.consume() } }
                if (event.type == PointerEventType.Move || event.type == PointerEventType.Exit || event.type == PointerEventType.Scroll) { val at = event.changes.first(); under = if (event.type == PointerEventType.Exit || at.pressed) null else point(at.position)?.let(model::link) }
            } }
        }
        .pointerInput(model) {
            var last = 0L; var lastAt = Offset.Zero; var taps = 0
            awaitEachGesture {
                val event = awaitPointerEvent()
                val down = event.changes.first()
                if (event.type != PointerEventType.Press || down.isConsumed) return@awaitEachGesture
                runCatching { focus.requestFocus() }
                val from = point(down.position) ?: return@awaitEachGesture
                val link = model.link(from)
                if (event.buttons.isSecondaryPressed) { under = link; menu = down.position; return@awaitEachGesture }
                taps = if (down.uptimeMillis - last < 420 && (down.position - lastAt).getDistance() < 6 * density) taps + 1 else 1
                last = down.uptimeMillis; lastAt = down.position
                val isMouse = down.type == PointerType.Mouse
                if (model.isClear) { if (isMouse && taps == 2) model.zoomBy(if (model.zoom > 1f) 0 else 3) } else if (isMouse && taps == 2) model.mark(from, from, "word") else if (isMouse && taps == 3) model.mark(from, from, "block") else if (isMouse && event.keyboardModifiers.isShiftPressed) model.mark(from, from, "more")
                var isMarking = false; var now = down.position
                val pulls = scope.launch { while (true) { delay(16); if (isMarking && !model.isClear) { val over = if (now.y < 0) now.y else if (now.y > size.height) now.y - size.height else 0f; if (over != 0f) { model.sheet?.list?.scrollBy(over * 0.25f); point(now)?.let { model.mark(from, it) } } } } }
                try { while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    now = change.position
                    if (!change.pressed) { if (!isMarking && taps == 1 && !change.isConsumed && (now - down.position).getDistance() < 8 * density) { if (link != null) follow(link) else if (!event.keyboardModifiers.isShiftPressed) model.unmark() }; break }
                    if (!isMouse) continue
                    if (!isMarking && (now - down.position).getDistance() > 4 * density) isMarking = true
                    if (model.isClear) { val way = change.position - change.previousPosition; model.across.dispatchRawDelta(-way.x); model.sheet?.list?.dispatchRawDelta(-way.y) }
                    else if (isMarking) point(now)?.let { model.mark(from, it) }
                    change.consume()
                } } finally { pulls.cancel() }
            }
        }) {
        if (sheet != null) key(sheet) { LazyColumn(Modifier.fillMaxSize().horizontalScroll(across, enabled = across.maxValue > 0).widthIn(min = with(LocalDensity.current) { size.width.toDp() }), list, verticalArrangement = if (model.isClear) Arrangement.Center else Arrangement.Top, horizontalAlignment = Alignment.CenterHorizontally) {
            items(sheet.count) { n -> Tile(model, sheet, n) }
        } }
        Slow(sheet == null) { Busy("Opening…") }
        under?.let { link -> Text(if (link.goes.startsWith("#")) "In this document" else link.goes, Modifier.align(Alignment.BottomStart).padding(10.dp).widthIn(max = 560.dp).background(Color(0xF224262B), CircleShape).padding(horizontal = 13.dp, vertical = 6.dp), style = Type.caption, maxLines = 1, overflow = TextOverflow.MiddleEllipsis) }
        Box(Modifier.offset { menu?.let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } ?: IntOffset.Zero }) {
            GlassMenu(menu != null, { menu = null }) {
                val link = remember { under }
                if (link != null && !link.goes.startsWith("#")) { MenuItem("Open the link", Icons.Rounded.OpenInBrowser) { menu = null; follow(link) }; MenuItem("Copy the link", Icons.Rounded.ContentCopy) { menu = null; Desk.share(link.goes) }; MenuLine() }
                if (!model.isClear) { MenuItem("Copy", Icons.Rounded.ContentCopy, enabled = model.marks.isNotEmpty()) { menu = null; copy() }
                MenuItem("Select everything", Icons.Rounded.SelectAll) { menu = null; scope.launch { model.markAll() } }
                MenuItem("Find", Icons.Rounded.Search) { menu = null; finder.isOpen = true } }
                else { MenuItem("Bigger", Icons.Rounded.ZoomIn) { menu = null; model.zoomBy(1) }; MenuItem("Smaller", Icons.Rounded.ZoomOut) { menu = null; model.zoomBy(-1) }; MenuItem("As big as the window", Icons.Rounded.FitScreen) { menu = null; model.zoomBy(0) } }
            }
        }
        if (sheet != null && sheet.high > size.height) Scrubber({ (model.at.toFloat() / (sheet.high - size.height).coerceAtLeast(1)).coerceIn(0f, 1f) }, { list.isScrollInProgress }, PaddingValues(vertical = 6.dp), { "${(model.at * 100f / (sheet.high - size.height).coerceAtLeast(1)).roundToInt().coerceIn(0, 100)} %" }) { part -> scope.launch { model.go(((sheet.high - size.height) * part).roundToInt()) } }
        val percent = "${(model.zoom * 100).roundToInt()} %"
        if (model.zoomed > 0) PassingNote(percent, { model.isZooming }, PaddingValues(bottom = 18.dp))
    }
}

/** Only for what takes a while: something that flashes by makes it feel slower. */
@Composable private fun Slow(isOn: Boolean, content: @Composable () -> Unit) {
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(isOn) { late = false; if (isOn) { delay(350); late = true } }
    if (isOn && late) content()
}

/** A piece of the page, as high as the window was, with what's marked or found in it. */
@Composable private fun Tile(model: PaperModel, sheet: Laid, n: Int) {
    val tall = minOf(sheet.tile, sheet.high - n * sheet.tile)
    val density = LocalDensity.current
    val marks by remember(sheet, n) { derivedStateOf { model.marks.filter { it.bottom * sheet.scale > n * sheet.tile && it.top * sheet.scale < n * sheet.tile + tall } } }
    val hits by remember(sheet, n) { derivedStateOf { model.hits.withIndex().flatMap { (at, parts) -> parts.filter { it.bottom * sheet.scale > n * sheet.tile && it.top * sheet.scale < n * sheet.tile + tall }.map { it to (at == model.current) } } } }
    Spacer(Modifier.width(with(density) { sheet.wide.toDp() }).height(with(density) { tall.toDp() }).drawWithContent {
        // The last piece is shorter than the picture of it, which then begins further up.
        sheet.pictures[n]?.let { drawImage(it.picture, IntOffset(0, it.above), IntSize(minOf(it.picture.width, sheet.wide), minOf(it.picture.height - it.above, tall)), filterQuality = FilterQuality.None) }
        fun box(r: Rect, color: Color, more: Float = 0f) {
            val s = sheet.scale.toFloat(); val at = Offset(r.left * s - more, r.top * s - n * sheet.tile - more); val size = Size(r.width * s + 2 * more, r.height * s + 2 * more)
            // Like a marker: black letters stay black. The second time is for pages that are dark.
            drawRect(color, at, size, blendMode = BlendMode.Multiply); drawRect(color, at, size, 0.22f)
        }
        for (r in marks) box(r, Color(0xFFA9CDFF))
        for ((r, isCurrent) in hits) box(r, if (isCurrent) Color(0xFFFFAE45) else Color(0xFFFFE680), if (isCurrent) 1.5f * this.density else 0f)
    })
}

// MARK: The page

private class PaperLink(val place: Rect, val goes: String)
private class PaperPiece(val picture: ImageBitmap, /** How much of it belongs to the piece before. */ val above: Int)
/** The page as it's laid out right now: [wide] and [high] pixels, [scale] of them for one of the page's own. It begins at [first]. */
private class Laid(val wide: Int, val high: Int, val tile: Int, val scale: Double, val links: List<PaperLink>, first: Int) { val list = LazyListState(first / tile, first % tile); val pictures = mutableStateMapOf<Int, PaperPiece>(); val count = ceil(high / tile.toDouble()).toInt() }

@Stable private class PaperModel(private val page: WebPageOf) {
    val isClear = page is WebPageOf.Text && page.isClear
    /** Something the app has written itself, like the words of a letter. Its lines have a good length, so it needn't be as wide as the window. */
    val isBook = page is WebPageOf.Text && !page.isClear
    var sheet by mutableStateOf<Laid?>(null)
        private set
    var plain by mutableStateOf<PlainLook?>(null)
        private set
    var zoom by mutableFloatStateOf(1f)
        private set
    /** How often it was made bigger or smaller, so that nobody is told about it before. */
    var zoomed by mutableStateOf(0)
        private set
    val isZooming get() = System.nanoTime() - lastZoom < 200_000_000
    private var lastZoom = 0L
    var marks by mutableStateOf<List<Rect>>(emptyList())
        private set
    var hits by mutableStateOf<List<List<Rect>>>(emptyList())
        private set
    var current by mutableStateOf(0)
    /** Where one is from left to right, when it's wider than the window. */
    var across by mutableStateOf(ScrollState(0))
        private set

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    /** The engine can only look at one place at a time. */
    private val door = Mutex()
    private var view: Web.View? = null
    private var folder: File? = null
    private var room = IntSize.Zero
    private var laid = Triple(IntSize.Zero, 0f, 0f)

    fun zoomBy(steps: Int) { zoom = if (steps == 0) 1f else levels.let { all -> if (steps > 0) all.firstOrNull { it > zoom + 0.01f } ?: zoom else all.lastOrNull { it < zoom - 0.01f } ?: zoom }; zoomed++; lastZoom = System.nanoTime() }

    /** Where one is, in pixels from the top. */
    val at: Int get() = sheet?.run { list.firstVisibleItemIndex * tile + list.firstVisibleItemScrollOffset } ?: 0
    suspend fun go(to: Int, smooth: Boolean = false) {
        val now = sheet ?: return; val y = to.coerceIn(0, now.high)
        if (smooth) now.list.animateScrollBy((y - at).toFloat()) else now.list.scrollToItem((y / now.tile).coerceAtMost(now.count - 1), y - (y / now.tile).coerceAtMost(now.count - 1) * now.tile)
    }

    /** Lays the page out for a window of [size]. */
    suspend fun arrange(size: IntSize, density: Float) {
        // Higher or lower only matters for what's as high as the window.
        if (sheet != null && !isClear && laid == Triple(IntSize(size.width, 0), density, zoom) && size.height <= room.height * 1.6) return
        try { door.withLock { lay(size, density) }; laid = Triple(IntSize(size.width, 0), density, zoom) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { if (sheet == null) plain = withoutEngine() }
    }
    private suspend fun lay(size: IntSize, density: Float) {
        if (view == null && !withContext(Dispatchers.IO) { WebRenderer.isThere }) throw Web.Missing()
        // A drawing keeps its place and gets bigger; a page breaks its lines anew.
        val clearZoom = if (isClear) zoom else 1f
        val before = sheet; val part = if (before == null) 0.0 else at / before.high.toDouble()
        // The same words stay on top when all lines break anew.
        if (before != null && at > 0) runCatching { view?.takeUnless { it.isClosed }?.run("T.hold(${at / before.scale})") }
        val wide = (size.width * clearZoom).roundToInt().coerceIn(40, 12_000); val tall = (size.height * clearZoom).roundToInt().coerceIn(40, 12_000)
        var scale = (density * zoom).toDouble()
        val view = view?.takeUnless { it.isClosed }?.also { place(it, wide, tall, scale) } ?: opened(wide, tall, scale).also { view = it; it.run(TOOLS); withPictures(it) }
        var (w, h) = numbers(view.run("T.size()"))
        // Some pages can't be as narrow as the window. They get smaller instead, unless somebody wants them bigger.
        var wider = wide
        if (!isClear && w > wide / scale + 2) {
            if (zoom <= 1f) scale = maxOf(scale * 0.25, wide / w) else wider = (w * scale).roundToInt().coerceAtMost(12_000)
            place(view, wider, tall, scale); numbers(view.run("T.size()")).let { w = it[0]; h = it[1] }
        }
        val links = (view.run("T.links()") as? JsonArray).orEmpty().mapNotNull { one -> (one as? JsonArray)?.takeIf { it.size == 5 }?.let { a -> PaperLink(rect(a.take(4).map { (it as JsonPrimitive).doubleOrNull ?: 0.0 }), (a[4] as JsonPrimitive).contentOrNull ?: return@let null) } }
        val high = if (isClear) tall else maxOf((h * scale).roundToInt(), 1)
        val held = if (before == null || part == 0.0) null else (runCatching { view.run("T.held()") }.getOrNull() as? JsonPrimitive)?.doubleOrNull
        // A drawing stays where it is, and gets bigger around the middle of the window.
        val middle = if (before == null || !isClear) null else Offset((this.across.value + room.width / 2f) / before.wide, (at + room.height / 2f) / before.high)
        val first = middle?.let { (it.y * high - size.height / 2f).toDouble() } ?: held?.times(scale) ?: (part * high)
        val made = Laid(wider, high, tall, scale, links, first.roundToInt().coerceIn(0, maxOf(0, high - size.height)))
        marks = emptyList(); hits = emptyList()
        // What's seen first at once, so that there's never an empty page.
        for (n in made.list.firstVisibleItemIndex..(made.list.firstVisibleItemIndex + if (made.list.firstVisibleItemScrollOffset > 0) 1 else 0)) if (n < made.count) piece(view, made, n)
        this.across = ScrollState(middle?.let { (it.x * wider - size.width / 2f).roundToInt().coerceAtLeast(0) } ?: 0)
        room = size; sheet = made
    }
    private suspend fun opened(wide: Int, tall: Int, scale: Double): Web.View {
        val file = when (page) { is WebPageOf.Local -> page.file; is WebPageOf.Text -> withContext(Dispatchers.IO) { val made = Paths.fresh(); folder = made; File(made, "page.html").apply { writeText("\uFEFF" + page.html) } } }
        return WebRenderer.open(file, (wide / scale).roundToInt(), (tall / scale).roundToInt(), scale, isClear) { what, _ ->
            // It has used up its memory, or somebody has stopped it. The next piece starts it again.
            if (what == "gone" || what == "closed") scope.launch { view = null }
        }.also { place(it, wide, tall, scale) }
    }
    private suspend fun place(view: Web.View, wide: Int, tall: Int, scale: Double) {
        view.tell("place") { put("w", wide); put("h", tall); put("scale", scale) }
        // The page learns about its new size a moment later.
        for (turn in 1..60) { val (w, h) = numbers(view.run("[innerWidth, innerHeight]")); if (abs(w - wide / scale) < 1.6 && abs(h - tall / scale) < 1.6) return; delay(15) }
    }
    private suspend fun withPictures(view: Web.View) { for (turn in 1..20) { if ((view.run("[...document.images].every(i => i.complete)") as? JsonPrimitive)?.contentOrNull != "false") return; delay(60) } }
    private suspend fun piece(view: Web.View, sheet: Laid, n: Int) {
        val (y) = numbers(view.run("scrollTo(0, ${n * sheet.tile / sheet.scale}), [scrollY]"))
        val image = WebRenderer.picture(view, false)
        val picture = withContext(Dispatchers.Default) { image.use { it.toComposeImageBitmap() } }
        sheet.pictures[n] = PaperPiece(picture, (n * sheet.tile - (y * sheet.scale).roundToInt()).coerceIn(0, maxOf(0, picture.height - 1)))
    }
    /** Draws what's to be seen, then what comes next, and forgets what's far away. */
    suspend fun draw(sheet: Laid, first: Int, last: Int) {
        for (n in (first..last) + listOf(last + 1, first - 1, last + 2)) {
            if (n !in 0 until sheet.count || n in sheet.pictures) continue
            try { door.withLock { if (sheet !== this.sheet) return; val view = view ?: return again(); piece(view, sheet, n) } } catch (e: CancellationException) { throw e } catch (_: Exception) { return }
        }
        sheet.pictures.keys.filter { it < first - 4 || it > last + 4 }.forEach { sheet.pictures -= it }
    }
    private fun again() { laid = Triple(IntSize.Zero, 0f, 0f); scope.launch { delay(300); sheet?.let { arrange(room, (it.scale / zoom).toFloat()) } } }

    fun link(at: Offset): PaperLink? = sheet?.links?.lastOrNull { at in it.place }
    /** Where a heading is that a link in the same document leads to, in pixels. */
    suspend fun spot(name: String): Int? { val now = sheet ?: return null; return asked("T.spot(${JsonPrimitive(name)})")?.let { numbers(it).firstOrNull() }?.let { ((it - 12) * now.scale).roundToInt() } }

    // MARK: Marking and finding

    private var count = 0
    /** Marks everything between two places. While the mouse is on its way, only the newest place counts. */
    fun mark(from: Offset, to: Offset, how: String = "") {
        val mine = ++count
        scope.launch { door.withLock {
            if (mine != count) return@withLock
            val said = try { view?.run("T.mark(${from.x}, ${from.y}, ${to.x}, ${to.y}, '$how')") } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            marks = rects(said)
        } }
    }
    suspend fun markAll() { count++; marks = rects(asked("T.markAll()")) }
    fun unmark() { count++; marks = emptyList() }
    suspend fun marked(): String? = if (marks.isEmpty()) null else (asked("T.marked()") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
    /** Says how often [words] are there. */
    suspend fun find(words: String): Int {
        hits = if (words.isBlank()) emptyList() else (asked("T.find(${JsonPrimitive(words.trim())})") as? JsonArray).orEmpty().map(::rects)
        return hits.size
    }
    private suspend fun asked(code: String): JsonElement? = door.withLock { try { view?.run(code) } catch (e: CancellationException) { throw e } catch (_: Exception) { null } }
    private fun numbers(from: JsonElement?): List<Double> = (from as? JsonArray)?.map { (it as? JsonPrimitive)?.doubleOrNull ?: 0.0 }?.takeIf { it.isNotEmpty() } ?: throw AppError("The page doesn't answer.")
    private fun rects(from: JsonElement?): List<Rect> = (from as? JsonArray).orEmpty().map { (it as? JsonPrimitive)?.doubleOrNull ?: 0.0 }.chunked(4).filter { it.size == 4 }.map(::rect)
    private fun rect(a: List<Double>) = Rect(a[0].toFloat(), a[1].toFloat(), (a[0] + a[2]).toFloat(), (a[1] + a[3]).toFloat())

    // MARK: Without the engine

    private suspend fun withoutEngine(): PlainLook = withContext(Dispatchers.IO) {
        val scratch = folder ?: Paths.fresh().also { folder = it }
        try {
            if (page is WebPageOf.Text && page.isClear) {
                val file = File(scratch, "drawing.svg").apply { writeBytes(Base64.getMimeDecoder().decode(page.html.substringAfter("base64,").substringBefore('"'))) }
                return@withContext PlainLook.Drawing(WebRenderer.svg(file).asImageBitmap())
            }
            val file = when (page) { is WebPageOf.Local -> page.file; is WebPageOf.Text -> File(scratch, "page.html").apply { writeText("\uFEFF" + page.html) } }
            val target = File(scratch, "page.pdf")
            Converter.documentPDF(file, FileKind.DOCUMENT, ConvertOptions(), target)
            PlainLook.Pages(PdfPaper.open(target))
        } catch (e: CancellationException) { throw e } catch (e: Exception) { PlainLook.Failed(e.message ?: "It may be damaged.") }
    }

    fun end() {
        view?.close(); view = null
        val paper = (plain as? PlainLook.Pages)?.paper; val made = folder
        App.scope.launch(Dispatchers.IO) { paper?.close(); made?.deleteRecursively() }
        scope.cancel()
    }

    private companion object {
        val levels = listOf(0.5f, 0.67f, 0.8f, 0.9f, 1f, 1.1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f, 4f)
        /**
         * What the app wants to know about a page, as functions in the page. Its own scripts don't run, so nobody else can call them.
         * "tidy" makes one long sheet out of it: what sticks to the window's edge or scrolls by itself would be in every piece, or missing in all of them.
         */
        val TOOLS = """(() => {
          const T = window.T = {}, root = document.documentElement;
          const style = document.createElement('style');
          style.textContent = '*{scrollbar-width:none!important;scroll-behavior:auto!important;caret-color:transparent!important}::-webkit-scrollbar{display:none!important}';
          (document.head || root).append(style);
          const set = (e, all) => { for (const name in all) e.style.setProperty(name, all[name], 'important'); };
          for (const i of document.images) i.loading = 'eager';
          for (const e of [...document.querySelectorAll('*')].slice(0, 40000)) {
            const s = getComputedStyle(e);
            if (s.position === 'fixed') set(e, {position: 'absolute'}); else if (s.position === 'sticky') set(e, {position: 'relative', top: 'auto', bottom: 'auto'});
            if (/auto|scroll/.test(s.overflowY) && e.scrollHeight > e.clientHeight + 2 && e.clientHeight > innerHeight * 0.4)
              for (let up = e; up && up !== root; up = up.parentElement) if (up === e || up.scrollHeight > up.clientHeight + 2) set(up, {height: 'auto', 'max-height': 'none', overflow: 'visible'});
          }
          set(root, {overflow: 'visible'}); if (document.body && /hidden|clip/.test(getComputedStyle(document.body).overflowY)) set(document.body, {overflow: 'visible', height: 'auto'});

          const flat = (all, out) => {
            for (const r of all) {
              if (r.width < 0.5 || r.height < 0.5) continue;
              const x = r.x + scrollX, y = r.y + scrollY, n = out.length;
              // Words next to each other are one piece.
              if (n && Math.abs(out[n - 3] - y) < 1 && Math.abs(out[n - 1] - r.height) < 1 && Math.abs(out[n - 4] + out[n - 2] - x) < 1.5) out[n - 2] = x + r.width - out[n - 4]; else out.push(x, y, r.width, r.height);
            }
            return out;
          };
          T.size = () => { const b = document.body || root; return [Math.max(root.scrollWidth, b.scrollWidth), Math.max(root.scrollHeight, b.scrollHeight)]; };
          T.links = () => [...document.links].slice(0, 5000).flatMap(a => {
            const own = a.getAttribute('href') || '', to = own[0] === '#' ? own : a.href;
            return !/^(https?:|mailto:|#)/i.test(to) || to.startsWith('DOCUMENT') ? [] : [a, ...a.querySelectorAll('img, svg')].flatMap(e => [...e.getClientRects()].slice(0, 8)).map(r => [r.x + scrollX, r.y + scrollY, r.width, r.height, to]);
          });
          T.spot = name => { let e = null; for (const n of [name, (() => { try { return decodeURIComponent(name); } catch { return name; } })()]) e = e || document.getElementById(n) || document.getElementsByName(n)[0]; return e ? [e.getBoundingClientRect().y + scrollY] : name === '' || name === 'top' ? [0] : null; };

          const block = n => { let e = n.parentElement; while (e && e !== document.body && /^inline|contents/.test(getComputedStyle(e).display)) e = e.parentElement; return e || root; };
          const caret = (x, y) => {
            const wide = root.clientWidth, high = innerHeight;
            scrollTo(0, y - high / 2);
            const c = document.caretRangeFromPoint(Math.min(Math.max(x, 1), wide - 1), Math.min(Math.max(y - scrollY, 1), high - 1));
            return c && [c.startContainer, c.startOffset];
          };
          let held = null;
          T.hold = y => { const c = caret(root.clientWidth / 2, y + 8); held = null; if (c) { const r = document.createRange(); r.setStart(...c); r.setEnd(...c); const box = r.getClientRects()[0]; if (box) held = [r, box.y + scrollY - y]; } };
          T.held = () => { const box = held && held[0].getClientRects()[0]; return box ? Math.max(0, box.y + scrollY - held[1]) : null; };
          const texts = r => {
            const top = r.commonAncestorContainer;
            if (top.nodeType === 3) return [top];
            const walk = document.createTreeWalker(top, NodeFilter.SHOW_TEXT), all = [];
            for (let n = walk.nextNode(); n; n = walk.nextNode()) if (r.intersectsNode(n)) all.push(n); else if (all.length) break;
            return all;
          };
          const shapes = r => {
            const out = [], one = document.createRange();
            for (const n of texts(r)) {
              const a = n === r.startContainer ? r.startOffset : 0, b = n === r.endContainer ? r.endOffset : n.length;
              if (a >= b || !n.data.slice(a, b).trim()) continue;
              one.setStart(n, a); one.setEnd(n, b); flat(one.getClientRects(), out);
              if (out.length > 80000) break;
            }
            return out;
          };
          T.mark = (x, y, u, v, how) => {
            const to = caret(u, v);
            if (how !== 'more' || !T.from) T.from = x === u && y === v ? to : caret(x, y);
            if (!T.from || !to) return [];
            const r = T.range = document.createRange();
            r.setStart(...T.from); r.setEnd(...T.from);
            if (r.comparePoint(...to) < 0) r.setStart(...to); else r.setEnd(...to);
            const n = to[0];
            if (how === 'word' && n.nodeType === 3) {
              const letter = /[\p{L}\p{N}\p{M}_'’]/u; let a = to[1], b = a;
              while (a > 0 && letter.test(n.data[a - 1])) a--;
              while (b < n.length && letter.test(n.data[b])) b++;
              r.setStart(n, a); r.setEnd(n, b); T.from = [n, a];
            }
            if (how === 'block') { const e = n.nodeType === 3 ? block(n) : n; r.selectNodeContents(e); T.from = [r.startContainer, r.startOffset]; }
            return shapes(r);
          };
          T.markAll = () => { const r = T.range = document.createRange(); r.selectNodeContents(document.body || root); return shapes(r); };
          // The engine knows best where a line ends and a paragraph begins.
          T.marked = () => { if (!T.range) return ''; const s = getSelection(); s.removeAllRanges(); s.addRange(T.range); const text = s.toString(); s.removeAllRanges(); return text; };

          let index = null;
          T.find = words => {
            if (!index) {
              index = {text: '', nodes: [], starts: []};
              const walk = document.createTreeWalker(document.body || root, NodeFilter.SHOW_TEXT); let before = null; const parts = []; let long = 0;
              for (let n = walk.nextNode(); n; n = walk.nextNode()) {
                if (/^(script|style|noscript|template|title)$/i.test(n.parentElement.localName) || !n.data) continue;
                const here = block(n);
                if (before && here !== before) { parts.push('\0'); long++; }
                before = here; index.nodes.push(n); index.starts.push(long); parts.push(n.data); long += n.length;
              }
              index.text = parts.join('');
            }
            const sign = new RegExp(words.split(/\s+/).map(w => w.replace(/[.*+?^${'$'}{}()|[\]\\\/]/g, '\\${'$'}&')).join('\\s+'), 'giu');
            const at = place => { let a = 0, b = index.starts.length - 1; while (a < b) { const m = (a + b + 1) >> 1; if (index.starts[m] <= place) a = m; else b = m - 1; } return a; };
            const all = [], r = document.createRange();
            for (let hit = sign.exec(index.text); hit && all.length < 3000; hit = sign.exec(index.text)) {
              const out = [], end = hit.index + hit[0].length;
              for (let n = at(hit.index); n < index.nodes.length && index.starts[n] < end; n++) {
                const node = index.nodes[n], a = Math.max(0, hit.index - index.starts[n]), b = Math.min(node.length, end - index.starts[n]);
                if (a < b) { r.setStart(node, a); r.setEnd(node, b); flat(r.getClientRects(), out); }
              }
              if (out.length) all.push(out);
              if (!hit[0].length) sign.lastIndex++;
            }
            return all;
          };
          return true;
        })()""".replace("DOCUMENT", WebRenderer.HOME)
    }
}

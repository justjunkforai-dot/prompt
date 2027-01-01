package com.transformer.anyformat.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Archive
import com.transformer.anyformat.core.ConvertOptions
import com.transformer.anyformat.core.Converter
import com.transformer.anyformat.core.FileKind
import com.transformer.anyformat.core.Fonts
import com.transformer.anyformat.core.Media
import com.transformer.anyformat.core.Model
import com.transformer.anyformat.core.Models
import com.transformer.anyformat.core.Native
import com.transformer.anyformat.core.NeedsPassword
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.Quality
import com.transformer.anyformat.core.Writers
import com.transformer.anyformat.core.Vault
import com.transformer.anyformat.core.WrongPassword
import com.transformer.anyformat.core.told
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune
import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shows any file. Things Android can't show are converted on the fly, and as a last resort every file has a byte view. */
@Composable fun PreviewScreen(file: File) = Preview(file, null, Go::back)

/** Set when looking at a file that is still inside the archive [within]. */
class Peek(val within: String, val save: (() -> Unit)?)

/** What a file turns out to be good for. */
sealed interface FileLook {
    data object Loading : FileLook
    class Photos(val files: List<File>) : FileLook
    class Sheets(val paper: Paper) : FileLook
    class Playing(val isVideo: Boolean) : FileLook
    class Page(val page: WebPageOf) : FileLook
    class Text(val lines: Lines) : FileLook
    class Table(val sheets: List<Grid>) : FileLook
    class Contents(val entries: List<Archive.Entry>, val password: String?) : FileLook
    class Letters(val fonts: List<Fonts.Font>) : FileLook
    class Solid(val model: Model) : FileLook
    data object Bytes : FileLook
    class Locked(val text: String, val wasWrong: Boolean) : FileLook
    class Failed(val text: String) : FileLook

    companion object {
        private val slides = setOf("pptx", "ppsx", "ppt", "odp")
        /** The engine's pictures of these are better than what Android makes of them, if it knows them at all. */
        private val drawn = setOf("svg", "svgz", "ico", "icns")

        /** [scratch] is for what has to stay as long as the file is on screen. Not on the main thread. */
        suspend fun of(file: File, kind: FileKind, choice: String, password: String?, scratch: File, alone: Boolean): FileLook {
            when (choice) {
                "text" -> return Text(Lines.read(file))
                "hex" -> return Bytes
                "archive" -> return Contents(Archive.list(file, password), password)
            }
            val ext = file.extension.lowercase()
            val options = ConvertOptions(password = password)
            return when (kind) {
                FileKind.IMAGE -> if (ext == "svg" || ext == "svgz") Page(WebPageOf.Text(drawing(file), true)) else if (ext !in drawn && Pictures.canShow(file)) Photos(if (alone) listOf(file) else neighbours(file)) else Sheets(EnginePaper.open(file))
                FileKind.VIDEO, FileKind.AUDIO -> Playing(Native.probe(file.path)?.hasVideo ?: (kind == FileKind.VIDEO))
                FileKind.ARCHIVE -> Contents(Archive.list(file, password), password)
                FileKind.TEXT, FileKind.DATA, FileKind.SUBTITLE -> Text(Lines.read(file))
                FileKind.FONT -> Letters(Fonts.read(file))
                FileKind.MODEL -> if (ext in Models.readable) Solid(Models.read(file)) else Bytes
                FileKind.PDF -> Sheets(PdfPaper.open(file, password))
                FileKind.TABLE -> Table(Grid.read(file, kind).ifEmpty { return Bytes })
                FileKind.DOCUMENT -> when (ext) {
                    "html", "htm", "xhtml" -> Page(WebPageOf.Local(file))
                    in slides -> { val pdf = File(scratch, "slides.pdf"); Converter.documentPDF(file, kind, options, pdf); Sheets(PdfPaper.open(pdf)) }
                    else -> Page(WebPageOf.Text(Writers.html(Converter.richDoc(file, kind, options))))
                }
                FileKind.FOLDER, FileKind.OTHER -> Bytes
            }
        }
        /** The pictures of a folder, to swipe through in the order of the list. */
        fun neighbours(file: File): List<File> {
            val folder = file.parentFile ?: return listOf(file)
            val all = Folders.list(folder, Prefs.text("sort") ?: "date").orEmpty().filter { it.kind == FileKind.IMAGE && it.file.extension.lowercase() !in drawn }.map { it.file }
            // One that was just deleted or moved away leaves the others behind.
            return if (file in all || !file.exists()) all else listOf(file)
        }
        private fun drawing(file: File): String {
            val data = file.readBytes().let { if (it.size > 2 && it[0] == 0x1F.toByte() && it[1] == 0x8B.toByte()) GZIPInputStream(it.inputStream()).readBytes() else it }
            return "<!DOCTYPE html><html><head><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"/><style>html,body{margin:0;height:100%;background:transparent}img{display:block;width:100%;height:100%;object-fit:contain}</style></head>" +
                "<body><img src=\"data:image/svg+xml;base64,${android.util.Base64.encodeToString(data, android.util.Base64.NO_WRAP)}\"/></body></html>"
        }
    }
}

@Composable internal fun Preview(file: File, peek: Peek?, leave: () -> Unit) {
    // Swiping through pictures leads to other files than the one that was opened.
    var path by rememberSaveable(file.path) { mutableStateOf(file.path) }
    val current = remember(path) { File(path) }
    var choice by rememberSaveable(file.path) { mutableStateOf("auto") }
    var password by remember(file) { mutableStateOf<String?>(null) }
    var tries by remember(file) { mutableIntStateOf(0) }
    var kind by remember(file) { mutableStateOf(FileKind.byName(file.name)) }
    var shown by remember(file) { mutableStateOf<FileLook>(FileLook.Loading) }
    val scratch = remember(file) { Paths.fresh() }
    val finder = remember(file, choice) { Finder() }
    var wraps by rememberSaveable { mutableStateOf(true) }
    var isBare by remember { mutableStateOf(false) }
    var isFull by remember { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }

    LaunchedEffect(file, choice, tries) {
        shown = FileLook.Loading
        shown = try {
            withContext(Dispatchers.IO) {
                kind = FileKind.detect(current)
                Paths.cleaningUp { FileLook.of(current, kind, choice, password, scratch, peek != null) }
            }
        } catch (e: CancellationException) { throw e
        } catch (e: NeedsPassword) { FileLook.Locked(if (kind == FileKind.ARCHIVE) "The file list of this archive is locked." else "This file is locked.", false)
        } catch (e: WrongPassword) { FileLook.Locked("", true)
        } catch (e: Throwable) { FileLook.Failed(e.told) }
    }
    DisposableEffect(scratch) { onDispose { App.scope.launch(Dispatchers.IO) { scratch.deleteRecursively() } } }
    // It may be drawing at this moment, which nobody should wait for.
    DisposableEffect(shown) { val now = shown; onDispose { if (now is FileLook.Sheets) App.scope.launch(Dispatchers.IO) { now.paper.close() } } }
    DisposableEffect(isBare || isFull) { val hides = isBare || isFull; if (hides) Library.isSelecting = true; onDispose { if (hides) Library.isSelecting = false } }
    var stamp by remember(path) { mutableLongStateOf(0) }
    LaunchedEffect(Library.version) {
        val now = withContext(Dispatchers.IO) { current.lastModified() }
        if (peek == null && shown !is FileLook.Photos && now == 0L) leave()
        // Saved over by one of the tools.
        if (stamp != 0L && now != 0L && now != stamp) tries++
        stamp = now
    }

    val screen = LocalConfiguration.current
    val room = screen.screenWidthDp / screen.fontScale
    val searches = shown is FileLook.Text || shown is FileLook.Page || shown is FileLook.Table
    val end: @Composable RowScope.() -> Unit = {
        if (searches) GlassIcon(Icons.Rounded.Search, "Find") { finder.isOpen = true }
        GlassMore { close ->
            for ((name, title) in listOf("auto" to "Best view", "text" to "Plain text", "hex" to "Bytes", "archive" to "Archive contents")) MenuItem(title, chosen = choice == name) { close(); choice = name }
            MenuLine()
            if (shown is FileLook.Text) MenuItem("Wrap long lines", Icons.AutoMirrored.Rounded.WrapText, chosen = wraps) { close(); wraps = !wraps }
            if (kind == FileKind.AUDIO && peek == null && !Vault.holds(current)) MenuItem("Play in the background", Icons.Rounded.PlayArrow) { close(); Player.play(listOf(Tune.file(current))) }
            if (peek == null) FileTools(current, kind, close)
            MenuItem("Share", Icons.Rounded.Share) { close(); Share.files(listOf(current)) }
            MenuItem("Open with another app", Icons.AutoMirrored.Rounded.OpenInNew) { close(); Share.open(current) }
            if (peek == null) { MenuLine(); FileKeeping(current, close); MenuLine(); MenuItem("Delete", Icons.Rounded.Delete, danger = true) { close(); isDeleting = true } }
        }
        if (peek == null) GlassPill("Convert", Icons.Rounded.Autorenew, room < if (searches) 460 else 360) { Library.converting = listOf(current) }
        else peek.save?.let { GlassPill("Save", Icons.Rounded.Download, room < 460, it) }
    }
    val about = peek?.let { "in ${it.within}" }
    val word = if (peek == null) "Back" else "Done"

    val contents = shown as? FileLook.Contents
    if (contents != null) ArchivePreview(remember(contents) { ArchiveState(current, contents.entries, contents.password, peek != null) }, current.name, about, word, leave, end)
    else Frame(current.name, leave, word = word, about = about, isBare = isBare, end = end) { inner ->
        when (val now = shown) {
            FileLook.Loading, is FileLook.Contents -> Busy("Opening…")
            is FileLook.Photos -> PicturePager(now.files, current, peek != null, { isBare = !isBare }, leave) { path = it.path }
            is FileLook.Sheets -> SheetsView(now.paper, current.name, if (now.paper.isWhite) inner else PaddingValues(0.dp), if (now.paper.isWhite) null else { -> isBare = !isBare })
            is FileLook.Playing -> MediaPreview(current, now.isVideo, scratch, isFull, { isFull = it }, { isBare = it }, inner, if (peek == null && !Vault.holds(current)) { -> Player.play(listOf(Tune.file(current))) } else null, {
                val copy = File(scratch, "preview." + if (now.isVideo) "mp4" else "m4a")
                // Leaving the screen stops the work, so it can't hold up the next conversion.
                try { Paths.cleaningUp { Media.convert(current, copy, copy.extension, Quality.small) }; copy.takeIf { it.length() > 0 } } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            }) { shown = FileLook.Failed(it) }
            is FileLook.Page -> WebPreview(now.page, finder, inner)
            is FileLook.Text -> TextPreview(now.lines, finder, wraps, inner)
            is FileLook.Table -> TablePreview(now.sheets, finder, inner)
            is FileLook.Letters -> FontPreview(now.fonts, inner)
            is FileLook.Solid -> ModelView(now.model, current.name)
            FileLook.Bytes -> HexPreview(current, inner)
            is FileLook.Locked -> LockedView(now.text, now.wasWrong, Modifier.padding(inner)) { password = it; tries++ }
            is FileLook.Failed -> Notice(Icons.Rounded.WarningAmber, now.text, Modifier.padding(inner)) { GlassButton("Show bytes") { choice = "hex" } }
        }
    }
    if (isDeleting) Alert("Delete “${current.name}”?", Library.fate(listOf(current)), { isDeleting = false }, buttons = listOf(AlertButton("Delete", strong = true, danger = true) { Library.delete(listOf(current)) }, AlertButton("Cancel")))
}

@Composable private fun PicturePager(first: List<File>, start: File, isAlone: Boolean, tapped: () -> Unit, leave: () -> Unit, changed: (File) -> Unit) {
    var files by remember(first) { mutableStateOf(first) }
    val state = rememberPagerState(first.indexOf(start).coerceAtLeast(0)) { files.size }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Library.version) {
        if (isAlone) return@LaunchedEffect
        // One was deleted, or a new one came.
        val left = withContext(Dispatchers.IO) { val near = files.getOrNull(state.currentPage) ?: start; FileLook.neighbours(near).filter { it.exists() } }
        if (left.isEmpty()) leave() else if (left != files) { val here = files.getOrNull(state.currentPage); files = left; val at = left.indexOf(here); if (at >= 0 && at != state.currentPage) state.scrollToPage(at) }
    }
    LaunchedEffect(state) { snapshotFlow { files.getOrNull(state.settledPage) }.collect { it?.let(changed) } }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    HorizontalPager(state, Modifier.fillMaxSize().focusRequester(focus).focusable().onKeyEvent { event ->
        val by = when (event.key) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> 0 }
        if (by == 0 || event.type != KeyEventType.KeyDown) false else { scope.launch { state.animateScrollToPage((state.currentPage + by).coerceIn(0, files.lastIndex)) }; true }
    }, beyondViewportPageCount = 1, pageSpacing = 16.dp, key = { files[it].path }) { n -> PictureView(files[n], state.settledPage == n, tapped) }
}
@Composable private fun PictureView(file: File, isCurrent: Boolean, tapped: () -> Unit) {
    val paper by produceState<Result<Paper>?>(null, file) {
        value = try { Result.success(PicturePaper.open(file)) } catch (e: CancellationException) { throw e } catch (_: Exception) {
            // Broken ones, and kinds that Android only pretends to know.
            try { Result.success(EnginePaper.open(file)) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
        }
    }
    val found = paper ?: return
    val open = found.getOrNull() ?: return Notice(Icons.Rounded.BrokenImage, found.exceptionOrNull()!!.told)
    DisposableEffect(open) { onDispose { App.scope.launch(Dispatchers.IO) { open.close() } } }
    val state = rememberPaperState(open)
    LaunchedEffect(isCurrent) { if (!isCurrent) state.reset() }
    PaperView(state, file.name, onTap = tapped)
}

/** Pages below each other. */
@Composable private fun SheetsView(paper: Paper, name: String, room: PaddingValues, tapped: (() -> Unit)?) = Box(Modifier.fillMaxSize()) {
    val state = rememberPaperState(paper)
    PaperView(state, name, room = room, onTap = tapped ?: {})
    if (paper.pages.size > 1) {
        val page by remember(state) { derivedStateOf { if (state.boxes.isEmpty()) 1 else state.current + 1 } }
        Scrubber({ state.part }, { state.isMoving }, room, { "$page of ${paper.pages.size}" }, state::jump)
        PassingNote("$page of ${paper.pages.size}", { state.isMoving }, room)
    }
}

/** A thing in space: one finger turns it, two make it bigger. While it moves it's drawn a little coarser. */
@Composable private fun ModelView(model: Model, name: String) {
    var turn by remember { mutableFloatStateOf(30f) }
    var tilt by remember { mutableFloatStateOf(20f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var isHeld by remember { mutableStateOf(false) }
    var picture by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(model) {
        val rough = if (model.count > 150_000) 260 else 420
        // Always the newest angle: while one picture is made, the ones in between are left out.
        snapshotFlow { Triple(turn, tilt, isHeld) }.conflate().collect { (turn, tilt, held) -> picture = withContext(Dispatchers.Default) { Models.draw(model, if (held) rough else 1200, turn.toDouble(), tilt.toDouble()) }.asImageBitmap() }
    }
    if (picture == null) Busy("Opening…")
    Spacer(Modifier.fillMaxSize().semantics { contentDescription = name }.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown()
            isHeld = true
            try { do {
                val event = awaitPointerEvent()
                val pan = event.calculatePan()
                turn += pan.x * 0.35f
                tilt = (tilt + pan.y * 0.35f).coerceIn(-89f, 89f)
                zoom = (zoom * event.calculateZoom()).coerceIn(0.5f, 6f)
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            } while (event.changes.any { it.pressed }) } finally { isHeld = false }
        }
    }.drawBehind {
        val now = picture ?: return@drawBehind
        val side = min(size.width, size.height) * 1.05f * zoom
        withTransform({ translate((size.width - side) / 2, (size.height - side) / 2); scale(side / now.width, side / now.height, Offset.Zero) }) { drawImage(now, filterQuality = FilterQuality.Medium) }
    })
}

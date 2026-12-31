package com.transformer.anyformat.ui

import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PostAdd
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.zIndex
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.AppError
import com.transformer.anyformat.core.Converter
import com.transformer.anyformat.core.NeedsPassword
import com.transformer.anyformat.core.PageSource
import com.transformer.anyformat.core.PageStack
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.WrongPassword
import com.transformer.anyformat.core.told
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A PDF while its pages are being sorted. */
@Stable class PagesModel(val file: File) {
    val source = PageSource()
    var stack by mutableStateOf(PageStack()); private set
    var selection by mutableStateOf(emptySet<String>())
    /** What it's locked with once it's saved. Null: anybody can open it. */
    var password by mutableStateOf<String?>(null)
    var isReady by mutableStateOf(false); private set
    var isAdding by mutableStateOf(false); private set
    var problem by mutableStateOf<String?>(null)
    /** Null: no question. Otherwise whether the last answer was wrong. */
    var asksPassword by mutableStateOf<Boolean?>(null)
    private var first = PageStack()
    private var firstPassword: String? = null
    private val pictures = LruCache<String, Bitmap>(150)
    private val folders = ArrayList<File>()
    private var isClosed = false

    val isChanged get() = stack != first || password != firstPassword
    val chosen get() = stack.pages.filter { it.id in selection }

    suspend fun open(with: String? = null) {
        if (isReady || problem != null) return
        try {
            val (number, count) = source.add(file, with)
            stack = stack.add(count, number)
            first = stack; firstPassword = with; password = with
            isReady = true
        } catch (_: NeedsPassword) { asksPassword = false } catch (_: WrongPassword) { asksPassword = true } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = e.told }
    }

    /** Adds PDFs and pictures at the end. */
    fun add(uris: List<Uri>) {
        if (uris.isEmpty() || isAdding) return
        isAdding = true
        App.scope.launch {
            // The pages are read from it as long as they're needed.
            val folder = Paths.fresh().also { folders += it }
            try {
                val joined = File(folder, "added.pdf")
                withContext(Dispatchers.IO) {
                    val copies = uris.map { uri ->
                        val copy = Paths.unique(Library.nameOf(uri), File(folder, "own").apply { mkdirs() })
                        val input = App.context.contentResolver.openInputStream(uri) ?: throw AppError("This app didn't hand the file over.")
                        input.use { from -> copy.outputStream().use { from.copyTo(it, 1 shl 18) } }
                        copy
                    }
                    Paths.cleaningUp { Converter.combine(copies, joined) {} }
                }
                val (number, count) = source.add(joined)
                stack = stack.add(count, number)
            } catch (_: NeedsPassword) { problem = "That PDF is locked. Open it with “Pages…” and remove its password first." } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = e.told }
            isAdding = false
            if (isClosed) folder.deleteRecursively()
        }
    }

    fun ready(page: PageStack.Page): Bitmap? = pictures[key(page)]
    suspend fun picture(page: PageStack.Page): Bitmap? = ready(page) ?: source.picture(page, 360)?.also { pictures.put(key(page), it) }
    private fun key(page: PageStack.Page) = "${page.source} ${page.number}"

    fun lock(new: String) { if (new.isEmpty()) return; if (PageSource.isPossible(new)) password = new else problem = PageSource.IMPOSSIBLE }
    fun toggle(id: String) { selection = if (id in selection) selection - id else selection + id }
    fun turn() { stack = stack.turn(selection) }
    fun remove() { stack = stack.remove(selection); selection = emptySet() }
    fun move(id: String, by: Int) { stack = stack.move(id, by) }
    fun move(id: String, to: String) { stack = stack.move(id, to) }
    fun close() {
        if (isClosed) return
        isClosed = true
        App.scope.launch { source.leave(); if (!isAdding) withContext(Dispatchers.IO) { folders.forEach { it.deleteRecursively() } } }
    }
}

/** Moves things in a grid with a finger. The one that's held stays under the finger, whatever the others do. */
@Stable private class GridReorder(private val grid: LazyGridState, private val scope: CoroutineScope, private val move: (String, String) -> Unit) {
    var held by mutableStateOf<String?>(null); private set
    /** Where the held one should be. */
    private var place by mutableStateOf(Offset.Zero)
    private var edge: Job? = null

    private fun info(key: String) = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
    fun shift(key: String): Offset = if (key != held) Offset.Zero else info(key)?.let { place - it.offset.toOffset() } ?: Offset.Zero

    fun start(at: Offset) {
        val item = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.contentType == TILE && at.x >= it.offset.x && at.x < it.offset.x + it.size.width && at.y >= it.offset.y && at.y < it.offset.y + it.size.height } ?: return
        place = item.offset.toOffset()
        held = item.key as String
        Feel.hold()
        // Held at the edge, the pages run on.
        edge = scope.launch { while (true) {
            withFrameNanos {}
            val me = info(held ?: break) ?: continue
            val room = grid.layoutInfo
            val low = room.viewportStartOffset + room.beforeContentPadding
            val high = room.viewportEndOffset - room.afterContentPadding
            val push = if (place.y < low) (place.y - low) / 9f else if (place.y + me.size.height > high) (place.y + me.size.height - high) / 9f else 0f
            if (push != 0f) { grid.scrollBy(push.coerceIn(-26f, 26f)); swap() }
        } }
    }
    fun drag(by: Offset) { place += by; swap() }
    private fun swap() {
        val key = held ?: return
        val me = info(key) ?: return
        val x = place.x + me.size.width / 2f
        val y = place.y + me.size.height / 2f
        val other = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key != key && it.contentType == TILE && x > it.offset.x && x < it.offset.x + it.size.width && y > it.offset.y && y < it.offset.y + it.size.height } ?: return
        // A grid holds on to its first item. Here the place matters, not the page.
        if (me.index == grid.firstVisibleItemIndex || other.index == grid.firstVisibleItemIndex) grid.requestScrollToItem(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset)
        Feel.tick()
        move(key, other.key as String)
    }
    fun end() { edge?.cancel(); if (held != null) { held = null; Feel.land() } }
    companion object { const val TILE = "page" }
}

/** The pages of a PDF side by side: drag to sort, tap to choose. */
@Composable fun PagesScreen(model: PagesModel, leave: () -> Unit) {
    val scope = rememberCoroutineScope()
    var isLocking by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { model.open() }
    Box(Modifier.fillMaxSize()) {
        Frame(model.file.name, leave, word = "Cancel", end = { if (model.isReady) { PagesMore(model, { isLocking = true }) { said = it }; Saving(model, leave) } }) { room ->
            if (model.isReady) PagesGrid(model, room.with(16.dp, top = 6.dp, bottom = 96.dp)) else model.problem?.let { Notice(Icons.Rounded.PictureAsPdf, it) } ?: Busy("Opening…")
        }
        if (model.isReady) PagesBar(model, said, Modifier.align(Alignment.BottomCenter).padding(bottom = LocalBars.current + 6.dp)) { said = it }
    }
    model.asksPassword?.let { wasWrong ->
        PasswordEntry("Password needed", (if (wasWrong) "That password didn't work. " else "") + "“${model.file.name}” is locked.", "Password", "Open", { model.asksPassword = null }, leave) { scope.launch { model.open(it) } }
    }
    if (isLocking) PasswordEntry("Lock with a password", "The PDF asks for it from the next time it's saved. Nobody can open it without the password, so don't lose it.", "New password", "Lock", { isLocking = false }, {}, model::lock)
    if (model.isReady) model.problem?.let { Alert("Something went wrong", it, { model.problem = null }) }
}

@Composable private fun PasswordEntry(title: String, text: String, hint: String, word: String, close: () -> Unit, cancel: () -> Unit, done: (String) -> Unit) {
    var typed by remember(text) { mutableStateOf("") }
    // Closing it means no, unless a password was given.
    Alert(title, text, { close() }, {
        Field(typed, { typed = it }, hint, keyboard = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go), actions = KeyboardActions(onGo = { if (typed.isNotEmpty()) { close(); done(typed) } }), secret = true)
    }, listOf(AlertButton(word, strong = true, enabled = typed.isNotEmpty()) { done(typed) }, AlertButton("Cancel", onTap = cancel)))
}

// MARK: Pages

@Composable private fun PagesGrid(model: PagesModel, room: PaddingValues) {
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val order = remember(model) { GridReorder(grid, scope, model::move) }
    val side = room.calculateStartPadding(LocalLayoutDirection.current)
    LazyVerticalGrid(GridCells.Adaptive(98.dp), Modifier.fillMaxSize().pointerInput(order) {
        detectDragGesturesAfterLongPress({ order.start(it - Offset(side.toPx(), grid.layoutInfo.beforeContentPadding.toFloat())) }, order::end, order::end) { change, by -> change.consume(); order.drag(by) }
    }, grid, room, verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(model.stack.pages, { _, page -> page.id }, contentType = { _, _ -> GridReorder.TILE }) { n, page ->
            val isHeld = order.held == page.id
            val lift by animateFloatAsState(if (isHeld) 1f else 0f, Motion.snappy(), label = "lift")
            PageTile(model, page, n + 1, { if (order.held == null) model.toggle(page.id) }, (if (isHeld) Modifier.zIndex(1f) else Modifier.animateItem()).graphicsLayer {
                val shift = order.shift(page.id)
                translationX = shift.x; translationY = shift.y
                scaleX = 1f + lift * 0.06f; scaleY = scaleX
                alpha = 1f - lift * 0.08f
            })
        }
        item("end", { GridItemSpan(maxLineSpan) }, "end") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(20.dp), Alignment.CenterHorizontally) {
                if (model.isAdding) CircularProgressIndicator(Modifier.size(26.dp), Color.White, 2.5.dp, Color.White.copy(0.12f))
                if (model.stack.pages.isEmpty()) Text("There are no pages left.", Modifier.padding(top = 60.dp), style = Type.body, color = Theme.second)
                else Text("Tap pages to choose them. Hold one and drag it to another place.", style = Type.footnote, color = Theme.second, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable private fun PageTile(model: PagesModel, page: PageStack.Page, number: Int, onTap: () -> Unit, modifier: Modifier) {
    val isChosen = page.id in model.selection
    val picture by produceState(model.ready(page), page.source, page.number) { if (value == null) value = model.picture(page) }
    val turn by animateFloatAsState(page.turns * 90f, Motion.snappy(), label = "turn")
    Box(modifier.tap(scale = 0.97f, onTap = onTap).testTag("page $number").semantics {
        contentDescription = "Page $number"
        selected = isChosen
        customActions = listOf(CustomAccessibilityAction("Move earlier") { model.move(page.id, -1); true }, CustomAccessibilityAction("Move later") { model.move(page.id, 1); true })
    }) {
        Column(Modifier.pane(14.dp).then(if (isChosen) Modifier.border(2.dp, Color.White, RoundedCornerShape(14.dp)) else Modifier).padding(8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f), Alignment.Center) {
                picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().graphicsLayer { rotationZ = turn }) } ?: CircularProgressIndicator(Modifier.size(22.dp), Color.White, 2.dp, Color.White.copy(0.12f))
            }
            Text("$number", style = Type.caption, color = if (isChosen) Color.White else Theme.second)
        }
        if (isChosen) Icon(Icons.Rounded.CheckCircle, null, Modifier.align(Alignment.TopEnd).padding(5.dp).size(22.dp).background(Color.Black, CircleShape), Color.White)
    }
}

@Composable private fun PagesBar(model: PagesModel, said: String?, modifier: Modifier, say: (String) -> Unit) = Column(modifier.padding(horizontal = 12.dp).widthIn(max = 520.dp).fillMaxWidth().glass(29.dp, smoked = true).padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    val isOn = model.selection.isNotEmpty()
    @Composable fun RowScope.Action(icon: ImageVector, name: String, onTap: () -> Unit) = Column(Modifier.weight(1f).tap(isOn, 0.92f, onTap = onTap).testTag("pages-$name").semantics { contentDescription = name }.heightIn(min = 54.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(22.dp), Color.White)
        Text(name, style = Type.caption.copy(fontWeight = FontWeight.Medium), maxLines = 1)
    }
    said?.let { Text(it, Modifier.padding(horizontal = 14.dp).padding(top = 8.dp), style = Type.footnote, color = Theme.second, textAlign = TextAlign.Center) }
    Row(Modifier.fillMaxWidth()) {
        Action(Icons.AutoMirrored.Rounded.RotateRight, "Rotate") { Feel.tick(); model.turn() }
        Action(Icons.Rounded.Delete, "Delete") { Feel.tick(); model.remove() }
        Action(Icons.Rounded.PostAdd, "Take out") {
            val chosen = model.chosen
            Feel.tick()
            Library.savePages(model.file, model.source, chosen, model.password, false, Paths.stem(model.file.name) + " pages.pdf")
            say(if (chosen.size == 1) "1 page is now a PDF of its own, too." else "${chosen.size} pages are now a PDF of their own, too.")
            model.selection = emptySet()
        }
    }
}

// MARK: Menus

@Composable private fun PagesMore(model: PagesModel, lock: () -> Unit, say: (String) -> Unit) = GlassMore { close ->
    MenuItem("Add a PDF or pictures", Icons.Rounded.NoteAdd, enabled = !model.isAdding) { close(); expecting(); Pick.files(arrayOf("application/pdf", "image/*")) { model.add(it) } }
    MenuItem("Add from Photos", Icons.Rounded.Collections, enabled = !model.isAdding) { close(); expecting(); Pick.photos { model.add(it) } }
    MenuLine()
    if (model.selection.size < model.stack.pages.size) MenuItem("Select all", Icons.Rounded.CheckCircle) { close(); model.selection = model.stack.pages.mapTo(HashSet()) { it.id } }
    else MenuItem("Select none", Icons.Rounded.RadioButtonUnchecked) { close(); model.selection = emptySet() }
    MenuLine()
    if (model.password == null) MenuItem("Lock with a password…", Icons.Rounded.Lock) { close(); lock() }
    else MenuItem("Remove the password", Icons.Rounded.LockOpen) { close(); model.password = null; say("Once it's saved, it opens without a password.") }
}

@Composable private fun Saving(model: PagesModel, leave: () -> Unit) = Box(Modifier.testTag("pages-save")) {
    var isOpen by remember { mutableStateOf(false) }
    fun save(over: Boolean) { isOpen = false; Library.savePages(model.file, model.source, model.stack.pages, model.password, over, model.file.name); leave() }
    GlassTap("Save", model.isChanged && model.stack.pages.isNotEmpty() && !model.isAdding) { isOpen = true }
    GlassMenu(isOpen, { isOpen = false }) {
        MenuItem("Save as a copy") { save(false) }
        MenuItem("Save over the original") { save(true) }
    }
}

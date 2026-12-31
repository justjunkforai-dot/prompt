package com.transformer.anyformat.ui

import android.net.Uri
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.FileKind
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.Trash
import com.transformer.anyformat.core.Vault
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val sorts = listOf("date" to "Newest first", "name" to "Name", "size" to "Largest first")

/** What a place in the Files tab shows. */
@Composable fun PlaceScreen(place: File) {
    @Composable fun Inner() = if (place.isDirectory) FolderScreen(place) else PreviewScreen(place)
    if (Vault.holds(place)) PrivateGate { Inner() } else if (place == Trash.shared.home) TrashScreen() else Inner()
}

private val looks = listOf(Triple("List", Icons.AutoMirrored.Rounded.ViewList, false), Triple("Grid", Icons.Rounded.GridView, true))

@Composable fun FolderScreen(folder: File) {
    val sort = Prefs.text("sort") ?: "date"
    val isTop = folder == Paths.documents
    val isPrivate = Vault.holds(folder)
    // What was here the last time is shown at once: only then the scroll place can come back.
    var all by remember(folder) { mutableStateOf(Folders.known(folder)) }
    var isShut by remember(folder) { mutableStateOf(false) }
    var isPulled by remember { mutableStateOf(false) }
    /** How many things are in the trash. Only the first folder leads there. */
    var trashed by remember { mutableIntStateOf(0) }
    LaunchedEffect(folder, sort, Library.version, isPulled) {
        val list = withContext(Dispatchers.IO) { Folders.list(folder, sort) }
        isShut = list == null
        all = list ?: emptyList()
        if (isTop) trashed = withContext(Dispatchers.IO) { Trash.shared.items().size }
        Everywhere.look()
        // Too quick to be believed otherwise.
        if (isPulled) { delay(350); isPulled = false }
    }

    var search by rememberSaveable { mutableStateOf("") }
    val words = search.trim()
    val deep by produceState(emptyList<FileItem>(), folder, words, Library.version) {
        if (words.isEmpty()) { value = emptyList(); return@produceState }
        delay(220)
        value = withContext(Dispatchers.IO) { Folders.below(folder, words) }
    }
    val pins = Library.pins
    val isGrid = Prefs.bool("files-grid")
    val shown = remember(all, words, deep, pins) {
        val hits = if (words.isEmpty()) all.orEmpty() else all.orEmpty().filter { it.name.contains(words, true) }
        (if (pins.isEmpty()) hits else hits.partition { Library.isPinned(it.file) }.let { it.first + it.second }) + deep
    }

    var isPicking by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Set<String>>(emptySet()) }
    var renaming by remember { mutableStateOf<File?>(null) }
    var deleting by remember { mutableStateOf<List<File>>(emptyList()) }
    var isAsking by remember { mutableStateOf(false) }
    val chosen = shown.filter { it.file.path in picked }.map { it.file }
    fun endPicking() { isPicking = false; picked = emptySet() }
    DisposableEffect(isPicking) { val hides = isPicking; if (hides) Library.isSelecting = true; onDispose { if (hides) Library.isSelecting = false } }
    BackHandler(isPicking) { endPicking() }

    val grid = rememberLazyGridState()
    val slides = remember { Slides() }
    LaunchedEffect(grid) { snapshotFlow { grid.isScrollInProgress }.collect { if (it) slides.close() } }
    val doer = remember(folder) {
        object : FileDoer {
            override fun open(item: FileItem) { if (isPicking) { Feel.tick(); picked = if (item.file.path in picked) picked - item.file.path else picked + item.file.path } else if (Library.path.lastOrNull() != item.file) { Zoom.source = null; Library.path = Library.path + item.file } }
            override fun convert(item: FileItem) { Library.converting = listOf(item.file) }
            override fun extract(item: FileItem) = Library.extract(item.file)
            override fun delete(item: FileItem) { deleting = listOf(item.file) }
            override fun pin(item: FileItem) { Feel.tick(); Library.togglePin(item.file) }
            override fun dragged(item: FileItem) = if (isPicking && item.file.path in picked) picked.map(::File) else listOf(item.file)
        }
    }

    val keyboard = LocalConfiguration.current.keyboard == android.content.res.Configuration.KEYBOARD_QWERTY
    val focus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    if (keyboard) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    var isOver by remember { mutableStateOf(false) }
    val source = rememberGlassSource()
    val big = LocalConfiguration.current.fontScale > 1.25f

    Box(Modifier.fillMaxSize().focusRequester(focus).focusable(keyboard).onKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
        when {
            event.isCtrlPressed && event.key == Key.F -> runCatching { searchFocus.requestFocus() }
            event.isCtrlPressed && event.key == Key.A && shown.isNotEmpty() -> { isPicking = true; picked = shown.mapTo(HashSet()) { it.file.path } }
            event.key == Key.Escape && isPicking -> endPicking()
            (event.key == Key.Delete || event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_FORWARD_DEL) && chosen.isNotEmpty() -> deleting = chosen
            else -> return@onKeyEvent false
        }
        true
    }.receives(folder) { isOver = it }) {
        Page(if (isPicking) if (chosen.isEmpty()) "Select" else "${chosen.size} selected" else Folders.title(folder), if (isPicking) Modifier.glassSource(source) else Modifier, back = !isTop && !isPicking, end = {
            if (isPicking) {
                val whole = chosen.size == shown.size
                GlassWord(if (whole) "Select none" else "Select all") { picked = if (whole) emptySet() else shown.mapTo(HashSet()) { it.file.path } }
                GlassWord("Done", true, ::endPicking)
            } else {
                GlassMore { close ->
                    MenuItem("Select", Icons.Rounded.CheckCircleOutline, enabled = shown.isNotEmpty()) { close(); isPicking = true }
                    MenuItem("New folder", Icons.Rounded.CreateNewFolder) { close(); Library.newFolder()?.let { renaming = it } }
                    if (!isPrivate) MenuItem("Send to a computer", Icons.Rounded.Devices) { close(); Library.tool = Tool.Sending }
                    MenuLine()
                    for ((title, icon, grid) in looks) MenuItem(title, icon, chosen = isGrid == grid) { close(); Prefs.set("files-grid", grid) }
                    MenuLine()
                    for ((name, title) in sorts) MenuItem(title, chosen = sort == name) { close(); Prefs.set("sort", name) }
                    if (isPrivate) return@GlassMore
                    MenuLine()
                    MenuItem("Update the downloader", Icons.Rounded.SystemUpdateAlt) { close(); DownloaderCare.update() }
                    MenuItem("About the downloader", Icons.Rounded.Info) { close(); DownloaderCare.tell() }
                    if (Everywhere.places.isEmpty()) MenuItem("Browse the whole phone", Icons.Rounded.PhoneAndroid) { close(); isAsking = true }
                }
                // With large letters the title needs the room, and "+" has it, too.
                if (!big && !isPrivate) GlassIcon(Icons.Rounded.Link, "Download from a link") { Library.linking = "" }
                AddMenu(isPrivate)
            }
        }) { room ->
            when {
                all == null -> {}
                isShut -> Notice(Icons.Rounded.Lock, "Android doesn't let any app look in here.", Modifier.padding(room))
                all!!.isEmpty() -> Empty(folder, trashed, room)
                else -> {
                    val pull = rememberPullToRefreshState()
                    PullToRefreshBox(isPulled, { isPulled = true }, Modifier.fillMaxSize(), pull, indicator = { PullToRefreshDefaults.Indicator(pull, isPulled, Modifier.align(Alignment.TopCenter).padding(top = room.calculateTopPadding()), containerColor = Color(0xFF26282C), color = Color.White) }) {
                        val bar by animateFloatAsState(if (isPicking) 76f else 0f, Motion.snappy(), label = "bar")
                        LazyVerticalGrid(GridCells.Adaptive(if (isGrid) (if (big) 130.dp else 104.dp) else if (big) 480.dp else 340.dp), Modifier.fillMaxSize(), grid, room.with(16.dp, top = 6.dp, bottom = bar.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val whole: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
                            item("search", whole, "search") {
                                Field(search, { search = it }, "Search", Modifier.padding(bottom = 4.dp).focusRequester(searchFocus), Icons.Rounded.Search, KeyboardOptions(KeyboardCapitalization.None, false, imeAction = ImeAction.Search)) {
                                    if (search.isNotEmpty()) IconTap(Icons.Rounded.Close, "Clear", Modifier.height(24.dp), size = 20.dp, room = 34.dp, tint = Theme.second) { search = "" }
                                }
                            }
                            if (isGrid) items(shown, { it.file.path }, contentType = { "tile" }) { item ->
                                FileTile(item, doer, Library.isPinned(item.file), isPicking, item.file.path in picked, Modifier.animateItem()) { close -> FileMenu(item, doer, close) { renaming = it } }
                            } else items(shown, { it.file.path }, contentType = { "file" }) { item ->
                                FileRow(item, doer, slides, Library.isPinned(item.file), isPicking, item.file.path in picked, Modifier.animateItem()) { close -> FileMenu(item, doer, close) { renaming = it } }
                            }
                            if (shown.isEmpty()) item("none", whole) { Text("Nothing matches “$words”", Modifier.fillMaxWidth().padding(top = 60.dp), style = Type.body, color = Theme.second, textAlign = TextAlign.Center) }
                            val showsDoors = isTop && words.isEmpty() && !isPicking
                            if (showsDoors && trashed > 0) item("trash", whole, "place") { TrashDoor(trashed, Modifier.animateItem()) }
                            if (showsDoors) item("private", whole, "place") { PrivateDoor(Modifier.animateItem()) }
                            if (showsDoors) items(Everywhere.places, { "place " + it.folder.path }, { GridItemSpan(maxLineSpan) }, { "place" }) { PlaceRow(it, Modifier.animateItem()) }
                        }
                    }
                }
            }
        }
        if (isOver) Box(Modifier.fillMaxSize().padding(6.dp).border(2.dp, Color.White.copy(0.7f), RoundedCornerShape(30.dp)))
        CompositionLocalProvider(LocalGlass provides source) {
            AnimatedVisibility(isPicking, Modifier.align(Alignment.BottomCenter), enter = slideInVertically(Motion.snappy()) { it } + fadeIn(), exit = slideOutVertically(Motion.snappy()) { it } + fadeOut()) {
                PickedBar(chosen.isNotEmpty(), { Library.converting = chosen; endPicking() }, { Library.moving = chosen; endPicking() }, { Share.files(chosen) }) { deleting = chosen }
            }
        }
    }

    renaming?.let { file ->
        var name by remember(file) { mutableStateOf(file.name) }
        val done = { Library.rename(file, name) }
        Alert("Rename", null, { renaming = null }, { NameField(file.name, { name = it }) { renaming = null; done() } }, listOf(AlertButton("Rename", strong = true, enabled = name.isNotBlank()) { done() }, AlertButton("Cancel")))
    }
    if (deleting.isNotEmpty()) Alert(if (deleting.size == 1) "Delete “${deleting[0].name}”?" else "Delete ${deleting.size} items?", Library.fate(deleting), { deleting = emptyList() },
        buttons = deleting.let { files -> listOf(AlertButton("Delete", strong = true, danger = true) { Library.delete(files); endPicking() }, AlertButton("Cancel")) })
    if (isAsking) Alert("Browse the whole phone", "Android shows this app only its own files. To open, convert and unpack everything else on this phone, memory cards and USB sticks right here, turn on “All files access” on the next page.\n\nNothing leaves your phone.", { isAsking = false },
        buttons = listOf(AlertButton("Open the settings", strong = true) { Everywhere.ask() }, AlertButton("Not now")))
    if (Library.linking == null) DownloaderAlerts()
}

/** Words on glass, for a header. */
@Composable internal fun GlassWord(text: String, isStrong: Boolean = false, onTap: () -> Unit) = Box(Modifier.height(42.dp).glass(21.dp).tap(onTap = onTap).semantics { contentDescription = text }.padding(horizontal = 15.dp).widthIn(max = 150.dp), Alignment.Center) {
    Text(text, style = Type.subheadline.copy(fontWeight = if (isStrong) FontWeight.Bold else FontWeight.Medium), maxLines = 1, autoSize = fitting(Type.subheadline))
}

@Composable private fun AddMenu(isPrivate: Boolean) = Box {
    var open by remember { mutableStateOf(false) }
    GlassIcon(Icons.Rounded.Add, "Add files") { open = true }
    GlassMenu(open, { open = false }) {
        MenuItem("From Files", Icons.Rounded.Folder) { open = false; addFiles() }
        MenuItem("From Photos", Icons.Rounded.Photo) { open = false; addPhotos() }
        if (!isPrivate) MenuItem("From a link", Icons.Rounded.Link) { open = false; Library.linking = "" }
        if (Scan.isPossible) MenuItem("Scan paper", Icons.Rounded.DocumentScanner) { open = false; expecting(); Scan.start() }
    }
}
private fun addFiles() = expecting().also { Pick.files { Library.add(it) } }
private fun addPhotos() = expecting().also { Pick.photos { Library.add(it) } }
/** The window for choosing files is another app's: Private closes, but its place stays. */
internal fun expecting() { Vault.isExpectingFiles = Library.path.lastOrNull()?.let(Vault::holds) == true }

@Composable private fun ColumnScope.FileMenu(item: FileItem, doer: FileDoer, close: () -> Unit, rename: (File) -> Unit) {
    val file = item.file
    MenuItem(if (item.kind == FileKind.FOLDER) "Compress…" else "Convert…", Icons.Rounded.Autorenew) { close(); doer.convert(item) }
    if (item.kind == FileKind.AUDIO && !Vault.holds(file)) {
        MenuItem("Play in the background", Icons.Rounded.PlayArrow) { close(); Player.play(listOf(Tune.file(file))) }
        MenuItem("Add to queue", Icons.AutoMirrored.Rounded.QueueMusic) { close(); Put.last(listOf(Tune.file(file))) }
    }
    FileTools(file, item.kind, close)
    if (item.kind != FileKind.FOLDER) MenuItem("Extract contents", Icons.Rounded.Unarchive) { close(); doer.extract(item) }
    MenuItem("Share", Icons.Rounded.Share) { close(); Share.files(listOf(file)) }
    if (item.kind != FileKind.FOLDER) MenuItem("Open with another app", Icons.AutoMirrored.Rounded.OpenInNew) { close(); Share.open(file) }
    MenuItem("Rename", Icons.Rounded.Edit) { close(); rename(file) }
    MenuItem("Move…", Icons.Rounded.FolderOpen) { close(); Library.moving = listOf(file) }
    FileKeeping(file, close)
    MenuLine()
    MenuItem("Delete", Icons.Rounded.Delete, danger = true) { close(); doer.delete(item) }
}

/** Ways to places that aren't folders of the user's own. */
@Composable private fun Door(name: String, detail: String?, icon: ImageVector, place: File, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth().tap(scale = 0.985f) { Library.path = Library.path + place }.semantics { contentDescription = name; detail?.let { stateDescription = it } }.pane(18.dp).heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    Box(Modifier.size(48.dp, 40.dp), Alignment.Center) { SilverIcon(icon, 24.dp) }
    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
        Text(name, style = Type.body)
        detail?.let { Text(it, style = Type.footnote, color = Theme.second) }
    }
    Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), Theme.third)
}
@Composable private fun PlaceRow(place: Everywhere.Place, modifier: Modifier = Modifier) = Door(place.name, null, if (place.isCard) Icons.Rounded.SdCard else Icons.Rounded.PhoneAndroid, place.folder, modifier)
@Composable private fun PrivateDoor(modifier: Modifier = Modifier) = Door("Private", "Only you can open it", Icons.Rounded.Lock, Vault.home, modifier.testTag("private"))
@Composable private fun TrashDoor(count: Int, modifier: Modifier = Modifier) { if (count > 0) Door("Recently deleted", countText(count), Icons.Rounded.Delete, Trash.shared.home, modifier.testTag("recently-deleted")) }

/** What can be done with all chosen ones. It takes the place of the app's own bars. */
@Composable private fun PickedBar(isOn: Boolean, convert: () -> Unit, move: () -> Unit, share: () -> Unit, delete: () -> Unit) = Row(Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp).widthIn(max = 560.dp).fillMaxWidth().glass(29.dp, smoked = true).padding(4.dp)) {
    @Composable fun RowScope.Action(icon: ImageVector, name: String, color: Color = Color.White, onTap: () -> Unit) = Column(Modifier.weight(1f).tap(isOn, 0.92f, onTap = onTap).semantics { contentDescription = name }.heightIn(min = 54.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(22.dp), color)
        Text(name, style = Type.caption.copy(fontWeight = FontWeight.Medium), color = color, maxLines = 1, autoSize = fitting(Type.caption))
    }
    Action(Icons.Rounded.Autorenew, "Convert", onTap = convert)
    Action(Icons.Rounded.FolderOpen, "Move", onTap = move)
    Action(Icons.Rounded.Share, "Share", onTap = share)
    Action(Icons.Rounded.Delete, "Delete", Color(0xFFFF6B6B), delete)
}

/** Lying down, the buttons go next to the words. On a small screen it may still not fit: then it scrolls. */
@Composable private fun Empty(folder: File, trashed: Int, room: PaddingValues) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val isTop = folder == Paths.documents
    val isPrivate = Vault.holds(folder)
    val inner = room.with(32.dp, top = 8.dp)
    val lies = maxHeight < 520.dp && maxWidth > 600.dp
    @Composable fun Words(icon: Int) {
        Box(Modifier.padding(bottom = 10.dp).size(icon.dp).pane((icon * 0.285f).dp), Alignment.Center) { SilverIcon(if (isTop) Icons.Rounded.FolderZip else if (isPrivate) Icons.Rounded.Lock else Icons.Rounded.FolderOpen, (icon * 0.45f).dp) }
        Text(if (isTop) "Download, open, unzip or convert anything" else if (folder == Vault.home) "Nothing private yet" else "This folder is empty", Modifier.widthIn(max = 420.dp), style = Type.title2, textAlign = TextAlign.Center)
        Text(if (isPrivate) "Hold a file and choose “Move to Private”, or add something here. No other app can see it." else "Add something from Files or Photos, or paste a link to a video, picture, file or profile.", Modifier.widthIn(max = 420.dp), style = Type.subheadline, color = Theme.second, textAlign = TextAlign.Center)
    }
    @Composable fun Buttons() = Column(Modifier.widthIn(max = 300.dp), Arrangement.spacedBy(12.dp)) {
        SilverButton("Choose files", Modifier.fillMaxWidth(), onTap = ::addFiles)
        GlassButton("Choose photos", Modifier.fillMaxWidth(), onTap = ::addPhotos)
        if (!isPrivate) GlassButton("Download from a link", Modifier.fillMaxWidth().testTag("empty-link")) { Library.linking = "" }
    }
    Column(Modifier.verticalScroll(rememberScrollState()).heightIn(min = maxHeight).fillMaxWidth().padding(inner), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        if (lies) Row(horizontalArrangement = Arrangement.spacedBy(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f, false), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) { Words(68) }
            Buttons()
        } else { Words(112); Box(Modifier.padding(top = 16.dp)) { Buttons() } }
        if (isTop) Column(Modifier.padding(top = 10.dp).widthIn(max = 420.dp), Arrangement.spacedBy(8.dp)) { TrashDoor(trashed); PrivateDoor(); for (place in Everywhere.places) PlaceRow(place) }
    }
}

/** Files from other apps can be dropped anywhere on the screen, and so can links. */
@Composable private fun Modifier.receives(folder: File, over: (Boolean) -> Unit): Modifier {
    val activity = LocalActivity.current
    val target = remember(folder, activity) {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) = over(true)
            override fun onExited(event: DragAndDropEvent) = over(false)
            override fun onEnded(event: DragAndDropEvent) = over(false)
            override fun onDrop(event: DragAndDropEvent): Boolean {
                over(false)
                event.carried?.let { files -> if (files.any { it.parentFile != folder }) Library.move(files, folder); return true }
                val drop = event.toAndroidDragEvent()
                // Lasts as long as this window, which is long enough to copy them.
                activity?.requestDragAndDropPermissions(drop)
                val clip = drop.clipData ?: return false
                val uris = (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
                val files = uris.filter { it.scheme == "content" || it.scheme == "file" }
                val link = uris.map(Uri::toString).firstOrNull { it.startsWith("http") } ?: (0 until clip.itemCount).firstNotNullOfOrNull { n -> clip.getItemAt(n).text?.let { Regex("https?://\\S+").find(it)?.value } }
                if (files.isNotEmpty()) Library.add(files) else if (link != null) Library.linking = link else return false
                Feel.success()
                return true
            }
        }
    }
    return dragAndDropTarget({ true }, target)
}

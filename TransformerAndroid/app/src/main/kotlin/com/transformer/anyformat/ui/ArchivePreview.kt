package com.transformer.anyformat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Archive
import com.transformer.anyformat.core.FileKind
import com.transformer.anyformat.core.NeedsPassword
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.WrongPassword
import com.transformer.anyformat.core.told
import java.io.File
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The files in an archive as folders, although many archives only know a flat list of names. */
class ArchiveTree(entries: List<Archive.Entry>) {
    /** [path] is tidy, [raw] is how the archive itself writes it (null for a folder that's only mentioned in the names of its files). */
    class Node(val path: String, var raw: String?, val isFolder: Boolean, var size: Long, var isLocked: Boolean) {
        val name: String get() = path.substringAfterLast('/')
        val parent: String get() = path.substringBeforeLast('/', "")
        /** Files in it, at any depth. */
        var count = 0
    }
    private val nodes = LinkedHashMap<String, Node>()
    private val below = HashMap<String, ArrayList<Node>>()

    init {
        fun put(path: String, make: () -> Node): Node = nodes[path] ?: make().also { nodes[path] = it; below.getOrPut(it.parent) { ArrayList() } += it }
        fun folder(path: String): Node = put(path) { path.substringBeforeLast('/', "").takeIf { it.isNotEmpty() }?.let(::folder); Node(path, null, true, 0, false) }
        for (entry in entries) {
            val path = entry.path.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }.joinToString("/")
            if (path.isEmpty()) continue
            if (entry.isFolder) { folder(path).raw = entry.path; continue }
            val parent = path.substringBeforeLast('/', "")
            if (parent.isNotEmpty()) folder(parent)
            if (path in nodes) continue
            put(path) { Node(path, entry.path, false, entry.size, entry.isEncrypted) }
            var above = parent
            while (above.isNotEmpty()) { nodes[above]!!.apply { count++; size += max(0, entry.size); isLocked = isLocked || entry.isEncrypted }; above = above.substringBeforeLast('/', "") }
        }
        for ((path, list) in below) { val (folders, files) = list.partition { it.isFolder }; below[path] = ArrayList(Folders.byName(folders) { it.name } + Folders.byName(files) { it.name }) }
    }
    val files: List<Node> = nodes.values.filter { !it.isFolder }
    fun list(folder: String): List<Node> = below[folder].orEmpty()
    /** Most archives hold one folder with everything in it: nobody wants to tap on that first. */
    val start: String = run { var at = ""; while (true) { at = list(at).singleOrNull()?.takeIf { it.isFolder && list(it.path).isNotEmpty() }?.path ?: break }; at }
    fun find(words: String): List<Node> = nodes.values.filter { it.path.contains(words, true) }
    /** What to ask the archive for to get a folder with everything in it. */
    fun raws(node: Node): Set<String> = if (!node.isFolder) setOfNotNull(node.raw) else nodes.values.filter { it === node || it.path.startsWith(node.path + "/") }.mapNotNullTo(LinkedHashSet()) { it.raw }
}

/** An archive that's being looked through. */
@Stable class ArchiveState(val file: File, entries: List<Archive.Entry>, password: String?, /** In another archive: files can be looked at, but saving starts from the outer one. */ val isNested: Boolean) {
    val tree = ArchiveTree(entries)
    var password by mutableStateOf(password)
    /** The one that's being taken out to look at. */
    var opening by mutableStateOf<String?>(null)
    var asking by mutableStateOf<ArchiveTree.Node?>(null)
    var wasWrong by mutableStateOf(false)
    var peeked by mutableStateOf<Peeked?>(null)
    class Peeked(val file: File, val node: ArchiveTree.Node, val folder: File)

    /** Opens one file without unpacking the rest. */
    suspend fun look(node: ArchiveTree.Node) {
        val raw = node.raw ?: return
        if (opening != null) return
        if (node.isLocked && password == null) { wasWrong = false; asking = node; return }
        opening = node.path
        var folder: File? = null
        try {
            val file = withContext(Dispatchers.IO) {
                val home = Paths.fresh().also { folder = it }
                Archive.extract(file, home, password, setOf(raw))
                home.walk().firstOrNull { it.isFile }
            } ?: return Library.fail("“${node.name}” couldn't be taken out of this archive.")
            peeked = Peeked(file, node, folder!!)
            folder = null
        } catch (e: CancellationException) { throw e
        } catch (_: NeedsPassword) { wasWrong = false; asking = node
        } catch (_: WrongPassword) { password = null; wasWrong = true; asking = node
        } catch (e: Throwable) { Library.fail(e.told)
        } finally { opening = null; folder?.let { App.scope.launch(Dispatchers.IO) { it.deleteRecursively() } } }
    }
    fun extract(node: ArchiveTree.Node?) = Library.extract(file, node?.let(tree::raws), password)
}

private sealed interface Inside { data class Level(val path: String) : Inside; class Look(val peeked: ArchiveState.Peeked) : Inside }

/** Folders in an archive are walked through like any others. [end] are the buttons in the header. */
@Composable fun ArchivePreview(state: ArchiveState, title: String, about: String?, word: String, leave: () -> Unit, end: @Composable RowScope.() -> Unit) {
    var levels by rememberSaveable(state) { mutableStateOf(listOf<String>()) }
    val scope = rememberCoroutineScope()
    var work by remember { mutableStateOf<Job?>(null) }
    val pop = { if (state.peeked != null) state.peeked = null else levels = levels.dropLast(1) }
    val look: (ArchiveTree.Node) -> Unit = { node -> work = scope.launch { state.look(node) } }
    Stack(levels.map { Inside.Level(it) } + listOfNotNull(state.peeked?.let { Inside.Look(it) }), pop = pop,
        root = { Level(state, state.tree.start, title, about, word, leave, end, look, { work?.cancel() }) { levels = levels + it } }) { place ->
        when (place) {
            is Inside.Level -> Level(state, place.path, place.path.substringAfterLast('/'), "in ${state.file.name}", "Back", pop, end, look, { work?.cancel() }) { levels = levels + it }
            is Inside.Look -> {
                val peeked = place.peeked
                DisposableEffect(peeked) { onDispose { App.scope.launch(Dispatchers.IO) { peeked.folder.deleteRecursively() } } }
                Preview(peeked.file, Peek(state.file.name, if (state.isNested) null else { -> pop(); state.extract(peeked.node) }), pop)
            }
        }
    }
    state.asking?.let { node ->
        var password by remember(node) { mutableStateOf("") }
        val open = { state.asking = null; state.password = password; look(node) }
        Alert("Password needed", (if (state.wasWrong) "That password didn't work. " else "") + "“${node.name}” is locked.", { state.asking = null }, {
            PasswordField(password, { password = it }) { if (password.isNotEmpty()) open() }
        }, listOf(AlertButton("Open", strong = true, enabled = password.isNotEmpty()) { open() }, AlertButton("Cancel")))
    }
}
@Composable fun PasswordField(password: String, change: (String) -> Unit, modifier: Modifier = Modifier, done: () -> Unit) =
    Field(password, change, "Password", modifier, keyboard = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go), actions = KeyboardActions(onGo = { done() }), secret = true)

@Composable private fun Level(state: ArchiveState, folder: String, title: String, about: String?, word: String, leave: () -> Unit, end: @Composable RowScope.() -> Unit, look: (ArchiveTree.Node) -> Unit, stop: () -> Unit, enter: (String) -> Unit) {
    val tree = state.tree
    var words by rememberSaveable { mutableStateOf("") }
    val all = remember(tree, folder) { tree.list(folder) }
    val shown by produceState(all, tree, folder, words) { value = if (words.isBlank()) all else withContext(Dispatchers.Default) { tree.find(words.trim()) } }
    val isStart = folder == tree.start
    Frame(title, leave, word = word, about = about, end = end) { room ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = room.with(16.dp, top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            item("search", "search") {
                Field(words, { words = it }, "Search in archive", Modifier.widthIn(max = 700.dp), Icons.Rounded.Search, KeyboardOptions(KeyboardCapitalization.None, false, imeAction = ImeAction.Search)) {
                    if (words.isNotEmpty()) IconTap(Icons.Rounded.Close, "Clear", Modifier.height(24.dp), size = 20.dp, room = 34.dp, tint = Theme.second) { words = "" }
                }
            }
            if (words.isBlank()) item("head", "head") {
                Row(Modifier.widthIn(max = 700.dp).fillMaxWidth().padding(vertical = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    val bytes = remember(tree, folder) { if (isStart) tree.files.sumOf { max(0, it.size) } else all.sumOf { max(0, it.size) } }
                    Text((if (isStart) countText(tree.files.size) else countText(all.size)) + if (bytes > 0) " · ${sizeText(bytes)}" else "", Modifier.weight(1f).padding(start = 4.dp), style = Type.footnote, color = Theme.second)
                    if (!state.isNested && all.isNotEmpty()) {
                        if (isStart) SilverButton("Extract", Modifier.semantics { contentDescription = "Extract" }, icon = Icons.Rounded.FolderZip) { state.extract(null) }
                        else tree.list(folder.substringBeforeLast('/', "")).firstOrNull { it.path == folder }?.let { node -> GlassButton("Extract this folder") { state.extract(node) } }
                    }
                }
            }
            items(shown, { it.path }, { if (it.isFolder) "folder" else "file" }) { node -> Entry(state, node, words.isNotBlank(), Modifier.widthIn(max = 700.dp).animateItem(fadeInSpec = null), stop) { if (node.isFolder) enter(node.path) else look(node) } }
            if (shown.isEmpty()) item("none", "note") { Text(if (words.isBlank()) "This archive is empty" else "Nothing matches “${words.trim()}”", Modifier.padding(top = 60.dp), style = Type.body, color = Theme.second, textAlign = TextAlign.Center) }
        }
    }
}

@Composable private fun Entry(state: ArchiveState, node: ArchiveTree.Node, isFound: Boolean, modifier: Modifier, stop: () -> Unit, onTap: () -> Unit) = Row(modifier.fillMaxWidth().pane(18.dp), verticalAlignment = Alignment.CenterVertically) {
    val detail = listOfNotNull(if (node.isFolder) countText(node.count) else null, sizeText(node.size).takeIf { node.size > 0 || node.size == 0L && !node.isFolder }).joinToString(" · ")
    Row(Modifier.weight(1f).testTag(node.path).tap(scale = 0.985f, onTap = onTap).semantics { contentDescription = node.path; stateDescription = if (node.isLocked) "Locked, $detail" else detail }.heightIn(min = 60.dp).padding(start = 14.dp, top = 9.dp, bottom = 9.dp, end = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        SilverIcon(Thumbs.symbol(if (node.isFolder) FileKind.FOLDER else FileKind.byName(node.name)), 24.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(node.name, style = Type.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (isFound && node.parent.isNotEmpty()) Text(node.parent, style = Type.caption, color = Theme.second, maxLines = 1, overflow = TextOverflow.StartEllipsis)
            if (detail.isNotEmpty()) Text(detail, style = Type.footnote, color = Theme.second, maxLines = 1)
        }
        if (node.isLocked) Icon(Icons.Rounded.Lock, null, Modifier.size(15.dp), Theme.second)
    }
    if (state.opening == node.path) Box(Modifier.size(48.dp).tap(label = "Stop", onTap = stop).semantics { contentDescription = "Stop" }, Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp), Color.White, 2.dp) }
    else if (!state.isNested) IconTap(Icons.Rounded.DownloadForOffline, "Extract ${node.path}", size = 24.dp, room = 48.dp, tint = Theme.second) { state.extract(node) }
    else Spacer(Modifier.size(10.dp))
}

/** For archives and documents that can't be read without a password. */
@Composable fun LockedView(text: String, wasWrong: Boolean, modifier: Modifier = Modifier, open: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    LaunchedEffect(wasWrong) { if (wasWrong) password = "" }
    val go = { if (password.isNotEmpty()) open(password) }
    Notice(Icons.Rounded.Lock, if (wasWrong) "That password didn't work." else text, modifier, "Password needed") {
        PasswordField(password, { password = it }, done = go)
        SilverButton("Open", Modifier.fillMaxWidth(), enabled = password.isNotEmpty(), onTap = go)
    }
}

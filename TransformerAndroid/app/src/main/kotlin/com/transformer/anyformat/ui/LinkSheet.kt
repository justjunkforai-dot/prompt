package com.transformer.anyformat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CropLandscape
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NoAccounts
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.told
import com.transformer.anyformat.music.Tune
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private sealed interface LinkStage {
    data object Asking : LinkStage
    data object Looking : LinkStage
    class Found(val found: Downloader.Found) : LinkStage
    class Trouble(val text: String, val browser: Boolean) : LinkStage
}

@Stable private class LinkState(address: String, private val scope: CoroutineScope) {
    var address by mutableStateOf(address)
    var stage by mutableStateOf<LinkStage>(LinkStage.Asking)
    var status by mutableStateOf("")
    var browsing by mutableStateOf<String?>(null)
    /** The part of a profile that's being looked at. */
    var part by mutableStateOf<Downloader.Choice?>(null)
    private var search: Job? = null

    fun look(media: List<String> = emptyList(), title: String? = null) {
        val link = address.trim()
        if (link.isEmpty()) return
        part = null
        status = ""
        stage = LinkStage.Looking
        search?.cancel()
        // What it finds changes lists on the screen: only where the screen is drawn.
        search = scope.launch(Dispatchers.Main.immediate) {
            Downloader.progress.set(0) { _, text -> status = text }
            try {
                val found = Downloader.look(link, media, title)
                address = found.url
                stage = LinkStage.Found(found)
            } catch (e: CancellationException) { throw e
            } catch (e: Throwable) { stage = LinkStage.Trouble(e.told, (e as? Downloader.Problem)?.browser == true) }
        }
    }
    fun stop() { search?.cancel(); stage = LinkStage.Asking }
    fun browse(text: String) { val link = text.trim(); browsing = if (link.isEmpty()) SEARCH_PAGE else if ("://" in link) link else "https://$link" }
}
private const val SEARCH_PAGE = "https://duckduckgo.com"

/** Paste a link, see what's there, pick what to download. */
@Composable fun LinkSheet(address: String, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val state = remember(address) { LinkState(address, scope) }
    LaunchedEffect(state) { DownloaderCare.look(); if (address.isNotBlank()) state.look() }
    DisposableEffect(state) { onDispose { Downloader.progress.set(0, null) } }
    BackHandler(state.part != null) { state.part = null }

    AnimatedContent(state.part, Modifier.fillMaxSize(), {
        val way = if (targetState != null) 1 else -1
        (slideInHorizontally(Motion.snappy()) { it / 3 * way } + fadeIn()) togetherWith (slideOutHorizontally(Motion.snappy()) { -it / 3 * way } + fadeOut())
    }, label = "link") { part ->
        val found = (state.stage as? LinkStage.Found)?.found
        if (part != null && found != null) PartView(found, part, { state.part = null }, close) else Asking(state, close)
    }

    state.browsing?.let { start ->
        Dialog({ state.browsing = null }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { Fingers {
            BrowserScreen(start, { state.browsing = null }) { url, media, title -> state.browsing = null; state.address = url; state.look(media, title) }
        } }
    }
    DownloaderAlerts()
}

private val whole: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

/** Everything in a sheet about a link is one grid, so that hundreds of pictures don't have to exist at once. */
@Composable private fun ColumnScope.LinkGrid(content: LazyGridScope.() -> Unit) = BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().imePadding()) {
    val side = maxOf(20.dp, (maxWidth - 700.dp) / 2)
    LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = side, end = side, top = 8.dp, bottom = 40.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable private fun Asking(state: LinkState, close: () -> Unit) = Column(Modifier.fillMaxSize()) {
    val focus = remember { FocusRequester() }
    val keys = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { if (state.address.isEmpty()) runCatching { focus.requestFocus() } }
    val picked = remember(state.stage) { Picked((state.stage as? LinkStage.Found)?.found) }
    SheetHead("Download", close) {
        IconTap(Icons.Rounded.Language, "Open the browser") { keys?.hide(); state.browse(state.address) }
        Box {
            var isOpen by remember { mutableStateOf(false) }
            IconTap(Icons.Rounded.MoreHoriz, "More") { isOpen = true }
            GlassMenu(isOpen, { isOpen = false }) {
                MenuItem("Update the downloader", Icons.Rounded.SystemUpdateAlt) { isOpen = false; DownloaderCare.update() }
                if (DownloaderCare.hasUpdates) MenuItem("Undo updates", Icons.AutoMirrored.Rounded.Undo) { isOpen = false; DownloaderCare.undo() }
                MenuItem("About the downloader", Icons.Rounded.Info) { isOpen = false; DownloaderCare.tell() }
                MenuLine()
                MenuItem("Sign out of all sites", Icons.Rounded.NoAccounts, danger = true) { isOpen = false; DownloaderCare.signOut() }
            }
        }
    }
    LinkGrid {
        item("field", whole) {
            Column(Modifier.padding(bottom = 14.dp), Arrangement.spacedBy(12.dp)) {
                Field(state.address, { state.address = it }, "Paste a link", Modifier.focusRequester(focus).testTag("link"), Icons.Rounded.Link,
                    KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Uri, ImeAction.Go), KeyboardActions(onGo = { keys?.hide(); state.look() })) {
                    if (state.address.isNotEmpty()) IconTap(Icons.Rounded.Close, "Clear", Modifier.height(24.dp), size = 20.dp, room = 34.dp, tint = Theme.second) { state.address = ""; state.stop(); runCatching { focus.requestFocus() } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    GlassButton("Paste", Modifier.weight(1f)) { Doors.clipboard().takeIf { it.isNotEmpty() }?.let { keys?.hide(); state.address = it; state.look() } }
                    SilverButton("Find", Modifier.weight(1f), enabled = state.address.isNotBlank()) { keys?.hide(); state.look() }
                }
            }
        }
        when (val stage = state.stage) {
            LinkStage.Asking -> item("help", whole) { Help() }
            LinkStage.Looking -> item("wait", whole) {
                Column(Modifier.fillMaxWidth().padding(vertical = 30.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
                    CircularProgressIndicator(Modifier.size(30.dp), Color.White, 2.5.dp)
                    Text(state.status.ifEmpty { "Starting…" }, style = Type.subheadline, color = Theme.second, textAlign = TextAlign.Center)
                    SmallButton("Stop", Icons.Rounded.Close, onTap = state::stop)
                }
            }
            is LinkStage.Found -> found(stage.found, picked, state::browse, { state.part = it }, close)
            is LinkStage.Trouble -> item("trouble", whole) {
                Column(Modifier.fillMaxWidth().pane(22.dp).padding(20.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
                    SilverIcon(Icons.Rounded.WarningAmber, 32.dp)
                    Text(stage.text, style = Type.subheadline, textAlign = TextAlign.Center)
                    if (stage.browser) SilverButton("Open in the browser", Modifier.fillMaxWidth(), Icons.Rounded.Language) { state.browse(state.address) }
                    GlassButton("Try again", Modifier.fillMaxWidth()) { state.look() }
                }
            }
        }
    }
}

@Composable private fun Help() = Column(Modifier.fillMaxWidth().pane(22.dp).padding(18.dp), Arrangement.spacedBy(16.dp)) {
    @Composable fun Line(icon: ImageVector, title: String, about: String) = Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(14.dp)) {
        SilverIcon(icon, 24.dp, Modifier.padding(top = 1.dp))
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(title, style = Type.subheadline.copy(fontWeight = FontWeight.SemiBold))
            Text(about, style = Type.footnote, color = Theme.second)
        }
    }
    Line(Icons.Outlined.PlayCircle, "Videos and music", "YouTube, TikTok, X, Vimeo, SoundCloud and over a thousand more sites")
    Line(Icons.Rounded.AccountCircle, "Profiles", "Instagram, TikTok, X and others: the profile picture, or every post")
    Line(Icons.Rounded.PermMedia, "Pictures and albums", "All of them at once, in full size")
    Line(Icons.Outlined.InsertDriveFile, "Any file", "PDFs, zips, apps… anything with a link")
    Line(Icons.Rounded.Language, "Anything you can open", "Use the browser here to sign in, then tap Download")
}

/** Which of many things are wanted. Of a short list, all of them at first. */
@Stable private class Picked(found: Downloader.Found?) {
    var ids by mutableStateOf(if (found?.mode == "many" && found.everything == null) found.choices.mapTo(HashSet()) { it.id } else emptySet<String>())
}

/** What a link led to. */
private fun LazyGridScope.found(found: Downloader.Found, picked: Picked, open: (String) -> Unit, show: (Downloader.Choice) -> Unit, done: () -> Unit) {
    fun start(ids: List<String>, name: String) { Library.download(found, ids, name); Feel.tap(); done() }
    item("head", whole) { FoundHead(found) }
    found.warning?.let { item("warning", whole) { Text(it, Modifier.padding(bottom = 6.dp), style = Type.footnote, color = Theme.second) } }
    when (found.mode) {
        // One video: pick how good.
        "one" -> items(found.choices, { it.id }, { GridItemSpan(maxLineSpan) }, { "quality" }) { choice -> Quality(choice, found.choices.size > 1) { start(listOf(choice.id), found.title) } }
        // Somebody's profile: pick a part.
        "profile" -> {
            if (found.signIn == true) item("sign in", whole) {
                Column(Modifier.padding(bottom = 6.dp).fillMaxWidth().pane(20.dp).padding(16.dp), Arrangement.spacedBy(12.dp)) {
                    Text("${found.site} shows most things only to people who are signed in. Sign in once in the browser here; it stays on this phone.", style = Type.footnote, color = Theme.second)
                    SilverButton("Sign in", Modifier.fillMaxWidth(), Icons.Rounded.AccountCircle) { open("https://www.${found.site}/") }
                }
            }
            items(found.choices, { it.id }, { GridItemSpan(maxLineSpan) }, { "part" }) { part ->
                PartRow(part) { if (part.single == true) start(listOf(part.id), "${found.who ?: found.title} ${part.label.lowercase()}") else show(part) }
            }
        }
        // Many things: pick any.
        else -> {
            val every = found.choices.mapTo(HashSet()) { it.id }
            item("start", whole) {
                val count = picked.ids.size
                SilverButton(if (count == 0) "Pick something below" else "Download $count", Modifier.fillMaxWidth().padding(bottom = 4.dp), enabled = count > 0) { start(found.choices.map { it.id }.filter { it in picked.ids }, found.title) }
            }
            found.everything?.let { id -> item("everything", whole) { GlassButton("More than ${found.choices.size}: download everything…", Modifier.fillMaxWidth()) { show(Downloader.Choice(id, found.title, "profile")) } } }
            item("count", whole) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("${found.choices.size} found", style = Type.footnote, color = Theme.second)
                    SmallButton(if (picked.ids.size == every.size) "Select none" else "Select all", null) { picked.ids = if (picked.ids.size == every.size) emptySet() else every }
                }
            }
            items(found.choices, { it.id }, contentType = { "tile" }) { choice -> Tile(choice, choice.id in picked.ids) { Feel.tick(); picked.ids = if (choice.id in picked.ids) picked.ids - choice.id else picked.ids + choice.id } }
        }
    }
}

@Composable private fun FoundHead(found: Downloader.Found) = Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    found.thumbnail?.let { RemotePicture(it, Modifier.size(108.dp, 72.dp).clip(RoundedCornerShape(14.dp))) }
    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
        Text(found.title, style = Type.headline, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(listOf(found.site, found.detail ?: "").filter { it.isNotEmpty() }.joinToString(" · "), style = Type.footnote, color = Theme.second, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable private fun Quality(choice: Downloader.Choice, hasOthers: Boolean, onTap: () -> Unit) = Row(Modifier.fillMaxWidth().tap(scale = 0.98f, onTap = onTap).testTag("choice-" + choice.id).semantics(mergeDescendants = true) {}.pane(18.dp).heightIn(min = 62.dp).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    SilverIcon(symbol(choice.kind), 24.dp)
    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
        Text(choice.label, style = Type.body.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
        choice.detail?.takeIf { it.isNotEmpty() }?.let { Text(it, style = Type.footnote, color = Theme.second) }
        if (choice.recommended == true && hasOthers) Text("Best for this phone", Modifier.padding(top = 1.dp).background(Theme.silver, CircleShape).padding(horizontal = 9.dp, vertical = 3.dp), style = Type.caption.copy(fontWeight = FontWeight.SemiBold), color = Color.Black, maxLines = 1, autoSize = fitting(Type.caption))
    }
    choice.size?.takeIf { it > 0 }?.let { Text(sizeText(it.toLong()), style = Type.footnote, color = Theme.second, maxLines = 1) }
    Icon(Icons.Rounded.Download, null, Modifier.size(22.dp), Theme.second)
}

@Composable private fun PartRow(part: Downloader.Choice, onTap: () -> Unit) = Row(Modifier.fillMaxWidth().tap(scale = 0.98f, onTap = onTap).testTag("choice-" + part.id).semantics(mergeDescendants = true) {}.pane(18.dp).heightIn(min = 58.dp).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    SilverIcon(parts[part.id] ?: Icons.Rounded.GridView, 24.dp)
    Text(part.label, Modifier.weight(1f), style = Type.body.copy(fontWeight = FontWeight.Medium))
    Icon(if (part.single == true) Icons.Rounded.Download else Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(22.dp), Theme.second)
}
private val parts = mapOf("avatar" to Icons.Rounded.AccountCircle, "background" to Icons.Rounded.CropLandscape, "reels" to Icons.Rounded.VideoLibrary, "videos" to Icons.Rounded.VideoLibrary, "video" to Icons.Rounded.VideoLibrary, "shorts" to Icons.Rounded.VideoLibrary,
    "streams" to Icons.Rounded.Sensors, "stories" to Icons.Rounded.RadioButtonUnchecked, "highlights" to Icons.Rounded.StarOutline, "highlights-covers" to Icons.Rounded.StarOutline, "tagged" to Icons.Rounded.AccountCircle, "reposts" to Icons.Rounded.Repeat,
    "likes" to Icons.Rounded.FavoriteBorder, "media" to Icons.Rounded.PermMedia, "photos" to Icons.Rounded.PermMedia)
private fun symbol(kind: String) = when (kind) { "video" -> Icons.Rounded.Movie; "audio" -> Icons.Rounded.GraphicEq; "picture" -> Icons.Rounded.Image; else -> Icons.Outlined.InsertDriveFile }

@Composable private fun Tile(choice: Downloader.Choice, isPicked: Boolean, onTap: () -> Unit) = Box(Modifier.fillMaxWidth().aspectRatio(1f).tap(onTap = onTap).semantics { contentDescription = choice.label; selected = isPicked }.clip(RoundedCornerShape(16.dp)).background(Color.White.copy(0.05f))
    .border(if (isPicked) 1.6.dp else 0.7.dp, Color.White.copy(if (isPicked) 0.8f else 0.12f), RoundedCornerShape(16.dp))) {
    if (choice.thumbnail != null) {
        RemotePicture(choice.thumbnail, Modifier.fillMaxSize()) { Icon(symbol(choice.kind), null, Modifier.align(Alignment.Center).size(26.dp), Theme.third) }
        if (choice.kind == "video") Icon(Icons.Rounded.PlayArrow, null, Modifier.align(Alignment.BottomStart).padding(6.dp).background(Color.Black.copy(0.45f), CircleShape).padding(3.dp).size(18.dp), Color.White)
    } else Column(Modifier.align(Alignment.Center).padding(8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        SilverIcon(symbol(choice.kind), 26.dp)
        Text(choice.label, style = Type.caption, color = Theme.second, maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
    Icon(if (isPicked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, Modifier.align(Alignment.TopEnd).padding(6.dp).background(Color.Black.copy(0.35f), CircleShape).size(23.dp), if (isPicked) Color.White else Color.White.copy(0.7f))
}

/** A picture from the internet. Covers have a loader with a memory, so it's asked to get these, too. */
@Composable private fun RemotePicture(url: String, modifier: Modifier, before: @Composable () -> Unit = {}) = BoxWithConstraints(modifier.background(Color.White.copy(0.06f))) {
    val side = constraints.maxWidth
    val tune = remember(url) { Tune("song", "link", url, "", art = url) }
    val image by produceState<ImageBitmap?>(Covers.ready(tune, side), tune, side) { if (value == null) value = Covers.load(tune, side) }
    image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: before()
}

/** How much of a profile or album to download. */
@Composable private fun PartView(found: Downloader.Found, part: Downloader.Choice, back: () -> Unit, close: () -> Unit) = Column(Modifier.fillMaxSize()) {
    val scope = rememberCoroutineScope()
    var extent by remember { mutableStateOf(Downloader.Extent(count = 25)) }
    var list by remember { mutableStateOf<Downloader.Found?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var isListing by remember { mutableStateOf(false) }
    val picked = remember(list) { Picked(list) }
    val name = if (found.mode == "profile") "${found.who ?: found.title} ${part.label}" else found.title
    val big = LocalConfiguration.current.fontScale > 1.25f
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        IconTap(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onTap = back)
        Text(part.label, Modifier.weight(1f).semantics { heading() }, style = Type.title2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        IconTap(Icons.Rounded.Close, "Close", onTap = close)
    }
    LinkGrid {
        list?.let { found(it, picked, {}, {}, close); return@LinkGrid }
        item("extent", whole) {
            Column(Modifier.padding(bottom = 8.dp).fillMaxWidth().pane(22.dp).padding(vertical = 16.dp), Arrangement.spacedBy(12.dp)) {
                Text("How many?", Modifier.padding(horizontal = 16.dp), style = Type.headline)
                // Three words this long don't fit next to each other in large letters.
                Segments(if (big) listOf(25 to "25", 100 to "100", 0 to "All") else listOf(25 to "Newest 25", 100 to "Newest 100", 0 to "Everything"), extent.count, Modifier.padding(horizontal = 16.dp)) { Feel.tick(); extent = extent.copy(count = it) }
                Column {
                    SwitchRow("Skip what I already downloaded", null, extent.onlyNew, "only-new") { extent = extent.copy(onlyNew = it) }
                    SwitchRow("Save the captions as text", null, extent.captions, "captions") { extent = extent.copy(captions = it) }
                }
            }
        }
        item("start", whole) { SilverButton("Download", Modifier.fillMaxWidth().testTag("download-part")) { Library.download(found, listOf(part.id), name, extent); Feel.tap(); close() } }
        part.url?.let { url -> item("choose", whole) {
            if (isListing) Box(Modifier.fillMaxWidth().height(50.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(26.dp), Color.White, 2.5.dp) }
            else GlassButton("Let me choose…", Modifier.fillMaxWidth()) {
                isListing = true
                problem = null
                scope.launch { try { list = Downloader.look(url) } catch (e: CancellationException) { throw e } catch (e: Throwable) { problem = e.told } finally { isListing = false } }
            }
        } }
        problem?.let { item("problem", whole) { Text(it, Modifier.padding(top = 6.dp), style = Type.footnote, color = Theme.second) } }
        item("about", whole) {
            Text("Everything goes into the folder “$name”, one by one, so you can stop at any time and keep what's there.\n\nBig downloads take a while on purpose: sites like Instagram lock accounts that load too much too quickly. For whole profiles, a second account is safer than your main one.", Modifier.padding(top = 10.dp), style = Type.footnote, color = Theme.second)
        }
    }
}

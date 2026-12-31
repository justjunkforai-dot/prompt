package com.transformer.anyformat.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.Haul
import com.transformer.anyformat.music.Transfer
import com.transformer.anyformat.music.Tune

private fun browse(address: String) = start(Intent(Intent.ACTION_VIEW, Uri.parse(address)))
private fun start(intent: Intent) { runCatching { App.context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { Library.fail("There's no app on this phone for that.") } }

/** Bringing playlists over from other apps. */
@Composable internal fun TransferScreen() {
    var isPasting by rememberSaveable { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val choose = { Pick.files { files -> if (files.isNotEmpty()) Transfer.read(files) } }
    Page("Transfer", solid = { 0f }) { pad ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = pad.withSides()) {
            item("top") {
                Column(Modifier.comes(0).fillMaxWidth().padding(horizontal = 32.dp).padding(bottom = 24.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                    Streams(Transfer.step != null || Transfer.isFinding)
                    Text("Bring your music", Modifier.semantics { heading() }, style = Type.title, textAlign = TextAlign.Center)
                    Text("Playlists, likes and listening history, from other apps into Transformer.", style = Type.subheadline, color = Theme.second, textAlign = TextAlign.Center)
                }
            }
            Transfer.step?.let { step ->
                item("step") {
                    Row(Modifier.animateItem().wide().pane(18.dp).padding(start = 16.dp, end = 6.dp).heightIn(min = 56.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), Color.White, 2.dp)
                        Text(step, Modifier.weight(1f), style = Type.subheadline.copy(fontWeight = FontWeight.Medium))
                        Box(Modifier.tap(onTap = Transfer::stopReading).heightIn(min = 44.dp).padding(horizontal = 12.dp), Alignment.Center) { Text("Stop", style = Type.subheadline, color = Theme.second) }
                    }
                }
            }
            item("finding") { FindingCard(Modifier.wide()) }
            item("phone") {
                Box(Modifier.comes(1).wide().tap(scale = 0.985f) { Feel.tap(); Transfer.readPhone() }.testTag("transfer-apple").pane(18.dp)) { Source(Icons.Rounded.PhoneAndroid, "Music on this phone", "Songs and playlists of other players, in one tap") { Onward() } }
            }
            item("apple") {
                Ways(Icons.Rounded.MusicNote, "Apple Music", "By link, or your whole library with a file", "transfer-apple-music", open == "apple", Modifier.comes(2).wide(), { open = if (open == "apple") null else "apple" }) {
                    Way("Some playlists", "In Apple Music, open a playlist, tap ⋮ and Share, then copy the link. Paste as many links as you like. A playlist of your own has to be shown on your profile.") {
                        SmallButton("Paste links", Icons.Rounded.Link, Modifier.weight(1f)) { isPasting = true }
                    }
                    Way("Your whole library", "On a computer, open Music or iTunes and choose File, Library, Export Library. Send the file it makes to this phone and choose it here.") {
                        SmallButton("Choose the file", Icons.Rounded.FolderOpen, Modifier.weight(1f), choose)
                    }
                }
            }
            item("spotify") {
                Ways(Icons.Rounded.GraphicEq, "Spotify", "By link, or your whole account with a file", "transfer-spotify", open == "spotify", Modifier.comes(3).wide(), { open = if (open == "spotify") null else "spotify" }) {
                    Way("Some playlists", "In Spotify, open a playlist, tap ⋮ and Share, then Copy link. Paste as many links as you like. The playlists have to be public, and only the first 100 songs of each come along.") {
                        SmallButton("Paste links", Icons.Rounded.Link, Modifier.weight(1f).testTag("spotify-paste")) { isPasting = true }
                    }
                    Way("All playlists, right away", "Exportify is a free website by somebody else that saves your playlists as files. Sign in there, tap Export All, come back and choose the file it saved.") {
                        SmallButton("Open Exportify", Icons.Rounded.Public, Modifier.weight(1f)) { browse("https://exportify.app") }
                        SmallButton("Choose file", Icons.Rounded.FolderOpen, Modifier.weight(1f).testTag("spotify-file"), choose)
                    }
                    Way("Everything, from Spotify itself", "Playlists, liked songs, albums, artists and what you’ve listened to, so that your mixes fit from the start. Ask for “Account data”. Spotify sends an e-mail some days later; choose the ZIP from it here.") {
                        SmallButton("Ask Spotify", Icons.Rounded.MailOutline, Modifier.weight(1f)) { browse("https://www.spotify.com/account/privacy/") }
                        SmallButton("Choose file", Icons.Rounded.FolderOpen, Modifier.weight(1f), choose)
                    }
                }
            }
            item("other") {
                Column(Modifier.comes(4).wide().pane(18.dp)) {
                    Source(Icons.Rounded.Layers, "Any other app", "YouTube Music, SoundCloud and Deezer by link. Tidal, Amazon Music and others with a file, for example from TuneMyMusic.")
                    Row(Modifier.padding(horizontal = 14.dp).padding(bottom = 14.dp), Arrangement.spacedBy(10.dp)) {
                        SmallButton("Paste", Icons.Rounded.ContentPaste, Modifier.weight(1f).testTag("transfer-paste")) { isPasting = true }
                        SmallButton("Choose a file", Icons.Rounded.FolderOpen, Modifier.weight(1f).testTag("transfer-file"), choose)
                    }
                }
            }
            if (Transfer.canSync) item("sync") {
                PaneSwitch("Keep up to date", "Songs you add in other players on this phone, or to a playlist you brought by link, come over by themselves.", Prefs.bool("transfer-sync", true), Modifier.animateItem().wide(), "transfer-sync") { Prefs.set("transfer-sync", it) }
            }
            item("note") { Text("Songs come over by name and are then found again here, so a few may need a look. Songs that only exist in the other app can’t come along.", Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 8.dp), style = Type.footnote, color = Theme.second, textAlign = TextAlign.Center) }
        }
    }
    if (isPasting) Sheet({ isPasting = false }, "Paste") { PasteForm { isPasting = false } }
    Transfer.haul?.let { haul -> Sheet({ Transfer.haul = null }) { ChooseLists(haul) } }
    Transfer.problem?.takeIf { Transfer.haul == null && !isPasting }?.let { problem ->
        val settings = if ("Permissions" in problem) listOf(AlertButton("Open settings", strong = true) { start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", App.context.packageName, null))) }) else emptyList()
        Alert("Transfer", problem, { Transfer.problem = null }, buttons = settings + AlertButton("OK"))
    }
}
/** A pane as wide as reads well, also on a tablet. */
private fun Modifier.wide(): Modifier = fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 14.dp)

@Composable private fun Sign(icon: ImageVector, side: Dp = 46.dp) = Box(Modifier.size(side).background(Color.White.copy(0.08f), RoundedCornerShape(12.dp)), Alignment.Center) { Icon(icon, null, Modifier.size(23.dp), Color.White) }

@Composable private fun Source(icon: ImageVector, title: String, about: String, end: @Composable RowScope.() -> Unit = {}) = Row(Modifier.fillMaxWidth().padding(14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    Sign(icon)
    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) { Text(title, style = Type.headline); Text(about, style = Type.footnote, color = Theme.second) }
    end()
}

/** An app that can be brought over in several ways, which come out when it's tapped. */
@Composable private fun Ways(icon: ImageVector, title: String, about: String, tag: String, isOpen: Boolean, modifier: Modifier, tap: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Column(modifier.pane(18.dp)) {
    val turn = animateFloatAsState(if (isOpen) 180f else 0f, Motion.snappy(), label = "turn")
    Box(Modifier.tap(scale = 0.985f) { Feel.tap(); tap() }.testTag(tag).semantics { stateDescription = if (isOpen) "Open" else "Closed" }) { Source(icon, title, about) { Icon(Icons.Rounded.ExpandMore, null, Modifier.size(22.dp).graphicsLayer { rotationZ = turn.value }, Theme.third) } }
    AnimatedVisibility(isOpen, enter = expandVertically(Motion.card()) + fadeIn(Motion.fade()), exit = shrinkVertically(Motion.card()) + fadeOut(Motion.fade())) { Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 16.dp), Arrangement.spacedBy(20.dp), content = content) }
}
@Composable private fun Way(title: String, text: String, buttons: @Composable RowScope.() -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(title, style = Type.subheadline.copy(fontWeight = FontWeight.SemiBold))
    Text(text, style = Type.footnote, color = Theme.second)
    Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(10.dp), content = buttons)
}

// MARK: The picture at the top

private const val DOTS = 6
/** Songs streaming out of two other apps into this one. */
@Composable private fun Streams(isBusy: Boolean) = BoxWithConstraints(Modifier.widthIn(max = 420.dp).fillMaxWidth().height(168.dp).clearAndSetSemantics {}) {
    // Where the songs are on their way. Only the drawing reads it.
    var time by remember { mutableFloatStateOf(0.4f) }
    val speed by rememberUpdatedState(if (isBusy) 1.9f else 1f)
    if (!Frames.still) LaunchedEffect(Unit) { var last = withFrameNanos { it }; while (true) withFrameNanos { now -> time += (now - last) / 1e9f / 3.2f * speed; last = now } }
    val left = maxOf(48.dp, maxWidth * 0.17f)
    val right = maxWidth - maxOf(62.dp, maxWidth * 0.2f)
    val middle = maxHeight / 2
    val starts = listOf(DpOffset(left, middle - 42.dp), DpOffset(left, middle + 42.dp))
    Box(Modifier.fillMaxSize().drawWithCache {
        val end = Offset(right.toPx(), middle.toPx())
        val froms = starts.map { Offset(it.x.toPx(), it.y.toPx()) }
        // Leaves and arrives level, like a road between two heights.
        fun x(from: Offset, t: Float) = from.x + (end.x - from.x) * t
        fun y(from: Offset, t: Float) = from.y + (end.y - from.y) * t * t * (3 - 2 * t)
        val roads = froms.map { from -> Path().apply { moveTo(from.x, from.y); for (step in 1..40) lineTo(x(from, step / 40f), y(from, step / 40f)) } }
        val road = Brush.horizontalGradient(listOf(Color.White.copy(0.04f), Color.White.copy(0.22f)), froms[0].x, end.x)
        val line = Stroke(1.5.dp.toPx())
        val sizes = listOf(3.5.dp.toPx(), 2.25.dp.toPx())
        val halos = sizes.map { Brush.radialGradient(listOf(Color.White.copy(0.32f), Color.Transparent), Offset.Zero, it * 3.2f) }
        onDrawBehind {
            for (path in roads) drawPath(path, road, style = line)
            for ((row, from) in froms.withIndex()) for (n in 0 until DOTS) {
                val turn = time + n / DOTS.toFloat() + row * 0.083f
                val t = turn - kotlin.math.floor(turn)
                val shown = (minOf(t, 1 - t) * 6).coerceAtMost(1f)
                val kind = if (n % 3 == 0) 0 else 1
                translate(x(from, t), y(from, t)) {
                    drawCircle(halos[kind], sizes[kind] * 3.2f, Offset.Zero, shown)
                    drawCircle(Color.White, sizes[kind], Offset.Zero, 0.95f * shown)
                }
            }
        }
    })
    for ((n, icon) in listOf(Icons.Rounded.MusicNote, Icons.Rounded.GraphicEq).withIndex()) Box(Modifier.offset(starts[n].x - 28.dp, starts[n].y - 28.dp).size(56.dp).background(Color(0xFF1D1E22), RoundedCornerShape(16.dp)).pane(16.dp), Alignment.Center) { Icon(icon, null, Modifier.size(26.dp), Color.White) }
    val light = Brush.radialGradient(listOf(Color.White.copy(0.22f), Color.Transparent))
    Box(Modifier.offset(right - 80.dp, middle - 80.dp).size(160.dp).drawBehind { drawRect(light) }, Alignment.Center) {
        Box(Modifier.size(84.dp).background(Theme.silver, RoundedCornerShape(22.dp)), Alignment.Center) { Icon(Icons.Rounded.Sync, null, Modifier.size(44.dp), Color.Black.copy(0.85f)) }
    }
}

// MARK: Pasting

@Composable internal fun PasteForm(close: () -> Unit) = Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 20.dp).padding(bottom = 16.dp), Arrangement.spacedBy(14.dp)) {
    var text by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Text("Links to playlists, as many as you like. Or songs line by line, like “Artist - Title”.", style = Type.subheadline, color = Theme.second)
    Field(text, { text = it }, "Paste or write here", Modifier.focusRequester(focus).testTag("transfer-text"), keyboard = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false), lines = 9)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassButton("Paste", Modifier.weight(1f), Icons.Rounded.ContentPaste) { Doors.clipboard().takeIf { it.isNotEmpty() }?.let { text += (if (text.isEmpty()) "" else "\n") + it } }
        SilverButton("Read", Modifier.weight(1f).testTag("transfer-read"), enabled = text.isNotBlank()) { close(); Transfer.read(text) }
    }
}

// MARK: Choosing

/** What was read, with ticks. */
@Composable internal fun ColumnScope.ChooseLists(haul: Haul) {
    var chosen by remember(haul) { mutableStateOf(haul.lists.filter { it.isWanted }.mapTo(HashSet()) { it.id }.toSet()) }
    var albums by remember { mutableStateOf(true) }
    var artists by remember { mutableStateOf(true) }
    var history by remember { mutableStateOf(true) }
    val isAll = chosen.size == haul.lists.size
    val isEmpty = chosen.isEmpty() && !(albums && haul.albums.isNotEmpty()) && !(artists && haul.artists.isNotEmpty()) && !(history && haul.listens.isNotEmpty())
    val songs = remember(haul, chosen) { haul.lists.sumOf { if (it.id in chosen) it.tunes.size else 0 } }
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 20.dp, end = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("What comes along?", Modifier.weight(1f).semantics { heading() }, style = Type.title2)
        if (haul.lists.size > 1) Box(Modifier.tap { Feel.tick(); chosen = if (isAll) emptySet() else haul.lists.mapTo(HashSet()) { it.id } }.testTag("choose-all").heightIn(min = 44.dp).padding(horizontal = 12.dp), Alignment.Center) { Text(if (isAll) "None" else "All", style = Type.headline) }
    }
    LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
        items(haul.lists, { "list " + it.id }, { "list" }) { list ->
            Tick(if (list.isLiked) Icons.Rounded.Favorite else if (list.id.startsWith("most played")) Icons.Rounded.BarChart else Icons.AutoMirrored.Rounded.QueueMusic, list.name,
                remember(list) { songsText(list.tunes.size) + " · " + list.tunes.take(3).joinToString(", ") { it.title } }, list.note, list.id in chosen) { chosen = if (list.id in chosen) chosen - list.id else chosen + list.id }
        }
        if (haul.albums.isNotEmpty()) item("albums") { Tick(Icons.Rounded.Album, "Albums", names(haul.albums), null, albums) { albums = !albums } }
        if (haul.artists.isNotEmpty()) item("artists") { Tick(Icons.Rounded.Mic, "Artists", names(haul.artists), null, artists) { artists = !artists } }
        if (haul.listens.isNotEmpty()) item("history") { Tick(Icons.Rounded.AutoAwesome, "What you’ve listened to", "%,d plays. Your mixes start from them.".format(haul.listens.size), null, history) { history = !history } }
    }
    SilverButton(if (songs == 0) "Transfer" else "Transfer " + songsText(songs), Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp).testTag("transfer-go"), enabled = !isEmpty) { Feel.success(); Transfer.bring(haul, chosen, albums, artists, history) }
}
private fun songsText(count: Int) = if (count == 1) "1 song" else "%,d songs".format(count)
private fun names(tunes: List<Tune>) = "%,d · ".format(tunes.size) + tunes.take(4).joinToString(", ") { it.title }

@Composable private fun Tick(icon: ImageVector, title: String, about: String, note: String?, isOn: Boolean, tap: () -> Unit) =
    Row(Modifier.fillMaxWidth().tap(scale = 0.985f) { Feel.tick(); tap() }.testTag("choose-$title").semantics { selected = isOn }.heightIn(min = 62.dp).padding(horizontal = 8.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        val light = animateFloatAsState(if (isOn) 1f else 0f, Motion.bouncy(), label = "tick")
        Sign(icon)
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Text(title, style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(about, style = Type.footnote, color = Theme.second, maxLines = 1, overflow = TextOverflow.Ellipsis)
            note?.let { Text(it, style = Type.caption, color = Theme.third, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        Box(Modifier.size(26.dp), Alignment.Center) {
            Icon(Icons.Rounded.RadioButtonUnchecked, null, Modifier.size(24.dp), Theme.third)
            Icon(Icons.Rounded.CheckCircle, null, Modifier.size(26.dp).graphicsLayer { val part = light.value.coerceAtLeast(0f); scaleX = part; scaleY = part; alpha = part.coerceAtMost(1f) }, Color.White)
        }
    }

// MARK: How far it is

/** Shown on the transfer page and in the library while the songs are being found. */
@Composable internal fun FindingCard(modifier: Modifier = Modifier) {
    val doubts = Transfer.doubts.size
    val stopped = Transfer.stopped
    val isFinding = Transfer.isFinding
    if (!isFinding && Transfer.report == null && stopped == null && doubts == 0) return
    Column(modifier.testTag(if (isFinding) "finding" else "found").pane(18.dp).animateContentSize(Motion.snappy()).padding(14.dp), Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Landing(Transfer.latest.take(3))
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Text(if (isFinding) "Finding your songs" else if (stopped != null) "Not all songs were looked up" else if (doubts > 0) "Your music is here" else "All of it is here", style = Type.headline)
                Text(if (isFinding) "%,d of %,d. You can already play everything.".format(Transfer.done, Transfer.total) else stopped ?: Transfer.report?.let { it.replaceFirstChar(Char::uppercase) + "." } ?: "A few names could stand for several songs.", style = Type.footnote.even, color = Theme.second)
            }
            if (stopped != null) GlassButton("Go on") { Feel.tap(); Transfer.resume() }
        }
        if (isFinding) {
            val part = animateFloatAsState(if (Transfer.total == 0) 0f else Transfer.done / Transfer.total.toFloat(), Motion.card(), label = "found")
            Box(Modifier.fillMaxWidth().height(5.dp).drawBehind {
                val round = CornerRadius(size.height / 2)
                drawRoundRect(Color.White.copy(0.1f), cornerRadius = round)
                drawRoundRect(Theme.silver, size = Size(maxOf(size.height, size.width * part.value.coerceIn(0f, 1f)), size.height), cornerRadius = round)
            })
        }
        if (doubts > 0) Row(Modifier.fillMaxWidth().tap(scale = 0.98f) { Go.to(MusicRoute.Doubts) }.testTag("transfer-doubts").pane(14.dp).heightIn(min = 44.dp).padding(start = 14.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (doubts == 1) "1 song needs a look" else "$doubts songs need a look", Modifier.weight(1f), style = Type.subheadline.copy(fontWeight = FontWeight.Medium))
            Onward()
        }
    }
}
/** The last covers, each landing on top of the ones before. */
@Composable private fun Landing(tunes: List<Tune>) = Box(Modifier.size(DpSize(60.dp, 52.dp)), Alignment.CenterStart) {
    if (tunes.isEmpty()) Sign(Icons.AutoMirrored.Rounded.QueueMusic)
    for ((place, tune) in tunes.withIndex().reversed()) key(tune.id) {
        val at = animateFloatAsState(place.toFloat(), Motion.snappy(), label = "place")
        val land = remember { Animatable(if (place == 0) 0f else 1f) }
        LaunchedEffect(Unit) { land.animateTo(1f, Motion.snappy()) }
        CoverView(tune, Modifier.graphicsLayer {
            rotationZ = at.value * 7; translationX = at.value * 5.dp.toPx(); translationY = at.value * -2.dp.toPx()
            val size = (1 - at.value * 0.08f) * (1.5f - 0.5f * land.value)
            scaleX = size; scaleY = size; alpha = land.value.coerceIn(0f, 1f)
            shadowElevation = 4.dp.toPx(); shape = RoundedCornerShape(9.dp)
        }.size(46.dp), 9.dp)
    }
}

// MARK: What needs a look

@Composable internal fun DoubtsScreen() {
    val doubts = Transfer.doubts
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    Page("Which one is it?") { pad ->
        if (doubts.isEmpty()) return@Page Centered {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.CheckCircleOutline, null, Modifier.size(52.dp), Color.White)
                Text("Nothing left to look at", style = Type.headline)
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = pad.withSides(4.dp)) {
            item("all", "all") {
                Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 16.dp), Arrangement.spacedBy(14.dp)) {
                    Text("These could be several songs. Tap a cover to listen, and the tick to choose.", style = Type.subheadline, color = Theme.second)
                    GlassButton("Use the first one everywhere", Modifier.fillMaxWidth().testTag("settle-all")) { Feel.success(); Transfer.settleAll() }
                }
            }
            items(doubts, { it.id }, { "doubt" }) { doubt -> DoubtCard(doubt, open == doubt.id, Modifier.animateItem().padding(horizontal = 20.dp).padding(bottom = 12.dp)) { open = doubt.id } }
        }
    }
}
@Composable private fun DoubtCard(doubt: Transfer.Doubt, isOpen: Boolean, modifier: Modifier, open: () -> Unit) = Column(modifier.pane(18.dp).animateContentSize(Motion.snappy()).padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 10.dp), Arrangement.spacedBy(4.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(doubt.name.title, style = Type.headline)
            val about = listOfNotNull(doubt.name.artist, doubt.name.album).joinToString(" · ")
            if (about.isNotEmpty()) Text(about, style = Type.footnote, color = Theme.second, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        More("More about ${doubt.name.title}") { close ->
            MenuItem("Search myself", Icons.Rounded.Search) { close(); Go.to(MusicRoute.Search) }
            MenuItem("Leave it out", Icons.Rounded.Delete, danger = true) { close(); Transfer.leaveOut(doubt) }
        }
    }
    if (doubt.found.isEmpty()) Text("Nothing like it was found.", Modifier.padding(vertical = 6.dp), style = Type.footnote, color = Theme.second)
    for (song in doubt.found.take(if (isOpen) 6 else 2)) Row(Modifier.heightIn(min = 54.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        CoverView(song, Modifier.size(46.dp).tap(scale = 0.92f) { Go.tap(song) }.semantics { contentDescription = "Listen to ${song.title}" }, 8.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(song.title, style = Type.subheadline, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.line, style = Type.footnote, color = Theme.second, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconTap(Icons.Rounded.CheckCircleOutline, "Use ${song.title}", size = 27.dp) { Feel.success(); Transfer.settle(doubt, song) }
    }
    if (doubt.found.size > 2 && !isOpen) Text("${minOf(6, doubt.found.size) - 2} more", Modifier.tap(onTap = open).padding(vertical = 12.dp).padding(end = 24.dp), style = Type.footnote.copy(fontWeight = FontWeight.Medium), color = Theme.second)
}

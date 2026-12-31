package com.transformer.anyformat.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.Fresh
import com.transformer.anyformat.music.Mix
import com.transformer.anyformat.music.Mixes
import com.transformer.anyformat.music.Music
import com.transformer.anyformat.music.Offline
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Shelf
import com.transformer.anyformat.music.Taste
import com.transformer.anyformat.music.Tune
import com.transformer.anyformat.music.starters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What the app worked out for its user: the first things on the front page. */
internal fun LazyListScope.forYouParts(pick: () -> Unit) {
    if (!ForYou.knowsSomething) return item("welcome", "welcome") { Welcome(part().comes(0), pick) }
    val cards = ForYou.cards
    val problem = ForYou.problem
    if (cards.isNotEmpty()) item("mixes", "mixes") {
        Column(part(), Arrangement.spacedBy(12.dp)) {
            ShelfTitle("Made for you", Modifier.comes(0)) {
                if (ForYou.isWorking) CircularProgressIndicator(Modifier.size(17.dp), Color.White, 2.dp)
                More("More about your mixes") { close ->
                    MenuItem("Make new mixes", Icons.Rounded.Refresh) { close(); App.scope.launch { ForYou.refresh(again = true) } }
                    MenuItem("Your taste", Icons.Rounded.BarChart) { close(); Go.to(MusicRoute.Taste) }
                    MenuItem("Choose artists you like", Icons.Rounded.Groups) { close(); pick() }
                }
            }
            val list = rememberLazyListState()
            LazyRow(Modifier.fillMaxWidth(), list, PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), flingBehavior = rememberSnapFlingBehavior(list, SnapPosition.Start)) {
                itemsIndexed(cards, { _, mix -> mix.id }, { _, _ -> "mix" }) { n, mix -> MixCard(mix, (if (n < 4) Modifier.comes(1 + n, 22.dp) else Modifier).recedes(list, n)) }
            }
        }
    } else if (ForYou.isWorking) item("working", "working") {
        Row(part().padding(horizontal = 20.dp).fillMaxWidth().pane(20.dp).padding(28.dp), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), Color.White, 2.dp)
            Text("Making your mixes…", style = Type.body, color = Theme.second)
        }
    } else if (problem != null) item("no mixes", "problem") {
        Column(part().padding(horizontal = 20.dp).fillMaxWidth().pane(20.dp).padding(20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            Text("Your mixes couldn't be made. $problem", style = Type.footnote, color = Theme.second, textAlign = TextAlign.Center)
            GlassButton("Try again") { App.scope.launch { ForYou.refresh() } }
        }
    }
    if (ForYou.page.quick.isNotEmpty()) item("quick", "shelf") { ShelfView(Shelf("Quick picks", ForYou.page.quick), part(), after = 3) }
    itemsIndexed(ForYou.page.because, { _, mix -> "because " + mix.id }, { _, _ -> "shelf" }) { n, mix -> ShelfView(Shelf(mix.title, mix.tunes), part(), after = 6 + n) }
}

@Composable private fun Welcome(modifier: Modifier, pick: () -> Unit) = Column(modifier.padding(horizontal = 20.dp).pane(24.dp).padding(20.dp), Arrangement.spacedBy(12.dp)) {
    Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(30.dp), Color.White)
    Text("Make it yours", style = Type.title2)
    Text("Choose a few artists you like. Transformer makes mixes from them and gets better with every song you finish, skip or like. What it learns stays on this phone.", style = Type.subheadline, color = Theme.second)
    SilverButton("Choose artists", Modifier.fillMaxWidth().padding(top = 4.dp).testTag("choose-artists"), onTap = pick)
}

@Composable internal fun MixCard(mix: Mix, modifier: Modifier = Modifier) {
    val spot = rememberSpot()
    val held = remember { Held() }
    Box(modifier.width(208.dp)) {
        Column(Modifier.tapOrHold(held) { Go.to(MusicRoute.MixOf(mix.id), spot) }.testTag("mix-" + mix.id).semantics(mergeDescendants = true) { contentDescription = "${mix.title}. ${mix.detail}" }, Arrangement.spacedBy(8.dp)) {
            MixCover(mix, Modifier.size(208.dp).zooms(spot, 14.dp))
            Text(mix.detail, style = Type.caption, color = Theme.second, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (!mix.isReleases) HeldMenu(held) { close ->
            MenuItem("Play", Icons.Rounded.PlayArrow) { close(); Player.play(mix.tunes) }
            MenuItem("Add to queue", Icons.AutoMirrored.Rounded.QueueMusic) { close(); Put.last(mix.tunes) }
        }
    }
}

/** A mix, opened. */
@Composable internal fun MixScreen(id: String) {
    val mix = ForYou.mix(id) ?: return Page("") { Centered { EmptyText("This mix was replaced by a newer one.") } }
    // Having looked, they're no longer new.
    if (id == "fresh") DisposableEffect(Unit) { onDispose { Fresh.look() } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = minOf(256.dp, maxHeight * 0.52f)
        val list = rememberLazyListState()
        val pull = rememberPull(list)
        val gone = with(LocalDensity.current) { side.toPx() }
        val soft = with(LocalDensity.current) { 48.dp.toPx() }
        val keys = remember(mix.tunes) { keysOf(mix.tunes) }
        val rows = if (mix.isReleases) rememberRows(mix.tunes, maxWidth) else emptyList()
        val picking = rememberPicking()
        PageGlow(remember(mix.tunes) { mix.tunes.firstOrNull { it.art != null } })
        Page(mix.title, solid = { ((pull.up - gone + soft) / soft).coerceIn(0f, 1f) }, begin = if (picking.isOn) ({ PickAll(picking, mix.tunes) }) else null, low = { PickingBar(picking, mix.tunes, mix.title) }, end = {
            if (picking.isOn) return@Page PickDone(picking)
            if (id == "fresh" && !Offline.isOn) { if (Fresh.isChecking) Box(Modifier.size(42.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp), Color.White, 2.dp) } else GlassIcon(Icons.Rounded.Refresh, "Look for new songs") { Feel.tap(); App.scope.launch { Fresh.check(again = true) } } }
            if (!mix.isReleases && mix.tunes.isNotEmpty()) GlassMore { close ->
                MenuItem("Select songs", Icons.Rounded.CheckCircleOutline) { close(); picking.start() }
                MenuItem("Play next", Icons.AutoMirrored.Rounded.PlaylistPlay) { close(); Put.next(mix.tunes) }
                MenuItem("Add to queue", Icons.AutoMirrored.Rounded.QueueMusic) { close(); Put.last(mix.tunes) }
                MenuItem("Add to playlist…", Icons.AutoMirrored.Rounded.PlaylistAdd) { close(); Library.filing = mix.tunes }
            }
        }) { pad ->
            LazyColumn(Modifier.fillMaxSize().pulled(pull), list, pad.withSides(8.dp)) {
                item("head", "head") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = if (mix.isReleases) 22.dp else 14.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                        LivelyCover(side, pull) { MixCover(mix, it.floats(14.dp).zooms(LocalZoomKey.current, 14.dp)) }
                        Text(mix.detail, style = Type.subheadline, color = Theme.second, textAlign = TextAlign.Center)
                        if (picking.isOn) return@Column
                        if (!mix.isReleases) {
                            PlayButtons(mix.tunes, Modifier.widthIn(max = 420.dp))
                            KeepButtons(mix.tunes, mix.title, mix.title)
                        }
                        if (id == "fresh") FreshOptions(mix.tunes)
                    }
                }
                if (mix.isReleases) cardRows(rows, 1) else tuneRows(mix.tunes, keys, after = 1, picking = picking)
            }
        }
    }
}

// MARK: The first question

/** Who do you like? */
@androidx.compose.runtime.Stable internal class Choosing {
    var shown by mutableStateOf<List<Tune>>(emptyList())
    var picked by mutableStateOf(ForYou.taste.starters)
    var problem by mutableStateOf<Downloader.Problem?>(null)
    var text by mutableStateOf("")
    /** Why the last search brought nobody. */
    var missed by mutableStateOf<String?>(null)
    var isSearching by mutableStateOf(false)

    suspend fun load() {
        problem = null
        try {
            val found = Music.starters()
            shown = (picked + found).distinctBy { it.id }
        } catch (e: CancellationException) { throw e } catch (e: Throwable) { problem = e.asProblem }
    }
    fun toggle(artist: Tune): Boolean { val on = picked.any { it.id == artist.id }; picked = if (on) picked.filter { it.id != artist.id } else picked + artist; return !on }
    /** Like asking a friend: "oh, then you'll like them too". */
    suspend fun friends(artist: Tune) {
        val related = try { Music.open(artist).shelves.lastOrNull { it.items.firstOrNull()?.kind == "artist" }?.items } catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: return
        val place = shown.indexOfFirst { it.id == artist.id }.takeIf { it >= 0 } ?: return
        val have = shown.mapTo(HashSet()) { it.id }
        shown = shown.toMutableList().apply { addAll(place + 1, related.filter { have.add(it.id) }.take(3)) }
    }
    suspend fun find() {
        val wanted = text.trim()
        if (wanted.isEmpty() || isSearching) return
        isSearching = true
        missed = null
        try {
            val found = Music.search(wanted, "artists").shelves.firstOrNull()?.items.orEmpty().filter { it.kind == "artist" }.take(6)
            if (found.isEmpty()) { missed = "Nobody called “$wanted” was found."; return }
            shown = (found + shown).distinctBy { it.id }
            text = ""
        } catch (e: CancellationException) { throw e } catch (e: Throwable) { missed = e.asProblem.message } finally { isSearching = false }
    }
}

@Composable internal fun ArtistPicker(close: () -> Unit) {
    val state = remember { Choosing() }
    val count = state.picked.size
    Sheet(close, if (count == 0) "Who do you like?" else "$count chosen", trailing = {
        SilverButton("Done", Modifier.testTag("artists-done"), enabled = count > 0) { Feel.success(); ForYou.start(state.picked); close() }
    }) { ArtistChoice(state) }
}
@Composable internal fun ArtistChoice(state: Choosing) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) { state.load() }
    LazyVerticalGrid(GridCells.Adaptive(100.dp), Modifier.fillMaxWidth().navigationBarsPadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item("find", { GridItemSpan(maxLineSpan) }, "find") {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                Field(state.text, { state.text = it }, "Search for an artist", Modifier.testTag("artist-search"), Icons.Rounded.Search, KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Search), KeyboardActions(onSearch = { focus.clearFocus(); scope.launch { state.find() } })) {
                    if (state.isSearching) CircularProgressIndicator(Modifier.size(20.dp), Color.White, 2.dp) else ClearField(state.text.isNotEmpty()) { state.text = "" }
                }
                state.missed?.let { Text(it, Modifier.fillMaxWidth(), style = Type.footnote, color = Theme.second, textAlign = TextAlign.Center) }
            }
        }
        if (state.shown.isEmpty()) item("waiting", { GridItemSpan(maxLineSpan) }, "waiting") { Waiting(state.problem) { attempt++ } }
        items(state.shown, { it.id }, contentType = { "artist" }) { artist ->
            ArtistFace(artist, state.picked.any { it.id == artist.id }, Modifier.animateItem()) { Feel.tick(); if (state.toggle(artist)) scope.launch { state.friends(artist) } }
        }
    }
}
@Composable private fun ArtistFace(artist: Tune, isOn: Boolean, modifier: Modifier, onTap: () -> Unit) = Column(modifier.fillMaxWidth().tap(scale = 0.93f, onTap = onTap).testTag("artist-" + artist.title).semantics { selected = isOn }, Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
    val light = animateFloatAsState(if (isOn) 1f else 0f, Motion.bouncy(), label = "chosen")
    Box(Modifier.widthIn(max = 112.dp).fillMaxWidth().square()) {
        CoverView(artist, Modifier.fillMaxSize().graphicsLayer { alpha = 0.72f + 0.28f * light.value.coerceIn(0f, 1f) })
        Box(Modifier.fillMaxSize().drawBehind { val line = 3.dp.toPx() * light.value.coerceAtLeast(0f); if (line > 0.1f) drawCircle(Color.White, (size.minDimension - line) / 2, style = androidx.compose.ui.graphics.drawscope.Stroke(line)) })
        Box(Modifier.align(Alignment.BottomEnd).padding(2.dp).size(26.dp).graphicsLayer { val part = light.value.coerceAtLeast(0f); scaleX = part; scaleY = part; alpha = part.coerceAtMost(1f) }.background(Color.Black, CircleShape), Alignment.Center) { Icon(Icons.Rounded.CheckCircle, null, Modifier.size(26.dp), Color.White) }
    }
    Text(artist.title, style = Type.caption.copy(fontWeight = FontWeight.Medium), textAlign = TextAlign.Center, minLines = 1, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

// MARK: Your taste

/** What was learned, in the open, and how to correct it. */
@Composable internal fun TasteScreen() {
    var days by rememberSaveable { mutableIntStateOf(30) }
    var isForgetting by remember { mutableStateOf(false) }
    val taste = ForYou.taste
    val profile = ForYou.profile
    val since = remember(days) { if (days == 0) 0L else System.currentTimeMillis() - Taste.DAY * days }
    val top = remember(taste, since) { ForYou.favourites(since, 10) }
    val recent = remember(taste, since) { taste.listens.filter { it.date > since } }
    val minutes = remember(recent) { (recent.sumOf { (it.tune.duration ?: 200.0) * it.share } / 60).toInt() }
    val artists = remember(taste, profile) { Mixes.artists(taste, profile, 10).map { it to (profile.artists[Taste.artists(it).firstOrNull()] ?: 0.0) } }
    val most = maxOf(0.1, artists.maxOfOrNull { it.second } ?: 1.0)
    val songs = remember(top) { top.map { it.tune } }
    Page("Your taste") { pad ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = pad.withSides(6.dp), verticalArrangement = Arrangement.spacedBy(26.dp)) {
            item("numbers") {
                Column(Modifier.comes(0), Arrangement.spacedBy(14.dp)) {
                    Segments(listOf(7 to "Week", 30 to "Month", 365 to "Year", 0 to "Always"), days, Modifier.padding(horizontal = 20.dp)) { Feel.tick(); days = it }
                    Section(null) {
                        Number("Listened", if (minutes >= 60) "${minutes / 60} hr ${minutes % 60} min" else "$minutes min")
                        Line()
                        Number("Songs played", "${recent.count { it.share > 0.3 }}")
                        Line()
                        Number("Skipped", "${recent.count { it.skipped }}")
                    }
                }
            }
            if (top.isNotEmpty()) item("songs") {
                Column(Modifier.comes(1)) {
                    ShelfTitle("Your songs", Modifier.padding(bottom = 6.dp), Type.title3)
                    top.forEachIndexed { n, one ->
                        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${n + 1}", Modifier.widthIn(min = 28.dp), style = Type.subheadline.even, color = Theme.second)
                            TuneRow(one.tune, Modifier.weight(1f), songs, swipes = false)
                            Text("${one.times}×", Modifier.widthIn(min = 28.dp), style = Type.footnote.even, color = Theme.second, textAlign = TextAlign.End)
                        }
                    }
                }
            }
            if (artists.isNotEmpty()) item("artists") {
                Section("Your artists", Modifier.comes(2)) {
                    for ((artist, love) in artists) {
                        val leads = artist.key.startsWith("UC")
                        Column((if (leads) Modifier.tap(scale = 0.985f) { Go.to(MusicRoute.Page(artist)) } else Modifier).fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp), Arrangement.spacedBy(8.dp)) {
                            Text(artist.title, style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Bar((love / most).toFloat().coerceIn(0.02f, 1f))
                        }
                    }
                }
            }
            if (taste.blockedArtists.isNotEmpty() || taste.blockedSongs.isNotEmpty()) item("blocked") {
                Section("Never suggested") {
                    for ((key, name) in taste.blockedArtists.entries.sortedBy { it.value }) Blocked(name) { ForYou.unblockArtist(key) }
                    for ((key, name) in taste.blockedSongs.entries.sortedBy { it.value }) Blocked(name) { ForYou.unblockSong(key) }
                }
            }
            item("forget") {
                Section(null, about = "Worked out on this phone from what you finish, skip, like and save. It isn't sent anywhere. To find similar songs, the app asks YouTube Music about single songs, without saying who you are.") {
                    Box(Modifier.fillMaxWidth().tap(scale = 0.985f) { isForgetting = true }.heightIn(min = 50.dp).padding(horizontal = 16.dp), Alignment.CenterStart) { Text("Forget what was learned", style = Type.body, color = Color(0xFFFF6B6B)) }
                }
            }
        }
    }
    if (isForgetting) Alert("Forget what was learned?", "Likes and playlists stay.", { isForgetting = false }, buttons = listOf(AlertButton("Forget", danger = true) { ForYou.forget() }, AlertButton("Cancel")))
}
@Composable private fun Number(name: String, value: String) = SettingRow(name) { Text(value, style = Type.body.even, color = Theme.second) }
@Composable private fun Blocked(name: String, allow: () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(name, Modifier.weight(1f), style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Box(Modifier.tap { Feel.tap(); allow() }.heightIn(min = 44.dp).padding(horizontal = 12.dp), Alignment.Center) { Text("Allow", style = Type.subheadline.copy(fontWeight = FontWeight.SemiBold)) }
}
/** Grows to its length when it appears. */
@Composable private fun Bar(part: Float) {
    var isThere by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { isThere = true }
    val length = animateFloatAsState(if (isThere) part else 0f, Motion.card(), label = "bar")
    Box(Modifier.fillMaxWidth().height(5.dp).drawBehind { drawRoundRect(Theme.silver, size = Size(maxOf(size.height, size.width * length.value), size.height), cornerRadius = CornerRadius(size.height / 2)) })
}

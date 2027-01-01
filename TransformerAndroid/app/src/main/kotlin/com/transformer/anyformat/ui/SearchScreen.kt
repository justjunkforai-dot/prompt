package com.transformer.anyformat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.animation.EnterExitState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.music.Music
import com.transformer.anyformat.music.LocalMusic
import com.transformer.anyformat.music.MusicPage
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Offline
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Shelf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val filters = listOf("all" to "All", "songs" to "Songs", "artists" to "Artists", "albums" to "Albums", "videos" to "Videos", "playlists" to "Playlists", "soundcloud" to "SoundCloud", "stations" to "Radio stations")

/** What was asked and what came back. Coming back from a song or an album, everything is where it was. */
@Stable internal class Searching {
    var text by mutableStateOf("")
    var asked by mutableStateOf("")
    var filter by mutableStateOf("all")
    var words by mutableStateOf<List<String>>(emptyList())
    var page by mutableStateOf<MusicPage?>(null)
    var problem by mutableStateOf<Downloader.Problem?>(null)
    var attempt by mutableIntStateOf(0)
    /** What the page answers. */
    private var answered: Any? = null
    val question get() = Triple(asked, filter, attempt)

    fun ask(word: String) {
        val clean = word.trim()
        if (clean.isEmpty()) return
        text = clean
        // The same words once more: then there was no answer, or only what's on the phone.
        if (clean == asked && answered != question && (page != null || problem != null)) attempt++
        asked = clean
        words = emptyList()
        MusicStore.searched(clean)
    }
    suspend fun suggest() {
        if (text == asked || text.isBlank()) { words = emptyList(); return }
        val typed = text
        delay(220)
        // Who has searched in the meantime wants the answer, not more suggestions.
        if (typed == asked) return
        val new = try { Music.words(typed).distinct() } catch (e: CancellationException) { throw e } catch (_: Exception) { return }
        if (typed != asked) words = new
    }
    suspend fun answer() {
        val question = question
        if (asked.isEmpty() || answered == question) return
        page = null
        answered = null
        problem = null
        if (Offline.isOn) {
            // What's here can still be found.
            Offline.lookNow()
            val words = asked.lowercase().split(' ').filter { it.isNotEmpty() }
            val songs = Offline.songs
            val known = LocalMusic.known
            page = MusicPage(shelves = listOf(Shelf("On this phone", withContext(Dispatchers.IO) {
                (songs + LocalMusic.find().map { known[it.id] ?: it }).distinctBy { it.id }.filter { tune -> val all = "${tune.title} ${tune.line}".lowercase(); words.all { it in all } }
            })))
            return
        }
        try { page = Music.search(asked, filter); answered = question } catch (e: CancellationException) { throw e } catch (e: Throwable) { problem = e.asProblem }
    }
}

@Composable internal fun SearchScreen(state: Searching = rememberKept { Searching() }) {
    val list = rememberLazyListState()
    val focus = remember { FocusRequester() }
    val focused = LocalFocusManager.current
    var isTyping by remember { mutableStateOf(false) }
    var bar by remember { mutableIntStateOf(0) }
    val letters = LocalSoftwareKeyboardController.current
    val isUp = rememberUpdatedState(WindowInsets.imeAnimationTarget.getBottom(LocalDensity.current) > 0)
    // Somebody who goes back and changes his mind on the way comes to the same page again.
    val isShown = LocalPage.current?.transition?.targetState?.let { it == EnterExitState.Visible } != false
    LaunchedEffect(isShown) {
        if (!isShown || state.asked.isNotEmpty()) return@LaunchedEffect
        delay(400)
        // A busy phone may not listen the first time.
        for (attempt in 1..3) { if (isUp.value) break; runCatching { focus.requestFocus() }; letters?.show(); delay(300) }
    }
    SearchWish(ask = state::ask)
    LaunchedEffect(state.text) { state.suggest() }
    // Without internet only the phone was searched. When it's back, so is the question.
    LaunchedEffect(state.question, Offline.isOn) { state.answer() }
    // The keyboard makes room for whoever looks around.
    LaunchedEffect(list) { snapshotFlow { list.isScrollInProgress }.collect { if (it) focused.clearFocus() } }
    val ask = { word: String -> focused.clearFocus(); state.ask(word) }
    Page("Search", list = list) { pad ->
        val under = with(LocalDensity.current) { bar.toDp() }
        val keyboard = WindowInsets.imeAnimationTarget.asPaddingValues().calculateBottomPadding()
        val room = pad.withSides(under + 4.dp, isUnderHeader = false)
        val past = state.text.isEmpty()
        val page = state.page
        val keys = remember(page) { page?.shelves.orEmpty().map { keysOf(it.items) } }
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(room.calculateStart(), room.calculateTopPadding(), room.calculateEnd(), maxOf(room.calculateBottomPadding(), keyboard + 16.dp))) {
            // What was found stays until there's something better to show.
            if (state.asked.isEmpty() || isTyping && (past && MusicStore.all.searches.isNotEmpty() || !past && state.words.isNotEmpty())) {
                val searches = MusicStore.all.searches
                if (past && searches.isNotEmpty()) item("recent") {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Recent", Modifier.weight(1f).semantics { heading() }, style = Type.headline)
                        Text("Clear", Modifier.tap { MusicStore.forgetSearch(null) }.padding(horizontal = 8.dp, vertical = 12.dp), style = Type.subheadline, color = Theme.second)
                    }
                }
                items(if (past) searches else state.words, { "word $it" }, { "word" }) { word ->
                    Row(Modifier.animateItem().fillMaxWidth().padding(horizontal = 20.dp).tap(scale = 0.985f) { ask(word) }.heightIn(min = 48.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        Icon(if (past) Icons.Rounded.History else Icons.Rounded.Search, null, Modifier.size(20.dp), Theme.second)
                        Text(word, Modifier.weight(1f), style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.Rounded.NorthWest, null, Modifier.size(16.dp), Theme.third)
                    }
                }
                if (past) searchIdle()
                return@LazyColumn
            }
            if (page == null) { item("waiting") { Waiting(state.problem, SkeletonKind.rows) { state.attempt++ } }; return@LazyColumn }
            if (page.shelves.all { it.items.isEmpty() }) item("nothing") { EmptyText("Nothing was found for “${state.asked}”.") }
            val tunes = page.shelves.firstOrNull()?.items.orEmpty()
            // A pasted link to an album or playlist.
            if (page.title != null && tunes.size > 1) item("link") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
                    Text(page.title, Modifier.semantics { heading() }, style = Type.title2, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    PlayButtons(tunes, Modifier.widthIn(max = 420.dp))
                    SmallButton("Save as playlist", Icons.Rounded.Add) { Feel.success(); MusicStore.makePlaylist(page.title, tunes); Player.say("Saved to your playlists") }
                }
            }
            page.shelves.forEachIndexed { n, shelf ->
                if (shelf.title.isEmpty()) itemsIndexed(shelf.items, { m, _ -> "$n ${keys[n][m]}" }, { _, _ -> "tune" }) { m, tune -> TuneRow(tune, Modifier.comes(m).asRow(), if (page.title == null) emptyList() else shelf.items) }
                else if (shelf.items.isNotEmpty()) item("shelf $n ${shelf.id}", "shelf") { ShelfView(shelf, Modifier.padding(top = if (n == 0) 4.dp else 22.dp), stacked = true, together = false, after = minOf(9, n * 4)) }
            }
        }
        // The results go by behind this, so they mustn't shine through.
        Column(Modifier.fillMaxWidth().onSizeChanged { bar = it.height }) {
            Column(Modifier.fillMaxWidth().searchBar().padding(top = pad.calculateTopPadding())) {
                val sides = PaddingValues(0.dp).withSides(isUnderHeader = false)
                Field(state.text, { state.text = it }, "Songs, artists, albums or a link", Modifier.padding(start = 16.dp + sides.calculateStart(), end = 16.dp + sides.calculateEnd()).focusRequester(focus).onFocusChanged { isTyping = it.isFocused; if (it.isFocused) letters?.show() }.testTag("music-field"), Icons.Rounded.Search,
                    KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Search), KeyboardActions(onSearch = { ask(state.text) }), end = { ClearField(state.text.isNotEmpty()) { state.text = ""; focus.requestFocus() } })
                LazyRow(contentPadding = PaddingValues(start = 16.dp + sides.calculateStart(), end = 16.dp + sides.calculateEnd()), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                    items(filters, { it.first }) { (key, name) -> Pill(name, state.filter == key, Modifier.testTag("filter-$key")) { state.filter = key; if (state.text.isNotBlank()) ask(state.text) } }
                }
            }
            Spacer(Modifier.fillMaxWidth().height(14.dp).searchFade())
        }
    }
}

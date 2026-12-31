package com.transformer.anyformat.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Native
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.SongCache
import com.transformer.anyformat.music.SoundFacts
import com.transformer.anyformat.music.SoundQuality
import com.transformer.anyformat.music.Taste
import com.transformer.anyformat.music.Tune
import java.io.File
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where the sound comes from. */
private data class Origin(val name: String, val file: File? = null)
/** Looks at files: not for the main thread. */
private fun origin(tune: Tune, playing: Player.Details?): Origin? {
    MusicStore.file(tune)?.let { return Origin("Download", it.file) }
    tune.file?.let { return Origin("File on this phone", it) }
    if (playing?.from == Player.From.internet) return Origin("Internet")
    return SongCache.find(tune, SoundQuality.chosen)?.file?.let { Origin("Song cache", File(it)) }
}

/** Everything there is to know about a song: contents of a sheet. */
@Composable fun SongDetails(tune: Tune) {
    val playing = Player.details.takeIf { Player.tune?.id == tune.id }
    val from = playing?.from
    var origin by remember { mutableStateOf<Origin?>(null) }
    var hasLooked by remember { mutableStateOf(false) }
    var sound by remember { mutableStateOf<SoundFacts?>(null) }
    var loudness by remember { mutableStateOf<Double?>(null) }
    var isMeasuring by remember { mutableStateOf(false) }
    LaunchedEffect(tune, from) {
        val new = withContext(Dispatchers.IO) { origin(tune, playing) }
        origin = new
        val file = new?.file
        sound = file?.let { SoundFacts.of(it) }
        hasLooked = true
        loudness = playing?.loudness
        if (file == null || loudness != null) return@LaunchedEffect
        isMeasuring = true
        // The whole song is read for this.
        loudness = withContext(Dispatchers.IO) { runCatching { Native.loudness(file.path) }.getOrNull() }
        isMeasuring = false
    }
    val all = MusicStore.all
    val added by produceState<Long?>(null, tune, all) { value = MusicStore.added(tune) ?: withContext(Dispatchers.IO) { tune.file?.lastModified()?.takeIf { it > 0 } } }
    val last = remember(tune) { val name = Taste.song(tune); ForYou.taste.listens.lastOrNull { Taste.song(it.tune) == name }?.date }
    val times = all.plays[tune.id] ?: 0

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 20.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
        CoverView(tune, Modifier.padding(top = 4.dp, bottom = 6.dp).size(150.dp).floats(14.dp), 14.dp)
        Facts(null, listOf("Title" to tune.title, "Artist" to tune.artist, "Album" to tune.album, "Length" to tune.duration?.let(::clockText)))
        val here = origin
        if (here == null && hasLooked) Facts("Sound", emptyList(), "It isn't on this phone. Play it to see how it sounds.")
        else if (here != null) Facts(if (playing != null) "Playing now" else "Sound", listOf(
            "From" to here.name,
            // Without a file there's what the engine says, and without that the site's own words.
            "Sound" to if (here.file == null) (playing?.kind?.let { SoundFacts.of(it).text } ?: playing?.format) else if (hasLooked) sound?.text else "Looking…",
            "Loudness" to if (isMeasuring) "Measuring…" else loudness?.takeIf { it > -90 }?.let { NumberFormat.getInstance().apply { minimumFractionDigits = 1; maximumFractionDigits = 1 }.format(it) + " LUFS" }))
        Facts("You and this song", listOf(
            "Played" to when (times) { 0 -> "Not yet"; 1 -> "Once"; else -> "$times times" },
            "Last played" to last?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)) },
            "Added" to added?.let { DateFormat.getDateInstance(DateFormat.LONG).format(Date(it)) }))
        tune.page?.let { page ->
            var isCopied by remember { mutableStateOf(false) }
            GlassButton(if (isCopied) "Copied" else "Copy the link", Modifier.widthIn(max = 420.dp).fillMaxWidth().testTag("copy-link"), if (isCopied) Icons.Rounded.Check else Icons.Rounded.Link) {
                (App.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(tune.title, page))
                Feel.success(); isCopied = true
            }
        }
    }
}

/** What isn't known has no row. */
@Composable private fun Facts(title: String?, rows: List<Pair<String, String?>>, instead: String? = null) = Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    title?.let { Text(it, Modifier.padding(start = 4.dp).semantics { heading() }, style = Type.headline) }
    Column(Modifier.fillMaxWidth().pane(18.dp).padding(horizontal = 16.dp, vertical = 5.dp)) {
        instead?.let { Text(it, Modifier.padding(vertical = 9.dp), style = Type.footnote, color = Theme.second) }
        for ((name, value) in rows) if (!value.isNullOrEmpty()) Row(Modifier.fillMaxWidth().testTag("detail-$name").semantics(mergeDescendants = true) {}.heightIn(min = 40.dp).padding(vertical = 8.dp), Arrangement.spacedBy(16.dp)) {
            Text(name, style = Type.subheadline, color = Theme.second, maxLines = 1)
            Box(Modifier.weight(1f), Alignment.CenterEnd) { SelectionContainer { Text(value, style = Type.subheadline, textAlign = TextAlign.End) } }
        }
    }
}

package com.transformer.anyformat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AirplanemodeActive
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.Flow
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.Fresh
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Offline
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Shelf
import com.transformer.anyformat.music.SoundQuality
import com.transformer.anyformat.music.Tune

/** What stands on the front page without a connection: only what plays. */
internal fun LazyListScope.offlineParts(saved: List<Tune>, files: List<Tune>) {
    item("offline", "offline") {
        val version = Library.version
        LaunchedEffect(version) { Offline.lookNow() }
        val all = remember(Offline.songs, files) { (Offline.songs + files).distinctBy { it.id } }
        Column(Modifier.comes(0).padding(horizontal = 20.dp).padding(bottom = GAP).pane(24.dp).padding(18.dp), Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (Offline.isConnected) Icons.Rounded.AirplanemodeActive else Icons.Rounded.CloudOff, null, Modifier.size(28.dp), Color.White)
                Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                    Text(if (Offline.isChosen) "Offline mode is on" else "You're offline", style = Type.title3)
                    Text(if (all.isEmpty()) "No songs are on this phone yet." else if (all.size == 1) "1 song plays without internet." else "${all.size} songs play without internet.", style = Type.subheadline, color = Theme.second)
                }
            }
            if (all.isNotEmpty()) SilverButton("Shuffle everything", Modifier.fillMaxWidth().testTag("offline-shuffle"), Icons.Rounded.Shuffle) { Feel.tap(); Player.play(Flow.offline(300, all, emptyList(), ForYou.taste, ForYou.profile).map { it.tune }) }
            if (Offline.isChosen) GlassButton("Turn offline mode off", Modifier.fillMaxWidth().testTag("go-online")) { Feel.tap(); Offline.isChosen = false }
        }
    }
    val lists = Offline.lists
    if (lists.isNotEmpty()) {
        item("lists", "title") { ShelfTitle("Your lists", Modifier.comes(1).padding(bottom = 6.dp), Type.title3) }
        items(lists, { "kept " + it.key }, { "list" }) { list ->
            val spot = rememberSpot()
            ListRow(list.name, "${list.tunes.count(Offline::has)} of ${list.tunes.size} here", Modifier.comes(2), "", { PlaylistCover(list.tunes, it.zooms(spot), picture = list.picture) }) {
                Go.to(when (list.key) { "liked" -> MusicRoute.Liked; "fresh" -> MusicRoute.MixOf("fresh"); else -> MusicRoute.Playlist(list.key) }, spot)
            }
        }
        item("lists end", "gap") { Box(Modifier.size(GAP - 8.dp)) }
    }
    if (saved.isNotEmpty()) item("saved", "shelf") { ShelfView(Shelf("Downloads", saved), part(), after = 3) }
    if (Offline.cached.isNotEmpty()) item("cached", "shelf") { ShelfView(Shelf("Played before", Offline.cached), part(), after = 4) }
    if (files.isNotEmpty()) item("files", "shelf") { ShelfView(Shelf("Your files", files), part(), after = 5) }
}

/** Keeps a list on the phone, also what's added to it later. */
@Composable fun KeepOfflineToggle(key: String, tunes: List<Tune>, modifier: Modifier = Modifier) {
    val on = Offline.keeps(key)
    val downloads = MusicStore.all.downloads
    val (wanted, have) = remember(on, tunes, downloads) {
        val gone = if (on) MusicStore.removed else emptySet()
        val wanted = tunes.filter { !it.isLive && it.source != "file" && it.id !in gone }
        wanted.size to if (on) wanted.count { it.id in downloads } else 0
    }
    if (wanted > 0 || on) PaneSwitch("Keep on this phone", if (!on) "Plays without internet, new songs too" else if (have == wanted) "Everything is here" else "$have of $wanted here", on, modifier, "keep-offline") { Offline.keep(key, it) }
}

@Composable fun OfflineSettings() = Section("Offline and mobile data", about = "Offline mode plays only what's on this phone and uses no data. Without a connection it's on by itself. To keep a playlist here, open it and turn on “Keep on this phone”.") {
    SwitchRow("Offline mode", null, Offline.isChosen, "offline-mode") { Offline.isChosen = it }
    Line()
    SwitchRow("Smart downloads", "Keeps your first Daily Mix and what you play most ready", Prefs.bool("smart-downloads"), "smart-downloads") { Prefs.set("smart-downloads", it); Offline.sync(0.0) }
    Line()
    SwitchRow("Download with mobile data", null, Prefs.bool("mobile-downloads"), "mobile-downloads") { Prefs.set("mobile-downloads", it); Offline.sync(0.0) }
    Line()
    ChoiceRow("Quality on mobile data", listOf("" to "Same as on Wi-Fi") + SoundQuality.entries.map { it.name to it.title }, Prefs.text("mobile-quality") ?: "") { Prefs.set("mobile-quality", it) }
}

// MARK: Just Out

/** What can be done with the list of new songs. */
@Composable internal fun FreshOptions(tunes: List<Tune>) = Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
    var isRefused by remember { mutableStateOf(false) }
    KeepOfflineToggle("fresh", tunes)
    PaneSwitch("Tell me about new songs", if (isRefused) "Allow notifications for Transformer in the phone's settings first" else "Also while the app is closed", Fresh.tells, tag = "fresh-news") { on -> Fresh.tell(on) { isOn -> isRefused = on && !isOn } }
}

/** The list among the playlists. */
@Composable internal fun FreshRow(modifier: Modifier = Modifier) {
    val mix = Fresh.mix ?: return
    val spot = rememberSpot()
    val unseen = Fresh.memory.unseen
    ListRow(mix.title, mix.detail, modifier, "fresh", { PlaylistCover(mix.tunes, it.zooms(spot)) }, {
        if (unseen > 0) Box(Modifier.semantics { contentDescription = "$unseen new" }.background(Theme.silver, CircleShape).heightIn(min = 22.dp).widthIn(min = 22.dp).padding(horizontal = 7.dp), Alignment.Center) { Text("$unseen", style = Type.caption.copy(fontWeight = FontWeight.Bold).even, color = Color.Black) }
        Onward()
    }) { Go.to(MusicRoute.MixOf(mix.id), spot) }
}

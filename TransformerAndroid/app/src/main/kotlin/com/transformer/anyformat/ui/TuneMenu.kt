package com.transformer.anyformat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ArrowCircleDown
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HeartBroken
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.told
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.SongFormat
import com.transformer.anyformat.music.Tune

@Suppress("EnumEntryName") private enum class Leaf { all, keep, block }

/** A menu inside a menu: this leads back out. */
@Composable internal fun MenuBack(title: String, back: () -> Unit) {
    Row(Modifier.tap(scale = 0.98f, onTap = back).fillMaxWidth().heightIn(min = 46.dp).padding(horizontal = 14.dp, vertical = 8.dp).semantics { contentDescription = "Back" }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBackIos, null, Modifier.size(15.dp), Theme.second)
        Text(title, style = Type.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Theme.second, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    MenuLine()
}

/** Everything that can be done with a song, album, artist or playlist: goes into a [GlassMenu]. */
@Composable fun ColumnScope.TuneMenuItems(tune: Tune, close: () -> Unit) {
    var leaf by remember { mutableStateOf(Leaf.all) }
    when (leaf) {
        Leaf.keep -> return KeepItems(listOf(tune), null, { leaf = Leaf.all }, close)
        Leaf.block -> {
            MenuBack("Don't suggest") { leaf = Leaf.all }
            MenuItem("This song", Icons.Rounded.ThumbDown) { close(); ForYou.blockSong(tune); Player.say("This song won't be suggested again") }
            tune.artist?.substringBefore(", ")?.let { artist -> MenuItem("Everything by $artist", Icons.Rounded.PersonOff) { close(); ForYou.blockArtistOf(tune); Player.say("$artist won't be suggested again") } }
            return
        }
        Leaf.all -> {}
    }
    if (tune.plays) {
        val likes = MusicStore.likes(tune)
        MenuItem("Play next", Icons.AutoMirrored.Rounded.PlaylistPlay) { close(); Put.next(listOf(tune)) }
        MenuItem("Add to queue", Icons.AutoMirrored.Rounded.QueueMusic) { close(); Put.last(listOf(tune)) }
        MenuItem(if (likes) "Remove from liked" else "Like", if (likes) Icons.Rounded.HeartBroken else Icons.Rounded.FavoriteBorder) { close(); Feel.tap(); if (likes) Player.say("Unliked “${tune.title}”", MusicStore.unlike(setOf(tune.id))) else MusicStore.toggleLike(tune) }
        MenuItem("Add to playlist…", Icons.AutoMirrored.Rounded.PlaylistAdd) { close(); Library.filing = listOf(tune) }
        if (!tune.isLive) {
            if (tune.source != "file") MenuItem("Download", more = true) { leaf = Leaf.keep }
            MenuItem("Similar songs", Icons.Rounded.Sensors) { close(); Player.startRadio(tune) }
            MenuItem("Don't suggest", more = true) { leaf = Leaf.block }
        }
    } else {
        val keeps = MusicStore.keeps(tune)
        MenuItem(if (keeps) "Remove from library" else "Save to library", if (keeps) Icons.Rounded.BookmarkRemove else Icons.Rounded.BookmarkAdd) { close(); Feel.tap(); if (keeps) Player.say("Removed “${tune.title}”", MusicStore.unsave(setOf(tune.id))) else MusicStore.toggleSaved(tune) }
    }
    val kept = remember(tune) { MusicStore.file(tune) }
    val file = kept?.file ?: tune.file
    val artist = tune.artistPage.takeIf { tune.kind != "artist" }
    val album = tune.albumPage.takeIf { tune.kind != "album" }
    if (artist != null || album != null || file != null || tune.page != null) MenuLine()
    artist?.let { MenuItem("Go to artist", Icons.Rounded.Mic) { close(); Go.open(it) } }
    album?.let { MenuItem("Go to album", Icons.Rounded.Album) { close(); Go.open(it) } }
    file?.let { MenuItem("Share the file", Icons.Rounded.Share) { close(); Share.files(listOf(it)) } }
    tune.page?.let { MenuItem("Share link", Icons.Rounded.Link) { close(); Share.text(it) } }
    if (tune.plays && !tune.isLive) MenuItem("Song details", Icons.Rounded.Info) { close(); Library.details = tune }
    if (kept != null) MenuItem("Delete the download", Icons.Rounded.Delete, danger = true) { close(); deleteDownload(tune) }
}
fun deleteDownload(tune: Tune) { try { MusicStore.removeDownload(tune); Library.changed() } catch (e: Exception) { Library.fail(e.told) } }

/** Original, MP3, M4A, MP4…: goes into a [GlassMenu]. */
@Composable fun ColumnScope.KeepMenuItems(tunes: List<Tune>, folder: String? = null, close: () -> Unit) = KeepItems(tunes, folder, null, close)

/** The formats a song or a whole list can be saved in. [back] leads to the menu this one is part of. */
@Composable internal fun KeepItems(tunes: List<Tune>, folder: String?, back: (() -> Unit)?, close: () -> Unit) {
    var isVideo by remember { mutableStateOf(false) }
    if (isVideo) {
        MenuBack("MP4 video") { isVideo = false }
        for ((name, height) in listOf("Best that plays everywhere" to 0, "Largest there is (4K if it exists)" to -1, "720p" to 720, "480p" to 480))
            MenuItem(name) { close(); Library.keep(tunes, SongFormat.mp4, height, folder) }
        return
    }
    back?.let { MenuBack("Download", it) }
    for (format in SongFormat.entries) if (format != SongFormat.mp4) androidx.compose.foundation.layout.Box(Modifier.testTag("save-" + format.name)) {
        MenuItem(format.title, format.symbol, format.about) { close(); Library.keep(tunes, format, folder = folder) }
    }
    MenuItem("MP4 video", Icons.Rounded.Movie, "The music video", more = true) { isVideo = true }
}
val SongFormat.symbol: ImageVector get() = when (this) {
    SongFormat.original -> Icons.Rounded.ArrowCircleDown
    SongFormat.mp3 -> Icons.Rounded.MusicNote
    SongFormat.m4a -> Icons.Rounded.GraphicEq
    SongFormat.mp4 -> Icons.Rounded.Movie
}

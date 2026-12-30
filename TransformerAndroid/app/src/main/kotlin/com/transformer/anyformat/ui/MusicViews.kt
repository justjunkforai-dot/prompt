package com.transformer.anyformat.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.transformer.anyformat.music.Tune

// STUBS (helper E): MusicView.swift, MusicParts.swift, PageHeader.swift, MusicSettings.swift, TransferView.swift. Each goes into a file of its own, and this one goes away.
/** The front page of the music tab. */
@Composable fun MusicFrontScreen() { Text("Music") }
/** Everything that opens on top of it. */
@Composable fun MusicRouteScreen(route: MusicRoute) { Text("$route") }
/** Everything that can be done with a song, album, artist or playlist: goes into a [GlassMenu]. */
@Composable fun ColumnScope.TuneMenuItems(tune: Tune, close: () -> Unit) {}
/** Original, MP3, M4A, MP4…: goes into a [GlassMenu]. */
@Composable fun ColumnScope.KeepMenuItems(tunes: List<Tune>, folder: String? = null, close: () -> Unit) {}
/** A song in a list. [numbered] shows its number instead of the cover. */
@Composable fun TuneRow(tune: Tune, modifier: Modifier = Modifier, among: List<Tune> = emptyList(), numbered: Boolean = false) { Text(tune.title) }
/** "Add to playlist": contents of a sheet. */
@Composable fun FilingSheet(tunes: List<Tune>, close: () -> Unit) {}
/** Contents of a sheet; also opened from the big player. */
@Composable fun EqualizerSheet(close: () -> Unit) {}
@Composable fun MusicSettingsSheet(close: () -> Unit) {}
fun clockText(seconds: Double): String {
    if (!seconds.isFinite() || seconds < 0) return "0:00"
    val s = seconds.toInt()
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

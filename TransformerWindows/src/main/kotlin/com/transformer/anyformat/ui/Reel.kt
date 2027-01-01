package com.transformer.anyformat.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.drop
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntSize
import com.transformer.anyformat.pc.Desk
import com.transformer.anyformat.pc.Movie
import com.transformer.anyformat.pc.MovieView
import java.io.File
import kotlin.math.max

/** Plays one file. Everything the screens need to know about it can be watched here. */
@Stable class Reel(context: Context, val file: File, subtitles: List<File>, begins: Boolean = true) {
    val movie = Movie(file, subtitles)
    val isPlaying: Boolean get() = movie.isPlaying
    val isWaiting: Boolean get() = movie.isWaiting
    val hasEnded: Boolean get() = movie.hasEnded
    val hasPicture: Boolean get() = movie.hasPicture
    /** This PC can't play it as it is. */
    val hasFailed: Boolean get() = movie.error != null
    val size: IntSize get() = movie.size
    val long: Long get() = (movie.duration * 1000).toLong()
    var speed by mutableFloatStateOf(1f); private set
    internal val cues: List<Caption> get() = movie.cues.map { Caption(it, null, 0.7f) }
    val title: String? get() = movie.tags["title"]
    val artist: String? get() = movie.tags["artist"]
    /** Milliseconds. Only read it while drawing. */
    var at by mutableLongStateOf(0L); private set

    init { if (begins) movie.play() }
    fun look() { at = (movie.position * 1000).toLong() }
    fun toggle() { if (hasEnded) { movie.seek(0.0); movie.play() } else if (movie.wantsToPlay) movie.pause() else movie.play() }
    fun seek(to: Long) { val place = to.coerceIn(0, max(0, long)); movie.seek(place / 1000.0); at = place }
    fun play() = movie.play()
    fun pause() = movie.pause()
    /** Seconds, right now. */
    val now: Double get() = movie.position
    fun skip(by: Long) = seek((movie.position * 1000).toLong() + by)
    fun run(at: Float) { speed = at; movie.speed = at }
    /** Subtitles, by their name, and whether they're shown. */
    val texts: List<Words> get() = movie.texts.mapIndexed { n, name -> Words(name, movie.text == n, n) }
    class Words(val name: String, val isOn: Boolean, internal val place: Int)
    fun show(words: Words?) { movie.text = words?.place }
    fun release() = movie.release()
}

/** What can be seen of it. */
@Composable internal fun ReelPicture(reel: Reel, modifier: Modifier) = MovieView(reel.movie, modifier, ContentScale.Fit)

/** What surrounds a film: the whole screen, or a small window over everything else. */
@Stable internal class FilmStage {
    val isSmall = false
    val lies = false
    /** Where the picture is in the window. */
    var bounds by mutableStateOf(androidx.compose.ui.geometry.Rect.Zero)
    var turn: (Boolean) -> Unit = {}
    /** Nothing where there's no small window. */
    var shrink: (() -> Unit)? = null
    companion object {
        /** A film has the whole screen: nothing else is there. */
        var isFull by mutableStateOf(false); internal set
    }
}
@Composable internal fun filmStage(reel: Reel, full: Boolean, setFull: (Boolean) -> Unit): FilmStage {
    val stage = remember { FilmStage() }
    LaunchedEffect(full) { Desk.isFull = full; FilmStage.isFull = full }
    DisposableEffect(Unit) { onDispose { Desk.isFull = false; FilmStage.isFull = false } }
    // The Escape key and F11 make the window small again, and the film with it.
    val leaves by rememberUpdatedState { if (full) setFull(false) }
    LaunchedEffect(Unit) { snapshotFlow { Desk.isFull }.drop(1).collect { if (!it) leaves() } }
    stage.turn = setFull
    return stage
}

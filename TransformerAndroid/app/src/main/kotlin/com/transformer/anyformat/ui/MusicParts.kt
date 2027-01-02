package com.transformer.anyformat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.transformer.anyformat.core.Browser
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.told
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Where signing in begins. */
const val SIGN_IN = "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fwww.youtube.com%2F"

val Throwable.asProblem: Downloader.Problem get() = this as? Downloader.Problem ?: Downloader.Problem(told)

fun clockText(seconds: Double): String {
    if (!seconds.isFinite() || seconds < 0) return "0:00"
    val s = seconds.toInt()
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
/** Numbers that all have the same width. */
val TextStyle.even: TextStyle get() = copy(fontFeatureSettings = "tnum")

/** What stands below the title of a row. */
fun lineOf(tune: Tune, numbered: Boolean = false): String {
    if (tune.isLive) return tune.detail ?: "Live radio"
    if (!tune.plays) return listOfNotNull(tune.kind.replaceFirstChar(Char::uppercase), if (tune.kind == "artist") null else tune.detail ?: tune.artist).joinToString(" · ")
    val by = if (numbered) tune.artist ?: "" else tune.line
    return if (tune.kind == "video" && tune.detail != null) listOf(by, tune.detail).filter { it.isNotEmpty() }.joinToString(" · ") else by
}

/** A key for a cover that flies: the same when one comes back to the page. */
@Composable fun rememberSpot(): String = rememberSaveable { UUID.randomUUID().toString() }

/** As high as it's wide. */
fun Modifier.square(): Modifier = aspectRatio(1f)

/** Only what's on the screen when a page arrives comes up; the rest is just there. */
@Composable fun Modifier.comes(place: Int, rise: Dp = 30.dp): Modifier = if (place < 12) cascades(place, rise) else this

/** Steps back a little while it leaves through the side. Read while drawing, so scrolling composes nothing. */
fun Modifier.recedes(list: LazyListState, place: Int): Modifier = graphicsLayer {
    val info = list.layoutInfo
    val me = info.visibleItemsInfo.let { all -> all.getOrNull(place - (all.firstOrNull()?.index ?: 0)) } ?: return@graphicsLayer
    if (me.size == 0) return@graphicsLayer
    val gone = maxOf(info.viewportStartOffset - me.offset, me.offset + me.size - info.viewportEndOffset).coerceIn(0, me.size) / me.size.toFloat()
    val size = 1f - 0.07f * gone
    scaleX = size; scaleY = size
    alpha = 1f - 0.45f * gone
}

/** Play and shuffle, above every list. */
@Composable fun PlayButtons(tunes: List<Tune>, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
    SilverButton("Play", Modifier.weight(1f).testTag("play-all"), Icons.Rounded.PlayArrow, tunes.isNotEmpty()) { Feel.tap(); Player.play(tunes) }
    GlassButton("Shuffle", Modifier.weight(1f).testTag("shuffle-all"), Icons.Rounded.Shuffle, tunes.isNotEmpty()) { Feel.tap(); Player.play(tunes, shuffled = true) }
}

/** Shown while something is fetched, and when it doesn't come. [shape] is what it will look like; without one there's a wheel. */
@Composable fun Waiting(problem: Downloader.Problem?, shape: SkeletonKind? = null, modifier: Modifier = Modifier, retry: () -> Unit) {
    if (problem == null && shape != null) return Skeleton(shape, modifier)
    var isSigningIn by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().heightIn(min = 280.dp).padding(32.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        if (problem == null) return@Column CircularProgressIndicator(Modifier.size(34.dp), Color.White, 3.dp)
        Icon(Icons.Rounded.WifiOff, null, Modifier.size(38.dp), Color.White.copy(0.8f))
        Text(problem.message ?: "That didn't work.", style = Type.subheadline, color = Theme.second, textAlign = TextAlign.Center)
        GlassButton("Try again", onTap = retry)
        if (problem.browser) Text("Sign in to YouTube", Modifier.tap { isSigningIn = true }.padding(12.dp), style = Type.subheadline)
    }
    if (isSigningIn) SignIn { isSigningIn = false; retry() }
}
/** Over everything. */
@Composable fun SignIn(done: () -> Unit) = Dialog(done, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    Fingers { BrowserScreen(SIGN_IN, done) }
    // The page doesn't say that it's over, and nobody should have to guess.
    LaunchedEffect(Unit) {
        if (withContext(Dispatchers.IO) { Browser.isMember() }) return@LaunchedEffect
        while (!withContext(Dispatchers.IO) { Browser.isMember() }) delay(1000)
        delay(1500)  // the last of it is still arriving
        Player.say("You're signed in to YouTube.")
        done()
    }
}

/** Something quiet in the middle of an empty page. */
@Composable fun EmptyText(text: String, modifier: Modifier = Modifier) = Text(text, modifier.fillMaxWidth().padding(40.dp), style = Type.body, color = Theme.second, textAlign = TextAlign.Center)

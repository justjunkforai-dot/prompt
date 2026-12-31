@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.transformer.anyformat.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import com.transformer.anyformat.core.Paths
import kotlinx.coroutines.delay

/** The page one is at. Those one came from stay as they were: places in lists and typed text come back with them. */
@Composable internal fun Pages(modifier: Modifier = Modifier) {
    val holder = rememberSaveableStateHolder()
    // What each page grew out of.
    val covers = remember { HashMap<Int, String?>() }
    val step = Trail.step()
    if (step.id !in covers) covers[step.id] = Zoom.source
    SideEffect { Trail.tell() }
    LaunchedEffect(step.id) {
        // They may still be on their way out.
        delay(1200)
        for (id in Trail.gone) { holder.removeState(id); covers.remove(id) }
        Trail.gone.clear()
    }
    SharedTransitionLayout(modifier.fillMaxSize()) {
        AnimatedContent(step, Modifier.fillMaxSize(), transitionSpec = { turns(Trail.wasBack, covers[maxOf(initialState.id, targetState.id)] != null) }, contentKey = { it.id }, label = "pages") { shown ->
            CompositionLocalProvider(LocalShared provides this@SharedTransitionLayout, LocalPage provides this, LocalZoomKey provides covers[shown.id]) {
                Box(Modifier.fillMaxSize()) { holder.SaveableStateProvider(shown.id) { PageOf(shown.spot) } }
            }
        }
    }
}
@Composable private fun PageOf(spot: Trail.Spot) {
    if (spot.tab == Library.Tab.music) spot.music.lastOrNull()?.let { MusicRouteScreen(it) } ?: MusicFrontScreen()
    else spot.path.lastOrNull()?.let { PlaceScreen(it) } ?: FolderScreen(Paths.documents)
}

/** On a big screen pages don't slide from edge to edge. They come a little closer, and when one goes back, from a little nearer. */
internal fun turns(back: Boolean, zoomed: Boolean): ContentTransform {
    if (Frames.still) return fadeIn(tween(120)) togetherWith fadeOut(tween(90))
    if (zoomed) return fadeIn(tween(240, 30)) togetherWith fadeOut(tween(170))
    return (fadeIn(tween(230, 50)) + scaleIn(tween(320, 30, LinearOutSlowInEasing), if (back) 1.014f else 0.984f)) togetherWith fadeOut(tween(100))
}

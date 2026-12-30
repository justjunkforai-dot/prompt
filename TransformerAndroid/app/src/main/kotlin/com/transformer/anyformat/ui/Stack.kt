@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.transformer.anyformat.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch

/** Remembers what a page grew out of, and goes back into. */
object Zoom {
    /** The key of the cover that was tapped last. */
    var source by mutableStateOf<String?>(null)
}
val LocalShared = compositionLocalOf<SharedTransitionScope?> { null }
val LocalPage = compositionLocalOf<AnimatedVisibilityScope?> { null }
/** The key this page should use for its big cover, when it was opened from a cover. */
val LocalZoomKey = compositionLocalOf<String?> { null }

/** The same picture on two screens: it flies from one to the other. Both sides use the same [key]; null does nothing. */
fun Modifier.zooms(key: String?, radius: Dp = 10.dp): Modifier = composed {
    val shared = LocalShared.current
    val page = LocalPage.current
    if (key == null || shared == null || page == null) return@composed this
    with(shared) {
        this@composed.sharedElement(rememberSharedContentState(key), page, boundsTransform = { _, _ -> Motion.card() }, clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape(radius)))
    }
}

/** Screens on top of each other. The one below stays as it was: scroll places and typed text come back with it. The system's back gesture carries the page along with the finger. */
@Composable fun <T : Any> Stack(path: List<T>, modifier: Modifier = Modifier, pop: () -> Unit, root: @Composable () -> Unit, page: @Composable (T) -> Unit) {
    val holder = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    val keys = remember { HashMap<Int, String?>() }
    var before by remember { mutableIntStateOf(path.size) }
    val forward = path.size >= before
    if (path.size > before) keys[path.size] = Zoom.source
    LaunchedEffect(path.size) { for (n in path.size + 1..before) { holder.removeState(n); keys.remove(n) }; before = path.size }
    val drag = remember { Animatable(0f) }
    PredictiveBackHandler(path.isNotEmpty()) { events ->
        try {
            events.collect { drag.snapTo(it.progress) }
            pop()
            drag.snapTo(0f)
        } catch (e: CancellationException) { scope.launch { drag.animateTo(0f, spring(stiffness = 500f)) }; throw e }
    }
    SharedTransitionLayout(modifier.fillMaxSize()) {
        AnimatedContent(path.size to path.lastOrNull(), Modifier.fillMaxSize(), transitionSpec = {
            val zoomed = keys[maxOf(initialState.first, targetState.first)] != null
            moves(forward, zoomed)
        }, contentKey = { it.first }, label = "stack") { (depth, item) ->
            CompositionLocalProvider(LocalShared provides this@SharedTransitionLayout, LocalPage provides this, LocalZoomKey provides keys[depth]) {
                Box(Modifier.fillMaxSize().graphicsLayer {
                    val part = if (transition.targetState == EnterExitState.Visible) drag.value else 0f
                    if (part > 0f) { scaleX = 1f - part * 0.08f; scaleY = scaleX; translationX = part * 40.dp.toPx(); shape = RoundedCornerShape((part * 40).dp); clip = true }
                }) { holder.SaveableStateProvider(depth) { if (item == null) root() else page(item) } }
            }
        }
    }
}

private fun moves(forward: Boolean, zoomed: Boolean): ContentTransform {
    val slide = spring<androidx.compose.ui.unit.IntOffset>(0.9f, 380f)
    val fade = spring<Float>(1f, 420f)
    if (zoomed) return if (forward) (fadeIn(fade) + scaleIn(fade, 0.96f)) togetherWith (fadeOut(fade) + scaleOut(fade, 1.03f)) else (fadeIn(fade) + scaleIn(fade, 1.03f)) togetherWith (fadeOut(fade) + scaleOut(fade, 0.94f))
    return if (forward) (slideInHorizontally(slide) { it } + fadeIn(fade, 0.4f)).togetherWith(slideOutHorizontally(slide) { -it / 4 } + fadeOut(fade))
    else (slideInHorizontally(slide) { -it / 4 } + fadeIn(fade)).togetherWith(slideOutHorizontally(slide) { it } + fadeOut(fade, 0.4f)).apply { targetContentZIndex = -1f }
}

@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.transformer.anyformat.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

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

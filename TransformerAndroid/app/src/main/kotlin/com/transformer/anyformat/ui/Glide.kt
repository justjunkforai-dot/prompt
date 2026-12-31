package com.transformer.anyformat.ui

import androidx.compose.animation.core.spring
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.gestures.snapping.SnapLayoutInfoProvider
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.snapFlingBehavior
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/** Rows of covers come to rest with one at the edge. As long as a row says that it's moving, a touch only stops it: Compose's own spring goes on for a quarter of a second after the last thing anyone can see. */
@Composable fun rememberGlide(list: LazyListState): TargetedFlingBehavior {
    val decay = rememberSplineBasedDecay<Float>()
    return remember(list, decay) { snapFlingBehavior(SnapLayoutInfoProvider(list, SnapPosition.Start), decay, spring(stiffness = 400f, visibilityThreshold = 1f)) }
}

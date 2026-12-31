package com.transformer.anyformat.ui

import androidx.compose.animation.core.animate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import com.transformer.anyformat.pc.Mouse
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** A PC isn't held in the hand, but the mouse has a place: the cover leans towards it, slowly, as if it was watching. */
@Composable internal fun Leans(tell: (Float, Float) -> Unit) {
    val say by rememberUpdatedState(tell)
    LaunchedEffect(Unit) {
        var x = 0f; var y = 0f
        try {
            delay(600)
            while (isActive) {
                val (toX, toY) = Mouse.place
                x += (toX - x) * 0.09f; y += (toY - y) * 0.09f
                if (abs(toX - x) + abs(toY - y) > 0.002f) say(x, y)
                delay(8)
            }
        } finally { say(0f, 0f) }
    }
}

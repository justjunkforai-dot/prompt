package com.transformer.anyformat.ui

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A number that a finger can move and a spring can take over, at any moment and without a jump. */
internal class Moving(start: Float, private val scope: CoroutineScope) {
    var value by mutableFloatStateOf(start); private set
    var isRunning by mutableStateOf(false); private set
    private var job: Job? = null
    fun set(new: Float) { job?.cancel(); job = null; isRunning = false; value = new }
    fun go(to: Float, how: AnimationSpec<Float>, speed: Float = 0f, soft: Boolean = false, then: () -> Unit = {}) {
        job?.cancel()
        isRunning = true
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val me = coroutineContext[Job]
            if (soft) evenIfStill { animate(value, to, speed, how) { new, _ -> value = new } } else animate(value, to, speed, how) { new, _ -> value = new }
            if (job === me) isRunning = false
            then()
        }
    }
}

/** Everything in the big player is placed only while some of it can be seen. */
internal fun Modifier.placedIf(shows: () -> Boolean): Modifier = layout { what, limits -> val made = what.measure(limits); layout(made.width, made.height) { if (shows()) made.place(0, 0) } }

internal fun Modifier.placedWhile(shows: Boolean): Modifier = if (shows) this else layout { what, limits -> val made = what.measure(limits); layout(made.width, made.height) {} }

/** So many pixels, whatever there's room for. */
internal fun Modifier.requiredSizeOf(wide: Float, high: Float, u: Float): Modifier = requiredSize((wide / u).coerceAtLeast(0f).dp, (high / u).coerceAtLeast(0f).dp)

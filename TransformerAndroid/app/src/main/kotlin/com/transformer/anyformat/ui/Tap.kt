package com.transformer.anyformat.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role

/** Everything that can be tapped gives way a little under the finger. No ripples. */
fun Modifier.tap(enabled: Boolean = true, scale: Float = 0.965f, label: String? = null, role: Role? = Role.Button, onTap: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val size by animateFloatAsState(if (pressed) scale else 1f, if (pressed) tween(120) else Motion.bouncy(), label = "tap")
    press(source, enabled, label, role, onTap = onTap).graphicsLayer { scaleX = size; scaleY = size; alpha = if (enabled) 1f - (1f - size) * 5f else 0.4f }
}

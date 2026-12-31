package com.transformer.anyformat.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role

/** Everything that can be clicked gets lighter under the mouse, and gives way a little when it's pressed. */
fun Modifier.tap(enabled: Boolean = true, scale: Float = 0.965f, label: String? = null, role: Role? = Role.Button, onTap: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val size by animateFloatAsState(if (pressed) scale else 1f, if (pressed) tween(80) else Motion.bouncy(), label = "tap")
    val light by animateFloatAsState(if (enabled && (hovered || focused && Keys.isWalking)) 1f else 0f, tween(if (hovered) 90 else 220), label = "hover")
    graphicsLayer { scaleX = size; scaleY = size; alpha = if (enabled) 1f - (1f - size) * 3f else 0.4f; colorFilter = if (light > 0.01f) lit(light) else null }
        .clickable(source, null, enabled, label, role, onTap)
}

/** Brings out what's only half there, whatever shape it has, and lifts the rest a little. */
internal fun lit(part: Float): ColorFilter {
    val more = 9f * part
    return ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, more, 0f, 1f, 0f, 0f, more, 0f, 0f, 1f, 0f, more, 0f, 0f, 0f, 1f + 0.75f * part, 0f)))
}

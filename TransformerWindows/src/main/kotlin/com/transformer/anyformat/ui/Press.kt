package com.transformer.anyformat.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role

// A mouse hits what it points at. What fingers need, see the same file for Android, is nothing here.

@Composable fun Fingers(content: @Composable () -> Unit) = content()
@Suppress("UNUSED_PARAMETER") fun Modifier.shield(through: Boolean = false): Modifier = this
@Suppress("UNUSED_PARAMETER") @Composable fun rememberGlide(list: LazyListState): FlingBehavior = ScrollableDefaults.flingBehavior()

/** A click. What a long press does on a phone, the right button does here. */
fun Modifier.press(
    source: MutableInteractionSource? = null, enabled: Boolean = true, label: String? = null, role: Role? = Role.Button,
    holdLabel: String? = "More", feels: Boolean = true, onHold: (() -> Unit)? = null, onTap: () -> Unit,
): Modifier = composed {
    val held = remember { Held() }
    val touch = Modifier.combinedClickable(source, null, enabled, label, role, holdLabel, null, null, feels, onTap)
    if (onHold == null) this then touch else this.rightClick(held, onHold) then touch
}

/** Fingers leave notes, a mouse doesn't. */
@Suppress("UNUSED_PARAMETER") object TouchLog {
    val isUseful get() = false
    fun down(time: Long, at: Offset, page: String) {}
    fun move(at: Offset, taken: Boolean) {}
    fun up(time: Long, taken: Boolean) {}
    fun saved() {}
    fun lost() {}
    fun report() = ""
    fun page() = ""
}

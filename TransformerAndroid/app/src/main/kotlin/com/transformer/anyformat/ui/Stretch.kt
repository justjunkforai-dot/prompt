package com.transformer.anyformat.ui

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory

/**
 * Lists stretch at their ends as everywhere on the phone, but never swallow a tap because of it.
 *
 * Compose takes every touch away from the buttons in a list for as long as the list says that it's still stretched. That takes a
 * moment after each quick swipe to an end, and when the stretch doesn't settle, nothing in the list answers any more.
 */
internal class LightStretch(private val usual: OverscrollFactory) : OverscrollFactory {
    override fun createOverscrollEffect(): OverscrollEffect = Light(usual.createOverscrollEffect())
    override fun equals(other: Any?) = other is LightStretch && other.usual == usual
    override fun hashCode() = usual.hashCode()

    private class Light(usual: OverscrollEffect) : OverscrollEffect by usual { override val isInProgress get() = false }
}

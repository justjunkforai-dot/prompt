package com.transformer.anyformat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import com.transformer.anyformat.core.Vault
import java.io.File

/** The bigger tools, each with a screen of its own. */
sealed interface Tool {
    val file: File? get() = null
    data class Cutting(override val file: File) : Tool
    data object Sending : Tool
    data class Editing(override val file: File) : Tool
    /** Its work outlives a visit to another app's files. */
    class Sorting(override val file: File) : Tool { val model = PagesModel(file) }
}

/** They cover the whole screen, because sheets would move away under a finger that drags something. */
@Composable fun ToolLayer() {
    val tool = Library.tool
    val last = remember { arrayOfNulls<Tool>(1) }
    if (tool != null) last[0] = tool
    val leave = { Library.tool = null }
    AnimatedVisibility(tool != null, enter = slideInVertically(Motion.snappy()) { it } + fadeIn(), exit = slideOutVertically(Motion.snappy()) { it } + fadeOut()) {
        val shown = last[0] ?: return@AnimatedVisibility
        BackHandler(onBack = leave)
        LaunchedEffect(Unit) { com.transformer.anyformat.music.Player.isOpen = false }
        // Nothing gets through to what's below.
        Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }) {
            Backdrop()
            CompositionLocalProvider(LocalBars provides WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()) {
                key(shown) {
                    when (shown) {
                        is Tool.Cutting -> CutScreen(shown.file, leave)
                        Tool.Sending -> SendScreen(leave)
                        is Tool.Editing -> EditScreen(shown.file, leave)
                        is Tool.Sorting -> {
                            DisposableEffect(Unit) { onDispose { if (Library.tool !== shown) shown.model.close() } }
                            if (Vault.holds(shown.file)) PrivateGate({ Library.tool === shown }) { PagesScreen(shown.model, leave) } else PagesScreen(shown.model, leave)
                        }
                    }
                }
            }
        }
    }
}

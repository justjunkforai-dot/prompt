@file:OptIn(ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.transformer.anyformat

import android.content.res.Configuration
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.LocalWindowExceptionHandlerFactory
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.Start
import com.transformer.anyformat.pc.Desk
import com.transformer.anyformat.pc.Keyboard
import com.transformer.anyformat.pc.Mend
import com.transformer.anyformat.pc.Shell
import com.transformer.anyformat.pc.Walk
import com.transformer.anyformat.ui.*
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    Mend.listen()
    // Somebody opened a file, and the app is here already: it has got it.
    if (!Shell.first(args)) return
    // While the app is built it runs once, so that Java can write down what it loads. Then it starts faster.
    val learns = System.getProperty("compose.aot.training-run") == "true"
    val walks = args.indexOf("--walk").takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
    App.isTested = learns || walks != null
    if (walks != null) { if ("--real" in args) System.setProperty("transformer.real", "true") else if (System.getProperty("transformer.samples") == null) System.setProperty("transformer.samples", "samples") }
    System.setProperty("compose.interop.blending", "true")
    java.awt.EventQueue.invokeAndWait { Thread.currentThread().run { if (contextClassLoader == null) contextClassLoader = App::class.java.classLoader }; Keyboard.begin(); App.start(); Start.everything() }
    val hides = "--hidden" in args
    application(exitProcessOnExit = false) {
        val place = remember { Place.kept() }
        val state = rememberWindowState(if (place.isBig) WindowPlacement.Maximized else WindowPlacement.Floating, position = place.at, size = place.size)
        val leave = { Place.keep(state.placement == WindowPlacement.Maximized); Prefs.save(); exitApplication() }
        // When something in it breaks, it's made anew.
        key(Mend.turn) { CompositionLocalProvider(LocalWindowExceptionHandlerFactory provides Mend) { Window({ Desk.close() }, state, visible = !hides || Mend.turn > 0, title = "Transformer", onPreviewKeyEvent = Keys::press) {
            remember { Mend.clear() }
            val own = window
            LaunchedEffect(Unit) {
                own.background = java.awt.Color(11, 12, 14)
                own.minimumSize = Dimension(720, 520)
                Place.window = own
                Desk.begin(own, leave); Mend.begin()
                if (!Shell.isThere) { Frame.window = own; Frame.close = { Desk.close() } }
                if (Mend.turn > 0) return@LaunchedEffect
                if (walks != null) Walk.start(own, walks) { code -> leave(); exitProcess(code) }
                if (learns) Walk.learn(own) { leave(); exitProcess(0) }
            }
            // Windows does this by itself, see ShellWindow. Everywhere else the window has to ask.
            if (!Shell.isThere) LaunchedEffect(Desk.isFull) { state.placement = if (Desk.isFull) WindowPlacement.Fullscreen else if (state.placement == WindowPlacement.Fullscreen) WindowPlacement.Floating else state.placement }
            CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides com.transformer.anyformat.ui.StaysWhenClicked) { Dressed { Root(); Mend.Trial() } }
        } } }
        key(Mend.turn) { CompositionLocalProvider(LocalWindowExceptionHandlerFactory provides Mend) { MiniPlayerWindow { content -> Dressed(content) } } }
    }
    // The windows have told where they were. Nobody waits for that to be written later.
    Prefs.save()
    exitProcess(0)
}

/** What a phone would tell its apps by itself: how large the window is, and how large things should be. Letters are a little smaller than in the hand, because there's a mouse. */
@Composable private fun Dressed(content: @Composable () -> Unit) {
    val screen = LocalDensity.current
    val density = Density(screen.density * Keys.zoom, 0.94f)
    val size = LocalWindowInfo.current.containerSize
    val room = remember(size, density) { Configuration((size.width / density.density).toInt(), (size.height / density.density).toInt()) }
    CompositionLocalProvider(LocalDensity provides density, LocalConfiguration provides room) { Keys.Typed(content) }
}

/** Where the window was the last time. */
private class Place(val at: WindowPosition, val size: DpSize, val isBig: Boolean) {
    companion object {
        var window: java.awt.Frame? = null
        private val screens get() = runCatching { GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration.bounds } }.getOrDefault(emptyList())
        fun kept(): Place {
            val old = Prefs.text("window")?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 5 }
            // The screen it was on may be gone.
            val screen = old?.let { screens.firstOrNull { it.contains(old[0] + old[2] / 2, old[1] + 20) } }
            if (old != null && screen != null) {
                // It may have become smaller: another screen, or everything on it is shown larger now. The window has to fit, with all its buttons.
                val wide = old[2].coerceIn(720, maxOf(720, screen.width)); val high = old[3].coerceIn(520, maxOf(520, screen.height - 48))
                val x = if (wide < old[2]) old[0].coerceIn(screen.x, maxOf(screen.x, screen.x + screen.width - wide)) else old[0]
                val y = if (high < old[3]) old[1].coerceIn(screen.y, maxOf(screen.y, screen.y + screen.height - 48 - high)) else old[1]
                return Place(WindowPosition(x.dp, y.dp), DpSize(wide.dp, high.dp), old[4] == 1)
            }
            val room = runCatching { GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }.getOrNull()
            val wide = minOf(1440, (room?.width ?: 1440) - 80).coerceAtLeast(720); val high = minOf(900, (room?.height ?: 900) - 60).coerceAtLeast(520)
            return Place(WindowPosition(androidx.compose.ui.Alignment.Center), DpSize(wide.dp, high.dp), false)
        }
        fun keep(isBig: Boolean) {
            val w = window ?: return
            // When it fills the screen, what counts is how big it was before.
            val old = Prefs.text("window")?.split(',')?.takeIf { it.size == 5 }
            Prefs.set("window", if (isBig && old != null) (old.take(4) + "1").joinToString(",") else if (isBig) "${w.x + 60},${w.y + 60},1440,900,1" else "${w.x},${w.y},${w.width},${w.height},0")
        }
    }
}

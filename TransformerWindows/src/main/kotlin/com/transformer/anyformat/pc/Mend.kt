@file:OptIn(ExperimentalComposeUiApi::class)

package com.transformer.anyformat.pc

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.window.DefaultWindowExceptionHandlerFactory
import androidx.compose.ui.window.WindowExceptionHandler
import androidx.compose.ui.window.WindowExceptionHandlerFactory
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.ui.Keys
import com.transformer.anyformat.ui.Library
import com.transformer.anyformat.ui.MiniWindow
import com.transformer.anyformat.ui.Palette
import com.transformer.anyformat.ui.Sheets
import java.awt.Component
import java.awt.Container
import java.awt.EventQueue
import java.awt.KeyboardFocusManager
import java.awt.Window
import java.io.File
import java.time.LocalDateTime
import java.util.WeakHashMap

/** A mistake in a single screen must not take the music along: the window is made anew, and everything that isn't drawn just goes on. Main thread only. */
object Mend : WindowExceptionHandlerFactory {
    /** Which window it is by now. */
    var turn by mutableIntStateOf(0); private set
    /** When something went wrong, in seconds. */
    private val times = ArrayList<Long>()
    private var isBroken = false

    override fun exceptionHandler(window: Window) = WindowExceptionHandler { e ->
        // What's broken goes on complaining until it's gone.
        if (isBroken) return@WindowExceptionHandler
        write(e)
        val now = System.nanoTime() / 1_000_000_000
        times.removeAll { now - it > 60 }; times += now
        // It can't be helped. Then the user should at least know why.
        if (times.size > 4) DefaultWindowExceptionHandlerFactory.exceptionHandler(window).onException(e)
        isBroken = true
        EventQueue.invokeLater { tidy(goHome = times.size > 1); turn++ }
    }
    /** Whatever lay over the page is the most likely reason. If it happens again, it's the page. */
    private fun tidy(goHome: Boolean) {
        Library.converting = null; Library.linking = null; Library.tool = null; Library.informing = null; Library.moving = null; Library.filing = null; Library.details = null
        Player.isOpen = false; MiniWindow.isOpen = false; if (Palette.isOpen) Palette.toggle()
        if (goHome) { Library.music = emptyList(); Library.path = emptyList(); Library.tab = Library.Tab.music }
    }
    /** Before anything of the new window is there: nothing that was counted in the old one is still open. */
    fun clear() { if (isBroken) { Sheets.open = 0; Sheets.menus = 0; Sheets.askers.clear(); Keys.forget() } }
    /** The new window is there. */
    fun begin() {
        if (!isBroken) return
        isBroken = false
        Player.say("Something went wrong here. The window is new, your music plays on.")
    }

    /** For the walk: so many mistakes on purpose. */
    var trials by mutableIntStateOf(0)
    @Composable fun Trial() { if (trials > 0) Layout { _, _ -> trials--; error("a mistake on purpose") } }

    val file: File get() = File(Places.own, "problems.txt")
    /** For whoever has to find out what it was. Only the last ones are kept. */
    fun write(e: Throwable) {
        e.printStackTrace()
        runCatching {
            val old = file.takeIf { it.isFile }?.readText().orEmpty().split("\n\n\n").filter { it.isNotBlank() }.takeLast(19)
            file.writeText((old + "${LocalDateTime.now().withNano(0)}\n${e.stackTraceToString().trim().lines().take(60).joinToString("\n")}").joinToString("\n\n\n"))
        }
    }
    /** Mistakes outside of the windows. Java only prints them, and nobody would ever hear of them. */
    fun listen() = Thread.setDefaultUncaughtExceptionHandler { _, e -> if (e !is ThreadDeath) write(e) }
}

/** What somebody types belongs to the app. Sometimes Windows gives the keyboard to the bare frame around it, and there every key would be lost. */
internal object Keyboard {
    private val last = WeakHashMap<Window, java.lang.ref.WeakReference<Component>>()
    fun begin() {
        val who = KeyboardFocusManager.getCurrentKeyboardFocusManager()
        who.addPropertyChangeListener("focusOwner") { e ->
            val now = e.newValue as? Component ?: return@addPropertyChangeListener
            if (now !is Window) { javax.swing.SwingUtilities.getWindowAncestor(now)?.let { last[it] = java.lang.ref.WeakReference(now) }; return@addPropertyChangeListener }
            EventQueue.invokeLater { if (who.focusOwner === now) place(now)?.requestFocusInWindow() }
        }
        // What's typed in the moment before that isn't lost either.
        who.addKeyEventDispatcher { e -> val to = (e.component as? Window)?.let(::place); if (to != null) who.redispatchEvent(to, e); to != null }
    }
    private fun Component.isFit() = isShowing && isEnabled && isFocusable
    private fun place(window: Window): Component? = last[window]?.get()?.takeIf { it.isFit() && javax.swing.SwingUtilities.getWindowAncestor(it) === window } ?: search(window)
    private fun search(from: Container): Component? {
        for (one in from.components) { if (one.isFit() && one.keyListeners.isNotEmpty()) return one; if (one is Container) search(one)?.let { return it } }
        return null
    }
}

package com.transformer.anyformat.pc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.awt.Frame
import java.awt.Window
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.awt.image.BufferedImage
import java.util.WeakHashMap

/** A window as Windows sees it. There's one for each window of Java: ask [of]. Main thread only. */
class ShellWindow private constructor(private val window: Window) {
    /** Windows' own number for it. 0 as long as it isn't there. */
    val handle: Long get() { if (known == 0L && window.isDisplayable) known = ShellNative.ask(0L) { handle(window) }; return known }
    private var known = 0L
    private inline fun <T> ask(other: T, work: ShellNative.(Long) -> T): T { val h = handle; return if (h == 0L) other else ShellNative.ask(other) { work(h) } }

    /** Pictures a second of the screen the window is on: 60, 144, 239.76… Follows the window. */
    var rate by mutableDoubleStateOf(60.0); private set
    var isFull by mutableStateOf(false); private set
    var isMaximized by mutableStateOf(false); private set
    /** It's the one the user works with. */
    var isActive by mutableStateOf(window.isActive); private set
    /** Whether Windows shows its background through the window, see [dress]. */
    var hasBackdrop by mutableStateOf(false); private set

    init {
        window.addWindowStateListener { isMaximized = it.newState and Frame.MAXIMIZED_BOTH == Frame.MAXIMIZED_BOTH }
        window.addWindowListener(object : WindowAdapter() {
            override fun windowActivated(e: WindowEvent) { isActive = true }
            override fun windowDeactivated(e: WindowEvent) { isActive = false }
            override fun windowClosed(e: WindowEvent) { all.remove(window) }
        })
        look()
    }
    private fun look() { rate = ask(60.0) { refreshRate(it) }.takeIf { it > 1 } ?: 60.0 }

    enum class Backdrop { None, /** The wallpaper, blurred and calm. */ Mica, /** What's behind the window, blurred. */ Acrylic, Tabs }
    /** Edge, corners and background. Windows 10 knows only [dark]; what it doesn't know it leaves out. Colours are 0xRRGGBB, null for Windows' own. */
    fun dress(dark: Boolean = true, border: Int? = null, backdrop: Backdrop = Backdrop.None, round: Boolean = true) {
        val wish = if (backdrop != Backdrop.None && Shell.looks.seesThrough) backdrop.ordinal + 1 else 1
        hasBackdrop = ask(0) { frame(it, dark, border ?: -1, -1, -1, if (round) 2 else 1, wish) } and 4 != 0 && wish > 1
    }

    // The title bar that the app draws itself, see ShellBar. All in real dots of the screen.
    internal val bar by lazy { ShellBar(this) }
    /** What Windows was told last: four numbers for each area, then the height. */
    internal var areas: List<Int>? = null; private set
    internal fun bar(height: Int, buttons: List<java.awt.Rectangle?>, holes: List<java.awt.Rectangle>, resizable: Boolean) {
        val places = (buttons + holes).flatMap { r -> if (r == null) listOf(0, 0, 0, 0) else listOf(r.x, r.y, r.x + r.width, r.y + r.height) }
        val all = places + height + (if (resizable) 1 else 0)
        if (all == areas || handle == 0L) return
        areas = all; ask(Unit) { titleBar(it, height, places.toIntArray(), resizable) }
    }

    /** The whole screen, and back to where it was. Others screens stay as they are. */
    fun fill(on: Boolean) { if (on == isFull) return; ask(Unit) { fullScreen(it, on); taskFullScreen(it, on) }; isFull = on }
    fun minimize() = ask(Unit) { windowDo(it, 1) }
    fun maximize() = ask(Unit) { windowDo(it, if (isMaximized) 0 else 2) }
    fun close() = ask(Unit) { windowDo(it, 5) }
    /** It draws like every other window, but nobody sees it. */
    internal fun vanish() = ask(Unit) { windowDo(it, 6) }
    /** Move, size, close…: what a right click on the title bar or on the icon in it opens. */
    fun menu() = ask(Unit) { windowDo(it, 3) }
    /** While the button of the mouse is down: Windows takes the window along, with snapping and everything. False: it can't. */
    fun grab(): Boolean = ask(false) { grab(it) }
    /** Also out of the taskbar. After a click on something of Windows it's allowed; otherwise Windows may only let the taskbar blink. */
    fun toFront() = ask(Unit) { windowDo(it, 4) }
    val isInFront: Boolean get() = ask(window.isActive) { isInFront(it) }
    /** The taskbar blinks until somebody looks. */
    fun attention() = ask(Unit) { attention(it) }
    fun stayOnTop(on: Boolean) = ask(Unit) { alwaysOnTop(it, on) }
    /** Nothing of it is on screenshots, recordings and shared screens. */
    fun hideFromPictures(on: Boolean) = ask(Unit) { secretWindow(it, on) }

    // The button in the taskbar.

    /** One of up to seven buttons under the small picture of the window. */
    class Thumb(val symbol: Symbol, val tip: String, val isEnabled: Boolean = true, val click: () -> Unit)
    private var thumbs = emptyList<Thumb>()
    private var shownThumbs: Any? = null
    fun thumbs(all: List<Thumb>) {
        thumbs = all.take(7)
        val now = thumbs.map { Triple(it.symbol, it.tip, it.isEnabled) } to Shell.looks.hasDarkTaskbar
        if (now == shownThumbs) return
        shownThumbs = now; val size = ShellIcons.small
        ask(Unit) { h -> thumbs(h, Array(thumbs.size) { ShellIcons.draw(thumbs[it].symbol, size).dots() }, size, thumbs.map { it.tip }.raw, IntArray(thumbs.size) { if (thumbs[it].isEnabled) 0 else 1 }) }
    }
    enum class Progress(internal val state: Int) { None(0), /** It works, nobody knows how long. */ Busy(1), Works(2), Failed(4), Rests(8) }
    private var shownPart: Pair<Progress, Int>? = null
    /** On the button in the taskbar. Can be called as often as one likes. */
    fun progress(kind: Progress, part: Double = 0.0) {
        val now = kind to (part.coerceIn(0.0, 1.0) * 200).toInt()
        if (now == shownPart) return
        shownPart = now; ask(Unit) { taskProgress(it, kind.state, part) }
    }
    /** A little picture on the button in the taskbar. [says] is for people who can't see it. */
    fun badge(symbol: Symbol?, says: String = "", colour: Int = 0xFF1DB954.toInt()) = ask(Unit) { h -> val size = ShellIcons.small; taskBadge(h, symbol?.let { ShellIcons.badge(it, size, colour).dots() }, size, says.raw) }

    companion object {
        private val all = WeakHashMap<Window, ShellWindow>()
        fun of(window: Window): ShellWindow = all.getOrPut(window) { ShellWindow(window) }
        /** The window that dialogs belong to. */
        internal fun handleOf(window: Window?): Long = (window ?: java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow)?.let { of(it).handle } ?: 0
        internal fun lookAgain() { for (w in all.values.toList()) { w.look(); if (w.thumbs.isNotEmpty()) w.thumbs(w.thumbs) } }
        init {
            ShellNative.listen { e ->
                when (e.kind) {
                    ShellNative.WINDOW_MOVED -> all.values.firstOrNull { it.known == e.a }?.look()
                    ShellNative.BAR_BUTTON -> all.values.firstOrNull { it.known == e.a }?.bar?.touched(e.b.toInt())
                    ShellNative.THUMB -> all.values.firstOrNull { it.known == e.b }?.thumbs?.getOrNull(e.a.toInt())?.click?.invoke()
                }
            }
        }
    }
}

/** What the small buttons and badges show. */
enum class Symbol { Previous, Play, Pause, Next, Like, Liked, Search, Paste, Done, Problem, Arrow, Music }

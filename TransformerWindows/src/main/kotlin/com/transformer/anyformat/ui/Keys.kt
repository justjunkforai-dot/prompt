package com.transformer.anyformat.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.*
import com.transformer.anyformat.core.FileKind
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.pc.Back
import com.transformer.anyformat.pc.Desk

/** Everything can be done without the mouse. */
object Keys {
    /** Somebody goes from button to button with Tab or the arrows. Then one sees which one it is. */
    var isWalking by mutableStateOf(false)
    /** The last thing that happened was a click, not a key. */
    var byMouse = false
    /** How many fields are being typed into. There the letters are letters, see [Typed]. */
    var typing by mutableIntStateOf(0); private set
    /** Every field in here says by itself when somebody types into it: it asks the system for letters then. */
    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    @androidx.compose.runtime.Composable fun Typed(content: @androidx.compose.runtime.Composable () -> Unit) {
        val focus = androidx.compose.ui.platform.LocalFocusManager.current
        androidx.compose.ui.platform.InterceptPlatformTextInput({ field, next ->
            typing++; leaveField = { focus.clearFocus() }
            try { next.startInputMethod(field) } finally { typing-- }
        }, content)
    }
    internal var leaveField = {}; private set
    /** The window is new, and whatever was typed into is gone. */
    internal fun forget() { typing = 0; isWalking = false; documents = 0 }
    var showsAll by mutableStateOf(false)

    class Line(val keys: String, val does: String)
    val all = listOf(
        "Playing" to listOf(Line("Space", "Play or pause"), Line("Ctrl  →", "Next song"), Line("Ctrl  ←", "Previous song"), Line("→", "5 seconds on"), Line("←", "5 seconds back"), Line("Ctrl  ↑", "Louder"), Line("Ctrl  ↓", "Quieter"), Line("M", "Silence"), Line("S", "Shuffle"), Line("R", "Repeat"), Line("L", "Like this song")),
        "Looking" to listOf(Line("Ctrl  K", "Find or do anything"), Line("F", "Big player"), Line("F11", "Whole screen"), Line("Y", "Lyrics"), Line("Q", "Queue"), Line("Ctrl  M", "Mini player"), Line("Ctrl  B", "Sidebar"), Line("Alt  ←", "Back"), Line("Alt  →", "Forward"), Line("Ctrl  +", "Everything bigger"), Line("Ctrl  −", "Everything smaller")),
        "Songs in a list" to listOf(Line("Ctrl  Click", "Pick one more"), Line("Shift  Click", "Pick everything up to there"), Line("Ctrl  A", "Pick all of them"), Line("Enter", "Play what's picked"), Line("Del", "Take it out of the list")),
        "Files" to listOf(Line("Ctrl  O", "Add files"), Line("Ctrl  V", "Get what a copied link leads to"), Line("Ctrl  1", "Music"), Line("Ctrl  2", "Files"), Line("Ctrl  ,", "Settings"), Line("F1", "These keys")),
    )

    /** Open documents look for words in themselves when Ctrl and F are pressed. */
    var documents = 0

    /** How big everything is. */
    var zoom by mutableStateOf(Prefs.double("zoom", 1.0).toFloat()); private set
    fun zoomBy(steps: Int) { zoom = if (steps == 0) 1f else (zoom + steps * 0.05f).coerceIn(0.7f, 1.6f); Prefs.set("zoom", zoom.toDouble()); Player.say("${(zoom * 100).toInt()} %") }

    /** The list in front, when its songs can be picked. */
    private val picking get() = SongPicking.now?.takeIf { Library.tab == Library.Tab.music && !Player.isOpen && it.songs.isNotEmpty() }

    fun louder(by: Float) { Loud.set(Loud.level + by) }

    private val held = Repeats()
    /** True when it was meant for the app. Comes before whatever has the focus. */
    fun press(event: KeyEvent): Boolean {
        val again = held.again(event.key, event.type, System.nanoTime())
        if (event.type != KeyEventType.KeyDown) return false
        byMouse = false
        val key = event.key
        // AltGr writes a letter on many keyboards, and Windows calls it Ctrl and Alt.
        if (typing > 0 && event.isCtrlPressed && event.isAltPressed) return false
        if (key == Key.Tab) { isWalking = true; return false }
        val ctrl = event.isCtrlPressed; val alt = event.isAltPressed; val shift = event.isShiftPressed
        when {
            key == Key.F11 -> { if (!again) Desk.isFull = !Desk.isFull; return true }
            key == Key.F1 -> { showsAll = true; return true }
            // Under something that's open, nobody would see it.
            ctrl && (key == Key.K || key == Key.F && documents == 0) && !(alt || shift) -> { if (!again && (Palette.isOpen || Sheets.wants == 0 && Library.tool == null)) Palette.toggle(); return true }
        }
        val isBusy = Sheets.wants > 0 || Palette.isOpen || Library.tool != null
        if (key == Key.Escape && !isBusy) {
            if (again) return true
            // First out of the field, then back.
            if (typing > 0) { leaveField(); return true }
            if (SongDrag.tune != null) SongDrag.end(false) else if (Player.isOpen) { if (Desk.isFull) Desk.isFull = false; Player.isOpen = false } else if (Desk.isFull) Desk.isFull = false else if (!Back.go()) return false
            return true
        }
        if (isBusy) return false
        if (alt) return when (key) { Key.DirectionLeft -> { Trail.back(); true }; Key.DirectionRight -> { Trail.forward(); true }; else -> false }
        // What's being looked at turns its own pages.
        if (isForFile(key, ctrl)) return again && documents == 0 && (key == Key.Spacebar || key == Key.K || key == Key.F)
        if (again && ctrl && (key in onceWithCtrl || typing == 0 && key in onceOutside)) return true
        if (ctrl) return when (key) {
            Key.Equals, Key.Plus, Key.NumPadAdd -> { zoomBy(1); true }
            Key.Minus, Key.NumPadSubtract -> { zoomBy(-1); true }
            Key.Zero, Key.NumPad0 -> { zoomBy(0); true }
            Key.One -> { Player.isOpen = false; Library.tab = Library.Tab.music; true }
            Key.Two -> { Player.isOpen = false; Library.tab = Library.Tab.files; true }
            Key.B -> { SideBar.toggle(); true }
            Key.M -> { MiniWindow.isOpen = !MiniWindow.isOpen; true }
            Key.Comma -> { Settings.isOpen = true; true }
            Key.O -> { Library.tab = Library.Tab.files; Player.isOpen = false; Pick.files { Library.add(it) }; true }
            else -> if (typing > 0) false else when (key) {
                Key.A -> picking?.let { it.all(); true } == true
                Key.DirectionRight -> { Player.next(); true }
                Key.DirectionLeft -> { Player.previous(); true }
                Key.DirectionUp -> { louder(0.05f); true }
                Key.DirectionDown -> { louder(-0.05f); true }
                Key.V -> { if (Doors.clipboard().startsWith("http", true)) { Player.isOpen = false; Doors.open(Doors.Way.Paste); true } else false }
                else -> false
            }
        }
        if (typing > 0) return false
        picking?.takeIf { it.isOn && it.picked.isNotEmpty() }?.let { on ->
            if (key == Key.Delete && on.remover != null) { on.remove(); return true }
            if ((key == Key.Enter || key == Key.NumPadEnter) && !isWalking) { val chosen = on.chosen(on.songs); on.stop(); Player.play(chosen); return true }
        }
        return plays(key, shift, again)
    }
    /** These turn something on and off, or open it. Held down, they'd do that thirty times a second. */
    private val once = setOf(Key.Spacebar, Key.M, Key.S, Key.R, Key.L, Key.F, Key.Y, Key.Q)
    private val onceWithCtrl = setOf(Key.B, Key.M, Key.O)
    /** In a field these move the cursor and insert text, as often as they come. */
    private val onceOutside = setOf(Key.DirectionLeft, Key.DirectionRight, Key.V)
    private val zooming = setOf(Key.Equals, Key.Plus, Key.NumPadAdd, Key.Minus, Key.NumPadSubtract, Key.Zero, Key.NumPad0)
    private val playing = setOf(Key.Spacebar, Key.K, Key.J, Key.L, Key.F, Key.DirectionLeft, Key.DirectionRight)
    /** The picture, the film or the document that's open wants this key for itself. */
    private fun isForFile(key: Key, ctrl: Boolean): Boolean {
        if (Library.tab != Library.Tab.files || Player.isOpen || typing > 0) return false
        if (documents > 0) return if (ctrl) key in zooming else key == Key.Spacebar
        if (ctrl || key !in playing) return false
        val file = Library.path.lastOrNull()?.takeIf { !it.isDirectory } ?: return false
        return when (FileKind.byName(file.name)) { FileKind.IMAGE -> key == Key.DirectionLeft || key == Key.DirectionRight; FileKind.VIDEO, FileKind.AUDIO -> true; else -> false }
    }

    /** The mini player only knows the music. Everything else would happen in a window that's somewhere else. */
    fun pressInMini(event: KeyEvent): Boolean {
        val again = held.again(event.key, event.type, System.nanoTime())
        if (event.type != KeyEventType.KeyDown || event.isAltPressed) return false
        byMouse = false
        if (event.key == Key.Tab) { isWalking = true; return false }
        if (!event.isCtrlPressed) return plays(event.key, event.isShiftPressed, again, isMini = true)
        if (again && (event.key == Key.M || event.key in onceOutside)) return true
        when (event.key) { Key.M -> MiniWindow.isOpen = false; Key.DirectionRight -> Player.next(); Key.DirectionLeft -> Player.previous(); Key.DirectionUp -> louder(0.05f); Key.DirectionDown -> louder(-0.05f); else -> return false }
        return true
    }

    private fun plays(key: Key, shift: Boolean, again: Boolean, isMini: Boolean = false): Boolean {
        val tune = Player.tune
        if (again && key in once && (key != Key.Spacebar || tune != null && !isWalking)) return true
        when (key) {
            Key.Spacebar -> if (tune != null && !isWalking) Player.toggle() else return false
            Key.DirectionRight -> if (tune != null) Player.seek(Player.now + if (shift) 15 else 5) else return false
            Key.DirectionLeft -> if (tune != null) Player.seek(Player.now - if (shift) 15 else 5) else return false
            Key.M -> Loud.silence()
            Key.S -> Player.toggleShuffle()
            Key.R -> Player.repeats = Player.repeats.next
            Key.L -> if (tune != null) { MusicStore.toggleLike(tune); if (MusicStore.likes(tune)) CardState.hearts++ } else return false
            Key.F, Key.Y, Key.Q -> if (isMini) return false else when (key) {
            Key.F -> if (tune != null) Player.isOpen = !Player.isOpen else return false
            Key.Y -> SidePanel.turn(SidePanel.Kind.lyrics)
            else -> SidePanel.turn(SidePanel.Kind.queue)
            }
            else -> return false
        }
        return true
    }
}

/** Tells whether a key only comes again because it's held down: Java says "down" every time, and "up" once. */
internal class Repeats {
    private var key: Key? = null
    private var at = 0L
    /** [now] in nanoseconds. */
    fun again(key: Key, type: KeyEventType, now: Long): Boolean {
        if (type == KeyEventType.KeyUp) { if (key == this.key) this.key = null; return false }
        if (type != KeyEventType.KeyDown) return false
        // Another window may have got the "up". Windows waits a second at most before a key comes again, so what comes later was pressed anew.
        val again = key == this.key && now - at < 1_200_000_000
        this.key = key; at = now
        return again
    }
}

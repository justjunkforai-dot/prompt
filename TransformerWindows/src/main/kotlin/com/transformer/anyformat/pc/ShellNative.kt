package com.transformer.anyformat.pc

import java.util.concurrent.CopyOnWriteArrayList
import javax.swing.SwingUtilities

/** The other side of shell.dll, see native/shell. Texts and paths travel as UTF-8. Only the Shell… files call this, and only when [isThere]. */
internal object ShellNative {
    /** What went wrong while loading it, for the report of problems. */
    var problem: String? = null; private set
    /** On other systems than Windows there is none, and then every function of the Shell… files does nothing. */
    val isThere: Boolean by lazy {
        Places.isWindows && System.getProperty("transformer.shell") != "off" && runCatching { System.loadLibrary("shell") }.onFailure { problem = it.message ?: "$it" }.isSuccess
    }
    /** Runs it if there's a Windows that can, and otherwise answers with [other]. */
    inline fun <T> ask(other: T, work: ShellNative.() -> T): T = if (isThere) runCatching { work() }.getOrElse { problem = it.toString(); other } else other

    /** Things that happen, as in common.h. */
    const val ARGUMENTS = 1; const val QUIT = 2; const val SETTINGS = 3; const val SCREENS = 4; const val POWER = 5; const val DRIVES = 6; const val CLIPBOARD = 7; const val SESSION_END = 8
    const val MEDIA_BUTTON = 20; const val MEDIA_SEEK = 21; const val MEDIA_SHUFFLE = 22; const val MEDIA_REPEAT = 23; const val MEDIA_SPEED = 24
    const val THUMB = 30; const val TRAY = 31; const val TRAY_MENU = 32; const val TOAST = 33
    const val VOLUME = 40; const val DEVICES = 41; const val WINDOW_MOVED = 50; const val BAR_BUTTON = 51

    class Event(val kind: Int, val text: String, val a: Long, val b: Long)
    private val ears = CopyOnWriteArrayList<(Event) -> Unit>()
    /** Calls [ear] on the thread for windows for everything that happens from now on. */
    fun listen(ear: (Event) -> Unit) { ears += ear }
    /** Windows calls this, on threads of its own. */
    @JvmStatic fun event(kind: Int, text: ByteArray, a: Long, b: Long) {
        // A thread of Windows doesn't know where the app's own files are. If it was the first to speak, Java's thread for windows would learn from it, and then the app's letters weren't found.
        Thread.currentThread().run { if (contextClassLoader == null) contextClassLoader = ShellNative::class.java.classLoader }
        val e = Event(kind, String(text), a, b); SwingUtilities.invokeLater { for (ear in ears) runCatching { ear(e) }.onFailure { it.printStackTrace() } }
    }

    external fun first(arguments: Array<ByteArray>, alone: Boolean): Boolean
    external fun processOfListener(): Int
    external fun identity(id: ByteArray)
    external fun registerIdentity(name: ByteArray, picture: ByteArray)
    external fun program(): ByteArray
    external fun windowsBuild(): Int
    external fun explorerMenu(on: Boolean, label: ByteArray)
    external fun hasExplorerMenu(): Boolean
    external fun openWith(on: Boolean, endings: Array<ByteArray>)
    external fun startWithWindows(on: Boolean)
    external fun startsWithWindows(): Boolean
    external fun busyScreen(): Int
    external fun power(): Long
    external fun looks(): Long
    external fun awake(screen: Boolean, work: Boolean)

    external fun handle(window: java.awt.Component): Long
    external fun titleBar(window: Long, height: Int, areas: IntArray, resizable: Boolean)
    external fun frame(window: Long, dark: Boolean, border: Int, caption: Int, letters: Int, corners: Int, backdrop: Int): Int
    external fun fullScreen(window: Long, on: Boolean)
    external fun isFullScreen(window: Long): Boolean
    external fun windowDo(window: Long, what: Int)
    external fun grab(window: Long): Boolean
    external fun isInFront(window: Long): Boolean
    external fun attention(window: Long)
    external fun alwaysOnTop(window: Long, on: Boolean)
    external fun secretWindow(window: Long, on: Boolean)
    external fun refreshRate(window: Long): Double

    external fun hasMedia(): Boolean
    external fun mediaSong(title: ByteArray, artist: ByteArray, album: ByteArray, cover: ByteArray?, previous: Boolean, next: Boolean)
    external fun mediaState(state: Int, position: Long, duration: Long, speed: Double, shuffle: Boolean, repeat: Int)
    external fun mediaGone()

    external fun thumbs(window: Long, icons: Array<IntArray>, size: Int, tips: Array<ByteArray>, flags: IntArray)
    external fun taskProgress(window: Long, state: Int, part: Double)
    external fun taskBadge(window: Long, dots: IntArray?, size: Int, says: ByteArray)
    external fun taskFullScreen(window: Long, on: Boolean)
    external fun darkTaskbar(): Boolean
    external fun jumpList(id: ByteArray, tasks: Array<ByteArray>, group: ByteArray, entries: Array<ByteArray>): Boolean
    external fun trayShow(dots: IntArray, size: Int, tip: ByteArray): Boolean
    external fun trayHide()
    external fun trayMenu(words: Array<ByteArray>, flags: IntArray)
    external fun toast(app: ByteArray, tag: ByteArray, xml: ByteArray): Boolean
    external fun toastsAway(app: ByteArray, tag: ByteArray)
    external fun balloon(title: ByteArray, body: ByteArray): Boolean

    external fun dialog(owner: Long, kind: Int, title: ByteArray, button: ByteArray, filters: Array<ByteArray>, name: ByteArray, folder: ByteArray): Array<ByteArray>
    external fun reveal(paths: Array<ByteArray>): Boolean
    external fun openFile(owner: Long, path: ByteArray, sure: Boolean): Int
    external fun openFileWith(owner: Long, path: ByteArray): Boolean
    external fun openLink(link: ByteArray): Boolean
    external fun fromInternet(path: ByteArray, address: ByteArray): Boolean
    external fun recycle(owner: Long, paths: Array<ByteArray>): Array<ByteArray>
    external fun dragOut(window: Long, paths: Array<ByteArray>, dots: IntArray?, width: Int, x: Int, y: Int): Int
    external fun copyFiles(paths: Array<ByteArray>, move: Boolean): Boolean
    external fun copyText(what: ByteArray, secret: Boolean): Boolean
    external fun copyPicture(file: ByteArray, dots: IntArray, width: Int): Boolean
    external fun clipboardHas(): Int
    external fun pasteFiles(): Array<ByteArray>
    external fun pasteText(): ByteArray
    external fun pastePicture(): ByteArray
    external fun thumbnail(path: ByteArray, size: Int, only: Boolean): IntArray?
    external fun folder(which: Int): ByteArray?
    external fun drives(): Array<ByteArray>
    external fun share(window: Long, title: ByteArray, paths: Array<ByteArray>, words: ByteArray): Boolean

    external fun volume(): Double
    external fun setVolume(to: Double)
    external fun mute(on: Boolean)
    external fun outputs(): Array<ByteArray>
    external fun rumble(low: Double, high: Double): Int
    external fun protect(what: ByteArray, extra: ByteArray): ByteArray?
    external fun unprotect(what: ByteArray, extra: ByteArray): ByteArray?
    external fun helloState(): Int
    external fun hello(window: Long, why: ByteArray): Int
    external fun languageOf(words: ByteArray): ByteArray?
    external fun voices(): Array<ByteArray>
    external fun speak(words: ByteArray, language: ByteArray, voice: ByteArray, speed: Double, path: ByteArray): Boolean
    external fun readingLanguages(): Array<ByteArray>
    external fun readPicture(dots: IntArray, width: Int, language: ByteArray): Array<ByteArray>?
    external fun canScan(): Boolean
    external fun scan(owner: Long, folder: ByteArray): Array<ByteArray>
}
internal val String.raw: ByteArray get() = encodeToByteArray()
internal val Iterable<String>.raw: Array<ByteArray> get() = map { it.encodeToByteArray() }.toTypedArray()
internal fun Array<ByteArray>.rows(): List<List<String>> = map { String(it).split('\t') }
internal fun java.awt.image.BufferedImage.dots(): IntArray = getRGB(0, 0, width, height, null, 0, width)

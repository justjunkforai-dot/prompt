package com.transformer.anyformat.pc

import java.awt.Window
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Files as Explorer knows them. What can take a while is suspended and works elsewhere; everything else is quick enough for the main thread. */
object ShellFiles {
    private suspend fun <T> away(other: T, work: suspend ShellNative.() -> T): T = withContext(Dispatchers.IO) { ShellNative.ask(other) { work() } }

    // MARK: Dialogs

    /** What one can choose from: "Pictures" to listOf("png", "jpg"). */
    private fun filters(kinds: List<Pair<String, List<String>>>) = kinds.flatMap { (name, endings) -> listOf(name, if (endings.isEmpty()) "*.*" else endings.joinToString(";") { "*.$it" }) }.raw
    private suspend fun dialog(window: Window?, kind: Int, title: String, button: String, kinds: List<Pair<String, List<String>>>, name: String, folder: File?): List<File> {
        val owner = ShellWindow.handleOf(window)
        return away(emptyList()) { dialog(owner, kind, title.raw, button.raw, filters(kinds), name.raw, (folder?.path ?: "").raw).map { File(String(it)) } }
    }
    /** Nothing: somebody changed their mind. Without a [folder] Windows takes the last one. */
    suspend fun choose(window: Window?, title: String, kinds: List<Pair<String, List<String>>> = emptyList(), several: Boolean = true, folder: File? = null, button: String = ""): List<File> = dialog(window, if (several) 1 else 0, title, button, kinds, "", folder)
    /** Where to save it, under the name that somebody typed. Windows has already asked whether a file that's there may be replaced. */
    suspend fun save(window: Window?, title: String, name: String, kinds: List<Pair<String, List<String>>> = emptyList(), folder: File? = null, button: String = ""): File? = dialog(window, 2, title, button, kinds, name, folder).firstOrNull()
    suspend fun chooseFolder(window: Window?, title: String, folder: File? = null, button: String = ""): File? = dialog(window, 3, title, button, emptyList(), "", folder).firstOrNull()

    // MARK: Open and show

    /** Explorer opens with these files marked. */
    suspend fun show(files: List<File>): Boolean = away(false) { reveal(files.map { it.absolutePath }.raw) }
    enum class Opened { Done, Failed, /** It's a program or a script: ask first, and then call it again with "sure". */ Asks, /** No app on this PC knows this kind. */ Unknown }
    /** With the app that Windows has for it. */
    suspend fun open(file: File, window: Window? = null, isSure: Boolean = false): Opened { val owner = ShellWindow.handleOf(window); return away(Opened.Failed) { Opened.entries[openFile(owner, file.absolutePath.raw, isSure)] } }
    /** "Open with…" */
    suspend fun openWith(file: File, window: Window? = null): Boolean { val owner = ShellWindow.handleOf(window); return away(false) { openFileWith(owner, file.absolutePath.raw) } }
    /** Websites, mail addresses and pages of Windows' settings ("ms-settings:sound"). Anything else is refused. */
    fun browse(link: String) { if (Shell.isThere) Thread({ ShellNative.ask(false) { openLink(link.raw) } }, "browse").apply { isDaemon = true }.start() }
    /** Notes down that it came out of the internet, as browsers do. Windows then warns before it starts a program. */
    fun mark(file: File, address: String = ""): Boolean = ShellNative.ask(false) { fromInternet(file.absolutePath.raw, address.raw) }
    /** Into the recycle bin. Returns what is still there: Windows would have had to delete it for good, or somebody is using it. */
    suspend fun recycle(files: List<File>, window: Window? = null): List<File> { val owner = ShellWindow.handleOf(window); return away(files) { recycle(owner, files.map { it.absolutePath }.raw).map { File(String(it)) } } }
    /** Windows' own window for sharing: people nearby, mail, other apps. False: it doesn't want to. */
    suspend fun share(window: Window, title: String, files: List<File>, text: String = ""): Boolean { val h = ShellWindow.of(window).handle; return away(false) { h != 0L && share(h, title.raw, files.map { it.absolutePath }.raw, text.raw) } }

    // MARK: Dragging out of the window

    enum class Dropped { Nowhere, Copied, Moved, Linked }
    /**
     * Call it while the button of the mouse is down, as soon as somebody pulls. It lasts until they let go. [picture] hangs on the mouse, which holds it at ([x], [y]).
     * What comes in from other programs is Compose's own business (dragAndDropTarget).
     */
    suspend fun drag(window: Window, files: List<File>, picture: BufferedImage? = null, x: Int = 24, y: Int = 24): Dropped {
        val h = ShellWindow.of(window).handle
        return away(Dropped.Nowhere) { when (dragOut(h, files.map { it.absolutePath }.raw, picture?.dots(), picture?.width ?: 0, x, y)) { 1 -> Dropped.Copied; 2 -> Dropped.Moved; 4 -> Dropped.Linked; else -> Dropped.Nowhere } }
    }

    // MARK: Pictures, folders, drives

    /** What Explorer shows for a file. [isReal]: nothing when Windows only knows the symbol of its kind. Not on the main thread. */
    fun thumbnail(file: File, size: Int, isReal: Boolean = true): BufferedImage? = ShellNative.ask(null) { thumbnail(file.absolutePath.raw, size, isReal) }?.takeIf { it.size > 1 && it[0] > 0 }?.let { d -> BufferedImage(d[0], (d.size - 1) / d[0], BufferedImage.TYPE_INT_ARGB).apply { setRGB(0, 0, width, height, d, 1, width) } }
    enum class Folder { Downloads, Pictures, Music, Videos, Documents, Desktop }
    /** Where it really is, also after OneDrive or the user has moved it. */
    fun folder(which: Folder): File? = ShellNative.ask(null) { folder(which.ordinal)?.let { File(String(it)) } }
    class Drive(val root: File, val name: String, val kind: Kind, val free: Long, val size: Long) { enum class Kind { Unknown, None, Removable, Fixed, Network, Disc, Memory } }
    /** Network drives that don't answer can take seconds. */
    suspend fun drives(): List<Drive> = away(emptyList()) { drives().rows().filter { it.size >= 5 }.map { (root, name, kind, free, size) -> Drive(File(root), name.ifBlank { if (kind == "2") "USB drive" else if (kind == "5") "Disc" else "Local disk" }, Drive.Kind.entries.getOrElse(kind.toInt()) { Drive.Kind.Unknown }, free.toLong(), size.toLong()) } }
}

/** The clipboard. Main thread. */
object ShellClipboard {
    /** Somebody has copied something, here or elsewhere. */
    var onChange: (() -> Unit)? = null
    val hasFiles: Boolean get() = has(1); val hasPicture: Boolean get() = has(2); val hasText: Boolean get() = has(4)
    private fun has(bit: Int) = ShellNative.ask(0) { clipboardHas() } and bit != 0
    /** Ctrl+V in Explorer puts them there. */
    fun copy(files: List<File>, moves: Boolean = false): Boolean = ShellNative.ask(false) { copyFiles(files.map { it.absolutePath }.raw, moves) }
    /** A [isSecret] one stays out of the clipboard's history and doesn't travel to other PCs. */
    fun copy(text: String, isSecret: Boolean = false): Boolean = ShellNative.ask(false) { copyText(text.raw, isSecret) }
    fun copy(picture: BufferedImage): Boolean = ShellNative.ask(false) { copyPicture(ByteArrayOutputStream().also { ImageIO.write(picture, "png", it) }.toByteArray(), picture.dots(), picture.width) }
    fun files(): List<File> = ShellNative.ask(emptyList()) { pasteFiles().map { File(String(it)) } }
    fun text(): String? = ShellNative.ask(null) { if (hasText) String(pasteText()) else null }
    /** A whole PNG or BMP file. */
    fun picture(): ByteArray? = ShellNative.ask(null) { pastePicture() }?.takeIf { it.isNotEmpty() }
    init { ShellNative.listen { if (it.kind == ShellNative.CLIPBOARD) onChange?.invoke() } }
}

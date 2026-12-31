package com.transformer.anyformat.pc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.FileKind
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.ui.Library
import java.awt.Desktop
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.io.File
import javax.swing.SwingUtilities
import kotlinx.coroutines.launch

/** Everything the app wants from Windows, in one place. On other systems, where it's only tested, most of it does nothing. Main thread only. */
object Desk {
    /** Once, as soon as the window is there: from now on Windows and the app talk to each other. [leave] ends the app. */
    fun begin(window: java.awt.Frame, leave: () -> Unit) = ShellFeed.begin(window, leave)
    /** The cross in the corner: while music plays the app goes on next to the clock, otherwise it ends. */
    fun close() = ShellFeed.close()
    private val window get() = ShellFeed.window

    /** Animations are turned off in Windows. */
    val isStill: Boolean get() = !Shell.looks.moves
    /** The window covers the whole screen. */
    var isFull by mutableStateOf(false)
    /** Something about the music has changed. */
    fun tell() = ShellFeed.tell()
    /** Something is being made. The taskbar shows how far it is. */
    fun works() = ShellFeed.works()
    /** Nobody can take pictures of the window. */
    fun hides(on: Boolean) { if (on != isHidden) { isHidden = on; ShellFeed.shell?.hideFromPictures(on) } }
    private var isHidden = false
    /** [link] is where a click on it leads. */
    fun note(title: String, text: String, link: String) {
        // Windows shows nothing from an app without a name. The installer has said it already, but nobody has for the app that runs from a folder.
        if (!isKnown) { isKnown = true; ShellFeed.icon?.let(Shell::introduce) }
        ShellTaskbar.note(link.ifEmpty { "transformer" }, title, text, link)
    }
    private var isKnown = false

    /** Windows' own window for sharing. Where there's none, Explorer shows the files, and from there they go everywhere. */
    fun share(files: List<File>) { val window = window; if (window == null || !Shell.isThere) show(files) else App.scope.launch { if (files.any { it.isDirectory } || !ShellFiles.share(window, files.singleOrNull()?.name ?: "${files.size} files", files)) show(files) } }
    /** Onto the clipboard: on a PC everybody knows how to go on from there. */
    fun share(text: String) { if (!ShellClipboard.copy(text)) runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) } }
    fun show(files: List<File>) { if (Shell.isThere) App.scope.launch { ShellFiles.show(files) } else files.firstOrNull()?.let { runCatching { Desktop.getDesktop().browseFileDirectory(it) } } }
    /** With the program that Windows has for it. False: it's clear at once that this can't work. */
    fun open(file: File): Boolean {
        if (!Shell.isThere) return runCatching { Desktop.getDesktop().open(file) }.isSuccess
        if (!file.exists()) return false
        App.scope.launch {
            when (ShellFiles.open(file, window)) {
                ShellFiles.Opened.Done -> {}
                ShellFiles.Opened.Failed -> Library.fail("Windows couldn't open it.", file.name)
                // Somebody who only wants to look at a file shouldn't start a program by accident.
                ShellFiles.Opened.Asks -> { ShellFiles.show(listOf(file)); Library.note = "“${file.name}” is a program. Transformer doesn't start programs, so here is the folder it's in." }
                ShellFiles.Opened.Unknown -> if (!ShellFiles.openWith(file, window)) Library.fail("There's no program on this PC for this kind of file.")
            }
        }
        return true
    }
    fun browse(address: String) {
        if (!address.startsWith("http://", true) && !address.startsWith("https://", true)) return
        if (Shell.isThere) ShellFiles.browse(address) else runCatching { Desktop.getDesktop().browse(java.net.URI(address)) }
    }
    /** A page of Windows' settings: "sound", "privacy", or one by its real name, like "speech". */
    fun settings(page: String) { if (page.all { it.isLetterOrDigit() || it == '-' }) ShellFiles.browse("ms-settings:" + page) }
    /** While the button of the mouse is down. [then] comes when it's over. */
    fun drag(what: Transferable, then: () -> Unit) {
        val window = window
        @Suppress("UNCHECKED_CAST") val files = runCatching { what.getTransferData(DataFlavor.javaFileListFlavor) as List<File> }.getOrDefault(emptyList())
        if (window == null || !Shell.isThere || files.isEmpty()) return then()
        App.scope.launch { try { ShellFiles.drag(window, files) } finally { SwingUtilities.invokeLater(then) } }
    }
    /** Face, finger or PIN. Nothing when it's the owner, otherwise what to say, which is "" when they changed their mind. */
    suspend fun prove(why: String): String? {
        val window = window ?: return MISSING
        return when (ShellVault.ask(window, why)) {
            ShellVault.Answer.Yes -> null
            ShellVault.Answer.Cancelled -> ""
            ShellVault.Answer.Missing, ShellVault.Answer.NotSetUp -> MISSING
            ShellVault.Answer.Forbidden -> "Whoever looks after this PC has turned off Windows Hello for apps, and Private needs it."
            ShellVault.Answer.Busy -> "Windows Hello is busy. Try again in a moment."
            ShellVault.Answer.TriedTooOften -> "That was wrong too often. Lock the PC, sign in with your PIN, and try again."
            ShellVault.Answer.Failed -> "Windows Hello didn't answer. Try again."
        }
    }
    private const val MISSING = "Private opens with Windows Hello: your face, your finger or a PIN. Set it up in Windows' settings first, under Accounts, Sign-in options."

    /** [types] are written as on phones and websites: "image/…", "application/pdf". */
    fun choose(title: String, types: List<String>, then: (List<File>) -> Unit) {
        if (Shell.isThere) { App.scope.launch { then(ShellFiles.choose(window, title, kinds(types))) }; return }
        SwingUtilities.invokeLater {
            val asks = java.awt.FileDialog(null as java.awt.Frame?, title, java.awt.FileDialog.LOAD).apply { isMultipleMode = true }
            asks.isVisible = true
            then(asks.files.orEmpty().toList())
        }
    }
    /** What Windows' window offers. There's always a way to all files: names can be wrong. */
    internal fun kinds(types: List<String>): List<Pair<String, List<String>>> {
        val all = "All files" to emptyList<String>()
        if (types.isEmpty() || "*/*" in types) return listOf(all)
        val names = types.mapNotNull { type -> when (type.substringBefore('/')) { "image" -> "Pictures"; "video" -> "Videos"; "audio" -> "Music"; "text" -> "Texts"; else -> if (type == "application/pdf") "PDFs" else null } }.distinct()
        val endings = types.flatMap { type ->
            when (type) {
                "image/*" -> FileKind.extensions[FileKind.IMAGE].orEmpty(); "video/*" -> FileKind.extensions[FileKind.VIDEO].orEmpty(); "audio/*" -> FileKind.extensions[FileKind.AUDIO].orEmpty()
                "text/*" -> setOf("txt", "csv", "tsv", "json", "xml", "html", "md", "m3u", "m3u8")
                else -> listOfNotNull(android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(type))
            }
        }.distinct()
        if (endings.isEmpty()) return listOf(all)
        val title = if (names.size in 1..3 && names.size == types.distinct().size) names.mapIndexed { i, n -> if (i == 0 || n == "PDFs") n else n.lowercase() }.joinToString(" and ").replaceFirst(" and ", if (names.size == 3) ", " else " and ") else "Files that fit"
        return listOf(title to endings, all)
    }

    /** Whether there's a scanner. Windows needs a moment to look, so the first answer is no, and it corrects itself. */
    val canScan: Boolean get() {
        val now = System.nanoTime()
        if (Shell.isThere && !isLooking && (scanned == 0L || now - scanned > 60_000_000_000)) { isLooking = true; App.scope.launch { try { hasScanner = ShellRead.canScan() } finally { scanned = System.nanoTime(); isLooking = false } } }
        return hasScanner
    }
    private var hasScanner by mutableStateOf(false)
    private var scanned = 0L
    private var isLooking = false
    fun scan(then: (List<File>) -> Unit) { if (Shell.isThere) App.scope.launch { then(ShellRead.scan(window, Paths.fresh())) } }
}

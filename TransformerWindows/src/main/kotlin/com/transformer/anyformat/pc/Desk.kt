package com.transformer.anyformat.pc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.awt.Desktop
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.io.File
import javax.swing.SwingUtilities

/** Everything the app wants from Windows, in one place. On other systems, where it's only tested, most of it does nothing. Main thread only. */
object Desk {
    /** Animations are turned off in Windows. */
    val isStill: Boolean get() = false
    /** The window covers the whole screen. */
    var isFull by mutableStateOf(false)
    fun tell() {}
    fun works() {}
    /** Nobody can take pictures of the window. */
    fun hides(on: Boolean) {}
    fun note(title: String, text: String, link: String) {}
    fun share(files: List<File>) = show(files)
    fun share(text: String) { java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
    fun show(files: List<File>) { files.firstOrNull()?.let { runCatching { Desktop.getDesktop().browseFileDirectory(it) } } }
    fun open(file: File): Boolean = runCatching { Desktop.getDesktop().open(file) }.isSuccess
    fun browse(address: String) { if (address.startsWith("http://") || address.startsWith("https://")) runCatching { Desktop.getDesktop().browse(java.net.URI(address)) } }
    fun settings(page: String) {}
    fun drag(what: Transferable, then: () -> Unit) { then() }
    suspend fun prove(why: String): String? = "Private opens with Windows Hello. Set it up in Windows' settings first."
    fun choose(title: String, types: List<String>, then: (List<File>) -> Unit) = SwingUtilities.invokeLater {
        val asks = java.awt.FileDialog(null as java.awt.Frame?, title, java.awt.FileDialog.LOAD).apply { isMultipleMode = true }
        asks.isVisible = true
        then(asks.files.orEmpty().toList())
    }
    val canScan: Boolean get() = false
    fun scan(then: (List<File>) -> Unit) {}
}

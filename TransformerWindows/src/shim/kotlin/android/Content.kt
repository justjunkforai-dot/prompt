@file:Suppress("unused", "UNUSED_PARAMETER")
package android.content

import android.net.Uri
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** The app itself, seen from code that thinks it's on a phone: where its own files are, and what comes with it. */
open class Context internal constructor(home: File) {
    val filesDir: File = File(home, "files").apply { mkdirs() }
    val noBackupFilesDir: File = File(home, "own").apply { mkdirs() }
    val cacheDir: File = File(home, "cache").apply { mkdirs() }
    val packageName = "com.transformer.anyformat"
    val contentResolver = ContentResolver()
    val assets = AssetManager()
    val applicationContext get() = this
    val resources = android.content.res.Resources()
    fun getExternalFilesDir(kind: String?): File? = null
    @Suppress("UNCHECKED_CAST") fun <T : Any> getSystemService(what: Class<T>): T = if (what == ClipboardManager::class.java) ClipboardManager as T else throw IllegalArgumentException(what.name)
    fun getSystemService(what: String): Any? = when (what) { CLIPBOARD_SERVICE -> ClipboardManager; ACTIVITY_SERVICE -> android.app.ActivityManager; else -> null }
    /** A PC never asks for memory back. */
    fun registerComponentCallbacks(who: ComponentCallbacks2) {}
    companion object { const val CLIPBOARD_SERVICE = "clipboard"; const val ACTIVITY_SERVICE = "activity" }
}

class AssetManager { fun open(name: String): InputStream = AssetManager::class.java.getResourceAsStream("/assets/$name") ?: throw java.io.FileNotFoundException(name) }

/** Everything is a file here. */
class ContentResolver {
    private fun file(uri: Uri) = File(uri.path!!)
    fun openInputStream(uri: Uri): InputStream? = file(uri).inputStream()
    fun openOutputStream(uri: Uri): OutputStream? = file(uri).outputStream()
    fun getType(uri: Uri): String? = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(file(uri).extension.lowercase())
    fun query(uri: Uri, columns: Array<String>?, which: String?, values: Array<String>?, order: String?): android.database.Cursor? = null
}

/** On its way through the clipboard it's simply text, which every program understands. */
class ClipData private constructor(private val items: List<Item>) : java.awt.datatransfer.Transferable by java.awt.datatransfer.StringSelection(items.joinToString("\n") { (it.text ?: "").toString() }) {
    class Item(val text: CharSequence?, val uri: Uri? = null) { fun coerceToText(context: Context): CharSequence = text ?: uri?.toString() ?: "" }
    val itemCount get() = items.size
    fun getItemAt(n: Int) = items[n]
    companion object { @JvmStatic fun newPlainText(label: CharSequence?, text: CharSequence) = ClipData(listOf(Item(text))) }
}
object ClipboardManager {
    private val board get() = java.awt.Toolkit.getDefaultToolkit().systemClipboard
    val primaryClip: ClipData? get() = runCatching { board.getData(java.awt.datatransfer.DataFlavor.stringFlavor) as String }.getOrNull()?.let { ClipData.newPlainText(null, it) }
    fun setPrimaryClip(clip: ClipData) { board.setContents(java.awt.datatransfer.StringSelection(clip.getItemAt(0).text.toString()), null) }
}

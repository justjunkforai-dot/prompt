package com.transformer.anyformat.ui

import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.transformer.anyformat.core.App
import java.io.File

/** Hands things to other apps. */
object Share {
    fun type(file: File): String = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"
    fun uri(file: File): Uri = FileProvider.getUriForFile(App.context, "com.transformer.anyformat.files", file)

    /** Folders can't be sent: their files go instead. */
    fun files(files: List<File>) {
        val all = files.flatMap { if (it.isDirectory) it.walk().filter(File::isFile).take(200).toList() else listOf(it) }
        if (all.isEmpty()) return
        val uris = ArrayList(all.map(::uri))
        val types = all.map(::type).distinct()
        val type = types.singleOrNull() ?: types.map { it.substringBefore('/') }.distinct().singleOrNull()?.let { "$it/*" } ?: "*/*"
        val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        intent.clipData = android.content.ClipData.newRawUri(null, uris[0]).apply { for (uri in uris.drop(1)) addItem(android.content.ClipData.Item(uri)) }
        choose(intent.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
    fun text(text: String) = choose(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text))
    /** Shows it in another app. */
    fun open(file: File) {
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri(file), type(file)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        choose(intent)
    }
    private fun choose(intent: Intent) { runCatching { App.context.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { Library.fail("There's no app on this phone for that.") } }
}

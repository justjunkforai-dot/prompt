package com.transformer.anyformat.ui

import android.net.Uri
import android.webkit.MimeTypeMap
import com.transformer.anyformat.pc.Desk
import java.io.File

/** Hands things to other programs. */
object Share {
    fun type(file: File): String = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"
    fun uri(file: File): Uri = Uri.fromFile(file)
    /** Windows' own sharing window: nearby PCs, mail and whatever else is there. */
    fun files(files: List<File>) { if (files.isNotEmpty()) Desk.share(files) }
    fun text(text: String) = Desk.share(text)
    /** Shows it in the program that Windows takes for such files. */
    fun open(file: File) { if (!Desk.open(file)) Library.fail("There's no program on this PC for this kind of file.") }
}

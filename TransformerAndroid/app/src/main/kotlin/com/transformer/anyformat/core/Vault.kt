package com.transformer.anyformat.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/** The private folder. It's in the app's inner storage, where no other app, no computer and no backup can look, and which Android
 *  keeps encrypted. It opens for the owner of the phone and closes as soon as the app is left. */
object Vault {
    val home: File by lazy { File(if (App.hasPhone) App.context.noBackupFilesDir else Paths.support, "private") }
    var isOpen by mutableStateOf(false); private set
    /** The system's own window for choosing files lies over the app: whoever comes back stands in front of the door again, not somewhere else. */
    var isExpectingFiles = false

    fun open() { home.mkdirs(); isExpectingFiles = false; isOpen = true }
    fun close() { isOpen = false }

    fun holds(file: File) = Paths.inside(file, home) != null
}

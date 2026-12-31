package com.transformer.anyformat.ui

import android.net.Uri
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.Fresh
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Transfer
import com.transformer.anyformat.pc.Desk

/** What happens whenever the window comes to the front or somebody leaves it. */
object Comings {
    suspend fun back() { Transfer.sync(); Fresh.check() }
    fun gone() { Library.leavePrivate(); Fresh.plan(); MusicStore.save(); ForYou.save(); com.transformer.anyformat.music.Player.save() }
}

/** Windows' own windows for choosing files. */
object Pick {
    fun files(types: Array<String> = arrayOf("*/*"), then: (List<Uri>) -> Unit) = Desk.choose("Choose files", types.toList()) { files -> if (files.isNotEmpty()) then(files.map(Uri::fromFile)) }
    fun photos(then: (List<Uri>) -> Unit) = files(arrayOf("image/*", "video/*"), then)
}

/** Phones ask before an app may do something. Windows has a page for it. */
object Permissions { fun notifications() {}; fun settings() = Desk.settings("privacy") }

/** On a phone work has to be announced, or it's stopped. */
object WorkService { fun start() = Desk.works() }

/** A PC doesn't ring. */
object Ringtones { val hasShelf get() = false; fun add(file: java.io.File, name: String) {} }

/** Paper, with a scanner that Windows knows. */
object Scan {
    val isPossible: Boolean get() = Desk.canScan
    fun start() = Desk.scan { files -> if (files.isNotEmpty()) Library.add(files.map(Uri::fromFile), thenOpen = true) }
}

package com.transformer.anyformat.core

import com.transformer.anyformat.ui.Library
import java.io.File
import java.nio.file.ClosedWatchServiceException
import java.nio.file.FileSystems
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.StandardWatchEventKinds.ENTRY_DELETE
import java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY
import java.nio.file.StandardWatchEventKinds.OVERFLOW
import java.nio.file.WatchService
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** On a PC the folder belongs to everybody: what the Explorer or a browser puts in, takes out or renames is seen here right away. */
class Watch(private val folder: File, private val quiet: Long = 400, private val longest: Long = 3000, private val changed: () -> Unit) {
    private val eyes: WatchService = FileSystems.getDefault().newWatchService()

    init {
        val kinds = arrayOf(ENTRY_CREATE, ENTRY_DELETE, ENTRY_MODIFY, OVERFLOW)
        // Windows watches everything below it, too. Elsewhere it's the first folder alone.
        try { folder.toPath().register(eyes, kinds, com.sun.nio.file.ExtendedWatchEventModifier.FILE_TREE) } catch (e: UnsupportedOperationException) { folder.toPath().register(eyes, *kinds) }
        thread(isDaemon = true, name = "folder watch") { try { look() } catch (_: ClosedWatchServiceException) { } catch (_: InterruptedException) { } }
    }

    private fun look() {
        while (true) {
            var key = eyes.take(); val since = System.nanoTime()
            // A download writes all the time, and a thousand files come one after the other: told once it's quiet, or now and then.
            while (true) {
                key.pollEvents()
                if (!key.reset()) { changed(); return }
                if (System.nanoTime() - since > longest * 1_000_000) break
                key = eyes.poll(quiet, TimeUnit.MILLISECONDS) ?: break
            }
            changed()
        }
    }

    fun close() = eyes.close()

    companion object {
        private var own: Watch? = null
        /** A folder on a stick or in a network may not be watched. Then it's read when it's opened, as before. */
        fun start() { App.scope.launch(Dispatchers.IO) { if (own == null) own = runCatching { Watch(Paths.documents) { App.scope.launch { Library.changed() } } }.getOrNull() } }
    }
}

package com.transformer.anyformat.core

import android.content.Context
import com.transformer.anyformat.pc.Places
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** The app on a PC. */
object App {
    lateinit var context: Context private set
    /** Some things only a phone has. A PC with the app running counts as one; tests don't. */
    val hasPhone get() = ::context.isInitialized
    /** Somebody walks through the app by itself: samples instead of the internet. */
    var isTested = false
    /** For work that belongs to no screen. On the main thread, like everything that changes what's shown. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun start() {
        context = Context(Places.own)
        SampleStart.prepare()
        // What the last time left behind when it didn't end well. That may be thousands of files, and the window shouldn't wait for them; what's made from now on isn't on this list.
        val old = Paths.caches.listFiles { f -> f.name.startsWith("work-") }.orEmpty()
        if (old.isNotEmpty()) thread(isDaemon = true, name = "tidy") { old.forEach { it.deleteRecursively() } }
    }
}

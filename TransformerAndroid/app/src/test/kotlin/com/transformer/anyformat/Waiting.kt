package com.transformer.anyformat

import android.os.Looper
import androidx.compose.runtime.snapshots.Snapshot
import com.transformer.anyformat.core.App
import java.time.Duration
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import org.robolectric.Shadows.shadowOf

/** Lets [milliseconds] go by for everything that waits on the main thread. */
fun idle(milliseconds: Long) { Snapshot.sendApplyNotifications(); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(milliseconds)) }

/** Lets the app work until something is so. Time on its main thread goes by faster than outside. */
fun wait(what: String, seconds: Int = 20, until: () -> Boolean) {
    val end = System.currentTimeMillis() + seconds * 1000
    while (!until()) {
        if (System.currentTimeMillis() > end) throw AssertionError("waited too long: $what")
        idle(50)
        Thread.sleep(5)
    }
}
/** What a coroutine on the main thread gives back. */
@OptIn(ExperimentalCoroutinesApi::class)
fun <T> done(work: suspend () -> T): T {
    val job = App.scope.async { work() }
    wait("it should come to an end") { job.isCompleted }
    job.getCompletionExceptionOrNull()?.let { throw it }
    return job.getCompleted()
}

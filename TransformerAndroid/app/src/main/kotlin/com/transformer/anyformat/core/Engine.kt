package com.transformer.anyformat.core

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext

/** Something worth telling the user. */
open class AppError(message: String) : Exception(message)
class NeedsPassword : AppError("This archive is password-protected.")
class WrongPassword : AppError("That password is not correct.")
class OutOfSpace : AppError("Stopped: your phone is almost out of storage.")

/** For people, whatever happened. */
val Throwable.told: String get() = when (this) {
    is AppError -> message!!
    is java.io.FileNotFoundException -> "The file isn't there any more, or this app may not read it."
    is OutOfMemoryError -> "This file is too big for the memory of this phone."
    else -> message ?: "Something went wrong (${javaClass.simpleName})."
}

/** FFmpeg and 7-Zip are command-line programs inside the app. Both keep global state, so they run one at a time, each on its own big-stack thread. */
object Engine {
    private val lock = ReentrantLock(true)

    /** [cancel] is called when the coroutine is cancelled, [tick] five times a second. */
    suspend fun run(cancel: () -> Unit, tick: () -> Unit = {}, start: () -> Int): Int = withContext(Dispatchers.IO) {
        val job = coroutineContext.job
        // Whoever is cancelled in the meantime doesn't wait until the one before is done, which can take minutes.
        while (!lock.tryLock(500, TimeUnit.MILLISECONDS)) ensureActive()
        val status = try { if (job.isActive) now(cancel, tick, { !job.isActive }, start) else -1 } finally { lock.unlock() }
        ensureActive()
        status
    }

    /** Never call it on the main thread. */
    fun runBlocking(start: () -> Int): Int = lock.withLock { now({}, {}, { false }, start) }

    private fun now(cancel: () -> Unit, tick: () -> Unit, cancelled: () -> Boolean, start: () -> Int): Int {
        var status = -1
        val done = CountDownLatch(1)
        Thread(null, { try { status = start() } finally { done.countDown() } }, "engine", 8L shl 20).start()
        // Sent again until it sticks, in case the cancel came while the engine was still starting.
        while (!done.await(200, TimeUnit.MILLISECONDS)) { if (cancelled()) cancel(); tick() }
        return status
    }
}

/** Runs something on a thread with room for deep nesting. */
fun <T> onBigStack(megabytes: Int = 16, body: () -> T): T {
    var result: Result<T>? = null
    val thread = Thread(null, { result = runCatching(body) }, "big", megabytes.toLong() shl 20)
    thread.start()
    thread.join()
    return result!!.getOrThrow()
}

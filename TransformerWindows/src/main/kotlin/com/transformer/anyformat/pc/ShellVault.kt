package com.transformer.anyformat.pc

import java.awt.Window
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Keeps the key of what's private. Windows locks it with the account of the user: other users, and somebody who takes the drive out, can't read it.
 * Hello (face, finger, PIN) is a question that the app asks before it opens it. A program that runs as the same user could still ask Windows for the key: that's how all apps on a PC live together.
 */
object ShellVault {
    /** [purpose] has to be the same when it's opened again. Nothing: it didn't work. */
    fun lock(secret: ByteArray, purpose: String): ByteArray? = ShellNative.ask(null) { protect(secret, purpose.raw) }
    fun unlock(locked: ByteArray, purpose: String): ByteArray? = ShellNative.ask(null) { unprotect(locked, purpose.raw) }

    enum class Answer { /** It's the user, or Hello is ready to ask. */ Yes, /** This PC has nothing for it. */ Missing, /** Nobody has set it up. */ NotSetUp, /** Whoever looks after this PC doesn't allow it. */ Forbidden, Busy, TriedTooOften, Cancelled, Failed }
    private fun answer(n: Int) = Answer.entries.getOrElse(n) { Answer.Failed }.let { if (n < 0) Answer.Failed else it }
    /** Whether [ask] would work. */
    suspend fun state(): Answer = withContext(Dispatchers.IO) { answer(ShellNative.ask(1) { helloState() }) }
    /** Asks for face, finger or PIN. [why] stands in the window: "Open the private folder". */
    suspend fun ask(window: Window, why: String): Answer { val h = ShellWindow.of(window).handle; return withContext(Dispatchers.IO) { answer(ShellNative.ask(1) { hello(h, why.raw) }) } }
}

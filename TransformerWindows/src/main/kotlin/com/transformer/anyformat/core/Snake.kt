package com.transformer.anyformat.core

import com.transformer.anyformat.pc.Bundled
import com.transformer.anyformat.pc.Helper
import com.transformer.anyformat.pc.Places
import com.transformer.anyformat.pc.number
import com.transformer.anyformat.pc.text
import java.io.File
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Python, which grab.py and music.py run on. On a phone it's inside the app. Here it's a program of its own, python/bridge.py, so that whatever goes
 * wrong in there can't take the app with it: it's just started again. One is enough for everything, all slots at once.
 */
internal object Snake {
    private var life: Life? = null
    /** Which Python it is and whether it runs with an update, once it has started. */
    val story: JsonObject? get() = life?.story

    /** The one that's running, or a new one. */
    @Synchronized private fun alive(): Life = life?.takeIf { !it.hasEnded && it.helper.isAlive } ?: Life().also { life = it; it.helper.begin() }
    fun warmUp() { thread(isDaemon = true, name = "python") { runCatching { alive() } } }
    /** It would end by itself, too, but an installer that wants to replace its files shouldn't have to wait. */
    @Synchronized fun end() { life?.helper?.end(); life = null }

    /** Waits for the answer. */
    fun call(name: String, argument: String, slot: Int): String = try { alive().call(name, argument, slot) } catch (gone: Gone) {
        // Another call may have broken it. A download has forgotten by now what was to be fetched; everything else can simply be asked again.
        if (name == "fetch" || name == "update" || Host.cancelled(slot)) throw gone
        alive().call(name, argument, slot)
    }

    private class Gone(how: String = "") : AppError("It ended by itself. Please try again. $how".trim())

    private class Life {
        private val calls = ConcurrentHashMap<Int, CompletableFuture<String>>()
        private val count = AtomicInteger()
        @Volatile var hasEnded = false; private set
        @Volatile var story: JsonObject? = null; private set
        val helper: Helper

        init {
            val home = Bundled.file("python"); val program = home?.let { listOf(File(it, "pythonw.exe"), File(it, "python")).firstOrNull { it.exists() } }
            if (home == null || program == null) throw AppError("A part of the app is missing. Please install Transformer again.")
            Downloader.dropOldUpdates { File(home, "yt-dlp.txt").readText().trim() }
            val environment = Downloader.environment() + mapOf("YTDLP_NO_PLUGINS" to "1", "TRANSFORMER_UPDATES" to Downloader.updates.path)
            // The engines look for settings and plug-ins in the user's folder. What another program put there is none of this app's business.
            val windows = if (Places.isWindows) mapOf("USERPROFILE" to Paths.support.path, "APPDATA" to Paths.support.path, "TEMP" to environment.getValue("TMPDIR"), "TMP" to environment.getValue("TMPDIR")) else emptyMap()
            helper = Helper("python", listOf(program.path, "-I", "-X", "utf8", File(home, "bridge.py").path), environment + windows, ::hear) { how ->
                hasEnded = true
                while (calls.isNotEmpty()) calls.keys.toList().forEach { calls.remove(it)?.completeExceptionally(Gone(how)) }
            }
        }

        private fun say(fill: JsonObjectBuilder.() -> Unit) = try { helper.say(fill) } catch (_: IOException) { throw Gone() }
        private fun hear(message: JsonObject) {
            message.number("answer")?.let { number -> calls.remove(number)?.run { message.text("result")?.let(::complete) ?: completeExceptionally(AppError(message.text("error") ?: "?")) }; return }
            message.number("progress")?.let { slot -> Host.progress(slot, message["part"]!!.jsonPrimitive.double, message.text("text") ?: ""); return }
            message.number("ask")?.let { number ->
                // Page scripts nest deeply, and a conversion takes its time: the other slots go on meanwhile.
                Thread(null, {
                    val answer = runCatching { if (message.text("what") == "js") Host.js(message.text("code")!!) else Host.ffmpeg(message["arguments"]!!.jsonArray.map { it.jsonPrimitive.content }.toTypedArray()).toString() }
                    runCatching { say { put("reply", number); answer.fold({ put("result", it) }, { put("error", it.message ?: "$it") }) } }
                }, "python-asks", 16L shl 20).apply { isDaemon = true }.start()
                return
            }
            if ("ready" in message) story = message
        }

        fun call(name: String, argument: String, slot: Int): String {
            val number = count.incrementAndGet(); val answer = CompletableFuture<String>()
            calls[number] = answer
            var isTold = false
            try {
                // It may have ended just before this call was on the list.
                if (hasEnded) throw Gone()
                say { put("call", number); put("name", name); put("argument", argument); put("slot", slot) }
                while (true) try { return answer.get(100, TimeUnit.MILLISECONDS) } catch (_: TimeoutException) {
                    if (!isTold && Host.cancelled(slot)) { isTold = true; say { put("stop", slot) } }
                }
            } catch (problem: ExecutionException) { throw problem.cause ?: problem } finally { calls.remove(number) }
        }
    }
}

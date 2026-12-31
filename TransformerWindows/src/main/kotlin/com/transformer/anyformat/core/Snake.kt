package com.transformer.anyformat.core

import com.transformer.anyformat.pc.Bundled
import com.transformer.anyformat.pc.Places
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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Python, which grab.py and music.py run on. On a phone it's inside the app. Here it's a program of its own, python/bridge.py, so that whatever goes
 * wrong in there can't take the app with it: it's just started again. One is enough for everything, all slots at once.
 */
internal object Snake {
    private var life: Life? = null
    /** Which version it is and whether it runs with an update, once it has started. For tests. */
    val story: JsonObject? get() = life?.ready?.getNow(null)

    /** The one that's running, or a new one. */
    @Synchronized private fun alive(): Life = life?.takeIf { it.isAlive } ?: Life().also { life = it }
    fun warmUp() { thread(isDaemon = true, name = "python") { runCatching { alive() } } }
    /** It would end by itself, too, but an installer that wants to replace its files shouldn't have to wait. */
    @Synchronized fun end() { life?.end(); life = null }

    /** Waits for the answer. */
    fun call(name: String, argument: String, slot: Int): String = try { alive().call(name, argument, slot) } catch (gone: Gone) {
        // Another call may have broken it. A download has forgotten by now what was to be fetched; everything else can simply be asked again.
        if (name == "fetch" || name == "update" || Host.cancelled(slot)) throw gone
        alive().call(name, argument, slot)
    }

    private class Gone(message: String) : AppError(message)

    private class Life {
        val ready = CompletableFuture<JsonObject>()
        private val calls = ConcurrentHashMap<Int, CompletableFuture<String>>()
        private val count = AtomicInteger()
        private val last = StringBuilder()
        private val process: Process
        val isAlive get() = process.isAlive && !ready.isCompletedExceptionally

        init {
            val home = Bundled.file("python") ?: throw AppError("A part of the app is missing. Please install Transformer again.")
            val program = listOf("pythonw.exe", "python").map { File(home, it) }.firstOrNull { it.exists() } ?: throw AppError("A part of the app is missing. Please install Transformer again.")
            Downloader.dropOldUpdates { File(home, "yt-dlp.txt").readText().trim() }
            process = ProcessBuilder(program.path, "-I", "-X", "utf8", File(home, "bridge.py").path).apply {
                environment() += Downloader.environment()
                // The engines look for settings and plug-ins in the user's folder. What another program put there is none of this app's business.
                if (Places.isWindows) environment() += mapOf("USERPROFILE" to Paths.support.path, "APPDATA" to Paths.support.path, "TEMP" to environment()["TMPDIR"], "TMP" to environment()["TMPDIR"])
                environment() += mapOf("YTDLP_NO_PLUGINS" to "1", "TRANSFORMER_UPDATES" to Downloader.updates.path)
            }.start()
            thread(isDaemon = true, name = "python-says") { runCatching { process.errorReader().forEachLine(::note) } }
            thread(isDaemon = true, name = "python-hears") {
                runCatching { process.inputReader().forEachLine { line -> runCatching { hear(json.parseToJsonElement(line) as JsonObject) }.onFailure { note("$it") } } }
                // Nothing comes any more. Whoever waits must hear about it.
                process.destroy(); process.waitFor(5, TimeUnit.SECONDS)
                val gone = Gone("It ended by itself (${runCatching { process.exitValue() }.getOrNull() ?: "?"}). Please try again." + synchronized(last) { last.trim().lines().lastOrNull()?.takeIf { it.isNotBlank() }?.let { "\n" + it.takeLast(200) } ?: "" })
                ready.completeExceptionally(gone)
                while (calls.isNotEmpty()) calls.keys.toList().forEach { calls.remove(it)?.completeExceptionally(gone) }
            }
        }

        /** What it writes besides the answers, only the end of it. */
        private fun note(line: String) {
            if (App.isTested) println("python: $line")
            synchronized(last) { last.append(line).append('\n'); if (last.length > 8000) last.delete(0, last.length - 4000) }
        }
        private fun say(fill: JsonObjectBuilder.() -> Unit) {
            val line = (buildJsonObject(fill).toString() + "\n").encodeToByteArray()
            try { synchronized(process) { process.outputStream.run { write(line); flush() } } } catch (_: IOException) { throw Gone("It ended by itself. Please try again.") }
        }
        private fun hear(message: JsonObject) {
            fun text(name: String) = message[name]?.jsonPrimitive?.content
            when {
                "answer" in message -> calls.remove(message["answer"]!!.jsonPrimitive.int)?.run { text("result")?.let(::complete) ?: completeExceptionally(AppError(text("error") ?: "?")) }
                "progress" in message -> Host.progress(message["progress"]!!.jsonPrimitive.int, message["part"]!!.jsonPrimitive.double, text("text") ?: "")
                "ask" in message -> {
                    val number = message["ask"]!!.jsonPrimitive.int
                    // Page scripts nest deeply, and a conversion takes its time: the other slots go on meanwhile.
                    Thread(null, {
                        val answer = runCatching { if (text("what") == "js") Host.js(text("code")!!) else Host.ffmpeg(message["arguments"]!!.jsonArray.map { it.jsonPrimitive.content }.toTypedArray()).toString() }
                        runCatching { say { put("reply", number); answer.fold({ put("result", it) }, { put("error", it.message ?: "$it") }) } }
                    }, "python-asks", 16L shl 20).apply { isDaemon = true }.start()
                }
                "ready" in message -> ready.complete(message)
            }
        }

        fun call(name: String, argument: String, slot: Int): String {
            val number = count.incrementAndGet(); val answer = CompletableFuture<String>()
            calls[number] = answer
            var isTold = false
            try {
                // It may have ended before this call was on the list.
                if (ready.isCompletedExceptionally) throw Gone("It ended by itself. Please try again.")
                say { put("call", number); put("name", name); put("argument", argument); put("slot", slot) }
                while (true) try { return answer.get(100, TimeUnit.MILLISECONDS) } catch (_: TimeoutException) {
                    if (!isTold && Host.cancelled(slot)) { isTold = true; say { put("stop", slot) } }
                }
            } catch (problem: ExecutionException) { throw problem.cause ?: problem } finally { calls.remove(number) }
        }
        /** It notices that nobody is there any more. Whoever doesn't notice is stopped. */
        fun end() { runCatching { process.outputStream.close() }; if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly().waitFor(5, TimeUnit.SECONDS) }
    }
}

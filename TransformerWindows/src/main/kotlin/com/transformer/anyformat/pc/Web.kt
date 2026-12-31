package com.transformer.anyformat.pc

import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.AppError
import com.transformer.anyformat.core.json
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** What comes with the app besides itself: "python", and "TransformerWeb.exe". */
internal object Bundled {
    fun file(name: String): File? {
        System.getProperty("compose.application.resources.dir")?.let { File(it, name) }?.takeIf { it.exists() }?.let { return it }
        // While the app is being worked on: what the scripts have made.
        val made = if (name == "python") "python/${if (Places.isWindows) "windows" else "linux"}" else "web/$name"
        return generateSequence(File("").absoluteFile) { it.parentFile }.flatMap { sequenceOf(File(it, "build/$made"), File(it, "TransformerWindows/build/$made")) }.firstOrNull { it.exists() }
    }
}

/**
 * A program that works for this one. They speak in lines of JSON, in UTF-8: Windows would have Java read something older. It ends when the app does, however that happens, because then its end of the line closes.
 * [hear] is called on a thread of its own, one line after the other. [gone] is told how it ended, once, after everything it had to say.
 */
internal class Helper(private val name: String, command: List<String>, environment: Map<String, String> = emptyMap(), private val hear: (JsonObject) -> Unit, private val gone: (String) -> Unit) {
    private val last = StringBuilder()
    private val process: Process = ProcessBuilder(command).apply { environment() += environment }.start()
    val isAlive get() = process.isAlive

    /** From here on it's listened to. */
    fun begin() {
        thread(isDaemon = true, name = "$name-notes") { runCatching { process.errorReader(Charsets.UTF_8).forEachLine(::note) } }
        thread(isDaemon = true, name = "$name-says") {
            runCatching { process.inputReader(Charsets.UTF_8).forEachLine { line -> runCatching { hear(json.parseToJsonElement(line) as JsonObject) }.onFailure { note("$it") } } }
            process.destroy(); runCatching { process.waitFor(5, TimeUnit.SECONDS) }
            gone("(${runCatching { process.exitValue() }.getOrNull() ?: "?"})" + synchronized(last) { last.trim().lines().lastOrNull()?.takeIf { it.isNotBlank() }?.let { " " + it.takeLast(200) } ?: "" })
        }
    }
    /** What it writes besides the lines, only the end of it. */
    private fun note(line: String) {
        if (App.isTested) println("$name: $line")
        synchronized(last) { last.append(line).append('\n'); if (last.length > 8000) last.delete(0, last.length - 4000) }
    }
    @Throws(IOException::class) fun say(fill: JsonObjectBuilder.() -> Unit) {
        val line = (buildJsonObject(fill).toString() + "\n").encodeToByteArray()
        synchronized(process) { process.outputStream.run { write(line); flush() } }
    }
    /** It notices that nobody is there any more. If it doesn't, it's stopped. */
    fun end() { runCatching { process.outputStream.close() }; if (!process.waitFor(3, TimeUnit.SECONDS)) process.destroyForcibly().waitFor(5, TimeUnit.SECONDS) }
}

/**
 * The web engine that's part of Windows (WebView2), in a program of its own: native/web/main.cpp, where everything it knows is listed.
 * It's started when somebody needs it, and ends when nobody has for [patience] milliseconds.
 */
internal class Web(private val kind: String, private val patience: Long, private val folder: () -> File) {
    class Missing : AppError("This needs “Microsoft Edge WebView2”, which isn't on this PC. Windows brings it along with its updates, and you'll find it on Microsoft's website.")

    private val door = Mutex()
    private var life: Life? = null
    private val count = AtomicInteger()
    private var leaving: Job? = null
    val isOpen get() = life?.run { !hasEnded && views.isNotEmpty() } == true

    inner class Life internal constructor(program: List<String>) {
        internal val views = ConcurrentHashMap<Int, View>()
        internal val asked = ConcurrentHashMap<Int, CompletableDeferred<JsonElement>>()
        internal val hello = CompletableDeferred<Unit>()
        @Volatile internal var hasEnded = false
        internal val helper = Helper("web-$kind", program + listOf(kind, folder().apply { mkdirs() }.path), hear = ::hear, gone = { how ->
            hasEnded = true
            hello.completeExceptionally(AppError("The web engine of this PC didn't start $how."))
            views.values.toList().forEach { it.isGone(true) }; views.clear()
            asked.values.toList().forEach { it.completeExceptionally(AppError("The web engine of this PC stopped $how.")) }; asked.clear()
        }).apply { begin() }

        private fun hear(message: JsonObject) {
            message.number("answer")?.let { n -> asked.remove(n)?.run { message.text("error")?.let { completeExceptionally(AppError(it)) } ?: complete(message["result"] ?: JsonNull) }; return }
            val view = message.number("view")?.let(views::get)
            when (val event = message.text("event")) {
                "hello" -> { version = message.text("version"); hello.complete(Unit) }
                "missing" -> hello.completeExceptionally(Missing())
                "ready" -> view?.ready?.complete(Unit)
                "failed" -> view?.isGone(false, message.text("error"))
                "closed" -> if (view != null) { view.isGone(false); view.hears("closed", message) }
                else -> if (view != null && event != null) view.hears(event, message)
            }
        }
    }

    /** One page. [hears] is called for everything that happens to it, on a thread of the helper. */
    inner class View internal constructor(private val home: Life, val number: Int, val hears: (String, JsonObject) -> Unit) {
        internal val ready = CompletableDeferred<Unit>()
        var isClosed = false; private set

        /** Something that happens some time, like going to another page. */
        fun tell(what: String, fill: JsonObjectBuilder.() -> Unit = {}) { if (!isClosed) runCatching { home.helper.say { put("do", what); put("view", number); fill() } } }
        /** Something with an answer. */
        suspend fun ask(what: String, seconds: Int = 60, fill: JsonObjectBuilder.() -> Unit = {}): JsonElement {
            val id = count.incrementAndGet(); val answer = CompletableDeferred<JsonElement>()
            home.asked[id] = answer
            try {
                if (isClosed || home.hasEnded) throw AppError("The page is gone.")
                withContext(Dispatchers.IO) { try { home.helper.say { put("do", what); put("view", number); put("id", id); fill() } } catch (_: IOException) { throw AppError("The page is gone.") } }
                return withTimeout(seconds * 1000L) { answer.await() }
            } catch (_: TimeoutCancellationException) { throw AppError("The web engine of this PC doesn't answer.") } finally { home.asked.remove(id) }
        }
        /** The value of a script of our own. */
        suspend fun run(code: String): JsonElement = ask("run") { put("code", code) }
        fun close() { if (isClosed) return; tell("close"); isGone(false) }
        internal fun isGone(all: Boolean, why: String? = null) {
            isClosed = true; home.views.remove(number)
            ready.completeExceptionally(AppError(why ?: "The page is gone."))
            if (all) hears("gone", buildJsonObject { put("all", true) })
            rest()
        }
    }

    /** A new page. [fill] says where, see "open" in native/web/main.cpp. */
    suspend fun open(hears: (String, JsonObject) -> Unit = { _, _ -> }, fill: JsonObjectBuilder.() -> Unit): View {
        val view = door.withLock {
            leaving?.cancel()
            val life = life?.takeIf { !it.hasEnded && it.helper.isAlive } ?: withContext(Dispatchers.IO) { try { Life(program ?: throw Missing()) } catch (_: IOException) { throw Missing() } }.also { life = it }
            // The first time a virus scanner wants to know everything.
            try { withTimeout(40_000) { life.hello.await() } } catch (_: TimeoutCancellationException) { withContext(Dispatchers.IO) { life.helper.end() }; throw AppError("The web engine of this PC didn't start.") }
            View(life, count.incrementAndGet(), hears).also { life.views[it.number] = it }
        }
        view.tell("open", fill)
        try { withTimeout(40_000) { view.ready.await() } } catch (problem: Throwable) { view.close(); throw if (problem is TimeoutCancellationException) AppError("The web engine of this PC doesn't answer.") else problem }
        return view
    }
    private fun rest() { leaving?.cancel(); leaving = scope.launch { delay(patience); door.withLock { life?.takeIf { it.views.isEmpty() }?.helper?.end() } } }
    /** Ends it now, with everything it shows. */
    suspend fun end() = door.withLock { withContext(Dispatchers.IO) { life?.helper?.end() }; life = null }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        /** Tests have another one, which speaks the same language. */
        private val program: List<String>? get() = System.getProperty("transformer.web")?.split('|') ?: if (Places.isWindows) Bundled.file("TransformerWeb.exe")?.let { listOf(it.path) } else null

        /** Which web engine Windows has. Nothing when there's none. It's asked for once, and again after a minute, because somebody may be installing it. Not on the main thread. */
        var version: String? = null
            get() { if (field == null && System.nanoTime() - looked > 60_000_000_000) synchronized(this) { if (field == null) { field = look(); looked = System.nanoTime() } }; return field }
            private set
        private var looked = System.nanoTime() - 3_600_000_000_000
        /** Somebody has just changed something about it. */
        internal fun lookAgain() { looked = System.nanoTime() - 3_600_000_000_000 }
        private fun look(): String? = runCatching {
            val process = ProcessBuilder(program!! + "version").redirectError(ProcessBuilder.Redirect.DISCARD).start()
            process.outputStream.close()
            val line = process.inputReader(Charsets.UTF_8).readLine(); process.waitFor(10, TimeUnit.SECONDS)
            (json.parseToJsonElement(line) as JsonObject).text("version")
        }.getOrNull()
    }
}
internal fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull
internal fun JsonObject.number(name: String): Int? = (this[name] as? JsonPrimitive)?.intOrNull
internal fun JsonObject.isOn(name: String): Boolean = (this[name] as? JsonPrimitive)?.booleanOrNull == true

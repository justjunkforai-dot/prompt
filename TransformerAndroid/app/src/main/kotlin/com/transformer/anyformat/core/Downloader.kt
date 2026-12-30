package com.transformer.anyformat.core

import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The Kotlin end of Downloader/grab.py: finds what a link leads to and fetches it. */
object Downloader {
    @Serializable data class Choice(
        val id: String, val label: String,
        /** video, audio, picture, file, profile */
        val kind: String,
        val detail: String? = null, val size: Double? = null, val thumbnail: String? = null, val recommended: Boolean? = null,
        /** A profile part with one thing in it, like the profile picture. */
        val single: Boolean? = null,
        /** The address of a profile part. */
        val url: String? = null,
    )

    @Serializable data class Found(
        val token: String, val url: String, val site: String, val title: String,
        /** one: pick a quality. many: pick any number of things. profile: pick a part. */
        val mode: String, val choices: List<Choice>,
        val thumbnail: String? = null, val detail: String? = null, val warning: String? = null,
        /** Set when only the beginning of something long is listed: the choice that fetches all of it. */
        val everything: String? = null, val who: String? = null, val signIn: Boolean? = null,
    )

    /** [browser]: opening the page in the browser may help. */
    class Problem(message: String, val browser: Boolean = false) : AppError(message)

    /** How much of a profile or album to fetch. Count 0: everything. */
    data class Extent(val count: Int = 0, val onlyNew: Boolean = true, val captions: Boolean = false)
    data class Fetched(val files: List<File>, val saved: Int, val skipped: Int, val failed: Int, val reason: String, val stopped: Boolean)

    // MARK: Starting

    /** Slot 0 is looking up a link, slot 1 fetching, slot 4 saving music. Fraction or -1, and text. */
    val progress = Listeners()
    /** Newer yt-dlp and gallery-dl than the app came with. Loaded first. */
    private val updates get() = File(Paths.support, "downloader")

    private val grab: PyObject by lazy {
        if (!Python.isStarted()) Python.start(AndroidPlatform(App.context))
        val python = Python.getInstance()
        val caches = File(Paths.caches, "downloader").apply { mkdirs() }
        val environment = python.getModule("os")["environ"]!!
        fun put(name: String, value: String) { environment.callAttr("__setitem__", name, value) }
        put("TRANSFORMER_CACHE", caches.path)
        put("TRANSFORMER_DATA", Paths.support.path)
        put("TRANSFORMER_AGENT", Browser.agent)
        put("HOME", Paths.support.path)
        put("TMPDIR", caches.path)
        if (App.isTested) put("TRANSFORMER_DEBUG", "1")
        dropOldUpdates(python)
        if (updates.isDirectory) python.getModule("sys")["path"]!!.callAttr("insert", 0, updates.path)
        python.getModule("grab")
    }
    /** Python takes a second or two the first time; better before somebody waits for it. */
    fun warmUp() { Thread(null, { runCatching { grab } }, "python", 16L shl 20).start() }

    /** What was updated before the app itself was would hide something newer. */
    private fun dropOldUpdates(python: Python) {
        fun numbers(version: String) = version.split('.').map { it.toIntOrNull() ?: 0 }
        val updated = updates.list().orEmpty().filter { it.startsWith("yt_dlp-") && it.endsWith(".dist-info") }.map { numbers(it.removePrefix("yt_dlp-").removeSuffix(".dist-info")) }.maxWithOrNull(::compare) ?: return
        val ours = runCatching { numbers(python.getModule("importlib.metadata").callAttr("version", "yt-dlp").toString()) }.getOrNull() ?: return
        if (compare(ours, updated) > 0) forgetUpdates()
    }
    private fun compare(a: List<Int>, b: List<Int>): Int {
        for (i in 0 until maxOf(a.size, b.size)) { val d = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 }); if (d != 0) return d }
        return 0
    }

    // MARK: Calling

    /** Calls in one slot wait for each other; different slots run side by side. The numbers are the ones in grab.py and music.py. */
    private val lines = Array(Host.SLOTS) { Mutex() }

    /** Tests answer here instead of Python. */
    var stub: ((name: String, argument: JsonObject) -> String?)? = null

    suspend fun call(name: String, argument: JsonObject, slot: Int): String = lines[slot].withLock {
        stub?.invoke(name, argument)?.let { return@withLock it }
        withContext(Dispatchers.IO) {
            val job = coroutineContext.job
            Host.stop[slot] = 0
            var result: Result<String>? = null
            val done = CountDownLatch(1)
            // Python and the page scripts it runs nest deeply.
            Thread(null, { try { result = runCatching { grab.callAttr("call", name, argument.toString()).toString() } } finally { done.countDown() } }, "python-$slot", 16L shl 20).start()
            while (!done.await(if (job.isActive) 300 else 100, TimeUnit.MILLISECONDS)) if (!job.isActive) Host.stop[slot] = 1
            Host.stop[slot] = 0  // must not linger: whoever looks at this slot next would stop too
            ensureActive()
            result!!.getOrElse { throw Problem("The downloader stopped working: " + (it.message ?: "unknown error").takeLast(400)) }
        }
    }

    @Serializable private data class Trouble(val error: String? = null, val browser: Boolean? = null)
    fun check(answer: String) {
        if ("\"error\"" !in answer) return
        val trouble = runCatching { json.decodeFromString<Trouble>(answer) }.getOrNull() ?: return
        trouble.error?.let { throw Problem(it, trouble.browser ?: false) }
    }

    /** [media] and [title] come from the built-in browser, when the page was opened there. */
    suspend fun look(link: String, media: List<String> = emptyList(), title: String? = null): Found {
        val answer = call("look", buildJsonObject {
            put("url", link)
            if (media.isNotEmpty()) put("media", list(media))
            title?.let { put("title", it) }
            signIns(0)
        }, 0)
        check(answer)
        return json.decodeFromString(answer)
    }

    /** Who the user is signed in as in the built-in browser, for the engine. Every slot has a file of its own. */
    fun JsonObjectBuilder.signIns(slot: Int) {
        val file = File(Paths.support, if (slot == 0) "cookies.txt" else "cookies-$slot.txt")
        val cookies = Browser.export() ?: return
        file.writeSafely(cookies.encodeToByteArray())
        put("cookies", file.path)
        put("agent", Browser.agent)
    }

    @Serializable private data class Fetch(val files: List<Item>? = null, val saved: Int? = null, val skipped: Int? = null, val failed: Int? = null, val reason: String? = null, val cancelled: Boolean? = null) {
        @Serializable data class Item(val video: String, val name: String)
    }

    /** Picks from what was found. Single things land in [folder]; an [extent] saves a whole part straight into it. */
    suspend fun fetch(found: Found, ids: List<String>, folder: File, extent: Extent? = null): Fetched {
        val answer = call("fetch", buildJsonObject {
            put("token", found.token)
            put("ids", list(ids))
            put("folder", folder.path)
            if (extent != null) {
                put("count", extent.count); put("onlyNew", extent.onlyNew); put("captions", extent.captions)
            } else put("single", true)
        }, 1)
        check(answer)
        val result = json.decodeFromString<Fetch>(answer)
        if (result.cancelled == true && (result.saved ?: 0) == 0) throw CancellationException()
        val files = result.files.orEmpty().map { item ->
            // The engine names finished videos "finished.mp4": give them their real name.
            val made = File(item.video)
            val target = Paths.unique(if (made.nameWithoutExtension == "finished") item.name + "." + made.extension else item.name, folder)
            Paths.move(made, target)
            target
        }
        return Fetched(files, maxOf(result.saved ?: 0, files.size), result.skipped ?: 0, result.failed ?: 0, result.reason ?: "", result.cancelled ?: false)
    }

    @Serializable private data class Update(val updated: Boolean, val versions: Map<String, String>)

    /** Returns what to tell the user. */
    suspend fun update(): String {
        val fresh = File(Paths.support, "downloader-new").apply { deleteRecursively(); mkdirs() }
        val answer = call("update", buildJsonObject { put("folder", fresh.path) }, 1)
        check(answer)
        val result = json.decodeFromString<Update>(answer)
        val list = result.versions.toSortedMap().map { "${it.key} ${it.value}" }.joinToString("\n")
        if (!result.updated) return "You already have the newest version.\n\n$list"
        updates.mkdirs()
        // Only the freshly downloaded packages are replaced.
        for (item in fresh.listFiles().orEmpty()) {
            // The label with the version on it has another name each time.
            if (item.name.endsWith(".dist-info")) updates.listFiles { f -> f.name.endsWith(".dist-info") && f.name.startsWith(item.name.substringBefore('-') + "-") }?.forEach { it.deleteRecursively() }
            val target = File(updates, item.name)
            target.deleteRecursively()
            Paths.move(item, target)
        }
        fresh.deleteRecursively()
        return "Updated. Close Transformer completely and open it again to use the new version.\n\n$list"
    }
    /** Goes back to what the app came with, in case an update doesn't work. */
    fun forgetUpdates() { updates.deleteRecursively() }
    val hasUpdates get() = updates.exists()

    suspend fun selfTest(): JsonObject {
        val answer = call("selftest", buildJsonObject { put("cipher", "a1721b078bfe98ebe9157fdc49bdd765") }, 1)
        check(answer)
        return json.decodeFromString(answer)
    }

    fun list(items: List<String>): JsonElement = kotlinx.serialization.json.JsonArray(items.map { JsonPrimitive(it) })

    /** Hands progress to whoever is showing it, on the main thread. */
    class Listeners {
        private val handlers = ConcurrentHashMap<Int, (Double, String) -> Unit>()
        fun set(slot: Int, handler: ((Double, String) -> Unit)?) { if (handler == null) handlers.remove(slot) else handlers[slot] = handler }
        fun send(slot: Int, fraction: Double, text: String) { val handler = handlers[slot] ?: return; App.scope.launch(Dispatchers.Main) { handler(fraction, text) } }
    }
}

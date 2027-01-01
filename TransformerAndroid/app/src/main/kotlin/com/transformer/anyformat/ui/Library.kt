package com.transformer.anyformat.ui

import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.AppError
import com.transformer.anyformat.core.Archive
import com.transformer.anyformat.core.ConvertOptions
import com.transformer.anyformat.core.Converter
import com.transformer.anyformat.core.Cut
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.FileKind
import com.transformer.anyformat.core.Media
import com.transformer.anyformat.core.NeedsPassword
import com.transformer.anyformat.core.PageSource
import com.transformer.anyformat.core.PageStack
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.PictureEdit
import com.transformer.anyformat.core.Quality
import com.transformer.anyformat.core.Trash
import com.transformer.anyformat.core.Vault
import com.transformer.anyformat.core.WrongPassword
import com.transformer.anyformat.core.json
import com.transformer.anyformat.core.cut
import com.transformer.anyformat.core.still
import com.transformer.anyformat.core.told
import com.transformer.anyformat.music.Music
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Offline
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.SongFormat
import com.transformer.anyformat.music.Tune
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job as Running
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Keeps the screen on for as long as somebody has a reason for it. */
object Awake {
    private var reasons by mutableStateOf<Set<String>>(emptySet())
    /** The activity looks at this. */
    val isOn: Boolean get() = reasons.isNotEmpty()
    fun set(reason: String, on: Boolean) { reasons = if (on) reasons + reason else reasons - reason }
}

/** The user's files plus the queue of work being done on them. Main thread only; the work itself runs elsewhere. */
object Library {
    class Made(val files: List<File>, /** Something the user should know even though it worked. */ val note: String? = null, /** Show the result straight away. */ val opens: Boolean = false)

    /** Downloads wait for the internet, not for the processor, so they get their own line. */
    @Suppress("EnumEntryName") enum class Lane { files, links, music }
    @Suppress("EnumEntryName") enum class Tab { music, files }

    data class Job(
        val id: String, val lane: Lane, val title: String, val name: String, val retry: ((String) -> Unit)? = null, val work: suspend ((Double) -> Unit) -> Made,
        val progress: Double = 0.0,
        /** What's happening right now, like "12 of 25 · 3.1 MB/s". */
        val detail: String = "",
        /** For several songs in one job: which one, and how many. */
        val part: Int = 0, val parts: Int = 1,
        /** Its name is nobody's business once Private is closed. */
        val isPrivate: Boolean = false,
        /** Told when it's taken out of the line before it began. */
        val dropped: (() -> Unit)? = null,
    )
    class PasswordRequest(val name: String, val wasWrong: Boolean, val isPrivate: Boolean, val retry: (String) -> Unit)

    /** The app begins with music. */
    var tab by mutableStateOf(Tab.music)
    /** While files are being picked, the bottom of the screen belongs to the buttons for them. */
    var isSelecting by mutableStateOf(false)
    /** The same for songs. */
    var isPicking by mutableStateOf(false)
    /** Where the files tab is: folders, and maybe a file at the end. */
    var path by mutableStateOf<List<File>>(emptyList())
    /** Where the music tab is. */
    var music by mutableStateOf<List<MusicRoute>>(emptyList())
    /** Songs on their way into a playlist. */
    var filing by mutableStateOf<List<Tune>?>(null)
    /** The song whose details are on the screen. */
    var details by mutableStateOf<Tune?>(null)
    var jobs by mutableStateOf<List<Job>>(emptyList()); private set
    var result by mutableStateOf<File?>(null)
    var failure by mutableStateOf<String?>(null)
    var note by mutableStateOf<String?>(null)
    var passwordRequest by mutableStateOf<PasswordRequest?>(null); private set
    private val waitingForPassword = ArrayDeque<PasswordRequest>()
    var moving by mutableStateOf<List<File>?>(null)
    /** The link screen, with what to look up straight away (empty: ask). */
    var linking by mutableStateOf<String?>(null)
    var converting by mutableStateOf<List<File>?>(null)
    /** The file whose details are on screen. */
    var informing by mutableStateOf<File?>(null)
    /** Bumped whenever files change, so open folders reload. */
    var version by mutableIntStateOf(0); private set
    fun changed() { version++ }

    /** A screen of its own for something bigger. */
    var tool by mutableStateOf<Tool?>(null)

    /** What stays at the top, as places seen from the first folder. */
    var pins: Set<String>
        get() = Prefs.texts("pinned-files").toSet()
        private set(value) { Prefs.set("pinned-files", value.sorted()) }

    private val running = HashMap<String, Running>()

    /** Where new files go: the folder on screen. */
    val currentFolder: File get() {
        val last = path.lastOrNull() ?: return Paths.documents
        // Nothing new belongs into what was deleted.
        if (last.startsWith(Trash.shared.home)) return Paths.documents
        return if (last.isDirectory) last else last.parentFile ?: Paths.documents
    }

    fun open(file: File) {
        result = null
        tab = Tab.files
        if (path.lastOrNull() != file) path = path + file
    }

    // MARK: Queue

    fun enqueue(title: String, name: String = "", lane: Lane = Lane.files, id: String = UUID.randomUUID().toString(), retry: ((String) -> Unit)? = null, isPrivate: Boolean = lane == Lane.files && Vault.holds(currentFolder), dropped: (() -> Unit)? = null, work: suspend ((Double) -> Unit) -> Made) {
        jobs = jobs + Job(id, lane, title, name, retry, work, isPrivate = isPrivate, dropped = dropped)
        startWaiting()
    }

    private fun startWaiting() {
        for (lane in Lane.entries) { val job = jobs.firstOrNull { it.lane == lane } ?: continue; if (job.id !in running) start(job) }
        Awake.set("work", jobs.isNotEmpty())
        // Goes on when the user switches apps.
        if (jobs.isNotEmpty() && App.hasPhone) WorkService.start()
    }

    private fun update(id: String, change: (Job) -> Job) { if (jobs.any { it.id == id }) jobs = jobs.map { if (it.id == id) change(it) else it } }

    private fun start(job: Job) {
        result = null
        fun part(value: Double) = if (value.isFinite()) value.coerceIn(0.0, 1.0) else 0.0
        if (job.lane == Lane.links) Downloader.progress.set(1) { fraction, text -> update(job.id) { it.copy(detail = text, progress = part(fraction)) } }
        if (job.lane == Lane.music) Downloader.progress.set(4) { fraction, text ->
            update(job.id) { it.copy(progress = (it.part + part(fraction)) / it.parts, detail = if (it.parts > 1) "${it.part + 1} of ${it.parts} · $text" else text) }
        }
        running[job.id] = App.scope.launch {
            try {
                val report: (Double) -> Unit = { value -> if (value.isFinite()) App.scope.launch(Dispatchers.Main) { update(job.id) { it.copy(progress = value.coerceIn(it.progress, 1.0)) } } }
                val made = withContext(Dispatchers.IO) { Paths.cleaningUp { job.work(report) } }
                if (made.note == null) Feel.success() else Feel.failure()
                made.note?.let { text -> note = note?.let { "$it\n\n$text" } ?: text }
                tell(made.files)
                val isHidden = job.isPrivate && !Vault.isOpen
                if (made.opens && !isHidden && made.files.isNotEmpty()) open(made.files[0]) else result = if (isHidden) null else made.files.firstOrNull()
            } catch (_: CancellationException) {
            } catch (_: NeedsPassword) { askPassword(job, false)
            } catch (_: WrongPassword) { askPassword(job, true)
            } catch (e: Throwable) { Feel.failure(); if (job.isPrivate && !Vault.isOpen) fail("Something with a private file didn't work.") else fail(e.told, job.name) }
            jobs = jobs.filter { it.id != job.id }
            running.remove(job.id)
            version++
            startWaiting()
        }
    }

    /** Other apps, like the gallery and music players, hear about new files. */
    fun tell(files: List<File>) {
        val open = files.filterNot(Vault::holds)
        if (!App.hasPhone || open.isEmpty()) return
        val all = open.flatMap { if (it.isDirectory) it.walk().filter(File::isFile).take(500).toList() else listOf(it) }
        MediaScannerConnection.scanFile(App.context, all.map { it.path }.toTypedArray(), null, null)
    }

    /** The job at the front of each line: what's running now. */
    val active: List<Job> get() = Lane.entries.mapNotNull { lane -> jobs.firstOrNull { it.lane == lane } }

    fun cancel(job: Job) { running[job.id]?.cancel() ?: run { jobs = jobs.filter { it.id != job.id }; job.dropped?.invoke() } }
    fun cancelEverything() { val now = active; val waiting = jobs.filter { it !in now }; jobs = now; waiting.forEach { it.dropped?.invoke() }; now.forEach(::cancel) }

    /** Several files can fail in a row; none of the messages should get lost. */
    fun fail(text: String, about: String = "") {
        val line = if (about.isEmpty() || about in text) text else "$about: $text"
        failure = failure?.let { "$it\n\n$line" } ?: line
    }

    private fun askPassword(job: Job, wasWrong: Boolean) {
        if (job.isPrivate && !Vault.isOpen) return fail("A private file is locked with a password. Open Private and try again.")
        val retry = job.retry ?: return fail(NeedsPassword().told, job.name)
        val request = PasswordRequest(job.name, wasWrong, job.isPrivate, retry)
        if (passwordRequest == null) passwordRequest = request else waitingForPassword += request
    }
    fun passwordAnswered() { passwordRequest = waitingForPassword.removeFirstOrNull() }

    // MARK: Actions

    /** Copies files in from other apps. A single one can get another name. */
    fun add(uris: List<Uri>, thenOpen: Boolean = false, named: String? = null) {
        if (uris.isEmpty()) return
        val folder = currentFolder
        enqueue(if (uris.size == 1) "Adding ${named ?: nameOf(uris[0])}" else "Adding ${uris.size} files") { progress ->
            Made(uris.mapIndexed { n, uri ->
                currentCoroutineContext().ensureActive()
                val target = Paths.unique(named ?: nameOf(uri), Paths.remaining(folder))
                val input = App.context.contentResolver.openInputStream(uri) ?: throw AppError("This app didn't hand the file over.")
                try { input.use { from -> target.outputStream().use { from.copyTo(it, 1 shl 18) } } } catch (e: Exception) { target.delete(); throw e }
                progress((n + 1.0) / uris.size)
                target
            }, opens = thenOpen && uris.size == 1)
        }
    }
    /** Somebody else has put it there already. */
    fun arrived(file: File) { tell(listOf(file)); version++ }
    /** What a file from another app is called. */
    fun nameOf(uri: Uri): String {
        if (uri.scheme == "content") runCatching {
            App.context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0)?.let { name -> return withEnding(name, uri) } }
        }
        return withEnding(uri.lastPathSegment?.substringAfterLast('/') ?: "File", uri)
    }
    private fun withEnding(name: String, uri: Uri): String {
        if ('.' in name) return name
        val ending = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(runCatching { App.context.contentResolver.getType(uri) }.getOrNull())
        return if (ending == null) name else "$name.$ending"
    }

    private fun folderName(name: String, spare: String) = name.replace('/', '-').trim('.', ' ').take(80).ifEmpty { spare }

    /** Fetches picked things from a link. An [extent] means a whole part of a profile, which gets its own folder. */
    fun download(found: Downloader.Found, ids: List<String>, name: String, extent: Downloader.Extent? = null) {
        val here = currentFolder.takeUnless(Vault::holds) ?: Paths.documents
        enqueue("Downloading $name", lane = Lane.links) {
            val clean = Paths.clean(folderName(name, "Download"))
            if (extent != null) {
                // The same folder every time, so "only new ones" adds to it.
                val home = File(here, clean)
                val isNew = !home.exists()
                try {
                    val done = Downloader.fetch(found, ids, home, extent)
                    if (done.saved == 0 && isNew) home.deleteRecursively()
                    return@enqueue Made(if (done.saved > 0 || !isNew) listOf(home) else emptyList(), summary(done))
                } catch (e: Throwable) {
                    if (isNew && home.list()?.isEmpty() == true) home.delete()
                    throw e
                }
            }
            val done = Downloader.fetch(found, ids, Paths.temporary())
            val missing = if (done.failed > 0) "${done.files.size} downloaded, ${done.failed} didn't work: ${done.reason}" else null
            Made(keep(done.files, clean, here), missing)
        }
    }

    /** Saves songs into "Music", where other apps see them too. Albums and playlists get a folder. */
    fun keep(tunes: List<Tune>, format: SongFormat, height: Int = 0, folder: String? = null, quietly: Boolean = false, done: (() -> Unit)? = null) {
        val wanted = tunes.filter { it.plays && !it.isLive && it.source != "file" && MusicStore.file(it)?.kind != format.name }
        if (wanted.isEmpty()) { done?.invoke(); if (!quietly) Player.say(if (tunes.size == 1) "You already have this one." else "You already have all of these."); return }
        val id = UUID.randomUUID().toString()
        enqueue(if (wanted.size == 1) "Saving ${wanted[0].title}" else "Saving ${wanted.size} songs", lane = Lane.music, id = id, dropped = done) {
            var home = File(Paths.documents, "Music")
            if (folder != null) home = File(home, Paths.clean(folderName(folder, "Songs")))
            home.mkdirs()
            val saved = ArrayList<File>()
            val failed = ArrayList<String>()
            var reason = ""
            try {
                for ((n, tune) in wanted.withIndex()) {
                    currentCoroutineContext().ensureActive()
                    // A long list may outlast the Wi-Fi.
                    if (quietly && !withContext(Dispatchers.Main) { Offline.mayFetch }) break
                    withContext(Dispatchers.Main) { update(id) { it.copy(part = n, parts = wanted.size) } }
                    val work = Paths.temporary()
                    try {
                        val made = Music.keep(tune, format, height, folder != null && tune.number != null, work)
                        val file = File(made.file)
                        val target = Paths.unique(file.name, home)
                        Paths.move(file, target)
                        saved += target
                        withContext(Dispatchers.Main) {
                            MusicStore.downloaded(tune, target, made.format, format)
                            if (made.item.id != tune.id) MusicStore.downloaded(made.item, target, made.format, format)
                        }
                        // So that everything about it is there without internet.
                        Covers.keep(tune)
                        if (format != SongFormat.mp4) try { Music.lyrics(tune) } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                    } catch (e: CancellationException) { throw e } catch (e: Exception) {
                        if (wanted.size == 1 && !quietly) throw e
                        failed += tune.title
                        reason = e.told
                    } finally { work.deleteRecursively() }
                }
            } finally { done?.let { App.scope.launch { it() } } }
            tell(saved)
            if (quietly) return@enqueue Made(emptyList())
            val first = saved.firstOrNull() ?: throw AppError(reason)
            val note = if (failed.isEmpty()) null else "${saved.size} saved. ${failed.size} didn't work: ${failed.take(5).joinToString(", ")}${if (failed.size > 5) "…" else ""}.\n\n$reason"
            Made(listOf(if (wanted.size == 1) first else home), note)
        }
    }

    private fun summary(done: Downloader.Fetched): String? {
        val lines = ArrayList<String>()
        if (done.stopped) lines += "Stopped. ${done.saved} were saved and are in the folder."
        if (done.failed > 0) lines += "${done.failed} didn't work: ${done.reason}"
        if (done.saved == 0 && done.skipped > 0) lines += "Nothing new: you already have all ${done.skipped}."
        if (done.saved == 0 && done.skipped == 0 && done.failed == 0) lines += "There was nothing to download here."
        if (lines.isNotEmpty() && done.saved > 0 && !done.stopped) lines.add(0, "${done.saved} saved.")
        return lines.joinToString("\n\n").ifEmpty { null }
    }

    fun move(files: List<File>, folder: File) {
        // A folder that's let go of above itself stays where it is.
        val (far, near) = files.filter { it.parentFile != folder && Paths.inside(folder, it) == null }.partition { Vault.holds(it) != Vault.holds(folder) }
        if (far.isNotEmpty()) cross(far, folder)
        val slow = near.filter { file ->
            val target = Paths.unique(file.name, folder)
            if (!Paths.rename(file, target)) return@filter true
            MusicStore.moved(file, target); pinned(file, target); tell(listOf(target))
            false
        }
        if (slow.isNotEmpty()) cross(slow, folder)
        result = null
        version++
    }

    /** Into Private or out of it, to a memory card or back. That's another storage, so they're copied, and only then the old ones go. */
    private fun cross(files: List<File>, folder: File) {
        val hides = Vault.holds(folder)
        enqueue(if (files.size == 1) "Moving ${files[0].name}" else "Moving ${files.size} items", if (files.size == 1) files[0].name else "", isPrivate = hides || files.any(Vault::holds)) { progress ->
            val whole = files.sumOf { file -> file.walk().filter(File::isFile).sumOf(File::length) }.coerceAtLeast(1)
            var done = 0L
            var told = 0L
            val me = currentCoroutineContext()
            for (file in files) {
                me.ensureActive()
                folder.mkdirs()
                val target = Paths.unique(file.name, folder)
                try {
                    Paths.copy(file, target) { bytes ->
                        me.ensureActive()
                        done += bytes
                        // Nobody sees more steps than these.
                        val step = done * 200 / whole
                        if (step != told) { told = step; progress(step / 200.0) }
                    }
                } catch (e: Throwable) { target.deleteRecursively(); throw e }
                if (!file.deleteRecursively()) throw AppError("The original of “${file.name}” couldn't be deleted. It's in both places now.")
                withContext(Dispatchers.Main) {
                    if (hides) { MusicStore.forget(file); MusicStore.deleted(file) } else MusicStore.moved(file, target)
                    pinned(file, if (hides) null else target)
                    tell(if (hides) listOf(file) else listOf(file, target))
                }
            }
            Made(emptyList())
        }
    }

    fun convert(files: List<File>, format: String, group: String, options: ConvertOptions) {
        for (file in files) {
            val folder = file.parentFile ?: Paths.documents
            enqueue("Converting ${file.name} to $format", file.name, retry = { convert(listOf(file), format, group, options.copy(password = it)) }) { progress ->
                val made = Converter.convert(file, FileKind.detect(file), format, group, options, Paths.temporary(), progress)
                currentCoroutineContext().ensureActive()
                Made(keep(made, Paths.stem(file.name), folder))
            }
        }
    }

    /** Moves finished files next to the original; several files get a folder of their own. */
    fun keep(made: List<File>, name: String, folder: File): List<File> {
        val here = Paths.remaining(folder)
        if (made.size == 1) { val target = Paths.unique(made[0].name, here); Paths.move(made[0], target); return listOf(target) }
        val home = Paths.unique(name, here)
        home.mkdirs()
        for (item in made) Paths.move(item, File(home, Paths.clean(item.name)))
        return listOf(home)
    }

    fun extract(file: File, only: Set<String>? = null, password: String? = null) {
        val folder = file.parentFile ?: Paths.documents
        enqueue("Extracting ${file.name}", file.name, retry = { extract(file, only, it) }) { progress ->
            val work = Paths.temporary()
            val damage = Archive.extract(file, work, password, only, progress)
            val items = work.listFiles().orEmpty().toList()
            if (items.isEmpty()) throw AppError("This archive is empty.")
            Made(keep(items, Paths.stem(file.name), folder), damage?.summary)
        }
    }

    fun compress(files: List<File>, format: String, options: ConvertOptions) {
        val first = files.firstOrNull() ?: return
        val name = if (files.size == 1) Paths.stem(first.name) else "Archive"
        enqueue("Compressing ${if (files.size == 1) first.name else "${files.size} items"}", name) { progress ->
            val target = File(Paths.temporary(), "$name.$format")
            Archive.create(target, files, format, options.newPassword, progress)
            Made(keep(listOf(target), name, first.parentFile ?: Paths.documents))
        }
    }

    fun combine(files: List<File>) {
        val first = files.firstOrNull() ?: return
        enqueue("Making one PDF") { progress ->
            val target = File(Paths.temporary(), "Combined.pdf")
            Converter.combine(files, target, progress)
            Made(keep(listOf(target), "Combined", first.parentFile ?: Paths.documents))
        }
    }

    /** Into the trash, for 30 days. What's on a memory card or a stick goes at once. */
    fun delete(files: List<File>) {
        val (kept, gone) = files.partition(Trash.shared::takes)
        for (file in kept) try {
            Trash.shared.put(file, MusicStore.downloads(file).takeIf { it.isNotEmpty() }?.let { json.encodeToString(it).encodeToByteArray() })
            deleted(file)
        } catch (e: Exception) { fail(e.told, file.name) }
        // A big folder on a memory card takes a while.
        if (gone.isNotEmpty()) App.scope.launch {
            for (file in gone) try {
                if (!withContext(Dispatchers.IO) { file.deleteRecursively() }) throw AppError("This couldn't be deleted.")
                deleted(file)
            } catch (e: Exception) { fail(e.told, file.name) }
            version++
        }
        if (result in files) result = null
        version++
    }
    private fun deleted(file: File) { MusicStore.deleted(file); pinned(file, null); tell(listOf(file)) }
    /** What deleting these means, for the question before it. */
    fun fate(files: List<File>) = if (files.all(Trash.shared::takes)) "It stays in Recently deleted for 30 days." else "This can't be undone."

    fun restore(items: List<Trash.Item>) {
        for (item in items) try {
            val file = Trash.shared.restore(item)
            Trash.songs(item)?.let { songs -> runCatching { json.decodeFromString<Map<String, MusicStore.Download>>(songs.decodeToString()) }.getOrNull() }?.let { MusicStore.restored(it, item.path, file) }
            tell(listOf(file))
        } catch (e: Exception) { fail(e.told, item.name) }
        version++
    }

    /** For good. */
    fun empty(items: List<Trash.Item>) { App.scope.launch { withContext(Dispatchers.IO) { Trash.shared.remove(items) }; version++ } }

    fun duplicate(files: List<File>) {
        enqueue(if (files.size == 1) "Duplicating ${files[0].name}" else "Duplicating ${files.size} items") {
            Made(files.map { file ->
                currentCoroutineContext().ensureActive()
                val target = Paths.unique(file.name, file.parentFile ?: Paths.documents)
                try { Paths.copy(file, target) } catch (e: Exception) { target.deleteRecursively(); throw e }
                target
            })
        }
    }

    // MARK: Cutting

    fun cut(file: File, part: Cut, exact: Boolean, sound: Boolean) {
        val folder = file.parentFile ?: Paths.documents
        enqueue("Cutting ${file.name}", file.name) { progress -> Made(keep(listOf(Media.cut(file, part, exact, sound, Paths.temporary(), progress)), file.name, folder)) }
    }
    fun ringtone(file: File, part: Cut) {
        val folder = file.parentFile ?: Paths.documents
        val name = Paths.stem(file.name)
        enqueue("Making a ringtone", file.name) { progress ->
            val made = File(Paths.temporary(), "$name ringtone.m4a")
            Media.convert(file, made, "m4a", Quality.best, part.atMost(30.0), true, progress)
            if (!Vault.holds(file)) Ringtones.add(made, name)
            Made(keep(listOf(made), name, folder))
        }
    }
    fun still(file: File, time: Double) {
        val folder = file.parentFile ?: Paths.documents
        enqueue("Saving a picture", file.name) {
            val made = File(Paths.temporary(), Paths.stem(file.name) + ".jpg")
            Media.still(file, time, made)
            Made(keep(listOf(made), file.name, folder))
        }
    }

    // MARK: Pictures

    fun edit(file: File, edit: PictureEdit, over: Boolean) {
        val folder = file.parentFile ?: Paths.documents
        enqueue("Saving ${file.name}", file.name) {
            val made = edit.save(file, Paths.temporary())
            Made(if (over) listOf(replace(file, made)) else keep(listOf(made), file.name, folder))
        }
    }

    fun savePages(file: File, source: PageSource, pages: List<PageStack.Page>, password: String?, over: Boolean, name: String) {
        if (pages.isEmpty()) return
        val folder = file.parentFile ?: Paths.documents
        source.keep()
        enqueue("Saving $name", name) {
            try {
                val made = File(Paths.temporary(), name)
                source.write(pages, made, password)
                Made(if (over) listOf(replace(file, made)) else keep(listOf(made), name, folder))
            } finally { withContext(NonCancellable) { source.leave() } }
        }
    }

    /** Whether the old one is still there after something was saved over it. */
    fun staysAfter(file: File) = !Vault.holds(file) && Trash.shared.takes(file)
    /** Puts [made] in the place of a file. Not on the main thread. */
    fun replace(file: File, made: File): File {
        val folder = file.parentFile ?: Paths.documents
        if (staysAfter(file)) {
            val old = Trash.shared.put(file)
            val target = Paths.unique(made.name, folder)
            try { Paths.move(made, target) } catch (e: Exception) { target.delete(); runCatching { Trash.shared.restore(old) }; throw e }
            App.scope.launch { pinned(file, target); tell(listOf(target)) }
            return target
        }
        // First the new one, so that there's never none.
        val target = Paths.unique(made.name, folder)
        try { Paths.move(made, target) } catch (e: Exception) { target.delete(); throw e }
        if (!file.delete()) { target.delete(); throw AppError("“${file.name}” couldn't be replaced.") }
        val own = File(folder, made.name)
        return if (target != own && !own.exists() && target.renameTo(own)) own else target
    }

    // MARK: Private

    /** The app is left, which closes it: nothing from it stays on screen. */
    fun leavePrivate() {
        if (!Vault.isOpen) return
        Vault.close()
        if (!Vault.isExpectingFiles) path.indexOfFirst(Vault::holds).let { if (it >= 0) { path = path.take(it); isSelecting = false } }
        if (converting?.any(Vault::holds) == true) converting = null
        if (moving?.any(Vault::holds) == true) moving = null
        if (informing?.let(Vault::holds) == true) informing = null
        // Whoever is choosing pages for a private PDF comes back to it, behind the same door.
        if (tool?.file?.let(Vault::holds) == true && !(Vault.isExpectingFiles && tool is Tool.Sorting)) tool = null
        if (result?.let(Vault::holds) == true) result = null
        // The questions for passwords have names of files in them.
        waitingForPassword.removeAll { it.isPrivate }
        if (passwordRequest?.isPrivate == true) passwordAnswered()
    }

    // MARK: At the top

    fun canPin(file: File) = !Paths.inside(file, Paths.documents).isNullOrEmpty()
    fun isPinned(file: File) = Paths.inside(file, Paths.documents) in pins
    fun togglePin(file: File) { val place = Paths.inside(file, Paths.documents); if (!place.isNullOrEmpty()) pins = if (place in pins) pins - place else pins + place }
    /** A file or a folder is somewhere else now, or gone. */
    fun pinned(old: File, new: File?) {
        val from = Paths.inside(old, Paths.documents)
        val now = pins
        if (from.isNullOrEmpty() || now.none { it == from || it.startsWith("$from/") }) return
        val to = new?.let { Paths.inside(it, Paths.documents) }
        pins = now.mapNotNullTo(HashSet()) { pin -> if (pin == from || pin.startsWith("$from/")) to?.plus(pin.drop(from.length)) else pin }
    }

    fun rename(file: File, name: String) {
        val clean = name.trim().replace('/', '-')
        if (clean.isEmpty() || clean == file.name || clean.startsWith(".")) return
        val target = Paths.unique(clean, file.parentFile ?: return)
        try { Paths.move(file, target); MusicStore.moved(file, target); pinned(file, target); tell(listOf(file, target)) } catch (e: Exception) { fail(e.told, file.name) }
        version++
    }

    fun newFolder(): File? {
        val folder = Paths.unique("New Folder", currentFolder)
        if (!folder.mkdirs()) { fail("The folder couldn't be made here."); return null }
        version++
        return folder
    }
}

package com.transformer.anyformat.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.AppError
import com.transformer.anyformat.core.Beside
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.SwiftDate
import com.transformer.anyformat.core.json
import com.transformer.anyformat.core.writeJson
import com.transformer.anyformat.core.writeSafely
import java.io.File
import java.time.LocalDate
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** Puts back what was just taken away. */
class Undo(val act: () -> Unit)

/** What the user keeps: likes, playlists, history, downloads. One small file, the same as on the iPhone. Only for the main thread. */
object MusicStore {
    @Serializable data class Playlist(val id: String = UUID.randomUUID().toString().uppercase(), val name: String, val tunes: List<Tune> = emptyList(),
        /** The user's own cover, by its name in [Beside]. Without one, the covers of the songs are shown. */
        val picture: String? = null,
    )

    @Serializable data class Download(
        val tune: Tune,
        /** Relative to [Paths.documents]. */
        val path: String,
        val format: String? = null,
        /** What was asked for: original, mp3, m4a or mp4. */
        val kind: String? = null,
        @Serializable(with = SwiftDate::class) val date: Long = System.currentTimeMillis(),
    ) { val file: File get() = File(Paths.documents, path) }

    @Serializable data class Contents(
        val liked: List<Tune> = emptyList(), val playlists: List<Playlist> = emptyList(), val recent: List<Tune> = emptyList(),
        /** Saved albums, artists, playlists and stations. */
        val saved: List<Tune> = emptyList(),
        val searches: List<String> = emptyList(), val plays: Map<String, Int> = emptyMap(), val downloads: Map<String, Download> = emptyMap(),
        /** When songs came into the library. */
        val added: Map<String, @Serializable(with = SwiftDate::class) Long> = emptyMap(),
        /** Only in backups; these have their own files. The pictures are written as text (Base64). */
        val taste: Taste? = null, val pictures: Map<String, String>? = null,
    )

    // Read before it becomes a state: the first one who asks may be somebody who's only allowed to look, and then nothing can be changed.
    private var contents by mutableStateOf(read<Contents>(place) ?: Contents())
    var all: Contents
        get() = contents
        private set(value) { contents = value; ids = null; saveSoon() }
    private var saving: Job? = null
    /** What the file holds. Writing a big library takes a while, so nobody who leaves the app waits for the same once more. */
    @Volatile private var written: Contents? = contents
    private val place get() = File(Paths.support, "music.json")
    /** For quick answers about what's liked. */
    private var ids: Set<String>? = null

    /** What was saved in a file. Something that can't be read is put aside, so that nothing writes over it. */
    inline fun <reified T> read(file: File): T? {
        if (!file.isFile) return null
        return try { json.decodeFromString<T>(file.readText()) } catch (_: Exception) {
            file.renameTo(File(file.parentFile, file.nameWithoutExtension + "-unreadable-${System.currentTimeMillis() / 1000}.json"))
            null
        }
    }

    private fun saveSoon() {
        if (!App.hasPhone) return
        saving?.cancel()
        // On a full phone this doesn't work. That's no reason to end the app: the next change tries again.
        saving = App.scope.launch { delay(400); val now = contents; withContext(Dispatchers.IO) { write(now) } }
    }
    /** When something newer has come, that is written in its own time, and nothing older may be written over it. */
    @Synchronized private fun write(now: Contents) { if (now !== written && now === contents) runCatching { place.writeJson(now); written = now } }
    fun save() = write(contents)

    // MARK: Likes and saved things

    fun likes(tune: Tune): Boolean = (ids ?: all.liked.mapTo(HashSet()) { it.id }.also { ids = it }).contains(tune.id)
    fun toggleLike(tune: Tune) {
        val on = !likes(tune)
        if (on) { wantAgain(listOf(tune)); note(listOf(tune)); all = all.copy(liked = listOf(tune) + all.liked) } else all = all.copy(liked = all.liked.filter { it.id != tune.id })
        likeChanged?.invoke(tune, on)
    }
    /** Tells the queue, which picks songs by what's liked. */
    var likeChanged: ((Tune, Boolean) -> Unit)? = null
    /** Several at once. They go in front, like single ones do. */
    fun likeAll(tunes: List<Tune>) {
        val mine = all.liked.mapTo(HashSet()) { it.id }
        val new = tunes.filter { mine.add(it.id) }
        if (new.isEmpty()) return
        wantAgain(new)
        note(new)
        all = all.copy(liked = new + all.liked)
        new.forEach { likeChanged?.invoke(it, true) }
    }
    /** Returns what brings them back. */
    fun unlike(gone: Set<String>): Undo {
        val old = all.liked
        val tunes = old.filter { it.id in gone }
        all = all.copy(liked = old.filter { it.id !in gone })
        tunes.forEach { likeChanged?.invoke(it, false) }
        return Undo { all = all.copy(liked = putBack(gone, old, all.liked)); tunes.forEach { likeChanged?.invoke(it, true) } }
    }

    fun keeps(tune: Tune) = all.saved.any { it.id == tune.id }
    fun toggleSaved(tune: Tune) { if (keeps(tune)) unsave(setOf(tune.id)) else { note(listOf(tune)); all = all.copy(saved = listOf(tune) + all.saved) } }
    fun unsave(gone: Set<String>): Undo {
        val old = all.saved
        all = all.copy(saved = old.filter { it.id !in gone })
        return Undo { all = all.copy(saved = putBack(gone, old, all.saved)) }
    }

    /** Songs come back to where they were. What happened in the meantime stays. */
    fun putBack(gone: Set<String>, old: List<Tune>, now: List<Tune>): List<Tune> {
        val here = now.mapTo(HashSet()) { it.id }
        return now.toMutableList().apply { old.forEachIndexed { place, tune -> if (tune.id in gone && tune.id !in here) add(minOf(place, size), tune) } }
    }

    /** Writes down when songs came. Names from other apps aren't songs yet. */
    private fun note(tunes: List<Tune>) {
        val new = tunes.filter { it.source != "match" }
        if (new.isEmpty()) return
        val mine = HashSet<String>()
        for (tune in all.liked + all.saved) mine += tune.id
        for (list in all.playlists) list.tunes.forEach { mine += it.id }
        val now = System.currentTimeMillis()
        val dates = new.filter { it.id !in mine }.associate { it.id to now }
        if (dates.isNotEmpty()) all = all.copy(added = all.added + dates)
    }
    /** When a song came into the library. Null when it isn't in there, or nobody wrote it down. */
    fun added(tune: Tune): Long? {
        val isHere = likes(tune) || keeps(tune) || all.playlists.any { list -> list.tunes.any { it.id == tune.id } }
        return listOfNotNull(if (isHere) all.added[tune.id] else null, all.downloads[tune.id]?.date).minOrNull()
    }

    // MARK: Playlists

    fun makePlaylist(name: String, tunes: List<Tune> = emptyList()): Playlist {
        val new = Playlist(name = name.trim().ifEmpty { "New playlist" }, tunes = tunes)
        note(tunes)
        all = all.copy(playlists = listOf(new) + all.playlists)
        return new
    }
    fun playlist(id: String) = all.playlists.firstOrNull { it.id == id }
    fun change(id: String, edit: (Playlist) -> Playlist) { all = all.copy(playlists = all.playlists.map { if (it.id == id) edit(it) else it }) }
    /** Returns how many were new. */
    fun add(tunes: List<Tune>, id: String): Int {
        var added = 0
        wantAgain(tunes)
        note(tunes)
        change(id) { list ->
            val have = list.tunes.mapTo(HashSet()) { it.id }
            val new = tunes.filter { have.add(it.id) }
            added = new.size
            list.copy(tunes = list.tunes + new)
        }
        return added
    }
    /** Returns what brings it back, to where it was. */
    fun deletePlaylist(id: String): Undo {
        val place = all.playlists.indexOfFirst { it.id == id }
        if (place < 0) return Undo {}
        val old = all.playlists[place]
        all = all.copy(playlists = all.playlists - old)
        // As long as it can come back, its picture has to stay.
        old.picture?.let { picture -> App.scope.launch { delay(30_000); if (all.playlists.none { it.picture == picture }) Beside.remove("covers", picture) } }
        return Undo { if (playlist(id) == null) all = all.copy(playlists = all.playlists.toMutableList().apply { add(minOf(place, size), old) }) }
    }
    /** Takes songs out of a playlist. Returns what puts them back. */
    fun remove(gone: Set<String>, id: String): Undo {
        val old = playlist(id)?.tunes ?: return Undo {}
        change(id) { list -> list.copy(tunes = list.tunes.filter { it.id !in gone }) }
        return Undo { change(id) { it.copy(tunes = putBack(gone, old, it.tunes)) } }
    }
    /** Takes out one row, also when the same song is in there twice. */
    fun removeAt(place: Int, id: String): Undo {
        val tune = playlist(id)?.tunes?.getOrNull(place) ?: return Undo {}
        change(id) { it.copy(tunes = it.tunes.filterIndexed { n, _ -> n != place }) }
        return Undo { change(id) { it.copy(tunes = it.tunes.toMutableList().apply { add(minOf(place, size), tune) }) } }
    }
    /** A cover of the user's own, as a small JPEG. Null goes back to the covers of the songs. */
    fun setPicture(data: ByteArray?, id: String) {
        val list = playlist(id) ?: return
        // A new name every time, because pictures are kept in memory by their name.
        val name = data?.let { "own:" + UUID.randomUUID().toString().uppercase() }
        if (data != null && name != null) Beside.keep(data, "covers", name)
        change(id) { it.copy(picture = name) }
        list.picture?.let { Beside.remove("covers", it) }
    }

    /** An imported name turned out to be this song. Remembered, so that it's only looked up once. */
    fun found(tune: Tune, name: Tune) { if (name.source == "match") found(mapOf(name.id to tune)) }

    // MARK: Brought along from other apps

    /** Names that turned out to be these songs, by the name's id. */
    fun found(songs: Map<String, Tune>) {
        if (songs.isEmpty()) return
        fun swap(tunes: List<Tune>): List<Tune> = if (tunes.none { it.id in songs }) tunes else tunes.map { songs[it.id] ?: it }.distinctBy { it.id }  // two names can stand for the same song
        all = all.copy(liked = swap(all.liked), saved = swap(all.saved), recent = swap(all.recent), playlists = all.playlists.map { it.copy(tunes = swap(it.tunes)) })
    }
    /** Both go behind what's already there. */
    fun like(tunes: List<Tune>) { note(tunes); val mine = all.liked.mapTo(HashSet()) { it.id }; all = all.copy(liked = all.liked + tunes.filter { it.id !in mine }) }
    fun keep(tunes: List<Tune>) { note(tunes); val mine = all.saved.mapTo(HashSet()) { it.id }; all = all.copy(saved = all.saved + tunes.filter { it.id !in mine }) }
    /** Takes names out of everything. */
    fun forget(names: Set<String>) {
        fun without(tunes: List<Tune>) = tunes.filter { it.id !in names }
        all = all.copy(liked = without(all.liked), saved = without(all.saved), playlists = all.playlists.map { it.copy(tunes = without(it.tunes)) })
    }
    /** Everything that's only known by name so far. */
    val names: List<Tune> get() = (all.playlists.flatMap { it.tunes } + all.liked + all.saved).filter { it.source == "match" }.distinctBy { it.id }

    // MARK: History

    fun played(tune: Tune) {
        all = all.copy(recent = (listOf(tune) + all.recent.filter { it.id != tune.id }).take(300), plays = all.plays + (tune.id to (all.plays[tune.id] ?: 0) + 1))
    }
    val mostPlayed: List<Tune> get() {
        val known = HashMap<String, Tune>()
        for (tune in all.recent + all.liked + all.playlists.flatMap { it.tunes }) known.putIfAbsent(tune.id, tune)
        return all.plays.entries.filter { it.value > 1 }.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenByDescending { it.key }).take(100).mapNotNull { known[it.key] }
    }
    fun forgetHistory() { all = all.copy(recent = emptyList(), plays = emptyMap()) }
    fun searched(text: String) { all = all.copy(searches = (listOf(text) + all.searches.filter { !it.equals(text, true) }).take(20)) }
    fun forgetSearch(text: String?) { all = all.copy(searches = if (text == null) emptyList() else all.searches - text) }

    // MARK: Downloads

    fun downloaded(tune: Tune, file: File, format: String?, kind: SongFormat) {
        val path = inside(file) ?: return
        // The better sound stays the one that's played.
        if (kind == SongFormat.mp4 && file(tune) != null) return
        removed -= tune.id
        all = all.copy(downloads = all.downloads + (tune.id to Download(tune, path, format, kind.name)))
    }
    private fun inside(file: File): String? = Paths.inside(file, Paths.documents)?.ifEmpty { null }
    /** What's saved in this folder, or as this file. */
    fun downloads(at: File): Map<String, Download> {
        val path = inside(at) ?: return emptyMap()
        return all.downloads.filterValues { it.path == path || it.path.startsWith("$path/") }
    }

    /** Songs the user deleted from the phone. Lists that are kept on it leave them out from then on. */
    var removed: Set<String>
        get() = Prefs.texts("removed-downloads").toSet()
        private set(value) { Prefs.set("removed-downloads", value.sorted()) }
    fun wantAgain(tunes: List<Tune>) { val now = removed; if (now.isNotEmpty() && tunes.any { it.id in now }) removed = now - tunes.map { it.id }.toSet() }

    /** A file or a folder got another name or place in this app. */
    fun moved(old: File, new: File) {
        val mine = downloads(old)
        val from = inside(old) ?: return
        val to = inside(new) ?: return
        if (mine.isNotEmpty()) all = all.copy(downloads = all.downloads + mine.mapValues { it.value.copy(path = to + it.value.path.drop(from.length)) })
    }
    /** A file or a folder was deleted in this app. */
    fun deleted(file: File) {
        val mine = downloads(file)
        if (mine.isEmpty()) return
        removed += mine.keys
        all = all.copy(downloads = all.downloads - mine.keys)
    }
    /** Something came back out of the trash, with what [downloads] knew about it. */
    fun restored(mine: Map<String, Download>, from: String, new: File) {
        val to = inside(new) ?: return
        // It may have been saved again in the meantime.
        val back = mine.filterKeys { all.downloads[it]?.file?.isFile != true }.mapValues { it.value.copy(path = to + it.value.path.drop(from.length)) }
        if (mine.isEmpty()) return
        all = all.copy(downloads = all.downloads + back)
        removed -= mine.keys
    }
    /** A file or a folder went into the private folder. Nothing in here may tell any more that it was played. */
    fun forget(file: File) {
        val path = inside(file) ?: file.path
        fun isIt(tune: Tune) = tune.source == "file" && (tune.key == path || tune.key.startsWith("$path/"))
        val now = all
        val known = (now.recent + now.liked + now.saved + now.playlists.flatMap { it.tunes }).filter(::isIt).mapTo(HashSet()) { it.id }
        val ids = known + now.plays.keys.filter { it == Tune.file(file).id }
        if (ids.isNotEmpty()) all = now.copy(recent = now.recent.filterNot(::isIt), liked = now.liked.filterNot(::isIt), saved = now.saved.filterNot(::isIt), plays = now.plays - ids, playlists = now.playlists.map { it.copy(tunes = it.tunes.filterNot(::isIt)) })
        ForYou.forget(::isIt)
        val ahead = Player.comingUp.indices.filterTo(HashSet()) { isIt(Player.comingUp[it].tune) }
        if (ahead.isNotEmpty()) Player.remove(ahead)
        if (Player.queue.any { isIt(it.tune) }) Player.close()
    }
    /** The saved file, if the user hasn't moved or deleted it since. */
    fun file(tune: Tune): Download? = all.downloads[tune.id]?.takeIf { it.file.isFile }
    /** One for each file, also when a song goes by two names. The latest first. */
    val downloads: List<Tune> get() = all.downloads.values.filter { it.file.isFile }.sortedByDescending { it.date }.distinctBy { it.path }.map { it.tune }
    /** All the names saved songs go by. */
    val downloadNames: Set<String> get() = all.downloads.filterValues { it.file.isFile }.keys
    fun removeDownload(tune: Tune) {
        val download = all.downloads[tune.id] ?: return
        if (download.file.exists() && !download.file.delete()) throw AppError("“${download.file.name}” couldn't be deleted.")
        deleted(download.file)
        if (tune.id in all.downloads) all = all.copy(downloads = all.downloads - tune.id)
    }

    // MARK: Backup

    fun backup(taste: Taste): File {
        val pictures = all.playlists.mapNotNull { it.picture }.mapNotNull { name -> Beside.data("covers", name)?.let { name to Base64.getEncoder().encodeToString(it) } }.toMap()
        return File(Paths.fresh(), "Transformer music ${LocalDate.now()}.json").apply { writeSafely(json.encodeToString(all.copy(taste = taste, pictures = pictures.ifEmpty { null })).encodeToByteArray()) }
    }

    /** Adds what's in a backup, also one from the iPhone, to what's here. Nothing gets lost. Returns the taste in it, for [ForYou]. */
    fun restore(data: ByteArray): Taste? {
        val old = runCatching { json.decodeFromString<Contents>(data.decodeToString()) }.getOrNull()
        if (old == null || old.liked.isEmpty() && old.playlists.isEmpty() && old.saved.isEmpty() && old.recent.isEmpty()) throw AppError("This isn't a music backup from Transformer.")
        fun merged(mine: List<Tune>, theirs: List<Tune>): List<Tune> { val have = mine.mapTo(HashSet()) { it.id }; return mine + theirs.filter { have.add(it.id) } }
        for ((name, text) in old.pictures.orEmpty()) if (Beside.data("covers", name) == null) runCatching { Base64.getMimeDecoder().decode(text) }.getOrNull()?.let { Beside.keep(it, "covers", name) }
        val lists = all.playlists.map { mine -> old.playlists.firstOrNull { it.id == mine.id }?.let { mine.copy(tunes = merged(mine.tunes, it.tunes), picture = mine.picture ?: it.picture) } ?: mine }
        all = all.copy(
            liked = merged(all.liked, old.liked), saved = merged(all.saved, old.saved), recent = merged(all.recent, old.recent),
            plays = (all.plays.keys + old.plays.keys).associateWith { maxOf(all.plays[it] ?: 0, old.plays[it] ?: 0) }, downloads = old.downloads + all.downloads, added = old.added + all.added,
            playlists = lists + old.playlists.filter { theirs -> lists.none { it.id == theirs.id } },
        )
        return old.taste
    }

    /** For tests and samples. */
    fun replace(contents: Contents) { all = contents }
}

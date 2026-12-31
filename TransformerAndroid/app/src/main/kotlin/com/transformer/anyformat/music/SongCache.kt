package com.transformer.anyformat.music

import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.SwiftDate
import com.transformer.anyformat.core.hash
import com.transformer.anyformat.core.readJson
import com.transformer.anyformat.core.writeJson
import java.io.File
import kotlinx.serialization.Serializable

/** Songs that were fetched to be played, exactly as the site had them. The oldest go when there's no more room. Reads and writes files: not on the main thread. */
object SongCache {
    @Serializable private data class Note(val ready: Music.Ready, @Serializable(with = SwiftDate::class) val date: Long, val tune: Tune? = null)
    private const val NOTE = "ready.json"
    val home: File get() = File(Paths.caches, "songs")

    /** Megabytes. */
    val limit: Int get() = Prefs.int("song-cache", 1000)

    private fun place(name: String) = File(home, hash(name))
    private fun place(tune: Tune, quality: SoundQuality) = place(tune.id + "|" + quality.name)
    /** Where something may be put. */
    fun folder(name: String): File = place(name).apply { mkdirs() }
    fun folder(tune: Tune, quality: SoundQuality): File = place(tune, quality).apply { mkdirs() }

    fun find(tune: Tune, quality: SoundQuality): Music.Ready? {
        val folder = place(tune, quality)
        val note = File(folder, NOTE).readJson<Note>() ?: return null
        // Addresses stop working after some hours.
        val file = note.ready.file?.let { File(folder, File(it).name) } ?: return note.ready.takeIf { System.currentTimeMillis() - note.date < 3_600_000 * 2 }
        if (!file.isFile) return null
        folder.setLastModified(System.currentTimeMillis())
        return note.ready.copy(file = file.path)
    }

    /** An imported name became a real song: its file goes where that song is looked for from now on. */
    fun claim(ready: Music.Ready, name: Tune, quality: SoundQuality): Music.Ready {
        val old = place(name, quality)
        val new = place(ready.item, quality)
        val file = ready.file
        if (name.source != "match" || old == new || file == null || Paths.inside(File(file), old).isNullOrEmpty()) return ready
        // Maybe it was played before under its real name.
        find(ready.item, quality)?.let { if (it.file != null) { old.deleteRecursively(); return it } }
        new.deleteRecursively()
        return if (old.renameTo(new)) ready.copy(file = File(new, File(file).name).path) else ready
    }

    fun remember(ready: Music.Ready, asked: Tune, quality: SoundQuality) {
        if (ready.live == true) return
        val note = Note(ready, System.currentTimeMillis(), if (asked.source == "match") ready.item else asked)
        for (name in setOf(asked.id, ready.item.id)) {
            // The file is only in the folder it was fetched into.
            val folder = place("$name|${quality.name}")
            if (ready.file == null || !Paths.inside(File(ready.file), folder).isNullOrEmpty()) runCatching { File(folder, NOTE).writeJson(note) }
        }
    }

    /** Songs that are here from beginning to end, the latest first. */
    fun songs(): List<Tune> = all().sortedByDescending { it.date }.mapNotNull { one ->
        val note = File(one.folder, NOTE).readJson<Note>() ?: return@mapNotNull null
        if (note.ready.file?.let { File(one.folder, File(it).name).isFile } != true) return@mapNotNull null
        // Under the name it was asked for, because that's how it's found again; with what the site knows about it.
        val tune = note.ready.item.copy(key = note.tune?.key ?: note.ready.item.key, source = note.tune?.source ?: note.ready.item.source)
        tune.takeIf { it.source != "file" }
    }.distinctBy { it.id }

    fun forget(tune: Tune, quality: SoundQuality) { place(tune, quality).deleteRecursively() }

    private class Kept(val folder: File, val size: Long, val date: Long)
    private fun all(): List<Kept> = home.listFiles().orEmpty().filter { it.isDirectory }.map { folder -> Kept(folder, folder.listFiles().orEmpty().sumOf { it.length() }, folder.lastModified()) }
    val size: Long get() = all().sumOf { it.size }

    /** [keeping]: folders of what's playing now or next. */
    fun prune(keeping: List<File> = emptyList()) {
        var room = limit.toLong() shl 20
        val safe = keeping.mapTo(HashSet()) { it.name }
        val old = System.currentTimeMillis() - 86_400_000
        for (one in all().sortedByDescending { it.date }) {
            if (one.folder.name in safe) continue
            room -= one.size
            // An empty one was made for a song that never came.
            if (room < 0 || one.size == 0L && one.date < old) one.folder.deleteRecursively()
        }
    }
    fun clear() { home.deleteRecursively() }
}

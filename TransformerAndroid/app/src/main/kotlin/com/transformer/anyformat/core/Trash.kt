package com.transformer.anyformat.core

import java.io.File
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.Serializable

/** What was deleted in the last 30 days. It lies in a hidden folder next to the user's files, so putting something away
 *  or getting it back only changes its address and takes no time. */
class Trash(val documents: File) {
    @Serializable data class Item(
        /** Also the name of the folder it lies in, because two things in here can have the same name. */
        val id: String,
        val name: String,
        /** Where it was, seen from the first folder. That one is "", and places outside of it begin with "/". */
        val folder: String,
        @Serializable(with = SwiftDate::class) val date: Long,
        /** What the music library knew about the songs in it. */
        val songs: String? = null,
    ) { val path: String get() = if (folder.isEmpty()) name else "$folder/$name" }

    val home: File get() = File(documents, ".trash")
    private val index: File get() = File(home, "index.json")
    private fun place(id: String) = File(home, id)
    fun file(item: Item) = File(place(item.id), item.name)

    /** The newest first. */
    fun items(): List<Item> = runCatching { json.decodeFromString<List<Item>>(index.readText()) }.getOrDefault(emptyList()).filter { file(it).exists() }.sortedByDescending { it.date }
    private fun save(items: List<Item>) { home.mkdirs(); index.writeJson(items) }

    /** Only what's in the same memory can be put away without being copied. What's in the trash already isn't put into it again. */
    fun takes(file: File): Boolean {
        if (file.startsWith(home)) return false
        val phone = if (App.hasPhone) runCatching { android.os.Environment.getExternalStorageDirectory() }.getOrNull() else null
        return file.startsWith(documents) || phone != null && file.startsWith(phone) && documents.startsWith(phone)
    }

    fun put(file: File, songs: ByteArray? = null, now: Long = System.currentTimeMillis()): Item = synchronized(lock) {
        if (!file.exists()) throw AppError("“${file.name}” isn't there any more.")
        val parent = file.absoluteFile.parentFile!!
        val item = Item(UUID.randomUUID().toString(), file.name, Paths.inside(parent, documents) ?: parent.path, now, songs?.let { Base64.getEncoder().encodeToString(it) })
        if (!place(item.id).mkdirs()) throw AppError("“${file.name}” couldn't be deleted.")
        if (!file.renameTo(file(item))) { place(item.id).delete(); throw AppError("“${file.name}” couldn't be deleted.") }
        save(listOf(item) + items())
        item
    }

    /** Back to where it was. The folder is made again if it's gone. */
    fun restore(item: Item): File = synchronized(lock) {
        val old = if (Paths.isWhole(item.folder)) File(item.folder) else if (item.folder.isEmpty()) documents else File(documents, item.folder)
        // By now a file can have the folder's name. Then it goes to the top.
        val folder = if (old.isDirectory || old.mkdirs()) old else documents
        val target = Paths.unique(item.name, folder)
        if (!file(item).renameTo(target)) throw AppError("“${item.name}” couldn't be put back.")
        drop(listOf(item))
        place(item.id).deleteRecursively()
        target
    }

    /** For good. With big folders this takes a moment. */
    fun remove(gone: List<Item>) {
        // The files go first: on a full phone there's no room for a new list before that.
        for (item in gone) place(item.id).deleteRecursively()
        synchronized(lock) { drop(gone) }
    }

    /** Takes them off the list. When that can't be written, the old one does: nobody gets to see what isn't there any more. */
    private fun drop(gone: List<Item>) { val ids = gone.mapTo(HashSet()) { it.id }; val rest = items().filter { it.id !in ids }; runCatching { save(rest) } }

    /** At launch: what's older than 30 days goes for good. What isn't on the list, because the app was stopped in between, gets onto it. */
    fun clean(now: Long = System.currentTimeMillis()) {
        val all = synchronized(lock) {
            val known = items()
            val ids = known.mapTo(HashSet()) { it.id }
            val lost = home.listFiles().orEmpty().filter { it.isDirectory && it.name !in ids }.mapNotNull { place ->
                place.list()?.firstOrNull()?.let { Item(place.name, it, "", now) }.also { if (it == null) place.delete() }
            }
            (known + lost).also { if (lost.isNotEmpty()) runCatching { save(it) } }
        }
        val old = all.filter { now - it.date > DAYS * DAY }
        if (old.isNotEmpty()) remove(old)
    }

    companion object {
        const val DAYS = 30
        private const val DAY = 86_400_000L
        val shared by lazy { Trash(Paths.documents) }
        /** The list is read, changed and written again, and cleaning up happens on the side. */
        private val lock = Any()
        /** Days until it's gone for good. */
        fun left(item: Item, now: Long = System.currentTimeMillis()): Int = maxOf(0, DAYS - ((now - item.date) / DAY).toInt())
        fun songs(item: Item): ByteArray? = item.songs?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }
    }
}

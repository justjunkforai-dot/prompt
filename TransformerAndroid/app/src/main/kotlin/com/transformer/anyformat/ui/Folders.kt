package com.transformer.anyformat.ui

import android.icu.text.Collator
import android.icu.text.RuleBasedCollator
import android.text.format.Formatter
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.FileKind
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Vault
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** One line of a folder. Everything that needs the disk is read when it's made. */
data class FileItem(val file: File, val kind: FileKind, val size: Long, val date: Long, val detail: String) {
    val name: String get() = file.name
    /** Under which its small picture is kept: another one as soon as the file changes. */
    val picture: String get() = "${file.path}|$date|$size"

    companion object {
        /** Not on the main thread. */
        fun of(file: File, dates: DateFormat = DateFormat.getDateInstance(DateFormat.MEDIUM)): FileItem {
            val kind = FileKind.quick(file)
            val date = file.lastModified()
            if (kind == FileKind.FOLDER) return FileItem(file, kind, 0, date, countText(file.list()?.count { !it.startsWith(".") } ?: 0))
            val size = file.length()
            return FileItem(file, kind, size, date, sizeText(size) + " · " + dates.format(Date(date)))
        }
    }
}

fun sizeText(bytes: Long): String = Formatter.formatShortFileSize(App.context, bytes)
fun countText(count: Int) = if (count == 1) "1 item" else "$count items"

/** What's in folders, in the order the user wants. */
object Folders {
    /** The last folders, so that going back shows them at once and at the same place. */
    private val known = LruCache<String, List<FileItem>>(40)
    fun known(folder: File): List<FileItem>? = known[folder.path]

    /** Nothing when Android doesn't let anybody look. Not on the main thread. */
    fun list(folder: File, sort: String): List<FileItem>? {
        val files = folder.listFiles() ?: return if (folder.isDirectory) null else emptyList()
        val dates = DateFormat.getDateInstance(DateFormat.MEDIUM)
        return sorted(files.filter { !it.name.startsWith(".") }.map { FileItem.of(it, dates) }, sort).also { known.put(folder.path, it) }
    }

    /** "Photo 9" comes before "Photo 10", and big and small letters are the same. */
    private val letters: Collator by lazy { Collator.getInstance().apply { (this as? RuleBasedCollator)?.numericCollation = true }.freeze() }
    fun <T> byName(items: List<T>, name: (T) -> String): List<T> = items.map { letters.getCollationKey(name(it)) to it }.sortedWith { a, b -> a.first.compareTo(b.first) }.map { it.second }

    /** Folders first. */
    fun sorted(items: List<FileItem>, sort: String): List<FileItem> {
        val (folders, files) = items.partition { it.kind == FileKind.FOLDER }
        fun order(list: List<FileItem>) = when (sort) { "name" -> byName(list) { it.name }; "size" -> list.sortedByDescending { it.size }; else -> list.sortedByDescending { it.date } }
        return order(folders) + order(files)
    }

    private const val ENOUGH = 1000
    /** Everything below [folder] with [words] in its name, without what's in the folder itself. */
    suspend fun below(folder: File, words: String): List<FileItem> {
        val found = ArrayList<FileItem>()
        val dates = DateFormat.getDateInstance(DateFormat.MEDIUM)
        val waiting = ArrayDeque(folder.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") })
        while (waiting.isNotEmpty() && found.size < ENOUGH) {
            currentCoroutineContext().ensureActive()
            val here = waiting.removeFirst()
            for (file in here.listFiles().orEmpty()) {
                if (file.name.startsWith(".")) continue
                if (file.isDirectory) waiting += file
                if (file.name.contains(words, ignoreCase = true)) found += FileItem.of(file, dates).let { it.copy(detail = "in ${here.toRelativeString(folder)} · ${it.detail}") }
            }
        }
        return found
    }

    fun title(folder: File): String = if (folder == Paths.documents) "Transformer" else if (folder == Vault.home) "Private" else Everywhere.places.firstOrNull { it.folder == folder }?.name ?: folder.name
}

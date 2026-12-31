package com.transformer.anyformat.ui

import android.content.Intent
import android.icu.text.Collator
import android.icu.text.RuleBasedCollator
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.Settings
import android.text.format.Formatter
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.FileKind
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Vault
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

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

/** The rest of the phone, for those who want this app to be a file manager: memory, cards and sticks. Android asks for that separately. */
object Everywhere {
    data class Place(val name: String, val folder: File, val isCard: Boolean)

    private val isAllowed: Boolean get() = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() else Permissions.has(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
    /** Empty until it's allowed. */
    var places by mutableStateOf<List<Place>>(emptyList()); internal set

    /** Cards and sticks come and go. */
    suspend fun look() {
        // While no memory is mounted at all, nobody can tell.
        val now = withContext(Dispatchers.IO) { runCatching { if (isAllowed) mounted() else emptyList() }.getOrNull() } ?: return
        if (now != places) places = now
    }
    private fun mounted(): List<Place> {
        val phone = Environment.getExternalStorageDirectory()
        val cards = App.context.getSystemService(StorageManager::class.java).storageVolumes.filter { !it.isPrimary && it.state == Environment.MEDIA_MOUNTED }.mapNotNull { volume ->
            val folder = if (Build.VERSION.SDK_INT >= 30) volume.directory else volume.uuid?.let { File("/storage/$it") }
            folder?.takeIf { it.isDirectory }?.let { Place(volume.getDescription(App.context) ?: it.name, it, true) }
        }
        return listOf(Place("This phone", phone, false)) + cards
    }

    /** Opens the page of the system where it can be turned on. */
    fun ask() {
        if (Build.VERSION.SDK_INT < 30) return Permissions.ask(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) { Library.changed() }
        val own = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${App.context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { App.context.startActivity(own) }.recoverCatching { App.context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Library.fail("This phone has no page for that. Look in Settings under Apps, Special access, All files access.") }
    }
}

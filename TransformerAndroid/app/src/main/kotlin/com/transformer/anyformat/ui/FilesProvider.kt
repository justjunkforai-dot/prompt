package com.transformer.anyformat.ui

import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Point
import android.os.CancellationSignal
import android.os.FileObserver
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import com.transformer.anyformat.R
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.FileKind
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.music.MusicStore
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/** Shows Transformer's folder in the system's Files app and wherever other apps open and save files. An id is the way from that folder on. */
class FilesProvider : DocumentsProvider() {
    override fun onCreate() = true

    private val home get() = Paths.documents.canonicalFile
    private fun id(file: File) = file.relativeTo(home).path.ifEmpty { TOP }
    /** Nothing outside of the folder, however the id is written. */
    private fun file(id: String): File {
        val file = if (id == TOP) home else File(home, id).canonicalFile
        if (file != home && !file.path.startsWith(home.path + "/") || !file.exists()) throw FileNotFoundException(id)
        return file
    }
    private fun type(file: File) = if (file.isDirectory) Document.MIME_TYPE_DIR else Share.type(file)
    private fun children(folder: File) = DocumentsContract.buildChildDocumentsUri(AUTHORITY, id(folder))

    // MARK: Looking

    override fun queryRoots(columns: Array<out String>?): Cursor = MatrixCursor(columns ?: roots).apply {
        newRow().add(Root.COLUMN_ROOT_ID, "transformer").add(Root.COLUMN_DOCUMENT_ID, TOP).add(Root.COLUMN_TITLE, context!!.getString(R.string.app)).add(Root.COLUMN_ICON, R.mipmap.icon).add(Root.COLUMN_MIME_TYPES, "*/*")
            .add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY or Root.FLAG_SUPPORTS_CREATE or Root.FLAG_SUPPORTS_IS_CHILD or Root.FLAG_SUPPORTS_SEARCH or Root.FLAG_SUPPORTS_RECENTS).add(Root.COLUMN_AVAILABLE_BYTES, home.usableSpace)
    }
    override fun queryDocument(id: String, columns: Array<out String>?): Cursor = MatrixCursor(columns ?: about).apply { row(file(id)) }
    override fun queryChildDocuments(parent: String, columns: Array<out String>?, order: String?): Cursor {
        val folder = file(parent)
        watch(folder)
        return MatrixCursor(columns ?: about).apply {
            folder.listFiles { f -> !f.name.startsWith(".") }?.forEach { row(it) }
            setNotificationUri(context!!.contentResolver, children(folder))
        }
    }
    override fun queryRecentDocuments(root: String, columns: Array<out String>?): Cursor = some(columns, home.walk().onEnter { !it.name.startsWith(".") }.filter { it.isFile && !it.name.startsWith(".") }.sortedByDescending { it.lastModified() })
    override fun querySearchDocuments(root: String, words: String, columns: Array<out String>?): Cursor = some(columns, home.walk().onEnter { !it.name.startsWith(".") }.filter { it != home && !it.name.startsWith(".") && it.name.contains(words, true) })
    private fun some(columns: Array<out String>?, files: Sequence<File>) = MatrixCursor(columns ?: about).apply { files.take(64).forEach { row(it) } }

    private fun MatrixCursor.row(file: File) {
        val isFolder = file.isDirectory
        var flags = if (isFolder) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE
        if (file != home) flags = flags or Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME or Document.FLAG_SUPPORTS_MOVE
        if (!isFolder && Thumbs.has(FileKind.byName(file.name))) flags = flags or Document.FLAG_SUPPORTS_THUMBNAIL
        newRow().add(Document.COLUMN_DOCUMENT_ID, id(file)).add(Document.COLUMN_DISPLAY_NAME, if (file == home) context!!.getString(R.string.app) else file.name).add(Document.COLUMN_MIME_TYPE, type(file))
            .add(Document.COLUMN_SIZE, if (isFolder) null else file.length()).add(Document.COLUMN_LAST_MODIFIED, file.lastModified()).add(Document.COLUMN_FLAGS, flags)
    }
    override fun getDocumentType(id: String): String = type(file(id))
    override fun isChildDocument(parent: String, id: String): Boolean = runCatching { file(id).startsWith(file(parent)) }.getOrDefault(false)

    /** Tells whoever looks at a folder when something in it changes. Only for the last few: nobody says when they stop looking. */
    private val watched = LinkedHashMap<String, FileObserver>()
    private fun watch(folder: File) = synchronized(watched) {
        if (folder.path in watched) return@synchronized
        val uri = children(folder)
        @Suppress("DEPRECATION") val eye = object : FileObserver(folder.path, CREATE or DELETE or MOVED_FROM or MOVED_TO or CLOSE_WRITE) { override fun onEvent(event: Int, name: String?) { context?.contentResolver?.notifyChange(uri, null) } }
        eye.startWatching()
        watched[folder.path] = eye
        if (watched.size > 5) watched.remove(watched.keys.first())?.stopWatching()
    }

    // MARK: Reading and writing

    override fun openDocument(id: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        val file = file(id)
        val way = ParcelFileDescriptor.parseMode(mode)
        return if ('w' !in mode) ParcelFileDescriptor.open(file, way) else ParcelFileDescriptor.open(file, way, Handler(Looper.getMainLooper())) { Library.changed() }
    }
    override fun openDocumentThumbnail(id: String, size: Point, signal: CancellationSignal?): AssetFileDescriptor {
        val picture = runBlocking { Thumbs.bitmap(file(id), maxOf(size.x, size.y).coerceIn(64, 1024)) } ?: throw FileNotFoundException(id)
        val pipe = openPipeHelper(DocumentsContract.buildDocumentUri(AUTHORITY, id), "image/png", null, picture) { out, _, _, _, bitmap -> runCatching { ParcelFileDescriptor.AutoCloseOutputStream(out).use { bitmap!!.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
        return AssetFileDescriptor(pipe, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    override fun createDocument(parent: String, type: String, name: String): String {
        val folder = file(parent)
        val isFolder = type == Document.MIME_TYPE_DIR
        // Some apps leave the ending to whoever saves the file.
        val ending = if (isFolder || '.' in name) null else MimeTypeMap.getSingleton().getExtensionFromMimeType(type)
        val made = Paths.unique(Paths.clean(if (ending == null) name else "$name.$ending"), folder)
        if (!(if (isFolder) made.mkdirs() else made.createNewFile())) throw FileNotFoundException(name)
        told {}
        return id(made)
    }
    override fun deleteDocument(id: String) {
        val file = file(id)
        if (file == home || !file.deleteRecursively()) throw FileNotFoundException(id)
        revokeDocumentPermission(id)
        told { MusicStore.deleted(file); Library.pinned(file, null) }
    }
    override fun renameDocument(id: String, name: String): String = put(id, Paths.clean(name), file(id).parentFile!!)
    override fun moveDocument(id: String, from: String?, to: String): String = put(id, file(id).name, file(to))
    private fun put(id: String, name: String, folder: File): String {
        val file = file(id)
        if (file == home || folder.startsWith(file)) throw FileNotFoundException(id)
        val target = Paths.unique(name, folder)
        Paths.move(file, target)
        revokeDocumentPermission(id)
        told { MusicStore.moved(file, target); Library.pinned(file, target) }
        return id(target)
    }
    /** The app itself may be open, and likes to know. */
    private fun told(more: () -> Unit) { App.scope.launch(Dispatchers.Main) { more(); Library.changed() } }

    companion object {
        const val AUTHORITY = "com.transformer.anyformat.documents"
        private const val TOP = "."
        private val roots = arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_ICON, Root.COLUMN_FLAGS, Root.COLUMN_MIME_TYPES, Root.COLUMN_AVAILABLE_BYTES)
        private val about = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS)
    }
}

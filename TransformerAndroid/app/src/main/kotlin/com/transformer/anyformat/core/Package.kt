package com.transformer.anyformat.core

import java.io.File
import java.util.zip.ZipFile

/** Reads members of a zip-based document (docx, xlsx, odt, epub…). */
class Package(file: File) : AutoCloseable {
    private val zip: ZipFile? = try { ZipFile(file).takeIf { it.size() > 0 } } catch (e: Exception) { if (App.hasPhone) android.util.Log.w("Transformer", "${file.length()} bytes don't open as a document: $e"); null }
    /** What libarchive still gets out of a broken one. */
    private val rest = HashMap<String, ByteArray>()
    private val names = HashMap<String, String>()

    init {
        if (zip == null) {
            val head = FileKind.readHead(file, 8)
            if (head.size == 8 && head[0] == 0xD0.toByte() && head[1] == 0xCF.toByte()) throw AppError("This document is locked with a password, and that kind of lock can't be opened here.")
            val work = Paths.fresh()
            try { runCatching { Archive.unpackDocument(file, work) }; for (item in work.walk()) if (item.isFile) rest[item.relativeTo(work).path] = item.readBytes() } finally { work.deleteRecursively() }
            if (rest.isEmpty()) {
                // Can it be read at all? Otherwise the phone says why not.
                file.inputStream().use { it.read() }
                throw AppError("This document is damaged.")
            }
        }
        for (name in zip?.entries()?.asSequence()?.filter { !it.isDirectory }?.map { it.name } ?: rest.keys.asSequence()) names[plain(name).lowercase()] = name
    }

    val members: Collection<String> get() = names.values
    /** Paths in documents may start with a slash, go back with "..", and don't care about capitals. */
    private fun plain(path: String): String {
        val out = ArrayList<String>()
        for (part in path.replace('\\', '/').split('/')) if (part == "..") out.removeLastOrNull() else if (part.isNotEmpty() && part != ".") out += part
        return out.joinToString("/")
    }

    fun data(path: String): ByteArray? {
        val name = names[plain(path).lowercase()] ?: return null
        return rest[name] ?: try { zip!!.getInputStream(zip.getEntry(name)).use { it.readBytes() } } catch (_: java.io.IOException) { null }
    }
    fun xml(path: String): XNode? = data(path)?.let { XNode.parse(it) }
    /** Id to target, as in the .rels files of Word, Excel and PowerPoint. */
    fun relations(path: String): Map<String, String> = xml(path)?.all("Relationship").orEmpty().associate { (it["Id"] ?: "") to (it["Target"] ?: "") }
    override fun close() { zip?.close() }
}

object OpenDocument {
    fun write(target: File, type: String, styles: String = "", body: String, media: List<Pair<String, ByteArray>> = emptyList()) {
        val mime = "application/vnd.oasis.opendocument.$type"
        val names = "xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\" xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\" xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\" " +
            "xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\" xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\" xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\" " +
            "xmlns:svg=\"urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0\" xmlns:xlink=\"http://www.w3.org/1999/xlink\""
        val head = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
        val pictures = media.joinToString("") { (path, _) -> "<manifest:file-entry manifest:full-path=\"$path\" manifest:media-type=\"image/${if (path.endsWith("png")) "png" else "jpeg"}\"/>" }
        Archive.zip(target) {
            add("mimetype", mime.encodeToByteArray(), stored = true)
            add("META-INF/manifest.xml", "$head<manifest:manifest xmlns:manifest=\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\" manifest:version=\"1.2\"><manifest:file-entry manifest:full-path=\"/\" manifest:version=\"1.2\" manifest:media-type=\"$mime\"/>" +
                "<manifest:file-entry manifest:full-path=\"content.xml\" manifest:media-type=\"text/xml\"/>$pictures</manifest:manifest>")
            add("content.xml", "$head<office:document-content $names office:version=\"1.2\"><office:automatic-styles>$styles</office:automatic-styles><office:body>$body</office:body></office:document-content>")
            for ((path, data) in media) add(path, data, stored = true)
        }
    }
}

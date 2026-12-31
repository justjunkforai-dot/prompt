package com.transformer.anyformat.core

import android.graphics.Bitmap
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination
import java.io.File
import java.util.IdentityHashMap
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The pages of a PDF while they're being sorted. Nothing is written before the user saves. */
data class PageStack(val pages: List<Page> = emptyList()) {
    /** Which PDF it comes from, which page it is there, and quarter turns clockwise on top of how it's turned already. */
    data class Page(val source: Int, val number: Int, val turns: Int = 0, val id: String = UUID.randomUUID().toString())

    fun add(count: Int, source: Int) = PageStack(pages + List(count) { Page(source, it) })
    /** Takes the place of another page. The ones in between move up. */
    fun move(id: String, to: String): PageStack {
        val from = pages.indexOfFirst { it.id == id }
        val other = pages.indexOfFirst { it.id == to }
        return if (from < 0 || other < 0 || from == other) this else PageStack(pages.toMutableList().apply { add(other, removeAt(from)) })
    }
    fun move(id: String, by: Int): PageStack = pages.getOrNull(pages.indexOfFirst { it.id == id }.let { if (it < 0) it else it + by })?.let { move(id, it.id) } ?: this
    fun turn(ids: Set<String>) = PageStack(pages.map { if (it.id in ids) it.copy(turns = it.turns + 1) else it })
    fun remove(ids: Set<String>) = PageStack(pages.filter { it.id !in ids })
}

/** The PDFs the pages come from. One question at a time: they can't be asked from two sides. */
class PageSource {
    private val documents = ArrayList<Pdf>()
    private val one = Mutex()
    /** The screen, and what's still being saved after it has closed. */
    private var users = 1

    private suspend fun <T> asked(body: suspend () -> T): T = withContext(Dispatchers.IO) { one.withLock { body() } }

    /** Returns which one it is, and how many pages it has. */
    suspend fun add(file: File, password: String? = null): Pair<Int, Int> = asked {
        val pdf = Pdf.open(file, password)
        documents += pdf
        documents.size - 1 to pdf.pageCount
    }
    /** How a page looks before it's turned. */
    suspend fun picture(page: PageStack.Page, side: Int): Bitmap? = asked { runCatching { documents.getOrNull(page.source)?.page(page.number, side) }.getOrNull() }

    fun keep() = synchronized(this) { users++ }
    suspend fun leave() { if (synchronized(this) { --users } == 0) asked { documents.forEach { it.close() }; documents.clear() } }

    /** A new PDF with these pages in this order. Without a password anybody can open it. */
    suspend fun write(pages: List<PageStack.Page>, target: File, password: String? = null) = asked {
        if (!password.isNullOrEmpty() && !isPossible(password)) throw AppError(IMPOSSIBLE)
        if (pages.isEmpty()) throw AppError("The PDF couldn't be saved.")
        val out = PDDocument(MemoryUsageSetting.setupTempFileOnly().setTempDir(Paths.caches))
        try {
            val new = IdentityHashMap<COSBase, PDPage>()
            for (wanted in pages) {
                currentCoroutineContext().ensureActive()
                val old = documents.getOrNull(wanted.source)?.doc?.getPage(wanted.number) ?: throw AppError("Page ${wanted.number + 1} couldn't be read.")
                val copy = out.importPage(old)
                old.resources?.let { copy.resources = it }
                copy.rotation = (old.rotation + wanted.turns * 90) % 360
                new[old.cosObject] = copy
            }
            // Everything that leads to other pages has to lead to the new ones: a page that was taken out would still be in the file otherwise.
            for (wanted in pages) { val doc = documents[wanted.source].doc; val old = doc.getPage(wanted.number); Notes.renew(doc, old, new.getValue(old.cosObject), new) }
            documents.firstOrNull()?.doc?.documentInformation?.let { out.documentInformation = PDDocumentInformation(COSDictionary(it.cosObject)) }
            if (!password.isNullOrEmpty()) out.protect(StandardProtectionPolicy(password, password, AccessPermission()).apply { encryptionKeyLength = 256 })
            out.save(target)
        } catch (_: java.io.IOException) { throw AppError("The PDF couldn't be saved.") } finally { runCatching { out.close() } }
    }

    companion object {
        /** What every program can unlock. */
        fun isPossible(password: String) = password.all { it.code in 32..126 } && password.length <= 32
        const val IMPOSSIBLE = "The password of a PDF can only have plain English letters, digits and symbols, and 32 of them at most."
    }
}

/** What lies on a page: links, notes, the boxes of forms. They know their page and each other. */
private object Notes {
    private val gone = listOf(COSName.B, COSName.getPDFName("AA"), COSName.getPDFName("StructParents"))

    fun renew(doc: PDDocument, old: PDPage, page: PDPage, pages: Map<COSBase, PDPage>) {
        for (key in gone) page.cosObject.removeItem(key)
        val notes = old.cosObject.getDictionaryObject(COSName.ANNOTS) as? COSArray ?: return
        val copies = IdentityHashMap<COSBase, COSDictionary>()
        for (n in 0 until notes.size()) (notes.getObject(n) as? COSDictionary)?.let { copies[it] = COSDictionary(it) }
        val kept = COSArray()
        for (n in 0 until notes.size()) {
            val note = copies[notes.getObject(n)] ?: continue
            note.setItem(COSName.P, page)
            for (name in listOf("Popup", "IRT", "Parent")) {
                val key = COSName.getPDFName(name)
                val other = note.getDictionaryObject(key) ?: continue
                val copy = copies[other]
                if (copy != null) note.setItem(key, copy) else {
                    // A box in a form shares its name and its value with others of its kind.
                    if (name == "Parent" && other is COSDictionary) for (shared in listOf("FT", "T", "V", "Ff", "DA", "MK", "Opt")) COSName.getPDFName(shared).let { if (!note.containsKey(it)) other.getItem(it)?.let { value -> note.setItem(it, value) } }
                    note.removeItem(key)
                }
            }
            if (leads(doc, note, pages)) kept.add(note)
        }
        page.cosObject.setItem(COSName.ANNOTS, kept)
    }

    /** False for a link to a page that isn't there any more. */
    private fun leads(doc: PDDocument, note: COSDictionary, pages: Map<COSBase, PDPage>): Boolean {
        fun new(place: COSBase): COSArray? {
            val found = (if (place is COSArray) place else runCatching { (PDDestination.create(place) as? PDNamedDestination)?.let { doc.documentCatalog.findNamedDestinationPage(it)?.cosObject as? COSArray } }.getOrNull()) ?: return null
            if (found.size() == 0) return null
            val target = pages[found.getObject(0)] ?: return null
            return COSArray().apply { add(target); for (n in 1 until found.size()) add(found.getObject(n)) }
        }
        note.getDictionaryObject(COSName.DEST)?.let { note.setItem(COSName.DEST, new(it) ?: return false) }
        val action = note.getDictionaryObject(COSName.A) as? COSDictionary ?: return true
        if (action.getNameAsString(COSName.S) != "GoTo") return true
        val place = action.getDictionaryObject(COSName.D) ?: return true
        note.setItem(COSName.A, COSDictionary(action).apply { setItem(COSName.D, new(place) ?: return false) })
        return true
    }
}

package com.transformer.anyformat.core

import java.io.File

// Word, Excel and PowerPoint as they were until 2003: a small file system in a file, with records of bytes in it.

/** Reads numbers, small end first. Whatever lies outside of the file is an error, which the readers below take for "damaged". */
internal class Bytes(val d: ByteArray) {
    val size get() = d.size
    fun u8(at: Int) = d[at].toInt() and 255
    fun u16(at: Int) = u8(at) or (u8(at + 1) shl 8)
    fun i16(at: Int) = u16(at).toShort().toInt()
    fun i32(at: Int) = u16(at) or (u16(at + 2) shl 16)
    fun f64(at: Int) = Double.fromBits(i32(at).toLong() and 0xFFFFFFFFL or (i32(at + 4).toLong() shl 32))
    fun slice(at: Int, size: Int) = d.copyOfRange(at, at + size)
    fun wide(at: Int, count: Int) = String(d, at, count * 2, Charsets.UTF_16LE)
    fun narrow(at: Int, count: Int, letters: java.nio.charset.Charset = windows) = String(d, at, count, letters)
    companion object {
        val windows: java.nio.charset.Charset = charset("windows-1252")
        fun letters(codepage: Int): java.nio.charset.Charset = runCatching { charset(when (codepage) { 65001 -> "UTF-8"; 932 -> "windows-31j"; 936 -> "GBK"; 949 -> "x-windows-949"; 950 -> "Big5"; 10000, 32768 -> "x-MacRoman"; 0, 1200, 32769 -> "windows-1252"; else -> "windows-$codepage" }) }.getOrDefault(windows)
    }
}

/** The file system: FAT with sectors, as on a floppy disk. */
internal class Compound(file: File) {
    private val b = Bytes(file.readBytes())
    private val sector: Int
    private val fat = ArrayList<Int>()
    private val streams = HashMap<String, Pair<Int, Int>>()
    private val small: IntArray
    private val smallData: ByteArray
    private val limit: Int

    init {
        if (b.size < 512 || b.i32(0) != 0xE011CFD0.toInt()) throw AppError("This document is damaged.")
        sector = 1 shl b.u16(30)
        limit = b.i32(56)
        val tables = (0 until 109).map { b.i32(76 + it * 4) }.toMutableList()
        var more = b.i32(68)
        repeat(b.i32(72).coerceIn(0, 10_000)) { if (more < 0) return@repeat; val at = place(more); for (i in 0 until sector / 4 - 1) tables += b.i32(at + i * 4); more = b.i32(at + sector - 4) }
        for (table in tables) if (table >= 0 && place(table) + sector <= b.size) for (i in 0 until sector / 4) fat += b.i32(place(table) + i * 4)
        val list = Bytes(chain(b.i32(48)))
        // Things that were put into the document have streams of the same names, so only what's right at the top counts.
        val root = 0
        val seen = HashSet<Int>()  // in a broken file the branches of the tree can lead back
        fun walk(entry: Int, depth: Int) {
            if (entry < 0 || (entry + 1) * 128L > list.size || depth > 2000 || !seen.add(entry)) return
            val at = entry * 128
            val name = list.wide(at, (list.u16(at + 64) / 2 - 1).coerceIn(0, 31))
            if (list.u8(at + 66) == 2) streams[name.lowercase()] = list.i32(at + 116) to list.i32(at + 120)
            walk(list.i32(at + 68), depth + 1); walk(list.i32(at + 72), depth + 1)
        }
        val table = Bytes(if (b.i32(60) >= 0) chain(b.i32(60)) else ByteArray(0))
        small = IntArray(table.size / 4) { table.i32(it * 4) }
        smallData = if (list.i32(root + 116) >= 0) chain(list.i32(root + 116)) else ByteArray(0)
        walk(list.i32(root + 76), 0)
    }

    private fun place(n: Int) = (n + 1) * sector
    private fun chain(start: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var n = start
        var left = b.size / sector + 1  // a ring would never end
        while (n >= 0 && left-- > 0 && place(n) < b.size) { out.write(b.d, place(n), minOf(sector, b.size - place(n))); n = fat.getOrElse(n) { -1 } }
        return out.toByteArray()
    }

    fun stream(name: String): Bytes? {
        val (start, size) = streams[name.lowercase()] ?: return null
        if (size >= limit) return Bytes(chain(start).let { if (size < it.size) it.copyOf(size) else it })
        val out = java.io.ByteArrayOutputStream()
        var n = start
        var left = smallData.size / 64 + 1
        while (n >= 0 && left-- > 0 && (n + 1) * 64 <= smallData.size) { out.write(smallData, n * 64, 64); n = small.getOrElse(n) { -1 } }
        return Bytes(out.toByteArray().let { if (size < it.size) it.copyOf(size) else it })
    }

    companion object {
        /** Broken numbers lead anywhere, and there's only one thing to say about that. */
        inline fun <T> reading(what: String, body: () -> T): T = try { body() } catch (e: AppError) { throw e } catch (_: IndexOutOfBoundsException) { throw AppError("This $what is damaged.") } catch (_: IllegalArgumentException) { throw AppError("This $what is damaged.") }
        fun locked(): Nothing = throw AppError("This document is locked with a password, and that kind of lock can't be opened here.")

        /** Pictures are kept as they were put in, between other bytes. The kinds only Windows knows are left out. */
        fun picture(b: Bytes, from: Int, to: Int): ByteArray? {
            for (i in from until minOf(to, b.size) - 8) {
                val png = b.u8(i) == 0x89 && b.u8(i + 1) == 0x50 && b.u8(i + 2) == 0x4E && b.u8(i + 3) == 0x47
                if (png || b.u8(i) == 0xFF && b.u8(i + 1) == 0xD8 && b.u8(i + 2) == 0xFF) return b.slice(i, minOf(to, b.size) - i)
            }
            return null
        }
    }
}

// MARK: - Excel

internal object OldExcel {
    fun read(file: File): List<Sheet> = Compound.reading("spreadsheet") {
        val files = Compound(file)
        val b = files.stream("Workbook") ?: files.stream("Book") ?: throw AppError("This spreadsheet is damaged.")
        read(b)
    }

    /** One text can go on in the next records, and says there again how wide its letters are. */
    private class Texts(val b: Bytes, val parts: List<IntRange>) {
        var part = 0
        var at = parts[0].first
        fun skip(count: Int) { var left = count; while (left > 0) { settle(); val step = minOf(left, parts[part].last + 1 - at); at += step; left -= step } }
        fun settle() { while (at > parts[part].last && part + 1 < parts.size) at = parts[++part].first; if (at > parts[part].last) throw IndexOutOfBoundsException() }
        fun u8(): Int { settle(); return b.u8(at++) }
        fun u16() = u8() or (u8() shl 8)
        fun i32() = u16() or (u16() shl 16)
        fun text(): String {
            var left = u16()
            var flags = u8()
            val styles = if (flags and 8 != 0) u16() else 0
            val extra = if (flags and 4 != 0) i32() else 0
            val out = StringBuilder(left)
            while (left > 0) {
                if (at > parts[part].last) { settle(); flags = b.u8(at++) }
                val wide = flags and 1
                val here = minOf(left, (parts[part].last + 1 - at) / (1 + wide))
                if (here == 0) throw IndexOutOfBoundsException()
                if (wide == 1) out.append(b.wide(at, here)) else for (i in 0 until here) out.append(b.u8(at + i).toChar())
                at += here * (1 + wide)
                left -= here
            }
            skip(styles * 4 + extra)
            return out.toString()
        }
    }

    private fun read(b: Bytes): List<Sheet> {
        val modern = b.u16(4) == 0x0600
        var letters = Bytes.windows
        var from1904 = false
        var shared = emptyList<String>()
        val places = ArrayList<Pair<String, Int>>()
        val codes = HashMap<Int, String>()
        val styles = ArrayList<Int>()
        /** Text with its length in front. [wide]: the length has two bytes. */
        fun text(at: Int, wide: Boolean): String {
            val count = if (wide) b.u16(at) else b.u8(at)
            val start = at + if (wide) 2 else 1
            return if (!modern) b.narrow(start, count, letters) else if (b.u8(start) and 1 == 1) b.wide(start + 1, count) else b.narrow(start + 1, count, Charsets.ISO_8859_1)
        }
        fun records(from: Int, body: (type: Int, at: Int, size: Int) -> Boolean) {
            var at = from
            while (at + 4 <= b.size) { val size = b.u16(at + 2); if (at + 4 + size > b.size || !body(b.u16(at), at + 4, size)) return; at += 4 + size }
        }
        records(0) { type, at, size ->
            when (type) {
                0x2F -> Compound.locked()
                0x42 -> letters = Bytes.letters(b.u16(at))
                0x22 -> from1904 = b.u16(at) == 1
                0x85 -> if (b.u8(at + 5) == 0) places += text(at + 6, false) to b.i32(at)
                0x41E -> codes[b.u16(at)] = text(at + 2, modern)
                0xE0 -> styles += b.u16(at + 2)
                0xFC -> {
                    val parts = arrayListOf(at until at + size)
                    records(at + size) { next, there, more -> if (next == 0x3C) parts += there until there + more; next == 0x3C }
                    val texts = Texts(b, parts)
                    texts.i32()
                    val count = texts.i32()
                    val out = ArrayList<String>()
                    try { while (out.size < count) out += texts.text() } catch (_: IndexOutOfBoundsException) {}
                    shared = out
                }
            }
            type != 0x0A
        }
        if (places.isEmpty()) places += "Sheet" to 0
        return places.map { (name, start) ->
            val rows = ArrayList<ArrayList<String>>()
            fun put(row: Int, column: Int, value: String) {
                while (rows.size <= row) rows += ArrayList<String>()
                val cells = rows[row]
                while (cells.size <= column) cells += ""
                cells[column] = value
            }
            fun number(n: Double, style: Int): String { val id = styles.getOrElse(style) { 0 }; return if (Tables.isDate(id, codes[id])) Tables.date(n + if (from1904) 1462 else 0) else Tables.number(n) }
            /** Numbers squeezed into four bytes. */
            fun rk(at: Int): Double { val v = b.i32(at); val n = if (v and 2 != 0) (v shr 2).toDouble() else Double.fromBits((v and 3.inv()).toLong() shl 32); return if (v and 1 != 0) n / 100 else n }
            var waiting: Pair<Int, Int>? = null
            var depth = 0
            records(start) { type, at, size ->
                val here = { b.u16(at) to b.u16(at + 2) }
                // A diagram on the sheet is a sheet of its own.
                if (type and 0xFF == 0x09 && type <= 0x809) depth++
                if (type == 0x0A && --depth <= 0) return@records false
                if (depth <= 1) when (type) {
                    0x203 -> { val (r, c) = here(); put(r, c, number(b.f64(at + 6), b.u16(at + 4))) }
                    0x27E -> { val (r, c) = here(); put(r, c, number(rk(at + 6), b.u16(at + 4))) }
                    0xBD -> { val (r, c) = here(); for (i in 0 until (size - 6) / 6) put(r, c + i, number(rk(at + 6 + i * 6), b.u16(at + 4 + i * 6))) }
                    0xFD -> { val (r, c) = here(); put(r, c, shared.getOrElse(b.i32(at + 6)) { "" }) }
                    0x204, 0xD6 -> { val (r, c) = here(); put(r, c, text(at + 6, true)) }
                    0x205 -> { val (r, c) = here(); put(r, c, if (b.u8(at + 7) == 1) errors[b.u8(at + 6)] ?: "#N/A" else if (b.u8(at + 6) == 1) "TRUE" else "FALSE") }
                    0x06, 0x206, 0x406 -> {
                        val (r, c) = here()
                        if (b.u16(at + 12) != 0xFFFF) put(r, c, number(b.f64(at + 6), b.u16(at + 4)))
                        else when (b.u8(at + 6)) { 0 -> waiting = r to c; 1 -> put(r, c, if (b.u8(at + 8) == 1) "TRUE" else "FALSE"); 2 -> put(r, c, errors[b.u8(at + 8)] ?: "#N/A") }
                    }
                    0x207 -> waiting?.let { (r, c) -> put(r, c, if (size > 0) text(at, true) else ""); waiting = null }
                }
                true
            }
            Sheet(name, rows)
        }
    }
    private val errors = mapOf(0 to "#NULL!", 7 to "#DIV/0!", 15 to "#VALUE!", 23 to "#REF!", 29 to "#NAME?", 36 to "#NUM!", 42 to "#N/A")
}

// MARK: - Word

internal object OldWord {
    private class Look(val bold: Boolean = false, val italic: Boolean = false, val underline: Boolean = false, val strike: Boolean = false, val hidden: Boolean = false, val size: Int = 0, val picture: Int = -1, val special: Boolean = false)
    private class Shape(val style: Int = 0, val inTable: Boolean = false, val endsRow: Boolean = false, /** Nothing said: as the style has it */ val list: Int? = null, val level: Int? = null)
    private class Style(val heading: Int?, val base: Int, val list: Int?, val level: Int?)

    fun read(file: File): RichDoc = Compound.reading("Word document") {
        val files = Compound(file)
        val w = files.stream("WordDocument") ?: throw AppError("This Word document is damaged.")
        val flags = w.u16(10)
        if (flags and 0x100 != 0) Compound.locked()
        val table = files.stream(if (flags and 0x200 != 0) "1Table" else "0Table")
        // Before 1997 the text was simply there.
        if (w.u16(2) < 101 || table == null) return RichDoc(blocks = RichDoc.paragraphs(w.narrow(w.i32(0x18), (w.i32(0x1C) - w.i32(0x18)).coerceAtLeast(0)).replace(Regex("\u0013[^\u0014\u0015]*\u0014?|\u0015"), "").replace('\u0007', '\t').replace('\r', '\n').filter { it >= ' ' || it in "\t\n" }))
        build(w, table, files.stream("Data"))
    }

    /** Runs of the text by their place in the file: where each begins, where it ends, and what it looks like. */
    private class Runs<T>(val starts: IntArray, val ends: IntArray, val looks: List<T>) {
        fun at(place: Int): Int { val i = starts.binarySearch(place).let { if (it < 0) -it - 2 else it }; return if (i >= 0 && place < ends[i]) i else -1 }
    }
    private fun <T> runs(w: Bytes, table: Bytes, from: Int, size: Int, perPlace: Int, read: (page: Int, index: Int, count: Int) -> T): Runs<T> {
        val pages = (size - 4) / 8
        val found = ArrayList<Triple<Int, Int, T>>()
        for (n in 0 until pages) {
            val page = (table.i32(from + (pages + 1) * 4 + n * 4) and 0x3FFFFF) * 512
            if (page + 512 > w.size) continue
            val count = w.u8(page + 511)
            if ((count + 1) * 4 + count * perPlace > 511) continue
            for (i in 0 until count) found += Triple(w.i32(page + i * 4), w.i32(page + i * 4 + 4), read(page, i, count))
        }
        found.sortBy { it.first }
        return Runs(IntArray(found.size) { found[it].first }, IntArray(found.size) { found[it].second }, found.map { it.third })
    }
    /** Changes to the look, one after the other: a code and what belongs to it. */
    private fun changes(b: Bytes, from: Int, to: Int, body: (code: Int, at: Int) -> Unit) {
        var at = from
        while (at + 2 < to) {
            val code = b.u16(at)
            at += 2
            val size = when (code shr 13) { 0, 1 -> 1; 2, 4, 5 -> 2; 3 -> 4; 7 -> 3; else -> if (code == 0xD608) b.u16(at) + 1 else b.u8(at) + 1 }
            if (at + size > to) return
            body(code, at)
            at += size
        }
    }

    private fun build(w: Bytes, table: Bytes, data: Bytes?): RichDoc {
        val looks = runs(w, table, w.i32(0xFA), w.i32(0xFE), 1) { page, i, count ->
            val at = w.u8(page + (count + 1) * 4 + i) * 2
            if (at == 0) Look() else {
                var bold = false; var italic = false; var strike = false; var underline = false; var hidden = false; var size = 0; var picture = -1; var special = false
                changes(w, page + at + 1, page + at + 1 + w.u8(page + at)) { code, p ->
                    when (code) {
                        0x0835 -> bold = w.u8(p) and 1 == 1; 0x0836 -> italic = w.u8(p) and 1 == 1; 0x0837 -> strike = w.u8(p) and 1 == 1; 0x083C -> hidden = w.u8(p) and 1 == 1
                        0x2A3E -> underline = w.u8(p) != 0; 0x4A43 -> size = w.u16(p); 0x6A03 -> { picture = w.i32(p); special = true }; 0x0855 -> special = w.u8(p) == 1
                    }
                }
                Look(bold, italic, underline, strike, hidden, size, picture, special)
            }
        }
        val shapes = runs(w, table, w.i32(0x102), w.i32(0x106), 13) { page, i, count ->
            var at = page + w.u8(page + (count + 1) * 4 + i * 13) * 2
            if (at == page) Shape() else {
                val size = w.u8(at++).let { if (it == 0) w.u8(at++) * 2 else it * 2 - 1 }
                var inTable = false; var endsRow = false; var list: Int? = null; var level: Int? = null
                changes(w, at + 2, at + size) { code, p -> when (code) { 0x2416 -> inTable = w.u8(p) == 1; 0x2417 -> endsRow = w.u8(p) == 1; 0x460B -> list = w.i16(p); 0x260A -> level = w.u8(p) } }
                Shape(w.u16(at), inTable, endsRow, list, level)
            }
        }
        val maker = Maker(styles(table, w.i32(0xA2), w.i32(0xA6)), numbered(table, w.i32(0x2E2), w.i32(0x2E6), w.i32(0x2EA), w.i32(0x2EE)), data)

        // The text lies in pieces all over the file.
        var at = w.i32(0x1A2)
        val stop = at + w.i32(0x1A6)
        while (at < stop && table.u8(at) == 1) at += 3 + table.u16(at + 1)
        if (at >= stop || table.u8(at) != 2) throw IndexOutOfBoundsException()
        val count = (table.i32(at + 1) - 4) / 12
        at += 5
        var left = w.i32(0x4C)
        for (n in 0 until count) {
            if (left <= 0) break
            val letters = minOf(left, table.i32(at + n * 4 + 4) - table.i32(at + n * 4))
            left -= letters
            val place = table.i32(at + (count + 1) * 4 + n * 8 + 2)
            val narrow = place and 0x40000000 != 0
            val start = if (narrow) (place and 0x3FFFFFFF) / 2 else place
            val width = if (narrow) 1 else 2
            val text = if (narrow) w.narrow(start, letters) else w.wide(start, letters)
            var i = 0
            while (i < letters) {
                val here = start + i * width
                val run = looks.at(here)
                val end = if (run < 0) i + 1 else minOf(letters, i + maxOf(1, (looks.ends[run] - here + width - 1) / width))
                for (j in i until end) maker.add(text[j], if (run < 0) null else looks.looks[run]) { shapes.at(start + j * width).let { if (it < 0) Shape() else shapes.looks[it] } }
                i = end
            }
        }
        return maker.finish()
    }

    /** Which styles are headings (the first ones always, and "Title") and which are lists. */
    private fun styles(t: Bytes, from: Int, size: Int): Map<Int, Style> {
        val out = HashMap<Int, Style>()
        for (n in 1..9) out[n] = Style(n, -1, null, null)
        runCatching {
            val count = t.u16(from + 2)
            val head = t.u16(from + 4)
            var at = from + 2 + t.u16(from)
            for (i in 0 until count) {
                if (at + 4 > from + size) break
                val long = t.u16(at)
                if (long >= head && head >= 10) {
                    val known = t.u16(at + 2) and 0xFFF
                    val kind = t.u16(at + 4)
                    var list: Int? = null
                    // "List Bullet 2" to 5 and "List Number 2" to 5 go inwards without a word about it.
                    var level = if (known in 54..61) (known - 54) % 4 + 1 else null
                    if (kind and 15 == 1) {
                        val looks = at + 2 + head + 4 + t.u16(at + 2 + head) * 2
                        val end = looks + 2 + t.u16(looks)
                        if (end <= at + 2 + long) changes(t, looks + 4, end) { code, p -> when (code) { 0x460B -> list = t.i16(p); 0x260A -> level = maxOf(level ?: 0, t.u8(p)) } }
                    }
                    out[i] = Style(if (known in 1..9) known else if (known == 62) 1 else null, kind shr 4, list, level)
                }
                at += 2 + long + (long and 1)
            }
        }
        return out
    }
    /** For every list: which of its levels count and which have dots. */
    private fun numbered(t: Bytes, from: Int, size: Int, uses: Int, usesSize: Int): Map<Int, List<Boolean>> {
        val out = HashMap<Int, List<Boolean>>()
        if (size > 0 && usesSize > 0) runCatching {
            val kinds = HashMap<Int, List<Boolean>>()
            var at = from + 2 + t.u16(from) * 28
            for (i in 0 until t.u16(from)) {
                val list = from + 2 + i * 28
                kinds[t.i32(list)] = List(if (t.u8(list + 26) and 1 == 1) 1 else 9) {
                    val counts = t.u8(at + 4) !in setOf(23, 255)
                    at += 28 + t.u8(at + 24) + t.u8(at + 25)
                    at += 2 + t.u16(at) * 2
                    counts
                }
            }
            for (i in 0 until t.i32(uses)) kinds[t.i32(uses + 4 + i * 16)]?.let { out[i + 1] = it }
        }
        return out
    }

    private class Maker(val styles: Map<Int, Style>, val numbered: Map<Int, List<Boolean>>, val data: Bytes?) {
        private val doc = DocMaker()
        /** Instructions of the fields that are open; what comes out of a field stands behind them. */
        private val fields = ArrayList<StringBuilder>()
        private val shown = ArrayList<Boolean>()
        private var hasWords = false

        fun add(c: Char, look: Look?, shape: () -> Shape) {
            when (c) {
                '\u0013' -> { fields += StringBuilder(); shown += false; return }
                '\u0014' -> { if (shown.isNotEmpty()) shown[shown.size - 1] = true; return }
                '\u0015' -> { fields.removeLastOrNull(); shown.removeLastOrNull(); return }
            }
            if (shown.lastOrNull() == false) { fields.last().append(c); return }
            if (false in shown) return
            when (c) {
                '\r', '\u0007', '\u000C' -> return end(c, shape())
                '\u0001', '\u0008' -> { val from = data; if (look != null && look.picture >= 0 && from != null) runCatching { Compound.picture(from, look.picture, look.picture + from.i32(look.picture)) }.getOrNull()?.let(RichDoc::picture)?.let(doc::picture); return }
            }
            if (look?.hidden == true || look?.special == true) return
            val letter = when (c) { '\u000B' -> '\n'; '\u001E' -> '-'; '\u001F' -> return; else -> if (c < ' ' && c != '\t') return else c }
            val link = fields.asReversed().firstNotNullOfOrNull { address.find(it)?.groupValues?.get(1) }?.takeIf { ':' in it }
            doc.say(letter, RichDoc.Run("", look?.bold == true, look?.italic == true, look?.underline == true && link == null, look?.strike == true, false, link), look?.size ?: 0)
            hasWords = true
        }

        private fun end(c: Char, shape: Shape) {
            if (shape.inTable) { if (c != '\u0007') doc.line(true, null) else if (shape.endsRow) doc.row() else doc.cell(); hasWords = false; return }
            val chain = generateSequence(styles[shape.style]) { styles[it.base] }.take(20).toList()
            val heading = chain.firstOrNull()?.heading
            val list = shape.list ?: chain.firstNotNullOfOrNull { it.list } ?: 0
            val level = shape.level ?: chain.firstNotNullOfOrNull { it.level } ?: 0
            // A break of the page stands alone, or takes the end of the paragraph with it.
            if (c != '\u000C' || hasWords) doc.line(false, if (heading != null) { runs -> RichDoc.Block.Heading(minOf(heading, 6), runs) } else if (list != 0) { runs -> RichDoc.Block.Item(numbered[list]?.let { it.getOrNull(minOf(level, it.size - 1)) } == true, level.coerceIn(0, 8), runs) } else null)
            if (c == '\u000C') doc.rule()
            hasWords = false
        }
        fun finish() = doc.finish()
    }
    private val address = Regex("HYPERLINK\\s+(?:\\\\l\\s+)?\"([^\"]+)\"")
}

// MARK: - PowerPoint

internal object OldPowerPoint {
    /** A record: how it's called, what's in it, and which one of its kind it is. */
    private class Record(val type: Int, val at: Int, val size: Int, val instance: Int)
    private fun Bytes.records(from: Int, size: Int): List<Record> {
        val out = ArrayList<Record>()
        var at = from
        while (at + 8 <= minOf(from + size, this.size)) { val long = i32(at + 4); if (long < 0 || at + 8 + long > this.size) break; out += Record(u16(at + 2), at + 8, long, u16(at) shr 4); at += 8 + long }
        return out
    }
    /** Words, and from where to where they look how. */
    private class Text(val kind: Int, val text: String) {
        class Paragraph(val end: Int, val level: Int, val hasBullet: Boolean?, val align: Int?)
        class Letters(val end: Int, val style: Int, val size: Int?, val color: Int?)
        val paragraphs = ArrayList<Paragraph>()
        val letters = ArrayList<Letters>()

        fun read(b: Bytes, from: Int, size: Int) {
            var at = from
            fun u16() = b.u16(at).also { at += 2 }
            fun u32() = b.i32(at).also { at += 4 }
            var done = 0
            while (done <= text.length && at + 10 <= from + size) {
                done += u32()
                val level = u16()
                val has = u32()
                fun bit(n: Int) = has shr n and 1 == 1
                val flags = if (has and 15 != 0) u16() else null
                if (bit(7)) u16(); if (bit(4)) u16(); if (bit(6)) u16(); if (bit(5)) u32()
                val align = if (bit(11)) u16() else null
                for (n in intArrayOf(12, 13, 14, 8, 10, 15)) if (bit(n)) u16()
                if (bit(20)) { val stops = u16(); at += stops * 4 }
                if (bit(16)) u16(); if (has shr 17 and 7 != 0) u16(); if (bit(21)) u16()
                paragraphs += Paragraph(done, level.coerceIn(0, 4), if (bit(0)) flags!! and 1 == 1 else null, align)
            }
            done = 0
            while (done <= text.length && at + 8 <= from + size) {
                done += u32()
                val has = u32()
                fun bit(n: Int) = has shr n and 1 == 1
                val style = if (has and 0xFFFF != 0) u16() else 0
                for (n in intArrayOf(16, 21, 22, 23)) if (bit(n)) u16()
                val height = if (bit(17)) u16() else null
                val color = if (bit(18)) u32() else null
                if (bit(19)) u16()
                letters += Letters(done, style and has, height, color)
            }
        }
    }
    /** Shapes have numbers instead of names. */
    private val forms = mapOf(2 to "roundRect", 3 to "ellipse", 4 to "diamond", 5 to "triangle", 6 to "rtTriangle", 7 to "parallelogram", 9 to "hexagon", 13 to "rightArrow", 15 to "homePlate", 20 to "line", 32 to "line", 55 to "chevron", 66 to "leftArrow", 67 to "downArrow", 68 to "upArrow")

    fun read(file: File): SlideShow = Compound.reading("presentation") {
        val files = Compound(file)
        val b = files.stream("PowerPoint Document") ?: throw AppError("This presentation is damaged.")
        val current = files.stream("Current User") ?: throw AppError("This presentation is damaged.")
        if (current.i32(12) == 0xF3D1C4DF.toInt()) Compound.locked()

        // Every time it was saved, only what's new was put at the end, with a list of places.
        val places = HashMap<Int, Int>()
        var edit = current.i32(16)
        var document = 0
        var turns = 0
        while (edit > 0 && turns++ < 1000) {
            if (document == 0) document = b.i32(edit + 8 + 16)
            val list = b.i32(edit + 8 + 12)
            var at = list + 8
            val end = at + b.i32(list + 4)
            while (at + 4 <= end) { val head = b.i32(at); at += 4; val first = head and 0xFFFFF; for (i in 0 until (head ushr 20)) { places.putIfAbsent(first + i, b.i32(at)); at += 4 } }
            edit = b.i32(edit + 8 + 8)
        }
        fun open(id: Int): Record? = places[id]?.let { b.records(it, 8 + b.i32(it + 4)).firstOrNull() }
        val root = open(document) ?: throw AppError("This presentation is damaged.")
        val parts = b.records(root.at, root.size)
        val size = parts.firstOrNull { it.type == 0x03E9 }
        val width = size?.let { b.i32(it.at) } ?: 5760
        val height = size?.let { b.i32(it.at + 4) } ?: 4320

        val stream = files.stream("Pictures")
        val pictures = parts.firstOrNull { it.type == 0x040B }?.let { group -> b.records(group.at, group.size).firstOrNull { it.type == 0xF000 } }?.let { all -> b.records(all.at, all.size).firstOrNull { it.type == 0xF001 } }?.let { store ->
            b.records(store.at, store.size).map { if (it.type == 0xF007 && it.size >= 36) b.i32(it.at + 28) else -1 }
        }.orEmpty()
        fun picture(n: Int): ByteArray? { val at = pictures.getOrNull(n - 1) ?: return null; if (stream == null || at < 0 || at + 8 > stream.size) return null; return Compound.picture(stream, at + 8, at + 8 + stream.i32(at + 4)) }

        fun words(records: List<Record>, found: (Text) -> Unit, other: (Record) -> Unit = {}) {
            var kind = 4
            var last: Text? = null
            fun add(text: String) { last = Text(kind, text).also(found) }
            for (r in records) when (r.type) {
                0x0F9F -> kind = b.i32(r.at)
                0x0FA0 -> add(b.wide(r.at, r.size / 2))
                0x0FA8 -> add(b.narrow(r.at, r.size, Charsets.ISO_8859_1))
                0x0FA1 -> last?.let { try { it.read(b, r.at, r.size) } catch (_: IndexOutOfBoundsException) {} }
                else -> other(r)
            }
        }
        /** What the outline says, slide by slide: the shapes only point at it. */
        val slides = ArrayList<Pair<Int, ArrayList<Text>>>()
        for (list in parts.filter { it.type == 0x0FF0 && it.instance == 0 }) words(b.records(list.at, list.size), { slides.lastOrNull()?.second?.add(it) }) { if (it.type == 0x03F3) slides += b.i32(it.at) to ArrayList() }
        /** The masters, by their numbers. */
        val masters = parts.filter { it.type == 0x0FF0 && it.instance == 1 }.flatMap { b.records(it.at, it.size) }.filter { it.type == 0x03F3 && it.size >= 16 }.associate { b.i32(it.at + 12) to b.i32(it.at) }
        val show = SlideShow(width / 8.0, height / 8.0)
        for ((id, outline) in slides) {
            val slide = SlideShow.Slide()
            show.slides += slide
            val used = HashSet<Int>()
            val inside = open(id)?.let { b.records(it.at, it.size) }.orEmpty()
            val head = inside.firstOrNull { it.type == 0x03EF && it.size >= 22 }
            val master = head?.let { masters[b.i32(it.at + 12)] }?.let(::open)?.let { b.records(it.at, it.size) }.orEmpty()
            val flags = head?.let { b.u16(it.at + 20) } ?: 0
            // Background, words, shadows, titles, areas and three more.
            val scheme = (if (flags and 2 != 0) master else inside).ifEmpty { inside }.firstOrNull { it.type == 0x07F0 && it.instance == 1 && it.size >= 32 }?.let { r -> List(8) { n -> (255 shl 24) or (b.u8(r.at + n * 4) shl 16) or (b.u8(r.at + n * 4 + 1) shl 8) or b.u8(r.at + n * 4 + 2) } }
            fun rgb(n: Int) = (255 shl 24) or ((n and 255) shl 16) or (n and 0xFF00) or (n shr 16 and 255)
            /** In drawings 8 in front means a colour of the scheme, in text it's the number itself. */
            fun paint(n: Int) = if (n ushr 24 == 8) scheme?.getOrNull(n and 255) else rgb(n)
            fun ink(n: Int) = if (n ushr 24 == 0xFE) rgb(n) else scheme?.getOrNull(n ushr 24)
            scheme?.let { slide.color = it[0] }

            fun shapes(records: List<Record>, isMaster: Boolean, place: (SlideShow.Box) -> SlideShow.Box): Unit = records.forEach { r ->
                val within = if (r.type in setOf(0x040C, 0xF002, 0xF003, 0xF004)) b.records(r.at, r.size) else return@forEach
                if (r.type == 0x040C || r.type == 0xF002) return@forEach shapes(within, isMaster, place)
                fun box(list: List<Record>) = list.firstNotNullOfOrNull { part ->
                    when {
                        part.type == 0xF00F && part.size >= 16 -> List(4) { b.i32(part.at + it * 4) }.let { v -> SlideShow.Box(v[0] / 8.0, v[1] / 8.0, (v[2] - v[0]) / 8.0, (v[3] - v[1]) / 8.0) }
                        part.type == 0xF010 && part.size >= 8 -> (if (part.size >= 16) List(4) { b.i32(part.at + it * 4) } else List(4) { b.i16(part.at + it * 2) }).let { v -> SlideShow.Box(v[1] / 8.0, v[0] / 8.0, (v[2] - v[1]) / 8.0, (v[3] - v[0]) / 8.0) }
                        else -> null
                    }
                }
                if (r.type == 0xF003) {
                    // The first one in a group says where it is, and how its inside is measured.
                    val group = within.firstOrNull { it.type == 0xF004 }?.let { b.records(it.at, it.size) }.orEmpty()
                    val outer = box(group)
                    val inner = group.firstOrNull { it.type == 0xF009 && it.size >= 16 }?.let { g -> List(4) { b.i32(g.at + it * 4) / 8.0 } }
                    return@forEach shapes(within, isMaster, if (outer == null || inner == null || inner[2] <= inner[0] || inner[3] <= inner[1]) place else { x ->
                        val sx = outer.w / (inner[2] - inner[0]); val sy = outer.h / (inner[3] - inner[1])
                        place(SlideShow.Box(outer.x + (x.x - inner[0]) * sx, outer.y + (x.y - inner[1]) * sy, x.w * sx, x.h * sy, x.turn))
                    })
                }
                val kind = within.firstOrNull { it.type == 0xF00A && it.size >= 8 }
                val looks = kind?.let { b.i32(it.at + 4) } ?: 0
                if (looks and 0xD != 0) return@forEach  // the group itself, or deleted
                val facts = HashMap<Int, Int>()
                for (part in within) if (part.type == 0xF00B) for (i in 0 until part.instance) { if (i * 6 + 6 > part.size) break; facts[b.u16(part.at + i * 6) and 0x3FFF] = b.i32(part.at + i * 6 + 2) }
                /** Yes or no: the upper half says whether the lower one means anything. */
                fun isOn(fact: Int, bit: Int, usual: Boolean) = facts[fact]?.let { if (it shr (bit + 16) and 1 == 1) it shr bit and 1 == 1 else null } ?: usual
                val fill = if (isOn(0x1BF, 4, true)) facts[0x181]?.let(::paint) else null
                if (looks and 0x400 != 0) { if (isMaster == (flags and 4 != 0)) fill?.let { slide.color = it }; return@forEach }
                // The master's own words only say where something could be written.
                if (isMaster && (flags and 1 == 0 || within.any { it.type == 0xF011 && b.records(it.at, it.size).any { p -> p.type == 0x0BC3 } })) return@forEach
                val line = if (isOn(0x1FF, 3, facts[0x1C0] != null)) paint(facts[0x1C0] ?: 0) else null
                val place2 = box(within)?.let { SlideShow.Box(it.x, it.y, it.w, it.h, (facts[4] ?: 0) / 65536.0) }?.let(place)
                val form = forms[kind?.instance].let { if (it == "line" && (looks and 0x40 != 0) != (looks and 0x80 != 0)) "lineUp" else it ?: "rect" }
                val texts = ArrayList<Text>()
                for (part in within) if (part.type == 0xF00D) words(b.records(part.at, part.size), { texts += it }) { if (it.type == 0x0F9E) { val n = b.i32(it.at); outline.getOrNull(n)?.let { t -> used += n; texts += t } } }
                val out = if (isMaster) slide.decoration else slide.shapes
                val image = facts[0x104]?.let(::picture)?.let(RichDoc::picture)
                if (image != null) out += SlideShow.Shape(place2, picture = image, crop = listOf(0x102, 0x100, 0x103, 0x101).map { (facts[it] ?: 0) / 65536.0 }.takeIf { c -> c.any { it != 0.0 } && c.all { it in 0.0..0.9 } && c[0] + c[2] < 0.95 && c[1] + c[3] < 0.95 })
                val said = texts.filter { it.text.isNotBlank() }
                if (said.isEmpty()) { if (image == null && (fill != null || line != null)) out += SlideShow.Shape(place2, fill = fill, edge = line, edgeWidth = (facts[0x1CB] ?: 9525) / 12700.0, form = form) }
                else for (text in said) out += shape(text, place2, fill, line, (facts[0x1CB] ?: 9525) / 12700.0, form, when (facts[0x87]) { 1, 4 -> 0; 2, 5 -> 1; 0, 3 -> -1; else -> null }, scheme, ::ink)
            }
            shapes(master, true) { it }
            shapes(inside, false) { it }
            // What no shape asked for is on the slide all the same.
            for ((n, text) in outline.withIndex()) if (n !in used && text.text.isNotBlank()) slide.shapes += shape(text, null, null, null, 0.0, "rect", null, scheme, ::ink)
        }
        show
    }

    private fun shape(text: Text, box: SlideShow.Box?, fill: Int?, edge: Int?, width: Double, form: String, anchor: Int?, scheme: List<Int>?, ink: (Int) -> Int?): SlideShow.Shape {
        val isTitle = text.kind == 0 || text.kind == 6
        val isBody = text.kind in setOf(1, 7, 8)
        val words = text.text.trimEnd('\r')
        var start = 0
        val lines = words.split('\r').map { line ->
            val from = start
            val to = from + line.length
            start = to + 1
            val paragraph = text.paragraphs.firstOrNull { from < it.end }
            val level = paragraph?.level ?: 0
            // The sizes PowerPoint starts with, where nothing else is said.
            val usual = if (isTitle) 44 else if (isBody || text.kind == 5) intArrayOf(32, 28, 24, 20, 20)[level] else 18
            val runs = ArrayList<RichDoc.Run>()
            val looks = ArrayList<SlideShow.Look>()
            var at = from
            while (at < to) {
                val l = text.letters.firstOrNull { at < it.end }
                val end = minOf(to, l?.end ?: to)
                val said = words.substring(at, end).replace('\u000B', '\n').filter { it >= ' ' || it == '\t' || it == '\n' }
                if (said.isNotEmpty()) { runs += RichDoc.Run(said, (l?.style ?: 0) and 1 != 0, (l?.style ?: 0) and 2 != 0, (l?.style ?: 0) and 4 != 0); looks += SlideShow.Look((l?.size ?: usual).toDouble(), l?.color?.let(ink) ?: scheme?.get(if (isTitle) 3 else 1)) }
                at = end
            }
            val align = when (paragraph?.align) { 0, 3 -> -1; 1 -> 0; 2 -> 1; else -> if (isTitle || text.kind == 5) 0 else -1 }
            SlideShow.Line(runs, level, runs.isNotEmpty() && (paragraph?.hasBullet ?: isBody), looks, align, if (level % 2 == 0) "•" else "–", if (isBody) usual * 0.24 else 0.0)
        }
        return SlideShow.Shape(box, isTitle = isTitle, lines = lines, fill = fill, edge = edge, edgeWidth = width, form = form, anchor = anchor ?: if (isTitle) 0 else -1)
    }
}

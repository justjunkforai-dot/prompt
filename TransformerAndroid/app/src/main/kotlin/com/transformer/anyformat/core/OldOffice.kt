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
        fun walk(entry: Int, depth: Int) {
            if (entry < 0 || (entry + 1) * 128 > list.size || depth > 2000) return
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
    private class Shape(val style: Int = 0, val inTable: Boolean = false, val endsRow: Boolean = false, val list: Int = 0, val level: Int = 0)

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
                var inTable = false; var endsRow = false; var list = 0; var level = 0
                changes(w, at + 2, at + size) { code, p -> when (code) { 0x2416 -> inTable = w.u8(p) == 1; 0x2417 -> endsRow = w.u8(p) == 1; 0x460B -> list = w.i16(p); 0x260A -> level = w.u8(p) } }
                Shape(w.u16(at), inTable, endsRow, list, level)
            }
        }
        val headings = headings(table, w.i32(0xA2), w.i32(0xA6))
        val maker = Maker(headings, data)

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

    /** Which styles are headings: the first ones always, and "Title". */
    private fun headings(t: Bytes, from: Int, size: Int): Map<Int, Int> {
        val out = (1..9).associateWith { it }.toMutableMap()
        runCatching {
            val count = t.u16(from + 2)
            var at = from + 2 + t.u16(from)
            for (i in 0 until count) { if (at + 4 > from + size) break; val long = t.u16(at); if (long > 0 && t.u16(at + 2) and 0xFFF == 62) out[i] = 1; at += 2 + long + (long and 1) }
        }
        return out
    }

    private class Maker(val headings: Map<Int, Int>, val data: Bytes?) {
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
            val heading = headings[shape.style]
            // A break of the page stands alone, or takes the end of the paragraph with it.
            if (c != '\u000C' || hasWords) doc.line(false, if (heading != null) { runs -> RichDoc.Block.Heading(minOf(heading, 6), runs) } else if (shape.list != 0) { runs -> RichDoc.Block.Item(false, shape.level, runs) } else null)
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
    private class Text(val kind: Int, val text: String)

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

        /** What the outline says, slide by slide: the shapes only point at it. */
        val slides = ArrayList<Pair<Int, ArrayList<Text>>>()
        for (list in parts.filter { it.type == 0x0FF0 && it.instance == 0 }) {
            var kind = 4
            for (r in b.records(list.at, list.size)) when (r.type) {
                0x03F3 -> slides += b.i32(r.at) to ArrayList()
                0x0F9F -> kind = b.i32(r.at)
                0x0FA0 -> slides.lastOrNull()?.second?.add(Text(kind, b.wide(r.at, r.size / 2)))
                0x0FA8 -> slides.lastOrNull()?.second?.add(Text(kind, b.narrow(r.at, r.size, Charsets.ISO_8859_1)))
            }
        }
        val show = SlideShow(width / 8.0, height / 8.0)
        for ((id, outline) in slides) {
            val slide = SlideShow.Slide()
            show.slides += slide
            val used = HashSet<Int>()
            fun shapes(records: List<Record>) {
                for (r in records) when (r.type) {
                    0x040C, 0xF002, 0xF003 -> shapes(b.records(r.at, r.size))
                    0xF004 -> {
                        val inside = b.records(r.at, r.size)
                        val texts = ArrayList<Text>()
                        var image: ByteArray? = null
                        var box: SlideShow.Box? = null
                        for (part in inside) when (part.type) {
                            0xF00D -> {
                                var kind = 4
                                for (t in b.records(part.at, part.size)) when (t.type) {
                                    0x0F9F -> kind = b.i32(t.at)
                                    0x0FA0 -> texts += Text(kind, b.wide(t.at, t.size / 2))
                                    0x0FA8 -> texts += Text(kind, b.narrow(t.at, t.size, Charsets.ISO_8859_1))
                                    0x0F9E -> { val n = b.i32(t.at); outline.getOrNull(n)?.let { used += n; texts += it } }
                                }
                            }
                            0xF00B -> for (i in 0 until part.instance) { if (i * 6 + 6 > part.size) break; if (b.u16(part.at + i * 6) and 0x3FFF == 0x104) image = picture(b.i32(part.at + i * 6 + 2)) }
                            0xF010 -> {
                                val v = if (part.size >= 16) List(4) { b.i32(part.at + it * 4) } else if (part.size >= 8) List(4) { b.i16(part.at + it * 2) } else continue
                                box = SlideShow.Box(v[1] / 8.0, v[0] / 8.0, (v[2] - v[1]) / 8.0, (v[3] - v[0]) / 8.0)
                            }
                        }
                        val picture = image?.let(RichDoc::picture) as? RichDoc.Block.Picture
                        if (picture != null) slide.shapes += SlideShow.Shape(box, picture = picture)
                        for (text in texts) if (text.text.isNotBlank()) slide.shapes += shape(text, box)
                    }
                }
            }
            open(id)?.let { shapes(b.records(it.at, it.size)) }
            // What no shape asked for is on the slide all the same.
            for ((n, text) in outline.withIndex()) if (n !in used && text.text.isNotBlank()) slide.shapes += shape(text, null)
        }
        show
    }

    private fun shape(text: Text, box: SlideShow.Box?): SlideShow.Shape {
        val isTitle = text.kind == 0 || text.kind == 6
        val lines = text.text.trimEnd('\r').split('\r').map { line ->
            val runs = RichDoc.plain(line.replace('\u000B', '\n').filter { it >= ' ' || it == '\t' || it == '\n' })
            // The sizes PowerPoint starts with. What was changed by hand isn't read.
            SlideShow.Line(runs, 0, text.kind in setOf(1, 7, 8), runs.map { SlideShow.Look(if (isTitle) 44.0 else if (text.kind in setOf(1, 5, 7, 8)) 32.0 else 18.0) }, if (isTitle || text.kind == 5) 0 else -1)
        }
        return SlideShow.Shape(box, isTitle = isTitle, lines = lines, anchor = if (isTitle) 0 else -1)
    }
}

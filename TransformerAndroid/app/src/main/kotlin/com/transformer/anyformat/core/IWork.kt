package com.transformer.anyformat.core

import java.io.ByteArrayOutputStream
import java.io.File

/** Pages, Numbers and Keynote: zips with packed messages that point at each other by number. */
internal object IWork {
    /** A message without its description: numbers for fields, and whoever asks knows what's in them. */
    private class Message(val d: ByteArray, from: Int = 0, to: Int = d.size) {
        private val fields = HashMap<Int, ArrayList<Any>>()
        init {
            var at = from
            fun varint(): Long { var n = 0L; var shift = 0; while (true) { val b = d[at++].toInt(); if (shift < 64) n = n or ((b and 0x7F).toLong() shl shift); shift += 7; if (b >= 0) return n } }
            while (at < to) {
                val key = varint().toInt()
                val value: Any = when (key and 7) {
                    0 -> varint()
                    1 -> { at += 8; Bytes(d).f64(at - 8) }
                    2 -> { val size = varint().toInt(); at += size; if (size < 0 || at > to) throw IndexOutOfBoundsException(); at - size..<at }
                    5 -> { at += 4; Bytes(d).i32(at - 4).toLong() }
                    else -> throw IndexOutOfBoundsException()
                }
                fields.getOrPut(key ushr 3) { ArrayList() } += value
            }
        }
        fun n(field: Int): Long? = fields[field]?.lastOrNull() as? Long
        fun all(field: Int): List<Message> = fields[field].orEmpty().filterIsInstance<IntRange>().map { Message(d, it.first, it.last + 1) }
        operator fun get(field: Int): Message? = (fields[field]?.lastOrNull() as? IntRange)?.let { Message(d, it.first, it.last + 1) }
        fun bytes(field: Int): ByteArray? = (fields[field]?.lastOrNull() as? IntRange)?.let { d.copyOfRange(it.first, it.last + 1) }
        fun texts(field: Int): List<String> = fields[field].orEmpty().filterIsInstance<IntRange>().map { String(d, it.first, it.last + 1 - it.first, Charsets.UTF_8) }
        fun text(field: Int): String? = texts(field).lastOrNull()
    }

    private class Objects(val zip: Package) {
        private val places = HashMap<Long, Triple<ByteArray, Int, Int>>()
        val kinds = HashMap<Long, Int>()
        /** In a broken file a group can hold itself. */
        var depth = 0
        var steps = 0
        init {
            if (zip.members.any { it.endsWith(".iwpv2") || it.endsWith(".iwph") }) Compound.locked()
            // Some versions put everything into a zip within the zip.
            val inner = zip.data("Index.zip")?.let { data -> val f = File(Paths.fresh(), "index.zip"); f.writeBytes(data); f }
            try { if (inner != null) Package(inner).use(::load) else load(zip) } finally { inner?.parentFile?.deleteRecursively() }
            if (places.isEmpty()) throw AppError("This document comes from a version of Pages, Numbers or Keynote that can't be read here. Export it as PDF or for Microsoft Office first.")
        }
        private fun load(from: Package) {
            for (name in from.members) if (name.endsWith(".iwa")) {
                val d = unpack(from.data(name) ?: continue)
                var at = 0
                while (at < d.size) {
                    var size = 0; var shift = 0
                    while (true) { val b = d[at++].toInt(); size = size or ((b and 0x7F) shl shift); shift += 7; if (b >= 0) break }
                    val info = Message(d, at, at + size)
                    at += size
                    val id = info.n(1) ?: continue
                    for ((n, part) in info.all(2).withIndex()) { val long = (part.n(3) ?: 0).toInt(); if (n == 0) { places[id] = Triple(d, at, at + long); kinds[id] = (part.n(1) ?: 0).toInt() }; at += long }
                }
            }
        }
        val ids get() = places.keys.sorted()
        operator fun get(id: Long?): Message? = places[id ?: return null]?.let { (d, from, to) -> Message(d, from, to) }
        /** What a reference points at. */
        fun at(reference: Message?): Message? = this[reference?.n(1)]
        fun kind(reference: Message?): Int = kinds[reference?.n(1)] ?: 0
    }

    /** Pieces of up to 64 KB, each with its length in front, packed with Snappy. */
    private fun unpack(d: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        val b = Bytes(d)
        var at = 0
        while (at + 4 <= d.size) { val size = b.i32(at) ushr 8; out.write(snappy(d, at + 4, at + 4 + size)); at += 4 + size }
        return out.toByteArray()
    }
    private fun snappy(d: ByteArray, from: Int, to: Int): ByteArray {
        var at = from
        fun u8() = d[at++].toInt() and 255
        var total = 0; var shift = 0
        while (true) { val b = u8(); total = total or ((b and 0x7F) shl shift); shift += 7; if (b < 128) break }
        if (total !in 0..(1 shl 26)) throw IndexOutOfBoundsException()
        val out = ByteArray(total)
        var used = 0
        while (at < to) {
            val tag = u8()
            if (tag and 3 == 0) {
                var size = tag shr 2
                if (size >= 60) { var n = 0; for (i in 0 until size - 59) n = n or (u8() shl (8 * i)); size = n }
                System.arraycopy(d, at, out, used, size + 1); at += size + 1; used += size + 1
            } else {
                val size = if (tag and 3 == 1) (tag shr 2 and 7) + 4 else (tag shr 2) + 1
                val back = when (tag and 3) { 1 -> (tag shr 5 shl 8) or u8(); 2 -> u8() or (u8() shl 8); else -> u8() or (u8() shl 8) or (u8() shl 16) or (u8() shl 24) }
                if (back !in 1..used) throw IndexOutOfBoundsException()
                repeat(size) { out[used] = out[used - back]; used++ }
            }
        }
        return out
    }

    fun tables(file: File): List<Sheet> = Compound.reading("spreadsheet") {
        Package(file).use { zip ->
            val objects = Objects(zip)
            val sheets = objects[1]?.all(1).orEmpty().mapNotNull(objects::at)
            val out = ArrayList<Sheet>()
            for (sheet in sheets) {
                val tables = sheet.all(2).filter { objects.kind(it) == 6000 }.mapNotNull { objects.at(it)?.get(2)?.let(objects::at) }
                for (table in tables) out += Sheet(if (tables.size == 1) sheet.text(1) ?: "Sheet" else "${sheet.text(1)} - ${table.text(8)}", rows(objects, table).let { rows ->
                    // New tables are mostly empty.
                    val width = rows.maxOfOrNull { row -> row.indexOfLast { it.isNotEmpty() } + 1 } ?: 0
                    rows.map { it.take(width) }.dropLastWhile { row -> row.all { it.isEmpty() } }
                })
            }
            out.ifEmpty { throw AppError("No table was found in this file.") }
        }
    }

    private fun rows(objects: Objects, table: Message): List<List<String>> {
        val store = table[4] ?: return emptyList()
        val texts = HashMap<Long, String>()
        fun entries(field: Int): List<Message> { val list = objects.at(store[field]) ?: return emptyList(); return list.all(3) + list.all(4).mapNotNull(objects::at).flatMap { it.all(3) } }
        for (e in entries(4)) texts[e.n(1) ?: continue] = e.text(3) ?: ""
        val rich = HashMap<Long, String>()
        for (e in entries(17)) rich[e.n(1) ?: continue] = objects.at(objects.at(e[9])?.get(1))?.texts(3).orEmpty().joinToString("")
        val height = (table.n(6) ?: 0).toInt().coerceIn(0, 1_000_000)
        val rows = ArrayList<List<String>>(List(height) { emptyList() })
        val tiles = store[3]
        val size = (tiles?.n(2) ?: 256).toInt()
        for (tile in tiles?.all(1).orEmpty()) {
            val first = (tile.n(1) ?: 0).toInt() * size
            for (row in objects.at(tile[2])?.all(5).orEmpty()) {
                val n = first + (row.n(1) ?: 0).toInt()
                val b = Bytes(row.bytes(6) ?: continue)
                val offsets = Bytes(row.bytes(7) ?: continue)
                val step = if (row.n(8) == 1L) 4 else 1
                val cells = ArrayList<String>()
                for (c in 0 until minOf(offsets.size / 2, (table.n(7) ?: 0).toInt())) { val at = offsets.u16(c * 2); if (at == 0xFFFF) continue; while (cells.size < c) cells += ""; cells += cell(b, at * step, texts, rich) }
                if (n in 0 until height) rows[n] = cells
            }
        }
        while (rows.isNotEmpty() && rows.last().all { it.isEmpty() }) rows.removeAt(rows.size - 1)
        return rows
    }

    private fun cell(b: Bytes, start: Int, texts: Map<Long, String>, rich: Map<Long, String>): String {
        if (b.u8(start) != 5) return ""
        val flags = b.i32(start + 8)
        var at = start + 12
        var number = 0.0
        var date = 0.0
        var text = ""
        // Every flag stands for a value that's there, in this order.
        if (flags and 1 != 0) { number = decimal(b, at); at += 16 }
        if (flags and 2 != 0) { number = b.f64(at); at += 8 }
        if (flags and 4 != 0) { date = b.f64(at); at += 8 }
        if (flags and 8 != 0) { text = texts[b.i32(at).toLong()] ?: ""; at += 4 }
        if (flags and 16 != 0) text = rich[b.i32(at).toLong()] ?: ""
        return when (b.u8(start + 1)) {
            2, 10 -> Tables.number(number)
            3, 9 -> text
            5 -> Tables.date(date / 86400 + 36892)  // counted from 2001
            6 -> if (number != 0.0) "TRUE" else "FALSE"
            7 -> Tables.number(number) + " s"
            8 -> "#ERROR!"
            else -> ""
        }
    }
    /** 113 bits of number, 14 of exponent, one of sign. */
    private fun decimal(b: Bytes, at: Int): Double {
        val exponent = ((b.u8(at + 15) and 0x7F) shl 7) or (b.u8(at + 14) shr 1)
        val digits = ByteArray(15) { i -> if (i == 0) (b.u8(at + 14) and 1).toByte() else b.d[at + 14 - i] }
        val n = java.math.BigDecimal(java.math.BigInteger(1, digits)).scaleByPowerOfTen(exponent - 0x1820).toDouble()
        return if (b.u8(at + 15) and 0x80 != 0) -n else n
    }

    fun doc(file: File): RichDoc = Compound.reading("document") {
        Package(file).use { zip ->
            val objects = Objects(zip)
            val doc = RichDoc()
            if (file.extension.lowercase() == "key") {
                for (node in objects.at(objects[1]?.get(2))?.get(3)?.all(2).orEmpty()) {
                    val slide = objects.at(objects.at(node)?.get(2)) ?: continue
                    if (doc.blocks.isNotEmpty()) doc.blocks += RichDoc.Block.Rule
                    val title = slide[5]?.n(1)
                    val body = slide[6]?.n(1)
                    val seen = HashSet<Long?>()
                    for (d in listOfNotNull(slide[5], slide[6]) + slide.all(42).ifEmpty { slide.all(7) }) if (d.n(1) != slide[20]?.n(1) && seen.add(d.n(1))) drawable(objects, d, doc, if (d.n(1) == title) 1 else if (d.n(1) == body) 2 else 0)
                }
            } else {
                objects.at(objects[1]?.get(4))?.let { text(objects, it, doc, 0) }
                // In a leaflet everything stands in boxes.
                if (doc.isEmpty) { doc.blocks.clear(); for (id in objects.ids) if (objects.kinds[id] == 2011) drawable(objects, objects[id]!!, doc) }
            }
            if (doc.isEmpty) throw AppError("No text was found in this document.")
            doc
        }
    }

    /** [role]: 1 is a title, 2 a list. */
    private fun drawable(objects: Objects, reference: Message, doc: RichDoc, role: Int = 0) { objects.at(reference)?.let { drawable(objects, it, objects.kind(reference), doc, role) } }
    private fun drawable(objects: Objects, d: Message, doc: RichDoc) = drawable(objects, d, 2011, doc, 0)
    private fun drawable(objects: Objects, d: Message, kind: Int, doc: RichDoc, role: Int) {
        if (objects.depth > 40 || objects.steps++ > 200_000) return
        objects.depth++
        try { draw(objects, d, kind, doc, role) } finally { objects.depth-- }
    }
    private fun draw(objects: Objects, d: Message, kind: Int, doc: RichDoc, role: Int) {
        when (kind) {
            3005 -> d[11]?.n(1)?.let { id -> objects.zip.members.firstOrNull { Regex(".*-$id\\.\\w+").matches(it) && "small" !in it } ?: objects.zip.members.firstOrNull { Regex(".*-$id\\.\\w+").matches(it) } }?.let(objects.zip::data)?.let(RichDoc::picture)?.let { doc.blocks += it }
            3008 -> for (child in d.all(2)) drawable(objects, child, doc)
            6000 -> d[2]?.let(objects::at)?.let { doc.blocks += RichDoc.Block.Table(rows(objects, it)) }
            // A shape with text, or a placeholder around one.
            else -> { val shape = if (d[4] == null && d[2] == null) d[1] else d; val storage = objects.at(shape?.get(4) ?: shape?.get(2) ?: d[1]?.get(4) ?: d[1]?.get(2)) ?: return; if (storage.texts(3).any { it.isNotBlank() }) text(objects, storage, doc, role) }
        }
    }

    private fun text(objects: Objects, storage: Message, doc: RichDoc, role: Int) {
        val all = storage.texts(3).joinToString("")
        fun marks(field: Int) = storage[field]?.all(1).orEmpty().associate { (it.n(1) ?: 0).toInt() to it[2] }
        val styles = marks(5).toSortedMap()
        val attachments = marks(9)
        fun level(at: Int): Int {
            if (role == 1) return 2
            var style = objects.at(styles.headMap(at + 1).let { if (it.isEmpty()) null else it[it.lastKey()] })
            repeat(5) {
                val base = style?.get(1) ?: return 0
                val name = base.text(1)?.lowercase()
                if (name != null) return if (name == "title") 1 else if (name.startsWith("heading")) (name.filter { it.isDigit() }.toIntOrNull() ?: 1).coerceIn(1, 6) else 0
                style = objects.at(base[3])
            }
            return 0
        }
        var start = 0
        for (line in all.split('\n', '\u2029')) {
            val runs = RichDoc.plain(line.replace("\uFFFC", "").replace('\u2028', '\n').filter { it >= ' ' || it == '\n' || it == '\t' })
            val level = level(start)
            if (runs[0].text.isNotBlank()) doc.blocks += if (level > 0) RichDoc.Block.Heading(level, runs) else if (role == 2) RichDoc.Block.Item(false, 0, runs) else RichDoc.Block.Paragraph(runs)
            else if (line.isEmpty() && role == 0) doc.blocks += RichDoc.Block.Paragraph(emptyList())
            for (i in start..start + line.length) attachments[i]?.let { a -> objects.at(a)?.get(1)?.let { drawable(objects, it, doc) } }
            start += line.length + 1
        }
    }
}

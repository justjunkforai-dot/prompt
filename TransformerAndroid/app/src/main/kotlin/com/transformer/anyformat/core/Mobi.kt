package com.transformer.anyformat.core

import java.io.ByteArrayOutputStream
import java.io.File

/** Mobipocket and Kindle books. */
internal object Mobi {
    private val damaged get() = AppError("This e-book is damaged.")

    fun read(file: File): RichDoc = try { Book(file.readBytes()).read() } catch (_: IndexOutOfBoundsException) { throw damaged }

    private class Book(val d: ByteArray) {
        fun u16(at: Int) = (d[at].toInt() and 255 shl 8) or (d[at + 1].toInt() and 255)
        fun i32(at: Int) = (u16(at) shl 16) or u16(at + 2)
        val count = u16(76)
        fun start(n: Int) = if (n >= count) d.size else i32(78 + n * 8)
        fun record(n: Int): ByteArray { if (n !in 0 until count || start(n) > start(n + 1)) throw IndexOutOfBoundsException(); return d.copyOfRange(start(n), start(n + 1)) }

        fun read(): RichDoc {
            if (count < 2) throw damaged
            // Books for both old and new Kindles hold everything twice. The old half comes first and is all that's needed.
            val h = start(0)
            val compression = u16(h)
            if (u16(h + 12) != 0) throw AppError("This book is copy-protected (DRM), so only its own reader app can open it.")
            if (compression !in setOf(1, 2, 0x4448)) throw AppError("This Kindle book uses a compression that can't be read here.")
            val hasHeader = record(0).size > 0x84 && i32(h + 16) == 0x4D4F4249
            val long = if (hasHeader) i32(h + 20) else 0
            val isUTF8 = hasHeader && i32(h + 28) == 65001
            val firstImage = if (hasHeader && long >= 0x60) i32(h + 0x6C) else -1
            val flags = if (hasHeader && long >= 0xE4) u16(h + 0xF2) else 0
            val huffman = if (compression == 0x4448) Huffman(record(i32(h + 0x70)), (1 until i32(h + 0x74)).map { record(i32(h + 0x70) + it) }) else null
            val text = ByteArrayOutputStream()
            for (n in 1..u16(h + 8).coerceIn(1, count - 1)) {
                val r = record(n)
                var size = r.size
                // What stands behind the text of a record isn't part of it.
                for (bit in 15 downTo 1) if (flags shr bit and 1 == 1) {
                    var extra = 0
                    var shift = 0
                    var at = size - 1
                    while (at >= 0 && shift < 28) { val b = r[at--].toInt(); extra = extra or ((b and 0x7F) shl shift); shift += 7; if (b and 0x80 != 0) break }
                    size = maxOf(0, size - extra)
                }
                if (flags and 1 == 1 && size > 0) size = maxOf(0, size - (r[size - 1].toInt() and 3) - 1)
                val body = r.copyOf(size)
                text.write(when (compression) { 1 -> body; 2 -> unpack(body); else -> huffman!!.unpack(body) })
            }
            val data = text.toByteArray()
            val root = XNode.parse(String(data, if (isUTF8) Charsets.UTF_8 else Bytes.windows), html = true) ?: throw damaged
            val title = if (hasHeader && i32(h + 0x54) in 1 until 5000) runCatching { String(d, h + i32(h + 0x54), i32(h + 0x58), if (isUTF8) Charsets.UTF_8 else Bytes.windows) }.getOrDefault("") else ""
            fun fix(n: XNode) {
                if (n.name == "img") (n["recindex"]?.toIntOrNull() ?: n["src"]?.let { Regex("kindle:embed:([0-9A-V]+)").find(it)?.groupValues?.get(1)?.toIntOrNull(32) })?.let { n.attributes = n.attributes + ("src" to "record:$it") }
                n.children.forEach(::fix)
            }
            fix(root)
            return RichDoc.html(root) { source -> if (firstImage > 0 && source.startsWith("record:")) runCatching { record(firstImage + source.drop(7).toInt() - 1) }.getOrNull() else null }.apply { if (this.title.isBlank()) this.title = title.trim() }
        }
    }

    /** PalmDOC: repeats are said as "so far back, so many letters". */
    fun unpack(input: ByteArray): ByteArray {
        var out = ByteArray(8192)
        var used = 0
        fun put(b: Int) { if (used == out.size) out = out.copyOf(used * 2); out[used++] = b.toByte() }
        var i = 0
        while (i < input.size) {
            val c = input[i++].toInt() and 255
            when {
                c in 1..8 -> { val end = minOf(i + c, input.size); while (i < end) put(input[i++].toInt()) }
                c < 0x80 -> put(c)
                c >= 0xC0 -> { put(32); put(c xor 0x80) }
                i < input.size -> {
                    val pair = (c shl 8) or (input[i++].toInt() and 255)
                    val distance = pair shr 3 and 0x7FF
                    if (distance in 1..used) repeat((pair and 7) + 3) { put(out[used - distance].toInt()) }
                }
            }
        }
        return out.copyOf(used)
    }

    /** The other compression, for big books: a dictionary whose words are made of other words of it. */
    private class Huffman(huff: ByteArray, cdics: List<ByteArray>) {
        private val short = IntArray(256)
        private val low = LongArray(33)
        private val high = LongArray(33)
        private class Word(val data: ByteArray, var isDone: Boolean)
        private val words = ArrayList<Word?>()
        private fun ByteArray.i32(at: Int) = (this[at].toInt() and 255 shl 24) or (this[at + 1].toInt() and 255 shl 16) or (this[at + 2].toInt() and 255 shl 8) or (this[at + 3].toInt() and 255)
        private fun ByteArray.u16(at: Int) = (this[at].toInt() and 255 shl 8) or (this[at + 1].toInt() and 255)

        init {
            val one = huff.i32(8)
            val two = huff.i32(12)
            for (i in 0 until 256) short[i] = huff.i32(one + i * 4)
            for (i in 1..32) {
                low[i] = (huff.i32(two + (i - 1) * 8).toLong() and 0xFFFFFFFFL) shl (32 - i)
                high[i] = (((huff.i32(two + (i - 1) * 8 + 4).toLong() and 0xFFFFFFFFL) + 1) shl (32 - i)) - 1
            }
            for (c in cdics) {
                val all = c.i32(8)
                val here = minOf(1 shl c.i32(12), all - words.size)
                for (i in 0 until here) { val at = 16 + c.u16(16 + i * 2); val size = c.u16(at); words += Word(c.copyOfRange(at + 2, at + 2 + (size and 0x7FFF)), size and 0x8000 != 0) }
            }
        }

        fun unpack(d: ByteArray, depth: Int = 0): ByteArray {
            if (depth > 32) throw IndexOutOfBoundsException()
            val out = ByteArrayOutputStream()
            var position = 0L
            val bits = d.size * 8L
            while (true) {
                var code = 0L
                for (i in 0 until 5) code = (code shl 8) or (d.getOrElse((position / 8).toInt() + i) { 0 }.toLong() and 255)
                code = code shr (8 - (position % 8).toInt()) and 0xFFFFFFFFL
                val hint = short[(code shr 24).toInt()]
                var length = hint and 31
                if (length == 0) throw IndexOutOfBoundsException()
                var top = (((hint ushr 8).toLong() + 1) shl (32 - length)) - 1
                if (hint and 0x80 == 0) { while (code < low[length]) length++; top = high[length] }
                position += length
                if (position > bits) break
                val n = ((top - code) shr (32 - length)).toInt()
                val word = words[n] ?: throw IndexOutOfBoundsException()
                if (word.isDone) out.write(word.data) else { words[n] = null; val whole = unpack(word.data, depth + 1); words[n] = Word(whole, true); out.write(whole) }
            }
            return out.toByteArray()
        }
    }
}

package com.transformer.anyformat.core

import java.math.BigDecimal
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.Date

/** Apple's property lists, as text (XML) or packed. Maps, lists, text, numbers, dates and bytes. */
internal object Plist {
    /** Nothing when it's damaged. */
    fun read(data: ByteArray): Any? = try {
        if (String(data, 0, minOf(8, data.size), Charsets.ISO_8859_1).startsWith("bplist")) Packed(data).read()
        else XNode.parse(data)?.let { if (it.name == "plist") it.elements.firstOrNull() else it }?.let(::value)
    } catch (_: Exception) { null }

    private fun value(node: XNode): Any? = when (node.name) {
        "dict" -> LinkedHashMap<String, Any?>().also { out -> var key = ""; for (child in node.elements) if (child.name == "key") key = child.text else out[key] = value(child) }
        "array" -> node.elements.map(::value)
        "string", "key" -> node.text
        "integer" -> node.text.trim().let { it.toLongOrNull() ?: it.removePrefix("0x").toLongOrNull(16) ?: BigDecimal(it) }
        "real" -> node.text.trim().toDouble()
        "true" -> true
        "false" -> false
        "date" -> Date.from(Instant.parse(node.text.trim()))
        "data" -> Base64.getMimeDecoder().decode(node.text)
        else -> throw IllegalArgumentException(node.name)
    }

    private class Packed(val d: ByteArray) {
        private fun number(at: Int, size: Int): Long { require(at >= 0 && size > 0 && at + size <= d.size); var n = 0L; for (i in at until at + size) n = n shl 8 or (d[i].toLong() and 255); return n }
        private val end = d.size - 32
        private val offsetSize = number(end + 6, 1).toInt()
        private val referenceSize = number(end + 7, 1).toInt()
        private val count = number(end + 8, 8)
        private val table = number(end + 24, 8).toInt()
        private var made = 0

        fun read() = item(number(end + 16, 8).toInt(), 0)

        private fun item(index: Int, depth: Int): Any? {
            // Things may be used more than once, which a hostile file could use to grow without end.
            require(index in 0 until count && depth < 200 && made++ < 5_000_000)
            var at = number(table + index * offsetSize, offsetSize).toInt()
            val mark = number(at++, 1).toInt()
            val low = mark and 15
            var length = low
            if (mark shr 4 in 4..13 && mark shr 4 != 8 && low == 15) { val size = 1 shl (number(at, 1).toInt() and 15); length = number(at + 1, size).toInt(); at += 1 + size }
            fun reference(n: Int) = number(at + n * referenceSize, referenceSize).toInt()
            return when (mark shr 4) {
                0 -> if (low == 8) false else if (low == 9) true else null
                1 -> number(at + maxOf(0, (1 shl low) - 8), minOf(8, 1 shl low))
                2 -> if (low == 2) Float.fromBits(number(at, 4).toInt()).toDouble() else Double.fromBits(number(at, 8))
                3 -> Date(((Double.fromBits(number(at, 8)) + 978_307_200) * 1000).toLong())
                4 -> { require(at + length <= d.size); d.copyOfRange(at, at + length) }
                5 -> String(d, at, length, Charsets.ISO_8859_1)
                6 -> String(d, at, length * 2, Charsets.UTF_16BE)
                8 -> mapOf("CF\$UID" to number(at, low + 1))
                10, 11, 12 -> List(length.also { require(it <= d.size) }) { item(reference(it), depth + 1) }
                13 -> LinkedHashMap<String, Any?>().also { out -> for (n in 0 until length) out[item(reference(n), depth + 1).toString()] = item(reference(length + n), depth + 1) }
                else -> throw IllegalArgumentException()
            }
        }
    }

    fun write(value: Any?): String {
        val out = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n<plist version=\"1.0\">\n")
        fun put(value: Any?, pad: String) {
            when (value) {
                is Map<*, *> -> if (value.isEmpty()) out.append("$pad<dict/>\n") else {
                    out.append("$pad<dict>\n")
                    for ((k, v) in value) { out.append("$pad\t<key>${escapeXML(k.toString())}</key>\n"); put(v, "$pad\t") }
                    out.append("$pad</dict>\n")
                }
                is List<*> -> if (value.isEmpty()) out.append("$pad<array/>\n") else { out.append("$pad<array>\n"); for (v in value) put(v, "$pad\t"); out.append("$pad</array>\n") }
                is Boolean -> out.append("$pad<$value/>\n")
                is Date -> out.append("$pad<date>${value.toInstant().truncatedTo(ChronoUnit.SECONDS)}</date>\n")
                is ByteArray -> out.append("$pad<data>${Base64.getEncoder().encodeToString(value)}</data>\n")
                is Long, is Int -> out.append("$pad<integer>$value</integer>\n")
                is Number -> out.append("$pad<real>$value</real>\n")
                else -> out.append("$pad<string>${escapeXML(value.toString())}</string>\n")
            }
        }
        put(value, "")
        return out.append("</plist>\n").toString()
    }
}

package com.transformer.anyformat.core

import java.math.BigDecimal
import java.util.Base64

/** Reads YAML into maps, lists, text, numbers and so on. Words like "yes" and "no" stay words, as version 1.2 wants it. Throws when there's a mistake in it. */
internal class Yaml private constructor(text: String) {
    private val s = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
    private var p = 0
    private var depth = 0
    private val anchors = HashMap<String, Any?>()

    companion object {
        /** Several documents in one file come as a list. */
        fun read(text: String): Any? {
            val reader = Yaml(text)
            val all = ArrayList<Any?>()
            do { reader.document()?.let { all += it } } while (reader.p < reader.s.length)
            // A few lines that repeat each other can stand for more than any memory holds.
            if (size(all, java.util.IdentityHashMap()) > 5_000_000) throw AppError("This file is too large to convert.")
            return if (all.size == 1) all[0] else if (all.isEmpty()) null else all
        }
        private fun size(value: Any?, known: java.util.IdentityHashMap<Any, Long>): Long {
            val inside = when (value) { is Map<*, *> -> value.values; is List<*> -> value; else -> return 1 }
            known[value]?.let { return it }
            var sum = 1L
            for (v in inside) sum = minOf(1L shl 40, sum + size(v, known))
            return sum.also { known[value] = it }
        }
        private val whole = Regex("[-+]?(0|[1-9][0-9]*)")
        private val broken = Regex("""[-+]?(\.[0-9]+|[0-9]+(\.[0-9]*)?)([eE][-+]?[0-9]+)?""")
    }

    private fun fail(): Nothing = throw AppError("There's a mistake in line ${s.substring(0, minOf(p, s.length)).count { it == '\n' } + 1}.")
    private fun lineStart() = s.lastIndexOf('\n', p - 1) + 1
    private fun column() = p - (if (p == 0) 0 else lineStart())
    private fun gap(i: Int) = i >= s.length || s[i] == ' ' || s[i] == '\n' || s[i] == '\t'
    private fun lineEnd(from: Int) = s.indexOf('\n', from).let { if (it < 0) s.length else it }

    /** Over empty lines and comments to the next thing. */
    private fun skip() {
        while (p < s.length) {
            if (s[p] == ' ' || s[p] == '\t' || s[p] == '\n') p++
            else if (s[p] == '#' && (p == 0 || gap(p - 1))) p = lineEnd(p)
            else return
        }
    }
    private fun isMark(i: Int) = (s.startsWith("---", i) || s.startsWith("...", i)) && gap(i + 3)
    private fun atEnd() = p >= s.length || column() == 0 && isMark(p)

    private fun document(): Any? {
        skip()
        while (p < s.length && s[p] == '%' && column() == 0) { p = lineEnd(p); skip() }
        if (s.startsWith("---", p) && gap(p + 3)) p += 3
        anchors.clear()
        val value = value(-1, dashesToo = false, afterKey = false)
        skip()
        if (!atEnd()) fail()
        if (s.startsWith("...", p)) p += 3
        return value
    }

    /** What starts here or on one of the next lines, further right than [indent]. */
    private fun value(indent: Int, dashesToo: Boolean, afterKey: Boolean): Any? {
        if (++depth > 200) fail()
        val line = lineStart()
        skip()
        var sameLine = afterKey && lineStart() == line
        fun isMine() = !atEnd() && (sameLine || column() > indent || dashesToo && column() == indent && s[p] == '-' && gap(p + 1))
        var anchor: String? = null
        var tag = ""
        while (isMine() && (s[p] == '&' || s[p] == '!')) {
            val start = p
            while (!gap(p)) p++
            if (s[start] == '&') anchor = s.substring(start + 1, p) else tag = s.substring(start, p)
            val here = lineStart()
            skip()
            if (lineStart() != here) sameLine = false
        }
        val out: Any? = when {
            !isMine() -> if (tag.endsWith("str")) "" else null
            s[p] == '|' || s[p] == '>' -> block(indent)
            !sameLine && s[p] == '-' && gap(p + 1) -> sequence(column())
            !sameLine && (s[p] == '?' && gap(p + 1) || keyEnd() >= 0) -> mapping(column())
            s[p] in "\"'[{*" -> flow().also { val end = p; while (p < s.length && (s[p] == ' ' || s[p] == '\t')) p++; if (p < s.length && s[p] != '\n' && !(s[p] == '#' && p > end)) fail() }
            else -> plain(indent, tag)
        }
        depth--
        val typed = if (tag.endsWith("binary") && out is String) runCatching { Base64.getMimeDecoder().decode(out) }.getOrDefault(out) else out
        if (anchor != null) anchors[anchor] = typed
        return typed
    }

    private fun sequence(column: Int): List<Any?> {
        val out = ArrayList<Any?>()
        while (!atEnd() && column() == column && s[p] == '-' && gap(p + 1)) {
            p++
            out += value(column, dashesToo = false, afterKey = false)
            skip()
        }
        if (!atEnd() && column() > column) fail()
        return out
    }

    private fun mapping(column: Int): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        val merged = ArrayList<Map<*, *>>()
        while (!atEnd() && column() == column) {
            val key: String
            if (s[p] == '?' && gap(p + 1)) {
                p++
                key = name(value(column, dashesToo = false, afterKey = false))
                skip()
                if (atEnd() || column() != column || s[p] != ':') { out[key] = null; continue }
                p++
            } else {
                val end = keyEnd()
                if (end < 0) { if (s[p] == '-' && gap(p + 1)) break else fail() }
                key = if (s[p] in "\"'[{*") name(flow()) else s.substring(p, end).trim()
                p = end + 1
            }
            val value = value(column, dashesToo = true, afterKey = true)
            if (key == "<<") { if (value is Map<*, *>) merged += value else if (value is List<*>) merged += value.filterIsInstance<Map<*, *>>() else fail() } else out[key] = value
            skip()
        }
        if (!atEnd() && column() > column) fail()
        for (map in merged) for ((k, v) in map) if (k.toString() !in out) out[k.toString()] = v
        return out
    }
    private fun name(key: Any?): String = when (key) { null -> "null"; is List<*>, is Map<*, *> -> Structured.compact(key); else -> key.toString() }

    /** Where the ":" behind the key is that starts here, or -1 when this isn't a key. */
    private fun keyEnd(): Int {
        val end = lineEnd(p)
        var i = p
        if (s[i] == '"' || s[i] == '\'') {
            val quote = s[i++]
            while (i < end && s[i] != quote) i += if (s[i] == '\\' && quote == '"') 2 else 1
            i++
        } else if (s[i] == '[' || s[i] == '{') {
            var open = 0
            while (i < end) { if (s[i] in "[{") open++ else if (s[i] in "]}") open--; i++; if (open == 0) break }
        } else {
            while (i < end) { if (s[i] == ':' && gap(i + 1)) return i; if (s[i] == '#' && gap(i - 1)) return -1; i++ }
            return -1
        }
        while (i < end && s[i] == ' ') i++
        return if (i < end && s[i] == ':' && gap(i + 1)) i else -1
    }

    // MARK: Text

    private fun plain(indent: Int, tag: String): Any? {
        val out = StringBuilder()
        var empty = 0
        while (true) {
            val end = lineEnd(p)
            var i = p
            while (i < end && !(s[i] == '#' && gap(i - 1) && i > p)) { if (s[i] == ':' && gap(i + 1)) { p = i; fail() }; i++ }
            val piece = s.substring(p, i).trim()
            if (out.isNotEmpty()) out.append(if (empty > 0) "\n".repeat(empty) else " ")
            out.append(piece)
            p = i
            if (i < end) break  // nothing goes on behind a comment
            // Lines further right belong to it.
            val stay = p
            empty = -1
            while (p < s.length && (s[p] == ' ' || s[p] == '\n' || s[p] == '\t')) { if (s[p] == '\n') empty++; p++ }
            if (atEnd() || column() <= indent || s[p] == '#') { p = stay; break }
        }
        val text = out.toString()
        return if (tag.endsWith("str")) text else scalar(text)
    }

    private fun scalar(text: String): Any? = when {
        text == "" || text == "~" || text == "null" || text == "Null" || text == "NULL" -> null
        text == "true" || text == "True" || text == "TRUE" -> true
        text == "false" || text == "False" || text == "FALSE" -> false
        whole.matches(text) -> text.toLongOrNull() ?: BigDecimal(text)
        text.startsWith("0x") && text.length > 2 -> text.drop(2).toLongOrNull(16) ?: text
        text.startsWith("0o") && text.length > 2 -> text.drop(2).toLongOrNull(8) ?: text
        // "007" is a name, not a number.
        broken.matches(text) && !(text.trimStart('-', '+').let { it.length > 1 && it[0] == '0' && it[1].isDigit() }) -> runCatching { BigDecimal(text.trimEnd('.')) }.getOrDefault(text)
        text.lowercase() in setOf(".inf", "+.inf") -> Double.POSITIVE_INFINITY
        text.lowercase() == "-.inf" -> Double.NEGATIVE_INFINITY
        text.lowercase() == ".nan" -> Double.NaN
        else -> text
    }

    /** "|" keeps the lines as they are, ">" makes paragraphs of them. */
    private fun block(indent: Int): String {
        val folded = s[p++] == '>'
        var chomp = ' '
        var width = 0
        while (!gap(p)) { val c = s[p++]; if (c == '-' || c == '+') chomp = c else if (c in '1'..'9') width = maxOf(indent, 0) + (c - '0') else fail() }
        p = lineEnd(p) + 1
        val lines = ArrayList<String>()
        while (p < s.length) {
            val end = lineEnd(p)
            val line = s.substring(p, end)
            val spaces = line.indexOfFirst { it != ' ' }
            if (spaces >= 0) {
                if (width == 0) { if (spaces <= indent) break; width = maxOf(spaces, 1).let { if (indent < 0) spaces else it } }
                if (spaces < width || indent < 0 && isMark(p)) break
            }
            lines += if (spaces < 0) "" else line.substring(minOf(width, line.length))
            p = minOf(s.length, end + 1)
            if (end >= s.length) break
        }
        if (p > 0 && p < s.length) p--  // stands at the end of a line, as everybody else does
        val last = lines.indexOfLast { it.isNotEmpty() }
        val body = lines.take(last + 1)
        val text = StringBuilder()
        for ((i, line) in body.withIndex()) {
            text.append(line)
            if (i == body.size - 1) break
            val next = body[i + 1]
            val isText = { l: String -> l.isNotEmpty() && l[0] != ' ' && l[0] != '\t' }
            if (!folded) text.append('\n')
            else if (isText(line) && isText(next)) text.append(' ')
            else if (!(isText(line) && next.isEmpty() && body.drop(i + 1).firstOrNull { it.isNotEmpty() }?.let(isText) == true)) text.append('\n')
        }
        if (body.isNotEmpty() && chomp != '-') text.append('\n')
        if (chomp == '+') repeat(lines.size - last - 1) { text.append('\n') }
        return text.toString()
    }

    // MARK: On one line, as in JSON

    private fun flow(): Any? {
        if (++depth > 200) fail()
        skip()
        if (p >= s.length) fail()
        var anchor: String? = null
        var isText = false
        while (p < s.length && (s[p] == '&' || s[p] == '!')) { val start = p; while (!gap(p) && s[p] !in ",]}") p++; if (s[start] == '&') anchor = s.substring(start + 1, p) else isText = s.substring(start, p).endsWith("str"); skip() }
        val out: Any? = when (s.getOrNull(p)) {
            null -> fail()
            '[' -> { p++; val list = ArrayList<Any?>(); while (true) { skip(); if (s.getOrNull(p) == ']') { p++; break }; list += pair(); skip(); if (s.getOrNull(p) == ',') p++ else if (s.getOrNull(p) != ']') fail() }; list }
            '{' -> {
                p++
                val map = LinkedHashMap<String, Any?>()
                while (true) {
                    skip()
                    if (s.getOrNull(p) == '}') { p++; break }
                    val key = name(flow())
                    skip()
                    map[key] = if (s.getOrNull(p) == ':') { p++; skip(); if (s.getOrNull(p) == ',' || s.getOrNull(p) == '}') null else flow() } else null
                    skip()
                    if (s.getOrNull(p) == ',') p++ else if (s.getOrNull(p) != '}') fail()
                }
                map
            }
            '"' -> double()
            '\'' -> single()
            '*' -> { val start = ++p; while (!gap(p) && s[p] !in ",]}") p++; val name = s.substring(start, p).removeSuffix(":"); p = start + name.length; if (name !in anchors) fail(); anchors[name] }
            else -> {
                val start = p
                while (p < s.length && s[p] !in ",[]{}\n" && !(s[p] == ':' && (gap(p + 1) || s[p + 1] in ",]}")) && !(s[p] == '#' && gap(p - 1))) p++
                if (p == start) fail()
                val text = s.substring(start, p).trim()
                if (isText) text else scalar(text)
            }
        }
        if (anchor != null) anchors[anchor] = out
        depth--
        return out
    }
    /** "[a: 1, b]" has a small map in it. */
    private fun pair(): Any? {
        val key = flow()
        skip()
        if (s.getOrNull(p) != ':') return key
        p++
        return mapOf(name(key) to flow())
    }

    /** Line breaks in quotes are spaces, empty lines are breaks. */
    private fun fold(out: StringBuilder) {
        while (out.isNotEmpty() && (out.last() == ' ' || out.last() == '\t')) out.setLength(out.length - 1)
        var breaks = 0
        while (p < s.length && s[p].isWhitespace()) { if (s[p] == '\n') breaks++; p++ }
        out.append(if (breaks > 1) "\n".repeat(breaks - 1) else " ")
    }
    private fun single(): String {
        val out = StringBuilder()
        p++
        while (true) {
            val c = s.getOrNull(p) ?: fail()
            if (c == '\n') fold(out)
            else if (c != '\'') { out.append(c); p++ }
            else if (s.getOrNull(p + 1) == '\'') { out.append(c); p += 2 }
            else { p++; return out.toString() }
        }
    }
    private fun double(): String {
        val out = StringBuilder()
        p++
        while (true) {
            val c = s.getOrNull(p) ?: fail()
            p++
            when (c) {
                '"' -> return out.toString()
                '\n' -> { p--; fold(out) }
                '\\' -> {
                    val e = s.getOrNull(p++) ?: fail()
                    val digits = when (e) { 'x' -> 2; 'u' -> 4; 'U' -> 8; else -> 0 }
                    if (digits > 0) {
                        val code = s.substring(p, minOf(s.length, p + digits)).toIntOrNull(16)?.takeIf(Character::isValidCodePoint) ?: fail()
                        out.appendCodePoint(code)
                        p += digits
                    } else if (e == '\n') while (p < s.length && s[p].isWhitespace()) p++
                    else out.append(when (e) {
                        'n' -> '\n'; 't', '\t' -> '\t'; 'r' -> '\r'; '0' -> '\u0000'; 'a' -> '\u0007'; 'b' -> '\b'; 'e' -> '\u001B'; 'f' -> '\u000C'; 'v' -> '\u000B'
                        'N' -> '\u0085'; '_' -> '\u00A0'; 'L' -> '\u2028'; 'P' -> '\u2029'; '"', '\\', '/', ' ' -> e; else -> fail()
                    })
                }
                else -> out.append(c)
            }
        }
    }
}

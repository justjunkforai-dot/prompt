package com.transformer.anyformat.core

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

/** Rich text as WordPad, TextEdit and old word processors write it: text with commands behind backslashes, in nested groups. */
internal class Rtf private constructor(private val d: ByteArray) {
    private data class State(
        val bold: Boolean = false, val italic: Boolean = false, val underline: Boolean = false, val strike: Boolean = false, val hidden: Boolean = false,
        val size: Int = 24, val font: Int = 0, val link: String? = null, val place: Place = Place.TEXT, val skip: Int = 1,
    )
    private enum class Place { TEXT, NOWHERE, FONTS, STYLES, INSTRUCTION, PICTURE, TITLE, MARK }

    private val doc = DocMaker()
    private val fonts = HashMap<Int, Charset>()
    private val monospaced = HashSet<Int>()
    private val headings = HashMap<Int, Int>()
    private var usual = Bytes.windows
    private var title = ""
    private var state = State()
    private val stack = ArrayList<State>()
    // The paragraph
    private var inTable = false
    private var level = -1
    private var style = 0
    private var isItem = false
    private var isOrdered = false
    private var depth = 0
    /** What the group collects: a font's name, a field's instruction, a picture. */
    private val note = StringBuilder()
    private var fontNumber = 0
    private var styleNumber = 0
    private var link: String? = null
    private val picture = ByteArrayOutputStream()
    private var isPicture = false
    private val bytes = ByteArrayOutputStream()
    private var toSkip = 0

    private fun charset() = fonts[state.font] ?: usual
    /** Letters outside of ASCII come as bytes, in some languages two for each. */
    private fun settle() { if (bytes.size() > 0) { val s = String(bytes.toByteArray(), charset()); bytes.reset(); for (c in s) say(c) } }

    private fun say(c: Char) {
        when (state.place) {
            Place.TEXT -> if (!state.hidden) doc.say(c, RichDoc.Run("", state.bold, state.italic, state.underline && state.link == null, state.strike, state.font in monospaced, state.link), state.size)
            Place.MARK -> { isItem = true; if (c.isDigit()) isOrdered = true }
            Place.FONTS, Place.STYLES -> if (c == ';') name() else note.append(c)
            Place.INSTRUCTION -> note.append(c)
            Place.TITLE -> title += c
            Place.PICTURE, Place.NOWHERE -> {}
        }
    }
    private fun name() {
        val name = note.toString().trim().lowercase()
        note.setLength(0)
        if (state.place == Place.FONTS) { if (listOf("courier", "mono", "menlo", "consolas").any { it in name }) monospaced += fontNumber }
        else Regex("^heading (\\d)").find(name)?.let { headings[styleNumber] = it.groupValues[1].toInt() } ?: run { if (name == "title") headings[styleNumber] = 1 }
    }

    private fun paragraph() {
        val heading = headings[style] ?: if (level in 0..8) level + 1 else 0
        val (item, ordered, at) = Triple(isItem, isOrdered, depth)
        doc.line(inTable, if (heading > 0) { runs -> RichDoc.Block.Heading(heading.coerceAtMost(6), runs) } else if (item) { runs -> RichDoc.Block.Item(ordered, at, runs) } else null)
        isItem = false
        isOrdered = false
    }

    private fun command(word: String, n: Int?) {
        val on = n != 0
        when (word) {
            "u" -> { settle(); say((n ?: 0).toChar()); toSkip = state.skip; return }
            "uc" -> state = state.copy(skip = n ?: 1)
            "b" -> state = state.copy(bold = on)
            "i" -> state = state.copy(italic = on)
            "ul", "uldb", "ulw", "uld", "uldash", "ulth", "ulwave" -> state = state.copy(underline = on)
            "ulnone" -> state = state.copy(underline = false)
            "strike", "striked" -> state = state.copy(strike = on)
            "v" -> state = state.copy(hidden = on)
            "fs" -> state = state.copy(size = n ?: 24)
            "f" -> { if (state.place == Place.FONTS) fontNumber = n ?: 0; state = state.copy(font = n ?: 0) }
            "fcharset" -> charsets[n]?.let { fonts[fontNumber] = Bytes.letters(it) }
            "plain" -> state = State(link = state.link, place = state.place, skip = state.skip)
            "ansicpg" -> usual = Bytes.letters(n ?: 1252)
            "mac" -> usual = Bytes.letters(10000)
            "deff" -> state = state.copy(font = n ?: 0)
            "pard" -> { inTable = false; level = -1; style = 0; depth = 0; isItem = false }
            "s" -> if (state.place == Place.STYLES) styleNumber = n ?: 0 else style = n ?: 0
            "outlinelevel" -> if (state.place == Place.TEXT) level = n ?: -1
            "ilvl" -> depth = n ?: 0
            "ls" -> if (on && state.place == Place.TEXT) isItem = true
            "intbl" -> inTable = true
            "par", "sect" -> if (state.place == Place.TEXT) paragraph()
            "page" -> if (state.place == Place.TEXT) { paragraph(); doc.rule() }
            "cell", "nestcell" -> if (state.place == Place.TEXT) doc.cell()
            "row", "nestrow" -> if (state.place == Place.TEXT) doc.row()
            "line" -> say('\n'); "tab" -> say('\t'); "emdash" -> say('—'); "endash" -> say('–'); "bullet" -> say('•')
            "lquote" -> say('‘'); "rquote" -> say('’'); "ldblquote" -> say('“'); "rdblquote" -> say('”'); "emspace", "enspace", "qmspace" -> say(' ')
            "fonttbl" -> into(Place.FONTS); "stylesheet" -> into(Place.STYLES)
            "fldinst" -> { note.setLength(0); into(Place.INSTRUCTION) }
            "fldrslt" -> { state = state.copy(link = link); link = null }
            "pict" -> { picture.reset(); isPicture = false; into(Place.PICTURE) }
            "pngblip", "jpegblip" -> isPicture = true
            "listtext", "pntext" -> into(Place.MARK)
            "title" -> into(Place.TITLE)
            // Pictures come twice, the second one for programs from before 1997.
            "colortbl", "info", "author", "header", "footer", "headerl", "headerr", "headerf", "footerl", "footerr", "footerf", "footnote", "nonshppict", "listtable", "listoverridetable", "revtbl", "generator", "themedata",
            "colorschememapping", "datastore", "latentstyles", "xmlnstbl", "rsidtbl", "objdata", "bkmkstart", "bkmkend", "template", "operator" -> if (state.place != Place.TITLE) into(Place.NOWHERE)
        }
    }
    private fun into(place: Place) { state = state.copy(place = place) }

    private fun close() {
        settle()
        val was = state
        state = stack.removeLastOrNull() ?: return
        if (was.place == state.place) return
        if (was.place == Place.INSTRUCTION) link = Regex("HYPERLINK\\s+\"?([^\"\\s]+)").find(note)?.groupValues?.get(1)?.takeIf { ':' in it } ?: link
        if (was.place == Place.PICTURE && isPicture) RichDoc.picture(picture.toByteArray())?.let(doc::picture)
    }

    private fun read(): RichDoc {
        var i = 0
        var half = -1
        while (i < d.size) {
            val c = d[i++].toInt() and 255
            when (c) {
                '{'.code -> { settle(); stack += state; toSkip = 0 }
                '}'.code -> { close(); toSkip = 0; half = -1 }
                '\\'.code -> {
                    if (i >= d.size) break
                    val next = d[i].toInt() and 255
                    if (next.toChar() in 'a'..'z' || next.toChar() in 'A'..'Z') {
                        val start = i
                        while (i < d.size && ((d[i].toInt() and 0xDF) in 65..90)) i++
                        val word = String(d, start, i - start, Charsets.US_ASCII)
                        val from = i
                        if (i < d.size && d[i] == '-'.code.toByte()) i++
                        while (i < d.size && d[i] in 48..57) i++
                        val n = String(d, from, i - from, Charsets.US_ASCII).toLongOrNull()?.toInt()
                        if (i < d.size && d[i] == 32.toByte()) i++
                        if (word == "bin") {
                            val end = (i.toLong() + maxOf(0, n ?: 0)).coerceAtMost(d.size.toLong()).toInt()
                            if (state.place == Place.PICTURE) picture.write(d, i, end - i)
                            i = end
                        } else { settle(); command(word, n) }
                    } else {
                        i++
                        when (next) {
                            '\''.code -> {
                                val value = if (i + 1 < d.size) String(d, i, 2, Charsets.US_ASCII).toIntOrNull(16) else null
                                i += 2
                                if (toSkip > 0) toSkip-- else if (value != null) bytes.write(value)
                            }
                            // Commands that only new programs know say so; the known ones among them are handled as usual.
                            '*'.code -> { val word = Regex("\\\\([a-z]+)").matchAt(String(d, i, minOf(40, d.size - i), Charsets.ISO_8859_1).trimStart(), 0)?.groupValues?.get(1); if (word !in setOf("fldinst", "shppict", "pntext")) into(Place.NOWHERE) }
                            '~'.code -> { settle(); say('\u00A0') }
                            '_'.code -> { settle(); say('-') }
                            '\n'.code, '\r'.code -> { settle(); if (state.place == Place.TEXT) paragraph() }
                            '\\'.code, '{'.code, '}'.code -> { settle(); if (toSkip > 0) toSkip-- else say(next.toChar()) }
                        }
                    }
                }
                13, 10, 0 -> {}
                else -> if (state.place == Place.PICTURE) {
                    val digit = Character.digit(c, 16)
                    if (digit >= 0) if (half < 0) half = digit else { picture.write(half * 16 + digit); half = -1 }
                } else if (toSkip > 0) toSkip--
                else if (c < 128 && bytes.size() == 0) say(c.toChar()) else bytes.write(c)
            }
        }
        settle()
        return doc.finish().also { it.title = title.trim() }
    }

    companion object {
        fun read(data: ByteArray): RichDoc {
            if (!String(data, 0, minOf(data.size, 64), Charsets.ISO_8859_1).trimStart('\uFEFF', 'ï', '»', '¿', ' ', '\n', '\r').startsWith("{\\rtf")) return RichDoc(blocks = RichDoc.paragraphs(decodeText(data)))
            return Rtf(data).read()
        }
        /** Windows numbers its alphabets twice. */
        private val charsets = mapOf(0 to 1252, 77 to 10000, 128 to 932, 129 to 949, 134 to 936, 136 to 950, 161 to 1253, 162 to 1254, 163 to 1258, 177 to 1255, 178 to 1256, 186 to 1257, 204 to 1251, 222 to 874, 238 to 1250)
    }
}

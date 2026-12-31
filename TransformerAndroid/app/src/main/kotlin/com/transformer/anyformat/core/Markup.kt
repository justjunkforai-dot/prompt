package com.transformer.anyformat.core

/** A small tree, for real XML and for the messy HTML of the real world. Names are local names: "w:p" and "p" are both "p". */
class XNode(/** "#text" for text */ val name: String) {
    var attributes: Map<String, String> = emptyMap()
    val children = ArrayList<XNode>()
    var value = ""

    val elements: List<XNode> get() = children.filter { it.name != TEXT }
    val text: String get() = if (name == TEXT) value else if (children.size == 1) children[0].text else StringBuilder().also(::gather).toString()
    private fun gather(out: StringBuilder) { if (name == TEXT) out.append(value) else for (child in children) child.gather(out) }
    operator fun get(attribute: String): String? = attributes[attribute]
    fun first(name: String): XNode? = children.firstOrNull { it.name == name }
    fun all(name: String): List<XNode> = children.filter { it.name == name }
    fun find(name: String): XNode? {
        for (child in children) { if (child.name == name) return child; child.find(name)?.let { return it } }
        return null
    }
    fun findAll(name: String): List<XNode> = ArrayList<XNode>().also { collect(name, it) }
    private fun collect(name: String, out: MutableList<XNode>) { for (child in children) { if (child.name == name) out += child; child.collect(name, out) } }

    companion object {
        const val TEXT = "#text"
        fun text(value: String) = XNode(TEXT).also { it.value = value }
        /** Forgives everything it can. Nothing when there isn't a single element in it. */
        fun parse(data: ByteArray, html: Boolean = false): XNode? = parse(decodeMarkup(data, html), html)
        fun parse(text: String, html: Boolean = false): XNode? = if (html) HtmlParser(text).run() else XmlParser(text, emptySet()) { }.run()
        /** Hands over every element of these names as soon as it's complete and then forgets it: big tables don't fit into memory as a tree. */
        fun each(data: ByteArray, vararg names: String, body: (XNode) -> Unit) { XmlParser(decodeMarkup(data, false), names.toSet(), body).run() }
    }
}

private val declared = Regex("""(?:encoding|charset)\s*=\s*["']?\s*([A-Za-z0-9_\-:.]+)""", RegexOption.IGNORE_CASE)

/** Text of a page or an XML file. What it says about its own letters is only believed when it isn't plainly UTF-8. */
internal fun decodeMarkup(data: ByteArray, html: Boolean): String {
    if (data.size > 3 && data[0] == 0.toByte() && data[1] == '<'.code.toByte()) return String(data, Charsets.UTF_16BE)
    if (data.size > 3 && data[0] == '<'.code.toByte() && data[1] == 0.toByte()) return String(data, Charsets.UTF_16LE)
    val head = String(data, 0, minOf(data.size, if (html) 2048 else 200), Charsets.ISO_8859_1)
    val name = declared.find(head)?.groupValues?.get(1)?.lowercase()
    if (name != null && !name.startsWith("utf") && (name.startsWith("iso-2022") || runCatching { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(data)) }.isFailure)) {
        // Browsers read Latin-1 as what Windows made of it.
        runCatching { return String(data, charset(if (name in setOf("iso-8859-1", "latin1", "us-ascii")) "windows-1252" else name)) }
    }
    return decodeText(data)
}

internal fun decodeEntities(s: String): String = Entities.decode(s, emptyMap())

fun escapeXML(s: String): String {
    val out = StringBuilder(s.length + 16)
    for ((i, c) in s.withIndex()) when {
        c == '&' -> out.append("&amp;")
        c == '<' -> out.append("&lt;")
        c == '>' -> out.append("&gt;")
        c == '"' -> out.append("&quot;")
        // Control characters and halves of letters are illegal in XML and would make Word refuse the file.
        c < ' ' && c != '\t' && c != '\n' && c != '\r' || c == '\uFFFE' || c == '\uFFFF' -> {}
        c.isHighSurrogate() && s.getOrNull(i + 1)?.isLowSurrogate() != true || c.isLowSurrogate() && s.getOrNull(i - 1)?.isHighSurrogate() != true -> {}
        else -> out.append(c)
    }
    return out.toString()
}

private object Entities {
    private val latin = ("nbsp iexcl cent pound curren yen brvbar sect uml copy ordf laquo not shy reg macr deg plusmn sup2 sup3 acute micro para middot cedil sup1 ordm raquo frac14 frac12 frac34 iquest Agrave Aacute " +
        "Acirc Atilde Auml Aring AElig Ccedil Egrave Eacute Ecirc Euml Igrave Iacute Icirc Iuml ETH Ntilde Ograve Oacute Ocirc Otilde Ouml times Oslash Ugrave Uacute Ucirc Uuml Yacute THORN szlig " +
        "agrave aacute acirc atilde auml aring aelig ccedil egrave eacute ecirc euml igrave iacute icirc iuml eth ntilde ograve oacute ocirc otilde ouml divide oslash ugrave uacute ucirc uuml yacute " +
        "thorn yuml").split(' ')
    private val others = ("OElig338 oelig339 Scaron352 scaron353 Yuml376 fnof402 circ710 tilde732 Alpha913 Beta914 Gamma915 Delta916 Epsilon917 Zeta918 Eta919 Theta920 Iota921 Kappa922 Lambda923 Mu924 Nu925 Xi926 " +
        "Omicron927 Pi928 Rho929 Sigma931 Tau932 Upsilon933 Phi934 Chi935 Psi936 Omega937 alpha945 beta946 gamma947 delta948 epsilon949 zeta950 eta951 theta952 iota953 kappa954 lambda955 mu956 nu957 " +
        "xi958 omicron959 pi960 rho961 sigmaf962 sigma963 tau964 upsilon965 phi966 chi967 psi968 omega969 thetasym977 upsih978 piv982 ensp8194 emsp8195 thinsp8201 zwnj8204 zwj8205 lrm8206 rlm8207 " +
        "ndash8211 mdash8212 lsquo8216 rsquo8217 sbquo8218 ldquo8220 rdquo8221 bdquo8222 dagger8224 Dagger8225 bull8226 hellip8230 permil8240 prime8242 Prime8243 lsaquo8249 rsaquo8250 oline8254 " +
        "frasl8260 euro8364 image8465 weierp8472 real8476 trade8482 alefsym8501 larr8592 uarr8593 rarr8594 darr8595 harr8596 crarr8629 lArr8656 uArr8657 rArr8658 dArr8659 hArr8660 forall8704 part8706 " +
        "exist8707 empty8709 nabla8711 isin8712 notin8713 ni8715 prod8719 sum8721 minus8722 lowast8727 radic8730 prop8733 infin8734 ang8736 and8743 or8744 cap8745 cup8746 int8747 sim8764 cong8773 " +
        "asymp8776 ne8800 equiv8801 le8804 ge8805 sub8834 sup8835 nsub8836 sube8838 supe8839 oplus8853 otimes8855 perp8869 sdot8901 lceil8968 rceil8969 lfloor8970 rfloor8971 lang9001 rang9002 loz9674 " +
        "spades9824 clubs9827 hearts9829 diams9830").split(' ')
    val names: Map<String, Int> = latin.withIndex().associate { it.value to 160 + it.index } + others.associate { word -> word.takeWhile { it.isLetter() }.let { it to word.drop(it.length).toInt() } } +
        mapOf("amp" to 38, "lt" to 60, "gt" to 62, "quot" to 34, "apos" to 39, "there4" to 8756, "AMP" to 38, "LT" to 60, "GT" to 62, "QUOT" to 34)
    /** What Windows puts where the standard has nothing. */
    private const val WINDOWS = "\u20AC\u0081\u201A\u0192\u201E\u2026\u2020\u2021\u02C6\u2030\u0160\u2039\u0152\u008D\u017D\u008F\u0090\u2018\u2019\u201C\u201D\u2022\u2013\u2014\u02DC\u2122\u0161\u203A\u0153\u009D\u017E\u0178"

    fun decode(s: String, own: Map<String, String>): String {
        var at = s.indexOf('&')
        if (at < 0) return s
        val out = StringBuilder(s.length)
        var from = 0
        while (at >= 0) {
            out.append(s, from, at)
            var end = at + 1
            while (end < s.length && end - at < 40 && (s[end].isLetterOrDigit() || s[end] == '#' || s[end] == '.' || s[end] == '_' || s[end] == '-')) end++
            val word = s.substring(at + 1, end)
            val hex = word.startsWith("#x") || word.startsWith("#X")
            val code = when {
                hex -> word.drop(2).toIntOrNull(16)
                word.startsWith("#") -> word.drop(1).toIntOrNull()
                else -> names[word]
            }
            // "?a=1&copy=2" in an address isn't about copyright.
            val text = if (code == null || end < s.length && s[end] == '=') own[word] else if (code in 128..159) WINDOWS[code - 128].toString() else if (Character.isValidCodePoint(code) && code !in 0xD800..0xDFFF && code != 0) String(Character.toChars(code)) else "\uFFFD"
            if (text == null) { out.append('&'); from = at + 1 } else { out.append(text); from = if (end < s.length && s[end] == ';') end + 1 else end }
            at = s.indexOf('&', from)
        }
        return out.append(s, from, s.length).toString()
    }
}

/** What XML and HTML share: cutting the text into tags and what's between them. Nothing here goes back, so broken files can't make it slow. */
private abstract class Markup(val source: String) {
    var at = 0
    val stack = ArrayList<XNode>()
    val entities = HashMap<String, String>()

    /** [name] as it's written. */
    abstract fun opens(name: String, attributes: Map<String, String>, closed: Boolean)
    abstract fun closes(name: String)
    open fun says(text: String) { if (text.isNotEmpty()) stack.lastOrNull()?.children?.add(XNode.text(text)) }
    fun decode(s: String) = Entities.decode(s, entities)

    private fun jump(mark: String, from: Int) = source.indexOf(mark, from).let { if (it < 0) source.length else it + mark.length }

    fun read() {
        while (at < source.length) {
            val next = source.indexOf('<', at)
            if (next < 0) { says(decode(source.substring(at))); break }
            if (next > at) says(decode(source.substring(at, next)))
            at = next
            val c = source.getOrNull(at + 1) ?: break
            when {
                source.startsWith("<!--", at) -> at = jump("-->", at + 4)
                source.startsWith("<![CDATA[", at) -> { val end = source.indexOf("]]>", at).let { if (it < 0) source.length else it }; says(source.substring(at + 9, maxOf(at + 9, end))); at = minOf(source.length, end + 3) }
                c == '!' -> doctype()
                c == '?' -> at = if (this is HtmlParser) jump(">", at) else jump("?>", at)
                c == '/' -> { val end = source.indexOf('>', at).let { if (it < 0) source.length else it }; closes(source.substring(at + 2, end).trim()); at = minOf(source.length, end + 1) }
                c.isLetter() || c == '_' || c == ':' -> tag()
                else -> { says("<"); at++ }
            }
        }
    }

    private fun doctype() {
        val end = source.indexOf('>', at).let { if (it < 0) source.length else it }
        val list = source.indexOf('[', at)
        if (list < 0 || list > end) { at = minOf(source.length, end + 1); return }
        val stop = source.indexOf(']', list).let { if (it < 0) source.length else it }
        for (m in Regex("<!ENTITY\\s+([^\\s%]+)\\s+(?:\"([^\"]*)\"|'([^']*)')").findAll(source.substring(list, stop))) if (entities.size < 1000) entities[m.groupValues[1]] = (m.groupValues[2] + m.groupValues[3]).take(1000)
        at = jump(">", stop)
    }

    private fun tag() {
        var i = at + 1
        while (i < source.length && !source[i].isWhitespace() && source[i] != '>' && source[i] != '/') i++
        val name = source.substring(at + 1, i)
        var attributes: LinkedHashMap<String, String>? = null
        var closed = false
        while (true) {
            while (i < source.length && (source[i].isWhitespace() || source[i] == '/')) { closed = source[i] == '/'; i++ }
            if (i >= source.length || source[i] == '>') break
            val start = i
            i++  // an attribute has at least one letter, whatever it is
            while (i < source.length && !source[i].isWhitespace() && source[i] != '=' && source[i] != '>' && source[i] != '/') i++
            val key = source.substring(start, i)
            while (i < source.length && source[i].isWhitespace()) i++
            var value = ""
            if (i < source.length && source[i] == '=') {
                i++
                while (i < source.length && source[i].isWhitespace()) i++
                val quote = source.getOrNull(i)
                if (quote == '"' || quote == '\'') {
                    val end = source.indexOf(quote, i + 1).let { if (it < 0) source.length else it }
                    value = source.substring(i + 1, end)
                    i = minOf(source.length, end + 1)
                } else {
                    val from = i
                    while (i < source.length && !source[i].isWhitespace() && source[i] != '>') i++
                    value = source.substring(from, i)
                }
            }
            closed = false
            if (key.startsWith("xmlns")) continue
            val map = attributes ?: LinkedHashMap<String, String>().also { attributes = it }
            val short = key.substringAfterLast(':').let { if (this is HtmlParser) it.lowercase() else it }
            // "r:id" says more than "id" next to it.
            if (':' in key || short !in map) map[short] = decode(value)
        }
        at = minOf(source.length, i + 1)
        opens(name, attributes ?: emptyMap(), closed)
    }

    companion object { /** Nobody needs more, and what walks through the tree has only so much room. */ const val DEEPEST = 400 }
}

private class XmlParser(source: String, private val wanted: Set<String>, private val body: (XNode) -> Unit) : Markup(source) {
    private var root: XNode? = null
    private var tooDeep = 0

    fun run(): XNode? { read(); while (wanted.isNotEmpty() && stack.isNotEmpty()) leave(); return root }
    override fun opens(name: String, attributes: Map<String, String>, closed: Boolean) {
        if (root != null && stack.isEmpty()) return  // a second root, or what's left behind the first
        val node = XNode(name.substringAfterLast(':'))
        node.attributes = attributes
        if (stack.isEmpty()) root = node else stack.last().children += node
        if (stack.size >= DEEPEST) { if (!closed) tooDeep++; return }
        stack += node
        if (closed) leave()
    }
    override fun closes(name: String) {
        if (tooDeep > 0) { tooDeep--; return }
        val short = name.substringAfterLast(':')
        val index = stack.indexOfLast { it.name == short }
        if (index >= 0) while (stack.size > index) leave()
    }
    private fun leave() {
        val node = stack.removeAt(stack.size - 1)
        if (node.name in wanted) { body(node); stack.lastOrNull()?.children?.let { it.removeAt(it.size - 1) } }
    }
}

private class HtmlParser(source: String) : Markup(source) {
    private val root = XNode("html")
    private var isEmpty = true

    fun run(): XNode? { stack += root; read(); return if (isEmpty) null else root }

    override fun says(text: String) {
        if (text.isBlank() && stack.last().name in setOf("html", "head", "table", "tr", "tbody", "thead", "ul", "ol")) return
        if (stack.last().name == "head" && text.isNotBlank()) pop()
        super.says(text)
    }

    override fun opens(name: String, attributes: Map<String, String>, closed: Boolean) {
        val tag = name.lowercase()
        isEmpty = false
        if (tag == "html") { root.attributes = attributes + root.attributes; return }
        if (tag == "body") { if (stack.any { it.name == "body" }) return; while (stack.size > 1) pop() }
        else if (stack.last().name == "head" && tag !in inHead) pop()
        when (tag) {
            "li" -> closeOpen(setOf("li"), setOf("ul", "ol"))
            "dt", "dd" -> closeOpen(setOf("dt", "dd"), setOf("dl"))
            "td", "th" -> closeOpen(setOf("td", "th", "caption"), setOf("tr", "table"), keep = false)
            "tr" -> closeOpen(setOf("tr", "caption"), setOf("table", "tbody", "thead", "tfoot"), keep = false)
            "tbody", "thead", "tfoot" -> closeOpen(setOf("tbody", "thead", "tfoot", "tr", "caption"), setOf("table"), keep = false)
            "option", "optgroup" -> closeOpen(setOf("option"), setOf("select"))
            "a" -> closeOpen(setOf("a"), cells)
        }
        if (tag in blocks) closeOpen(setOf("p"), cells + "button")
        val node = XNode(tag)
        node.attributes = attributes
        stack.last().children += node
        // "<div/>" is over for this reader, not for browsers: books are often real XML.
        if (tag in void || closed) return
        if (tag in raw) {
            var end = at
            while (true) { end = source.indexOf("</", end); if (end < 0 || source.startsWith(tag, end + 2, ignoreCase = true)) break; end += 2 }
            if (end < 0) end = source.length
            val text = source.substring(at, end)
            if (text.isNotEmpty()) node.children += XNode.text(if (tag == "title" || tag == "textarea") decode(text) else text)
            at = source.indexOf('>', end).let { if (it < 0) source.length else it + 1 }
            return
        }
        if (stack.size < DEEPEST) stack += node
    }

    override fun closes(name: String) {
        val tag = name.lowercase().substringBefore(' ')
        if (tag == "html" || tag == "body") return
        if (tag == "br") { stack.last().children += XNode("br"); return }
        var index = stack.size - 1
        while (index > 0 && stack[index].name != tag) {
            // A stray "</b>" in a cell doesn't end the table around it.
            if (stack[index].name in cells && tag !in tables && tag !in cells) return
            index--
        }
        if (index > 0) closeTo(index, tag !in tables && tag !in cells)
    }

    private fun pop() { stack.removeAt(stack.size - 1) }

    /** Ends the nearest open element of one of the [names], but doesn't look further out than [walls]. */
    private fun closeOpen(names: Set<String>, walls: Set<String>, keep: Boolean = true) {
        // Of several around each other the outermost has to go: "tr" ends the cell and the row before it.
        var found = -1
        for (i in stack.indices.reversed()) { if (stack[i].name in walls) break; if (stack[i].name in names) found = i }
        if (found > 0) closeTo(found, keep)
    }

    /** "<b>one<p>two" and "<b><i>one</b>two</i>": bold and italic go on where the block or the other one ends. */
    private fun closeTo(index: Int, keep: Boolean) {
        val again = if (keep) stack.subList(index + 1, stack.size).filter { it.name in styles } else emptyList()
        while (stack.size > index) pop()
        for (node in again.take(20)) {
            val copy = XNode(node.name)
            copy.attributes = node.attributes
            stack.last().children += copy
            if (stack.size < DEEPEST) stack += copy
        }
    }

    private companion object {
        fun words(s: String) = s.split(' ').toSet()
        val void = words("area base basefont bgsound br col embed frame hr img input keygen link meta param source track wbr")
        val raw = words("script style title textarea xmp iframe noembed noframes")
        val inHead = words("title meta link style script base noscript template")
        val cells = words("td th caption table")
        val tables = words("table tbody thead tfoot tr td th caption")
        val styles = words("a b big code em font i s small strike strong tt u ins del span")
        val blocks = words("address article aside blockquote center details dir div dl fieldset figcaption figure footer form h1 h2 h3 h4 h5 h6 header hr main menu nav ol p pre section summary table ul li dt dd")
    }
}

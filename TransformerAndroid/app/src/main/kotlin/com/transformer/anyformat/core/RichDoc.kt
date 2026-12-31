package com.transformer.anyformat.core

import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** The one shape every text document passes through: some readers and some writers instead of a converter for every pair. */
class RichDoc(var title: String = "", blocks: List<Block> = emptyList()) {
    data class Run(val text: String, val bold: Boolean = false, val italic: Boolean = false, val underline: Boolean = false, val strike: Boolean = false, val code: Boolean = false, val link: String? = null)
    sealed class Block {
        /** [level]: 1 to 6. */
        class Heading(val level: Int, val runs: List<Run>) : Block()
        class Paragraph(val runs: List<Run>) : Block()
        class Item(val ordered: Boolean, val level: Int, val runs: List<Run>) : Block()
        class Quote(val runs: List<Run>) : Block()
        class Code(val text: String) : Block()
        class Table(val rows: List<List<String>>) : Block()
        /** [data] is a PNG or a JPEG. */
        class Picture(val data: ByteArray, val isPNG: Boolean, val width: Int, val height: Int) : Block() { val extension get() = if (isPNG) "png" else "jpg" }
        data object Rule : Block()
        /** What's written in it. */
        val words: List<Run> get() = when (this) { is Heading -> runs; is Paragraph -> runs; is Item -> runs; is Quote -> runs; else -> emptyList() }
    }

    val blocks: MutableList<Block> = blocks.toMutableList()
    val tables: List<List<List<String>>> get() = blocks.filterIsInstance<Block.Table>().map { it.rows }
    val isEmpty: Boolean get() = blocks.all { it is Block.Rule || it !is Block.Code && it !is Block.Table && it !is Block.Picture && it.words.all { run -> run.text.isBlank() } }

    companion object {
        fun plain(text: String) = listOf(Run(text))

        /** Pictures of other kinds become PNGs. Nothing when it can't be read. */
        fun picture(data: ByteArray): Block.Picture? {
            val known = Images.measure(data)
            if (known != null) return Block.Picture(data, data[0] == 0x89.toByte(), known.first, known.second)
            return Images.png(data)?.let { png -> Images.measure(png)?.let { Block.Picture(png, true, it.first, it.second) } }
        }

        // MARK: Readers

        /** What can be read as text. Some of it (tables, data) comes from elsewhere, see [Converter.richDoc]. */
        val readable: Set<String> = setOf("docx", "docm", "dotx", "doc", "odt", "odp", "pptx", "ppsx", "ppt", "epub", "fb2", "mobi", "azw", "azw3", "prc", "ipynb", "html", "htm", "xhtml", "webarchive", "md", "markdown", "rtf", "pages", "key")

        /** Nothing when it's no document. */
        suspend fun read(file: File, kind: FileKind): RichDoc? {
            val ext = file.extension.lowercase()
            val doc = when (ext) {
                "docx", "docm", "dotx" -> Package(file).use(::docx)
                "doc" -> doc(file)
                "odt" -> Package(file).use(::openDocument)
                "pptx", "ppsx", "ppt", "odp" -> SlideShow.read(file).doc()
                "epub" -> Package(file).use(::epub)
                "fb2" -> fb2(file.readBytes())
                "mobi", "azw", "azw3", "prc" -> Mobi.read(file)
                "ipynb" -> notebook(file)
                "html", "htm", "xhtml" -> page(file)
                "webarchive" -> webarchive(file)
                "md", "markdown" -> markdown(decodeText(file.readBytes()), beside(file.parentFile))
                "rtf" -> Rtf.read(file.readBytes())
                "pages", "key" -> IWork.doc(file)
                else -> {
                    if (kind != FileKind.TEXT && kind != FileKind.SUBTITLE && kind != FileKind.DATA) return null
                    val text = decodeText(file.readBytes())
                    RichDoc(blocks = if (ext in setOf("txt", "text", "")) paragraphs(text) else listOf(Block.Code(text.replace("\r\n", "\n"))))
                }
            }
            if (doc.title.isBlank()) doc.title = Paths.stem(file.name)
            return doc
        }

        /** Many a ".doc" is something else that Word opens all the same. */
        private fun doc(file: File): RichDoc {
            val head = FileKind.readHead(file, 512)
            val start = String(head, Charsets.ISO_8859_1).trimStart()
            return when {
                start.startsWith("{\\rtf") -> Rtf.read(file.readBytes())
                start.startsWith("PK") -> Package(file).use(::docx)
                start.startsWith("<") -> page(file)
                else -> OldWord.read(file)
            }
        }

        fun paragraphs(text: String): List<Block> = text.replace("\r\n", "\n").replace('\r', '\n').split('\n').map { Block.Paragraph(plain(it)) }

        // MARK: HTML

        internal fun unescaped(address: String): String = runCatching { URLDecoder.decode(address.replace("+", "%2B"), "UTF-8") }.getOrDefault(address)

        /** Finds pictures inside the address itself, and files that lie next to the page. */
        private fun beside(folder: File?): (String) -> ByteArray? = { source ->
            if (source.startsWith("data:")) embedded(source)
            else if (folder == null || "://" in source) null
            else File(folder, unescaped(source.substringBefore('?').substringBefore('#'))).canonicalFile.takeIf { it.isFile && (Paths.isOurs(it) || Paths.inside(it, folder.canonicalFile) != null) }?.let { runCatching { it.readBytes() }.getOrNull() }
        }
        private fun embedded(source: String): ByteArray? {
            val body = source.substringAfter(',', "")
            return if (";base64" in source.substringBefore(',')) runCatching { Base64.getMimeDecoder().decode(unescaped(body)) }.getOrNull() else unescaped(body).encodeToByteArray()
        }

        fun page(file: File): RichDoc = html(file.readBytes(), beside(file.parentFile))
        fun html(data: ByteArray, image: (String) -> ByteArray? = { if (it.startsWith("data:")) embedded(it) else null }): RichDoc = XNode.parse(data, html = true)?.let { html(it, image) } ?: RichDoc()
        fun html(root: XNode, image: (String) -> ByteArray?): RichDoc {
            // Books say "bold" in a style sheet more often than with a tag. Rules for a class are understood, nothing more.
            val looks = HashMap<String, String>()
            for (sheet in root.findAll("style").map { it.text } + root.findAll("link").filter { it["rel"]?.lowercase() == "stylesheet" }.mapNotNull { l -> l["href"]?.let(image)?.let(::decodeText) })
                for (rule in Regex("([^{}]+)\\{([^{}]*)\\}").findAll(sheet)) for (name in rule.groupValues[1].split(',')) Regex("^[a-zA-Z0-9]*\\.([\\w-]+)$").find(name.trim())?.let { looks.merge(it.groupValues[1], rule.groupValues[2]) { a, b -> "$a;$b" } }
            val reader = HtmlReader(image, looks)
            reader.walk(root, Run(""), null, -1)
            reader.flush()
            return RichDoc(root.find("title")?.text?.trim().orEmpty(), reader.blocks)
        }

        private val space = Regex("[ \t\r\n]+")
        /** The words of a table cell, with its line breaks. */
        private fun cellText(cell: XNode): String {
            val out = StringBuilder()
            fun walk(node: XNode) {
                if (node.name == XNode.TEXT) { out.append(node.value.replace('\n', ' ').replace('\r', ' ')); return }
                if (node.name == "script" || node.name == "style") return
                val isBlock = node.name == "br" || node.name in blockTags
                if (isBlock) out.append('\n')
                node.children.forEach(::walk)
                if (isBlock && node.name != "br") out.append('\n')
            }
            cell.children.forEach(::walk)
            return out.lines().map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        }
        /** Lists that go inwards by their style alone: "List Bullet 2". */
        private val inwards = Regex("list(?: |_20_)(?:bullet|number|continue)?(?: |_20_)?([2-5])", RegexOption.IGNORE_CASE)
        private val blockTags = setOf("p", "div", "section", "article", "header", "footer", "main", "nav", "aside", "tr", "dt", "dd", "figure", "figcaption", "address", "body", "td", "th", "center")

        private class HtmlReader(val image: (String) -> ByteArray?, val looks: Map<String, String>) {
            val blocks = ArrayList<Block>()
            private var runs = ArrayList<Run>()
            private var wrap: (List<Run>) -> Block = Block::Paragraph

            fun flush() {
                // The white space HTML ignores at the edges of a block.
                while (runs.isNotEmpty() && runs[0].text.isBlank()) runs.removeAt(0)
                while (runs.isNotEmpty() && runs.last().text.isBlank()) runs.removeAt(runs.size - 1)
                if (runs.isNotEmpty()) {
                    runs[0] = runs[0].copy(text = runs[0].text.trimStart())
                    runs[runs.size - 1] = runs.last().let { it.copy(text = it.text.trimEnd()) }
                    blocks += wrap(runs)
                }
                runs = ArrayList()
            }

            private fun block(node: XNode, style: Run, list: Boolean?, level: Int, newWrap: (List<Run>) -> Block) {
                flush()
                val old = wrap
                wrap = newWrap
                for (child in node.children) walk(child, style, list, level)
                flush()
                wrap = old
            }

            fun walk(node: XNode, style: Run, list: Boolean?, level: Int) {
                var s = style
                when (node.name) {
                    XNode.TEXT -> {
                        val squeezed = space.replace(node.value, " ")
                        if (squeezed == " " && runs.lastOrNull()?.text?.lastOrNull()?.isWhitespace() != false) return
                        if (squeezed.isNotEmpty()) runs += s.copy(text = squeezed)
                        return
                    }
                    "script", "style", "head", "template", "noscript", "svg", "meta", "link" -> return
                    "h1", "h2", "h3", "h4", "h5", "h6" -> return block(node, s, list, level) { Block.Heading(node.name[1] - '0', it) }
                    "li" -> { var isFirst = true; return block(node, s, list, level) { if (isFirst) { isFirst = false; Block.Item(list == true, maxOf(0, level), it) } else Block.Paragraph(it) } }
                    "ul", "ol" -> { flush(); for (child in node.children) walk(child, s, node.name == "ol", level + 1); flush(); return }
                    "blockquote" -> return block(node, s, list, level) { Block.Quote(it) }
                    "pre" -> { flush(); blocks += Block.Code(node.text.trim('\n', '\r')); return }
                    "table" -> {
                        flush()
                        val rows = node.findAll("tr").map { tr ->
                            tr.elements.filter { it.name == "td" || it.name == "th" }.flatMap { cell -> listOf(cellText(cell)) + List(((cell["colspan"]?.toIntOrNull() ?: 1).coerceIn(1, 100)) - 1) { "" } }
                        }.filter { it.isNotEmpty() }
                        // A table around a single cell, or around other tables, is there for the look of the page.
                        if (node.find("table") == null && (rows.size > 1 || (rows.firstOrNull()?.size ?: 0) > 1)) { blocks += Block.Table(rows); return }
                    }
                    "br" -> { runs += Run("\n"); return }
                    "hr" -> { flush(); blocks += Block.Rule; return }
                    "img", "image" -> { (node["src"] ?: node["href"])?.let(image)?.let(::picture)?.let { flush(); blocks += it }; return }
                    "b", "strong" -> s = s.copy(bold = true)
                    "i", "em", "cite" -> s = s.copy(italic = true)
                    "u", "ins" -> s = s.copy(underline = true)
                    "s", "del", "strike" -> s = s.copy(strike = true)
                    "code", "kbd", "samp", "tt" -> s = s.copy(code = true)
                    "a" -> node["href"]?.let { if (':' in it) s = s.copy(link = it) }
                }
                val rules = node["class"]?.split(' ')?.mapNotNull(looks::get).orEmpty() + listOfNotNull(node["style"])
                if (rules.isNotEmpty()) {
                    val css = space.replace(rules.joinToString(";").lowercase(), "")
                    if ("display:none" in css) return
                    if ("font-weight:bold" in css || "font-weight:700" in css) s = s.copy(bold = true)
                    if ("font-style:italic" in css) s = s.copy(italic = true)
                    if ("line-through" in css) s = s.copy(strike = true)
                }
                if (node.name in blockTags) block(node, s, list, level, wrap) else for (child in node.children) walk(child, s, list, level)
            }
        }

        /** What Safari saves: the page and everything that belongs to it, in a property list. */
        private fun webarchive(file: File): RichDoc {
            val archive = Plist.read(file.readBytes()) as? Map<*, *>
            val main = archive?.get("WebMainResource") as? Map<*, *>
            val data = main?.get("WebResourceData") as? ByteArray ?: throw AppError("This web page is damaged.")
            val base = main["WebResourceURL"]?.toString().orEmpty()
            val others = (archive["WebSubresources"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().associate { it["WebResourceURL"].toString() to it["WebResourceData"] as? ByteArray }
            return html(data) { source -> if (source.startsWith("data:")) embedded(source) else others[source] ?: runCatching { others[URI(base).resolve(source).toString()] }.getOrNull() }
        }

        // MARK: Word

        private fun docx(zip: Package): RichDoc {
            val body = zip.xml("word/document.xml")?.first("body") ?: throw AppError("This Word document is damaged.")
            val links = zip.relations("word/_rels/document.xml.rels")
            val headings = hashMapOf("Title" to 1)
            /** Which list a paragraph belongs to, for styles that say so. */
            val lists = HashMap<String, XNode>()
            val depths = HashMap<String, Int>()
            for (style in zip.xml("word/styles.xml")?.all("style").orEmpty()) {
                val name = style.first("name")?.get("val").orEmpty().lowercase()
                if (name.startsWith("heading ")) name.drop(8).toIntOrNull()?.let { headings[style["styleId"] ?: ""] = it }
                style.first("pPr")?.first("numPr")?.let { lists[style["styleId"] ?: ""] = it }
                inwards.matchEntire(name)?.let { depths[style["styleId"] ?: ""] = it.groupValues[1].toInt() - 1 }
            }
            val numbering = zip.xml("word/numbering.xml")
            val formats = numbering?.all("abstractNum").orEmpty().associate { a -> a["abstractNumId"] to a.all("lvl").associate { it["ilvl"] to (it.first("numFmt")?.get("val") !in setOf("bullet", "none")) } }
            val ordered = numbering?.all("num").orEmpty().associate { it["numId"] to formats[it.first("abstractNumId")?.get("val")].orEmpty() }
            fun isOn(node: XNode?) = node != null && node["val"] !in setOf("0", "false", "none")
            val doc = RichDoc()

            fun walk(node: XNode) {
                fun paragraph(p: XNode) {
                    val runs = ArrayList<Run>()
                    val after = ArrayList<() -> Unit>()
                    fun drawing(node: XNode) {
                        for (blip in node.findAll("blip") + node.findAll("imagedata")) {
                            val target = links[blip["embed"] ?: blip["id"] ?: ""] ?: continue
                            zip.data(if (target.startsWith("/")) target else "word/$target")?.let(::picture)?.let { after += { doc.blocks += it } }
                        }
                        for (box in node.findAll("txbxContent")) after += { walk(box) }
                    }
                    fun inline(node: XNode, link: String?) {
                        for (c in node.children) when (c.name) {
                            "r" -> {
                                val look = c.first("rPr")
                                if (isOn(look?.first("vanish"))) continue
                                val text = StringBuilder()
                                for (piece in c.children) when (piece.name) {
                                    "t" -> text.append(piece.text)
                                    "tab" -> text.append('\t')
                                    "br", "cr" -> text.append('\n')
                                    "noBreakHyphen" -> text.append('-')
                                    // The same drawing twice, for new and for old programs.
                                    "AlternateContent" -> (piece.first("Choice") ?: piece.first("Fallback"))?.let(::drawing)
                                    "drawing", "pict", "object" -> drawing(piece)
                                }
                                if (text.isNotEmpty()) runs += Run(text.toString(), isOn(look?.first("b")), isOn(look?.first("i")), link == null && isOn(look?.first("u")), isOn(look?.first("strike")), false, link)
                            }
                            "hyperlink" -> inline(c, links[c["id"] ?: ""] ?: link)
                            "ins", "moveTo", "smartTag", "sdt", "sdtContent", "fldSimple", "oMath", "oMathPara" -> inline(c, link)
                        }
                    }
                    inline(p, null)
                    val look = p.first("pPr")
                    val style = look?.first("pStyle")?.get("val") ?: ""
                    val level = headings[style] ?: look?.first("outlineLvl")?.get("val")?.toIntOrNull()?.takeIf { it < 9 }?.plus(1)
                    val number = look?.first("numPr") ?: lists[style]
                    val id = number?.first("numId")?.get("val")
                    if (level != null && runs.isNotEmpty()) doc.blocks += Block.Heading(level.coerceIn(1, 6), runs)
                    else if (id != null && id != "0") { val depth = number.first("ilvl")?.get("val") ?: "0"; doc.blocks += Block.Item(ordered[id]?.get(depth) == true, maxOf(depth.toIntOrNull() ?: 0, depths[style] ?: 0), runs) }
                    else if (runs.isNotEmpty() || after.isEmpty()) doc.blocks += Block.Paragraph(runs)
                    for (more in after) more()
                }
                fun text(cell: XNode): String = cell.elements.flatMap { if (it.name == "tbl") it.findAll("p") else if (it.name == "p") listOf(it) else it.findAll("p") }.joinToString("\n") { p ->
                    p.findAll("r").filter { !isOn(it.first("rPr")?.first("vanish")) }.joinToString("") { r -> r.elements.joinToString("") { when (it.name) { "t" -> it.text; "br", "cr" -> "\n"; "tab" -> "\t"; "noBreakHyphen" -> "-"; else -> "" } } }
                }
                for (c in node.elements) when (c.name) {
                    "p" -> paragraph(c)
                    "tbl" -> doc.blocks += Block.Table(c.all("tr").map { row ->
                        row.all("tc").flatMap { cell ->
                            val look = cell.first("tcPr")
                            val goesOn = look?.first("vMerge")?.let { it["val"] != "restart" } == true
                            listOf(if (goesOn) "" else text(cell)) + List(((look?.first("gridSpan")?.get("val")?.toIntOrNull() ?: 1).coerceIn(1, 100)) - 1) { "" }
                        }
                    })
                    "sdt", "sdtContent", "ins", "customXml", "moveTo" -> walk(c)
                }
            }
            walk(body)
            doc.title = zip.xml("docProps/core.xml")?.first("title")?.text?.trim().orEmpty()
            return doc
        }

        // MARK: OpenDocument

        private fun openDocument(zip: Package): RichDoc {
            val content = zip.xml("content.xml") ?: throw AppError(if (zip.data("META-INF/manifest.xml")?.let { "encryption-data" in decodeText(it) } == true) "This document is locked with a password, and that kind of lock can't be opened here." else "This document is damaged.")
            val body = content.first("body") ?: throw AppError("This document is damaged.")
            val doc = RichDoc(zip.xml("meta.xml")?.find("title")?.text?.trim().orEmpty())
            val reader = OpenText(zip, listOfNotNull(zip.xml("styles.xml"), content))
            val ordered = (content.findAll("list-style") + zip.xml("styles.xml")?.findAll("list-style").orEmpty()).associate { style -> style["name"] to style.elements.associate { it["level"] to (it.name == "list-level-style-number") } }
            fun walk(node: XNode, level: Int, list: String?) {
                for (c in node.elements) when (c.name) {
                    "p", "h" -> {
                        val (runs, pictures) = reader.read(c)
                        val depth = c["outline-level"]?.toIntOrNull() ?: reader.outline(c["style-name"])
                        if (c.name == "h" || depth != null) doc.blocks += Block.Heading((depth ?: 1).coerceIn(1, 6), runs)
                        else if (level >= 0) doc.blocks += Block.Item(ordered[list]?.get((level + 1).toString()) == true, maxOf(level, reader.depth(c["style-name"])), runs)
                        else if (runs.isNotEmpty() || pictures.isEmpty()) doc.blocks += Block.Paragraph(runs)
                        doc.blocks += pictures
                    }
                    "list" -> walk(c, level + 1, c["style-name"] ?: list)
                    "table" -> doc.blocks += Block.Table(c.findAll("table-row").map { row ->
                        val cells = row.elements.filter { it.name == "table-cell" || it.name == "covered-table-cell" }.flatMap { cell -> List((cell["number-columns-repeated"]?.toIntOrNull() ?: 1).coerceIn(1, 100)) { reader.lines(cell) } }
                        cells.dropLastWhile { it.isEmpty() }.ifEmpty { cells.take(1) }
                    })
                    "notes", "tracked-changes", "sequence-decls", "forms" -> {}
                    "image" -> c["href"]?.let(zip::data)?.let(::picture)?.let { doc.blocks += it }
                    else -> walk(c, level, list)
                }
            }
            walk(body, -1, null)
            return doc
        }

        /** Text with its looks, as odt and odp write it. */
        internal class OpenText(val zip: Package, roots: List<XNode>) {
            private val looks = HashMap<String, Run>()
            private val outlines = HashMap<String, Int>()
            private val parents = HashMap<String, String>()
            init {
                for (style in roots.flatMap { it.findAll("style") }) {
                    val name = style["name"] ?: continue
                    val look = style.first("text-properties")
                    looks[name] = Run("", look?.get("font-weight") == "bold", look?.get("font-style") == "italic", look?.get("text-underline-style").let { it != null && it != "none" }, look?.get("text-line-through-style").let { it != null && it != "none" })
                    style["default-outline-level"]?.toIntOrNull()?.let { outlines[name] = it }
                    if (name == "Title") outlines[name] = 1
                    if (name.startsWith("Heading_20_")) name.drop(11).toIntOrNull()?.let { outlines.putIfAbsent(name, it) }
                    style["parent-style-name"]?.let { parents[name] = it }
                }
                // "P3" is a "Heading 1" with a small change.
                for (name in parents.keys) { var up: String? = name; var n = 0; while (up != null && up !in outlines && n++ < 20) up = parents[up]; outlines[up]?.let { outlines[name] = it } }
            }
            fun outline(style: String?) = outlines[style]
            fun depth(style: String?) = listOfNotNull(style, parents[style]).firstNotNullOfOrNull { inwards.matchEntire(it)?.groupValues?.get(1)?.toInt() }?.minus(1) ?: 0
            fun read(node: XNode): Pair<List<Run>, List<Block>> {
                val runs = ArrayList<Run>()
                val pictures = ArrayList<Block>()
                fun inline(node: XNode, style: Run) {
                    for (c in node.children) when (c.name) {
                        XNode.TEXT -> space.replace(c.value, " ").let { if (it.isNotEmpty()) runs += style.copy(text = it) }
                        "s" -> runs += style.copy(text = " ".repeat((c["c"]?.toIntOrNull() ?: 1).coerceIn(1, 1000)))
                        "tab" -> runs += style.copy(text = "\t")
                        "line-break" -> runs += style.copy(text = "\n")
                        "image" -> c["href"]?.let(zip::data)?.let(::picture)?.let { pictures += it }
                        "note", "annotation" -> {}
                        else -> inline(c, mixed(style, c["style-name"]).let { if (c.name == "a" && c["href"]?.contains(':') == true) it.copy(link = c["href"], underline = false) else it })
                    }
                }
                inline(node, mixed(Run(""), node["style-name"]))
                return runs to pictures
            }
            private fun mixed(a: Run, name: String?): Run { val b = looks[name] ?: return a; return a.copy(bold = a.bold || b.bold, italic = a.italic || b.italic, underline = a.underline || b.underline, strike = a.strike || b.strike) }
            fun lines(node: XNode) = node.findAll("p").joinToString("\n") { p -> read(p).first.joinToString("") { it.text } }
        }

        // MARK: E-books, notebooks

        private fun epub(zip: Package): RichDoc {
            val path = zip.xml("META-INF/container.xml")?.find("rootfile")?.get("full-path")
            val book = path?.let(zip::xml) ?: throw AppError("This e-book is damaged.")
            if (zip.data("META-INF/rights.xml") != null) throw AppError("This book is copy-protected (DRM), so only its own reader app can open it.")
            val items = book.first("manifest")?.all("item").orEmpty().associate { (it["id"] ?: "") to unescaped(it["href"] ?: "") }
            val doc = RichDoc(book.find("title")?.text?.trim().orEmpty())
            fun near(place: String, other: String) = if (other.startsWith("/")) other else place.substringBeforeLast('/', "") + "/" + other
            for (ref in book.first("spine")?.all("itemref").orEmpty()) {
                val chapter = near(path, items[ref["idref"] ?: ""] ?: continue)
                val data = zip.data(chapter) ?: continue
                doc.blocks += html(data) { source -> if (source.startsWith("data:")) embedded(source) else zip.data(near(chapter, unescaped(source.substringBefore('#')))) }.blocks
            }
            return doc
        }

        private fun fb2(data: ByteArray): RichDoc {
            val root = XNode.parse(data) ?: throw AppError("This e-book is damaged.")
            val pictures = root.all("binary").associate { "#" + (it["id"] ?: "") to runCatching { Base64.getMimeDecoder().decode(it.text) }.getOrNull() }
            fun renamed(n: XNode, depth: Int): XNode {
                val out = XNode(when (n.name) {
                    "emphasis" -> "em"; "strikethrough" -> "s"; "empty-line" -> "br"; "title" -> "h${depth.coerceIn(1, 6)}"; "subtitle" -> "h${minOf(6, depth + 1)}"; "cite", "epigraph" -> "blockquote"; "v" -> "p"; else -> n.name
                })
                out.attributes = n.attributes
                out.value = n.value
                // Paragraphs inside a title would lose the heading.
                out.children += if (n.name == "title") listOf(XNode.text(n.elements.joinToString(" ") { it.text }.trim())) else n.children.map { renamed(it, depth + if (n.name == "section") 1 else 0) }
                return out
            }
            val body = XNode("body").apply { children += root.all("body").map { renamed(it, 0) } }
            return html(body) { pictures[it] }.apply { title = root.find("book-title")?.text?.trim().orEmpty() }
        }

        private fun notebook(file: File): RichDoc {
            val cells = runCatching { (Json.parseToJsonElement(decodeText(file.readBytes())) as JsonObject)["cells"] as JsonArray }.getOrElse { throw AppError("This notebook is damaged.") }
            fun join(v: JsonElement?): String = when (v) { is JsonArray -> v.joinToString("") { join(it) }; is JsonPrimitive -> v.contentOrNull ?: ""; else -> "" }
            val doc = RichDoc()
            for (cell in cells) {
                if (cell !is JsonObject) continue
                val source = join(cell["source"])
                if (join(cell["cell_type"]) == "markdown") { doc.blocks += markdown(source).blocks; continue }
                if (source.isNotEmpty()) doc.blocks += Block.Code(source)
                for (output in (cell["outputs"] as? JsonArray).orEmpty()) {
                    if (output !is JsonObject) continue
                    val data = output["data"] as? JsonObject
                    val image = listOf("image/png", "image/jpeg").firstNotNullOfOrNull { kind -> join(data?.get(kind)).takeIf { it.isNotEmpty() } }
                    val picture = image?.let { runCatching { Base64.getMimeDecoder().decode(it) }.getOrNull() }?.let(::picture)
                    if (picture != null) { doc.blocks += picture; continue }
                    val text = join(output["text"]) + join(data?.get("text/plain"))
                    if (text.isNotEmpty()) doc.blocks += Block.Code(text.trimEnd('\n'))
                }
            }
            return doc
        }

        // MARK: Markdown

        private val headingLine = Regex("^#{1,6}(\\s+|$)")
        private val ruleLine = Regex("^([-*_])(\\s*\\1){2,}$")
        private val itemLine = Regex("^([-*+]|\\d{1,9}[.)])\\s+")
        private val tableLine = Regex("^\\s*\\|?\\s*:?-+:?\\s*(\\|\\s*:?-+:?\\s*)*\\|?\\s*$")
        private val pictureLine = Regex("^!\\[[^\\]]*\\]\\(\\s*<?([^)\\s>]+)>?[^)]*\\)$")

        fun markdown(text: String, image: (String) -> ByteArray? = { if (it.startsWith("data:")) embedded(it) else null }): RichDoc {
            val doc = RichDoc()
            val pending = StringBuilder()
            val lines = text.replace("\r\n", "\n").split('\n')
            fun flush() { if (pending.isNotEmpty()) doc.blocks += Block.Paragraph(inlineMarkdown(pending.trimEnd().toString())); pending.setLength(0) }
            fun cells(line: String): List<String> = line.trim().removePrefix("|").removeSuffix("|").split(Regex("(?<!\\\\)\\|")).map { cell -> inlineMarkdown(cell.trim().replace("\\|", "|")).joinToString("") { it.text }.replace(Regex("<br\\s*/?>"), "\n") }
            var i = 0
            // Things about the book itself, between two lines of "---" at the very start.
            if (lines[0].trim() == "---") { val end = (1 until lines.size).firstOrNull { lines[it].trim() == "---" }; if (end != null && (1 until end).all { lines[it].isBlank() || ':' in lines[it] || lines[it].startsWith(" ") || lines[it].startsWith("-") }) i = end + 1 }
            while (i < lines.size) {
                val line = lines[i++]
                val trimmed = line.trim()
                val item = itemLine.find(trimmed)
                when {
                    trimmed.startsWith("```") || trimmed.startsWith("~~~") -> {
                        flush()
                        val code = ArrayList<String>()
                        while (i < lines.size && !lines[i].trim().startsWith(trimmed.take(3))) code += lines[i++]
                        i++
                        doc.blocks += Block.Code(code.joinToString("\n"))
                    }
                    trimmed.isEmpty() -> flush()
                    headingLine.containsMatchIn(trimmed) -> { flush(); doc.blocks += Block.Heading(trimmed.takeWhile { it == '#' }.length, inlineMarkdown(trimmed.trimStart('#').trim().trimEnd('#').trimEnd())) }
                    pending.isNotEmpty() && Regex("^(=+|-+)$").matches(trimmed) -> { val title = pending.trimEnd().toString(); pending.setLength(0); doc.blocks += Block.Heading(if (trimmed[0] == '=') 1 else 2, inlineMarkdown(title)) }
                    ruleLine.matches(trimmed) -> { flush(); doc.blocks += Block.Rule }
                    item != null -> {
                        flush()
                        val indent = line.takeWhile { it == ' ' || it == '\t' }.sumOf { if (it == '\t') 4L else 1L }.toInt()
                        doc.blocks += Block.Item(trimmed[0].isDigit(), minOf(8, indent / 2), inlineMarkdown(trimmed.substring(item.range.last + 1).replace(Regex("^\\[ \\] "), "☐ ").replace(Regex("^\\[[xX]\\] "), "☑ ")))
                    }
                    trimmed.startsWith(">") -> { flush(); doc.blocks += Block.Quote(inlineMarkdown(trimmed.dropWhile { it == '>' || it == ' ' })) }
                    '|' in trimmed && i < lines.size && tableLine.matches(lines[i]) && '-' in lines[i] -> {
                        flush()
                        val rows = arrayListOf(cells(line))
                        i++
                        while (i < lines.size && '|' in lines[i]) rows += cells(lines[i++])
                        doc.blocks += Block.Table(rows)
                    }
                    pending.isEmpty() && pictureLine.matches(trimmed) -> pictureLine.find(trimmed)?.groupValues?.get(1)?.let(image)?.let(::picture).let { if (it != null) doc.blocks += it else pending.append(trimmed).append(' ') }
                    // Two spaces at the end of a line are a break.
                    else -> pending.append(trimmed.removeSuffix("\\")).append(if (line.endsWith("  ") || line.endsWith("\\")) "\n" else " ")
                }
            }
            flush()
            return doc
        }

        fun inlineMarkdown(text: String): List<Run> = InlineMarkdown(text).run()
    }
}

/** Bold, italic, links and so on within a paragraph, by the rules of CommonMark. */
private class InlineMarkdown(val s: String) {
    /** A piece of text, or stars and lines that may turn out to be one. */
    private class Piece(var run: RichDoc.Run, val mark: Char = ' ', var count: Int = 0, val opens: Boolean = false, val closes: Boolean = false)
    private val pieces = ArrayList<Piece>()
    private val text = StringBuilder()
    private fun flush() { if (text.isNotEmpty()) pieces += Piece(RichDoc.Run(text.toString())); text.setLength(0) }

    fun run(): List<RichDoc.Run> {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '\\' && i + 1 < s.length && s[i + 1] in "\\`*_{}[]()#+-.!~|<>\"'&" -> { text.append(s[i + 1]); i += 2 }
                c == '`' -> {
                    var n = i; while (n < s.length && s[n] == '`') n++
                    val fence = s.substring(i, n)
                    var end = s.indexOf(fence, n)
                    while (end >= 0 && end + fence.length < s.length && s[end + fence.length] == '`') { var e = end; while (e < s.length && s[e] == '`') e++; end = s.indexOf(fence, e) }
                    if (end < 0) { text.append(fence); i = n } else {
                        flush()
                        val code = s.substring(n, end).replace('\n', ' ')
                        pieces += Piece(RichDoc.Run(if (code.length > 2 && code.startsWith(" ") && code.endsWith(" ") && code.isNotBlank()) code.substring(1, code.length - 1) else code, code = true))
                        i = end + fence.length
                    }
                }
                c == '*' || c == '_' || c == '~' -> {
                    var n = i; while (n < s.length && s[n] == c) n++
                    val before = s.getOrNull(i - 1) ?: ' '
                    val after = s.getOrNull(n) ?: ' '
                    fun mark(x: Char) = !x.isLetterOrDigit() && !x.isWhitespace()
                    val left = !after.isWhitespace() && (!mark(after) || before.isWhitespace() || mark(before))
                    val right = !before.isWhitespace() && (!mark(before) || after.isWhitespace() || mark(after))
                    if (c == '~' && n - i != 2) text.append(s, i, n) else {
                        flush()
                        // Words_with_lines aren't meant to be italic.
                        pieces += Piece(RichDoc.Run(s.substring(i, n)), c, n - i, left && (c != '_' || !right || mark(before)), right && (c != '_' || !left || mark(after)))
                    }
                    i = n
                }
                c == '[' || c == '!' && s.getOrNull(i + 1) == '[' -> {
                    val start = if (c == '!') i + 2 else i + 1
                    val close = closing(start, '[', ']')
                    val end = if (close > 0 && s.getOrNull(close + 1) == '(') closing(close + 2, '(', ')') else -1
                    if (end < 0) { text.append(c); i++ } else {
                        flush()
                        val address = s.substring(close + 2, end).trim().let { if (it.startsWith("<")) it.drop(1).substringBefore('>') else it.substringBefore(' ') }
                        for (run in InlineMarkdown(s.substring(start, close)).run()) pieces += Piece(if (c == '!' || address.isEmpty()) run else run.copy(link = address))
                        i = end + 1
                    }
                }
                c == '<' -> {
                    val end = s.indexOf('>', i)
                    val inside = if (end < 0) "" else s.substring(i + 1, end)
                    if (Regex("[A-Za-z][A-Za-z0-9+.-]{1,31}:[^\\s<>]*").matches(inside)) { flush(); pieces += Piece(RichDoc.Run(inside, link = inside)); i = end + 1 }
                    else if (Regex("[^\\s@<>]+@[^\\s@<>]+\\.[^\\s@<>]+").matches(inside)) { flush(); pieces += Piece(RichDoc.Run(inside, link = "mailto:$inside")); i = end + 1 }
                    else { text.append(c); i++ }
                }
                c == '&' -> { val end = s.indexOf(';', i); val word = if (end in i + 2..i + 32) s.substring(i, end + 1) else ""; val said = if (word.isEmpty()) "" else decodeEntities(word); if (said.isEmpty() || said == word) { text.append(c); i++ } else { text.append(said); i = end + 1 } }
                else -> { text.append(c); i++ }
            }
        }
        flush()
        match()
        val out = ArrayList<RichDoc.Run>()
        for (piece in pieces) {
            val run = if (piece.mark != ' ') piece.run.copy(text = piece.mark.toString().repeat(piece.count)) else piece.run
            if (run.text.isEmpty()) continue
            if (out.isNotEmpty() && out.last().copy(text = "") == run.copy(text = "")) out[out.size - 1] = out.last().let { it.copy(text = it.text + run.text) } else out += run
        }
        return out
    }

    private fun closing(from: Int, open: Char, close: Char): Int {
        var depth = 1
        var i = from
        while (i < s.length) { if (s[i] == '\\') i++ else if (s[i] == open) depth++ else if (s[i] == close && --depth == 0) return i; i++ }
        return -1
    }

    /** Every mark that can end something looks back for the one that began it. */
    private fun match() {
        var i = 0
        while (i < pieces.size) {
            val end = pieces[i]
            if (!end.closes || end.count == 0) { i++; continue }
            var j = i - 1
            while (j >= 0 && !(pieces[j].mark == end.mark && pieces[j].opens && pieces[j].count > 0 && !((pieces[j].closes || end.opens) && (pieces[j].count + end.count) % 3 == 0 && end.mark != '~'))) j--
            if (j < 0) { i++; continue }
            val start = pieces[j]
            val count = if (start.count >= 2 && end.count >= 2) 2 else 1
            for (k in j + 1 until i) pieces[k].let { p -> p.run = if (end.mark == '~') p.run.copy(strike = true) else if (count == 2) p.run.copy(bold = true) else p.run.copy(italic = true) }
            // What lies between them can't reach over them any more.
            for (k in j + 1 until i) if (pieces[k].mark != ' ' && pieces[k].count > 0) { pieces[k] = Piece(pieces[k].run.copy(text = pieces[k].mark.toString().repeat(pieces[k].count))) }
            start.count -= count
            end.count -= count
            if (end.count == 0) i++
        }
    }
}

/** Puts a document together letter by letter, for formats that are long streams of them (rtf, doc). */
internal class DocMaker {
    private val doc = RichDoc()
    private val runs = ArrayList<RichDoc.Run>()
    private val pictures = ArrayList<RichDoc.Block>()
    private val text = StringBuilder()
    private var style: RichDoc.Run? = null
    private val rows = ArrayList<List<String>>()
    private var cells = ArrayList<String>()
    private val cell = StringBuilder()
    /** How many letters there are of each size, and which paragraph has which size. */
    private val sizes = HashMap<Int, Int>()
    private val paragraphs = ArrayList<Pair<Int, Int>>()
    private var size = 0

    fun say(letter: Char, look: RichDoc.Run, size: Int) {
        if (style != look) { flush(); style = look }
        text.append(letter)
        this.size = maxOf(this.size, size)
        sizes.merge(size, 1, Int::plus)
    }
    fun picture(picture: RichDoc.Block.Picture) { pictures += picture }
    private fun flush() { style?.let { if (text.isNotEmpty()) runs += it.copy(text = text.toString()) }; text.setLength(0); style = null }
    private fun clear() { runs.clear(); pictures.clear(); size = 0 }

    /** The end of a paragraph, or of a line in a cell. */
    fun line(inTable: Boolean, make: ((List<RichDoc.Run>) -> RichDoc.Block)?) {
        flush()
        if (inTable) { cell.append(runs.joinToString("") { it.text }).append('\n'); clear(); return }
        endTable()
        if (make != null && runs.isNotEmpty()) doc.blocks += make(runs.toList())
        else if (runs.isNotEmpty() || pictures.isEmpty()) { if (size > 0) paragraphs += doc.blocks.size to size; doc.blocks += RichDoc.Block.Paragraph(runs.toList()) }
        doc.blocks += pictures
        clear()
    }
    fun cell() { flush(); cells += (cell.toString() + runs.joinToString("") { it.text }).trimEnd('\n'); cell.setLength(0); clear() }
    fun row() { if (cells.isNotEmpty()) rows += cells; cells = ArrayList(); cell.setLength(0); clear() }
    private fun endTable() { if (cells.isNotEmpty()) row(); if (rows.isNotEmpty()) doc.blocks += RichDoc.Block.Table(rows.toList()); rows.clear() }
    fun rule() { endTable(); doc.blocks += RichDoc.Block.Rule }

    fun finish(): RichDoc {
        flush()
        if (runs.isNotEmpty() || pictures.isNotEmpty()) line(false, null) else endTable()
        // Many people never found the styles and made their headings big by hand.
        val usual = sizes.filterKeys { it > 0 }.maxByOrNull { it.value }?.key ?: return doc
        for ((i, size) in paragraphs) {
            val runs = doc.blocks[i].words
            if (size >= usual * 1.25 && runs.isNotEmpty() && runs.sumOf { it.text.length } < 200) doc.blocks[i] = RichDoc.Block.Heading(if (size >= usual * 1.7) 1 else 2, runs)
        }
        while (doc.blocks.lastOrNull().let { it is RichDoc.Block.Paragraph && it.runs.isEmpty() }) doc.blocks.removeAt(doc.blocks.size - 1)
        return doc
    }
}

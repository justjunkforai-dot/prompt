package com.transformer.anyformat.core

import com.transformer.anyformat.core.RichDoc.Block
import com.transformer.anyformat.core.RichDoc.Run
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.Locale
import java.util.UUID

/** The other half of [RichDoc]: every kind of document it can become, except PDF, see [Paper]. */
object Writers {
    val targets = listOf("docx", "rtf", "txt", "html", "md", "epub", "odt", "fb2", "tex", "xml", "json")
    /** These can hold pictures. */
    val withPictures = setOf("docx", "rtf", "html", "epub", "odt", "fb2")
    private const val HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"

    fun write(doc: RichDoc, target: File, ext: String) {
        when (ext) {
            "html" -> target.writeText(html(doc))
            "md" -> target.writeText(markdown(doc))
            "txt" -> target.writeText(text(doc))
            "rtf" -> target.bufferedWriter(Charsets.US_ASCII).use { rtf(doc, it) }
            "tex" -> target.writeText(latex(doc))
            "docx" -> docx(doc, target)
            "odt" -> odt(doc, target)
            "epub" -> epub(doc, target)
            "fb2" -> target.writeText(fb2(doc))
            "xml" -> target.writeText(xml(doc))
            "json" -> target.writeText(Structured.pretty(linkedMapOf("title" to doc.title, "blocks" to data(doc))))
            else -> throw AppError("Documents can't become .$ext.")
        }
    }

    private val List<Run>.said get() = joinToString("") { it.text }
    private val List<List<String>>.width get() = maxOfOrNull { it.size } ?: 0
    private fun base64(data: ByteArray) = Base64.getEncoder().encodeToString(data)

    /** The numbers in front of ordered items: they count on until something else comes. */
    fun numbers(blocks: List<Block>): Map<Block, Int> {
        val out = java.util.IdentityHashMap<Block, Int>()
        val counts = IntArray(16)
        for (block in blocks) if (block !is Block.Item) counts.fill(0) else { val level = block.level.coerceIn(0, 15); counts.fill(0, level + 1); if (block.ordered) out[block] = ++counts[level] else counts[level] = 0 }
        return out
    }

    // MARK: Text

    fun text(doc: RichDoc): String {
        val numbers = numbers(doc.blocks)
        return doc.blocks.filter { it !is Block.Picture }.joinToString("\n", postfix = "\n") { block ->
            when (block) {
                is Block.Item -> "  ".repeat(block.level) + (if (block.ordered) "${numbers[block]}. " else "• ") + block.runs.said
                is Block.Code -> block.text
                is Block.Table -> block.rows.joinToString("\n") { row -> row.joinToString("\t") { it.replace('\n', ' ') } }
                is Block.Rule -> "—————"
                else -> block.words.said
            }
        }
    }

    private val special = Regex("""([\\`*_\[\]])""")
    fun markdown(doc: RichDoc): String {
        fun inline(runs: List<Run>) = runs.joinToString("") { r ->
            val core = r.text.trim(' ')
            if (core.isEmpty()) return@joinToString r.text
            var s = if (r.code) "`$core`" else special.replace(core, "\\\\$1")
            if (r.bold) s = "**$s**"
            if (r.italic) s = "*$s*"
            if (r.strike) s = "~~$s~~"
            if (r.link != null) s = "[$s](${r.link})"
            r.text.takeWhile { it == ' ' } + s + r.text.takeLastWhile { it == ' ' }
        }.replace("\n", "  \n")
        val numbers = numbers(doc.blocks)
        val out = StringBuilder()
        var inList = false
        for (block in doc.blocks) {
            val s = when (block) {
                is Block.Heading -> "#".repeat(block.level) + " " + inline(block.runs).replace("  \n", " ")
                // A line that begins like a heading or a list would become one.
                is Block.Paragraph -> inline(block.runs).replace(Regex("^(#{1,6} |[-+>] |\\d+[.)] )")) { "\\" + it.value }.replace(Regex("^\\\\(\\d+)([.)])"), "$1\\\\$2")
                is Block.Item -> "   ".repeat(block.level) + (if (block.ordered) "${numbers[block]}. " else "- ") + inline(block.runs)
                is Block.Quote -> "> " + inline(block.runs).replace("\n", "\n> ")
                is Block.Code -> "```\n${block.text}\n```"
                is Block.Table -> {
                    val width = block.rows.width
                    val lines = block.rows.map { row -> "| " + (0 until width).joinToString(" | ") { row.getOrElse(it) { "" }.replace("|", "\\|").replace("\n", "<br>") } + " |" }
                    (listOf(lines.firstOrNull() ?: "", "|" + " --- |".repeat(width)) + lines.drop(1)).joinToString("\n")
                }
                is Block.Picture -> ""
                is Block.Rule -> "---"
            }
            if (s.isEmpty()) continue
            out.append(if (out.isEmpty()) "" else if (block is Block.Item && inList) "\n" else "\n\n").append(s)
            inList = block is Block.Item
        }
        return out.append("\n").toString()
    }

    // MARK: HTML

    private const val CSS = """body{font:16px/1.55 system-ui,-apple-system,Roboto,Helvetica,Arial,sans-serif;margin:0 auto;padding:16px;max-width:46em;color:#1b1b1f;background:#fff;overflow-wrap:break-word}
h1,h2,h3{line-height:1.25}img{max-width:100%;height:auto}pre{white-space:pre-wrap;font:12px/1.5 Menlo,monospace;background:#f4f4f7;padding:10px;border-radius:6px}
table{border-collapse:collapse;font-size:13px}td,th{border:1px solid #c9c9d2;padding:4px 8px;text-align:left;vertical-align:top}
p{margin:.5em 0;white-space:pre-wrap}blockquote{border-left:3px solid #c9c9d2;margin-left:0;padding-left:12px;color:#55555f}"""

    /** [image] turns a picture into an address; the usual one has the whole picture in it. */
    fun htmlBody(doc: RichDoc, image: (Block.Picture) -> String = { "data:image/${if (it.isPNG) "png" else "jpeg"};base64,${base64(it.data)}" }): String {
        val safe = Regex("^(https?|mailto|tel):", RegexOption.IGNORE_CASE)
        fun inline(runs: List<Run>) = runs.joinToString("") { r ->
            var s = escapeXML(r.text).replace("\n", "<br/>")
            if (r.code) s = "<code>$s</code>"
            if (r.bold) s = "<strong>$s</strong>"
            if (r.italic) s = "<em>$s</em>"
            if (r.underline) s = "<u>$s</u>"
            if (r.strike) s = "<s>$s</s>"
            if (r.link != null && safe.containsMatchIn(r.link)) s = "<a href=\"${escapeXML(r.link)}\">$s</a>"
            s
        }
        val out = StringBuilder()
        val open = ArrayList<String>()
        fun closeLists(depth: Int) { while (open.size > depth) out.append("</li></${open.removeAt(open.size - 1)}>\n") }
        for (block in doc.blocks) {
            if (block is Block.Item) {
                val tag = if (block.ordered) "ol" else "ul"
                closeLists(block.level + 1)
                if (open.size == block.level + 1 && open.last() != tag) closeLists(block.level)
                if (open.size == block.level + 1) out.append("</li>")
                while (open.size < block.level + 1) { out.append("<$tag>").append(if (open.size < block.level) "<li>" else ""); open += tag }
                out.append("<li>${inline(block.runs)}")
                continue
            }
            closeLists(0)
            when (block) {
                is Block.Heading -> out.append("<h${block.level}>${inline(block.runs)}</h${block.level}>\n")
                is Block.Paragraph -> out.append(if (block.runs.all { it.text.isEmpty() }) "<p>&#160;</p>\n" else "<p>${inline(block.runs)}</p>\n")
                is Block.Quote -> out.append("<blockquote>${inline(block.runs)}</blockquote>\n")
                is Block.Code -> out.append("<pre>${escapeXML(block.text)}</pre>\n")
                is Block.Table -> { out.append("<table>"); for (row in block.rows) row.joinTo(out, "", "<tr>", "</tr>\n") { "<td>${escapeXML(it).replace("\n", "<br/>")}</td>" }; out.append("</table>\n") }
                is Block.Picture -> out.append("<p><img src=\"${image(block)}\" alt=\"\"/></p>\n")
                else -> out.append("<hr/>\n")
            }
        }
        closeLists(0)
        return out.toString()
    }
    fun html(doc: RichDoc): String = "<!DOCTYPE html>\n<html><head><meta charset=\"utf-8\"/><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"/><title>${escapeXML(doc.title)}</title><style>$CSS</style></head><body>\n${htmlBody(doc)}</body></html>\n"

    // MARK: RTF, LaTeX

    private fun rtf(doc: RichDoc, out: java.io.Writer) {
        fun escape(s: String) = buildString {
            for (c in s) when (c) {
                '\\', '{', '}' -> append('\\').append(c)
                '\n' -> append("\\line ")
                '\t' -> append("\\tab ")
                in ' '..'~' -> append(c)
                else -> append("\\u").append(c.code.toShort().toInt()).append('?')
            }
        }
        fun inline(runs: List<Run>) = runs.joinToString("") { r ->
            val on = (if (r.bold) "\\b" else "") + (if (r.italic) "\\i" else "") + (if (r.underline) "\\ul" else "") + (if (r.strike) "\\strike" else "") + (if (r.code) "\\f1" else "")
            val body = "{${if (on.isEmpty()) "" else "$on "}${escape(r.text)}}"
            if (r.link != null) "{\\field{\\*\\fldinst{HYPERLINK \"${escape(r.link)}\"}}{\\fldrslt$body}}" else body
        }
        val numbers = numbers(doc.blocks)
        // Every numbered list needs one of its own, or it would go on counting where the last one stopped. 1 has bullets.
        val lists = java.util.IdentityHashMap<Block, Int>()
        val current = IntArray(16)
        var last = 1
        for (block in doc.blocks) if (block is Block.Item) { val level = block.level.coerceIn(0, 15); if (block.ordered && numbers[block] == 1) current[level] = ++last; lists[block] = if (block.ordered) current[level] else 1 }
        fun list(id: Int, kind: Int, mark: (Int) -> String) = "{\\list\\listtemplateid$id" + (0..8).joinToString("") { "{\\listlevel\\levelnfc$kind\\leveljc0\\levelstartat1\\levelfollow0${mark(it)}\\fi-240\\li${(it + 1) * 360}}" } + "\\listid$id}"
        val tables = if (lists.isEmpty()) "" else "{\\*\\listtable" + list(1, 23) { "{\\leveltext\\'01\\u8226 ?;}{\\levelnumbers;}" } + list(2, 0) { "{\\leveltext\\'02\\'0$it.;}{\\levelnumbers\\'01;}" } + "}{\\*\\listoverridetable" +
            (1..last).joinToString("") { "{\\listoverride\\listid${minOf(it, 2)}" + (if (it == 1) "\\listoverridecount0" else "\\listoverridecount9" + "{\\lfolevel\\listoverridestartat\\levelstartat1}".repeat(9)) + "\\ls$it}" } + "}"
        out.write("{\\rtf1\\ansi\\ansicpg1252\\deff0{\\fonttbl{\\f0\\fswiss\\fcharset0 Helvetica;}{\\f1\\fmodern\\fcharset0 Courier New;}}{\\stylesheet{\\s0 Normal;}${(1..6).joinToString("") { "{\\s$it heading $it;}" }}}$tables\\f0\\fs24\n")
        for (block in doc.blocks) when (block) {
            is Block.Heading -> out.write("{\\pard\\s${block.level}\\sb240\\sa120\\b\\fs${intArrayOf(44, 36, 32, 30, 30, 30)[block.level - 1]} ${inline(block.runs)}\\par}\n")
            is Block.Paragraph -> out.write("{\\pard\\sa120 ${inline(block.runs)}\\par}\n")
            is Block.Quote -> out.write("{\\pard\\li480\\sa120 ${inline(block.runs)}\\par}\n")
            is Block.Item -> out.write("{\\pard\\li${(block.level + 1) * 360}\\fi-240\\ls${lists[block]}\\ilvl${minOf(8, block.level)} {\\listtext ${if (block.ordered) "${numbers[block]}." else "\\u8226?"}\\tab}${inline(block.runs)}\\par}\n")
            is Block.Code -> out.write("{\\pard\\sa120\\f1\\fs20 ${escape(block.text)}\\par}\n")
            is Block.Table -> {
                val columns = maxOf(1, block.rows.width)
                val borders = listOf("t", "l", "b", "r").joinToString("") { "\\clbrdr$it\\brdrs\\brdrw5" }
                for (row in block.rows) out.write("\\trowd\\trgaph80" + (1..columns).joinToString("") { "$borders\\cellx${it * 9000 / columns}" } + "\n" + (0 until columns).joinToString("") { "\\pard\\intbl ${escape(row.getOrElse(it) { "" })}\\cell" } + "\\row\n")
                out.write("\\pard\n")
            }
            is Block.Picture -> {
                val width = minOf(9000, block.width * 15)
                out.write("{\\pard{\\pict\\${if (block.isPNG) "png" else "jpeg"}blip\\picw${block.width}\\pich${block.height}\\picwgoal$width\\pichgoal${(width.toLong() * block.height / block.width)}\n")
                val digits = "0123456789abcdef"
                for ((i, b) in block.data.withIndex()) { out.write(digits[b.toInt() shr 4 and 15].code); out.write(digits[b.toInt() and 15].code); if (i % 64 == 63) out.write("\n") }
                out.write("}\\par}\n")
            }
            is Block.Rule -> out.write("{\\pard\\brdrb\\brdrs\\brdrw10\\par}\n")
        }
        out.write("}")
    }

    private fun latex(doc: RichDoc): String {
        val special = mapOf('\\' to "\\textbackslash{}", '{' to "\\{", '}' to "\\}", '$' to "\\$", '&' to "\\&", '#' to "\\#", '%' to "\\%", '_' to "\\_", '^' to "\\^{}", '~' to "\\~{}")
        fun escape(s: String) = buildString { for (c in s) special[c]?.let(::append) ?: append(c) }
        fun inline(runs: List<Run>) = runs.joinToString("") { r ->
            var s = escape(r.text).replace("\n", "\\\\\n")
            if (r.code) s = "\\texttt{$s}"
            if (r.bold) s = "\\textbf{$s}"
            if (r.italic) s = "\\emph{$s}"
            if (r.underline) s = "\\underline{$s}"
            if (r.link != null) s = "\\href{${r.link.replace("%", "\\%").replace("#", "\\#")}}{$s}"
            s
        }
        val out = StringBuilder("\\documentclass{article}\n\\usepackage{fontspec}\n\\usepackage{hyperref}\n\\begin{document}\n\n")
        for (block in doc.blocks) when (block) {
            is Block.Heading -> out.append("\\${listOf("section", "subsection", "subsubsection")[minOf(2, block.level - 1)]}*{${inline(block.runs)}}\n\n")
            is Block.Paragraph -> out.append(inline(block.runs)).append("\n\n")
            is Block.Quote -> out.append("\\begin{quote}\n${inline(block.runs)}\n\\end{quote}\n\n")
            is Block.Item -> { val e = if (block.ordered) "enumerate" else "itemize"; out.append("\\begin{$e}\n\\item ${inline(block.runs)}\n\\end{$e}\n") }
            is Block.Code -> out.append("\\begin{verbatim}\n${block.text}\n\\end{verbatim}\n\n")
            is Block.Table -> { val width = maxOf(1, block.rows.width); out.append("\\begin{tabular}{${"l".repeat(width)}}\n").append(block.rows.joinToString(" \\\\\n") { row -> row.joinToString(" & ") { escape(it).replace('\n', ' ') } }).append("\n\\end{tabular}\n\n") }
            is Block.Picture -> {}
            is Block.Rule -> out.append("\\hrule\n\n")
        }
        return out.toString().replace("\\end{itemize}\n\\begin{itemize}\n", "").replace("\\end{enumerate}\n\\begin{enumerate}\n", "") + "\\end{document}\n"
    }

    // MARK: Zipped formats

    private fun docx(doc: RichDoc, target: File) {
        val rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        val pkg = "http://schemas.openxmlformats.org/package/2006"
        val rels = StringBuilder("<Relationship Id=\"rIdS\" Type=\"$rel/styles\" Target=\"styles.xml\"/><Relationship Id=\"rIdN\" Type=\"$rel/numbering\" Target=\"numbering.xml\"/>")
        var links = 0
        fun inline(runs: List<Run>) = runs.joinToString("") { r ->
            val look = (if (r.link != null) "<w:rStyle w:val=\"Hyperlink\"/>" else "") + (if (r.code) "<w:rFonts w:ascii=\"Courier New\" w:hAnsi=\"Courier New\"/>" else "") + (if (r.bold) "<w:b/>" else "") + (if (r.italic) "<w:i/>" else "") +
                (if (r.strike) "<w:strike/>" else "") + if (r.underline) "<w:u w:val=\"single\"/>" else ""
            val pieces = r.text.split('\n').joinToString("<w:br/>") { line -> line.split('\t').joinToString("<w:tab/>") { "<w:t xml:space=\"preserve\">${escapeXML(it)}</w:t>" } }
            val run = "<w:r>${if (look.isEmpty()) "" else "<w:rPr>$look</w:rPr>"}$pieces</w:r>"
            if (r.link == null) run else {
                links++
                rels.append("<Relationship Id=\"rIdL$links\" Type=\"$rel/hyperlink\" Target=\"${escapeXML(r.link)}\" TargetMode=\"External\"/>")
                "<w:hyperlink r:id=\"rIdL$links\">$run</w:hyperlink>"
            }
        }
        fun paragraph(look: String, content: String) = "<w:p>${if (look.isEmpty()) "" else "<w:pPr>$look</w:pPr>"}$content</w:p>"
        val body = StringBuilder()
        // Every numbered list starts again at 1, so each gets a number of its own.
        var list = 2
        var inList = false
        var count = 0
        Archive.zip(target) {
            for (block in doc.blocks) {
                if (block !is Block.Item && inList) list++
                inList = block is Block.Item && (block.ordered || inList)
                when (block) {
                    is Block.Heading -> body.append(paragraph("<w:pStyle w:val=\"Heading${block.level}\"/>", inline(block.runs)))
                    is Block.Paragraph -> body.append(paragraph("", inline(block.runs)))
                    is Block.Quote -> body.append(paragraph("<w:ind w:left=\"567\"/>", inline(block.runs.map { it.copy(italic = true) })))
                    is Block.Item -> body.append(paragraph("<w:numPr><w:ilvl w:val=\"${minOf(8, block.level)}\"/><w:numId w:val=\"${if (block.ordered) list else 1}\"/></w:numPr>", inline(block.runs)))
                    is Block.Code -> body.append(paragraph("", inline(listOf(Run(block.text, code = true)))))
                    is Block.Table -> {
                        val columns = maxOf(1, block.rows.width)
                        body.append("<w:tbl><w:tblPr><w:tblW w:w=\"5000\" w:type=\"pct\"/><w:tblBorders>").append(listOf("top", "left", "bottom", "right", "insideH", "insideV").joinToString("") { "<w:$it w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"BBBBBB\"/>" })
                        body.append("</w:tblBorders></w:tblPr><w:tblGrid>").append("<w:gridCol w:w=\"${9000 / columns}\"/>".repeat(columns)).append("</w:tblGrid>")
                        for (row in block.rows) (0 until columns).joinTo(body, "", "<w:tr>", "</w:tr>") { "<w:tc><w:tcPr><w:tcW w:w=\"${9000 / columns}\" w:type=\"dxa\"/></w:tcPr>${paragraph("", inline(RichDoc.plain(row.getOrElse(it) { "" })))}</w:tc>" }
                        body.append("</w:tbl>").append(paragraph("", ""))
                    }
                    is Block.Picture -> {
                        count++
                        add("word/media/image$count.${block.extension}", block.data, stored = true)
                        rels.append("<Relationship Id=\"rIdP$count\" Type=\"$rel/image\" Target=\"media/image$count.${block.extension}\"/>")
                        val scale = minOf(1.0, 600.0 / block.width, 850.0 / block.height)
                        val size = "cx=\"${(block.width * scale * 9525).toInt()}\" cy=\"${(block.height * scale * 9525).toInt()}\""
                        body.append(paragraph("", "<w:r><w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\"><wp:extent $size/><wp:docPr id=\"$count\" name=\"Picture $count\"/><a:graphic xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\"><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">" +
                            "<pic:pic xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><pic:nvPicPr><pic:cNvPr id=\"$count\" name=\"Picture $count\"/><pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip r:embed=\"rIdP$count\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>" +
                            "<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext $size/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r>"))
                    }
                    is Block.Rule -> body.append(paragraph("<w:pBdr><w:bottom w:val=\"single\" w:sz=\"6\" w:space=\"1\" w:color=\"BBBBBB\"/></w:pBdr>", ""))
                }
            }
            val w = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
            val ct = "application/vnd.openxmlformats-officedocument.wordprocessingml"
            add("[Content_Types].xml", "$HEAD<Types xmlns=\"$pkg/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Default Extension=\"png\" ContentType=\"image/png\"/><Default Extension=\"jpg\" ContentType=\"image/jpeg\"/>" +
                "<Override PartName=\"/word/document.xml\" ContentType=\"$ct.document.main+xml\"/><Override PartName=\"/word/styles.xml\" ContentType=\"$ct.styles+xml\"/><Override PartName=\"/word/numbering.xml\" ContentType=\"$ct.numbering+xml\"/><Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/></Types>")
            add("_rels/.rels", "$HEAD<Relationships xmlns=\"$pkg/relationships\"><Relationship Id=\"rId1\" Type=\"$rel/officeDocument\" Target=\"word/document.xml\"/><Relationship Id=\"rId2\" Type=\"$pkg/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/></Relationships>")
            add("docProps/core.xml", "$HEAD<cp:coreProperties xmlns:cp=\"$pkg/metadata/core-properties\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:title>${escapeXML(doc.title)}</dc:title></cp:coreProperties>")
            add("word/document.xml", "$HEAD<w:document $w xmlns:r=\"$rel\" xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\"><w:body>$body<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1200\" w:right=\"1200\" w:bottom=\"1200\" w:left=\"1200\" w:header=\"600\" w:footer=\"600\" w:gutter=\"0\"/></w:sectPr></w:body></w:document>")
            add("word/styles.xml", "$HEAD<w:styles $w><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Calibri\" w:hAnsi=\"Calibri\" w:cs=\"Calibri\"/><w:sz w:val=\"22\"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after=\"120\"/></w:pPr></w:pPrDefault></w:docDefaults><w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/></w:style>" +
                (1..6).joinToString("") { "<w:style w:type=\"paragraph\" w:styleId=\"Heading$it\"><w:name w:val=\"heading $it\"/><w:basedOn w:val=\"Normal\"/><w:next w:val=\"Normal\"/><w:pPr><w:keepNext/><w:spacing w:before=\"240\" w:after=\"80\"/><w:outlineLvl w:val=\"${it - 1}\"/></w:pPr><w:rPr><w:b/><w:sz w:val=\"${intArrayOf(36, 30, 26, 24, 22, 22)[it - 1]}\"/></w:rPr></w:style>" } +
                "<w:style w:type=\"character\" w:styleId=\"Hyperlink\"><w:name w:val=\"Hyperlink\"/><w:rPr><w:color w:val=\"0563C1\"/><w:u w:val=\"single\"/></w:rPr></w:style></w:styles>")
            add("word/numbering.xml", "$HEAD<w:numbering $w>" + listOf(false, true).withIndex().joinToString("") { (i, ordered) ->
                "<w:abstractNum w:abstractNumId=\"$i\">" + (0 until 9).joinToString("") { "<w:lvl w:ilvl=\"$it\"><w:start w:val=\"1\"/><w:numFmt w:val=\"${if (ordered) "decimal" else "bullet"}\"/><w:lvlText w:val=\"${if (ordered) "%${it + 1}." else "•"}\"/><w:lvlJc w:val=\"left\"/><w:pPr><w:ind w:left=\"${(it + 1) * 500}\" w:hanging=\"360\"/></w:pPr></w:lvl>" } + "</w:abstractNum>"
            } + "<w:num w:numId=\"1\"><w:abstractNumId w:val=\"0\"/></w:num>" + (2..list).joinToString("") { "<w:num w:numId=\"$it\"><w:abstractNumId w:val=\"1\"/><w:lvlOverride w:ilvl=\"0\"><w:startOverride w:val=\"1\"/></w:lvlOverride></w:num>" } + "</w:numbering>")
            add("word/_rels/document.xml.rels", "$HEAD<Relationships xmlns=\"$pkg/relationships\">$rels</Relationships>")
        }
    }

    private fun odt(doc: RichDoc, target: File) {
        fun inline(runs: List<Run>) = runs.joinToString("") { r ->
            var s = escapeXML(r.text).replace("\n", "<text:line-break/>").replace("\t", "<text:tab/>").replace("  ", " <text:s/>")
            for ((on, name) in listOf(r.bold to "B", r.italic to "I", r.underline to "U", r.strike to "S", r.code to "M")) if (on) s = "<text:span text:style-name=\"$name\">$s</text:span>"
            if (r.link != null) s = "<text:a xlink:type=\"simple\" xlink:href=\"${escapeXML(r.link)}\">$s</text:a>"
            s
        }
        val body = StringBuilder("<office:text>")
        val media = ArrayList<Pair<String, ByteArray>>()
        var tables = 0
        var i = 0
        while (i < doc.blocks.size) {
            when (val block = doc.blocks[i]) {
                is Block.Heading -> body.append("<text:h text:style-name=\"H${minOf(3, block.level)}\" text:outline-level=\"${block.level}\">${inline(block.runs)}</text:h>")
                is Block.Item -> {
                    // Items that follow each other are one list, or every number would be a 1.
                    var depth = -1
                    val style = if (block.ordered) "LN" else "LB"
                    while (i < doc.blocks.size) {
                        val item = doc.blocks[i] as? Block.Item ?: break
                        if (item.level == 0 && item.ordered != block.ordered && depth >= 0) break
                        while (depth > item.level) { body.append("</text:list-item></text:list>"); depth-- }
                        if (depth == item.level) body.append("</text:list-item><text:list-item>")
                        while (depth < item.level) { depth++; body.append("<text:list text:style-name=\"${if (depth == 0) style else if (item.ordered) "LN" else "LB"}\"><text:list-item>") }
                        body.append("<text:p>${inline(item.runs)}</text:p>")
                        i++
                    }
                    repeat(depth + 1) { body.append("</text:list-item></text:list>") }
                    continue
                }
                is Block.Code -> for (line in block.text.split('\n')) body.append("<text:p text:style-name=\"C\">${inline(RichDoc.plain(line))}</text:p>")
                is Block.Table -> {
                    tables++
                    val columns = maxOf(1, block.rows.width)
                    body.append("<table:table table:name=\"Table$tables\"><table:table-column table:number-columns-repeated=\"$columns\"/>")
                    for (row in block.rows) (0 until columns).joinTo(body, "", "<table:table-row>", "</table:table-row>") { "<table:table-cell table:style-name=\"T\" office:value-type=\"string\"><text:p>${inline(RichDoc.plain(row.getOrElse(it) { "" }))}</text:p></table:table-cell>" }
                    body.append("</table:table>")
                }
                is Block.Picture -> {
                    val path = "Pictures/image${media.size + 1}.${block.extension}"
                    media += path to block.data
                    val w = minOf(16.0, block.width / 40.0, 23.0 * block.width / block.height)
                    body.append(String.format(Locale.ROOT, "<text:p><draw:frame text:anchor-type=\"as-char\" svg:width=\"%.2fcm\" svg:height=\"%.2fcm\"><draw:image xlink:href=\"%s\" xlink:type=\"simple\" xlink:show=\"embed\" xlink:actuate=\"onLoad\"/></draw:frame></text:p>", w, w * block.height / block.width, path))
                }
                is Block.Rule -> body.append("<text:p>—————</text:p>")
                is Block.Quote -> body.append("<text:p text:style-name=\"Q\">${inline(block.runs)}</text:p>")
                is Block.Paragraph -> body.append("<text:p>${inline(block.runs)}</text:p>")
            }
            i++
        }
        fun letters(name: String, look: String) = "<style:style style:name=\"$name\" style:family=\"text\"><style:text-properties $look/></style:style>"
        val indents = { mark: (Int) -> String -> (1..9).joinToString("") { "${mark(it)}<style:list-level-properties text:space-before=\"${it * 0.6}cm\" text:min-label-width=\"0.6cm\"/>" } }
        val styles = letters("B", "fo:font-weight=\"bold\"") + letters("I", "fo:font-style=\"italic\"") + letters("U", "style:text-underline-style=\"solid\"") + letters("S", "style:text-line-through-style=\"solid\"") + letters("M", "fo:font-family=\"Courier New\"") +
            "<style:style style:name=\"C\" style:family=\"paragraph\"><style:text-properties fo:font-family=\"Courier New\" fo:font-size=\"10pt\"/></style:style><style:style style:name=\"Q\" style:family=\"paragraph\"><style:paragraph-properties fo:margin-left=\"1cm\"/></style:style>" +
            "<style:style style:name=\"T\" style:family=\"table-cell\"><style:table-cell-properties fo:border=\"0.5pt solid #bbbbbb\" fo:padding=\"0.1cm\"/></style:style>" +
            (1..3).joinToString("") { "<style:style style:name=\"H$it\" style:family=\"paragraph\"><style:paragraph-properties fo:margin-top=\"0.4cm\" fo:margin-bottom=\"0.2cm\"/><style:text-properties fo:font-weight=\"bold\" fo:font-size=\"${intArrayOf(20, 16, 14)[it - 1]}pt\"/></style:style>" } +
            "<text:list-style style:name=\"LB\">" + indents { "<text:list-level-style-bullet text:level=\"$it\" text:bullet-char=\"•\">" }.replace("cm\"/>", "cm\"/></text:list-level-style-bullet>") + "</text:list-style>" +
            "<text:list-style style:name=\"LN\">" + indents { "<text:list-level-style-number text:level=\"$it\" style:num-format=\"1\" style:num-suffix=\".\">" }.replace("cm\"/>", "cm\"/></text:list-level-style-number>") + "</text:list-style>"
        OpenDocument.write(target, "text", styles, body.append("</office:text>").toString(), media)
    }

    private fun epub(doc: RichDoc, target: File) {
        // A chapter per large heading keeps readers fast and gives a table of contents.
        val chapters = ArrayList<RichDoc>()
        for (block in doc.blocks) {
            if (block is Block.Heading && block.level <= 2 && chapters.lastOrNull()?.blocks?.isEmpty() != true) chapters += RichDoc(block.runs.said)
            else if (chapters.isEmpty()) chapters += RichDoc(doc.title)
            chapters.last().blocks += block
        }
        if (chapters.isEmpty()) chapters += RichDoc(doc.title)
        val manifest = StringBuilder()
        val spine = StringBuilder()
        val toc = StringBuilder()
        val points = StringBuilder()
        var count = 0
        Archive.zip(target) {
            add("mimetype", "application/epub+zip".encodeToByteArray(), stored = true)
            add("META-INF/container.xml", "$HEAD<container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\"><rootfiles><rootfile full-path=\"OEBPS/content.opf\" media-type=\"application/oebps-package+xml\"/></rootfiles></container>")
            for ((i, chapter) in chapters.withIndex()) {
                val n = i + 1
                val body = htmlBody(chapter) { picture ->
                    val path = "image${++count}.${picture.extension}"
                    add("OEBPS/$path", picture.data, stored = true)
                    manifest.append("<item id=\"img$count\" href=\"$path\" media-type=\"image/${if (picture.isPNG) "png" else "jpeg"}\"/>")
                    path
                }
                val label = escapeXML(chapter.title.replace('\n', ' ').ifBlank { "Chapter $n" })
                add("OEBPS/chapter$n.xhtml", "$HEAD<!DOCTYPE html>\n<html xmlns=\"http://www.w3.org/1999/xhtml\"><head><title>$label</title><style>img{max-width:100%}pre{white-space:pre-wrap}td{border:1px solid #999;padding:4px}</style></head><body>$body</body></html>")
                manifest.append("<item id=\"c$n\" href=\"chapter$n.xhtml\" media-type=\"application/xhtml+xml\"/>")
                spine.append("<itemref idref=\"c$n\"/>")
                toc.append("<li><a href=\"chapter$n.xhtml\">$label</a></li>")
                points.append("<navPoint id=\"n$n\" playOrder=\"$n\"><navLabel><text>$label</text></navLabel><content src=\"chapter$n.xhtml\"/></navPoint>")
            }
            val id = "urn:uuid:" + UUID.randomUUID()
            add("OEBPS/content.opf", "$HEAD<package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\" unique-identifier=\"id\"><metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:identifier id=\"id\">$id</dc:identifier><dc:title>${escapeXML(doc.title.ifEmpty { "Untitled" })}</dc:title><dc:language>en</dc:language>" +
                "<meta property=\"dcterms:modified\">${Instant.now().truncatedTo(ChronoUnit.SECONDS)}</meta></metadata><manifest><item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/><item id=\"ncx\" href=\"toc.ncx\" media-type=\"application/x-dtbncx+xml\"/>$manifest</manifest><spine toc=\"ncx\">$spine</spine></package>")
            add("OEBPS/nav.xhtml", "$HEAD<!DOCTYPE html>\n<html xmlns=\"http://www.w3.org/1999/xhtml\" xmlns:epub=\"http://www.idpf.org/2007/ops\"><head><title>Contents</title></head><body><nav epub:type=\"toc\"><ol>$toc</ol></nav></body></html>")
            add("OEBPS/toc.ncx", "$HEAD<ncx xmlns=\"http://www.daisy.org/z3986/2005/ncx/\" version=\"2005-1\"><head><meta name=\"dtb:uid\" content=\"$id\"/></head><docTitle><text>${escapeXML(doc.title)}</text></docTitle><navMap>$points</navMap></ncx>")
        }
    }

    private fun fb2(doc: RichDoc): String {
        fun inline(runs: List<Run>) = runs.joinToString("") { r ->
            var s = escapeXML(r.text)
            if (r.code) s = "<code>$s</code>"
            if (r.strike) s = "<strikethrough>$s</strikethrough>"
            if (r.bold) s = "<strong>$s</strong>"
            if (r.italic) s = "<emphasis>$s</emphasis>"
            if (r.link != null) s = "<a l:href=\"${escapeXML(r.link)}\">$s</a>"
            s
        }
        val numbers = numbers(doc.blocks)
        val body = StringBuilder()
        val binaries = StringBuilder()
        var count = 0
        var open = false
        for (block in doc.blocks) {
            if (block is Block.Heading && block.level <= 2) { body.append(if (open) "<empty-line/></section>" else "").append("<section><title><p>${inline(block.runs)}</p></title>"); open = true; continue }
            if (!open) { body.append("<section>"); open = true }
            when (block) {
                is Block.Heading -> body.append("<subtitle>${inline(block.runs)}</subtitle>")
                is Block.Paragraph -> body.append("<p>${inline(block.runs)}</p>")
                is Block.Quote -> body.append("<cite><p>${inline(block.runs)}</p></cite>")
                is Block.Item -> body.append("<p>${if (block.ordered) "${numbers[block]}." else "•"} ${inline(block.runs)}</p>")
                is Block.Code -> for (line in block.text.split('\n')) body.append("<p><code>${escapeXML(line)}</code></p>")
                is Block.Table -> { body.append("<table>"); for (row in block.rows) row.joinTo(body, "", "<tr>", "</tr>") { "<td>${escapeXML(it)}</td>" }; body.append("</table>") }
                is Block.Picture -> { count++; body.append("<image l:href=\"#img$count\"/>"); binaries.append("<binary id=\"img$count\" content-type=\"image/${if (block.isPNG) "png" else "jpeg"}\">${base64(block.data)}</binary>") }
                is Block.Rule -> body.append("<empty-line/>")
            }
        }
        return "$HEAD<FictionBook xmlns=\"http://www.gribuser.ru/xml/fictionbook/2.0\" xmlns:l=\"http://www.w3.org/1999/xlink\"><description><title-info><genre>other</genre><author><nickname>Transformer</nickname></author><book-title>${escapeXML(doc.title)}</book-title><lang>en</lang></title-info></description>" +
            "<body>$body${if (open) "<empty-line/></section>" else "<section><p/></section>"}</body>$binaries</FictionBook>\n"
    }

    // MARK: Data

    private fun data(doc: RichDoc): List<Map<String, Any>> = doc.blocks.map { block ->
        when (block) {
            is Block.Heading -> linkedMapOf("type" to "heading", "level" to block.level, "text" to block.runs.said)
            is Block.Paragraph -> linkedMapOf("type" to "paragraph", "text" to block.runs.said)
            is Block.Quote -> linkedMapOf("type" to "quote", "text" to block.runs.said)
            is Block.Item -> linkedMapOf("type" to "item", "ordered" to block.ordered, "level" to block.level, "text" to block.runs.said)
            is Block.Code -> linkedMapOf("type" to "code", "text" to block.text)
            is Block.Table -> linkedMapOf("type" to "table", "rows" to block.rows)
            is Block.Picture -> linkedMapOf("type" to "picture", "format" to block.extension, "base64" to base64(block.data))
            is Block.Rule -> linkedMapOf("type" to "rule")
        }
    }

    private fun xml(doc: RichDoc): String = "$HEAD<document title=\"${escapeXML(doc.title)}\">\n" + data(doc).joinToString("") { b ->
        val rows = b["rows"] as? List<*>
        val level = b["level"]?.let { " level=\"$it\"" } ?: ""
        if (rows != null) "  <table>\n" + rows.joinToString("") { row -> (row as List<*>).joinToString("", "    <row>", "</row>\n") { "<cell>${escapeXML(it.toString())}</cell>" } } + "  </table>\n"
        else "  <${b["type"]}$level>${escapeXML((b["text"] ?: b["base64"] ?: "").toString())}</${b["type"]}>\n"
    } + "</document>\n"
}

fun RichDoc.html(): String = Writers.html(this)
fun RichDoc.text(): String = Writers.text(this)
fun RichDoc.write(target: File, ext: String) = Writers.write(this, target, ext)

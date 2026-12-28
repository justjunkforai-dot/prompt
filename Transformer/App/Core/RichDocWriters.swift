import UIKit

extension RichDoc {
    static let targets = ["docx", "rtf", "txt", "html", "md", "epub", "odt", "fb2", "tex", "xml", "json"]

    func write(to url: URL, ext: String) throws {
        switch ext {
        case "html": try Data(html().utf8).write(to: url)
        case "md": try Data(markdown().utf8).write(to: url)
        case "txt": try Data(text().utf8).write(to: url)
        case "rtf": try Data(rtf().utf8).write(to: url)
        case "tex": try Data(latex().utf8).write(to: url)
        case "docx": try writeDocx(url)
        case "odt": try writeOdt(url)
        case "epub": try writeEpub(url)
        case "fb2": try Data(fb2().utf8).write(to: url)
        case "xml": try Data(xml().utf8).write(to: url)
        case "json": try JSONSerialization.data(withJSONObject: ["title": title, "blocks": jsonBlocks()], options: [.prettyPrinted, .withoutEscapingSlashes, .sortedKeys]).write(to: url)
        default: throw AppError.message("Documents can't become .\(ext).")
        }
    }

    // MARK: Text

    func text() -> String {
        blocks.map { block -> String in
            switch block {
            case .heading(_, let r), .paragraph(let r), .quote(let r): return r.map(\.text).joined()
            case .item(let ordered, let level, let r): return String(repeating: "  ", count: level) + (ordered ? "1. " : "• ") + r.map(\.text).joined()
            case .code(let s): return s
            case .table(let rows): return rows.map { $0.map { $0.replacingOccurrences(of: "\n", with: " ") }.joined(separator: "\t") }.joined(separator: "\n")
            case .picture: return ""
            case .rule: return "—————"
            }
        }.joined(separator: "\n") + "\n"
    }

    func markdown() -> String {
        func inline(_ runs: [Run]) -> String {
            runs.map { r in
                let core = r.text.trimmingCharacters(in: .whitespaces)
                guard !core.isEmpty else { return r.text }
                var s = r.code ? "`\(core)`" : core.replacingOccurrences(of: #"([\\`*_\[\]])"#, with: #"\\$1"#, options: .regularExpression)
                if r.bold { s = "**\(s)**" }
                if r.italic { s = "*\(s)*" }
                if r.strike { s = "~~\(s)~~" }
                if let link = r.link { s = "[\(s)](\(link))" }
                return r.text.prefix { $0 == " " } + s + String(r.text.reversed().prefix { $0 == " " })
            }.joined().replacingOccurrences(of: "\n", with: "  \n")
        }
        var out = "", inList = false
        for block in blocks {
            var isItem = false, s = ""
            switch block {
            case .heading(let n, let r): s = String(repeating: "#", count: n) + " " + inline(r).replacingOccurrences(of: "  \n", with: " ")
            case .paragraph(let r): s = inline(r)
            case .item(let ordered, let level, let r): isItem = true; s = String(repeating: "   ", count: level) + (ordered ? "1. " : "- ") + inline(r)
            case .quote(let r): s = "> " + inline(r).replacingOccurrences(of: "\n", with: "\n> ")
            case .code(let c): s = "```\n\(c)\n```"
            case .table(let rows):
                let width = rows.map(\.count).max() ?? 0
                let lines = rows.map { row in
                    "| " + (0..<width).map { $0 < row.count ? row[$0].replacingOccurrences(of: "|", with: "\\|").replacingOccurrences(of: "\n", with: "<br>") : "" }.joined(separator: " | ") + " |"
                }
                s = ([lines.first ?? "", "|" + String(repeating: " --- |", count: width)] + lines.dropFirst()).joined(separator: "\n")
            case .picture: s = ""
            case .rule: s = "---"
            }
            if s.isEmpty { continue }
            out += (out.isEmpty ? "" : isItem && inList ? "\n" : "\n\n") + s
            inList = isItem
        }
        return out + "\n"
    }

    // MARK: HTML

    static let css = """
    body{font:16px/1.55 -apple-system,Helvetica,Arial,sans-serif;margin:0 auto;padding:16px;max-width:46em;color:#1b1b1f;background:#fff;overflow-wrap:break-word}
    h1,h2,h3{line-height:1.25}img{max-width:100%;height:auto}pre{white-space:pre-wrap;font:12px/1.5 Menlo,monospace;background:#f4f4f7;padding:10px;border-radius:6px}
    table{border-collapse:collapse;font-size:13px}td,th{border:1px solid #c9c9d2;padding:4px 8px;text-align:left;vertical-align:top}
    p{margin:.5em 0;white-space:pre-wrap}blockquote{border-left:3px solid #c9c9d2;margin-left:0;padding-left:12px;color:#55555f}
    """

    /// `image` turns a picture into an img src; the default embeds it.
    func htmlBody(image: (Int, Picture) -> String = { "data:image/\($1.isPNG ? "png" : "jpeg");base64,\($1.data.base64EncodedString())" }) -> String {
        func inline(_ runs: [Run]) -> String {
            runs.map { r in
                var s = escapeXML(r.text).replacingOccurrences(of: "\n", with: "<br/>")
                if r.code { s = "<code>\(s)</code>" }
                if r.bold { s = "<strong>\(s)</strong>" }
                if r.italic { s = "<em>\(s)</em>" }
                if r.underline { s = "<u>\(s)</u>" }
                if r.strike { s = "<s>\(s)</s>" }
                if let link = r.link, link.range(of: "^(https?|mailto|tel):", options: [.regularExpression, .caseInsensitive]) != nil { s = "<a href=\"\(escapeXML(link))\">\(s)</a>" }
                return s
            }.joined()
        }
        var out = "", pictures = 0, open: [String] = []
        func closeLists(to depth: Int) { while open.count > depth { out += "</li></\(open.removeLast())>\n" } }
        for block in blocks {
            if case .item(let ordered, let level, let runs) = block {
                let tag = ordered ? "ol" : "ul"
                closeLists(to: level + 1)
                if open.count == level + 1 { out += "</li>" }
                while open.count < level + 1 { out += "<\(tag)>" + (open.count < level ? "<li>" : ""); open.append(tag) }
                out += "<li>\(inline(runs))"
                continue
            }
            closeLists(to: 0)
            switch block {
            case .heading(let n, let r): out += "<h\(n)>\(inline(r))</h\(n)>\n"
            case .paragraph(let r): out += r.isEmpty || r.allSatisfy { $0.text.isEmpty } ? "<p>&#160;</p>\n" : "<p>\(inline(r))</p>\n"
            case .quote(let r): out += "<blockquote>\(inline(r))</blockquote>\n"
            case .code(let c): out += "<pre>\(escapeXML(c))</pre>\n"
            case .table(let rows):
                out += "<table>" + rows.map { "<tr>" + $0.map { "<td>\(escapeXML($0).replacingOccurrences(of: "\n", with: "<br/>"))</td>" }.joined() + "</tr>\n" }.joined() + "</table>\n"
            case .picture(let p): out += "<p><img src=\"\(image(pictures, p))\" alt=\"\"/></p>\n"; pictures += 1
            case .rule: out += "<hr/>\n"
            case .item: break
            }
        }
        closeLists(to: 0)
        return out
    }

    func html() -> String {
        "<!DOCTYPE html>\n<html><head><meta charset=\"utf-8\"/><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"/><title>\(escapeXML(title))</title><style>\(Self.css)</style></head><body>\n\(htmlBody())</body></html>\n"
    }

    // MARK: RTF, LaTeX

    private func rtf() -> String {
        func escape(_ s: String) -> String {
            var out = ""
            for unit in s.utf16 {
                switch unit {
                case 0x5C, 0x7B, 0x7D: out += "\\" + String(UnicodeScalar(unit)!)
                case 10: out += "\\line "
                case 9: out += "\\tab "
                case 32..<127: out += String(UnicodeScalar(unit)!)
                default: out += "\\u\(Int16(bitPattern: unit))?"
                }
            }
            return out
        }
        func inline(_ runs: [Run]) -> String {
            runs.map { r in
                let on = (r.bold ? "\\b" : "") + (r.italic ? "\\i" : "") + (r.underline ? "\\ul" : "") + (r.strike ? "\\strike" : "") + (r.code ? "\\f1" : "")
                let body = "{\(on.isEmpty ? "" : on + " ")\(escape(r.text))}"
                return r.link.map { "{\\field{\\*\\fldinst{HYPERLINK \"\(escape($0))\"}}{\\fldrslt\(body)}}" } ?? body
            }.joined()
        }
        var out = "{\\rtf1\\ansi\\deff0{\\fonttbl{\\f0 Helvetica;}{\\f1 Courier;}}\\f0\\fs24\n"
        for block in blocks {
            switch block {
            case .heading(let n, let r): out += "{\\pard\\sb240\\sa120\\b\\fs\([44, 36, 32, 30, 30, 30][min(5, max(0, n - 1))]) \(inline(r))\\par}\n"
            case .paragraph(let r): out += "{\\pard\\sa120 \(inline(r))\\par}\n"
            case .quote(let r): out += "{\\pard\\li480\\sa120 \(inline(r))\\par}\n"
            case .item(let ordered, let level, let r): out += "{\\pard\\li\((level + 1) * 360)\\fi-240 \(ordered ? "1." : "\\u8226?") \(inline(r))\\par}\n"
            case .code(let c): out += "{\\pard\\sa120\\f1\\fs20 \(escape(c))\\par}\n"
            case .table(let rows):
                let columns = max(1, rows.map(\.count).max() ?? 1), width = 9000 / columns
                for row in rows {
                    out += "\\trowd" + (1...columns).map { "\\cellx\($0 * width)" }.joined() + "\n"
                    out += (0..<columns).map { "\\pard\\intbl \(escape($0 < row.count ? row[$0] : ""))\\cell" }.joined() + "\\row\n"
                }
                out += "\\pard\n"
            case .picture(let p):
                let width = min(9000, p.width * 15)
                out += "{\\pard{\\pict\\\(p.isPNG ? "png" : "jpeg")blip\\picw\(p.width)\\pich\(p.height)\\picwgoal\(width)\\pichgoal\(width * p.height / p.width)\n"
                out += p.data.map { String(format: "%02x", $0) }.joined() + "}\\par}\n"
            case .rule: out += "{\\pard\\brdrb\\brdrs\\brdrw10\\par}\n"
            }
        }
        return out + "}"
    }

    private func latex() -> String {
        let special: [Character: String] = ["\\": "\\textbackslash{}", "{": "\\{", "}": "\\}", "$": "\\$", "&": "\\&", "#": "\\#", "%": "\\%", "_": "\\_", "^": "\\^{}", "~": "\\~{}"]
        func escape(_ s: String) -> String { s.map { special[$0] ?? String($0) }.joined() }
        func inline(_ runs: [Run]) -> String {
            runs.map { r in
                var s = escape(r.text).replacingOccurrences(of: "\n", with: "\\\\\n")
                if r.code { s = "\\texttt{\(s)}" }
                if r.bold { s = "\\textbf{\(s)}" }
                if r.italic { s = "\\emph{\(s)}" }
                if r.underline { s = "\\underline{\(s)}" }
                if let l = r.link { s = "\\href{\(l.replacingOccurrences(of: "%", with: "\\%").replacingOccurrences(of: "#", with: "\\#"))}{\(s)}" }
                return s
            }.joined()
        }
        var out = "\\documentclass{article}\n\\usepackage{fontspec}\n\\usepackage{hyperref}\n\\begin{document}\n\n"
        for block in blocks {
            switch block {
            case .heading(let n, let r): out += "\\\(["section", "subsection", "subsubsection"][min(2, max(0, n - 1))])*{\(inline(r))}\n\n"
            case .paragraph(let r): out += inline(r) + "\n\n"
            case .quote(let r): out += "\\begin{quote}\n\(inline(r))\n\\end{quote}\n\n"
            case .item(let ordered, _, let r): let e = ordered ? "enumerate" : "itemize"; out += "\\begin{\(e)}\n\\item \(inline(r))\n\\end{\(e)}\n"
            case .code(let c): out += "\\begin{verbatim}\n\(c)\n\\end{verbatim}\n\n"
            case .table(let rows):
                out += "\\begin{tabular}{\(String(repeating: "l", count: max(1, rows.map(\.count).max() ?? 1)))}\n" + rows.map { $0.map(escape).joined(separator: " & ") }.joined(separator: " \\\\\n") + "\n\\end{tabular}\n\n"
            case .picture: break
            case .rule: out += "\\hrule\n\n"
            }
        }
        return out.replacingOccurrences(of: "\\end{itemize}\n\\begin{itemize}\n", with: "").replacingOccurrences(of: "\\end{enumerate}\n\\begin{enumerate}\n", with: "") + "\\end{document}\n"
    }

    // MARK: Zipped formats

    private var pictures: [Picture] { blocks.compactMap { if case .picture(let p) = $0 { return p } else { return nil } } }

    private func writeDocx(_ url: URL) throws {
        let head = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
        let rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships", pkg = "http://schemas.openxmlformats.org/package/2006"
        var rels = "<Relationship Id=\"rIdS\" Type=\"\(rel)/styles\" Target=\"styles.xml\"/><Relationship Id=\"rIdN\" Type=\"\(rel)/numbering\" Target=\"numbering.xml\"/>"
        var links = 0
        func inline(_ runs: [Run]) -> String {
            runs.map { r in
                let props = (r.link != nil ? "<w:rStyle w:val=\"Hyperlink\"/>" : "") + (r.code ? "<w:rFonts w:ascii=\"Courier New\" w:hAnsi=\"Courier New\"/>" : "")
                    + (r.bold ? "<w:b/>" : "") + (r.italic ? "<w:i/>" : "") + (r.strike ? "<w:strike/>" : "") + (r.underline ? "<w:u w:val=\"single\"/>" : "")
                let pieces = r.text.components(separatedBy: "\n").map { line in
                    line.components(separatedBy: "\t").map { "<w:t xml:space=\"preserve\">\(escapeXML($0))</w:t>" }.joined(separator: "<w:tab/>")
                }.joined(separator: "<w:br/>")
                let run = "<w:r>\(props.isEmpty ? "" : "<w:rPr>\(props)</w:rPr>")\(pieces)</w:r>"
                guard let link = r.link else { return run }
                links += 1
                rels += "<Relationship Id=\"rIdL\(links)\" Type=\"\(rel)/hyperlink\" Target=\"\(escapeXML(link))\" TargetMode=\"External\"/>"
                return "<w:hyperlink r:id=\"rIdL\(links)\">\(run)</w:hyperlink>"
            }.joined()
        }
        func paragraph(_ props: String, _ content: String) -> String { "<w:p>\(props.isEmpty ? "" : "<w:pPr>\(props)</w:pPr>")\(content)</w:p>" }
        var body = "", files: [(String, Data, Bool)] = [], count = 0
        for block in blocks {
            switch block {
            case .heading(let n, let r): body += paragraph("<w:pStyle w:val=\"Heading\(min(6, max(1, n)))\"/>", inline(r))
            case .paragraph(let r): body += paragraph("", inline(r))
            case .quote(let r): body += paragraph("<w:ind w:left=\"567\"/>", inline(r.map { var q = $0; q.italic = true; return q }))
            case .item(let ordered, let level, let r): body += paragraph("<w:numPr><w:ilvl w:val=\"\(min(8, level))\"/><w:numId w:val=\"\(ordered ? 2 : 1)\"/></w:numPr>", inline(r))
            case .code(let c): body += paragraph("", inline([Run(text: c, code: true)]))
            case .table(let rows):
                let columns = max(1, rows.map(\.count).max() ?? 1)
                body += "<w:tbl><w:tblPr><w:tblW w:w=\"5000\" w:type=\"pct\"/><w:tblBorders>" + ["top", "left", "bottom", "right", "insideH", "insideV"].map { "<w:\($0) w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"BBBBBB\"/>" }.joined() + "</w:tblBorders></w:tblPr><w:tblGrid>"
                body += String(repeating: "<w:gridCol w:w=\"\(9000 / columns)\"/>", count: columns) + "</w:tblGrid>"
                for row in rows {
                    body += "<w:tr>" + (0..<columns).map { "<w:tc><w:tcPr><w:tcW w:w=\"\(9000 / columns)\" w:type=\"dxa\"/></w:tcPr>\(paragraph("", inline(Self.plain($0 < row.count ? row[$0] : ""))))</w:tc>" }.joined() + "</w:tr>"
                }
                body += "</w:tbl>" + paragraph("", "")
            case .picture(let p):
                count += 1
                files.append(("word/media/image\(count).\(p.fileExtension)", p.data, true))
                rels += "<Relationship Id=\"rIdP\(count)\" Type=\"\(rel)/image\" Target=\"media/image\(count).\(p.fileExtension)\"/>"
                let scale = min(1, 600.0 / Double(p.width), 850.0 / Double(p.height))
                let cx = Int(Double(p.width) * scale * 9525), cy = Int(Double(p.height) * scale * 9525)
                body += paragraph("", "<w:r><w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\"><wp:extent cx=\"\(cx)\" cy=\"\(cy)\"/><wp:docPr id=\"\(count)\" name=\"Picture \(count)\"/><a:graphic xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\"><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><pic:pic xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><pic:nvPicPr><pic:cNvPr id=\"\(count)\" name=\"Picture \(count)\"/><pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip r:embed=\"rIdP\(count)\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill><pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"\(cx)\" cy=\"\(cy)\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r>")
            case .rule: body += paragraph("<w:pBdr><w:bottom w:val=\"single\" w:sz=\"6\" w:space=\"1\" w:color=\"BBBBBB\"/></w:pBdr>", "")
            }
        }
        let w = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
        let styles = "<w:styles \(w)><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Calibri\" w:hAnsi=\"Calibri\" w:cs=\"Calibri\"/><w:sz w:val=\"22\"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after=\"120\"/></w:pPr></w:pPrDefault></w:docDefaults><w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/></w:style>"
            + (1...6).map { "<w:style w:type=\"paragraph\" w:styleId=\"Heading\($0)\"><w:name w:val=\"heading \($0)\"/><w:basedOn w:val=\"Normal\"/><w:next w:val=\"Normal\"/><w:pPr><w:keepNext/><w:spacing w:before=\"240\" w:after=\"80\"/><w:outlineLvl w:val=\"\($0 - 1)\"/></w:pPr><w:rPr><w:b/><w:sz w:val=\"\([36, 30, 26, 24, 22, 22][$0 - 1])\"/></w:rPr></w:style>" }.joined()
            + "<w:style w:type=\"character\" w:styleId=\"Hyperlink\"><w:name w:val=\"Hyperlink\"/><w:rPr><w:color w:val=\"0563C1\"/><w:u w:val=\"single\"/></w:rPr></w:style></w:styles>"
        let numbering = "<w:numbering \(w)>" + [false, true].enumerated().map { i, ordered in
            "<w:abstractNum w:abstractNumId=\"\(i)\">" + (0..<9).map { "<w:lvl w:ilvl=\"\($0)\"><w:start w:val=\"1\"/><w:numFmt w:val=\"\(ordered ? "decimal" : "bullet")\"/><w:lvlText w:val=\"\(ordered ? "%\($0 + 1)." : "•")\"/><w:lvlJc w:val=\"left\"/><w:pPr><w:ind w:left=\"\(($0 + 1) * 500)\" w:hanging=\"360\"/></w:pPr></w:lvl>" }.joined() + "</w:abstractNum>"
        }.joined() + "<w:num w:numId=\"1\"><w:abstractNumId w:val=\"0\"/></w:num><w:num w:numId=\"2\"><w:abstractNumId w:val=\"1\"/></w:num></w:numbering>"
        let ct = "application/vnd.openxmlformats-officedocument.wordprocessingml"
        let parts: [(String, String)] = [
            ("[Content_Types].xml", "<Types xmlns=\"\(pkg)/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Default Extension=\"png\" ContentType=\"image/png\"/><Default Extension=\"jpg\" ContentType=\"image/jpeg\"/><Override PartName=\"/word/document.xml\" ContentType=\"\(ct).document.main+xml\"/><Override PartName=\"/word/styles.xml\" ContentType=\"\(ct).styles+xml\"/><Override PartName=\"/word/numbering.xml\" ContentType=\"\(ct).numbering+xml\"/></Types>"),
            ("_rels/.rels", "<Relationships xmlns=\"\(pkg)/relationships\"><Relationship Id=\"rId1\" Type=\"\(rel)/officeDocument\" Target=\"word/document.xml\"/></Relationships>"),
            ("word/document.xml", "<w:document \(w) xmlns:r=\"\(rel)\" xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\"><w:body>\(body)<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1200\" w:right=\"1200\" w:bottom=\"1200\" w:left=\"1200\" w:header=\"600\" w:footer=\"600\" w:gutter=\"0\"/></w:sectPr></w:body></w:document>"),
            ("word/styles.xml", styles), ("word/numbering.xml", numbering),
            ("word/_rels/document.xml.rels", "<Relationships xmlns=\"\(pkg)/relationships\">\(rels)</Relationships>"),
        ]
        try Archive.zip(url, entries: parts.map { ($0.0, Data((head + $0.1).utf8), false) } + files)
    }

    private func writeOdt(_ url: URL) throws {
        func inline(_ runs: [Run]) -> String {
            runs.map { r in
                var s = escapeXML(r.text).replacingOccurrences(of: "\n", with: "<text:line-break/>").replacingOccurrences(of: "\t", with: "<text:tab/>")
                    .replacingOccurrences(of: "  ", with: " <text:s/>")
                if r.bold { s = "<text:span text:style-name=\"B\">\(s)</text:span>" }
                if r.italic { s = "<text:span text:style-name=\"I\">\(s)</text:span>" }
                if r.underline { s = "<text:span text:style-name=\"U\">\(s)</text:span>" }
                if let l = r.link { s = "<text:a xlink:type=\"simple\" xlink:href=\"\(escapeXML(l))\">\(s)</text:a>" }
                return s
            }.joined()
        }
        var body = "", media: [(String, Data)] = [], tables = 0
        for block in blocks {
            switch block {
            case .heading(let n, let r): body += "<text:h text:style-name=\"H\(min(3, n))\" text:outline-level=\"\(n)\">\(inline(r))</text:h>"
            case .paragraph(let r), .quote(let r): body += "<text:p>\(inline(r))</text:p>"
            case .item(_, let level, let r): body += String(repeating: "<text:list><text:list-item>", count: level + 1) + "<text:p>\(inline(r))</text:p>" + String(repeating: "</text:list-item></text:list>", count: level + 1)
            case .code(let c): body += c.components(separatedBy: "\n").map { "<text:p text:style-name=\"C\">\(inline(Self.plain($0)))</text:p>" }.joined()
            case .table(let rows):
                tables += 1
                let columns = max(1, rows.map(\.count).max() ?? 1)
                body += "<table:table table:name=\"Table\(tables)\"><table:table-column table:number-columns-repeated=\"\(columns)\"/>" + rows.map { row in
                    "<table:table-row>" + (0..<columns).map { "<table:table-cell><text:p>\(inline(Self.plain($0 < row.count ? row[$0] : "")))</text:p></table:table-cell>" }.joined() + "</table:table-row>"
                }.joined() + "</table:table>"
            case .picture(let p):
                let path = "Pictures/image\(media.count + 1).\(p.fileExtension)"
                media.append((path, p.data))
                let w = min(16.0, Double(p.width) / 40)
                body += String(format: "<text:p><draw:frame text:anchor-type=\"as-char\" svg:width=\"%.2fcm\" svg:height=\"%.2fcm\"><draw:image xlink:href=\"%@\" xlink:type=\"simple\" xlink:show=\"embed\" xlink:actuate=\"onLoad\"/></draw:frame></text:p>", w, w * Double(p.height) / Double(p.width), path)
            case .rule: body += "<text:p>—————</text:p>"
            }
        }
        let styles = "<style:style style:name=\"B\" style:family=\"text\"><style:text-properties fo:font-weight=\"bold\"/></style:style><style:style style:name=\"I\" style:family=\"text\"><style:text-properties fo:font-style=\"italic\"/></style:style><style:style style:name=\"U\" style:family=\"text\"><style:text-properties style:text-underline-style=\"solid\"/></style:style><style:style style:name=\"C\" style:family=\"paragraph\"><style:text-properties fo:font-family=\"Courier New\" fo:font-size=\"10pt\"/></style:style>"
            + (1...3).map { "<style:style style:name=\"H\($0)\" style:family=\"paragraph\"><style:paragraph-properties fo:margin-top=\"0.4cm\" fo:margin-bottom=\"0.2cm\"/><style:text-properties fo:font-weight=\"bold\" fo:font-size=\"\([20, 16, 14][$0 - 1])pt\"/></style:style>" }.joined()
        try OpenDocument.write(url, type: "text", styles: styles, body: "<office:text>\(body)</office:text>", media: media)
    }

    private func writeEpub(_ url: URL) throws {
        // A chapter per top-level heading keeps e-readers fast and gives a table of contents.
        var chapters: [RichDoc] = []
        for block in blocks {
            if case .heading(let n, let r) = block, n <= 2, chapters.isEmpty || !(chapters.last!.blocks.isEmpty) {
                chapters.append(RichDoc(title: r.map(\.text).joined(), blocks: [block]))
            } else {
                if chapters.isEmpty { chapters.append(RichDoc(title: title, blocks: [])) }
                chapters[chapters.count - 1].blocks.append(block)
            }
        }
        if chapters.isEmpty { chapters = [RichDoc(title: title, blocks: [])] }
        var files: [(String, Data, Bool)] = [], manifest = "", spine = "", toc = "", points = "", count = 0
        for (i, chapter) in chapters.enumerated() {
            let body = chapter.htmlBody { _, p in
                count += 1
                let path = "image\(count).\(p.fileExtension)"
                files.append(("OEBPS/" + path, p.data, true))
                manifest += "<item id=\"img\(count)\" href=\"\(path)\" media-type=\"image/\(p.isPNG ? "png" : "jpeg")\"/>"
                return path
            }
            let name = "chapter\(i + 1).xhtml", label = escapeXML(chapter.title.isEmpty ? "Chapter \(i + 1)" : chapter.title.replacingOccurrences(of: "\n", with: " "))
            files.append(("OEBPS/" + name, Data("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE html>\n<html xmlns=\"http://www.w3.org/1999/xhtml\"><head><title>\(label)</title><style>img{max-width:100%}pre{white-space:pre-wrap}td{border:1px solid #999;padding:4px}</style></head><body>\(body)</body></html>".utf8), false))
            manifest += "<item id=\"c\(i + 1)\" href=\"\(name)\" media-type=\"application/xhtml+xml\"/>"
            spine += "<itemref idref=\"c\(i + 1)\"/>"
            toc += "<li><a href=\"\(name)\">\(label)</a></li>"
            points += "<navPoint id=\"n\(i + 1)\" playOrder=\"\(i + 1)\"><navLabel><text>\(label)</text></navLabel><content src=\"\(name)\"/></navPoint>"
        }
        let id = "urn:uuid:" + UUID().uuidString.lowercased(), head = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
        let stamp = ISO8601DateFormatter().string(from: Date())
        let opf = "\(head)<package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\" unique-identifier=\"id\"><metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:identifier id=\"id\">\(id)</dc:identifier><dc:title>\(escapeXML(title.isEmpty ? "Untitled" : title))</dc:title><dc:language>en</dc:language><meta property=\"dcterms:modified\">\(stamp)</meta></metadata><manifest><item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/><item id=\"ncx\" href=\"toc.ncx\" media-type=\"application/x-dtbncx+xml\"/>\(manifest)</manifest><spine toc=\"ncx\">\(spine)</spine></package>"
        let nav = "\(head)<!DOCTYPE html>\n<html xmlns=\"http://www.w3.org/1999/xhtml\" xmlns:epub=\"http://www.idpf.org/2007/ops\"><head><title>Contents</title></head><body><nav epub:type=\"toc\"><ol>\(toc)</ol></nav></body></html>"
        let ncx = "\(head)<ncx xmlns=\"http://www.daisy.org/z3986/2005/ncx/\" version=\"2005-1\"><head><meta name=\"dtb:uid\" content=\"\(id)\"/></head><docTitle><text>\(escapeXML(title))</text></docTitle><navMap>\(points)</navMap></ncx>"
        let container = "\(head)<container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\"><rootfiles><rootfile full-path=\"OEBPS/content.opf\" media-type=\"application/oebps-package+xml\"/></rootfiles></container>"
        try Archive.zip(url, entries: [("mimetype", Data("application/epub+zip".utf8), true), ("META-INF/container.xml", Data(container.utf8), false),
                                       ("OEBPS/content.opf", Data(opf.utf8), false), ("OEBPS/nav.xhtml", Data(nav.utf8), false), ("OEBPS/toc.ncx", Data(ncx.utf8), false)] + files)
    }

    private func fb2() -> String {
        func inline(_ runs: [Run]) -> String {
            runs.map { r in
                var s = escapeXML(r.text)
                if r.bold { s = "<strong>\(s)</strong>" }
                if r.italic { s = "<emphasis>\(s)</emphasis>" }
                return s
            }.joined()
        }
        var body = "", binaries = "", count = 0, open = false
        for block in blocks {
            if case .heading(let n, let r) = block, n <= 2 {
                body += (open ? "<empty-line/></section>" : "") + "<section><title><p>\(inline(r))</p></title>"
                open = true
                continue
            }
            if !open { body += "<section>"; open = true }
            switch block {
            case .heading(_, let r): body += "<subtitle>\(inline(r))</subtitle>"
            case .paragraph(let r): body += "<p>\(inline(r))</p>"
            case .quote(let r): body += "<cite><p>\(inline(r))</p></cite>"
            case .item(_, _, let r): body += "<p>• \(inline(r))</p>"
            case .code(let c): body += c.components(separatedBy: "\n").map { "<p><code>\(escapeXML($0))</code></p>" }.joined()
            case .table(let rows): body += "<table>" + rows.map { "<tr>" + $0.map { "<td>\(escapeXML($0))</td>" }.joined() + "</tr>" }.joined() + "</table>"
            case .picture(let p):
                count += 1
                body += "<image l:href=\"#img\(count)\"/>"
                binaries += "<binary id=\"img\(count)\" content-type=\"image/\(p.isPNG ? "png" : "jpeg")\">\(p.data.base64EncodedString())</binary>"
            case .rule: body += "<empty-line/>"
            }
        }
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<FictionBook xmlns=\"http://www.gribuser.ru/xml/fictionbook/2.0\" xmlns:l=\"http://www.w3.org/1999/xlink\"><description><title-info><genre>other</genre><author><nickname>Transformer</nickname></author><book-title>\(escapeXML(title))</book-title><lang>en</lang></title-info></description><body>\(body)\(open ? "<empty-line/></section>" : "<section><p/></section>")</body>\(binaries)</FictionBook>\n"
    }

    // MARK: Data

    private func jsonBlocks() -> [[String: Any]] {
        blocks.map { block in
            switch block {
            case .heading(let n, let r): return ["type": "heading", "level": n, "text": r.map(\.text).joined()]
            case .paragraph(let r): return ["type": "paragraph", "text": r.map(\.text).joined()]
            case .quote(let r): return ["type": "quote", "text": r.map(\.text).joined()]
            case .item(let o, let l, let r): return ["type": "item", "ordered": o, "level": l, "text": r.map(\.text).joined()]
            case .code(let c): return ["type": "code", "text": c]
            case .table(let rows): return ["type": "table", "rows": rows]
            case .picture(let p): return ["type": "picture", "format": p.fileExtension, "base64": p.data.base64EncodedString()]
            case .rule: return ["type": "rule"]
            }
        }
    }

    private func xml() -> String {
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<document title=\"\(escapeXML(title))\">\n" + jsonBlocks().map { b in
            let type = b["type"] as! String
            if let rows = b["rows"] as? [[String]] {
                return "  <table>\n" + rows.map { "    <row>" + $0.map { "<cell>\(escapeXML($0))</cell>" }.joined() + "</row>\n" }.joined() + "  </table>\n"
            }
            let level = (b["level"] as? Int).map { " level=\"\($0)\"" } ?? ""
            return "  <\(type)\(level)>\(escapeXML(b["text"] as? String ?? b["base64"] as? String ?? ""))</\(type)>\n"
        }.joined() + "</document>\n"
    }
}

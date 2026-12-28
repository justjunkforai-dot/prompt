import UIKit

/// The one shape every text document passes through: N readers and M writers instead of N×M converters.
struct RichDoc {
    struct Run: Equatable {
        var text: String
        var bold = false, italic = false, underline = false, strike = false, code = false
        var link: String?
    }
    struct Picture {
        var data: Data  // PNG or JPEG
        var isPNG: Bool
        var width: Int, height: Int
        var fileExtension: String { isPNG ? "png" : "jpg" }
    }
    enum Block {
        case heading(Int, [Run])
        case paragraph([Run])
        case item(ordered: Bool, level: Int, [Run])
        case quote([Run])
        case code(String)
        case table([[String]])
        case picture(Picture)
        case rule
    }

    var title = ""
    var blocks: [Block] = []

    static func plain(_ text: String) -> [Run] { [Run(text: text)] }

    static func picture(_ data: Data) -> Block? {
        guard let image = UIImage(data: data) else { return nil }
        let png = data.starts(with: [0x89, 0x50]), jpg = data.starts(with: [0xFF, 0xD8])
        guard let safe = png || jpg ? data : image.pngData() else { return nil }
        return .picture(Picture(data: safe, isPNG: !jpg, width: max(1, Int(image.size.width)), height: max(1, Int(image.size.height))))
    }

    var tables: [[[String]]] { blocks.compactMap { if case .table(let rows) = $0 { return rows } else { return nil } } }

    var isEmpty: Bool {
        blocks.allSatisfy {
            switch $0 {
            case .heading(_, let r), .paragraph(let r), .item(_, _, let r), .quote(let r):
                return r.allSatisfy { $0.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
            case .rule: return true
            default: return false
            }
        }
    }
}

// MARK: - Readers

extension RichDoc {
    /// Formats read directly. Others (doc, ppt, pages…) go through the system's own renderer; see Converter.
    static let readable: Set<String> = ["docx", "docm", "dotx", "odt", "odp", "pptx", "ppsx", "epub", "fb2", "mobi", "azw", "azw3", "prc",
                                        "ipynb", "html", "htm", "xhtml", "md", "markdown", "rtf"]

    static func read(_ url: URL, kind: FileKind) throws -> RichDoc? {
        let ext = url.pathExtension.lowercased()
        var doc: RichDoc
        switch ext {
        case "docx", "docm", "dotx": doc = try docx(url)
        case "odt", "odp": doc = try openDocument(url)
        case "pptx", "ppsx": doc = try pptx(url)
        case "epub": doc = try epub(url)
        case "fb2": doc = try fb2(url)
        case "mobi", "azw", "azw3", "prc": doc = try Mobi.read(url)
        case "ipynb": doc = try notebook(url)
        case "html", "htm", "xhtml": doc = html(try Data(contentsOf: url), base: url.deletingLastPathComponent())
        case "md", "markdown": doc = markdown(decodeText(try Data(contentsOf: url)))
        case "rtf":
            let text = try NSAttributedString(url: url, options: [.documentType: NSAttributedString.DocumentType.rtf], documentAttributes: nil)
            doc = attributed(text)
        default:
            guard kind == .text || kind == .subtitle || kind == .data else { return nil }
            let text = decodeText(try Data(contentsOf: url))
            doc = RichDoc(blocks: ["txt", "text", ""].contains(ext) ? paragraphs(text) : [.code(text)])
        }
        if doc.title.isEmpty { doc.title = Paths.stem(url.lastPathComponent) }
        return doc
    }

    static func paragraphs(_ text: String) -> [Block] {
        text.replacingOccurrences(of: "\r\n", with: "\n").components(separatedBy: "\n").map { .paragraph(plain($0)) }
    }

    // MARK: HTML

    static func html(_ data: Data, base: URL? = nil) -> RichDoc {
        guard let root = XNode.parse(data, html: true) else { return RichDoc() }
        return html(root) { source in
            if source.hasPrefix("data:"), let comma = source.firstIndex(of: ",") {
                return Data(base64Encoded: String(source[source.index(after: comma)...]), options: .ignoreUnknownCharacters)
            }
            guard let base, !source.contains("://"), let path = source.removingPercentEncoding else { return nil }
            let file = base.appendingPathComponent(path).standardizedFileURL
            // Only pictures that sit next to the page (or in the unpacked book).
            guard file.path.hasPrefix(Paths.documents.standardizedFileURL.path) || file.path.contains("/work-") else { return nil }
            return try? Data(contentsOf: file)
        }
    }

    static func html(_ root: XNode, image: @escaping (String) -> Data?) -> RichDoc {
        var reader = HTMLReader(image: image)
        reader.walk(root, style: Run(text: ""), list: nil, level: -1)
        reader.flush()
        return RichDoc(title: root.find("title")?.text.trimmingCharacters(in: .whitespacesAndNewlines) ?? "", blocks: reader.blocks)
    }

    private struct HTMLReader {
        let image: (String) -> Data?
        var blocks: [Block] = []
        var runs: [Run] = []
        var wrap: ([Run]) -> Block = { .paragraph($0) }

        init(image: @escaping (String) -> Data?) { self.image = image }

        mutating func flush() {
            // Trim the whitespace HTML ignores at the edges of a block.
            while let f = runs.first, f.text.allSatisfy(\.isWhitespace) { runs.removeFirst() }
            while let l = runs.last, l.text.allSatisfy(\.isWhitespace) { runs.removeLast() }
            if !runs.isEmpty {
                runs[0].text = String(runs[0].text.drop(while: \.isWhitespace))
                while runs[runs.count - 1].text.last?.isWhitespace == true { runs[runs.count - 1].text.removeLast() }
                blocks.append(wrap(runs))
            }
            runs = []
        }

        mutating func block(_ node: XNode, _ style: Run, _ list: Bool?, _ level: Int, _ newWrap: @escaping ([Run]) -> Block) {
            flush()
            let old = wrap
            wrap = newWrap
            for c in node.children { walk(c, style: style, list: list, level: level) }
            flush()
            wrap = old
        }

        mutating func walk(_ node: XNode, style: Run, list: Bool?, level: Int) {
            var s = style
            switch node.name.lowercased() {
            case "#text":
                let squeezed = node.value.replacingOccurrences(of: #"[ \t\r\n]+"#, with: " ", options: .regularExpression)
                if squeezed == " ", runs.last?.text.last?.isWhitespace ?? true { return }
                s.text = squeezed
                if !squeezed.isEmpty { runs.append(s) }
                return
            case "script", "style", "head", "template", "noscript", "svg", "meta", "link": return
            case "h1", "h2", "h3", "h4", "h5", "h6":
                let n = Int(node.name.suffix(1)) ?? 1
                return block(node, s, list, level) { .heading(n, $0) }
            case "li":
                let ordered = list ?? false, depth = max(0, level)
                return block(node, s, list, level) { .item(ordered: ordered, level: depth, $0) }
            case "ul", "ol":
                flush()
                for c in node.children { walk(c, style: s, list: node.name.lowercased() == "ol", level: level + 1) }
                flush()
                return
            case "blockquote": return block(node, s, list, level) { .quote($0) }
            case "pre":
                flush()
                blocks.append(.code(node.text.trimmingCharacters(in: .newlines)))
                return
            case "table":
                flush()
                // A table around a single cell is page layout, not data.
                let rows = node.findAll("tr").map { tr in
                    tr.elements.filter { ["td", "th"].contains($0.name.lowercased()) }.flatMap { cell -> [String] in
                        let text = cell.text.replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression).trimmingCharacters(in: .whitespaces)
                        return [text] + Array(repeating: "", count: max(0, min(100, Int(cell["colspan"] ?? "") ?? 1) - 1))
                    }
                }.filter { !$0.isEmpty }
                if rows.count > 1 || (rows.first?.count ?? 0) > 1 { blocks.append(.table(rows)); return }
            case "br":
                runs.append(Run(text: "\n"))
                return
            case "hr": flush(); blocks.append(.rule); return
            case "img", "image":
                if let source = node["src"] ?? node["href"], let data = image(source), let picture = RichDoc.picture(data) { flush(); blocks.append(picture) }
                return
            case "b", "strong": s.bold = true
            case "i", "em", "cite": s.italic = true
            case "u", "ins": s.underline = true
            case "s", "del", "strike": s.strike = true
            case "code", "kbd", "samp", "tt": s.code = true
            case "a": if let href = node["href"], href.contains(":") { s.link = href }
            default: break
            }
            let css = (node["style"] ?? "").lowercased().replacingOccurrences(of: " ", with: "")
            if css.contains("font-weight:bold") || css.contains("font-weight:700") { s.bold = true }
            if css.contains("font-style:italic") { s.italic = true }
            let blockTags: Set = ["p", "div", "section", "article", "header", "footer", "main", "tr", "dt", "dd", "figure", "figcaption", "address", "body", "td", "th", "center"]
            if blockTags.contains(node.name.lowercased()) {
                let current = wrap
                block(node, s, list, level, current)
            } else {
                for c in node.children { walk(c, style: s, list: list, level: level) }
            }
        }
    }

    // MARK: Word

    private static func docx(_ url: URL) throws -> RichDoc {
        let zip = try Package(url)
        guard let body = zip.xml("word/document.xml")?.first("body") else { throw AppError.message("This Word document is damaged.") }
        var links: [String: String] = [:]
        for r in zip.xml("word/_rels/document.xml.rels")?.all("Relationship") ?? [] { links[r["Id"] ?? ""] = r["Target"] }
        var headings: [String: Int] = ["Title": 1]
        for style in zip.xml("word/styles.xml")?.all("style") ?? [] {
            let name = (style.first("name")?["val"] ?? "").lowercased()
            if name.hasPrefix("heading "), let n = Int(name.dropFirst(8)) { headings[style["styleId"] ?? ""] = n }
        }
        var ordered: [String: Bool] = [:]
        if let numbering = zip.xml("word/numbering.xml") {
            var formats: [String: Bool] = [:]
            for a in numbering.all("abstractNum") { formats[a["abstractNumId"] ?? ""] = a.first("lvl")?.first("numFmt")?["val"] != "bullet" }
            for n in numbering.all("num") { ordered[n["numId"] ?? ""] = formats[n.first("abstractNumId")?["val"] ?? ""] }
        }
        func isOn(_ node: XNode?) -> Bool { node != nil && !["0", "false", "none"].contains(node?["val"] ?? "") }
        var doc = RichDoc()

        func paragraph(_ p: XNode) {
            var runs: [Run] = [], pictures: [Block] = []
            func inline(_ node: XNode, link: String?) {
                for c in node.children {
                    switch c.name {
                    case "r":
                        var run = Run(text: "", link: link)
                        let pr = c.first("rPr")
                        run.bold = isOn(pr?.first("b")); run.italic = isOn(pr?.first("i"))
                        run.underline = link == nil && isOn(pr?.first("u")); run.strike = isOn(pr?.first("strike"))
                        for piece in c.children {
                            switch piece.name {
                            case "t": run.text += piece.text
                            case "tab": run.text += "\t"
                            case "br", "cr": run.text += "\n"
                            case "noBreakHyphen": run.text += "-"
                            case "drawing", "pict", "AlternateContent":
                                for blip in piece.findAll("blip") + piece.findAll("imagedata") {
                                    if let target = links[blip["embed"] ?? blip["id"] ?? ""], let data = zip.data(target.hasPrefix("/") ? target : "word/" + target),
                                       let picture = picture(data) { pictures.append(picture) }
                                }
                            default: break
                            }
                        }
                        if !run.text.isEmpty { runs.append(run) }
                    case "hyperlink": inline(c, link: links[c["id"] ?? ""] ?? link)
                    case "ins", "smartTag", "sdt", "sdtContent", "fldSimple": inline(c, link: link)
                    default: break
                    }
                }
            }
            inline(p, link: nil)
            let pr = p.first("pPr")
            if let level = headings[pr?.first("pStyle")?["val"] ?? ""] { doc.blocks.append(.heading(min(level, 6), runs)) }
            else if let num = pr?.first("numPr"), let id = num.first("numId")?["val"], id != "0" {
                doc.blocks.append(.item(ordered: ordered[id] ?? false, level: Int(num.first("ilvl")?["val"] ?? "") ?? 0, runs))
            } else if !runs.isEmpty || pictures.isEmpty { doc.blocks.append(.paragraph(runs)) }
            doc.blocks += pictures
        }
        func walk(_ node: XNode) {
            for c in node.elements {
                switch c.name {
                case "p": paragraph(c)
                case "tbl":
                    doc.blocks.append(.table(c.all("tr").map { $0.all("tc").map { $0.findAll("p").map { $0.findAll("t").map(\.text).joined() }.joined(separator: "\n") } }))
                case "sdt", "sdtContent", "ins", "customXml": walk(c)
                default: break
                }
            }
        }
        walk(body)
        return doc
    }

    // MARK: PowerPoint, OpenDocument

    private static func pptx(_ url: URL) throws -> RichDoc {
        let zip = try Package(url)
        var rels: [String: String] = [:]
        for r in zip.xml("ppt/_rels/presentation.xml.rels")?.all("Relationship") ?? [] { rels[r["Id"] ?? ""] = r["Target"] }
        var doc = RichDoc()
        // sldId carries both "id" and "r:id"; only the relationship one starts with rId in rels.
        let count = zip.xml("ppt/presentation.xml")?.first("sldIdLst")?.all("sldId").count ?? 0
        let ordered = (zip.xml("ppt/presentation.xml")?.first("sldIdLst")?.all("sldId") ?? []).compactMap { rels[$0["id"] ?? ""] }
        let slides = ordered.count == count && count > 0 ? ordered : (0..<count).map { "slides/slide\($0 + 1).xml" }
        for (i, slide) in slides.enumerated() {
            guard let xml = zip.xml("ppt/" + slide) else { continue }
            let file = (slide as NSString).lastPathComponent
            var media: [String: String] = [:]
            for r in zip.xml("ppt/slides/_rels/\(file).rels")?.all("Relationship") ?? [] { media[r["Id"] ?? ""] = r["Target"] }
            if i > 0 { doc.blocks.append(.rule) }
            func shapes(_ node: XNode) {
                for c in node.elements {
                    switch c.name {
                    case "sp":
                        let placeholder = c.find("ph")?["type"] ?? ""
                        for p in c.first("txBody")?.all("p") ?? [] {
                            let runs = p.children.compactMap { r -> Run? in
                                if r.name == "br" { return Run(text: "\n") }
                                guard r.name == "r" || r.name == "fld", let t = r.first("t")?.text else { return nil }
                                return Run(text: t, bold: r.first("rPr")?["b"] == "1", italic: r.first("rPr")?["i"] == "1")
                            }
                            if runs.isEmpty { continue }
                            if ["title", "ctrTitle"].contains(placeholder) { doc.blocks.append(.heading(2, runs)) }
                            else if placeholder == "" || placeholder == "body" , p.first("pPr")?["lvl"] != nil {
                                doc.blocks.append(.item(ordered: false, level: Int(p.first("pPr")?["lvl"] ?? "") ?? 0, runs))
                            } else { doc.blocks.append(.paragraph(runs)) }
                        }
                    case "pic":
                        if let id = c.find("blip")?["embed"], let target = media[id],
                           let data = zip.data("ppt/" + target.replacingOccurrences(of: "../", with: "")), let picture = picture(data) { doc.blocks.append(picture) }
                    case "graphicFrame":
                        if let table = c.find("tbl") {
                            doc.blocks.append(.table(table.all("tr").map { $0.all("tc").map { $0.findAll("t").map(\.text).joined(separator: " ") } }))
                        }
                    case "grpSp", "spTree", "cSld": shapes(c)
                    default: break
                    }
                }
            }
            shapes(xml)
        }
        return doc
    }

    private static func openDocument(_ url: URL) throws -> RichDoc {
        let zip = try Package(url)
        guard let content = zip.xml("content.xml"), let body = content.first("body") else { throw AppError.message("This document is damaged.") }
        var styles: [String: Run] = [:]
        for s in content.findAll("style") {
            let p = s.first("text-properties")
            styles[s["name"] ?? ""] = Run(text: "", bold: p?["font-weight"] == "bold", italic: p?["font-style"] == "italic",
                                          underline: !["", "none"].contains(p?["text-underline-style"] ?? ""))
        }
        var doc = RichDoc()
        func inline(_ node: XNode, _ style: Run, _ runs: inout [Run], _ pictures: inout [Block]) {
            for c in node.children {
                var s = style
                switch c.name {
                case "#text": s.text = c.value; runs.append(s)
                case "s": s.text = String(repeating: " ", count: min(1000, Int(c["c"] ?? "") ?? 1)); runs.append(s)
                case "tab": s.text = "\t"; runs.append(s)
                case "line-break": s.text = "\n"; runs.append(s)
                case "image":
                    if let href = c["href"], let data = zip.data(href), let picture = picture(data) { pictures.append(picture) }
                case "note", "annotation": break
                default:
                    if let named = styles[c["style-name"] ?? ""] { s.bold = s.bold || named.bold; s.italic = s.italic || named.italic; s.underline = s.underline || named.underline }
                    if c.name == "a" { s.link = c["href"] }
                    inline(c, s, &runs, &pictures)
                }
            }
        }
        func walk(_ node: XNode, level: Int) {
            for c in node.elements {
                switch c.name {
                case "p", "h":
                    var runs: [Run] = [], pictures: [Block] = []
                    inline(c, styles[c["style-name"] ?? ""] ?? Run(text: ""), &runs, &pictures)
                    if c.name == "h" { doc.blocks.append(.heading(min(6, Int(c["outline-level"] ?? "") ?? 1), runs)) }
                    else if level >= 0 { doc.blocks.append(.item(ordered: false, level: level, runs)) }
                    else if !runs.isEmpty || pictures.isEmpty { doc.blocks.append(.paragraph(runs)) }
                    doc.blocks += pictures
                case "list": walk(c, level: level + 1)
                case "table":
                    doc.blocks.append(.table(c.findAll("table-row").map { $0.elements.filter { $0.name == "table-cell" }.map { $0.all("p").map(\.text).joined(separator: "\n") } }))
                case "page": walk(c, level: level); doc.blocks.append(.rule)
                case "notes": break
                case "image":
                    if let href = c["href"], let data = zip.data(href), let picture = picture(data) { doc.blocks.append(picture) }
                default: walk(c, level: level)
                }
            }
        }
        walk(body, level: -1)
        return doc
    }

    // MARK: E-books, notebooks

    private static func epub(_ url: URL) throws -> RichDoc {
        let zip = try Package(url)
        guard let opfPath = zip.xml("META-INF/container.xml")?.find("rootfile")?["full-path"], let opf = zip.xml(opfPath) else {
            throw AppError.message("This e-book is damaged.")
        }
        if zip.data("META-INF/rights.xml") != nil { throw AppError.message("This book is copy-protected (DRM), so only its own reader app can open it.") }
        let base = (opfPath as NSString).deletingLastPathComponent
        var items: [String: String] = [:]
        for i in opf.first("manifest")?.all("item") ?? [] { items[i["id"] ?? ""] = i["href"]?.removingPercentEncoding }
        var doc = RichDoc(title: opf.find("title")?.text ?? "")
        for ref in opf.first("spine")?.all("itemref") ?? [] {
            guard let href = items[ref["idref"] ?? ""] else { continue }
            let path = base.isEmpty ? href : base + "/" + href
            guard let data = zip.data(path) else { continue }
            doc.blocks += html(data, base: zip.folder.appendingPathComponent((path as NSString).deletingLastPathComponent)).blocks
        }
        return doc
    }

    private static func fb2(_ url: URL) throws -> RichDoc {
        guard let root = XNode.parse(try Data(contentsOf: url)) else { throw AppError.message("This e-book is damaged.") }
        var pictures: [String: Data] = [:]
        for b in root.all("binary") { pictures["#" + (b["id"] ?? "")] = Data(base64Encoded: b.text, options: .ignoreUnknownCharacters) }
        func rename(_ n: XNode, _ depth: Int) -> XNode {
            let names = ["emphasis": "em", "strikethrough": "s", "empty-line": "br", "title": "h\(min(6, depth))", "subtitle": "h\(min(6, depth + 1))", "cite": "blockquote", "epigraph": "blockquote", "v": "p"]
            let out = XNode(names[n.name] ?? n.name)
            out.attributes = n.attributes
            out.value = n.value
            // Paragraphs inside a title would otherwise lose the heading.
            out.children = n.children.map { rename($0, depth + (n.name == "section" ? 1 : 0)) }
            if n.name == "title" { let t = XNode("#text"); t.value = n.elements.map(\.text).joined(separator: " "); out.children = [t] }
            return out
        }
        let body = XNode("body")
        body.children = root.all("body").map { rename($0, 1) }
        var doc = html(body) { pictures[$0] }
        doc.title = root.find("book-title")?.text ?? ""
        return doc
    }

    private static func notebook(_ url: URL) throws -> RichDoc {
        guard let json = try JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any], let cells = json["cells"] as? [[String: Any]] else {
            throw AppError.message("This notebook is damaged.")
        }
        func join(_ v: Any?) -> String { (v as? [String])?.joined() ?? v as? String ?? "" }
        var doc = RichDoc()
        for cell in cells {
            let source = join(cell["source"])
            if cell["cell_type"] as? String == "markdown" { doc.blocks += markdown(source).blocks; continue }
            if !source.isEmpty { doc.blocks.append(.code(source)) }
            for output in cell["outputs"] as? [[String: Any]] ?? [] {
                let data = output["data"] as? [String: Any]
                if let png = Data(base64Encoded: join(data?["image/png"]), options: .ignoreUnknownCharacters), !png.isEmpty, let p = picture(png) { doc.blocks.append(p); continue }
                let text = join(output["text"]) + join(data?["text/plain"])
                if !text.isEmpty { doc.blocks.append(.code(text)) }
            }
        }
        return doc
    }

    // MARK: Markdown, RTF

    static func markdown(_ text: String) -> RichDoc {
        var doc = RichDoc(), pending: [String] = []
        let lines = text.replacingOccurrences(of: "\r\n", with: "\n").components(separatedBy: "\n")
        func flush() {
            if !pending.isEmpty { doc.blocks.append(.paragraph(inlineMarkdown(pending.joined(separator: " ")))) }
            pending = []
        }
        func cells(_ line: String) -> [String] {
            var t = line.trimmingCharacters(in: .whitespaces)
            if t.hasPrefix("|") { t.removeFirst() }
            if t.hasSuffix("|") { t.removeLast() }
            return t.components(separatedBy: "|").map { inlineMarkdown($0.trimmingCharacters(in: .whitespaces)).map(\.text).joined() }
        }
        var i = 0
        while i < lines.count {
            let line = lines[i], trimmed = line.trimmingCharacters(in: .whitespaces)
            i += 1
            if trimmed.hasPrefix("```") || trimmed.hasPrefix("~~~") {
                flush()
                var code: [String] = []
                while i < lines.count, !lines[i].trimmingCharacters(in: .whitespaces).hasPrefix(trimmed.prefix(3)) { code.append(lines[i]); i += 1 }
                i += 1
                doc.blocks.append(.code(code.joined(separator: "\n")))
            } else if trimmed.isEmpty { flush() }
            else if let r = trimmed.range(of: #"^#{1,6}\s+"#, options: .regularExpression) {
                flush()
                let level = trimmed.prefix { $0 == "#" }.count
                doc.blocks.append(.heading(level, inlineMarkdown(trimmed[r.upperBound...].trimmingCharacters(in: CharacterSet(charactersIn: "# ")))))
            } else if trimmed.range(of: #"^([-*_])(\s*\1){2,}$"#, options: .regularExpression) != nil { flush(); doc.blocks.append(.rule) }
            else if let r = trimmed.range(of: #"^([-*+]|\d{1,9}[.)])\s+"#, options: .regularExpression) {
                flush()
                let indent = line.prefix { $0 == " " || $0 == "\t" }.reduce(0) { $0 + ($1 == "\t" ? 4 : 1) }
                doc.blocks.append(.item(ordered: trimmed.first!.isNumber, level: min(8, indent / 2), inlineMarkdown(String(trimmed[r.upperBound...]))))
            } else if trimmed.hasPrefix(">") { flush(); doc.blocks.append(.quote(inlineMarkdown(trimmed.drop { $0 == ">" || $0 == " " }.description))) }
            else if trimmed.contains("|"), i < lines.count, lines[i].range(of: #"^\s*\|?\s*:?-+:?\s*(\|\s*:?-+:?\s*)*\|?\s*$"#, options: .regularExpression) != nil {
                flush()
                var rows = [cells(line)]
                i += 1
                while i < lines.count, lines[i].contains("|") { rows.append(cells(lines[i])); i += 1 }
                doc.blocks.append(.table(rows))
            } else { pending.append(trimmed) }
        }
        flush()
        return doc
    }

    static func inlineMarkdown(_ text: String) -> [Run] {
        guard let parsed = try? AttributedString(markdown: text, options: .init(interpretedSyntax: .inlineOnlyPreservingWhitespace)) else { return plain(text) }
        return parsed.runs.map { r in
            let intent = r.inlinePresentationIntent ?? []
            return Run(text: String(parsed[r.range].characters), bold: intent.contains(.stronglyEmphasized), italic: intent.contains(.emphasized),
                       strike: intent.contains(.strikethrough), code: intent.contains(.code), link: r.link?.absoluteString)
        }
    }

    static func attributed(_ text: NSAttributedString) -> RichDoc {
        var doc = RichDoc()
        let ns = text.string as NSString
        var sizes: [CGFloat: Int] = [:]
        text.enumerateAttribute(.font, in: NSRange(location: 0, length: text.length)) { v, r, _ in sizes[(v as? UIFont)?.pointSize ?? 12, default: 0] += r.length }
        let body = sizes.max { $0.value < $1.value }?.key ?? 12
        ns.enumerateSubstrings(in: NSRange(location: 0, length: ns.length), options: .byParagraphs) { _, range, _, _ in
            var runs: [Run] = [], biggest: CGFloat = 0, pictures: [Block] = []
            text.enumerateAttributes(in: range) { a, r, _ in
                if let attachment = a[.attachment] as? NSTextAttachment {
                    if let data = attachment.fileWrapper?.regularFileContents ?? attachment.contents ?? attachment.image?.pngData(), let p = picture(data) { pictures.append(p) }
                    return
                }
                let font = a[.font] as? UIFont, traits = font?.fontDescriptor.symbolicTraits ?? []
                biggest = max(biggest, font?.pointSize ?? body)
                runs.append(Run(text: ns.substring(with: r), bold: traits.contains(.traitBold), italic: traits.contains(.traitItalic),
                                underline: (a[.underlineStyle] as? Int ?? 0) != 0 && a[.link] == nil, strike: (a[.strikethroughStyle] as? Int ?? 0) != 0,
                                link: (a[.link] as? URL)?.absoluteString ?? a[.link] as? String))
            }
            if biggest >= body * 1.25, range.length < 200, range.length > 0 { doc.blocks.append(.heading(biggest >= body * 1.7 ? 1 : 2, runs)) }
            else if !runs.isEmpty || pictures.isEmpty { doc.blocks.append(.paragraph(runs)) }
            doc.blocks += pictures
        }
        return doc
    }
}

/// Mobipocket / older Kindle books.
enum Mobi {
    static func read(_ url: URL) throws -> RichDoc {
        let d = [UInt8](try Data(contentsOf: url))
        let damaged = AppError.message("This e-book is damaged.")
        func u16(_ o: Int) throws -> Int { guard o >= 0, o + 2 <= d.count else { throw damaged }; return Int(d[o]) << 8 | Int(d[o + 1]) }
        func u32(_ o: Int) throws -> Int { try u16(o) << 16 | u16(o + 2) }
        let count = try u16(76)
        guard count > 1 else { throw damaged }
        var offsets = try (0..<count).map { try u32(78 + $0 * 8) }
        offsets.append(d.count)
        func record(_ i: Int) throws -> ArraySlice<UInt8> {
            guard i + 1 < offsets.count, offsets[i] <= offsets[i + 1], offsets[i + 1] <= d.count else { throw damaged }
            return d[offsets[i]..<offsets[i + 1]]
        }
        let h = offsets[0]
        let compression = try u16(h), textRecords = try u16(h + 8)
        if try u16(h + 12) != 0 { throw AppError.message("This book is copy-protected (DRM), so only its own reader app can open it.") }
        guard compression == 1 || compression == 2 else { throw AppError.message("This Kindle book uses a newer compression that can't be read here.") }
        let hasHeader = try record(0).count > 0x84 && u32(h + 16) == 0x4D4F4249
        let headerLength = hasHeader ? try u32(h + 20) : 0
        let utf8 = hasHeader ? try u32(h + 28) == 65001 : false
        let firstImage = hasHeader && headerLength >= 0x60 ? try u32(h + 0x6C) : 0
        let flags = hasHeader && headerLength >= 0xE4 ? try u16(h + 0xF2) : 0
        var text: [UInt8] = []
        for i in 1...max(1, min(textRecords, count - 1)) {
            var r = try record(i)
            // Trailing index data isn't text.
            for bit in 1..<16 where flags >> bit & 1 == 1 {
                var size = 0, shift = 0
                for b in r.suffix(4).reversed() { size |= Int(b & 0x7F) << shift; shift += 7; if b & 0x80 != 0 { break } }
                r = r.dropLast(min(size, r.count))
            }
            if flags & 1 == 1, let last = r.last { r = r.dropLast(min(Int(last & 3) + 1, r.count)) }
            text += compression == 1 ? Array(r) : unpack(r)
        }
        let data = utf8 ? Data(text) : Data((String(bytes: text, encoding: .windowsCP1252) ?? String(decoding: text, as: UTF8.self)).utf8)
        guard let root = XNode.parse(data, html: true) else { throw damaged }
        func fix(_ n: XNode) {
            if n.name == "img", let i = Int(n["recindex"] ?? "") { n.attributes["src"] = "record:\(i)" }
            n.children.forEach(fix)
        }
        fix(root)
        return RichDoc.html(root) { source in
            guard source.hasPrefix("record:"), let i = Int(source.dropFirst(7)), firstImage > 0 else { return nil }
            return (try? record(firstImage + i - 1)).map { Data($0) }
        }
    }

    /// PalmDOC LZ77.
    static func unpack(_ input: ArraySlice<UInt8>) -> [UInt8] {
        var out: [UInt8] = [], i = input.startIndex
        while i < input.endIndex {
            let c = input[i]
            i += 1
            switch c {
            case 1...8:
                let end = min(i + Int(c), input.endIndex)
                out += input[i..<end]
                i = end
            case 0...0x7F: out.append(c)
            case 0xC0...: out.append(0x20); out.append(c ^ 0x80)
            default:
                guard i < input.endIndex else { return out }
                let pair = Int(c) << 8 | Int(input[i])
                i += 1
                let distance = (pair >> 3) & 0x7FF, length = (pair & 7) + 3
                guard distance > 0, distance <= out.count else { continue }
                for _ in 0..<length { out.append(out[out.count - distance]) }
            }
        }
        return out
    }
}

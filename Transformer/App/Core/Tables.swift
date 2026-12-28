import Foundation

struct Sheet {
    var name: String
    var rows: [[String]]
}

/// Spreadsheets, databases and table-shaped text.
enum Tables {
    static let targets = ["xlsx", "csv", "tsv", "json", "html", "md", "xml", "yaml", "ods", "sql", "txt"]

    // MARK: Reading

    static func read(_ url: URL) throws -> [Sheet]? {
        switch url.pathExtension.lowercased() {
        case "csv", "tsv":
            let text = decodeText(try Data(contentsOf: url))
            return [Sheet(name: Paths.stem(url.lastPathComponent), rows: parseDelimited(text))]
        case "xlsx", "xlsm": return try readXLSX(url)
        case "ods": return try readODS(url)
        case "sqlite", "sqlite3", "db": return try readSQLite(url)
        default: return nil
        }
    }

    static func parseDelimited(_ text: String) -> [[String]] {
        let sample = text.prefix(4000).split(whereSeparator: \.isNewline).first ?? ""
        let delimiter = ([",", ";", "\t", "|"] as [Character]).max { a, b in
            sample.filter { $0 == a }.count < sample.filter { $0 == b }.count
        } ?? ","
        var rows: [[String]] = [], row: [String] = [], field = "", quoted = false
        var i = text.startIndex
        while i < text.endIndex {
            let c = text[i]
            i = text.index(after: i)
            if quoted {
                if c == "\"" {
                    if i < text.endIndex, text[i] == "\"" { field.append("\""); i = text.index(after: i) } else { quoted = false }
                } else { field.append(c) }
            } else if c == "\"", field.isEmpty { quoted = true }
            else if c == delimiter { row.append(field); field = "" }
            else if c.isNewline { row.append(field); rows.append(row); row = []; field = "" }
            else { field.append(c) }
        }
        if !field.isEmpty || !row.isEmpty { row.append(field); rows.append(row) }
        return rows
    }

    private static func readXLSX(_ url: URL) throws -> [Sheet] {
        let zip = try Package(url)
        guard let book = zip.xml("xl/workbook.xml") else { throw AppError.message("This spreadsheet is damaged.") }
        let shared = zip.xml("xl/sharedStrings.xml")?.all("si").map { si in
            // Phonetic guides (rPh) aren't part of the text.
            si.children.filter { $0.name != "rPh" }.map { $0.name == "t" ? $0.text : $0.all("t").map(\.text).joined() }.joined()
        } ?? []
        var targets: [String: String] = [:]
        for r in zip.xml("xl/_rels/workbook.xml.rels")?.all("Relationship") ?? [] { targets[r["Id"] ?? ""] = r["Target"] }
        let dateStyles = dateStyleIndexes(zip.xml("xl/styles.xml"))
        let date1904 = ["1", "true"].contains(book.first("workbookPr")?["date1904"] ?? "")
        return (book.first("sheets")?.all("sheet") ?? []).compactMap { sheet in
            guard let target = targets[sheet["id"] ?? ""] else { return nil }
            let path = target.hasPrefix("/") ? String(target.dropFirst()) : "xl/" + target
            guard let data = zip.xml(path)?.first("sheetData") else { return nil }
            var rows: [[String]] = []
            for row in data.all("row") {
                // Empty rows are left out of the file; keep them, within reason.
                if let n = Int(row["r"] ?? ""), n - 1 > rows.count, n - 1 - rows.count < 10_000 {
                    rows += Array(repeating: [], count: n - 1 - rows.count)
                }
                var cells: [String] = []
                for c in row.all("c") {
                    let column = columnIndex(c["r"] ?? "") ?? cells.count
                    while cells.count < column { cells.append("") }
                    let v = c.first("v")?.text ?? ""
                    switch c["t"] {
                    case "s": cells.append(Int(v).flatMap { shared.indices.contains($0) ? shared[$0] : nil } ?? "")
                    case "inlineStr": cells.append(c.first("is")?.findAll("t").map(\.text).joined() ?? "")
                    case "b": cells.append(v == "1" ? "TRUE" : "FALSE")
                    default:
                        if let style = Int(c["s"] ?? ""), dateStyles.contains(style), let n = Double(v) {
                            cells.append(formatDate(n + (date1904 ? 1462 : 0)))
                        } else { cells.append(v) }
                    }
                }
                rows.append(cells)
            }
            return Sheet(name: sheet["name"] ?? "Sheet", rows: rows)
        }
    }

    static func columnIndex(_ reference: String) -> Int? {
        let letters = reference.unicodeScalars.prefix { ("A"..."Z").contains($0) }
        guard !letters.isEmpty, letters.count <= 3 else { return nil }
        return letters.reduce(0) { $0 * 26 + Int($1.value) - 64 } - 1
    }

    static func columnName(_ index: Int) -> String {
        var n = index + 1, out = ""
        while n > 0 { out = String(UnicodeScalar(UInt8(65 + (n - 1) % 26))) + out; n = (n - 1) / 26 }
        return out
    }

    private static func dateStyleIndexes(_ styles: XNode?) -> Set<Int> {
        guard let styles else { return [] }
        var dateFormats = Set((14...22).map { $0 } + (45...47).map { $0 })
        for f in styles.first("numFmts")?.all("numFmt") ?? [] {
            var code = f["formatCode"] ?? ""
            code = code.replacingOccurrences(of: #""[^"]*"|\[[^\]]*\]|\\."#, with: "", options: .regularExpression)
            if let id = Int(f["numFmtId"] ?? ""), code.range(of: "[ymdhs]", options: [.regularExpression, .caseInsensitive]) != nil, code != "General" { dateFormats.insert(id) }
        }
        let xfs = styles.first("cellXfs")?.all("xf") ?? []
        return Set(xfs.indices.filter { dateFormats.contains(Int(xfs[$0]["numFmtId"] ?? "") ?? -1) })
    }

    private static func formatDate(_ serial: Double) -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = TimeZone(identifier: "UTC")
        let hasTime = serial != serial.rounded(.down)
        f.dateFormat = serial < 1 ? "HH:mm:ss" : hasTime ? "yyyy-MM-dd HH:mm:ss" : "yyyy-MM-dd"
        return f.string(from: Date(timeIntervalSince1970: ((serial - 25569) * 86400).rounded()))
    }

    private static func readODS(_ url: URL) throws -> [Sheet] {
        guard let content = try Package(url).xml("content.xml") else { throw AppError.message("This spreadsheet is damaged.") }
        return content.findAll("table").map { table in
            var rows: [[String]] = []
            for row in table.findAll("table-row") {
                var cells: [String] = []
                for cell in row.elements where cell.name == "table-cell" || cell.name == "covered-table-cell" {
                    let text = cell.all("p").map(\.text).joined(separator: "\n")
                    cells += Array(repeating: text, count: min(Int(cell["number-columns-repeated"] ?? "") ?? 1, text.isEmpty ? 200 : 1000))
                }
                while cells.last == "" { cells.removeLast() }
                rows += Array(repeating: cells, count: cells.isEmpty ? 1 : min(Int(row["number-rows-repeated"] ?? "") ?? 1, 1000))
            }
            while rows.last?.isEmpty == true { rows.removeLast() }
            return Sheet(name: table["name"] ?? "Sheet", rows: rows)
        }
    }

    private static func readSQLite(_ url: URL) throws -> [Sheet] {
        // SQLite may want to write next to the file (journals), so work on a copy.
        let copy = try Paths.temporary().appendingPathComponent("copy.db")
        try FileManager.default.copyItem(at: url, to: copy)
        var db: OpaquePointer?
        guard sqlite3_open_v2(copy.path, &db, SQLITE_OPEN_READWRITE, nil) == SQLITE_OK else { throw AppError.message("This database couldn't be opened.") }
        defer { sqlite3_close(db) }
        func query(_ sql: String) throws -> [[String]] {
            var statement: OpaquePointer?
            guard sqlite3_prepare_v2(db, sql, -1, &statement, nil) == SQLITE_OK else {
                throw AppError.message("This isn't a database that can be read (\(String(cString: sqlite3_errmsg(db)))).")
            }
            defer { sqlite3_finalize(statement) }
            let columns = sqlite3_column_count(statement)
            var rows = [(0..<columns).map { String(cString: sqlite3_column_name(statement, $0)) }]
            while sqlite3_step(statement) == SQLITE_ROW {
                rows.append((0..<columns).map { i in
                    if sqlite3_column_type(statement, i) == SQLITE_BLOB { return "(\(sqlite3_column_bytes(statement, i)) bytes)" }
                    return sqlite3_column_text(statement, i).map { String(cString: $0) } ?? ""
                })
            }
            return rows
        }
        let names = try query("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name").dropFirst().map { $0[0] }
        return try names.map { Sheet(name: $0, rows: try query("SELECT * FROM \"\($0.replacingOccurrences(of: "\"", with: "\"\""))\"")) }
    }

    // MARK: Writing

    /// Text formats hold one table, so a workbook with several sheets becomes several files.
    static func write(_ sheets: [Sheet], to folder: URL, name: String, ext: String) throws -> [URL] {
        guard !sheets.isEmpty else { throw AppError.message("No table was found in this file.") }
        let single = folder.appendingPathComponent("\(name).\(ext)")
        switch ext {
        case "xlsx": try writeXLSX(sheets, to: single); return [single]
        case "ods": try writeODS(sheets, to: single); return [single]
        case "json":
            let value: Any = sheets.count == 1 ? records(sheets[0]) : Dictionary(sheets.map { ($0.name, records($0) as Any) }, uniquingKeysWith: { a, _ in a })
            try JSONSerialization.data(withJSONObject: value, options: [.prettyPrinted, .withoutEscapingSlashes, .sortedKeys]).write(to: single)
            return [single]
        case "sql":
            try Data(sheets.map(sql).joined(separator: "\n").utf8).write(to: single)
            return [single]
        case "csv", "tsv", "txt":
            let delimiter = ext == "csv" ? "," : "\t"
            return try sheets.map { sheet in
                let safe = sheet.name.replacingOccurrences(of: "/", with: "-")
                let url = sheets.count == 1 ? single : folder.appendingPathComponent("\(name) - \(safe).\(ext)")
                try Data(delimited(sheet.rows, delimiter).utf8).write(to: url)
                return url
            }
        default: throw AppError.message("Tables can't become .\(ext).")
        }
    }

    static func delimited(_ rows: [[String]], _ delimiter: String) -> String {
        rows.map { row in
            row.map { cell in
                cell.contains(delimiter) || cell.contains("\"") || cell.contains(where: \.isNewline)
                    ? "\"" + cell.replacingOccurrences(of: "\"", with: "\"\"") + "\"" : cell
            }.joined(separator: delimiter)
        }.joined(separator: "\n") + "\n"
    }

    static func isNumber(_ s: String) -> Bool {
        s.range(of: #"^-?(0|[1-9]\d{0,14})(\.\d{1,15})?$"#, options: .regularExpression) != nil
    }

    /// First row as keys, one object per following row.
    static func records(_ sheet: Sheet) -> [[String: Any]] {
        guard let header = sheet.rows.first else { return [] }
        var used = Set<String>()
        let keys = header.enumerated().map { i, h -> String in
            var key = h.isEmpty ? "column\(i + 1)" : h
            while !used.insert(key).inserted { key += "_" }
            return key
        }
        return sheet.rows.dropFirst().filter { !$0.allSatisfy(\.isEmpty) }.map { row in
            var record: [String: Any] = [:]
            for (i, key) in keys.enumerated() {
                let value = i < row.count ? row[i] : ""
                record[key] = isNumber(value) ? NSDecimalNumber(string: value, locale: Locale(identifier: "en_US_POSIX")) : value
            }
            return record
        }
    }

    private static func sql(_ sheet: Sheet) -> String {
        guard let header = sheet.rows.first else { return "" }
        let quote = { (s: String) in "\"" + s.replacingOccurrences(of: "\"", with: "\"\"") + "\"" }
        let columns = header.enumerated().map { quote($1.isEmpty ? "column\($0 + 1)" : $1) }
        let table = quote(sheet.name)
        return "CREATE TABLE \(table) (\(columns.joined(separator: ", ")));\n" + sheet.rows.dropFirst().map { row in
            let values = columns.indices.map { i -> String in
                let v = i < row.count ? row[i] : ""
                return isNumber(v) ? v : "'" + v.replacingOccurrences(of: "'", with: "''") + "'"
            }
            return "INSERT INTO \(table) VALUES (\(values.joined(separator: ", ")));\n"
        }.joined()
    }

    private static func writeXLSX(_ sheets: [Sheet], to url: URL) throws {
        let head = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
        let ns = "http://schemas.openxmlformats.org/spreadsheetml/2006/main", rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        var names = Set<String>()
        var files: [(String, String)] = []
        var list = "", rels = "", types = ""
        for (i, sheet) in sheets.enumerated() {
            // Excel: at most 31 characters, none of []:*?/\, unique ignoring case.
            var name = String(sheet.name.map { "[]:*?/\\".contains($0) ? "-" : $0 }.prefix(28))
            if name.isEmpty { name = "Sheet" }
            let base = name
            var n = 2
            while !names.insert(name.lowercased()).inserted { name = "\(base) \(n)"; n += 1 }
            var body = ""
            for (r, row) in sheet.rows.enumerated() where !row.isEmpty {
                body += "<row r=\"\(r + 1)\">"
                for (c, cell) in row.enumerated() where !cell.isEmpty {
                    let ref = columnName(c) + String(r + 1)
                    body += isNumber(cell) ? "<c r=\"\(ref)\"><v>\(cell)</v></c>"
                        : "<c r=\"\(ref)\" t=\"inlineStr\"><is><t xml:space=\"preserve\">\(escapeXML(String(cell.prefix(32767))))</t></is></c>"
                }
                body += "</row>"
            }
            files.append(("xl/worksheets/sheet\(i + 1).xml", "\(head)<worksheet xmlns=\"\(ns)\"><sheetData>\(body)</sheetData></worksheet>"))
            list += "<sheet name=\"\(escapeXML(name))\" sheetId=\"\(i + 1)\" r:id=\"rId\(i + 1)\"/>"
            rels += "<Relationship Id=\"rId\(i + 1)\" Type=\"\(rel)/worksheet\" Target=\"worksheets/sheet\(i + 1).xml\"/>"
            types += "<Override PartName=\"/xl/worksheets/sheet\(i + 1).xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
        }
        let pkg = "http://schemas.openxmlformats.org/package/2006"
        files = [
            ("[Content_Types].xml", "\(head)<Types xmlns=\"\(pkg)/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>\(types)</Types>"),
            ("_rels/.rels", "\(head)<Relationships xmlns=\"\(pkg)/relationships\"><Relationship Id=\"rId1\" Type=\"\(rel)/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>"),
            ("xl/workbook.xml", "\(head)<workbook xmlns=\"\(ns)\" xmlns:r=\"\(rel)\"><sheets>\(list)</sheets></workbook>"),
            ("xl/_rels/workbook.xml.rels", "\(head)<Relationships xmlns=\"\(pkg)/relationships\">\(rels)</Relationships>"),
        ] + files
        try Archive.zip(url, entries: files.map { ($0.0, Data($0.1.utf8), false) })
    }

    private static func writeODS(_ sheets: [Sheet], to url: URL) throws {
        var body = ""
        for sheet in sheets {
            body += "<table:table table:name=\"\(escapeXML(sheet.name))\">"
            for row in sheet.rows {
                body += "<table:table-row>"
                if row.isEmpty { body += "<table:table-cell/>" }
                for cell in row {
                    let kind = isNumber(cell) ? "office:value-type=\"float\" office:value=\"\(cell)\"" : "office:value-type=\"string\""
                    body += "<table:table-cell \(kind)><text:p>\(escapeXML(cell))</text:p></table:table-cell>"
                }
                body += "</table:table-row>"
            }
            body += "</table:table>"
        }
        try OpenDocument.write(url, type: "spreadsheet", body: "<office:spreadsheet>\(body)</office:spreadsheet>")
    }
}

/// Reads members of a zip-based document (docx, xlsx, odt, epub…).
final class Package {
    let folder: URL

    init(_ url: URL) throws {
        folder = try Paths.temporary()
        try Archive.unpackDocument(url, to: folder)
    }

    func data(_ path: String) -> Data? {
        let parts = Archive.safeComponents(path)
        return parts.isEmpty ? nil : try? Data(contentsOf: parts.reduce(folder) { $0.appendingPathComponent($1) })
    }

    func xml(_ path: String) -> XNode? { data(path).flatMap { XNode.parse($0) } }
}

enum OpenDocument {
    static func write(_ url: URL, type: String, styles: String = "", body: String, media: [(String, Data)] = []) throws {
        let mime = "application/vnd.oasis.opendocument.\(type)"
        let ns = "xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\" xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\" xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\" xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\" xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\" xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\" xmlns:svg=\"urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0\" xmlns:xlink=\"http://www.w3.org/1999/xlink\""
        let head = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
        let pictures = media.map { "<manifest:file-entry manifest:full-path=\"\($0.0)\" manifest:media-type=\"image/\($0.0.hasSuffix("png") ? "png" : "jpeg")\"/>" }.joined()
        let manifest = "\(head)<manifest:manifest xmlns:manifest=\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\" manifest:version=\"1.2\"><manifest:file-entry manifest:full-path=\"/\" manifest:media-type=\"\(mime)\"/><manifest:file-entry manifest:full-path=\"content.xml\" manifest:media-type=\"text/xml\"/>\(pictures)</manifest:manifest>"
        let content = "\(head)<office:document-content \(ns) office:version=\"1.2\"><office:automatic-styles>\(styles)</office:automatic-styles><office:body>\(body)</office:body></office:document-content>"
        try Archive.zip(url, entries: [("mimetype", Data(mime.utf8), true), ("META-INF/manifest.xml", Data(manifest.utf8), false),
                                       ("content.xml", Data(content.utf8), false)] + media.map { ($0.0, $0.1, true) })
    }
}

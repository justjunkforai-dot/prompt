import Foundation
import Yams

/// JSON, YAML, XML and property lists.
enum Structured {
    static let targets = ["json", "yaml", "xml", "plist"]

    static func read(_ url: URL) throws -> Any {
        let data = try Data(contentsOf: url)
        switch url.pathExtension.lowercased() {
        case "json", "geojson":
            do { return try JSONSerialization.jsonObject(with: data, options: [.fragmentsAllowed]) }
            catch { throw AppError.message("This JSON file has a mistake in it, so it can't be converted.") }
        case "yaml", "yml":
            do { return try Yams.load(yaml: decodeText(data)) ?? NSNull() }
            catch { throw AppError.message("This YAML file has a mistake in it, so it can't be converted.") }
        case "plist":
            guard let value = try? PropertyListSerialization.propertyList(from: data, format: nil) else { throw AppError.message("This property list is damaged.") }
            return value
        default:
            guard let root = XNode.parse(data) else { throw AppError.message("This XML file is damaged.") }
            return [root.name: value(root)]
        }
    }

    private static func value(_ node: XNode) -> Any {
        let text = node.children.filter { $0.name == "#text" }.map(\.value).joined().trimmingCharacters(in: .whitespacesAndNewlines)
        if node.attributes.isEmpty && node.elements.isEmpty { return text }
        var out: [String: Any] = [:]
        for (k, v) in node.attributes { out["@" + k] = v }
        for (name, group) in Dictionary(grouping: node.elements, by: \.name) { out[name] = group.count == 1 ? value(group[0]) : group.map(value) }
        if !text.isEmpty { out["#text"] = text }
        return out
    }

    static func write(_ value: Any, to url: URL, ext: String) throws {
        let value = clean(value, forPlist: ext == "plist")
        switch ext {
        case "json": try JSONSerialization.data(withJSONObject: value, options: [.prettyPrinted, .fragmentsAllowed, .withoutEscapingSlashes, .sortedKeys]).write(to: url)
        case "yaml": try Data((yaml(value, 0).trimmingCharacters(in: .newlines) + "\n").utf8).write(to: url)
        case "plist": try PropertyListSerialization.data(fromPropertyList: value, format: .xml, options: 0).write(to: url)
        case "xml":
            // A single top-level key is the natural root element.
            if let d = value as? [String: Any], d.count == 1, let (k, v) = d.first, !(v is [Any]) { try Data((xmlHead + xml(k, v, 0)).utf8).write(to: url) }
            else { try Data((xmlHead + xml("root", value, 0)).utf8).write(to: url) }
        default: throw AppError.message("Data can't become .\(ext).")
        }
    }

    /// Makes dates, raw bytes, nulls and non-text keys fit the output format.
    private static func clean(_ value: Any, forPlist: Bool) -> Any {
        switch value {
        case let d as [AnyHashable: Any]:
            var out: [String: Any] = [:]
            for (k, v) in d where !(forPlist && v is NSNull) { out["\(k.base)"] = clean(v, forPlist: forPlist) }
            return out
        case let a as [Any]: return a.filter { !(forPlist && $0 is NSNull) }.map { clean($0, forPlist: forPlist) }
        case let d as Date: return forPlist ? d : ISO8601DateFormatter().string(from: d)
        case let d as Data: return forPlist ? d : d.base64EncodedString()
        case let n as Double where !n.isFinite: return "\(n)"
        case is String, is NSNumber: return value
        case is NSNull: return forPlist ? "" : value
        default: return "\(value)"
        }
    }

    private static func scalar(_ value: Any) -> String {
        if let n = value as? NSNumber { return CFGetTypeID(n) == CFBooleanGetTypeID() ? (n.boolValue ? "true" : "false") : n.stringValue }
        return value is NSNull ? "null" : "\(value)"
    }

    private static func quoted(_ s: String) -> String {
        let plain = s.range(of: #"^[A-Za-z_/][A-Za-z0-9_ ./@-]*$"#, options: .regularExpression) != nil && !s.hasSuffix(" ")
            && !["true", "false", "null", "yes", "no", "on", "off", "y", "n"].contains(s.lowercased())
        if plain { return s }
        // JSON strings are valid YAML.
        let data = (try? JSONSerialization.data(withJSONObject: s, options: [.fragmentsAllowed, .withoutEscapingSlashes])) ?? Data()
        return String(decoding: data, as: UTF8.self)
    }

    private static func yaml(_ value: Any, _ depth: Int) -> String {
        let pad = String(repeating: "  ", count: depth)
        switch value {
        case let d as [String: Any]:
            if d.isEmpty { return " {}\n" }
            return "\n" + d.sorted { $0.key < $1.key }.map { "\(pad)\(quoted($0.key)):" + yaml($0.value, depth + 1) }.joined()
        case let a as [Any]:
            if a.isEmpty { return " []\n" }
            return "\n" + a.map { item in
                let body = yaml(item, depth + 1)
                // "- key: value" keeps the first key on the dash line.
                guard body.hasPrefix("\n") else { return "\(pad)-\(body)" }
                return "\(pad)- " + body.dropFirst().drop { $0 == " " }
            }.joined()
        case let s as String: return " \(quoted(s))\n"
        default: return " \(scalar(value))\n"
        }
    }

    private static let xmlHead = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"

    private static func xml(_ rawName: String, _ value: Any, _ depth: Int) -> String {
        var name = String(rawName.map { $0.isLetter || $0.isNumber || "_-.".contains($0) ? $0 : "_" })
        if name.first.map({ !($0.isLetter || $0 == "_") }) ?? true { name = "_" + name }
        let pad = String(repeating: "  ", count: depth)
        switch value {
        case let d as [String: Any]:
            let attributes = d.filter { $0.key.hasPrefix("@") }.sorted { $0.key < $1.key }.map { " \($0.key.dropFirst())=\"\(escapeXML(scalar($0.value)))\"" }.joined()
            let text = d["#text"].map { escapeXML(scalar($0)) } ?? ""
            let children = d.filter { !$0.key.hasPrefix("@") && $0.key != "#text" }.sorted { $0.key < $1.key }.map { xml($0.key, $0.value, depth + 1) }.joined()
            if children.isEmpty { return "\(pad)<\(name)\(attributes)>\(text)</\(name)>\n" }
            return "\(pad)<\(name)\(attributes)>\(text)\n\(children)\(pad)</\(name)>\n"
        case let a as [Any]:
            if depth == 0 { return "<\(name)>\n" + a.map { xml("item", $0, 1) }.joined() + "</\(name)>\n" }
            return a.map { xml(name, $0, depth) }.joined()
        default: return "\(pad)<\(name)>\(escapeXML(scalar(value)))</\(name)>\n"
        }
    }

    /// A list of objects (possibly wrapped in one key) is a table.
    static func table(_ value: Any, name: String) -> Sheet? {
        var list = value as? [Any]
        var node = value
        while list == nil, let d = node as? [String: Any], d.count == 1, let inner = d.first?.value { node = inner; list = inner as? [Any] }
        if list == nil, let d = node as? [String: Any] { list = d.values.compactMap { $0 as? [Any] }.max { $0.count < $1.count } ?? [d] }
        guard let list, !list.isEmpty else { return nil }
        func cell(_ v: Any?) -> String {
            guard let v, !(v is NSNull) else { return "" }
            if v is [Any] || v is [String: Any] {
                let data = (try? JSONSerialization.data(withJSONObject: clean(v, forPlist: false), options: [.sortedKeys, .withoutEscapingSlashes])) ?? Data()
                return String(decoding: data, as: UTF8.self)
            }
            return v as? String ?? scalar(v)
        }
        if let rows = list as? [[Any]] { return Sheet(name: name, rows: rows.map { $0.map(cell) }) }
        guard let records = list as? [[String: Any]] else { return Sheet(name: name, rows: [["value"]] + list.map { [cell($0)] }) }
        var keys: [String] = []
        for r in records { for k in r.keys.sorted() where !keys.contains(k) { keys.append(k) } }
        return Sheet(name: name, rows: [keys] + records.map { r in keys.map { cell(r[$0]) } })
    }
}

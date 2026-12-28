import Foundation

/// A small tree over libxml2, used for both real XML and messy real-world HTML.
/// Names are local names: "w:p" and "p" are both "p".
final class XNode {
    let name: String  // "#text" for text
    var attributes: [String: String] = [:]
    var children: [XNode] = []
    var value = ""

    init(_ name: String) { self.name = name }

    static func parse(_ data: Data, html: Bool = false) -> XNode? {
        guard !data.isEmpty, data.count < Int(Int32.max) else { return nil }
        let doc: xmlDocPtr? = data.withUnsafeBytes { raw in
            let bytes = raw.bindMemory(to: CChar.self).baseAddress
            if html {
                let options = HTML_PARSE_RECOVER.rawValue | HTML_PARSE_NOERROR.rawValue | HTML_PARSE_NOWARNING.rawValue | HTML_PARSE_NONET.rawValue
                let encoding = String(data: data, encoding: .utf8) != nil ? "UTF-8" : nil
                return htmlReadMemory(bytes, Int32(data.count), nil, encoding, Int32(options))
            }
            let options = XML_PARSE_RECOVER.rawValue | XML_PARSE_NOERROR.rawValue | XML_PARSE_NOWARNING.rawValue | XML_PARSE_NONET.rawValue
            return xmlReadMemory(bytes, Int32(data.count), nil, nil, Int32(options))
        }
        guard let doc else { return nil }
        defer { xmlFreeDoc(doc) }
        guard let root = xmlDocGetRootElement(doc) else { return nil }
        return convert(root)
    }

    private static func convert(_ node: xmlNodePtr) -> XNode {
        let out = XNode(String(cString: node.pointee.name))
        var attribute = node.pointee.properties
        while let a = attribute {
            var text = "", child = a.pointee.children
            while let c = child {
                if let content = c.pointee.content { text += String(cString: content) }
                child = c.pointee.next
            }
            out.attributes[String(cString: a.pointee.name)] = text
            attribute = a.pointee.next
        }
        var child = node.pointee.children
        while let c = child {
            switch c.pointee.type {
            case XML_ELEMENT_NODE: out.children.append(convert(c))
            case XML_TEXT_NODE, XML_CDATA_SECTION_NODE:
                if let content = c.pointee.content {
                    let t = XNode("#text")
                    t.value = String(cString: content)
                    out.children.append(t)
                }
            default: break
            }
            child = c.pointee.next
        }
        return out
    }

    var elements: [XNode] { children.filter { $0.name != "#text" } }
    var text: String { name == "#text" ? value : children.map(\.text).joined() }
    subscript(_ attribute: String) -> String? { attributes[attribute] }
    func first(_ name: String) -> XNode? { children.first { $0.name == name } }
    func all(_ name: String) -> [XNode] { children.filter { $0.name == name } }

    func find(_ name: String) -> XNode? {
        for c in children {
            if c.name == name { return c }
            if let hit = c.find(name) { return hit }
        }
        return nil
    }

    func findAll(_ name: String) -> [XNode] {
        children.flatMap { ($0.name == name ? [$0] : []) + $0.findAll(name) }
    }
}

func escapeXML(_ s: String) -> String {
    var out = ""
    out.reserveCapacity(s.utf8.count + 16)
    for u in s.unicodeScalars {
        switch u {
        case "&": out += "&amp;"
        case "<": out += "&lt;"
        case ">": out += "&gt;"
        case "\"": out += "&quot;"
        default:
            // Control characters are illegal in XML and would make Word reject the file.
            if u.value >= 32 || u == "\t" || u == "\n" || u == "\r" { out.unicodeScalars.append(u) }
        }
    }
    return out
}

import Foundation
import Network

/// A small web server, for the user's own computer in the same Wi-Fi: it lists the app's folders, sends files and takes new ones.
/// Nobody gets to see anything without the code. Each answer closes its connection, which keeps this simple and costs nothing over such a short way.
final class WebDesk: @unchecked Sendable {
    enum Event: Sendable {
        case ready(port: UInt16), failed(String)
        /// Somebody entered the right code.
        case joined
        /// How many wrong codes are still allowed. None: it has closed for good.
        case wrongCode(left: Int)
        case moving(Move), moved(UUID)
        /// A new file is in the app.
        case arrived(URL)
    }
    /// A file on its way.
    struct Move: Identifiable, Sendable {
        let id: UUID
        let name: String
        let isComing: Bool
        /// From 0 to 1.
        var part = 0.0
    }

    static let patience = 10
    /// Changed by tests, which are in a hurry.
    var secondsPerMistake = 1.0

    let code: String
    private let root: URL
    private let tell: @Sendable (Event) -> Void
    /// Everything in here happens on this line, one thing after the other.
    private let line = DispatchQueue(label: "web-desk", autoreleaseFrequency: .workItem)
    private var listener: NWListener?
    private var visits: [ObjectIdentifier: Visit] = [:]
    /// What browsers that know the code show from then on.
    private var passes = Set<String>()
    private var mistakes = 0

    init(root: URL, code: String = String(format: "%06d", Int.random(in: 0...999_999)), tell: @escaping @Sendable (Event) -> Void) {
        (self.root, self.code, self.tell) = (root, code, tell)
    }

    /// Without a wish it takes the first of these that's free. They're short to type.
    func open(ports: [UInt16] = [8080, 8081, 8090, 0]) { line.async { self.listen(ports) } }

    func close() { line.async { self.shut() } }

    private func shut() {
        listener?.cancel()
        listener = nil
        visits.values.forEach { $0.drop() }
    }

    private func listen(_ ports: [UInt16]) {
        guard listener == nil, mistakes < Self.patience else { return }
        guard let number = ports.first else { return tell(.failed("The connection couldn't be opened. Try again in a moment.")) }
        let way = NWParameters.tcp
        way.allowLocalEndpointReuse = true
        // Only near the phone, never over mobile data.
        way.prohibitedInterfaceTypes = [.cellular]
        guard let new = try? NWListener(using: way, on: number == 0 ? .any : NWEndpoint.Port(rawValue: number) ?? .any) else { return listen(Array(ports.dropFirst())) }
        new.newConnectionHandler = { [weak self] way in self?.welcome(way) }
        new.stateUpdateHandler = { [weak self, weak new] state in
            guard let self, let new, self.listener === new else { return }
            func next() {
                // Somebody else has this port.
                self.listener = nil
                new.cancel()
                self.listen(Array(ports.dropFirst()))
            }
            switch state {
            case .ready: self.tell(.ready(port: new.port?.rawValue ?? number))
            case .failed: next()
            case .waiting(let error) where error == .posix(.EADDRINUSE): next()
            default: break
            }
        }
        listener = new
        new.start(queue: line)
    }

    private func welcome(_ way: NWConnection) {
        guard visits.count < 40 else { return way.cancel() }
        let visit = Visit(way, self)
        visits[ObjectIdentifier(visit)] = visit
        visit.start(on: line)
    }

    // MARK: What's asked for

    /// The first part of a request, up to the empty line.
    struct Request {
        let method: String
        /// Still in the browser's spelling.
        let path: String
        let fields: [String: String]

        init?(_ head: Data) {
            guard let text = String(data: head, encoding: .utf8) ?? String(data: head, encoding: .isoLatin1) else { return nil }
            var lines = text.components(separatedBy: "\r\n")
            let first = lines.removeFirst().split(separator: " ")
            guard first.count == 3, first[2].hasPrefix("HTTP/1."), first[1].hasPrefix("/") else { return nil }
            method = String(first[0])
            path = String(first[1].prefix { $0 != "?" })
            var fields: [String: String] = [:]
            for line in lines {
                guard let colon = line.firstIndex(of: ":") else { continue }
                fields[line[..<colon].lowercased()] = line[line.index(after: colon)...].trimmingCharacters(in: .whitespaces)
            }
            self.fields = fields
        }

        /// "/file/My%20Music/a.mp3" is ["file", "My Music", "a.mp3"]. Nil when something in it makes no sense.
        var parts: [String]? {
            var out: [String] = []
            for piece in path.split(separator: "/") {
                guard let part = piece.removingPercentEncoding else { return nil }
                out.append(part)
            }
            return out
        }
        var length: Int64? { fields["content-length"].flatMap { Int64($0) } }
        var pass: String? {
            let cookies = (fields["cookie"] ?? "").split(separator: ";").map { $0.trimmingCharacters(in: .whitespaces) }
            return cookies.first { $0.hasPrefix("desk=") }.map { String($0.dropFirst(5)) }
        }
    }

    /// Which bytes of a file are wanted. The last one is part of it.
    enum Stretch: Equatable { case all, part(Int64, Int64), impossible }
    static func stretch(_ range: String?, of size: Int64) -> Stretch {
        // Several parts at once may be answered with everything.
        guard let range, range.hasPrefix("bytes="), !range.contains(",") else { return .all }
        let ends = range.dropFirst(6).split(separator: "-", maxSplits: 1, omittingEmptySubsequences: false).map { $0.trimmingCharacters(in: .whitespaces) }
        guard ends.count == 2 else { return .all }
        if ends[0].isEmpty {
            guard let last = Int64(ends[1]), last >= 0 else { return .all }
            return last == 0 || size == 0 ? .impossible : .part(max(0, size - last), size - 1)
        }
        guard let from = Int64(ends[0]), from >= 0 else { return .all }
        guard from < size else { return .impossible }
        if ends[1].isEmpty { return .part(from, size - 1) }
        guard let to = Int64(ends[1]), to >= from else { return .all }
        return .part(from, min(to, size - 1))
    }

    // MARK: Where things are

    /// Whether a name may be seen from outside: nothing hidden, like what was deleted, and nothing that leads elsewhere.
    private static func isPlain(_ name: String) -> Bool { !name.isEmpty && !name.hasPrefix(".") && !name.contains("/") && !name.contains("\0") }
    /// Where iOS leaves files that other apps send. They're on their way into a folder.
    private static func isInbox(_ parts: [String]) -> Bool { parts.first == "Inbox" }

    /// Something in the app's folder, or nil.
    func place(_ parts: [String]) -> URL? {
        guard parts.allSatisfy(Self.isPlain), !Self.isInbox(parts) else { return nil }
        let url = parts.reduce(root) { $0.appendingPathComponent($1) }
        // A link could lead out of here.
        return Paths.inside(url.resolvingSymlinksInPath(), root.resolvingSymlinksInPath()) == nil ? nil : url
    }

    /// Where a file from the computer goes. Missing folders are made. Its name gets cleaned.
    func target(_ parts: [String]) -> (folder: URL, name: String)? {
        guard let last = parts.last else { return nil }
        func clean(_ name: String) -> String {
            let plain = String(String.UnicodeScalarView(name.unicodeScalars.filter { $0.value >= 32 && $0.value != 127 })).replacingOccurrences(of: "/", with: "-").trimmingCharacters(in: .whitespaces)
            return Archive.safeComponents(String(plain.drop { $0 == "." })).joined(separator: "-")
        }
        let name = clean(last), folders = parts.dropLast().map(clean)
        guard !name.isEmpty, !folders.contains(""), !Self.isInbox(Array(folders)), let folder = place(Array(folders)) else { return nil }
        guard (try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)) != nil else { return nil }
        return (folder, name)
    }

    private struct Entry: Encodable { var name: String; var kind: String; var size: Int64; var date: Double; var count: Int? }
    private struct Listing: Encodable { var items: [Entry]; var free: Int64? }

    /// What may be seen of a folder. Nil when it's gone.
    private func contents(_ folder: URL) -> [URL]? {
        let keys: [URLResourceKey] = [.fileSizeKey, .contentModificationDateKey, .isSymbolicLinkKey], isFirst = Paths.inside(folder, root) == ""
        let urls = try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: keys, options: .skipsHiddenFiles)
        return urls?.filter { !(isFirst && $0.lastPathComponent == "Inbox") && (try? $0.resourceValues(forKeys: [.isSymbolicLinkKey]))?.isSymbolicLink != true }
    }

    private func listing(_ folder: URL) -> Data? {
        guard let urls = contents(folder) else { return nil }
        let fm = FileManager.default
        let items: [Entry] = urls.map { url in
            let values = try? url.resourceValues(forKeys: [.fileSizeKey, .contentModificationDateKey]), kind = FileKind.quick(url)
            let count = kind == .folder ? (try? fm.contentsOfDirectory(atPath: url.path))?.filter { !$0.hasPrefix(".") }.count : nil
            return Entry(name: url.lastPathComponent, kind: kind.rawValue, size: Int64(values?.fileSize ?? 0), date: values?.contentModificationDate?.timeIntervalSince1970 ?? 0, count: count)
        }
        return try? JSONEncoder().encode(Listing(items: items, free: Self.free(folder)))
    }
    private static func free(_ folder: URL) -> Int64? {
        ((try? FileManager.default.attributesOfFileSystem(forPath: folder.path))?[.systemFreeSize] as? NSNumber)?.int64Value
    }

    // MARK: The code

    private enum Answer { case right(String), wrong(wait: Double), closed }
    private func check(_ entered: String) -> Answer {
        guard mistakes < Self.patience else { return .closed }
        if entered == code {
            var luck = SystemRandomNumberGenerator()
            let pass = (0..<4).map { _ in String(format: "%016llx", luck.next() as UInt64) }.joined()
            passes.insert(pass)
            tell(.joined)
            return .right(pass)
        }
        mistakes += 1
        tell(.wrongCode(left: Self.patience - mistakes))
        guard mistakes < Self.patience else { return .closed }
        return .wrong(wait: Double(mistakes) * secondsPerMistake)
    }

    // MARK: One question and its answer

    private final class Visit: @unchecked Sendable {
        private let way: NWConnection
        private let desk: WebDesk
        private var buffer = Data()
        /// Goes up whenever something moves. When it stands still for a minute, nobody's there any more.
        private var steps = 0
        private var isPacking = false
        private var isGone = false
        private var packing: Task<Void, Never>?
        /// What has to be cleaned up at the end.
        private var file: FileHandle?
        private var scratch: URL?
        private var move: Move?
        private var told = Date.distantPast

        init(_ way: NWConnection, _ desk: WebDesk) { (self.way, self.desk) = (way, desk) }

        func start(on line: DispatchQueue) {
            way.stateUpdateHandler = { [weak self] state in
                switch state {
                case .failed, .cancelled: self?.drop()
                default: break
                }
            }
            way.start(queue: line)
            watch()
            read()
        }

        private func watch() {
            let seen = steps
            desk.line.asyncAfter(deadline: .now() + 60) { [weak self] in
                guard let self, !self.isGone else { return }
                if self.steps == seen, !self.isPacking { self.drop() } else { self.watch() }
            }
        }

        /// The end, for whatever reason.
        func drop() {
            guard !isGone else { return }
            isGone = true
            packing?.cancel()
            way.stateUpdateHandler = nil
            way.cancel()
            try? file?.close()
            if let scratch { try? FileManager.default.removeItem(at: scratch) }
            if let move { desk.tell(.moved(move.id)) }
            desk.visits[ObjectIdentifier(self)] = nil
        }

        private func read() {
            way.receive(minimumIncompleteLength: 1, maximumLength: 1 << 16) { [weak self] data, _, isOver, error in
                guard let self, !self.isGone else { return }
                self.steps += 1
                if let data { self.buffer.append(data) }
                if let end = self.buffer.range(of: Data("\r\n\r\n".utf8)) {
                    let head = Data(self.buffer[..<end.lowerBound])
                    self.buffer = Data(self.buffer[end.upperBound...])
                    guard let request = Request(head) else { return self.answer(400, "This isn't a request.") }
                    self.serve(request)
                } else if self.buffer.count > 1 << 15 { self.answer(431, "Too long.") } else if isOver || error != nil { self.drop() } else { self.read() }
            }
        }

        private func serve(_ request: Request) {
            guard let parts = request.parts else { return answer(400, "This address makes no sense.") }
            let isLook = request.method == "GET" || request.method == "HEAD", isBare = request.method == "HEAD"
            let first = parts.first ?? "", rest = Array(parts.dropFirst())
            if isLook, first.isEmpty { return answer(200, type: "text/html; charset=utf-8", fields: [("Content-Security-Policy", Self.rules)], Data(WebDesk.page.utf8), isBare: isBare) }
            if request.method == "POST", first == "code" { return enter(request) }
            guard let pass = request.pass, desk.passes.contains(pass) else { return answer(401, "Enter the code first.") }
            switch (first, isLook) {
            case ("list", true):
                guard let folder = desk.place(rest), let data = desk.listing(folder) else { return answer(404, "This folder is gone.") }
                answer(200, type: "application/json", data, isBare: isBare)
            case ("file", true):
                guard let url = desk.place(rest), !rest.isEmpty, FileManager.default.fileExists(atPath: url.path), FileKind.quick(url) != .folder else { return answer(404, "This file is gone.") }
                send(url, request, isBare: isBare)
            case ("zip", true):
                guard let url = desk.place(rest), FileKind.quick(url) == .folder else { return answer(404, "This folder is gone.") }
                if isBare { answer(200, type: "application/zip", Data(), isBare: true) } else { pack(url, request) }
            case ("file", false) where request.method == "PUT" || request.method == "POST": take(rest, request)
            case ("list", _), ("file", _), ("zip", _): answer(405, "This doesn't work here.")
            default: answer(404, "There's nothing here.")
            }
        }

        /// Only what's in the page itself may run or be shown.
        private static let rules = "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; connect-src 'self'; form-action 'none'; base-uri 'none'; frame-ancestors 'none'"

        // MARK: Answers

        private func head(_ status: Int, _ type: String, _ length: Int64, _ fields: [(String, String)]) -> Data {
            let words = [200: "OK", 201: "Created", 206: "Partial Content", 400: "Bad Request", 401: "Unauthorized", 403: "Forbidden", 404: "Not Found", 405: "Method Not Allowed",
                         411: "Length Required", 416: "Range Not Satisfiable", 429: "Too Many Requests", 431: "Request Header Fields Too Large", 507: "Insufficient Storage"]
            var lines = ["HTTP/1.1 \(status) \(words[status] ?? "Error")", "Content-Type: \(type)", "Content-Length: \(length)", "Connection: close", "Cache-Control: no-store",
                         "X-Content-Type-Options: nosniff", "Referrer-Policy: no-referrer", "Cross-Origin-Resource-Policy: same-origin"]
            lines += fields.map { "\($0.0): \($0.1)" }
            return Data((lines.joined(separator: "\r\n") + "\r\n\r\n").utf8)
        }

        private func answer(_ status: Int, _ text: String) { answer(status, type: "text/plain; charset=utf-8", Data(text.utf8)) }

        private func answer(_ status: Int, type: String, fields: [(String, String)] = [], _ body: Data, isBare: Bool = false) {
            way.send(content: head(status, type, Int64(body.count), fields) + (isBare ? Data() : body), completion: .contentProcessed { [weak self] _ in self?.finish() })
        }

        /// Says that this was all. What the browser is still sending is thrown away for a moment, because closing right away could take the answer with it.
        private func finish() {
            guard !isGone else { return }
            if let move { desk.tell(.moved(move.id)) }
            move = nil
            way.send(content: nil, contentContext: .finalMessage, isComplete: true, completion: .contentProcessed { _ in })
            desk.line.asyncAfter(deadline: .now() + 5) { [weak self] in self?.drop() }
            empty()
        }
        private func empty() {
            way.receive(minimumIncompleteLength: 1, maximumLength: 1 << 18) { [weak self] _, _, isOver, error in
                guard let self, !self.isGone else { return }
                if isOver || error != nil { self.drop() } else { self.empty() }
            }
        }

        // MARK: The code

        private func enter(_ request: Request) {
            guard let length = request.length, (0...200).contains(length) else { return answer(400, "This isn't a code.") }
            guard buffer.count >= Int(length) else {
                way.receive(minimumIncompleteLength: 1, maximumLength: 200) { [weak self] data, _, _, _ in
                    guard let self, !self.isGone else { return }
                    guard let data, !data.isEmpty else { return self.drop() }
                    self.buffer.append(data)
                    self.enter(request)
                }
                return
            }
            let entered = String(decoding: buffer.prefix(Int(length)), as: UTF8.self).filter(\.isNumber)
            switch desk.check(entered) {
            case .right(let pass): answer(200, type: "application/json", fields: [("Set-Cookie", "desk=\(pass); Path=/; HttpOnly; SameSite=Strict")], Data("{}".utf8))
            // Guessing takes longer every time.
            case .wrong(let wait): desk.line.asyncAfter(deadline: .now() + wait) { [weak self] in self?.answer(403, "That code isn't right.") }
            case .closed:
                answer(429, "Too many wrong codes. Open “Send to a computer” on the iPhone again.")
                desk.line.asyncAfter(deadline: .now() + 1) { [desk] in desk.shut() }
            }
        }

        // MARK: Files going out

        private func send(_ url: URL, _ request: Request, isBare: Bool) {
            let values = try? url.resourceValues(forKeys: [.fileSizeKey, .contentModificationDateKey]), size = Int64(values?.fileSize ?? 0)
            let mark = "\"\(size)-\(Int((values?.contentModificationDate ?? .distantPast).timeIntervalSince1970))\""
            // The rest of a file is only worth something when it's still the same file.
            let isSame = request.fields["if-range"].map { $0 == mark } ?? true
            var fields = [("Accept-Ranges", "bytes"), ("ETag", mark), ("Content-Disposition", Self.disposition(url.lastPathComponent))]
            var from: Int64 = 0, count = size, status = 200
            switch WebDesk.stretch(isSame ? request.fields["range"] : nil, of: size) {
            case .all: break
            case .impossible: return answer(416, type: "text/plain; charset=utf-8", fields: [("Content-Range", "bytes */\(size)")], Data())
            case .part(let first, let last):
                (from, count, status) = (first, last - first + 1, 206)
                fields.append(("Content-Range", "bytes \(first)-\(last)/\(size)"))
            }
            // Never shown as a page of its own: a file could be one that runs.
            let start = head(status, "application/octet-stream", count, fields)
            if isBare { return way.send(content: start, completion: .contentProcessed { [weak self] _ in self?.finish() }) }
            guard let input = try? FileHandle(forReadingFrom: url), (try? input.seek(toOffset: UInt64(from))) != nil else { return answer(404, "This file is gone.") }
            file = input
            begin(url.lastPathComponent, isComing: false)
            let all = count
            way.send(content: start, completion: .contentProcessed { [weak self] error in if error == nil { self?.pump(all, of: all) } else { self?.drop() } })
        }

        private func pump(_ left: Int64, of all: Int64) {
            guard !isGone else { return }
            guard left > 0 else { return finish() }
            // Shorter than it was a moment ago: ending early is the only way to say so.
            guard let chunk = try? file?.read(upToCount: Int(min(left, 1 << 18))), !chunk.isEmpty else { return drop() }
            steps += 1
            report(Double(all - left) / Double(all))
            way.send(content: chunk, completion: .contentProcessed { [weak self] error in if error == nil { self?.pump(left - Int64(chunk.count), of: all) } else { self?.drop() } })
        }

        private static func disposition(_ name: String) -> String {
            let simple = String(name.map { $0.isASCII && ($0.isLetter || $0.isNumber || " .-_()".contains($0)) ? $0 : "_" })
            let full = name.addingPercentEncoding(withAllowedCharacters: CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789.-_")) ?? simple
            return "attachment; filename=\"\(simple)\"; filename*=UTF-8''\(full)"
        }

        /// A folder as one zip. It's made first, because the browser wants to know how large it is.
        private func pack(_ folder: URL, _ request: Request) {
            let isFirst = Paths.inside(folder, desk.root) == "", name = isFirst ? "Transformer" : folder.lastPathComponent, inner = desk.contents(folder) ?? []
            guard !inner.isEmpty else { return answer(404, "There's nothing in this folder.") }
            // Not the first folder itself: hidden things are in there.
            let wanted = isFirst ? inner : [folder]
            isPacking = true
            begin(name + ".zip", isComing: false)
            // Somebody who closes the page doesn't want it any more.
            listen()
            packing = Task.detached { [weak self] in
                let made = try? Paths.temporary()
                do {
                    guard let made else { throw AppError.message("There's no room for it.") }
                    let zip = made.appendingPathComponent(name + ".zip")
                    try await Archive.create(zip, from: wanted, format: "zip")
                    self?.packed(zip, made, request, nil)
                } catch { self?.packed(nil, made, request, error.localizedDescription) }
            }
        }
        private func listen() {
            way.receive(minimumIncompleteLength: 1, maximumLength: 1 << 10) { [weak self] _, _, isOver, error in
                guard let self, !self.isGone, self.isPacking else { return }
                if isOver || error != nil { self.drop() } else { self.listen() }
            }
        }
        private func packed(_ zip: URL?, _ made: URL?, _ request: Request, _ problem: String?) {
            desk.line.async {
                self.isPacking = false
                guard !self.isGone else { if let made { try? FileManager.default.removeItem(at: made) }; return }
                self.steps += 1
                self.scratch = made
                if let zip { self.send(zip, request, isBare: false) } else { self.answer(507, problem ?? "This folder couldn't be packed.") }
            }
        }

        // MARK: Files coming in

        private func take(_ parts: [String], _ request: Request) {
            guard request.fields["transfer-encoding"] == nil, let length = request.length, (0..<1 << 50).contains(length) else { return answer(411, "The size of the file is missing.") }
            if let free = WebDesk.free(desk.root), free < length + 100 << 20 { return answer(507, "There's not enough room on the iPhone.") }
            guard let goal = desk.target(parts) else { return answer(403, "A file can't have this name or place.") }
            guard let folder = try? Paths.temporary() else { return answer(507, "There's not enough room on the iPhone.") }
            scratch = folder
            let part = folder.appendingPathComponent("part")
            guard FileManager.default.createFile(atPath: part.path, contents: nil), let output = try? FileHandle(forWritingTo: part) else { return answer(507, "There's not enough room on the iPhone.") }
            file = output
            begin(goal.name, isComing: true)
            // Some programs ask before they send something large.
            if request.fields["expect"]?.lowercased() == "100-continue" { way.send(content: Data("HTTP/1.1 100 Continue\r\n\r\n".utf8), completion: .contentProcessed { _ in }) }
            let early = buffer
            buffer = Data()
            store(early, 0, length) { [weak self] in self?.settle(part, goal) }
        }

        /// Writes what came and waits for more, so that never more than a little of the file is in memory.
        private func store(_ data: Data, _ before: Int64, _ all: Int64, _ done: @escaping () -> Void) {
            let piece = data.prefix(Int(min(Int64(data.count), all - before))), have = before + Int64(piece.count)
            do { if !piece.isEmpty { try file?.write(contentsOf: piece) } } catch { return answer(507, "There's not enough room on the iPhone.") }
            steps += 1
            if all > 0 { report(Double(have) / Double(all)) }
            if have >= all { return done() }
            way.receive(minimumIncompleteLength: 1, maximumLength: 1 << 18) { [weak self] data, _, isOver, error in
                guard let self, !self.isGone else { return }
                // Cut off in the middle: half a file is worth nothing.
                guard let data, !data.isEmpty, error == nil, !isOver || have + Int64(data.count) >= all else { return self.drop() }
                self.store(data, have, all, done)
            }
        }

        private func settle(_ part: URL, _ goal: (folder: URL, name: String)) {
            try? file?.close()
            file = nil
            let url = Paths.unique(goal.name, in: goal.folder)
            do { try FileManager.default.moveItem(at: part, to: url) } catch { return answer(507, error.localizedDescription) }
            desk.tell(.arrived(url))
            answer(201, type: "application/json", (try? JSONEncoder().encode(["name": url.lastPathComponent])) ?? Data())
        }

        // MARK: Telling the phone's screen

        private func begin(_ name: String, isComing: Bool) {
            // A zip has been announced already when it's sent.
            if move == nil { move = Move(id: UUID(), name: name, isComing: isComing) }
            told = .distantPast
            report(0)
        }
        private func report(_ part: Double) {
            guard Date().timeIntervalSince(told) > 0.2, move != nil else { return }
            told = Date()
            move?.part = part
            if let move { desk.tell(.moving(move)) }
        }
    }
}

// MARK: Where it can be found

extension WebDesk {
    /// The phone's address in the Wi-Fi, or in the network it makes itself as a hotspot.
    static func address() -> String? {
        var list: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&list) == 0 else { return nil }
        defer { freeifaddrs(list) }
        var found: [String: String] = [:], next = list
        while let one = next {
            next = one.pointee.ifa_next
            guard let address = one.pointee.ifa_addr, Int32(address.pointee.sa_family) == AF_INET else { continue }
            var name = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            guard getnameinfo(address, socklen_t(MemoryLayout<sockaddr_in>.size), &name, socklen_t(name.count), nil, 0, NI_NUMERICHOST) == 0 else { continue }
            found[String(cString: one.pointee.ifa_name)] = String(cString: name)
        }
        // A 169.254 address is what's left when there's no network after all.
        let good = found.filter { !$0.value.hasPrefix("169.254.") }
        return good["en0"] ?? good.filter { $0.key.hasPrefix("bridge") || $0.key.hasPrefix("en") }.sorted { $0.key < $1.key }.first?.value
    }
}

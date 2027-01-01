import CryptoKit
import Foundation
import Network

/// What the widgets show. The app writes it down whenever something changes; the widgets only read it.
struct Board: Codable, Equatable {
    struct Song: Codable, Equatable, Identifiable {
        var id: String
        var title: String
        var artist: String
        /// A small square picture.
        var cover: Data?
        /// The cover's colour: red, green, blue.
        var tint: [Double] = [0.24, 0.26, 0.32]
    }
    struct Now: Codable, Equatable {
        var song: Song
        /// What the user wants.
        var isPlaying: Bool
        /// Something is really heard, so time goes on.
        var isMoving: Bool
        var isLiked: Bool
        var time: Double
        /// Nought for radio stations.
        var length: Double
        /// When the song began and will end, if nothing happens in between.
        var began: Date?
        var ends: Date?
    }
    struct Mix: Codable, Equatable, Identifiable {
        var id: String
        var title: String
        var detail: String
        var symbol: String
        var covers: [Song]
        /// Whether a tap can play it. Albums are looked at first.
        var plays: Bool
    }

    var date = Date()
    var now: Now?
    var next: [Song] = []
    var mixes: [Mix] = []
    var fresh: [Song] = []
    /// New songs since the user last looked.
    var unseen = 0
    /// The buttons that have something to play.
    var ready: [String] = []
    var haptics = false
    /// The record turns in small steps. For an iOS in which it stands still otherwise. Older boards don't say anything about it.
    var inSteps: Bool?

    /// Nothing happened between the two except that time went by.
    func says(theSameAs other: Board) -> Bool {
        var mine = self
        mine.date = other.date
        if let a = mine.now, let b = other.now, a.isMoving, b.isMoving, let began = a.began, let before = b.began, abs(began.timeIntervalSince(before)) < 2 {
            mine.now?.time = b.time
            mine.now?.began = b.began
            mine.now?.ends = b.ends
        }
        return mine == other
    }

    /// The app doesn't answer, so it isn't running, and then there's no music either.
    func asleep() -> Board {
        var board = self
        guard var now = board.now else { return board }
        if now.isMoving, let began = now.began { now.time = min(now.length, max(0, Date().timeIntervalSince(began))) }
        (now.isPlaying, now.isMoving, now.began, now.ends) = (false, false, nil, nil)
        board.now = now
        return board
    }

    func packed() -> Data? {
        let writer = PropertyListEncoder()
        writer.outputFormat = .binary
        return try? writer.encode(self)
    }
    static func unpack(_ data: Data?) -> Board? { data.flatMap { try? PropertyListDecoder().decode(Board.self, from: $0) } }
}

extension Board {
    /// For the place where widgets are chosen, before anything was ever played.
    static let sample: Board = {
        func song(_ id: Int, _ title: String, _ artist: String, _ tint: [Double]) -> Song { Song(id: "\(id)", title: title, artist: artist, tint: tint) }
        let songs = [song(1, "Harbour Lights", "Mila Storm", [0.10, 0.42, 0.60]), song(2, "Morning Light", "Paper Boats", [0.86, 0.42, 0.34]), song(3, "Night Train", "The Long Way Home", [0.42, 0.20, 0.62]),
                     song(4, "Slow Summer", "Juno Park", [0.78, 0.60, 0.26]), song(5, "Glass City", "North & Vale", [0.22, 0.52, 0.46]), song(6, "Paper Moon", "Elio", [0.56, 0.24, 0.38])]
        var board = Board()
        board.now = Now(song: songs[0], isPlaying: true, isMoving: false, isLiked: true, time: 74, length: 201)
        board.next = Array(songs[1...4])
        board.mixes = [("mix-1", "Daily Mix 1", "square.stack.3d.up", 0), ("weekly", "Discover Weekly", "sparkles", 2), ("fresh", "Just Out", "bolt.fill", 1), ("mix-2", "Daily Mix 2", "square.stack.3d.up", 3)].map { id, title, symbol, first in
            Mix(id: id, title: title, detail: "", symbol: symbol, covers: (0..<3).map { songs[(first + $0) % songs.count] }, plays: true)
        }
        board.fresh = songs
        board.unseen = 3
        board.ready = Quick.allCases.map(\.rawValue)
        return board
    }()
}

/// How the board gets from the app to the widgets, which iOS keeps in separate rooms.
/// Usually there's a folder both can open. Tools that install apps with a free Apple ID may leave it out; then the app hands the
/// board over by itself, inside the phone and encrypted, whenever it runs. That's enough: only the app changes what's on it.
enum Mailbox {
    static let usual = "group.com.transformer.anyformat"
    static let ports: [UInt16] = [47813, 47829, 47841]

    /// What this app may do, from the paper it was installed with. The name of the folder is often changed on the way.
    static func permit(in paper: Data) -> [String: Any] {
        guard let from = paper.range(of: Data("<?xml".utf8)), let to = paper.range(of: Data("</plist>".utf8), in: from.lowerBound..<paper.endIndex) else { return [:] }
        let list = try? PropertyListSerialization.propertyList(from: paper.subdata(in: from.lowerBound..<to.upperBound), format: nil)
        return list as? [String: Any] ?? [:]
    }
    static func groups(_ permit: [String: Any]) -> [String] {
        let rights = permit["Entitlements"] as? [String: Any], all = (rights?["com.apple.security.application-groups"] as? [String] ?? []).sorted()
        let ours = all.filter { $0.contains("com.transformer.anyformat") }
        return ours + all.filter { !ours.contains($0) && !$0.contains("*") } + [usual]
    }
    private static let permit: [String: Any] = Bundle.main.url(forResource: "embedded", withExtension: "mobileprovision").flatMap { try? Data(contentsOf: $0) }.map(permit(in:)) ?? [:]

    /// The folder both can open.
    static let folder: URL? = {
        for group in groups(permit) {
            guard let url = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: group)?.appendingPathComponent("widgets", isDirectory: true) else { continue }
            if (try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)) != nil { return url }
        }
        return nil
    }()
    private static var shared: URL? { folder?.appendingPathComponent("board.plist") }
    /// What a widget saw last. It has to be able to draw itself while the app is closed.
    private static let own = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("board-seen.plist")

    static func write(_ data: Data) {
        guard let shared else { return }
        try? data.write(to: shared, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }

    /// The newest there is, for the widgets.
    static func latest() async -> Board? {
        if let shared, let board = Board.unpack(try? Data(contentsOf: shared)) { return board }
        if let data = await ask(), let board = Board.unpack(data) {
            try? data.write(to: own, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            return board
        }
        return Board.unpack(try? Data(contentsOf: own))?.asleep()
    }

    // MARK: From hand to hand

    /// Other apps can knock on the same door. They get something they can't read.
    private static let key: SymmetricKey = {
        let team = (permit["TeamIdentifier"] as? [String])?.first ?? "nobody"
        return SymmetricKey(data: SHA256.hash(data: Data("transformer widgets \(team)".utf8)))
    }()
    static func seal(_ data: Data) -> Data? { try? AES.GCM.seal(data, using: key).combined }
    static func open(_ data: Data) -> Data? { (try? AES.GCM.SealedBox(combined: data)).flatMap { try? AES.GCM.open($0, using: key) } }

    static func ask() async -> Data? {
        for port in ports {
            let packet: Data? = await withCheckedContinuation { done in Caller(port) { done.resume(returning: $0) }.start() }
            if let packet, let data = open(packet) { return data }
        }
        return nil
    }

    /// One call to the app: it answers with the whole board and hangs up.
    private final class Caller: @unchecked Sendable {
        private let line = DispatchQueue(label: "mailbox"), connection: NWConnection
        private var got = Data(), done: ((Data?) -> Void)?

        init(_ port: UInt16, _ done: @escaping (Data?) -> Void) {
            connection = NWConnection(host: "127.0.0.1", port: NWEndpoint.Port(rawValue: port) ?? .any, using: .tcp)
            self.done = done
        }
        func start() {
            // It holds on to itself until it's done.
            connection.stateUpdateHandler = { state in
                switch state {
                case .ready: self.read()
                case .waiting, .failed: self.finish(nil)  // nobody is there
                default: break
                }
            }
            connection.start(queue: line)
            line.asyncAfter(deadline: .now() + 2) { self.finish(nil) }
        }
        private func read() {
            connection.receive(minimumIncompleteLength: 1, maximumLength: 1 << 20) { data, _, isComplete, error in
                if let data { self.got.append(data) }
                if isComplete { self.finish(self.got) } else if error != nil { self.finish(nil) } else { self.read() }
            }
        }
        private func finish(_ data: Data?) {
            guard let done else { return }
            self.done = nil
            connection.stateUpdateHandler = nil
            connection.cancel()
            done(data)
        }
    }
}

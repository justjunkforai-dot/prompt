import Foundation

/// What was deleted in the last 30 days. It lies in a hidden folder next to the user's files, so putting something away
/// or getting it back only changes its address and takes no time.
struct Trash: Sendable {
    struct Item: Codable, Identifiable, Hashable {
        /// Also the name of the folder it lies in, because two things in here can have the same name.
        var id: String
        var name: String
        /// Where it was, seen from the first folder. That one is "".
        var folder: String
        var date: Date
        /// What the music library knew about the songs in it.
        var songs: Data?
        var path: String { folder.isEmpty ? name : folder + "/" + name }
    }

    static let days = 30
    static let shared = Trash(documents: Paths.documents)
    /// The list is read, changed and written again, and cleaning up happens on the side.
    private static let lock = NSLock()

    let documents: URL
    var home: URL { documents.appendingPathComponent(".trash", isDirectory: true) }
    private var index: URL { home.appendingPathComponent("index.json") }
    private func place(_ id: String) -> URL { home.appendingPathComponent(id, isDirectory: true) }
    func file(_ item: Item) -> URL { place(item.id).appendingPathComponent(item.name) }

    /// The newest first.
    func items() -> [Item] {
        guard let data = try? Data(contentsOf: index), let all = try? JSONDecoder().decode([Item].self, from: data) else { return [] }
        return all.filter { FileManager.default.fileExists(atPath: file($0).path) }.sorted { $0.date > $1.date }
    }
    private func save(_ items: [Item]) { try? JSONEncoder().encode(items).write(to: index, options: .atomic) }

    /// Days until it's gone for good.
    static func left(_ item: Item, now: Date = Date()) -> Int { max(0, days - Int(now.timeIntervalSince(item.date) / 86400)) }

    @discardableResult
    func put(_ url: URL, songs: Data? = nil, now: Date = Date()) throws -> Item {
        Self.lock.lock()
        defer { Self.lock.unlock() }
        let fm = FileManager.default, folder = Paths.inside(url.deletingLastPathComponent(), documents) ?? ""
        let item = Item(id: UUID().uuidString, name: url.lastPathComponent, folder: folder, date: now, songs: songs)
        try fm.createDirectory(at: place(item.id), withIntermediateDirectories: true)
        do { try fm.moveItem(at: url, to: file(item)) } catch { try? fm.removeItem(at: place(item.id)); throw error }
        save([item] + items())
        return item
    }

    /// Back to where it was. The folder is made again if it's gone.
    @discardableResult
    func restore(_ item: Item) throws -> URL {
        Self.lock.lock()
        defer { Self.lock.unlock() }
        let fm = FileManager.default
        var folder = documents
        if !item.folder.isEmpty {
            let old = documents.appendingPathComponent(item.folder, isDirectory: true)
            // By now a file can have the folder's name. Then it goes to the top.
            do { try fm.createDirectory(at: old, withIntermediateDirectories: true); folder = old } catch {}
        }
        let target = Paths.unique(item.name, in: folder)
        try fm.moveItem(at: file(item), to: target)
        drop([item])
        try? fm.removeItem(at: place(item.id))
        return target
    }

    /// For good. With big folders this takes a moment.
    func remove(_ gone: [Item]) {
        Self.lock.lock()
        drop(gone)
        Self.lock.unlock()
        for item in gone { try? FileManager.default.removeItem(at: place(item.id)) }
    }

    /// Takes them off the list.
    private func drop(_ gone: [Item]) {
        let ids = Set(gone.map(\.id))
        save(items().filter { !ids.contains($0.id) })
    }

    /// At launch: what's older than 30 days goes for good. What isn't on the list, because the app was stopped in between, gets onto it.
    func clean(now: Date = Date()) {
        Self.lock.lock()
        let fm = FileManager.default, places = (try? fm.contentsOfDirectory(atPath: home.path)) ?? []
        var all = items()
        let known = Set(all.map(\.id))
        for id in places where id != "index.json" && !known.contains(id) {
            if let name = (try? fm.contentsOfDirectory(atPath: place(id).path))?.first { all.append(Item(id: id, name: name, folder: "", date: now)) } else { try? fm.removeItem(at: place(id)) }
        }
        if all.count != known.count { save(all) }
        Self.lock.unlock()
        let old = all.filter { now.timeIntervalSince($0.date) > Double(Self.days) * 86400 }
        if !old.isEmpty { remove(old) }
    }
}

import Combine
import Foundation
import SwiftUI

/// What the user keeps: likes, playlists, history, downloads. One small file in Application Support.
@MainActor
final class MusicStore: ObservableObject {
    static let shared = MusicStore()

    struct Playlist: Codable, Identifiable, Hashable {
        var id = UUID()
        var name: String
        var tunes: [Tune] = []
    }

    struct Download: Codable {
        var tune: Tune
        /// Relative to Documents: the app's folder moves with every update.
        var path: String
        var format: String?
        /// What was asked for: original, mp3, m4a or mp4.
        var kind: String?
        var date = Date()
        var url: URL { Paths.documents.appendingPathComponent(path) }
    }

    struct Contents: Codable {
        var liked: [Tune] = []
        var playlists: [Playlist] = []
        var recent: [Tune] = []
        /// Saved albums, artists, playlists and stations.
        var saved: [Tune] = []
        var searches: [String] = []
        var plays: [String: Int] = [:]
        var downloads: [String: Download] = [:]
        /// Only in backups; it has its own file.
        var taste: Taste?

        init() {}
        /// Reads what's there, so a file from an older or newer version still opens.
        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            liked = try c.decodeIfPresent([Tune].self, forKey: .liked) ?? []
            playlists = try c.decodeIfPresent([Playlist].self, forKey: .playlists) ?? []
            recent = try c.decodeIfPresent([Tune].self, forKey: .recent) ?? []
            saved = try c.decodeIfPresent([Tune].self, forKey: .saved) ?? []
            searches = try c.decodeIfPresent([String].self, forKey: .searches) ?? []
            plays = try c.decodeIfPresent([String: Int].self, forKey: .plays) ?? [:]
            downloads = try c.decodeIfPresent([String: Download].self, forKey: .downloads) ?? [:]
            taste = try c.decodeIfPresent(Taste.self, forKey: .taste)
        }
    }

    @Published private(set) var all = Contents() { didSet { saveSoon() } }
    private var saving: Task<Void, Never>?
    private static let file = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("music.json")

    private init() {
        if let found = Self.read(Contents.self, Self.file) { all = found }
    }

    /// What was saved in a file. Something that can't be read is put aside, so that nothing writes over it.
    static func read<T: Decodable>(_ type: T.Type, _ file: URL) -> T? {
        guard let data = try? Data(contentsOf: file) else { return nil }
        if let found = try? JSONDecoder().decode(type, from: data) { return found }
        let name = file.deletingPathExtension().lastPathComponent + "-unreadable-\(Int(Date().timeIntervalSince1970)).json"
        try? FileManager.default.moveItem(at: file, to: file.deletingLastPathComponent().appendingPathComponent(name))
        return nil
    }

    private func saveSoon() {
        saving?.cancel()
        saving = Task {
            try? await Task.sleep(nanoseconds: 400_000_000)
            if !Task.isCancelled { save() }
        }
    }

    func save() {
        guard let data = try? JSONEncoder().encode(all) else { return }
        try? FileManager.default.createDirectory(at: Self.file.deletingLastPathComponent(), withIntermediateDirectories: true)
        // Playing goes on while the phone is locked, so the file has to stay reachable.
        try? data.write(to: Self.file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }

    // MARK: Likes and saved things

    func likes(_ tune: Tune) -> Bool { all.liked.contains { $0.id == tune.id } }
    func toggleLike(_ tune: Tune) {
        let on = !likes(tune)
        if on { wantAgain([tune]); all.liked.insert(tune, at: 0) } else { all.liked.removeAll { $0.id == tune.id } }
        likeChanged?(tune, on)
    }
    /// Tells the queue, which picks songs by what's liked.
    var likeChanged: ((Tune, Bool) -> Void)?
    func unlike(at places: IndexSet) { all.liked.remove(atOffsets: places) }

    func keeps(_ tune: Tune) -> Bool { all.saved.contains { $0.id == tune.id } }
    func toggleSaved(_ tune: Tune) {
        if keeps(tune) { all.saved.removeAll { $0.id == tune.id } } else { all.saved.insert(tune, at: 0) }
    }

    // MARK: Playlists

    @discardableResult func makePlaylist(_ name: String, _ tunes: [Tune] = []) -> Playlist {
        let clean = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let new = Playlist(name: clean.isEmpty ? "New playlist" : clean, tunes: tunes)
        all.playlists.insert(new, at: 0)
        return new
    }
    func playlist(_ id: UUID) -> Playlist? { all.playlists.first { $0.id == id } }
    func change(_ id: UUID, _ edit: (inout Playlist) -> Void) {
        if let i = all.playlists.firstIndex(where: { $0.id == id }) { edit(&all.playlists[i]) }
    }
    /// Returns how many were new.
    @discardableResult func add(_ tunes: [Tune], to id: UUID) -> Int {
        var added = 0
        wantAgain(tunes)
        change(id) { list in
            for tune in tunes where !list.tunes.contains(where: { $0.id == tune.id }) { list.tunes.append(tune); added += 1 }
        }
        return added
    }
    func deletePlaylist(_ id: UUID) { all.playlists.removeAll { $0.id == id } }

    /// An imported name turned out to be this song. Remembered, so that it's only looked up once.
    func found(_ tune: Tune, for name: Tune) {
        guard name.source == "match" else { return }
        func swap(_ tunes: inout [Tune]) { for i in tunes.indices where tunes[i].id == name.id { tunes[i] = tune } }
        var next = all
        swap(&next.liked); swap(&next.recent)
        for i in next.playlists.indices { swap(&next.playlists[i].tunes) }
        all = next
    }

    // MARK: Brought along from other apps

    /// Names that turned out to be these songs, by the name's id.
    func found(_ songs: [String: Tune]) {
        guard !songs.isEmpty else { return }
        func swap(_ tunes: inout [Tune]) {
            guard tunes.contains(where: { songs[$0.id] != nil }) else { return }
            var seen = Set<String>()  // two names can stand for the same song
            tunes = tunes.map { songs[$0.id] ?? $0 }.filter { seen.insert($0.id).inserted }
        }
        var next = all
        swap(&next.liked); swap(&next.saved); swap(&next.recent)
        for i in next.playlists.indices { swap(&next.playlists[i].tunes) }
        all = next
    }
    /// Both go behind what's already there.
    func like(_ tunes: [Tune]) { let mine = Set(all.liked.map(\.id)); all.liked += tunes.filter { !mine.contains($0.id) } }
    func keep(_ tunes: [Tune]) { let mine = Set(all.saved.map(\.id)); all.saved += tunes.filter { !mine.contains($0.id) } }
    /// Takes names out of everything.
    func forget(_ names: Set<String>) {
        var next = all
        next.liked.removeAll { names.contains($0.id) }
        next.saved.removeAll { names.contains($0.id) }
        for i in next.playlists.indices { next.playlists[i].tunes.removeAll { names.contains($0.id) } }
        all = next
    }
    /// Everything that's only known by name so far.
    var names: [Tune] {
        var seen = Set<String>()
        return (all.playlists.flatMap(\.tunes) + all.liked + all.saved).filter { $0.source == "match" && seen.insert($0.id).inserted }
    }

    // MARK: History

    func played(_ tune: Tune) {
        var next = all
        next.recent.removeAll { $0.id == tune.id }
        next.recent.insert(tune, at: 0)
        if next.recent.count > 300 { next.recent.removeLast(next.recent.count - 300) }
        next.plays[tune.id, default: 0] += 1
        all = next
    }
    var mostPlayed: [Tune] {
        let known = Dictionary((all.recent + all.liked + all.playlists.flatMap(\.tunes)).map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        return all.plays.filter { $0.value > 1 }.sorted { ($0.value, $0.key) > ($1.value, $1.key) }.prefix(100).compactMap { known[$0.key] }
    }
    func forgetHistory() { all.recent = []; all.plays = [:] }

    func searched(_ text: String) {
        var next = all.searches.filter { $0.caseInsensitiveCompare(text) != .orderedSame }
        next.insert(text, at: 0)
        all.searches = Array(next.prefix(20))
    }
    func forgetSearch(_ text: String?) { if let text { all.searches.removeAll { $0 == text } } else { all.searches = [] } }

    // MARK: Downloads

    func downloaded(_ tune: Tune, to url: URL, format: String?, kind: SongFormat) {
        guard let path = Self.inside(url) else { return }
        // The better sound stays the one that's played.
        if kind == .mp4, file(of: tune) != nil { return }
        removed.remove(tune.id)
        all.downloads[tune.id] = Download(tune: tune, path: path, format: format, kind: kind.rawValue)
    }

    /// Where a file is in the app's own folder. That folder itself moves with every update.
    private static func inside(_ url: URL) -> String? {
        // The same place has two names, and which one comes depends on whether there's still something there.
        func plain(_ url: URL) -> String { let path = url.standardizedFileURL.path; return path.hasPrefix("/private/") ? String(path.dropFirst(8)) : path }
        let home = plain(Paths.documents) + "/", path = plain(url)
        return path.hasPrefix(home) ? String(path.dropFirst(home.count)) : nil
    }
    func downloads(at url: URL) -> [String: Download] {
        guard let path = Self.inside(url) else { return [:] }
        return all.downloads.filter { $0.value.path == path || $0.value.path.hasPrefix(path + "/") }
    }

    /// Songs the user deleted from the phone. Lists that are kept on it leave them out from then on.
    private(set) var removed: Set<String> {
        get { Set(UserDefaults.standard.stringArray(forKey: "removed-downloads") ?? []) }
        set { UserDefaults.standard.set(newValue.sorted(), forKey: "removed-downloads") }
    }
    func wantAgain(_ tunes: [Tune]) { removed.subtract(tunes.map(\.id)) }

    /// A file or a folder got another name or place in this app.
    func moved(_ old: URL, to new: URL) {
        let mine = downloads(at: old)
        guard !mine.isEmpty, let from = Self.inside(old), let to = Self.inside(new) else { return }
        var next = all.downloads
        for (id, download) in mine { next[id]?.path = to + download.path.dropFirst(from.count) }
        all.downloads = next
    }
    /// A file or a folder was deleted in this app.
    func deleted(_ url: URL) {
        let mine = downloads(at: url)
        guard !mine.isEmpty else { return }
        removed.formUnion(mine.keys)
        all.downloads = all.downloads.filter { mine[$0.key] == nil }
    }

    /// What was deleted comes back, maybe under another name. `old` is where it was, seen from the app's folder.
    func restored(_ mine: [String: Download], from old: String, to new: URL) {
        guard !mine.isEmpty, let to = Self.inside(new) else { return }
        var next = all.downloads
        for (id, download) in mine {
            // It may have been saved again in the meantime.
            if let other = next[id], FileManager.default.fileExists(atPath: other.url.path) { continue }
            next[id] = download
            next[id]?.path = to + download.path.dropFirst(old.count)
        }
        all.downloads = next
        removed.subtract(mine.keys)
    }
    /// A file or a folder went into the private folder. Nothing in here may tell any more that it was played.
    func forget(_ url: URL) {
        guard let path = Self.inside(url) else { return }
        func isIt(_ tune: Tune) -> Bool { tune.source == "file" && (tune.key == path || tune.key.hasPrefix(path + "/")) }
        var next = all
        next.recent.removeAll(where: isIt)
        next.liked.removeAll(where: isIt)
        for i in next.playlists.indices { next.playlists[i].tunes.removeAll(where: isIt) }
        all = next
        ForYou.shared.forget(where: isIt)
        let player = Player.shared, ahead = player.comingUp.indices.filter { isIt(player.comingUp[$0].tune) }
        if !ahead.isEmpty { player.remove(IndexSet(ahead)) }
        if player.queue.contains(where: { isIt($0.tune) }) { player.close() }
    }

    /// The saved file, if the user hasn't moved or deleted it since.
    func file(of tune: Tune) -> Download? {
        guard let download = all.downloads[tune.id], FileManager.default.fileExists(atPath: download.url.path) else { return nil }
        return download
    }
    /// One for each file, also when a song goes by two names.
    var downloads: [Tune] {
        var seen = Set<String>()
        return all.downloads.values.filter { FileManager.default.fileExists(atPath: $0.url.path) }.sorted { $0.date > $1.date }.filter { seen.insert($0.path).inserted }.map(\.tune)
    }
    /// All the names saved songs go by.
    var downloadNames: Set<String> { Set(all.downloads.filter { FileManager.default.fileExists(atPath: $0.value.url.path) }.keys) }
    func removeDownload(_ tune: Tune) throws {
        guard let download = all.downloads[tune.id] else { return }
        if FileManager.default.fileExists(atPath: download.url.path) { try FileManager.default.removeItem(at: download.url) }
        deleted(download.url)
        if all.downloads[tune.id] != nil { all.downloads[tune.id] = nil }
    }

    // MARK: Backup

    func backup() throws -> URL {
        let url = try Paths.temporary().appendingPathComponent("Transformer music \(Date().formatted(.iso8601.year().month().day())).json")
        var everything = all
        everything.taste = ForYou.shared.taste
        try JSONEncoder().encode(everything).write(to: url)
        return url
    }

    /// Adds what's in a backup to what's here. Nothing gets lost.
    func restore(_ url: URL) throws {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        guard let old = try? JSONDecoder().decode(Contents.self, from: Data(contentsOf: url)), !(old.liked.isEmpty && old.playlists.isEmpty && old.saved.isEmpty && old.recent.isEmpty) else {
            throw AppError.message("This isn't a music backup from Transformer.")
        }
        func merged(_ mine: [Tune], _ theirs: [Tune]) -> [Tune] { mine + theirs.filter { t in !mine.contains { $0.id == t.id } } }
        var next = all
        next.liked = merged(next.liked, old.liked)
        next.saved = merged(next.saved, old.saved)
        next.recent = merged(next.recent, old.recent)
        next.plays.merge(old.plays) { max($0, $1) }
        next.downloads.merge(old.downloads) { mine, _ in mine }
        for list in old.playlists {
            if let i = next.playlists.firstIndex(where: { $0.id == list.id }) { next.playlists[i].tunes = merged(next.playlists[i].tunes, list.tunes) } else { next.playlists.append(list) }
        }
        all = next
        if let taste = old.taste { ForYou.shared.merge(taste) }
    }
}

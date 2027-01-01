import Combine
import Foundation
import SwiftUI

/// Puts back what was just taken away.
struct Undo { let act: () -> Void }

/// Writes down what has to last. Turning a big library into a file takes a moment, and that mustn't be felt right when a song starts.
enum Scribe {
    /// One thing after the other, so that nothing older is ever written over something newer.
    private static let line = DispatchQueue(label: "scribe", qos: .utility)

    static func write<T: Encodable>(_ what: T, to file: URL) { line.async { put(what, file) } }
    /// Waits until it's there. Says whether it worked.
    @discardableResult static func writeNow<T: Encodable>(_ what: T, to file: URL) -> Bool { line.sync { put(what, file) } }

    @discardableResult private static func put<T: Encodable>(_ what: T, _ file: URL) -> Bool {
        guard let data = try? JSONEncoder().encode(what) else { return false }
        try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        // Playing goes on while the phone is locked, so the file has to stay reachable.
        return (try? data.write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])) != nil
    }
}

/// What the user keeps: likes, playlists, history, downloads. One small file in Application Support.
@MainActor
final class MusicStore: ObservableObject {
    static let shared = MusicStore()

    struct Playlist: Codable, Identifiable, Hashable {
        var id = UUID()
        var name: String
        var tunes: [Tune] = []
        /// The user's own cover, by its name in `Beside`. Without one, the covers of the songs are shown.
        var picture: String?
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
        /// When songs came into the library.
        var added: [String: Date] = [:]
        /// Only in backups; these have their own files.
        var taste: Taste?
        var pictures: [String: Data]?

        init() {}
        /// Reads what's there, so a file from an older or newer version still opens.
        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            liked = try c.decodeIfPresent([Tune].self, forKey: .liked) ?? []
            playlists = try c.decodeIfPresent([Playlist].self, forKey: .playlists) ?? []
            // Lists that were brought along could have a song twice.
            for i in playlists.indices { playlists[i].tunes = MusicStore.once(playlists[i].tunes) }
            recent = try c.decodeIfPresent([Tune].self, forKey: .recent) ?? []
            saved = try c.decodeIfPresent([Tune].self, forKey: .saved) ?? []
            searches = try c.decodeIfPresent([String].self, forKey: .searches) ?? []
            plays = try c.decodeIfPresent([String: Int].self, forKey: .plays) ?? [:]
            downloads = try c.decodeIfPresent([String: Download].self, forKey: .downloads) ?? [:]
            added = try c.decodeIfPresent([String: Date].self, forKey: .added) ?? [:]
            taste = try c.decodeIfPresent(Taste.self, forKey: .taste)
            pictures = try c.decodeIfPresent([String: Data].self, forKey: .pictures)
        }
    }

    @Published private(set) var all = Contents() { didSet { saveSoon() } }
    private var saving: Task<Void, Never>?
    private static let file = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("music.json")

    private init() {
        if let found = Self.read(Contents.self, Self.file) { all = found }
        bringBack(Self.file)
    }

    /// What was saved in a file. Something that can't be read is put aside, so that nothing writes over it.
    static func read<T: Decodable>(_ type: T.Type, _ file: URL) -> T? {
        // A file that's there but can't be read isn't the same as none: what's in it would be written over.
        guard FileManager.default.fileExists(atPath: file.path) else { return nil }
        if let data = try? Data(contentsOf: file), let found = try? JSONDecoder().decode(type, from: data) { return found }
        let name = file.deletingPathExtension().lastPathComponent + "-unreadable-\(Int(Date().timeIntervalSince1970)).json"
        try? FileManager.default.moveItem(at: file, to: file.deletingLastPathComponent().appendingPathComponent(name))
        return nil
    }

    /// What was put aside another time and can be read now is added to what's here. The rest stays where it is.
    func bringBack(_ file: URL) {
        let folder = file.deletingLastPathComponent(), name = file.deletingPathExtension().lastPathComponent + "-unreadable-"
        let aside = (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? []
        for old in aside where old.lastPathComponent.hasPrefix(name) {
            if (try? restore(old)) != nil, save() { try? FileManager.default.removeItem(at: old) }
        }
    }

    private func saveSoon() {
        saving?.cancel()
        saving = Task {
            try? await Task.sleep(nanoseconds: 400_000_000)
            if !Task.isCancelled { Scribe.write(all, to: Self.file) }
        }
    }

    /// Right away. Says whether it worked.
    @discardableResult func save() -> Bool { Scribe.writeNow(all, to: Self.file) }

    // MARK: Likes and saved things

    func likes(_ tune: Tune) -> Bool { all.liked.contains { $0.id == tune.id } }
    func toggleLike(_ tune: Tune) {
        let on = !likes(tune)
        if on { wantAgain([tune]); note([tune]); all.liked.insert(tune, at: 0) } else { all.liked.removeAll { $0.id == tune.id } }
        likeChanged?(tune, on)
    }
    /// Tells the queue, which picks songs by what's liked.
    var likeChanged: ((Tune, Bool) -> Void)?
    /// Several at once. They go in front, like single ones do.
    func like(all tunes: [Tune]) {
        let mine = Set(all.liked.map(\.id)), new = tunes.filter { !mine.contains($0.id) }
        guard !new.isEmpty else { return }
        wantAgain(new)
        note(new)
        all.liked.insert(contentsOf: new, at: 0)
        new.forEach { likeChanged?($0, true) }
    }
    /// Returns what brings them back.
    @discardableResult func unlike(_ gone: Set<String>) -> Undo {
        let old = all.liked, tunes = old.filter { gone.contains($0.id) }
        all.liked.removeAll { gone.contains($0.id) }
        tunes.forEach { likeChanged?($0, false) }
        return Undo { [weak self] in
            guard let self else { return }
            self.all.liked = Self.putBack(gone, from: old, into: self.all.liked)
            tunes.forEach { self.likeChanged?($0, true) }
        }
    }

    func keeps(_ tune: Tune) -> Bool { all.saved.contains { $0.id == tune.id } }
    func toggleSaved(_ tune: Tune) {
        if keeps(tune) { all.saved.removeAll { $0.id == tune.id } } else { note([tune]); all.saved.insert(tune, at: 0) }
    }
    @discardableResult func unsave(_ gone: Set<String>) -> Undo {
        let old = all.saved
        all.saved.removeAll { gone.contains($0.id) }
        return Undo { [weak self] in if let self { self.all.saved = Self.putBack(gone, from: old, into: self.all.saved) } }
    }

    /// Songs come back to where they were. What happened in the meantime stays.
    static func putBack(_ gone: Set<String>, from old: [Tune], into now: [Tune]) -> [Tune] {
        let here = Set(now.map(\.id))
        var tunes = now
        for (place, tune) in old.enumerated() where gone.contains(tune.id) && !here.contains(tune.id) { tunes.insert(tune, at: min(place, tunes.count)) }
        return tunes
    }

    /// Writes down when songs came. Names from other apps aren't songs yet.
    private func note(_ tunes: [Tune]) {
        let new = tunes.filter { $0.source != "match" }
        guard !new.isEmpty else { return }
        let mine = Set((all.liked + all.saved + all.playlists.flatMap(\.tunes)).map(\.id))
        var dates = all.added
        for tune in new where !mine.contains(tune.id) { dates[tune.id] = Date() }
        if dates != all.added { all.added = dates }
    }
    /// When a song came into the library. Nil when it isn't in there, or nobody wrote it down.
    func added(_ tune: Tune) -> Date? {
        let isHere = likes(tune) || keeps(tune) || all.playlists.contains { $0.tunes.contains { $0.id == tune.id } }
        return [isHere ? all.added[tune.id] : nil, all.downloads[tune.id]?.date].compactMap { $0 }.min()
    }

    // MARK: Playlists

    /// Every song is in a playlist once. Two with the same id couldn't be told apart: taking out one would take out both.
    nonisolated static func once(_ tunes: [Tune]) -> [Tune] {
        var seen = Set<String>()
        return tunes.filter { seen.insert($0.id).inserted }
    }

    @discardableResult func makePlaylist(_ name: String, _ tunes: [Tune] = []) -> Playlist {
        let clean = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let new = Playlist(name: clean.isEmpty ? "New playlist" : clean, tunes: Self.once(tunes))
        note(tunes)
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
        note(tunes)
        change(id) { list in
            for tune in tunes where !list.tunes.contains(where: { $0.id == tune.id }) { list.tunes.append(tune); added += 1 }
        }
        return added
    }
    /// Returns what brings it back, to where it was.
    @discardableResult func deletePlaylist(_ id: UUID) -> Undo {
        guard let place = all.playlists.firstIndex(where: { $0.id == id }) else { return Undo {} }
        let old = all.playlists.remove(at: place)
        // As long as it can come back, its picture has to stay.
        if let picture = old.picture {
            Task { try? await Task.sleep(nanoseconds: 30_000_000_000); if !all.playlists.contains(where: { $0.picture == picture }) { Beside.remove("covers", picture) } }
        }
        return Undo { [weak self] in
            guard let self, self.playlist(id) == nil else { return }
            self.all.playlists.insert(old, at: min(place, self.all.playlists.count))
        }
    }
    /// Takes songs out of a playlist. Returns what puts them back.
    @discardableResult func remove(_ gone: Set<String>, from id: UUID) -> Undo {
        guard let old = playlist(id)?.tunes else { return Undo {} }
        change(id) { $0.tunes.removeAll { gone.contains($0.id) } }
        return Undo { [weak self] in self?.change(id) { $0.tunes = Self.putBack(gone, from: old, into: $0.tunes) } }
    }
    /// A cover of the user's own, as a small JPEG. Nil goes back to the covers of the songs.
    func setPicture(_ data: Data?, of id: UUID) {
        guard let list = playlist(id) else { return }
        // A new name every time, because pictures are kept in memory by their name.
        let name = data.map { _ in "own:" + UUID().uuidString }
        if let data, let name { Beside.keep(data, "covers", name) }
        change(id) { $0.picture = name }
        if let old = list.picture { Beside.remove("covers", old) }
    }

    /// An imported name turned out to be this song. Remembered, so that it's only looked up once.
    func found(_ tune: Tune, for name: Tune) {
        if name.source == "match" { found([name.id: tune]) }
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
    func like(_ tunes: [Tune]) { note(tunes); let mine = Set(all.liked.map(\.id)); all.liked += tunes.filter { !mine.contains($0.id) } }
    func keep(_ tunes: [Tune]) { note(tunes); let mine = Set(all.saved.map(\.id)); all.saved += tunes.filter { !mine.contains($0.id) } }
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
        for tune in next.recent + next.liked + next.playlists.flatMap(\.tunes) where isIt(tune) { next.plays[tune.id] = nil }
        next.recent.removeAll(where: isIt)
        next.liked.removeAll(where: isIt)
        for i in next.playlists.indices { next.playlists[i].tunes.removeAll(where: isIt) }
        all = next
        ForYou.shared.forget(where: isIt)
        let player = Player.shared, rest = player.comingUp, ahead = rest.indices.filter { isIt(rest[$0].tune) }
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
        var pictures: [String: Data] = [:]
        for name in all.playlists.compactMap(\.picture) { pictures[name] = Beside.data("covers", name) }
        if !pictures.isEmpty { everything.pictures = pictures }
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
        next.added.merge(old.added) { mine, _ in mine }
        for (name, data) in old.pictures ?? [:] where Beside.data("covers", name) == nil { Beside.keep(data, "covers", name) }
        for list in old.playlists {
            guard let i = next.playlists.firstIndex(where: { $0.id == list.id }) else { next.playlists.append(list); continue }
            next.playlists[i].tunes = merged(next.playlists[i].tunes, list.tunes)
            if next.playlists[i].picture == nil { next.playlists[i].picture = list.picture }
        }
        all = next
        if let taste = old.taste { ForYou.shared.merge(taste) }
    }
}

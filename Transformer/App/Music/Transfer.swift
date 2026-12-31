import Foundation
import MediaPlayer
import SwiftUI

/// The music library of the phone, which Apple Music and iTunes fill.
enum AppleMusic {
    static func read() async throws -> Haul {
        let answer = await withCheckedContinuation { (done: CheckedContinuation<MPMediaLibraryAuthorizationStatus, Never>) in
            MPMediaLibrary.requestAuthorization { done.resume(returning: $0) }
        }
        guard answer == .authorized else {
            throw AppError.message("Transformer isn’t allowed to see your music library. Open Settings → Apps → Transformer and turn on “Media & Apple Music”, then try again.")
        }
        return try await Task.detached(priority: .userInitiated) {
            let haul = collect()
            guard !haul.isEmpty else { throw AppError.message("There’s no music in this iPhone’s library. If you use Apple Music, open Settings → Apps → Music and turn on “Sync Library”, wait a minute, and try again.") }
            return haul
        }.value
    }

    /// Without asking, when it was allowed before.
    static func again() async -> Haul? {
        guard MPMediaLibrary.authorizationStatus() == .authorized else { return nil }
        return await Task.detached(priority: .utility) { collect() }.value
    }

    private static func collect() -> Haul {
        var haul = Haul()
        for case let list as MPMediaPlaylist in MPMediaQuery.playlists().collections ?? [] {
            // A folder repeats everything that's in the playlists inside it.
            guard (list.value(forProperty: "isFolder") as? NSNumber)?.boolValue != true else { continue }
            let tunes = list.items.compactMap(tune), name = list.name ?? "Playlist"
            guard !tunes.isEmpty else { continue }
            haul.add(.init(id: "apple \(list.persistentID)", name: name, tunes: tunes, isLiked: ["favorite songs", "favourite songs"].contains(name.lowercased())))
        }
        let songs = MPMediaQuery.songs().items ?? []
        let library = songs.sorted { $0.dateAdded > $1.dateAdded }.compactMap(tune)
        if !library.isEmpty { haul.add(.init(id: "apple library", name: "Library songs", tunes: library, isWanted: haul.lists.isEmpty, note: "Every song in your library")) }
        for song in songs where song.playCount > 0 {
            if let name = tune(song), let last = song.lastPlayedDate { haul.listens += Haul.listens(of: name, plays: song.playCount, last: last) }
        }
        return haul
    }

    private static func tune(_ item: MPMediaItem) -> Tune? {
        guard item.mediaType.contains(.music) || item.mediaType.contains(.musicVideo) else { return nil }
        let id = item.playbackStoreID
        return ListReader.tune(item.title, item.artist ?? item.albumArtist, album: item.albumTitle, seconds: item.playbackDuration, key: id.isEmpty || id == "0" ? nil : "apple:" + id)
    }
}

/// Brings playlists over from other music apps. They come as names; the songs are then found one after the other,
/// while everything can be used already.
@MainActor
final class Transfer: ObservableObject {
    static let shared = Transfer()

    /// A name that isn't surely one song.
    struct Doubt: Codable, Identifiable {
        var name: Tune
        var options: [Tune]
        var id: String { name.id }
    }
    private struct Memory: Codable {
        /// What came over before. Bringing the same list again only adds what's new in it.
        struct List: Codable { var playlist: UUID?; var isLiked = false; var names: Set<String> = [] }
        var lists: [String: List] = [:]
        /// Lists that were there to choose from but weren't wanted.
        var refused: Set<String> = []
        var synced = Date.distantPast
        var doubts: [Doubt] = []
    }

    @Published private var memory = Memory() { didSet { save() } }
    /// Was read, and waits for the user to choose from it.
    @Published var haul: Haul?
    /// What's being read right now.
    @Published private(set) var step: String?
    @Published private(set) var done = 0
    @Published private(set) var total = 0
    @Published private(set) var isFinding = false
    private var isSyncing = false
    /// The last songs that were found, for the covers on the page.
    @Published private(set) var latest: [Tune] = []
    /// What the last transfer brought.
    @Published private(set) var report: String?
    /// Finding stopped before the end.
    @Published private(set) var stopped: String?
    @Published var problem: String?
    private let store = MusicStore.shared
    private var reading: Task<Void, Never>?, finding: Task<Void, Never>?
    private static let file = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("transfer.json")

    private init() {
        if let found = MusicStore.read(Memory.self, Self.file) { memory = found }
    }
    private func save() { try? JSONEncoder().encode(memory).write(to: Self.file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication]) }

    /// Only those that are still somewhere: a playlist may have been deleted since.
    var doubts: [Doubt] { let names = Set(store.names.map(\.id)); return memory.doubts.filter { names.contains($0.id) } }

    // MARK: Reading

    func readAppleMusic() {
        read("Reading your library…") {
            #if DEBUG
            if ProcessInfo.processInfo.arguments.contains("-samples") { return Samples.library }
            #endif
            return try await AppleMusic.read()
        }
    }

    /// Files like "my_spotify_data.zip", which are shared to the app to be read, not to be kept.
    static func isExport(_ file: URL) -> Bool {
        let name = file.lastPathComponent.lowercased()
        return ["zip", "csv", "json"].contains(file.pathExtension.lowercased()) && ["spotify", "exportify", "tunemymusic", "tune my music", "soundiiz", ListWriter.mark.lowercased()].contains { name.contains($0) }
    }

    func read(files: [URL]) {
        read("Reading…") {
            var haul = Haul()
            for file in files { haul = haul + (try await Self.haul(from: file)) }
            if haul.lists.isEmpty, !haul.links.isEmpty { return try await self.follow(haul.links) }
            guard !haul.isEmpty else { throw AppError.message("There’s no playlist in there that Transformer can read.\n\nIt reads the ZIP or JSON files from Spotify, CSV and text files from export tools, iTunes libraries, and M3U, PLS and XSPF playlists.") }
            if let best = haul.favourites("Your most played") { haul.add(best) }
            return haul
        }
    }

    func read(text: String) {
        let found = ListReader.pasted(text)
        read("Reading…") {
            if !found.links.isEmpty { return try await self.follow(found.links) }
            guard !found.isEmpty else { throw AppError.message("Paste links to playlists, or songs line by line, like “Artist - Title”.") }
            return found
        }
    }

    private func read(_ step: String, _ work: @escaping @MainActor () async throws -> Haul) {
        reading?.cancel()
        self.step = step
        report = nil
        reading = Task {
            do {
                let found = try await work()
                if !Task.isCancelled { haul = found; self.step = nil }
            } catch {
                if !Task.isCancelled { self.step = nil; if !(error is CancellationError) { problem = error.problem.message } }
            }
        }
    }
    func stopReading() { reading?.cancel(); step = nil }

    /// Reads the lists behind links, one after the other.
    private func follow(_ links: [String]) async throws -> Haul {
        var haul = Haul(), failed: [String] = [], reason = ""
        for (n, link) in links.prefix(100).enumerated() {
            if links.count > 1 { step = "Reading playlist \(n + 1) of \(links.count)…" }
            do {
                let page = try await Music.link(link), tunes = page.songs
                guard !tunes.isEmpty else { throw AppError.message("There are no songs in it.") }
                let isCut = link.contains("spotify") && tunes.count == 100
                haul.add(.init(id: link.components(separatedBy: "?")[0].contains("youtu") ? link : link.components(separatedBy: "?")[0], name: page.title ?? "Playlist", tunes: tunes,
                               note: isCut ? "Spotify only shows the first 100 songs of a link" : nil))
            } catch {
                if error is CancellationError || Task.isCancelled { throw CancellationError() }
                failed.append(link)
                reason = error.problem.message
            }
        }
        if haul.isEmpty { throw AppError.message(reason) }
        if !failed.isEmpty { problem = (failed.count == 1 ? "One link" : "\(failed.count) links") + " couldn’t be read. " + reason }
        return haul
    }

    private nonisolated static func haul(from file: URL) async throws -> Haul {
        let isOpen = file.startAccessingSecurityScopedResource()
        defer { if isOpen { file.stopAccessingSecurityScopedResource() } }
        guard !ListReader.endings.contains(file.pathExtension.lowercased()) else { return ListReader.read(try Data(contentsOf: file), named: file.lastPathComponent) }
        let folder = try Paths.temporary()
        defer { try? FileManager.default.removeItem(at: folder) }
        do { try await Archive.extract(file, to: folder) } catch { throw AppError.message("“\(file.lastPathComponent)” couldn’t be opened. \(error.localizedDescription)") }
        var haul = Haul()
        for path in (FileManager.default.enumerator(atPath: folder.path)?.allObjects as? [String] ?? []).sorted() {
            let name = (path as NSString).lastPathComponent
            guard ListReader.endings.contains((name as NSString).pathExtension.lowercased()), !name.hasPrefix("."), !path.contains("__MACOSX"), !name.lowercased().replacingOccurrences(of: "_", with: "").replacingOccurrences(of: " ", with: "").hasPrefix("readme") else { continue }
            try Task.checkCancellation()
            autoreleasepool {
                if let data = try? Data(contentsOf: folder.appendingPathComponent(path), options: .mappedIfSafe) { haul = haul + ListReader.read(data, named: name) }
            }
        }
        haul.links = haul.lists.isEmpty ? haul.links : []
        return haul
    }

    // MARK: Taking over

    /// `chosen`: the ids of the lists to take.
    func bring(_ haul: Haul, _ chosen: Set<String>, albums: Bool, artists: Bool, history: Bool) {
        var next = memory, lists = 0, songs = 0
        for list in haul.lists.reversed() where chosen.contains(list.id) {
            songs += take(list, &next)
            lists += 1
        }
        for list in haul.lists { if chosen.contains(list.id) { next.refused.remove(list.id) } else { next.refused.insert(list.id) } }
        next.synced = Date()
        if albums { store.keep(haul.albums) }
        if artists { store.keep(haul.artists) }
        // The songs are written down before the note that they're here. The other way round, a bad moment would lose them.
        store.save()
        memory = next
        if history, !haul.listens.isEmpty {
            var taste = Taste()
            taste.listens = haul.listens
            ForYou.shared.merge(taste)
        }
        var parts: [String] = []
        if lists > 0 { parts.append(lists == 1 ? "1 list" : "\(lists) lists"); parts.append(songs == 1 ? "1 new song" : "\(songs) new songs") }
        if albums, !haul.albums.isEmpty { parts.append(haul.albums.count == 1 ? "1 album" : "\(haul.albums.count) albums") }
        if artists, !haul.artists.isEmpty { parts.append(haul.artists.count == 1 ? "1 artist" : "\(haul.artists.count) artists") }
        if history, !haul.listens.isEmpty { parts.append("what you’ve listened to") }
        report = parts.isEmpty ? nil : ListFormatter.localizedString(byJoining: parts)
        self.haul = nil
        resume(again: true)
    }

    /// Adds what's new in a list since it was here last. Songs that the user has taken out since stay out.
    private func take(_ list: Haul.List, _ memory: inout Memory) -> Int {
        var kept = memory.lists[list.id] ?? .init(isLiked: list.isLiked), seen = Set<String>()
        if !list.isLiked, kept.playlist.flatMap(store.playlist) == nil { kept.names = [] }
        let tunes = list.tunes.filter { seen.insert($0.id).inserted }, new = tunes.filter { !kept.names.contains($0.id) }
        if list.isLiked { store.like(new) } else if let id = kept.playlist, store.playlist(id) != nil { store.add(new, to: id) } else { kept.playlist = store.makePlaylist(list.name, tunes).id }
        kept.names.formUnion(seen)
        memory.lists[list.id] = kept
        return new.count
    }

    // MARK: Staying the same as in the other app

    /// Lists that can be looked at again without the user: those behind links, and those in the phone's library.
    private var living: [String: Memory.List] {
        memory.lists.filter { id, list in (id.hasPrefix("http") || id.hasPrefix("apple ")) && (list.isLiked || list.playlist.flatMap(store.playlist) != nil) }
    }
    var canSync: Bool { !living.isEmpty }
    var synced: Date { memory.synced }

    /// Gets what was added in the other apps since.
    func sync(again: Bool = false) async {
        guard again || (UserDefaults.standard.object(forKey: "transfer-sync") as? Bool ?? true) && Date().timeIntervalSince(memory.synced) > 3600 * 2 else { return }
        let mine = living
        guard !mine.isEmpty, !isSyncing, !Offline.shared.isOn, step == nil, haul == nil else { return }
        isSyncing = true
        defer { isSyncing = false }
        var lists: [Haul.List] = []
        if mine.keys.contains(where: { $0.hasPrefix("apple ") }), let haul = await AppleMusic.again() {
            // Playlists that are new over there come along too.
            lists += haul.lists.filter { mine[$0.id] != nil || memory.lists[$0.id] == nil && !memory.refused.contains($0.id) && $0.id != "apple library" }
        }
        for link in mine.keys.sorted() where link.hasPrefix("http") {
            if let page = try? await Music.link(link), !page.songs.isEmpty { lists.append(.init(id: link, name: page.title ?? "Playlist", tunes: page.songs, isLiked: mine[link]?.isLiked == true)) }
        }
        // Nothing could be read: the next time the app opens is soon enough.
        guard !lists.isEmpty, !Task.isCancelled else { return }
        var next = memory, songs = 0
        for list in lists { songs += take(list, &next) }
        next.synced = Date()
        store.save()
        memory = next
        guard songs > 0 else { return }
        Player.shared.say(songs == 1 ? "1 new song from your other app" : "\(songs) new songs from your other apps")
        resume(again: true)
    }

    // MARK: Finding the songs

    /// Goes on where it stopped, also after the app was closed.
    func resume(again: Bool = false) {
        guard again || !isFinding, !Offline.shared.isOn else { return }
        let known = Set(memory.doubts.map(\.id)), names = store.names.filter { !known.contains($0.id) }
        guard !names.isEmpty else { return }
        finding?.cancel()
        (done, total, isFinding, stopped) = (0, names.count, true, nil)
        finding = Task { await find(names) }
    }

    private func find(_ names: [Tune]) async {
        var rest = names[...], failures = 0
        while !rest.isEmpty {
            let batch = Array(rest.prefix(12))
            do {
                let answers = try await Music.match(batch)
                if Task.isCancelled { return }
                take(batch, answers)
                failures = 0
                rest = rest.dropFirst(batch.count)
                done += batch.count
                // Thousands of questions without a break would look like an attack.
                try await Task.sleep(nanoseconds: 300_000_000)
            } catch {
                if Task.isCancelled { return }
                failures += 1
                if failures > 3 { stopped = error.problem.message; break }
                try? await Task.sleep(nanoseconds: UInt64(failures) * 4_000_000_000)
                if Task.isCancelled { return }
            }
        }
        isFinding = false
        if rest.isEmpty { Feel.success(); await ForYou.shared.refresh(again: true) }
    }

    private func take(_ names: [Tune], _ answers: [Music.Match]) {
        var found: [String: Tune] = [:], doubts: [Doubt] = []
        for (name, answer) in zip(names, answers) where answer.failed != true {
            if answer.sure, let song = answer.items.first { found[name.id] = Self.join(song, name) } else { doubts.append(.init(name: name, options: answer.items)) }
        }
        store.found(found)
        ForYou.shared.follow(names.filter { $0.kind == "artist" }.compactMap { found[$0.id] })
        if !doubts.isEmpty { memory.doubts += doubts }
        var seen = Set<String>()
        latest = Array((names.compactMap { found[$0.id] }.filter { $0.art != nil } + latest).filter { seen.insert($0.id).inserted }.prefix(8))
    }

    /// The album is often missing where the song was found.
    private static func join(_ song: Tune, _ name: Tune) -> Tune {
        var song = song
        if song.album == nil { song.album = name.album }
        if song.duration == nil { song.duration = name.duration }
        return song
    }

    // MARK: What needs a look

    func settle(_ doubt: Doubt, as song: Tune) {
        store.found([doubt.id: Self.join(song, doubt.name)])
        memory.doubts.removeAll { $0.id == doubt.id }
    }
    func settleAll() {
        let guesses = doubts.filter { !$0.options.isEmpty }
        store.found(Dictionary(guesses.map { ($0.id, Self.join($0.options[0], $0.name)) }) { a, _ in a })
        let settled = Set(guesses.map(\.id))
        memory.doubts.removeAll { settled.contains($0.id) }
    }
    func leaveOut(_ doubt: Doubt) {
        store.forget([doubt.id])
        memory.doubts.removeAll { $0.id == doubt.id }
    }
}

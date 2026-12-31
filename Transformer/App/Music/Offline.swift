import Combine
import CryptoKit
import Network
import SwiftUI

/// Whether there's internet, what plays without it, and which lists are always kept on the phone.
@MainActor
final class Offline: ObservableObject {
    static let shared = Offline()

    @Published private(set) var isConnected = true
    @Published private(set) var isMobile = false
    /// The user's own switch: plays only what's here and uses no data.
    @Published var isChosen = UserDefaults.standard.bool(forKey: "offline-mode") { didSet { UserDefaults.standard.set(isChosen, forKey: "offline-mode"); changed() } }
    /// Lists that fetch new songs by themselves: "liked", or the id of a playlist.
    @Published private(set) var kept = Set(UserDefaults.standard.stringArray(forKey: "kept-lists") ?? [])
    /// Songs that were played before and are still here.
    @Published private(set) var cached: [Tune] = []
    @Published private(set) var isStocking = false
    var isOn: Bool { isChosen || !isConnected }

    weak var library: Library?
    private let store = MusicStore.shared
    private let monitor = NWPathMonitor()
    private var here = Set<String>()
    private var pending = Set<String>()
    private var failed = Set<String>()
    private var losing: Task<Void, Never>?
    private var syncing: Task<Void, Never>?
    private var looking: Task<Void, Never>?
    private var watching: AnyCancellable?

    private init() {
        SoundQuality.isMobile = false
        monitor.pathUpdateHandler = { path in
            let on = path.status != .unsatisfied, mobile = path.isExpensive || path.isConstrained
            Task { @MainActor in Offline.shared.network(on, mobile) }
        }
        monitor.start(queue: DispatchQueue(label: "network"))
        watching = store.$all.dropFirst().debounce(for: .seconds(2), scheduler: DispatchQueue.main).sink { [weak self] _ in self?.look(); self?.sync() }
        look()
    }

    private func network(_ on: Bool, _ mobile: Bool) {
        losing?.cancel()
        // What was left out on the way comes when there's Wi-Fi again.
        if isMobile, !mobile { failed = [] }
        isMobile = mobile
        SoundQuality.isMobile = mobile
        if on {
            if !isConnected { isConnected = true; changed() } else { sync() }
        } else if isConnected {
            // Between Wi-Fi and mobile data there's a moment without either.
            losing = Task { try? await Task.sleep(nanoseconds: 1_500_000_000); if !Task.isCancelled { isConnected = false; changed() } }
        }
    }

    private func changed() {
        look()
        Player.shared.connectionChanged()
        if !isOn { failed = []; sync() }
    }

    // MARK: What's here

    func has(_ tune: Tune) -> Bool { tune.source == "file" || here.contains(tune.id) }
    func howMany(_ tunes: [Tune]) -> Int { tunes.filter { has($0) }.count }
    func canPlay(_ tune: Tune) -> Bool { !isOn || has(tune) }
    /// Everything that plays without internet, except the user's own files.
    var songs: [Tune] { let saved = store.downloads, ids = store.downloadNames; return saved + cached.filter { !ids.contains($0.id) } }

    /// Sees what's on the phone. Waits for nobody.
    func look() {
        looking?.cancel()
        looking = Task { await lookNow() }
    }
    func lookNow() async {
        let found = await Task.detached(priority: .utility) { SongCache.songs() }.value
        guard !Task.isCancelled else { return }
        cached = found
        here = store.downloadNames.union(found.map(\.id))
        objectWillChange.send()
    }

    // MARK: Lists that are kept

    func keeps(_ key: String) -> Bool { kept.contains(key) }
    func keep(_ key: String, _ on: Bool) {
        if on { kept.insert(key) } else { kept.remove(key) }
        UserDefaults.standard.set(kept.sorted(), forKey: "kept-lists")
        failed = []
        if on { store.wantAgain(lists.first { $0.key == key }?.tunes ?? []) }
        if on, isMobile, !mayUseMobileData { Player.shared.say("The songs are downloaded as soon as you're on Wi-Fi.") }
        sync(after: 0)
    }
    var lists: [(key: String, name: String, tunes: [Tune], picture: String?)] {
        var out: [(key: String, name: String, tunes: [Tune], picture: String?)] = []
        if kept.contains("liked") { out.append(("liked", "Liked songs", store.all.liked, nil)) }
        if kept.contains("fresh") { out.append(("fresh", "Just Out", Fresh.shared.mix?.tunes ?? [], nil)) }
        for list in store.all.playlists where kept.contains(list.id.uuidString) { out.append((list.id.uuidString, list.name, list.tunes, list.picture)) }
        return out
    }
    private var mayUseMobileData: Bool { UserDefaults.standard.bool(forKey: "mobile-downloads") }
    /// Songs may be fetched without having been asked for right now.
    var mayFetch: Bool { !isOn && (!isMobile || mayUseMobileData) }

    /// Fetches what's missing. Songs taken out of a list stay on the phone: deleting is up to the user.
    func sync(after seconds: Double = 2) {
        syncing?.cancel()
        syncing = Task {
            try? await Task.sleep(nanoseconds: UInt64(seconds * 1e9))
            guard !Task.isCancelled, mayFetch, let library else { return }
            let removed = store.removed
            for list in lists {
                let missing = list.tunes.filter { $0.plays && !removed.contains($0.id) && !$0.isLive && $0.source != "file" && $0.source != "match" && !pending.contains($0.id) && !failed.contains($0.id) && store.file(of: $0) == nil }
                guard !missing.isEmpty else { continue }
                let ids = Set(missing.map(\.id))
                pending.formUnion(ids)
                library.keep(missing, as: .original, folder: list.name, quietly: true) { [weak self] in
                    guard let self else { return }
                    self.pending.subtract(ids)
                    // What didn't work isn't tried again until the app or the connection starts anew.
                    self.failed.formUnion(missing.filter { self.store.file(of: $0) == nil }.map(\.id))
                }
            }
            await stock()
        }
    }

    /// Gets songs ready that the user will probably want, without being asked for each.
    private func stock() async {
        guard UserDefaults.standard.bool(forKey: "smart-downloads"), !isStocking else { return }
        let mine = ForYou.shared
        var wanted: [Tune] = []
        for tune in mine.onRepeat.prefix(20) + (mine.page.mixes.first?.tunes ?? []).prefix(30) where !wanted.contains(tune) && !has(tune) {
            // What's only known by name is found when it's played.
            if tune.source != "file", tune.source != "match" { wanted.append(tune) }
        }
        guard !wanted.isEmpty else { return }
        isStocking = true
        defer { isStocking = false; look() }
        var misses = 0
        for tune in wanted {
            // One at a time and without hurry, so that what the user plays comes first.
            try? await Task.sleep(nanoseconds: 4_000_000_000)
            guard !Task.isCancelled, mayFetch, misses < 2 else { return }
            do {
                let ready = try await Music.stock(tune, into: SongCache.folder(tune, .original))
                SongCache.remember(ready, as: tune, .original)
                misses = 0
            } catch { misses += 1 }
        }
        Task.detached(priority: .background) { SongCache.prune() }
    }
}

/// Small things that belong to songs on the phone: covers, lyrics, pages.
enum Beside {
    private static func file(_ kind: String, _ name: String) -> URL {
        let home = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("beside/" + kind, isDirectory: true)
        try? FileManager.default.createDirectory(at: home, withIntermediateDirectories: true)
        return home.appendingPathComponent(SHA256.hash(data: Data(name.utf8)).prefix(12).map { String(format: "%02x", $0) }.joined())
    }
    static func data(_ kind: String, _ name: String) -> Data? { try? Data(contentsOf: file(kind, name)) }
    static func keep(_ data: Data, _ kind: String, _ name: String) { try? data.write(to: file(kind, name), options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication]) }
    static func remove(_ kind: String, _ name: String) { try? FileManager.default.removeItem(at: file(kind, name)) }
    static func read<T: Decodable>(_ type: T.Type, _ kind: String, _ name: String) -> T? { data(kind, name).flatMap { try? JSONDecoder().decode(type, from: $0) } }
    static func write<T: Encodable>(_ value: T, _ kind: String, _ name: String) { if let data = try? JSONEncoder().encode(value) { keep(data, kind, name) } }
}

// MARK: Screens

/// The front page when there's no internet.
struct OfflineView: View {
    @EnvironmentObject private var library: Library
    @ObservedObject private var offline = Offline.shared
    @ObservedObject private var store = MusicStore.shared
    @State private var files: [Tune] = []

    private static func route(_ key: String) -> MusicRoute {
        if key == "fresh" { return .mix("fresh") }
        guard let id = UUID(uuidString: key) else { return .liked }
        return .playlist(id)
    }

    var body: some View {
        let songs = offline.songs, saved = store.downloads, all = songs + files
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 12) {
                Image(systemName: offline.isConnected ? "airplane" : "wifi.slash").font(.title2).foregroundStyle(Theme.silver)
                VStack(alignment: .leading, spacing: 3) {
                    Text(offline.isChosen ? "Offline mode is on" : "You're offline").font(.title3.weight(.semibold))
                    Text(all.isEmpty ? "No songs are on this iPhone yet." : all.count == 1 ? "1 song plays without internet." : "\(all.count) songs play without internet.").font(.subheadline).foregroundStyle(.secondary)
                }
                Spacer(minLength: 0)
            }
            if !all.isEmpty {
                Button {
                    let mine = ForYou.shared
                    Player.shared.play(Flow.offline(300, from: all, queue: [], taste: mine.taste, profile: mine.profile, luck: .random(in: 0 ... .max)).map(\.tune))
                } label: { Label("Shuffle everything", systemImage: "shuffle").frame(maxWidth: .infinity) }.buttonStyle(SilverButton()).accessibilityIdentifier("offline-shuffle")
            }
            if offline.isChosen { Button { offline.isChosen = false } label: { Text("Turn offline mode off").frame(maxWidth: .infinity) }.buttonStyle(GlassButton()).accessibilityIdentifier("go-online") }
        }
        .padding(18).pane(24).padding(.horizontal, 20)
        if !offline.lists.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                Text("Your lists").font(.title3.weight(.semibold)).accessibilityAddTraits(.isHeader)
                ForEach(offline.lists, id: \.key) { list in
                    Button { library.music.append(Self.route(list.key)) } label: {
                        HStack(spacing: 14) {
                            PlaylistCover(tunes: list.tunes, picture: list.picture).frame(width: 54, height: 54)
                            VStack(alignment: .leading, spacing: 3) { Text(list.name).lineLimit(1); Text("\(offline.howMany(list.tunes)) of \(list.tunes.count) here").font(.footnote).foregroundStyle(.secondary) }
                            Spacer(minLength: 0)
                            Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary)
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 20)
        }
        if !saved.isEmpty { ShelfView(shelf: Shelf(title: "Downloads", items: saved)) }
        if !offline.cached.isEmpty { ShelfView(shelf: Shelf(title: "Played before", items: offline.cached)) }
        if !files.isEmpty { ShelfView(shelf: Shelf(title: "Your files", items: files)) }
        Color.clear.frame(height: 1).task(id: library.version) {
            await offline.lookNow()
            let mine = Set(store.all.downloads.values.map(\.path))
            let found = await Task.detached { LocalMusic.find().filter { !mine.contains($0.key) } }.value
            files = found.map { LocalMusic.known[$0.id] ?? $0 }
            // The names written in the files come in one after the other.
            for (i, tune) in found.enumerated() where LocalMusic.known[tune.id] == nil {
                let better = await LocalMusic.read(tune)
                guard !Task.isCancelled else { return }
                LocalMusic.known[tune.id] = better
                if files.indices.contains(i) { files[i] = better }
            }
        }
    }
}

/// Keeps a list on the phone, also what's added to it later.
struct KeepOfflineToggle: View {
    let key: String
    let tunes: [Tune]
    @ObservedObject private var offline = Offline.shared
    @ObservedObject private var store = MusicStore.shared

    var body: some View {
        let on = offline.keeps(key), gone = on ? store.removed : [], wanted = tunes.filter { !$0.isLive && $0.source != "file" && !gone.contains($0.id) }, have = on ? wanted.filter { store.all.downloads[$0.id] != nil }.count : 0
        if !wanted.isEmpty || on {
            Toggle(isOn: Binding(get: { on }, set: { offline.keep(key, $0) })) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Keep on this iPhone").font(.subheadline.weight(.medium))
                    Text(!on ? "Plays without internet, new songs too" : have == wanted.count ? "Everything is here" : "\(have) of \(wanted.count) here").font(.caption).foregroundStyle(.secondary)
                }
            }
            .tint(Color(white: 0.55)).padding(.horizontal, 16).padding(.vertical, 10).pane(16).accessibilityIdentifier("keep-offline")
        }
    }
}

struct OfflineSettings: View {
    @ObservedObject private var offline = Offline.shared
    @AppStorage("mobile-downloads") private var mobile = false
    @AppStorage("smart-downloads") private var smart = false
    @AppStorage("mobile-quality") private var quality = ""

    var body: some View {
        Section {
            Toggle("Offline mode", isOn: $offline.isChosen).accessibilityIdentifier("offline-mode")
            Toggle(isOn: $smart) { VStack(alignment: .leading, spacing: 3) { Text("Smart downloads"); Text("Keeps your first Daily Mix and what you play most ready").font(.footnote).foregroundStyle(.secondary) } }
            Toggle("Download with mobile data", isOn: $mobile)
            Picker("Quality on mobile data", selection: $quality) { Text("Same as on Wi-Fi").tag(""); ForEach(SoundQuality.allCases) { Text($0.name).tag($0.rawValue) } }
        } header: { Text("Offline and mobile data") } footer: { Text("Offline mode plays only what's on this iPhone and uses no data. Without a connection it's on by itself. To keep a playlist here, open it and turn on “Keep on this iPhone”.") }
        .onChange(of: smart) { _ in offline.sync(after: 0) }
        .onChange(of: mobile) { _ in offline.sync(after: 0) }
    }
}

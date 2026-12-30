import BackgroundTasks
import SwiftUI
import UserNotifications

/// New songs by the artists the user likes. The list fills itself: the app looks a few times a day,
/// also while it's closed, whenever iOS lets it.
@MainActor
final class Fresh: ObservableObject {
    static let shared = Fresh()
    nonisolated static let task = "com.transformer.anyformat.fresh"

    struct Arrival: Codable {
        var tune: Tune
        var date: Date
        /// Was there when the artist was looked at for the first time, so nobody knows how new it is.
        var isStart = false
    }
    struct Memory: Codable {
        /// For each artist the releases that were there already.
        var known: [String: [String]] = [:]
        /// The newest first.
        var songs: [Arrival] = []
        var checked = Date.distantPast
        /// When the user last looked at the list.
        var seen = Date.distantPast
        /// Whose turn it is, when there are more artists than are looked at in one go.
        var turn = 0

        /// Gives back what's really new.
        mutating func take(_ artists: [Tune], _ answers: [Music.Arrivals], now: Date) -> [Tune] {
            var have = Set(songs.map { Taste.song($0.tune) }), new: [[Arrival]] = [], start: [Arrival] = []
            for (artist, answer) in zip(artists, answers) {
                guard let ids = answer.known else { continue }
                let isFirst = known[artist.id] == nil
                let fresh = answer.songs.filter { have.insert(Taste.song($0)).inserted }.map { Arrival(tune: $0, date: now, isStart: isFirst) }
                if isFirst { start += fresh } else { new.append(fresh) }
                known[artist.id] = Set(known[artist.id] ?? []).union(ids).sorted()
            }
            // One of each artist in turn, so that a long album doesn't push everybody else down.
            var mixed: [Arrival] = []
            for n in 0..<(new.map(\.count).max() ?? 0) { for list in new where list.count > n { mixed.append(list[n]) } }
            songs = Array((mixed + songs + start).prefix(300))
            return mixed.map(\.tune)
        }
        var unseen: Int { songs.filter { !$0.isStart && $0.date > seen }.count }
    }

    @Published private(set) var memory = Memory()
    @Published private(set) var isChecking = false
    private static let file = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("fresh.json")

    private init() {
        if let data = try? Data(contentsOf: Self.file), let found = try? JSONDecoder().decode(Memory.self, from: data) { memory = found }
    }
    private func save() { try? JSONEncoder().encode(memory).write(to: Self.file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication]) }

    var mix: Mix? {
        let taste = ForYou.shared.taste, tunes = memory.songs.map(\.tune).filter { !taste.isBlocked($0) }, unseen = memory.unseen
        guard !tunes.isEmpty else { return nil }
        return Mix(id: "fresh", title: "Just Out", detail: unseen > 0 ? (unseen == 1 ? "1 new song since you last looked" : "\(unseen) new songs since you last looked") : "New songs from artists you like. Fills itself", tunes: tunes)
    }
    func look() { if memory.unseen > 0 { memory.seen = Date(); save() } }

    /// Followed artists first, then those that are heard most.
    private var artists: [Tune] {
        let mine = ForYou.shared, followed = MusicStore.shared.all.saved.filter { $0.kind == "artist" && $0.source == "youtube" }
        var names = Set<String>()
        return (followed + ForYou.favourites(mine.taste, mine.profile, count: 80)).filter { names.insert($0.title.lowercased()).inserted }
    }

    func check(again: Bool = false, most: Int = 96) async {
        guard !isChecking, !Offline.shared.isOn, again || Date().timeIntervalSince(memory.checked) > 3600 * 5 else { return }
        let all = artists
        guard !all.isEmpty else { return }
        isChecking = true
        defer { isChecking = false }
        let first = memory.turn % all.count
        // Goes on where it stopped the last time.
        let round: [Tune] = Array(all[first...]) + Array(all[..<first])
        var line: [Tune] = Array(round.prefix(most)), new: [Tune] = []
        while !line.isEmpty {
            let batch: [Tune] = Array(line.prefix(24))
            guard let answers = try? await Music.arrivals(batch, known: memory.known), !Task.isCancelled else { break }
            // Not one of them answered: that's the site or the connection, so it's tried again soon.
            guard answers.contains(where: { $0.known != nil }) else { break }
            new += memory.take(batch, answers, now: Date())
            memory.turn = (memory.turn + batch.count) % all.count
            memory.checked = Date()
            save()
            line.removeFirst(batch.count)
        }
        guard !new.isEmpty else { return }
        Offline.shared.sync()
        tell(new)
    }

    // MARK: Telling

    private func tell(_ songs: [Tune]) {
        let names = Set(songs.compactMap { $0.artist?.components(separatedBy: ", ").first })
        let title = names.count == 1 ? "New from \(names.first ?? "")" : "New songs from \(names.count) artists"
        guard UIApplication.shared.applicationState == .background else { return Player.shared.say(title) }
        guard UserDefaults.standard.bool(forKey: "fresh-news") else { return }
        let note = UNMutableNotificationContent()
        note.title = title
        note.body = songs.prefix(3).map { names.count == 1 ? $0.title : "\($0.title) · \($0.artist ?? "")" }.joined(separator: "\n") + (songs.count > 3 ? "\nand \(songs.count - 3) more" : "")
        note.sound = .default
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "fresh", content: note, trigger: nil))
    }

    // MARK: While the app is closed

    /// Asks iOS for a moment later on. When it comes is up to iOS, which goes by how often the app is used.
    nonisolated static func plan() {
        let wish = BGAppRefreshTaskRequest(identifier: task)
        wish.earliestBeginDate = Date().addingTimeInterval(3600 * 5)
        try? BGTaskScheduler.shared.submit(wish)
    }
    func wake() async {
        Self.plan()
        await check(most: 24)
        await Transfer.shared.sync()
    }
}

extension Music {
    struct Arrivals: Decodable { var known: [String]?; var songs: [Tune] }
    static func arrivals(_ artists: [Tune], known: [String: [String]]) async throws -> [Arrivals] {
        struct Result: Decodable { var lists: [Arrivals] }
        let items = artists.map { artist -> [String: Any] in
            var row: [String: Any] = ["kind": "artist", "id": artist.key, "title": artist.title]
            row["known"] = known[artist.id]
            return row
        }
        return try await ask(Result.self, "arrivals", ["items": items], slot: 12).lists
    }
}

/// What can be set for the list.
struct FreshOptions: View {
    let tunes: [Tune]
    @AppStorage("fresh-news") private var tells = false
    @State private var refused = false

    var body: some View {
        VStack(spacing: 10) {
            KeepOfflineToggle(key: "fresh", tunes: tunes)
            Toggle(isOn: Binding(get: { tells }, set: { on in if on { ask() } else { tells = false } })) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Tell me about new songs").font(.subheadline.weight(.medium))
                    Text(refused ? "Allow notifications for Transformer in Settings first" : "Also while the app is closed").font(.caption).foregroundStyle(.secondary)
                }
            }
            .padding(.horizontal, 16).padding(.vertical, 10).pane(16).accessibilityIdentifier("fresh-news")
        }
        .frame(maxWidth: 420)
    }

    private func ask() {
        Task {
            let yes = (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])) ?? false
            tells = yes
            refused = !yes
        }
    }
}

/// The list among the playlists.
struct FreshRow: View {
    @EnvironmentObject private var library: Library
    @ObservedObject private var fresh = Fresh.shared

    var body: some View {
        if let mix = fresh.mix {
            Button { library.music.append(.mix(mix.id)) } label: {
                HStack(spacing: 14) {
                    PlaylistCover(tunes: mix.tunes).frame(width: 54, height: 54)
                    VStack(alignment: .leading, spacing: 3) {
                        Text(mix.title).lineLimit(1)
                        Text(mix.detail).font(.footnote).foregroundStyle(.secondary).lineLimit(1)
                    }
                    Spacer(minLength: 0)
                    if fresh.memory.unseen > 0 { Text("\(fresh.memory.unseen)").font(.caption.weight(.bold)).monospacedDigit().foregroundStyle(.black).padding(.horizontal, 8).frame(minWidth: 22, minHeight: 22).background(Theme.silver, in: Capsule()) }
                    Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain).accessibilityIdentifier("fresh")
        }
    }
}

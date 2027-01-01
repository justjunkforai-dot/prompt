import Combine
import SwiftUI

/// A playlist made for the user.
struct Mix: Codable, Identifiable, Hashable {
    var id: String
    var title: String
    var detail: String
    var tunes: [Tune]
    /// Albums instead of songs.
    var isReleases: Bool { tunes.first?.kind == "album" }
}

/// Keeps the taste, and makes mixes out of it.
@MainActor
final class ForYou: ObservableObject {
    static let shared = ForYou()

    struct Page: Codable {
        var day = ""
        var week = ""
        /// Made at this many listens; a new listener's page is renewed sooner.
        var listens = 0
        var mixes: [Mix] = []
        var weekly: Mix?
        var releases: Mix?
        var quick: [Tune] = []
        var moment = -1
        var because: [Mix] = []
        /// The day too little was found for a new weekly list.
        var searched: String?

        /// Every page view would ask again otherwise. `daily`: everything is made anew anyway.
        func wantsWeekly(_ day: String, _ week: String, daily: Bool) -> Bool {
            (self.week != week || weekly?.tunes.isEmpty != false) && (daily || searched != day)
        }
    }

    @Published private(set) var taste = Taste() { didSet { known = nil; loved = nil; saveSoon() } }
    @Published private(set) var page = Page()
    @Published private(set) var isWorking = false
    @Published private(set) var problem: String?
    private let store = MusicStore.shared
    private var saving: Task<Void, Never>?
    private var known: (profile: Taste.Profile, date: Date)?
    private var loved: (now: [Tune], once: [Tune], date: Date)?
    private var watching: AnyCancellable?
    private static let home = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
    private static let file = home.appendingPathComponent("taste.json"), pageFile = home.appendingPathComponent("for-you.json")

    private init() {
        watching = store.$all.sink { [weak self] _ in self?.known = nil }
        if let found = MusicStore.read(Taste.self, Self.file) { taste = found }
        if let data = try? Data(contentsOf: Self.pageFile), let found = try? JSONDecoder().decode(Page.self, from: data) { page = found }
    }

    private func saveSoon() {
        saving?.cancel()
        saving = Task { try? await Task.sleep(nanoseconds: 700_000_000); if !Task.isCancelled { save() } }
    }
    func save() { Scribe.write(taste, to: Self.file) }

    var profile: Taste.Profile {
        if let known, Date().timeIntervalSince(known.date) < 600 { return known.profile }
        let made = taste.profile(liked: store.all.liked, kept: store.all.downloads.values.map(\.tune), filed: store.all.playlists.flatMap(\.tunes))
        known = (made, Date())
        return made
    }
    /// Whether there's anything to go by.
    var knowsSomething: Bool { !taste.starters.isEmpty || taste.listens.contains { !$0.skipped } || store.all.liked.count + store.all.playlists.flatMap(\.tunes).count > 2 }

    // MARK: Learning

    func heard(_ listen: Taste.Listen) { taste.heard(listen) }
    func start(with artists: [Tune]) { taste.starters = artists; page = Page(); Task { await refresh() } }
    /// Artists that were followed in another app.
    func follow(_ artists: [Tune]) {
        let mine = Set(taste.starters.map(\.id)), new = artists.filter { !mine.contains($0.id) }.prefix(max(0, 30 - mine.count))
        if !new.isEmpty { taste.starters += new }
    }
    func block(song tune: Tune) { taste.blockedSongs[Taste.song(tune)] = tune.title; prune() }
    func block(artistOf tune: Tune) { if let name = Taste.artists(tune).first { taste.blockedArtists[name] = tune.artist?.components(separatedBy: ", ").first ?? name; prune() } }
    func unblock(song key: String) { taste.blockedSongs[key] = nil }
    func unblock(artist key: String) { taste.blockedArtists[key] = nil }
    func merge(_ other: Taste) {
        let mine = Set(taste.listens.map(\.date))
        var next = taste
        next.listens = (next.listens + other.listens.filter { !mine.contains($0.date) }).sorted { $0.date < $1.date }.suffix(4000)
        if next.starters.isEmpty { next.starters = other.starters }
        next.blockedSongs.merge(other.blockedSongs) { a, _ in a }
        next.blockedArtists.merge(other.blockedArtists) { a, _ in a }
        taste = next
    }
    func forget(where isIt: (Tune) -> Bool) { if taste.listens.contains(where: { isIt($0.tune) }) { taste.listens.removeAll { isIt($0.tune) } } }
    func forget() { taste = Taste(); page = Page(); try? FileManager.default.removeItem(at: Self.pageFile) }

    /// Takes what was just blocked off the page.
    private func prune() {
        func clean(_ tunes: [Tune]) -> [Tune] { tunes.filter { !taste.isBlocked($0) } }
        for i in page.mixes.indices { page.mixes[i].tunes = clean(page.mixes[i].tunes) }
        for i in page.because.indices { page.because[i].tunes = clean(page.because[i].tunes) }
        if let weekly = page.weekly { page.weekly?.tunes = clean(weekly.tunes) }
        page.quick = clean(page.quick)
        Player.shared.dropBlocked()
    }

    // MARK: Mixes that need no internet

    var onRepeat: [Tune] { lookBack().now }
    /// Loved once, not heard for a month.
    var rediscover: [Tune] { lookBack().once }
    /// Goes through thousands of songs, and the page asks with every little change. So what was found is kept for a while.
    private func lookBack() -> (now: [Tune], once: [Tune], date: Date) {
        if let loved, Date().timeIntervalSince(loved.date) < 600 { return loved }
        let month = Date().addingTimeInterval(-86400 * 30), recent = Set(taste.listens.filter { $0.date > month }.map { Taste.song($0.tune) })
        let now = top(taste.listens.filter { $0.date > month && $0.share > 0.4 }, atLeast: 3)
        let once = top(taste.listens.filter { $0.date <= month && $0.share > 0.6 && !recent.contains(Taste.song($0.tune)) }, atLeast: 2)
        let made = (now: now, once: once, date: Date())
        loved = made
        return made
    }
    private func top(_ listens: [Taste.Listen], atLeast: Int) -> [Tune] {
        var count: [String: (Int, Tune)] = [:]
        for listen in listens { let key = Taste.song(listen.tune); count[key] = ((count[key]?.0 ?? 0) + 1, listen.tune) }
        return count.filter { $0.value.0 >= atLeast && !taste.isBlocked($0.value.1) }.sorted { ($0.value.0, $0.key) > ($1.value.0, $1.key) }.prefix(40).map(\.value.1)
    }

    /// The songs that were heard most since a day.
    func favourites(since date: Date, count: Int) -> [(tune: Tune, times: Int)] {
        var times: [String: (Tune, Int)] = [:]
        for listen in taste.listens where listen.date > date && listen.share > 0.4 { times[Taste.song(listen.tune), default: (listen.tune, 0)].1 += 1 }
        return times.sorted { ($0.value.1, $1.key) > ($1.value.1, $0.key) }.prefix(count).map { ($0.value.0, $0.value.1) }
    }

    var cards: [Mix] {
        var cards = page.mixes
        if let weekly = page.weekly, !weekly.tunes.isEmpty { cards.insert(weekly, at: min(1, cards.count)) }
        // First when there's something in it that wasn't seen yet.
        if let fresh = Fresh.shared.mix { cards.insert(fresh, at: Fresh.shared.memory.unseen > 0 ? 0 : min(2, cards.count)) }
        if let releases = page.releases, !releases.tunes.isEmpty { cards.append(releases) }
        let often = onRepeat, once = rediscover
        if often.count >= 5 { cards.append(Mix(id: "repeat", title: "On Repeat", detail: "What you can't stop playing", tunes: often)) }
        if once.count >= 5 { cards.append(Mix(id: "rediscover", title: "Rediscover", detail: "You loved these. It's been a while", tunes: once)) }
        return cards
    }
    func mix(_ id: String) -> Mix? { cards.first { $0.id == id } ?? page.because.first { $0.id == id } }

    // MARK: Mixes made from what others play together

    private static func stamp(_ date: Date) -> (day: String, week: String, luck: UInt64, weekLuck: UInt64) {
        let c = Calendar(identifier: .iso8601).dateComponents([.year, .month, .day, .yearForWeekOfYear, .weekOfYear], from: date)
        let day = (c.year ?? 0) * 10000 + (c.month ?? 0) * 100 + (c.day ?? 0), week = (c.yearForWeekOfYear ?? 0) * 100 + (c.weekOfYear ?? 0)
        return ("\(day)", "\(week)", UInt64(day), UInt64(week))
    }

    func refresh(again: Bool = false) async {
        let now = Date(), stamp = Self.stamp(now), moment = Taste.moment(now)
        guard knowsSomething, !isWorking else { return }
        // The first day everything is new, so the page follows sooner.
        let grown = page.listens < 30 && taste.listens.count >= page.listens + 8
        let daily = again || grown || page.day != stamp.day, weekly = page.wantsWeekly(stamp.day, stamp.week, daily: daily)
        guard daily || weekly || page.moment != moment else { return }
        isWorking = true
        problem = nil
        defer { isWorking = false }
        do {
            let profile = profile, luck = again ? UInt64(now.timeIntervalSince1970) : stamp.luck &+ UInt64(taste.listens.count / 8)
            let seeds = taste.seeds(profile, count: 14, luck: luck)
            guard !seeds.isEmpty else { return }
            let lists = try await Music.related(seeds.map(\.tune))
            var new = page
            let taste = taste
            if daily {
                new.mixes = Self.mixes(taste, profile, seeds, lists, luck, now)
                new.because = Self.because(taste, profile, seeds, lists, luck, now)
                new.listens = taste.listens.count
            }
            let sources = zip(seeds, lists).map { Taste.Source(weight: $0.weight, items: $1) }
            new.quick = taste.rank(sources, for: .mix, profile, count: 24, luck: luck &+ UInt64(moment), now: now)
            new.moment = moment
            page = new
            if weekly {
                // One step further out: what goes with the songs that go with the user's.
                let first = taste.rank(sources, for: .discover, profile, count: 10, luck: stamp.weekLuck, now: now)
                let further = first.isEmpty ? [] : try await Music.related(first)
                let found = taste.rank(sources + further.map { Taste.Source(weight: 0.8, items: $0) }, for: .discover, profile, count: 30, luck: stamp.weekLuck, now: now)
                if found.count >= 8 {
                    page.weekly = Mix(id: "weekly", title: "Discover Weekly", detail: "\(found.count) songs you haven't heard. New every Monday", tunes: found)
                    page.week = stamp.week
                    var next = self.taste
                    next.offered = next.offered.filter { now.timeIntervalSince($0.value) < 86400 * 90 }
                    for tune in found { next.offered[Taste.song(tune)] = now }
                    self.taste = next
                } else { page.searched = stamp.day }
            }
            if daily {
                let artists = Self.favourites(taste, profile, count: 14)
                if !artists.isEmpty, let rows = try? await Music.releases(artists) {
                    let albums = rows.flatMap { $0 }
                    page.releases = albums.isEmpty ? nil : Mix(id: "releases", title: "New Releases", detail: "Fresh from artists you play", tunes: Array(albums.prefix(30)))
                }
                page.day = stamp.day
            }
            try? JSONEncoder().encode(page).write(to: Self.pageFile, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            Task { await Fresh.shared.check() }
        } catch is CancellationError {} catch { problem = error.localizedDescription }
    }

    static func favourites(_ taste: Taste, _ profile: Taste.Profile, count: Int) -> [Tune] {
        var known: [String: Tune] = [:]
        for tune in taste.starters { if let name = Taste.artists(tune).first { known[name] = tune } }
        for tune in profile.tunes.values where tune.artist != nil {
            guard let name = Taste.artists(tune).first else { continue }
            if known[name]?.key.hasPrefix("UC") == true { continue }
            known[name] = Tune(kind: "artist", source: "youtube", key: tune.artistId ?? name, title: tune.artist?.components(separatedBy: ", ").first ?? name)
        }
        return profile.artists.filter { $0.value > 0.8 && taste.blockedArtists[$0.key] == nil }.sorted { ($0.value, $0.key) > ($1.value, $1.key) }.compactMap { known[$0.key] }.prefix(count).map { $0 }
    }

    /// One mix for each side of the taste: about a third favourites, the rest new.
    nonisolated static func mixes(_ taste: Taste, _ profile: Taste.Profile, _ seeds: [(tune: Tune, weight: Double)], _ lists: [[Tune]], _ luck: UInt64, _ now: Date) -> [Mix] {
        let groups = Taste.groups(lists, most: 5)
        var used = Set<String>(), made: [Mix] = []
        for (n, group) in groups.enumerated() {
            let sources = group.map { Taste.Source(weight: seeds[$0].weight, items: lists[$0]) }
            var tunes = taste.rank(sources, for: .mix, profile, count: 45, luck: luck &+ UInt64(n), now: now).filter { !used.contains(Taste.song($0)) }
            guard tunes.count >= 10 else { continue }
            // Favourites that fit this side, spread between the others.
            let artists = Set(tunes.compactMap { Taste.artists($0).first }), have = Set(tunes.map(Taste.song))
            let mine = profile.songs.filter { $0.value > 0.6 && !have.contains($0.key) && !used.contains($0.key) }.sorted { ($0.value, $0.key) > ($1.value, $1.key) }
                .compactMap { profile.tunes[$0.key] }.filter { $0.source != "file" && !taste.isBlocked($0) && artists.contains(Taste.artists($0).first ?? "") }.prefix(12)
            tunes = Array(tunes.prefix(50 - mine.count))
            for (i, tune) in mine.enumerated() { tunes.insert(tune, at: min(tunes.count, i * 4)) }
            used.formUnion(tunes.map(Taste.song))
            var names: [String: Int] = [:], order: [String] = []
            for tune in tunes { if let name = tune.artist?.components(separatedBy: ", ").first { if names[name] == nil { order.append(name) }; names[name, default: 0] += 1 } }
            let shown = order.enumerated().sorted { (names[$0.element] ?? 0, -$0.offset) > (names[$1.element] ?? 0, -$1.offset) }.prefix(3).map(\.element)
            made.append(Mix(id: "daily-\(made.count + 1)", title: "Daily Mix \(made.count + 1)", detail: shown.joined(separator: ", ") + " and more", tunes: tunes))
        }
        return made
    }

    nonisolated static func because(_ taste: Taste, _ profile: Taste.Profile, _ seeds: [(tune: Tune, weight: Double)], _ lists: [[Tune]], _ luck: UInt64, _ now: Date) -> [Mix] {
        zip(seeds, lists).filter { !$1.isEmpty }.prefix(3).compactMap { seed, list in
            let tunes = taste.rank([.init(weight: 1, items: list)], for: .mix, profile, count: 20, luck: luck, now: now).filter { Taste.song($0) != Taste.song(seed.tune) }
            let name = seed.tune.title
            return tunes.count < 6 ? nil : Mix(id: "because-" + seed.tune.id, title: seed.tune.kind == "artist" ? "Because you like \(name)" : "Because you played \(name)", detail: "", tunes: tunes)
        }
    }

    // MARK: Playlists

    /// Songs that would fit into a playlist.
    func fitting(_ tunes: [Tune], round: Int, count: Int = 10) async throws -> [Tune] {
        var random = Dice(UInt64(round &+ tunes.count))
        let picks = tunes.filter { !$0.isLive && $0.source != "file" }.map { ($0, random.next()) }.sorted { $0.1 < $1.1 }.prefix(6).map(\.0)
        guard !picks.isEmpty else { return [] }
        let lists = try await Music.related(picks), have = Set(tunes.map(Taste.song))
        let sources = lists.map { Taste.Source(weight: 1, items: $0.filter { !have.contains(Taste.song($0)) }) }
        return taste.rank(sources, for: .next, profile, count: count, luck: UInt64(round))
    }
}

extension Music {
    private static func items(_ tunes: [Tune]) throws -> Any { try JSONSerialization.jsonObject(with: JSONEncoder().encode(tunes)) }
    private struct Lists: Decodable { var lists: [[Tune]] }

    /// For each song or artist, what people play along with it.
    static func related(_ tunes: [Tune]) async throws -> [[Tune]] { try await ask(Lists.self, "related", ["items": try items(tunes)], slot: 8).lists }
    /// The same for the queue, on a line of its own.
    static func follow(_ tunes: [Tune]) async throws -> [[Tune]] { try await ask(Lists.self, "follow", ["items": try items(tunes)], slot: 9).lists }
    static func releases(_ artists: [Tune]) async throws -> [[Tune]] { try await ask(Lists.self, "releases", ["items": try items(artists)], slot: 8).lists }
    static func starters() async throws -> [Tune] {
        struct Result: Decodable { var items: [Tune] }
        return try await ask(Result.self, "starters", [:], slot: 8).items
    }
}

// MARK: Screens

/// The top of the Discover page.
struct ForYouView: View {
    @EnvironmentObject private var library: Library
    @ObservedObject private var fresh = Fresh.shared
    @ObservedObject private var mine = ForYou.shared
    @State private var picking = false
    @Environment(\.arrived) private var arrived

    var body: some View {
        // A stack and not a group: with nothing to show yet, a group wouldn't even start looking.
        VStack(alignment: .leading, spacing: 26) {
            if mine.knowsSomething {
                let cards = mine.cards
                if !cards.isEmpty {
                    VStack(alignment: .leading, spacing: 12) {
                        HStack {
                            Text("Made for you").font(.title2.weight(.bold)).accessibilityAddTraits(.isHeader)
                            if mine.isWorking { ProgressView().controlSize(.small) }
                            Spacer()
                            Menu {
                                Button { Task { await mine.refresh(again: true) } } label: { Label("Make new mixes", systemImage: "arrow.clockwise") }
                                Button { library.music.append(.taste) } label: { Label("Your taste", systemImage: "chart.bar") }
                                Button { picking = true } label: { Label("Choose artists you like", systemImage: "person.2") }
                            } label: { Image(systemName: "ellipsis").frame(width: 36, height: 36).contentShape(Rectangle()) }.foregroundStyle(.secondary).accessibilityLabel("More about your mixes")
                        }
                        .padding(.horizontal, 20)
                        ScrollView(.horizontal, showsIndicators: false) {
                            LazyHStack(alignment: .top, spacing: 14) { ForEach(cards) { card in MixCard(mix: card).cascades(cards.prefix(4).firstIndex { $0.id == card.id } ?? 99, arrived, rise: 22).recedes() } }.snapTargets().padding(.horizontal, 20)
                        }
                        .snaps()
                    }
                } else if mine.isWorking {
                    HStack(spacing: 12) { ProgressView(); Text("Making your mixes…").foregroundStyle(.secondary) }.frame(maxWidth: .infinity).padding(28).pane(20).padding(.horizontal, 20)
                } else if let problem = mine.problem {
                    VStack(spacing: 12) { Text("Your mixes couldn't be made. " + problem).font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center); Button("Try again") { Task { await mine.refresh() } }.buttonStyle(GlassButton()) }
                        .frame(maxWidth: .infinity).padding(20).pane(20).padding(.horizontal, 20)
                }
                if !mine.page.quick.isEmpty { ShelfView(shelf: Shelf(title: "Quick picks", items: mine.page.quick), after: 3) }
                ForEach(mine.page.because) { ShelfView(shelf: Shelf(title: $0.title, items: $0.tunes), after: 6) }
            } else { welcome }
        }
        .task { await mine.refresh() }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.willEnterForegroundNotification)) { _ in Task { await mine.refresh() } }
        .sheet(isPresented: $picking) { ArtistPicker().asSheet() }
    }

    private var welcome: some View {
        VStack(alignment: .leading, spacing: 14) {
            Image(systemName: "sparkles").font(.title).foregroundStyle(Theme.silver)
            Text("Make it yours").font(.title2.weight(.bold))
            Text("Choose a few artists you like. Transformer makes mixes from them and gets better with every song you finish, skip or like. What it learns stays on this iPhone.").font(.subheadline).foregroundStyle(.secondary)
            Button { picking = true } label: { Text("Choose artists").frame(maxWidth: .infinity) }.buttonStyle(SilverButton()).accessibilityIdentifier("choose-artists")
        }
        .padding(20).pane(24).padding(.horizontal, 20)
    }
}

struct MixCard: View {
    let mix: Mix
    @EnvironmentObject private var library: Library
    @State private var spot = UUID().uuidString

    var body: some View {
        Button { Zoom.sources[.mix(mix.id)] = spot; library.music.append(.mix(mix.id)) } label: {
            VStack(alignment: .leading, spacing: 8) {
                MixCover(mix: mix).frame(width: 208, height: 208).zoomSource(spot)
                Text(mix.detail).font(.caption).foregroundStyle(.secondary).lineLimit(2, reservesSpace: true).multilineTextAlignment(.leading)
            }
            .frame(width: 208).contentShape(Rectangle())
        }
        .buttonStyle(PressedCard()).accessibilityIdentifier("mix-" + mix.id).accessibilityLabel(mix.title + ". " + mix.detail)
        .contextMenu {
            if !mix.isReleases {
                Button { Player.shared.play(mix.tunes) } label: { Label("Play", systemImage: "play") }
                Button { Put.last(mix.tunes) } label: { Label("Add to queue", systemImage: "text.append") }
            }
        }
    }
}

struct MixView: View {
    let id: String
    @ObservedObject private var mine = ForYou.shared
    @ObservedObject private var store = MusicStore.shared
    @ObservedObject private var fresh = Fresh.shared
    @State private var isGone = false
    @State private var arrived = Date()
    @State private var picking = SongPicking()
    @EnvironmentObject private var library: Library

    var body: some View {
        if let mix = mine.mix(id) {
            page(mix)
                .toolbar {
                    ToolbarItem(placement: .primaryAction) {
                        if picking.isOn { Button("Done") { picking.stop() }.fontWeight(.semibold) } else if !mix.isReleases {
                            Menu { menu(mix) } label: { Image(systemName: "ellipsis.circle") }.accessibilityLabel("More")
                        }
                    }
                }
                .picksSongs($picking, among: mix.isReleases ? [] : mix.tunes, folder: mix.title)
        } else { Text("This mix was replaced by a newer one.").foregroundStyle(.secondary).frame(maxWidth: .infinity, maxHeight: .infinity) }
    }

    @ViewBuilder private func menu(_ mix: Mix) -> some View {
        Button { picking.start() } label: { Label("Select songs", systemImage: "checkmark.circle") }
        Button { Put.next(mix.tunes) } label: { Label("Play next", systemImage: "text.line.first.and.arrowtriangle.forward") }
        Button { Put.last(mix.tunes) } label: { Label("Add to queue", systemImage: "text.append") }
        Button { library.filing = .init(tunes: mix.tunes) } label: { Label("Add to playlist…", systemImage: "music.note.list") }
    }

    private func page(_ mix: Mix) -> some View {
        ScrollView {
            VStack(spacing: 16) {
                LivelyCover(side: 256) { MixCover(mix: mix) }.measuresScrolling()
                Text(mix.detail).font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
                if !mix.isReleases {
                    PlayButtons(tunes: mix.tunes).frame(maxWidth: 420)
                    HStack(spacing: 12) {
                        Menu { KeepButtons(tunes: mix.tunes, folder: mix.title) } label: { Label("Download", systemImage: "arrow.down.circle").frame(maxWidth: .infinity, minHeight: 44) }
                        Button { store.makePlaylist(mix.title, mix.tunes); Player.shared.say("Saved to your playlists") } label: { Label("Save as playlist", systemImage: "plus").frame(maxWidth: .infinity, minHeight: 44) }
                    }
                    .font(.subheadline.weight(.medium)).foregroundStyle(.white.opacity(0.85)).frame(maxWidth: 420)
                }
                if id == "fresh" { FreshOptions(tunes: mix.tunes) }
            }
            .padding(.horizontal, 24).padding(.top, 8)
            if mix.isReleases {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 148), spacing: 16, alignment: .top)], alignment: .leading, spacing: 20) { ForEach(mix.tunes) { TuneCard(tune: $0).cascades($0, in: mix.tunes, arrived, after: 1) } }.padding(20)
            } else {
                LazyVStack(spacing: 2) { ForEach(mix.tunes) { TuneRow(tune: $0, among: mix.tunes).cascades($0, in: mix.tunes, arrived, after: 1).pickable($0, $picking) } }.padding(.horizontal, 20).padding(.vertical, 16)
            }
        }
        .namedPage(mix.title, $isGone, after: 210).background(PageGlow(tune: mix.tunes.first { $0.art != nil }))
        .navigationTitle("").navigationBarTitleDisplayMode(.inline)
        .refreshable { if id == "fresh" { await fresh.check(again: true) } }
        .onDisappear { if id == "fresh" { fresh.look() } }
    }
}

/// The first question: who do you like?
struct ArtistPicker: View {
    @Environment(\.dismiss) private var dismiss
    @ObservedObject private var mine = ForYou.shared
    @State private var shown: [Tune] = []
    @State private var picked: [Tune] = []
    @State private var text = ""
    @State private var problem: Downloader.Problem?
    @State private var attempt = 0
    @State private var isSearching = false
    /// Why the last search brought nobody.
    @State private var missed: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 18) {
                    HStack(spacing: 10) {
                        Image(systemName: "magnifyingglass").foregroundStyle(.secondary)
                        TextField("Search for an artist", text: $text).autocorrectionDisabled().submitLabel(.search).onSubmit(find)
                        if isSearching { ProgressView() }
                    }
                    .padding(.horizontal, 16).frame(height: 46).pane(23)
                    if let missed { Text(missed).font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center) }
                    if shown.isEmpty { Waiting(problem: problem) { attempt += 1 } } else {
                        LazyVGrid(columns: [GridItem(.adaptive(minimum: 100), spacing: 14, alignment: .top)], spacing: 18) {
                            ForEach(shown) { artist in
                                let on = picked.contains { $0.id == artist.id }
                                Button { toggle(artist, on) } label: {
                                    VStack(spacing: 8) {
                                        CoverView(tune: artist, size: 96).opacity(on ? 1 : 0.75)
                                            .overlay(Circle().strokeBorder(.white, lineWidth: on ? 3 : 0))
                                            .overlay(alignment: .bottomTrailing) { if on { Image(systemName: "checkmark.circle.fill").font(.title2).symbolRenderingMode(.palette).foregroundStyle(.black, .white) } }
                                        Text(artist.title).font(.caption.weight(.medium)).lineLimit(2).multilineTextAlignment(.center)
                                    }
                                }
                                .buttonStyle(PressedCard()).accessibilityIdentifier("artist-" + artist.title).accessibilityAddTraits(on ? .isSelected : [])
                            }
                        }
                    }
                }
                .padding(20)
            }
            .background(Backdrop())
            .navigationTitle(picked.isEmpty ? "Who do you like?" : "\(picked.count) chosen").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Done") { mine.start(with: picked); dismiss() }.disabled(picked.isEmpty).fontWeight(.semibold) }
            }
            .task(id: attempt) {
                picked = mine.taste.starters
                problem = nil
                do { let found = try await Music.starters(); shown = picked + found.filter { new in !picked.contains { $0.id == new.id } } } catch { if !Task.isCancelled { problem = error.problem } }
            }
        }
    }

    private func toggle(_ artist: Tune, _ on: Bool) {
        if on { picked.removeAll { $0.id == artist.id } } else { picked.append(artist) }
        guard !on else { return }
        // Like asking a friend: "oh, then you'll like them too".
        Task {
            guard let page = try? await Music.open(artist), let related = page.shelves.last(where: { $0.items.first?.kind == "artist" })?.items, let place = shown.firstIndex(where: { $0.id == artist.id }) else { return }
            let new = related.filter { one in !shown.contains { $0.id == one.id } }.prefix(3)
            withAnimation { shown.insert(contentsOf: new, at: min(shown.count, place + 1)) }
        }
    }

    private func find() {
        let wanted = text.trimmingCharacters(in: .whitespaces)
        guard !wanted.isEmpty, !isSearching else { return }
        isSearching = true
        missed = nil
        Task {
            defer { isSearching = false }
            do {
                let found = Array((try await Music.search(wanted, "artists").shelves.first?.items ?? []).prefix(6))
                guard !found.isEmpty else { return missed = "Nobody called “\(wanted)” was found." }
                withAnimation { shown = found + shown.filter { old in !found.contains { $0.id == old.id } } }
                text = ""
            } catch { missed = error.problem.message }
        }
    }
}

/// What was learned, in the open, and how to correct it.
struct TasteView: View {
    @ObservedObject private var mine = ForYou.shared
    @EnvironmentObject private var library: Library
    @State private var forgetting = false
    @State private var days = 30

    var body: some View {
        let profile = mine.profile, month = days == 0 ? .distantPast : Date().addingTimeInterval(-86400 * Double(days)), top = mine.favourites(since: month, count: 10)
        let recent = mine.taste.listens.filter { $0.date > month }
        let minutes = Int(recent.reduce(0) { $0 + ($1.tune.duration ?? 200) * $1.share } / 60)
        let artists = ForYou.favourites(mine.taste, profile, count: 10), strongest = artists.first.flatMap { profile.artists[Taste.artists($0).first ?? ""] } ?? 1
        List {
            Section {
                Picker("Time", selection: $days) { Text("Week").tag(7); Text("Month").tag(30); Text("Year").tag(365); Text("Always").tag(0) }.pickerStyle(.segmented)
                row("Listened", minutes >= 60 ? "\(minutes / 60) hr \(minutes % 60) min" : "\(minutes) min")
                row("Songs played", "\(recent.filter { $0.share > 0.3 }.count)")
                row("Skipped", "\(recent.filter(\.skipped).count)")
            }
            if !top.isEmpty {
                Section("Your songs") {
                    ForEach(Array(top.enumerated()), id: \.element.tune.id) { n, one in
                        HStack(spacing: 12) {
                            Text("\(n + 1)").font(.callout.monospacedDigit()).foregroundStyle(.secondary).frame(width: 22)
                            TuneRow(tune: one.tune, among: top.map(\.tune))
                            Text("\(one.times)×").font(.footnote.monospacedDigit()).foregroundStyle(.secondary)
                        }
                    }
                }
            }
            if !artists.isEmpty {
                Section("Your artists") {
                    ForEach(artists) { artist in
                        Button { library.music.append(.page(artist)) } label: {
                            VStack(alignment: .leading, spacing: 7) {
                                Text(artist.title)
                                GeometryReader { room in Capsule().fill(Theme.silver).frame(width: max(8, room.size.width * min(1, (profile.artists[Taste.artists(artist).first ?? ""] ?? 0) / max(0.1, strongest)))) }.frame(height: 5)
                            }
                            .padding(.vertical, 4).contentShape(Rectangle())
                        }
                        .buttonStyle(.plain).disabled(!artist.key.hasPrefix("UC"))
                    }
                }
            }
            if !mine.taste.blockedArtists.isEmpty || !mine.taste.blockedSongs.isEmpty {
                Section { 
                    ForEach(mine.taste.blockedArtists.sorted { $0.value < $1.value }, id: \.key) { key, name in blocked(name) { mine.unblock(artist: key) } }
                    ForEach(mine.taste.blockedSongs.sorted { $0.value < $1.value }, id: \.key) { key, name in blocked(name) { mine.unblock(song: key) } }
                } header: { Text("Never suggested") }
            }
            Section { Button("Forget what was learned", role: .destructive) { forgetting = true } } footer: { Text("Worked out on this iPhone from what you finish, skip, like and save. It isn't sent anywhere. To find similar songs, the app asks YouTube Music about single songs, without saying who you are.") }
        }
        .scrollContentBackground(.hidden)
        .navigationTitle("Your taste").navigationBarTitleDisplayMode(.inline)
        .confirmationDialog("Forget what was learned?", isPresented: $forgetting, titleVisibility: .visible) { Button("Forget", role: .destructive) { mine.forget() } } message: { Text("Likes and playlists stay.") }
    }

    private func row(_ name: String, _ value: String) -> some View { HStack { Text(name); Spacer(); Text(value).foregroundStyle(.secondary).monospacedDigit() } }
    private func blocked(_ name: String, _ undo: @escaping () -> Void) -> some View { HStack { Text(name); Spacer(); Button("Allow", action: undo).font(.subheadline) } }
}

import SwiftUI

/// Looking back: numbers, and the songs, artists and albums behind them.
struct ReplayView: View {
    @State private var period: Replay.Period
    /// How many weeks, months or years ago.
    @State private var back: Int
    @State private var replay: Replay?
    /// The lists that are shown whole.
    @State private var open = Set<String>()
    @State private var sharing: ReplayShare?
    @ObservedObject private var mine = ForYou.shared
    @EnvironmentObject private var library: Library

    init(period: Replay.Period, back: Int) {
        _period = State(initialValue: period)
        _back = State(initialValue: back)
    }

    private struct Question: Equatable { var period: Replay.Period; var back: Int; var count: Int }
    private var title: String { period.title(back: back) }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 22) {
                Picker("Time", selection: $period) { ForEach(Replay.Period.allCases) { Text($0.name).tag($0) } }.pickerStyle(.segmented)
                steps
                if let replay {
                    if replay.isEmpty { nothing } else { numbers(replay); lists(replay) }
                    if let since { Text(since).font(.footnote).foregroundStyle(.secondary) }
                } else { ProgressView().controlSize(.large).frame(maxWidth: .infinity).padding(60) }
            }
            .padding(.horizontal, 20).padding(.vertical, 12)
        }
        .background(PageGlow(tune: replay?.songs.first?.tune))
        .navigationTitle("Replay").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Button { if let replay { sharing = ReplayShare(title: title, replay: replay) } } label: { Image(systemName: "square.and.arrow.up") }
                    .disabled(replay?.isEmpty != false).accessibilityLabel("Share as a picture").accessibilityIdentifier("replay-share")
            }
        }
        .onChange(of: period) { _ in back = 0; open = [] }
        .task(id: Question(period: period, back: back, count: mine.taste.listens.count)) {
            let listens = mine.taste.listens, period = period, back = back
            // Thousands of listens take a moment.
            let new = await Task.detached(priority: .userInitiated) { Replay(listens, period, back: back) }.value
            guard !Task.isCancelled else { return }
            withAnimation(Motion.fade) { replay = new }
        }
        .sheet(item: $sharing) { ReplaySharing(what: $0).asSheet() }
    }

    // MARK: When

    private var first: Date? { mine.taste.listens.map(\.date).min() }
    private var hasEarlier: Bool {
        guard let first, let span = period.span(back: back) else { return false }
        return first < span.start
    }
    /// The numbers can't know more than the app does.
    private var since: String? {
        guard let first, period.span(back: back).map({ first > $0.start }) ?? true else { return nil }
        return "Counted on this iPhone since \(first.formatted(date: .long, time: .omitted))."
    }

    private var steps: some View {
        HStack {
            step("chevron.left", "Earlier", period != .always, hasEarlier) { back += 1 }
            Text(title).font(.title2.weight(.bold)).lineLimit(1).minimumScaleFactor(0.7).frame(maxWidth: .infinity).accessibilityIdentifier("replay-title")
            step("chevron.right", "Later", period != .always, back > 0) { back -= 1 }
        }
    }

    private func step(_ symbol: String, _ name: String, _ isThere: Bool, _ works: Bool, _ action: @escaping () -> Void) -> some View {
        Button { Feel.tick(); action() } label: { Image(systemName: symbol).font(.body.weight(.semibold)).frame(width: 44, height: 44).contentShape(Rectangle()) }
            .buttonStyle(PressedCard()).disabled(!works).opacity(!isThere ? 0 : works ? 1 : 0.3).accessibilityLabel(name).accessibilityHidden(!isThere)
    }

    // MARK: What

    private var nothing: some View {
        VStack(spacing: 10) {
            Image(systemName: "music.note").font(.largeTitle).foregroundStyle(Theme.silver)
            Text(back == 0 ? "Nothing yet. Play some music and look again." : "Nothing was played here.").foregroundStyle(.secondary).multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity).padding(.vertical, 60)
    }

    @ViewBuilder private func numbers(_ replay: Replay) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(replay.minutes.formatted()).font(.system(size: 76, weight: .bold)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.5).foregroundStyle(Theme.silver)
            Text(replay.minutes == 1 ? "minute of music" : "minutes of music").font(.title3.weight(.medium)).foregroundStyle(.white.opacity(0.75))
        }
        .accessibilityElement(children: .combine).accessibilityIdentifier("replay-minutes")
        HStack(spacing: 12) {
            tile("\(replay.plays)", replay.plays == 1 ? "song played" : "songs played", "music.note")
            tile("\(replay.streak)", replay.streak == 1 ? "day in a row" : "days in a row", "flame.fill")
        }
        HoursView(hours: replay.hours, best: replay.hour)
    }

    private func tile(_ value: String, _ name: String, _ symbol: String) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Image(systemName: symbol).foregroundStyle(Theme.silver)
            Text(value).font(.title.weight(.bold)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.6)
            Text(name).font(.footnote).foregroundStyle(.secondary).lineLimit(1).minimumScaleFactor(0.8)
        }
        .frame(maxWidth: .infinity, alignment: .leading).padding(16).pane(18).accessibilityElement(children: .combine)
    }

    @ViewBuilder private func lists(_ replay: Replay) -> some View {
        list("Songs", replay.songs)
        list("Artists", replay.artists)
        list("Albums", replay.albums)
    }

    @ViewBuilder private func list(_ name: String, _ all: [Replay.Entry]) -> some View {
        // Nobody scrolls through thousands, and every row costs something.
        let isOpen = open.contains(name), shown = Array(all.prefix(isOpen ? 100 : 5)), tunes = shown.map(\.tune)
        if !all.isEmpty {
            HStack {
                Text(name).font(.title3.weight(.semibold)).accessibilityAddTraits(.isHeader)
                Spacer()
                if all.count > 5 {
                    Button(isOpen ? "Show fewer" : "Show all") { Feel.tick(); withAnimation(Motion.swap) { open = isOpen ? open.subtracting([name]) : open.union([name]) } }
                        .font(.subheadline.weight(.medium)).foregroundStyle(.white.opacity(0.8)).accessibilityIdentifier("replay-all-" + name)
                }
            }
            LazyVStack(spacing: 2) {
                ForEach(Array(shown.enumerated()), id: \.element.id) { place, entry in
                    HStack(spacing: 10) {
                        Text("\(place + 1)").font(.callout.monospacedDigit()).foregroundStyle(.secondary).frame(width: 24)
                        if name == "Songs" {
                            TuneRow(tune: entry.tune, among: tunes)
                            Text("\(entry.plays)×").font(.footnote.monospacedDigit()).foregroundStyle(.secondary)
                        } else { door(entry) }
                    }
                }
            }
        }
    }

    /// An artist or an album. Those that came without an address can't be opened.
    private func door(_ entry: Replay.Entry) -> some View {
        let tune = entry.tune, opens = tune.source == "youtube" && (tune.kind != "artist" || tune.key.hasPrefix("UC"))
        return Button { Go.tap(tune, library) } label: {
            HStack(spacing: 12) {
                CoverView(tune: tune, size: 48, radius: 8)
                VStack(alignment: .leading, spacing: 2) {
                    Text(tune.title).lineLimit(1)
                    if let artist = tune.artist, tune.kind == "album" { Text(artist).font(.footnote).foregroundStyle(.secondary).lineLimit(1) }
                }
                Spacer(minLength: 0)
                Text(Replay.text(entry.seconds)).font(.footnote.monospacedDigit()).foregroundStyle(.secondary)
            }
            .frame(minHeight: 56).contentShape(Rectangle())
        }
        .buttonStyle(PressedRow()).allowsHitTesting(opens).accessibilityIdentifier("replay-" + tune.title)
    }
}

/// The day from midnight to midnight, and how much music was in every hour.
private struct HoursView: View {
    let hours: [Double]
    let best: Int?

    var body: some View {
        let most: Double = max(1, hours.max() ?? 1)
        VStack(alignment: .leading, spacing: 12) {
            if let best {
                VStack(alignment: .leading, spacing: 2) {
                    Text(Replay.clock(best)).font(.title2.weight(.bold))
                    Text("is when you listen most").font(.footnote).foregroundStyle(.secondary)
                }
            }
            HStack(alignment: .bottom, spacing: 3) {
                ForEach(0..<24, id: \.self) { hour in
                    let part: Double = hours[hour] / most
                    Capsule().fill(.white.opacity(hour == best ? 0.95 : 0.28)).frame(height: 5 + 55 * CGFloat(part)).frame(maxWidth: .infinity)
                }
            }
            .frame(height: 60, alignment: .bottom)
            HStack {
                Text(Replay.clock(0)); Spacer(); Text(Replay.clock(12)); Spacer(); Text(Replay.clock(23))
            }
            .font(.caption2).foregroundStyle(.secondary)
        }
        .padding(16).pane(18)
        .accessibilityElement(children: .ignore).accessibilityLabel(best.map { "You listen most at " + Replay.clock($0) } ?? "Hours")
    }
}

// MARK: Ways to it

/// On the front page when a week or a month has just ended.
struct ReplayCard: View {
    let period: Replay.Period
    @State private var replay: Replay?
    @ObservedObject private var mine = ForYou.shared
    @EnvironmentObject private var library: Library

    static func occasion(_ day: Date) -> Replay.Period? {
        #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("-monday") { return .week }
        #endif
        return Replay.occasion(day)
    }

    var body: some View {
        // A stack, because a view that isn't there has no task.
        VStack(spacing: 0) {
            if let replay, !replay.isEmpty {
                Button { Feel.tap(); library.music.append(.replay(period, 1)) } label: { face(replay) }
                    .buttonStyle(PressedCard()).accessibilityElement(children: .combine).accessibilityAddTraits(.isButton).accessibilityIdentifier("replay-card")
            }
        }
        .padding(.horizontal, 20)
        .task(id: period) {
            let listens = mine.taste.listens, period = period
            let new = await Task.detached(priority: .utility) { Replay(listens, period, back: 1) }.value
            withAnimation(Motion.fade) { replay = new }
        }
    }

    private func face(_ replay: Replay) -> some View {
        HStack(spacing: 16) {
            if let song = replay.songs.first { CoverView(tune: song.tune, size: 84, radius: 12).shadow(color: .black.opacity(0.35), radius: 10, y: 5) }
            VStack(alignment: .leading, spacing: 4) {
                Text(period == .week ? "Your last week" : "Your " + period.title(back: 1)).font(.title3.weight(.bold)).lineLimit(1).minimumScaleFactor(0.8)
                Text(Replay.text(replay.seconds) + " · " + (replay.plays == 1 ? "1 song" : "\(replay.plays) songs")).font(.subheadline).foregroundStyle(.white.opacity(0.75)).lineLimit(1).minimumScaleFactor(0.8)
                if let artist = replay.artists.first { Text("Most of all " + artist.tune.title).font(.footnote).foregroundStyle(.white.opacity(0.6)).lineLimit(1) }
            }
            Spacer(minLength: 0)
            Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.white.opacity(0.5))
        }
        .padding(16)
        .background { CoverGlow(tune: replay.songs.first?.tune).overlay { Color.black.opacity(0.2) } }
        .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 22, style: .continuous).strokeBorder(Theme.edge, lineWidth: 0.7))
        .contentShape(Rectangle())
    }
}

/// In the library.
struct ReplayRow: View {
    @EnvironmentObject private var library: Library
    var body: some View {
        Button { library.music.append(.replay(.month, 0)) } label: {
            HStack(spacing: 12) {
                Image(systemName: "calendar").foregroundStyle(Theme.silver)
                VStack(alignment: .leading, spacing: 2) { Text("Replay").font(.subheadline.weight(.medium)); Text("Your weeks, months and years in music").font(.caption).foregroundStyle(.secondary) }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary)
            }
            .padding(.horizontal, 16).padding(.vertical, 11).contentShape(Rectangle())
        }
        .buttonStyle(TileButton()).accessibilityIdentifier("library-Replay")
    }
}

// MARK: As a picture

struct ReplayShare: Identifiable {
    let id = UUID()
    let title: String
    let replay: Replay
}

/// Shows the picture before it goes anywhere.
private struct ReplaySharing: View {
    let what: ReplayShare
    @State private var image: UIImage?
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            VStack(spacing: 20) {
                ZStack {
                    if let image {
                        Image(uiImage: image).resizable().scaledToFit().clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
                            .shadow(color: .black.opacity(0.5), radius: 20, y: 10).accessibilityLabel("Your replay as a picture").accessibilityIdentifier("replay-picture").transition(.opacity)
                    } else { ProgressView().controlSize(.large) }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                CardButtons(image: image, name: "Replay " + what.title).frame(maxWidth: 420)
            }
            .padding(20)
            .background(Backdrop())
            .navigationTitle(what.title).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } } }
        }
        .task {
            var cover: UIImage?, tints: [UIColor] = []
            if let song = what.replay.songs.first?.tune {
                cover = await Covers.load(song, 360)
                tints = await LivingCoverView.glow(cover).tints
            }
            let new = Pictures.draw(ReplayPicture(title: what.title, replay: what.replay, cover: cover, tints: tints))
            withAnimation(Motion.fade) { image = new }
        }
    }
}

/// The picture: 360 by 640 points, which is what phones show from edge to edge.
struct ReplayPicture: View {
    let title: String
    let replay: Replay
    let cover: UIImage?
    let tints: [UIColor]

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("Replay").font(.system(size: 15, weight: .semibold)).foregroundStyle(.white.opacity(0.7))
            Text(title).font(.system(size: 28, weight: .bold)).lineLimit(1).minimumScaleFactor(0.6)
            Spacer(minLength: 12)
            picture.frame(width: 190, height: 190).frame(maxWidth: .infinity)
            Spacer(minLength: 12)
            HStack(alignment: .lastTextBaseline, spacing: 8) {
                Text(replay.minutes.formatted()).font(.system(size: 60, weight: .bold)).lineLimit(1).minimumScaleFactor(0.5)
                Text(replay.minutes == 1 ? "minute" : "minutes").font(.system(size: 20, weight: .semibold)).foregroundStyle(.white.opacity(0.75))
            }
            Spacer(minLength: 10)
            HStack(alignment: .top, spacing: 18) {
                column("Top songs", replay.songs)
                column("Top artists", replay.artists)
            }
            Spacer(minLength: 14)
            Text(facts).font(.system(size: 13, weight: .medium)).foregroundStyle(.white.opacity(0.7)).lineLimit(1).minimumScaleFactor(0.7)
        }
        .foregroundStyle(.white)
        .padding(.horizontal, 28).padding(.vertical, 40)
        .frame(width: 360, height: 640)
        .background { CardLight(tints: tints) }
    }

    @ViewBuilder private var picture: some View {
        let shape = RoundedRectangle(cornerRadius: 16, style: .continuous)
        if let cover {
            Color.clear.overlay { Image(uiImage: cover).resizable().scaledToFill() }.clipShape(shape).shadow(color: .black.opacity(0.45), radius: 18, y: 10)
        } else {
            shape.fill(.white.opacity(0.1)).overlay { Image(systemName: "music.note").font(.system(size: 64, weight: .light)).foregroundStyle(Theme.silver) }
        }
    }

    private func column(_ name: String, _ entries: [Replay.Entry]) -> some View {
        VStack(alignment: .leading, spacing: 5) {
            Text(name).font(.system(size: 13, weight: .semibold)).foregroundStyle(.white.opacity(0.7))
            ForEach(Array(entries.prefix(5).enumerated()), id: \.element.id) { place, entry in
                HStack(spacing: 6) {
                    Text("\(place + 1)").foregroundStyle(.white.opacity(0.6))
                    Text(entry.tune.title).lineLimit(1)
                }
                .font(.system(size: 15, weight: .semibold))
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var facts: String {
        let songs = replay.plays == 1 ? "1 song" : "\(replay.plays) songs", days = replay.streak == 1 ? "1 day in a row" : "\(replay.streak) days in a row"
        return ([songs, days] + (replay.hour.map { ["mostly at " + Replay.clock($0)] } ?? [])).joined(separator: " · ")
    }
}

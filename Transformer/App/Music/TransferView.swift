import SwiftUI
import UniformTypeIdentifiers

/// Bringing playlists over from other apps.
struct TransferView: View {
    @EnvironmentObject private var library: Library
    @ObservedObject private var transfer = Transfer.shared
    @ObservedObject private var sheets = Sheets.shared
    @Environment(\.openURL) private var openURL
    @State private var choosing = false
    @State private var pasting = false
    @State private var showsSpotify = false
    @AppStorage("transfer-sync") private var syncs = true

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                VStack(spacing: 6) {
                    Streams(isBusy: transfer.step != nil || transfer.isFinding).frame(height: 168)
                    Text("Bring your music").font(.title.weight(.bold)).accessibilityAddTraits(.isHeader)
                    Text("Playlists, likes and listening history, from other apps into Transformer.")
                        .font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center).padding(.horizontal, 12)
                }
                .padding(.bottom, 8)
                if let step = transfer.step {
                    HStack(spacing: 12) {
                        ProgressView()
                        Text(step).font(.subheadline.weight(.medium)).contentTransition(.opacity)
                        Spacer(minLength: 0)
                        Button("Stop") { transfer.stopReading() }.font(.subheadline).foregroundStyle(.secondary)
                    }
                    .padding(16).pane(18).transition(.scale(scale: 0.96).combined(with: .opacity))
                }
                FindingCard()
                Button { transfer.readAppleMusic() } label: {
                    SourceRow(symbol: "music.note", title: "Apple Music", detail: "Every playlist on this iPhone, in one tap", mark: "chevron.right")
                }
                .buttonStyle(TileButton()).accessibilityIdentifier("transfer-apple")
                spotify
                VStack(spacing: 0) {
                    SourceRow(symbol: "square.stack.3d.up.fill", title: "Any other app", detail: "YouTube Music, SoundCloud and Deezer by link. Tidal, Amazon Music and others with a file, for example from TuneMyMusic.")
                    HStack(spacing: 10) {
                        SmallButton(title: "Paste", symbol: "doc.on.clipboard", id: "transfer-paste") { pasting = true }
                        SmallButton(title: "Choose a file", symbol: "folder", id: "transfer-file") { choosing = true }
                    }
                    .padding([.horizontal, .bottom], 14)
                }
                .pane(18)
                if transfer.canSync {
                    Toggle(isOn: $syncs) {
                        VStack(alignment: .leading, spacing: 3) {
                            Text("Keep up to date").font(.subheadline.weight(.medium))
                            Text("Songs you add in Apple Music, or to a playlist you brought by link, come over by themselves.").font(.footnote).foregroundStyle(.secondary)
                        }
                    }
                    .padding(14).pane(18).accessibilityIdentifier("transfer-sync")
                }
                Text("Songs come over by name and are then found again here, so a few may need a look. Songs that only exist in the other app can’t come along.")
                    .font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center).padding(.horizontal, 12).padding(.top, 4)
            }
            .disabled(transfer.step != nil && transfer.haul != nil)
            .padding(.horizontal, 20).padding(.vertical, 8)
            .animation(Motion.swap, value: transfer.step != nil)
            .animation(Motion.swap, value: transfer.isFinding)
            .animation(Motion.swap, value: showsSpotify)
        }
        .navigationTitle("").navigationBarTitleDisplayMode(.inline)
        .fileImporter(isPresented: $choosing, allowedContentTypes: [.item], allowsMultipleSelection: true) { result in
            if case .success(let files) = result, !files.isEmpty { transfer.read(files: files) }
        }
        .sheet(isPresented: $pasting) { PasteSheet().asSheet() }
        .sheet(isPresented: .init(get: { transfer.haul != nil }, set: { if !$0 { transfer.haul = nil } })) { if let haul = transfer.haul { ChooseLists(haul: haul).asSheet() } }
        .alert("Transfer", isPresented: .init(get: { transfer.problem != nil && transfer.haul == nil && sheets.open.isEmpty }, set: { if !$0 { transfer.problem = nil } })) {
            if transfer.problem?.contains("Media & Apple Music") == true, let settings = URL(string: UIApplication.openSettingsURLString) { Button("Open Settings") { openURL(settings) } }
            Button("OK", role: .cancel) {}
        } message: { Text(transfer.problem ?? "") }
    }

    private var spotify: some View {
        VStack(spacing: 0) {
            Button { Feel.tap(); showsSpotify.toggle() } label: {
                SourceRow(symbol: "waveform", title: "Spotify", detail: "By link, or your whole account with a file", mark: "chevron.down", isOpen: showsSpotify).contentShape(Rectangle())
            }
            .buttonStyle(.plain).accessibilityIdentifier("transfer-spotify")
            if showsSpotify {
                VStack(alignment: .leading, spacing: 20) {
                    way("Some playlists", "In Spotify, open a playlist, tap ••• and Share, then Copy link. Paste as many links as you like. The playlists have to be public, and only the first 100 songs of each come along.") {
                        SmallButton(title: "Paste links", symbol: "link", id: "spotify-paste") { pasting = true }
                    }
                    way("All playlists, right away", "Exportify is a free website by somebody else that saves your playlists as files. Sign in there, tap Export All, come back and choose the file it saved.") {
                        SmallButton(title: "Open Exportify", symbol: "safari") { open("https://exportify.app") }
                        SmallButton(title: "Choose file", symbol: "folder", id: "spotify-file") { choosing = true }
                    }
                    way("Everything, from Spotify itself", "Playlists, liked songs, albums, artists and what you’ve listened to, so that your mixes fit from the start. Ask for “Account data”. Spotify sends an e-mail some days later; choose the ZIP from it here.") {
                        SmallButton(title: "Ask Spotify", symbol: "envelope") { open("https://www.spotify.com/account/privacy/") }
                        SmallButton(title: "Choose file", symbol: "folder") { choosing = true }
                    }
                }
                .padding(.horizontal, 16).padding(.bottom, 16).padding(.top, 2)
                .transition(.move(edge: .top).combined(with: .opacity))
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous)).pane(18)
    }

    private func way(_ title: String, _ text: String, @ViewBuilder _ buttons: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title).font(.subheadline.weight(.semibold))
            Text(text).font(.footnote).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
            HStack(spacing: 10) { buttons() }.padding(.top, 2)
        }
    }

    private func open(_ address: String) { if let url = URL(string: address) { openURL(url) } }
}

private struct SmallButton: View {
    let title: String
    let symbol: String
    var id = ""
    let action: () -> Void
    var body: some View {
        Button(action: action) { Label(title, systemImage: symbol).font(.subheadline.weight(.medium)).lineLimit(1).minimumScaleFactor(0.8).frame(maxWidth: .infinity, minHeight: 42) }
            .buttonStyle(TileButton()).accessibilityIdentifier(id)
    }
}

private struct SourceRow: View {
    let symbol: String
    let title: String
    let detail: String
    var mark: String?
    var isOpen = false
    var body: some View {
        HStack(spacing: 14) {
            Image(systemName: symbol).font(.title3.weight(.semibold)).foregroundStyle(Theme.silver)
                .frame(width: 46, height: 46).background(.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            VStack(alignment: .leading, spacing: 3) {
                Text(title).font(.body.weight(.semibold))
                Text(detail).font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: 0)
            if let mark { Image(systemName: mark).font(.footnote.weight(.semibold)).foregroundStyle(.tertiary).rotationEffect(.degrees(isOpen ? 180 : 0)) }
        }
        .padding(14)
    }
}

// MARK: The picture at the top

/// Songs streaming out of two other apps into this one.
private struct Streams: View {
    let isBusy: Bool
    @Environment(\.accessibilityReduceMotion) private var calm

    var body: some View {
        GeometryReader { room in
            let spots = Self.spots(room.size)
            ZStack {
                TimelineView(.animation(paused: calm)) { now in
                    Canvas { canvas, _ in Self.draw(&canvas, spots, at: now.date.timeIntervalSinceReferenceDate * (isBusy ? 1.9 : 1)) }
                }
                tile("music.note", 56).position(spots.first)
                tile("waveform", 56).position(spots.second)
                Image(systemName: "arrow.triangle.2.circlepath").font(.system(size: 32, weight: .semibold)).foregroundStyle(.black.opacity(0.85))
                    .frame(width: 84, height: 84)
                    .background(Theme.silver, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
                    .shadow(color: .white.opacity(0.25), radius: 22)
                    .position(spots.end)
            }
        }
        .accessibilityHidden(true)
    }

    private func tile(_ symbol: String, _ side: CGFloat) -> some View {
        Image(systemName: symbol).font(.system(size: 22, weight: .semibold)).foregroundStyle(Theme.silver)
            .frame(width: side, height: side).glass(15)
    }

    private struct Spots { var first: CGPoint; var second: CGPoint; var end: CGPoint }
    private static func spots(_ size: CGSize) -> Spots {
        let left = max(48, size.width * 0.17), right = size.width - max(62, size.width * 0.2), middle = size.height / 2
        return Spots(first: CGPoint(x: left, y: middle - 42), second: CGPoint(x: left, y: middle + 42), end: CGPoint(x: right, y: middle))
    }

    private static func point(_ a: CGPoint, _ b: CGPoint, _ t: CGFloat) -> CGPoint {
        // Leaves and arrives level, like a road between two heights.
        let soft: CGFloat = t * t * (3 - 2 * t)
        return CGPoint(x: a.x + (b.x - a.x) * t, y: a.y + (b.y - a.y) * soft)
    }

    private static func draw(_ canvas: inout GraphicsContext, _ spots: Spots, at time: Double) {
        for (row, start) in [spots.first, spots.second].enumerated() {
            var road = Path()
            road.move(to: start)
            for step in 1...40 { road.addLine(to: point(start, spots.end, CGFloat(step) / 40)) }
            canvas.stroke(road, with: .linearGradient(Gradient(colors: [.white.opacity(0.04), .white.opacity(0.22)]), startPoint: start, endPoint: spots.end), lineWidth: 1.5)
            for n in 0..<6 { dot(&canvas, start, spots.end, along(time, n, row), big: n % 3 == 0) }
        }
    }
    private static func along(_ time: Double, _ n: Int, _ row: Int) -> CGFloat {
        let ahead: Double = Double(n) / 6 + Double(row) * 0.083
        let turn: Double = time / 3.2 + ahead
        return CGFloat(turn - turn.rounded(.down))
    }
    private static func dot(_ canvas: inout GraphicsContext, _ a: CGPoint, _ b: CGPoint, _ t: CGFloat, big: Bool) {
        let place = point(a, b, t), size: CGFloat = big ? 7 : 4.5
        let edge: CGFloat = min(t, 1 - t) * 6
        let shown = Double(min(edge, 1))
        let halo = CGRect(x: place.x - size * 1.6, y: place.y - size * 1.6, width: size * 3.2, height: size * 3.2)
        canvas.fill(Path(ellipseIn: halo), with: .radialGradient(Gradient(colors: [.white.opacity(0.32 * shown), .clear]), center: place, startRadius: 0, endRadius: size * 1.6))
        canvas.fill(Path(ellipseIn: CGRect(x: place.x - size / 2, y: place.y - size / 2, width: size, height: size)), with: .color(.white.opacity(0.95 * shown)))
    }
}

// MARK: Pasting

private struct PasteSheet: View {
    @Environment(\.dismiss) private var dismiss
    @State private var text = ""
    @FocusState private var typing: Bool

    var body: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: 14) {
                Text("Links to playlists, as many as you like. Or songs line by line, like “Artist - Title”.").font(.subheadline).foregroundStyle(.secondary)
                TextEditor(text: $text)
                    .scrollContentBackground(.hidden).textInputAutocapitalization(.never).autocorrectionDisabled().focused($typing)
                    .padding(10).frame(maxHeight: .infinity).pane(16).accessibilityIdentifier("transfer-text")
                HStack(spacing: 12) {
                    PasteButton(payloadType: String.self) { found in let new = found.joined(separator: "\n"); Task { @MainActor in text += (text.isEmpty ? "" : "\n") + new } }
                        .labelStyle(.titleAndIcon).tint(Color(white: 0.3)).buttonBorderShape(.capsule)
                    Button { dismiss(); Transfer.shared.read(text: text) } label: { Text("Read").frame(maxWidth: .infinity) }
                        .buttonStyle(SilverButton()).disabled(text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty).accessibilityIdentifier("transfer-read")
                }
            }
            .padding(20).background(Backdrop())
            .navigationTitle("Paste").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
            .onAppear { typing = true }
        }
    }
}

// MARK: Choosing

/// What was read, with ticks.
private struct ChooseLists: View {
    let haul: Haul
    @Environment(\.dismiss) private var dismiss
    @State private var chosen: Set<String>
    @State private var albums = true
    @State private var artists = true
    @State private var history = true

    init(haul: Haul) {
        self.haul = haul
        _chosen = State(initialValue: Set(haul.lists.filter(\.isWanted).map(\.id)))
    }

    private var isAll: Bool { chosen.count == haul.lists.count }
    private var isEmpty: Bool {
        if !chosen.isEmpty { return false }
        if albums, !haul.albums.isEmpty { return false }
        if artists, !haul.artists.isEmpty { return false }
        return !history || haul.listens.isEmpty
    }
    private var label: String {
        let songs = haul.lists.reduce(0) { $0 + (chosen.contains($1.id) ? $1.tunes.count : 0) }
        return songs == 0 ? "Transfer" : songs == 1 ? "Transfer 1 song" : "Transfer \(songs.formatted()) songs"
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                LazyVStack(spacing: 2) {
                    ForEach(haul.lists) { list in
                        row(list.isLiked ? "heart.fill" : list.id.hasPrefix("most played") ? "chart.bar.fill" : "music.note.list", list.name, about(list), list.note, isOn: chosen.contains(list.id)) {
                            if chosen.remove(list.id) == nil { chosen.insert(list.id) }
                        }
                        .accessibilityIdentifier("choose-" + list.name)
                    }
                    if !haul.albums.isEmpty { row("square.stack.fill", "Albums", names(haul.albums), nil, isOn: albums) { albums.toggle() } }
                    if !haul.artists.isEmpty { row("music.mic", "Artists", names(haul.artists), nil, isOn: artists) { artists.toggle() } }
                    if !haul.listens.isEmpty { row("sparkles", "What you’ve listened to", "\(haul.listens.count.formatted()) plays. Your mixes start from them.", nil, isOn: history) { history.toggle() } }
                }
                .padding(.horizontal, 12).padding(.vertical, 8)
            }
            .background(Backdrop())
            .safeAreaInset(edge: .bottom) {
                Button { Transfer.shared.bring(haul, chosen, albums: albums, artists: artists, history: history) } label: { Text(label).frame(maxWidth: .infinity).contentTransition(.numericText()) }
                    .buttonStyle(SilverButton()).disabled(isEmpty).accessibilityIdentifier("transfer-go")
                    .padding(.horizontal, 20).padding(.vertical, 12)
                    .background { LinearGradient(colors: [.clear, Theme.ink.opacity(0.9)], startPoint: .top, endPoint: .bottom).ignoresSafeArea() }
            }
            .animation(Motion.touch, value: chosen)
            .navigationTitle("What comes along?").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .primaryAction) { if haul.lists.count > 1 { Button(isAll ? "None" : "All") { chosen = isAll ? [] : Set(haul.lists.map(\.id)) } } }
            }
        }
        .interactiveDismissDisabled(haul.lists.count > 3)
    }

    private func about(_ list: Haul.List) -> String {
        let count = list.tunes.count == 1 ? "1 song" : "\(list.tunes.count.formatted()) songs"
        return count + " · " + list.tunes.prefix(3).map(\.title).joined(separator: ", ")
    }
    private func names(_ tunes: [Tune]) -> String { "\(tunes.count.formatted()) · " + tunes.prefix(4).map(\.title).joined(separator: ", ") }

    private func row(_ symbol: String, _ title: String, _ detail: String, _ note: String?, isOn: Bool, _ tap: @escaping () -> Void) -> some View {
        Button { Feel.tick(); tap() } label: {
            HStack(spacing: 14) {
                Image(systemName: symbol).font(.body.weight(.semibold)).foregroundStyle(Theme.silver)
                    .frame(width: 46, height: 46).background(.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                VStack(alignment: .leading, spacing: 3) {
                    Text(title).lineLimit(1)
                    Text(detail).font(.footnote).foregroundStyle(.secondary).lineLimit(1)
                    if let note { Text(note).font(.caption).foregroundStyle(.tertiary).lineLimit(2) }
                }
                Spacer(minLength: 8)
                Image(systemName: isOn ? "checkmark.circle.fill" : "circle").font(.title2).foregroundStyle(isOn ? AnyShapeStyle(Theme.silver) : AnyShapeStyle(.tertiary)).scaleEffect(isOn ? 1 : 0.92)
            }
            .padding(.horizontal, 8).padding(.vertical, 8).contentShape(Rectangle())
        }
        .buttonStyle(.plain).accessibilityAddTraits(isOn ? .isSelected : [])
    }
}

// MARK: How far it is

/// Shown on the transfer page and in the library while the songs are being found.
struct FindingCard: View {
    @EnvironmentObject private var library: Library
    @ObservedObject private var transfer = Transfer.shared
    @ObservedObject private var store = MusicStore.shared

    var body: some View {
        let doubts = transfer.doubts.count
        if transfer.isFinding || transfer.report != nil || transfer.stopped != nil || doubts > 0 {
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 14) {
                    covers
                    VStack(alignment: .leading, spacing: 3) {
                        Text(transfer.isFinding ? "Finding your songs" : transfer.stopped != nil ? "Not all songs were looked up" : doubts > 0 ? "Your music is here" : "All of it is here").font(.subheadline.weight(.semibold))
                        Text(detail).font(.footnote).foregroundStyle(.secondary).monospacedDigit().contentTransition(.numericText()).fixedSize(horizontal: false, vertical: true)
                    }
                    Spacer(minLength: 0)
                    if transfer.stopped != nil { Button("Go on") { transfer.resume() }.font(.subheadline.weight(.medium)).buttonStyle(GlassButton()) }
                }
                if transfer.isFinding {
                    GeometryReader { room in
                        Capsule().fill(.white.opacity(0.1)).overlay(alignment: .leading) { Capsule().fill(Theme.silver).frame(width: max(6, room.size.width * share)) }
                    }
                    .frame(height: 5).accessibilityHidden(true)
                }
                if doubts > 0 {
                    Button { library.music.append(.doubts) } label: {
                        HStack {
                            Text(doubts == 1 ? "1 song needs a look" : "\(doubts) songs need a look")
                            Spacer()
                            Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary)
                        }
                        .font(.subheadline.weight(.medium)).padding(.horizontal, 14).frame(height: 42).contentShape(Rectangle())
                    }
                    .buttonStyle(TileButton()).accessibilityIdentifier("transfer-doubts")
                }
            }
            .padding(14).pane(18)
            .animation(Motion.swap, value: transfer.done)
            .animation(Motion.swap, value: transfer.isFinding)
            .accessibilityElement(children: .contain).accessibilityIdentifier(transfer.isFinding ? "finding" : "found")
        }
    }

    private var share: CGFloat { transfer.total == 0 ? 0 : CGFloat(transfer.done) / CGFloat(transfer.total) }
    private var detail: String {
        if transfer.isFinding { return "\(transfer.done.formatted()) of \(transfer.total.formatted()). You can already play everything." }
        return transfer.stopped ?? transfer.report.map { $0.prefix(1).uppercased() + $0.dropFirst() + "." } ?? "A few names could stand for several songs."
    }

    /// The last covers, each landing on top of the ones before.
    private var covers: some View {
        ZStack {
            if transfer.latest.isEmpty { Image(systemName: "music.note.list").foregroundStyle(Theme.silver).frame(width: 46, height: 46).background(.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 10, style: .continuous)) }
            ForEach(Array(transfer.latest.prefix(3).enumerated()).reversed(), id: \.element.id) { place, tune in
                CoverView(tune: tune, size: 46, radius: 9)
                    .shadow(color: .black.opacity(0.4), radius: 4, y: 2)
                    .rotationEffect(.degrees(Double(place) * 7)).offset(x: CGFloat(place) * 5, y: CGFloat(place) * -2).scaleEffect(1 - CGFloat(place) * 0.08)
                    .transition(.asymmetric(insertion: .scale(scale: 1.5).combined(with: .opacity), removal: .opacity))
            }
        }
        .frame(width: 60, height: 52, alignment: .leading)
    }
}

// MARK: What needs a look

struct DoubtsView: View {
    @EnvironmentObject private var library: Library
    @ObservedObject private var transfer = Transfer.shared
    @ObservedObject private var store = MusicStore.shared
    @State private var open: String?

    var body: some View {
        let doubts = transfer.doubts
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 12) {
                if doubts.isEmpty {
                    VStack(spacing: 10) {
                        Image(systemName: "checkmark.circle").font(.system(size: 44, weight: .light)).foregroundStyle(Theme.silver)
                        Text("Nothing left to look at").font(.headline)
                    }
                    .frame(maxWidth: .infinity).padding(.top, 80)
                } else {
                    Text("These could be several songs. Tap a cover to listen, and the tick to choose.").font(.subheadline).foregroundStyle(.secondary)
                    Button { Feel.tap(); transfer.settleAll() } label: { Text("Use the first one everywhere").frame(maxWidth: .infinity) }.buttonStyle(GlassButton()).accessibilityIdentifier("settle-all")
                }
                ForEach(doubts) { doubt in card(doubt).transition(.scale(scale: 0.95).combined(with: .opacity)) }
            }
            .padding(.horizontal, 20).padding(.vertical, 8)
            .animation(Motion.swap, value: doubts.count)
            .animation(Motion.swap, value: open)
        }
        .navigationTitle("Which one is it?").navigationBarTitleDisplayMode(.inline)
    }

    private func card(_ doubt: Transfer.Doubt) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(doubt.name.title).font(.subheadline.weight(.semibold))
                    Text([doubt.name.artist, doubt.name.album].compactMap { $0 }.joined(separator: " · ")).font(.footnote).foregroundStyle(.secondary).lineLimit(1)
                }
                Spacer(minLength: 8)
                Menu {
                    Button { library.music.append(.search) } label: { Label("Search myself", systemImage: "magnifyingglass") }
                    Button(role: .destructive) { transfer.leaveOut(doubt) } label: { Label("Leave it out", systemImage: "trash") }
                } label: { Image(systemName: "ellipsis").foregroundStyle(.secondary).frame(width: 34, height: 28).contentShape(Rectangle()) }
                    .accessibilityLabel("More")
            }
            if doubt.options.isEmpty { Text("Nothing like it was found.").font(.footnote).foregroundStyle(.secondary) }
            ForEach(doubt.options.prefix(open == doubt.id ? 6 : 2)) { song in option(song, doubt) }
            if doubt.options.count > 2, open != doubt.id { Button("\(doubt.options.count - 2) more") { open = doubt.id }.font(.footnote.weight(.medium)).foregroundStyle(.secondary) }
        }
        .padding(14).pane(18)
    }

    private func option(_ song: Tune, _ doubt: Transfer.Doubt) -> some View {
        HStack(spacing: 12) {
            Button { Go.tap(song, library) } label: { CoverView(tune: song, size: 44, radius: 8) }.buttonStyle(.plain).accessibilityLabel("Listen to \(song.title)")
            VStack(alignment: .leading, spacing: 2) {
                Text(song.title).font(.subheadline).lineLimit(1)
                Text(song.line).font(.footnote).foregroundStyle(.secondary).lineLimit(1)
            }
            Spacer(minLength: 0)
            Button { Feel.tick(); transfer.settle(doubt, as: song) } label: { Image(systemName: "checkmark.circle").font(.title2).foregroundStyle(Theme.silver).frame(width: 40, height: 40).contentShape(Rectangle()) }
                .buttonStyle(.plain).accessibilityLabel("Use \(song.title)")
        }
    }
}

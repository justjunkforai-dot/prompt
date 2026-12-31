import AVKit
import SwiftUI

enum MusicRoute: Hashable {
    case page(Tune), link(String), shelf(String, [Tune]), search, playlist(UUID)
    case liked, downloads, files, recent, most, saved
    case mix(String), taste, transfer, doubts
    /// A look back. The number says how many weeks, months or years ago.
    case replay(Replay.Period, Int)
}

@MainActor
enum Go {
    /// What a tap does: songs play, everything else opens.
    static func tap(_ tune: Tune, among tunes: [Tune] = [], from spot: String? = nil, _ library: Library) {
        guard tune.plays else {
            Zoom.sources[.page(tune)] = spot
            return library.music.append(.page(tune))
        }
        Feel.tap()
        guard Offline.shared.canPlay(tune) else { return Player.shared.say("“\(tune.title)” isn't on this iPhone, and you're offline.") }
        if tunes.count > 1, let place = tunes.firstIndex(of: tune) { Player.shared.play(tunes, at: place) } else { Player.shared.play([tune]) }
    }
    /// Opens a page from anywhere, also from the big player.
    static func open(_ tune: Tune, _ library: Library) {
        Player.shared.isOpen = false
        library.tab = .music
        Zoom.sources[.page(tune)] = nil
        if library.music.last != .page(tune) { library.music.append(.page(tune)) }
    }
}

func clockText(_ seconds: Double) -> String {
    guard seconds.isFinite, seconds >= 0 else { return "0:00" }
    let s = Int(seconds)
    return s >= 3600 ? String(format: "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String(format: "%d:%02d", s / 60, s % 60)
}

/// Everything that can be done with a song, album, artist or playlist.
struct TuneMenu: View {
    let tune: Tune
    @EnvironmentObject private var library: Library
    @ObservedObject private var store = MusicStore.shared

    var body: some View {
        if tune.plays {
            Button { Put.next([tune]) } label: { Label("Play next", systemImage: "text.line.first.and.arrowtriangle.forward") }
            Button { Put.last([tune]) } label: { Label("Add to queue", systemImage: "text.append") }
            Button { store.toggleLike(tune) } label: { Label(store.likes(tune) ? "Remove from liked" : "Like", systemImage: store.likes(tune) ? "heart.slash" : "heart") }
            Button { library.filing = .init(tunes: [tune]) } label: { Label("Add to playlist…", systemImage: "music.note.list") }
            if !tune.isLive {
                if tune.source != "file" {
                    Menu { KeepButtons(tunes: [tune]) } label: { Label("Download", systemImage: "arrow.down.circle") }
                }
                Button { Player.shared.startRadio(tune) } label: { Label("Similar songs", systemImage: "dot.radiowaves.left.and.right") }
                Menu {
                    Button { ForYou.shared.block(song: tune); Player.shared.say("This song won't be suggested again") } label: { Label("This song", systemImage: "hand.thumbsdown") }
                    if let artist = tune.artist?.components(separatedBy: ", ").first {
                        Button { ForYou.shared.block(artistOf: tune); Player.shared.say("\(artist) won't be suggested again") } label: { Label("Everything by \(artist)", systemImage: "person.slash") }
                    }
                } label: { Label("Don't suggest", systemImage: "hand.thumbsdown") }
            }
        } else {
            Button { store.toggleSaved(tune) } label: { Label(store.keeps(tune) ? "Remove from library" : "Save to library", systemImage: store.keeps(tune) ? "bookmark.slash" : "bookmark") }
        }
        Divider()
        if tune.kind != "artist", let artist = tune.artistPage { Button { Go.open(artist, library) } label: { Label("Go to artist", systemImage: "music.mic") } }
        if tune.kind != "album", let album = tune.albumPage { Button { Go.open(album, library) } label: { Label("Go to album", systemImage: "square.stack") } }
        if let file = store.file(of: tune)?.url ?? tune.fileURL {
            ShareLink(item: file) { Label("Share the file", systemImage: "square.and.arrow.up") }
        }
        if let page = tune.page { ShareLink(item: page) { Label("Share link", systemImage: "link") } }
        if tune.plays, !tune.isLive { Button { library.details = tune } label: { Label("Song details", systemImage: "info.circle") } }
        if store.file(of: tune) != nil {
            Button(role: .destructive) {
                do { try store.removeDownload(tune); library.version += 1 } catch { library.failure = error.localizedDescription }
            } label: { Label("Delete the download", systemImage: "trash") }
        }
    }
}

/// The formats a song or a whole list can be saved in.
struct KeepButtons: View {
    let tunes: [Tune]
    var folder: String?
    /// Something was chosen.
    var done: () -> Void = {}
    @EnvironmentObject private var library: Library

    var body: some View {
        ForEach(SongFormat.allCases.filter { $0 != .mp4 }) { format in
            Button { keep(format) } label: { Label(format.name, systemImage: format.symbol); Text(format.about) }
                .accessibilityIdentifier("save-" + format.rawValue)
        }
        Menu {
            Button("Best that plays everywhere") { keep(.mp4) }
            Button("Largest there is (4K if it exists)") { keep(.mp4, height: -1) }
            Button("720p") { keep(.mp4, height: 720) }
            Button("480p") { keep(.mp4, height: 480) }
        } label: { Label("MP4 video", systemImage: "film") }
    }

    private func keep(_ format: SongFormat, height: Int = 0) { library.keep(tunes, as: format, height: height, folder: folder); done() }
}

/// One line in a list.
struct TuneRow: View {
    let tune: Tune
    /// The songs around it, which play after it.
    var among: [Tune] = []
    var numbered = false
    @EnvironmentObject private var library: Library
    @ObservedObject private var store = MusicStore.shared
    @ObservedObject private var player = Player.shared
    @ObservedObject private var offline = Offline.shared
    @State private var spot = UUID().uuidString

    private var isCurrent: Bool { player.tune?.id == tune.id && tune.plays }

    var body: some View {
        HStack(spacing: 12) {
            Button { if isCurrent { player.isOpen = true } else { Go.tap(tune, among: among, from: spot, library) } } label: {
                HStack(spacing: 12) {
                    if numbered, let number = tune.number {
                        ZStack { if isCurrent { PlayingBars(moving: player.isPlaying) } else { Text("\(number)").font(.callout.monospacedDigit()).foregroundStyle(.secondary) } }.frame(width: 28, height: 44)
                    } else {
                        CoverView(tune: tune, size: 48, radius: 8)
                            .overlay { if isCurrent { RoundedRectangle(cornerRadius: 8, style: .continuous).fill(.black.opacity(0.55)).overlay { PlayingBars(moving: player.isPlaying) }.transition(.opacity) } }
                            .zoomSource(spot)
                    }
                    VStack(alignment: .leading, spacing: 2) {
                        HStack(spacing: 5) {
                            Text(tune.title).font(.body.weight(isCurrent ? .semibold : .regular)).lineLimit(1)
                            if tune.explicit == true { Image(systemName: "e.square.fill").font(.caption2).foregroundStyle(.secondary).accessibilityLabel("Explicit") }
                        }
                        if !line.isEmpty || store.all.downloads[tune.id] != nil {
                            HStack(spacing: 5) {
                                if store.all.downloads[tune.id] != nil { Image(systemName: "arrow.down.circle.fill").font(.caption2).foregroundStyle(.secondary).accessibilityLabel("Downloaded") }
                                Text(line).font(.footnote).foregroundStyle(.secondary).lineLimit(1)
                            }
                        }
                    }
                    Spacer(minLength: 0)
                    if let length = tune.duration, length > 0, tune.plays { Text(clockText(length)).font(.footnote.monospacedDigit()).foregroundStyle(.tertiary) }
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(PressedRow())
            .accessibilityIdentifier("tune-" + tune.title)
            Menu { TuneMenu(tune: tune) } label: { Image(systemName: "ellipsis").frame(width: 30, height: 44).contentShape(Rectangle()) }
                .foregroundStyle(.secondary).accessibilityLabel("More about \(tune.title)")
        }
        .frame(minHeight: 56)
        .opacity(tune.plays && !offline.canPlay(tune) ? 0.38 : 1)
        .animation(Motion.fade, value: isCurrent)
        .contextMenu { TuneMenu(tune: tune) }
    }

    private var line: String {
        if tune.isLive { return tune.detail ?? "Live radio" }
        if !tune.plays { return [tune.kind.capitalized, tune.kind == "artist" ? nil : tune.detail ?? tune.artist].compactMap { $0 }.joined(separator: " · ") }
        let by = numbered ? tune.artist ?? "" : tune.line
        return tune.kind == "video" && tune.detail != nil ? [by, tune.detail ?? ""].filter { !$0.isEmpty }.joined(separator: " · ") : by
    }
}

/// A cover with its name, for the rows that scroll sideways.
struct TuneCard: View {
    let tune: Tune
    var width: CGFloat = 148
    @EnvironmentObject private var library: Library
    @State private var spot = UUID().uuidString

    var body: some View {
        Button { Go.tap(tune, from: spot, library) } label: {
            VStack(alignment: tune.kind == "artist" ? .center : .leading, spacing: 7) {
                CoverView(tune: tune, size: width, radius: 12)
                    // Drawn once, together with the shape. A real shadow would be worked out again for every picture while the row scrolls.
                    .background { RoundedRectangle(cornerRadius: tune.kind == "artist" ? width / 2 : 12, style: .continuous).fill(Color(white: 0.09).shadow(.drop(color: .black.opacity(0.3), radius: 8, y: 5))) }
                    .zoomSource(spot)
                VStack(alignment: tune.kind == "artist" ? .center : .leading, spacing: 2) {
                    Text(tune.title).font(.subheadline.weight(.medium)).lineLimit(1)
                    Text(tune.line).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                }
            }
            .frame(width: width, alignment: tune.kind == "artist" ? .center : .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressedCard())
        .accessibilityIdentifier("card-" + tune.title)
        .contextMenu { TuneMenu(tune: tune) }
    }
}

struct PressedCard: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.scaleEffect(configuration.isPressed ? 0.945 : 1).opacity(configuration.isPressed ? 0.78 : 1)
            .animation(configuration.isPressed ? .easeOut(duration: 0.14) : .spring(response: 0.38, dampingFraction: 0.6), value: configuration.isPressed)
    }
}

struct PressedRow: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .background { RoundedRectangle(cornerRadius: 12, style: .continuous).fill(.white.opacity(configuration.isPressed ? 0.09 : 0)).padding(.horizontal, -7).padding(.vertical, -5) }
            .scaleEffect(configuration.isPressed ? 0.982 : 1)
            .animation(configuration.isPressed ? .easeOut(duration: 0.1) : .spring(response: 0.36, dampingFraction: 0.7), value: configuration.isPressed)
    }
}

/// A titled part of a page: songs in columns, the rest as covers, moods as pills.
struct ShelfView: View {
    let shelf: Shelf
    /// Songs below each other instead of in columns.
    var stacked = false
    /// Whether the songs belong together and play one after the other.
    var together = true
    /// How many rows come in before these.
    var after = 0
    @EnvironmentObject private var library: Library
    @Environment(\.arrived) private var arrived
    @ScaledMetric(relativeTo: .body) private var row: CGFloat = 56
    @ScaledMetric(relativeTo: .body) private var pill: CGFloat = 44

    private var isMoods: Bool { shelf.items.first?.kind == "mood" }
    private var isSongs: Bool { shelf.items.filter(\.plays).count * 2 > shelf.items.count }
    private var hasMore: Bool { shelf.more != nil || shelf.items.count > (stacked ? 6 : 12) && !isMoods }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if !shelf.title.isEmpty {
                HStack {
                    Text(shelf.title).font(.title2.weight(.bold)).accessibilityAddTraits(.isHeader)
                    Spacer()
                    if hasMore {
                        Button("See all") { library.music.append(shelf.more.map { .page($0) } ?? .shelf(shelf.title, shelf.items)) }.font(.subheadline).foregroundStyle(.secondary)
                    }
                }
                .padding(.horizontal, 20)
                .cascades(after, arrived)
            }
            if isMoods { moods } else if isSongs, stacked { stack } else if isSongs { columns } else { cards }
        }
    }

    private var stack: some View {
        LazyVStack(spacing: 2) {
            ForEach(shelf.title.isEmpty ? shelf.items : Array(shelf.items.prefix(6))) { TuneRow(tune: $0, among: together ? shelf.items : []).cascades($0, in: shelf.items, arrived, after: after + 1) }
        }
        .padding(.horizontal, 20)
    }

    private var columns: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            LazyHGrid(rows: Array(repeating: GridItem(.fixed(max(56, row)), spacing: 2), count: min(4, shelf.items.count)), spacing: 18) {
                ForEach(shelf.items.prefix(24)) { TuneRow(tune: $0, among: shelf.items).frame(width: 310).cascades($0, in: shelf.items, arrived, after: after + 1) }
            }
            .snapTargets().padding(.horizontal, 20)
        }
        .snaps()
    }

    private var cards: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            LazyHStack(alignment: .top, spacing: 14) { ForEach(shelf.items.prefix(24)) { TuneCard(tune: $0).cascades($0, in: shelf.items, arrived, after: after + 1, rise: 22).recedes() } }.snapTargets().padding(.horizontal, 20).padding(.bottom, 8)
        }
        .snaps()
    }

    private var moods: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            LazyHGrid(rows: Array(repeating: GridItem(.fixed(max(44, pill)), spacing: 10), count: 3), spacing: 10) {
                ForEach(shelf.items) { mood in
                    Button { library.music.append(.page(mood)) } label: { Text(mood.title).font(.subheadline.weight(.medium)).padding(.horizontal, 18).frame(maxWidth: .infinity, minHeight: 44, alignment: .leading) }
                        .buttonStyle(TileButton())
                        .cascades(mood, in: shelf.items, arrived, after: after + 1, rise: 14)
                }
            }
            .padding(.horizontal, 20)
        }
    }
}

/// Shown while something is fetched, and when it doesn't come.
struct Waiting: View {
    var problem: Downloader.Problem?
    /// What it will look like. Nil shows a wheel.
    var shape: Skeleton.Kind?
    var retry: () -> Void
    @State private var signingIn = false

    var body: some View { if problem == nil, let shape { Skeleton(kind: shape) } else { message } }

    private var message: some View {
        VStack(spacing: 14) {
            if let problem {
                Image(systemName: "wifi.exclamationmark").font(.largeTitle).foregroundStyle(Theme.silver)
                Text(problem.message).font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
                Button("Try again", action: retry).buttonStyle(GlassButton())
                if problem.browser { Button("Sign in to YouTube") { signingIn = true }.font(.subheadline) }
            } else {
                ProgressView().controlSize(.large)
            }
        }
        .padding(32).frame(maxWidth: .infinity, minHeight: 280)
        .fullScreenCover(isPresented: $signingIn, onDismiss: retry) { BrowserView(start: Music.signInPage) { _, _, _ in signingIn = false } }
    }
}

extension Music {
    static let signInPage = URL(string: "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fwww.youtube.com%2F")!
}

extension Error {
    var problem: Downloader.Problem { self as? Downloader.Problem ?? Downloader.Problem(message: localizedDescription) }
}

/// The system's own menu for speakers, headphones and Apple TVs.
struct AirPlayButton: UIViewRepresentable {
    func makeUIView(context: Context) -> AVRoutePickerView {
        let view = AVRoutePickerView()
        view.tintColor = .white.withAlphaComponent(0.75)
        view.activeTintColor = .white
        view.prioritizesVideoDevices = false
        return view
    }
    func updateUIView(_ view: AVRoutePickerView, context: Context) {}
}

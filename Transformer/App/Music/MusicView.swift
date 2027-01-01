import AVFoundation
import PhotosUI
import SwiftUI

/// The front page, kept between visits so it's there at once.
@MainActor
final class MusicFront: ObservableObject {
    static let shared = MusicFront()
    @Published private(set) var page: MusicPage?
    @Published private(set) var problem: Downloader.Problem?
    /// When there was something to show for the first time.
    private(set) var arrived = Date.distantPast
    private var date = Date.distantPast
    private var loading = false
    private static let file = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("music-home.json")

    private init() {
        if let data = try? Data(contentsOf: Self.file) { page = try? JSONDecoder().decode(MusicPage.self, from: data) }
    }

    func load(again: Bool = false) async {
        // Whoever began may be stopped before it's done, and then it's up to the next one.
        if loading {
            let before = date
            while loading, !Task.isCancelled { try? await Task.sleep(nanoseconds: 200_000_000) }
            if Task.isCancelled || date != before || problem != nil { return }
        }
        guard !loading, !Offline.shared.isOn, again || Date().timeIntervalSince(date) > 3600 * 2 else { return }
        loading = true
        problem = nil
        defer { loading = false }
        do {
            let new = try await Music.home()
            if page == nil { arrived = Date() }
            page = new
            date = Date()
            try? JSONEncoder().encode(new).write(to: Self.file)
        } catch is CancellationError {} catch { problem = error.problem }
    }
}

struct MusicView: View {
    @EnvironmentObject private var library: Library
    @AppStorage("music-part") private var part = "discover"
    @State private var settings = false
    @State private var room = CGSize(width: 390, height: 700)
    @ObservedObject private var offline = Offline.shared
    @Namespace private var space

    /// How tall the picture on an artist's page is. Lying down, the name and the play button should still be on the screen.
    private var heroHeight: CGFloat {
        if room.width > room.height { return max(200, (room.height * 0.7).rounded()) }
        return min(460, (room.width * 1.08).rounded())
    }

    var body: some View {
        NavigationStack(path: $library.music) {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 26) {
                    Button { library.music.append(.search) } label: {
                        HStack(spacing: 10) {
                            Image(systemName: "magnifyingglass")
                            Text("Songs, artists, albums or a link")
                            Spacer(minLength: 0)
                        }
                        .foregroundStyle(.secondary).padding(.horizontal, 16).frame(height: 48).contentShape(Rectangle())
                    }
                    .buttonStyle(TileButton()).padding(.horizontal, 20).accessibilityIdentifier("music-search")
                    Picker("Show", selection: $part) { Text("Discover").tag("discover"); Text("Library").tag("library") }
                        .pickerStyle(.segmented).padding(.horizontal, 20)
                    if part == "discover" { DiscoverView().transition(.opacity) } else { MusicLibraryView().transition(.opacity) }
                }
                .padding(.vertical, 8)
                .animation(Motion.fade, value: part)
            }
            .refreshable { if part == "discover" { async let mixes: Void = ForYou.shared.refresh(); await MusicFront.shared.load(again: true); await mixes } }
            .endsAboveBars()
            .background(Backdrop())
            .navigationTitle("Music")
            .toolbar {
                ToolbarItem(placement: .primaryAction) {
                    Button { settings = true } label: { Image(systemName: "slider.horizontal.3") }.accessibilityLabel("Music settings")
                }
            }
            .navigationDestination(for: MusicRoute.self) { route in
                Group {
                    switch route {
                    case .page(let tune): MusicPageView(title: tune.title, art: tune, load: { try await Music.open(tune) })
                    case .link(let url): MusicPageView(title: "Link", art: nil, load: { try await Music.link(url) })
                    case .shelf(let title, let tunes): SongList(title: title, kind: .fixed(tunes))
                    case .search: SearchView()
                    case .playlist(let id): PlaylistView(id: id)
                    case .liked: SongList(title: "Liked songs", kind: .liked)
                    case .downloads: SongList(title: "Downloads", kind: .downloads)
                    case .files: SongList(title: "On this iPhone", kind: .files)
                    case .recent: SongList(title: "Recently played", kind: .recent)
                    case .most: SongList(title: "Most played", kind: .most)
                    case .saved: SongList(title: "Saved", kind: .saved)
                    case .mix(let id): MixView(id: id)
                    case .taste: TasteView()
                    case .transfer: TransferView()
                    case .doubts: DoubtsView()
                    case .replay(let period, let back): ReplayView(period: period, back: back)
                    }
                }
                .endsAboveBars()
                .background(Backdrop())
                .zoomsFrom(route)
            }
        }
        .environment(\.zoomSpace, space)
        .environment(\.heroHeight, heroHeight)
        .background { GeometryReader { now in Color.clear.onAppear { room = now.size }.onChange(of: now.size) { room = $0 } } }
        .sheet(isPresented: $settings) { MusicSettings().asSheet() }
        // Songs that were still being looked up when the app was closed.
        .task(id: offline.isOn) { try? await Task.sleep(nanoseconds: 3_000_000_000); if !Task.isCancelled { Transfer.shared.resume() } }
    }
}

struct DiscoverView: View {
    @ObservedObject private var front = MusicFront.shared
    @ObservedObject private var store = MusicStore.shared
    @ObservedObject private var offline = Offline.shared
    @State private var arrived = Date()
    @State private var today = Date()

    var body: some View { Group { if offline.isOn { OfflineView() } else { online } }.environment(\.arrived, max(arrived, front.arrived)) }

    private var online: some View {
        Group {
            if let period = ReplayCard.occasion(today) { ReplayCard(period: period) }
            ForYouView()
            if store.all.recent.count > 2 { ShelfView(shelf: Shelf(title: "Play again", items: Array(store.all.recent.prefix(24))), after: 5) }
            if let page = front.page {
                ForEach(page.shelves) { ShelfView(shelf: $0).transition(.opacity) }
            } else {
                Waiting(problem: front.problem, shape: .shelves) { Task { await front.load(again: true) } }
            }
        }
        .task { await front.load() }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.willEnterForegroundNotification)) { _ in today = Date(); Task { await front.load() } }
    }
}

// MARK: Library

struct MusicLibraryView: View {
    @EnvironmentObject private var library: Library
    @ObservedObject private var store = MusicStore.shared
    @State private var naming = false
    @State private var text = ""
    @ObservedObject private var offline = Offline.shared
    @State private var arrived = Date()

    var body: some View {
        VStack(alignment: .leading, spacing: 26) {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 12)], spacing: 12) {
                tile("Liked songs", "heart.fill", store.all.liked.count, .liked).cascades(0, arrived)
                tile("Downloads", "arrow.down.circle.fill", store.downloads.count, .downloads).cascades(1, arrived)
                tile("On this iPhone", "iphone", nil, .files).cascades(2, arrived)
                tile("Recently played", "clock.fill", store.all.recent.count, .recent).cascades(3, arrived)
                tile("Most played", "chart.bar.fill", nil, .most).cascades(4, arrived)
                tile("Saved", "bookmark.fill", store.all.saved.count, .saved).cascades(5, arrived)
            }
            ReplayRow().cascades(6, arrived)
            Toggle(isOn: $offline.isChosen) {
                HStack(spacing: 12) {
                    Image(systemName: "airplane").foregroundStyle(Theme.silver)
                    VStack(alignment: .leading, spacing: 2) { Text("Offline mode").font(.subheadline.weight(.medium)); Text("Only plays what's on this iPhone").font(.caption).foregroundStyle(.secondary) }
                }
            }
            .padding(.horizontal, 16).padding(.vertical, 11).pane(16).accessibilityIdentifier("offline-switch").cascades(7, arrived)
            VStack(alignment: .leading, spacing: 10) {
                Text("Playlists").font(.title3.weight(.semibold)).accessibilityAddTraits(.isHeader)
                HStack(spacing: 10) {
                    Button { text = ""; naming = true } label: { Label("New", systemImage: "plus").frame(maxWidth: .infinity, minHeight: 46) }.buttonStyle(TileButton())
                    Button { library.music.append(.transfer) } label: { Label("Transfer", systemImage: "arrow.down.to.line").frame(maxWidth: .infinity, minHeight: 46) }.buttonStyle(TileButton()).accessibilityIdentifier("transfer")
                }
                .font(.subheadline.weight(.medium))
                if store.all.playlists.isEmpty {
                    Text("Make a playlist, or bring yours from Apple Music, Spotify and other apps with Transfer.").font(.footnote).foregroundStyle(.secondary).padding(.top, 4)
                }
                FindingCard()
                FreshRow()
                ForEach(store.all.playlists) { list in
                    Button { library.music.append(.playlist(list.id)) } label: {
                        HStack(spacing: 14) {
                            PlaylistCover(tunes: list.tunes, picture: list.picture).frame(width: 54, height: 54)
                            VStack(alignment: .leading, spacing: 3) {
                                Text(list.name).lineLimit(1)
                                Text(list.tunes.count == 1 ? "1 song" : "\(list.tunes.count) songs").font(.footnote).foregroundStyle(.secondary)
                            }
                            Spacer(minLength: 0)
                            Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary)
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain).accessibilityIdentifier("playlist-" + list.name)
                    .cascades(8 + (store.all.playlists.prefix(5).firstIndex { $0.id == list.id } ?? 99), arrived)
                    .contextMenu {
                        Button { Player.shared.play(list.tunes) } label: { Label("Play", systemImage: "play") }
                        Button { Player.shared.play(list.tunes, shuffled: true) } label: { Label("Shuffle", systemImage: "shuffle") }
                        Button { Put.last(list.tunes) } label: { Label("Add to queue", systemImage: "text.append") }
                        Button(role: .destructive) { Player.shared.say("Deleted “\(list.name)”", undo: store.deletePlaylist(list.id)) } label: { Label("Delete playlist", systemImage: "trash") }
                    }
                }
            }
        }
        .padding(.horizontal, 20)
        .alert("New playlist", isPresented: $naming) {
            TextField("Name", text: $text)
            Button("Create") { library.music.append(.playlist(store.makePlaylist(text).id)) }
            Button("Cancel", role: .cancel) {}
        }
    }

    private func tile(_ name: String, _ symbol: String, _ count: Int?, _ route: MusicRoute) -> some View {
        Button { library.music.append(route) } label: {
            VStack(alignment: .leading, spacing: 12) {
                Image(systemName: symbol).font(.title3).foregroundStyle(Theme.silver)
                HStack {
                    Text(name).font(.subheadline.weight(.medium)).lineLimit(1).minimumScaleFactor(0.8)
                    Spacer(minLength: 4)
                    if let count, count > 0 { Text("\(count)").font(.footnote.monospacedDigit()).foregroundStyle(.secondary) }
                }
            }
            .padding(14).contentShape(Rectangle())
        }
        .buttonStyle(TileButton()).accessibilityIdentifier("library-" + name)
    }
}

/// Four covers in one, like record shops used to do, unless the playlist has a picture of its own.
struct PlaylistCover: View {
    let tunes: [Tune]
    var picture: String?
    var body: some View {
        let covers = tunes.filter { $0.art != nil }.prefix(4)
        if let picture { CoverView(tune: Self.tune(picture)) } else if covers.count == 4 {
            Grid(horizontalSpacing: 0, verticalSpacing: 0) {
                GridRow { CoverView(tune: covers[0], radius: 0); CoverView(tune: covers[1], radius: 0) }
                GridRow { CoverView(tune: covers[2], radius: 0); CoverView(tune: covers[3], radius: 0) }
            }
            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
        } else { CoverView(tune: covers.first ?? Tune(kind: "playlist", source: "own", key: "", title: "")) }
    }
    /// Covers belong to songs, so the picture dresses up as one.
    static func tune(_ picture: String) -> Tune { Tune(kind: "playlist", source: "own", key: picture, title: "", art: picture) }
}

/// Play and shuffle, above every list.
struct PlayButtons: View {
    let tunes: [Tune]
    var body: some View {
        HStack(spacing: 12) {
            Button { Feel.tap(); Player.shared.play(tunes) } label: { Label("Play", systemImage: "play.fill").frame(maxWidth: .infinity) }.buttonStyle(SilverButton()).accessibilityIdentifier("play-all")
            Button { Feel.tap(); Player.shared.play(tunes, shuffled: true) } label: { Label("Shuffle", systemImage: "shuffle").frame(maxWidth: .infinity) }.buttonStyle(GlassButton()).accessibilityIdentifier("shuffle-all")
        }
        .disabled(tunes.isEmpty)
    }
}

// MARK: Lists

enum Order: String, CaseIterable, Identifiable {
    case own, title, artist, album, longest, shortest
    var id: String { rawValue }
    var name: String { self == .own ? "Own order" : rawValue.capitalized }
    func sort(_ tunes: [Tune]) -> [Tune] {
        func by(_ text: (Tune) -> String) -> [Tune] {
            tunes.enumerated().sorted { a, b in
                let order = text(a.element).localizedStandardCompare(text(b.element))
                return order == .orderedSame ? a.offset < b.offset : order == .orderedAscending
            }.map(\.element)
        }
        switch self {
        case .own: return tunes
        case .title: return by { $0.title }
        case .artist: return by { $0.artist ?? "" }
        case .album: return by { $0.album ?? "" }
        case .longest: return tunes.sorted { $0.duration ?? 0 > $1.duration ?? 0 }
        case .shortest: return tunes.sorted { $0.duration ?? .infinity < $1.duration ?? .infinity }
        }
    }
}

struct SortMenu: View {
    @Binding var order: Order
    var body: some View {
        Menu { Picker("Sort", selection: $order) { ForEach(Order.allCases) { Text($0.name).tag($0) } } } label: { Label("Sort", systemImage: "arrow.up.arrow.down") }
    }
}

struct SongList: View {
    enum Kind { case fixed([Tune]), liked, downloads, files, recent, most, saved }
    let title: String
    let kind: Kind
    @EnvironmentObject private var library: Library
    @ObservedObject private var store = MusicStore.shared
    @State private var files: [Tune]?
    @State private var filter = ""
    @State private var order = Order.own
    @State private var arrived = Date()
    @State private var picking = SongPicking()

    private var tunes: [Tune] {
        switch kind {
        case .fixed(let tunes): return tunes
        case .liked: return store.all.liked
        case .downloads: return store.downloads
        case .files: return files ?? []
        case .recent: return store.all.recent
        case .most: return store.mostPlayed
        case .saved: return store.all.saved
        }
    }
    private var emptyText: String {
        switch kind {
        case .liked: return "Tap the heart on a song and it appears here."
        case .downloads: return "Songs you download appear here and play without internet. They're also in the Files tab, in the Music folder."
        case .files: return "Songs you add in the Files tab appear here."
        case .recent, .most: return "Play something first."
        case .saved: return "Save albums, artists, playlists and radio stations to find them here."
        case .fixed: return "There's nothing here."
        }
    }

    var body: some View {
        let all = order.sort(tunes), shown = filter.isEmpty ? all : all.filter { ($0.title + " " + $0.line).localizedCaseInsensitiveContains(filter) }, songs = shown.filter(\.plays)
        List {
            if songs.count > 1, !picking.isOn { PlayButtons(tunes: songs).buttonStyle(.plain).padding(.vertical, 8).plainRow() }
            if case .liked = kind, filter.isEmpty, !picking.isOn { KeepOfflineToggle(key: "liked", tunes: all).padding(.vertical, 6).plainRow() }
            ForEach(shown) { tune in
                TuneRow(tune: tune, among: songs).cascades(tune, in: shown, arrived, after: 1).pickable(tune, $picking).plainRow()
                    .swipeActions(edge: .trailing) { if !picking.isOn { remover(tune) } }
                    .swipeActions(edge: .leading) { if tune.plays, !picking.isOn { Button { Put.next([tune], from: .finger) } label: { Label("Play next", systemImage: "text.line.first.and.arrowtriangle.forward") }.tint(Color(white: 0.32)) } }
            }
        }
        .listStyle(.plain).scrollContentBackground(.hidden)
        .searchable(text: $filter, placement: .navigationBarDrawer, prompt: "Find in this list")
        .overlay {
            if case .files = kind, files == nil { ProgressView().controlSize(.large) } else if shown.isEmpty {
                Text(filter.isEmpty ? emptyText : "Nothing matches “\(filter)”").foregroundStyle(.secondary).multilineTextAlignment(.center).padding(40)
            }
        }
        .navigationTitle(title).navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                if picking.isOn { Button("Done") { picking.stop() }.fontWeight(.semibold) } else {
                    Menu { menu(songs, sorts: all.count > 1) } label: { Image(systemName: "ellipsis.circle") }.accessibilityLabel("More")
                }
            }
        }
        .picksSongs($picking, among: songs, folder: title, remover: several)
        .task(id: library.version) { if case .files = kind { await scan() } }
    }

    @ViewBuilder private func menu(_ songs: [Tune], sorts: Bool) -> some View {
        if !songs.isEmpty { Button { picking.start() } label: { Label("Select songs", systemImage: "checkmark.circle") } }
        if sorts { SortMenu(order: $order) }
        if !songs.isEmpty {
            Button { Put.last(songs) } label: { Label("Add all to queue", systemImage: "text.append") }
            Button { library.filing = .init(tunes: songs) } label: { Label("Add all to playlist…", systemImage: "music.note.list") }
            if songs.contains(where: { $0.source != "file" }) { Menu { KeepButtons(tunes: songs, folder: title) } label: { Label("Download all", systemImage: "arrow.down.circle") } }
        }
        if case .recent = kind { Button(role: .destructive) { store.forgetHistory() } label: { Label("Clear history", systemImage: "trash") } }
    }

    @ViewBuilder private func remover(_ tune: Tune) -> some View {
        switch kind {
        case .liked: Button(role: .destructive) { Player.shared.say("Unliked “\(tune.title)”", undo: store.unlike([tune.id])) } label: { Label("Unlike", systemImage: "heart.slash") }
        case .saved: Button(role: .destructive) { Player.shared.say("Removed “\(tune.title)”", undo: store.unsave([tune.id])) } label: { Label("Remove", systemImage: "bookmark.slash") }
        case .downloads:
            Button(role: .destructive) {
                do { try store.removeDownload(tune); library.version += 1 } catch { library.failure = error.localizedDescription }
            } label: { Label("Delete", systemImage: "trash") }
        default: EmptyView()
        }
    }

    /// The same for the picked ones. Liked songs have the heart for that.
    private var several: SongRemover? {
        switch kind {
        case .saved:
            return SongRemover(symbol: "bookmark.slash") { gone in
                let undo = store.unsave(Set(gone.map(\.id)))
                Player.shared.say(gone.count == 1 ? "Removed “\(gone[0].title)”" : "Removed \(gone.count) stations", undo: undo)
            }
        case .downloads:
            return SongRemover(title: "Delete", symbol: "trash", question: { $0 == 1 ? "Delete this download?" : "Delete \($0) downloads?" }) { gone in
                do { for tune in gone { try store.removeDownload(tune) } } catch { library.failure = error.localizedDescription }
                library.version += 1
            }
        default: return nil
        }
    }

    private func scan() async {
        let mine = Set(store.all.downloads.values.map(\.path))
        let found = await Task.detached { LocalMusic.find().filter { !mine.contains($0.key) } }.value
        if files == nil { arrived = Date() }
        files = found.map { LocalMusic.known[$0.id] ?? $0 }
        for (i, tune) in found.enumerated() where LocalMusic.known[tune.id] == nil {
            let better = await LocalMusic.read(tune)
            if Task.isCancelled { return }
            LocalMusic.known[tune.id] = better
            if files?.indices.contains(i) == true, files?[i].id == tune.id { files?[i] = better }
        }
    }
}

extension View {
    func plainRow() -> some View {
        listRowBackground(Color.clear).listRowSeparator(.hidden).listRowInsets(EdgeInsets(top: 1, leading: 20, bottom: 1, trailing: 14))
    }
}

struct PlaylistView: View {
    let id: UUID
    @EnvironmentObject private var library: Library
    @ObservedObject private var store = MusicStore.shared
    @Environment(\.dismiss) private var dismiss
    @State private var renaming = false
    @State private var deleting = false
    @State private var name = ""
    @State private var editing = EditMode.inactive
    @State private var order = Order.own
    @State private var isGone = false
    @State private var arrived = Date()
    @State private var picking = SongPicking()
    @State private var parcel: Parcel?
    @State private var choosing = false
    @State private var photo: PhotosPickerItem?

    var body: some View {
        if let list = store.playlist(id) {
            let shown = order.sort(list.tunes)
            page(list, shown)
                .picksSongs($picking, among: shown, folder: list.name, remover: SongRemover(act: remove))
                .sheet(item: $parcel) { SystemShare(items: $0.items).asSheet() }
                .photosPicker(isPresented: $choosing, selection: $photo, matching: .images)
                .onChange(of: photo) { picked in if let picked { photo = nil; use(picked) } }
        } else { Color.clear }
    }

    private func page(_ list: MusicStore.Playlist, _ shown: [Tune]) -> some View {
        List {
            VStack(spacing: 16) {
                LivelyCover(side: 220, rest: nil) { PlaylistCover(tunes: list.tunes, picture: list.picture) }.measuresScrolling()
                VStack(spacing: 4) {
                    Text(list.name).font(.title2.weight(.bold)).multilineTextAlignment(.center)
                    Text(summary(list.tunes)).font(.footnote).foregroundStyle(.secondary)
                }
                PlayButtons(tunes: shown)
                KeepOfflineToggle(key: id.uuidString, tunes: list.tunes)
            }
            .buttonStyle(.plain).frame(maxWidth: .infinity).padding(.vertical, 12).plainRow()
            if list.tunes.isEmpty {
                VStack(spacing: 14) {
                    Text("Nothing in it yet.").foregroundStyle(.secondary)
                    Button("Find songs") { library.music.append(.search) }.buttonStyle(GlassButton())
                }
                .frame(maxWidth: .infinity).padding(24).plainRow()
            }
            ForEach(shown) { tune in
                TuneRow(tune: tune, among: shown).cascades(tune, in: shown, arrived, after: 1).pickable(tune, $picking).plainRow()
                    .moveDisabled(order != .own || picking.isOn).deleteDisabled(picking.isOn)
            }
                .onDelete { places in remove(places.map { shown[$0] }) }
                .onMove { from, to in store.change(id) { $0.tunes.move(fromOffsets: from, toOffset: to) } }
            if !list.tunes.isEmpty, !editing.isEditing, !picking.isOn { FittingSongs(list: list).plainRow() }
        }
        .listStyle(.plain).scrollContentBackground(.hidden)
        .environment(\.editMode, $editing)
        .namedPage(list.name, $isGone, after: 250).background(PageGlow(tune: list.picture.map(PlaylistCover.tune) ?? list.tunes.first { $0.art != nil }))
        .navigationBarTitleDisplayMode(.inline).navigationTitle("")
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                if editing.isEditing || picking.isOn { Button("Done") { editing = .inactive; picking.stop() }.fontWeight(.semibold) } else {
                    Menu { menu(list) } label: { Image(systemName: "ellipsis.circle") }.accessibilityLabel("More")
                }
            }
        }
        .alert("Rename", isPresented: $renaming) {
            TextField("Name", text: $name)
            Button("Rename") { let clean = name.trimmingCharacters(in: .whitespaces); if !clean.isEmpty { store.change(id) { $0.name = clean } } }
            Button("Cancel", role: .cancel) {}
        }
        .confirmationDialog("Delete “\(list.name)”?", isPresented: $deleting, titleVisibility: .visible) {
            Button("Delete playlist", role: .destructive) { dismiss(); Player.shared.say("Deleted “\(list.name)”", undo: store.deletePlaylist(id)) }
        } message: { Text("Downloaded songs stay on your iPhone.") }
    }

    @ViewBuilder private func menu(_ list: MusicStore.Playlist) -> some View {
        Button { picking.start() } label: { Label("Select songs", systemImage: "checkmark.circle") }.disabled(list.tunes.isEmpty)
        SortMenu(order: $order)
        Button { order = .own; editing = .active } label: { Label("Reorder or remove", systemImage: "arrow.up.arrow.down") }
        Button { name = list.name; renaming = true } label: { Label("Rename", systemImage: "pencil") }
        if list.picture == nil { Button { choosing = true } label: { Label("Choose a cover…", systemImage: "photo") } } else {
            Menu {
                Button { choosing = true } label: { Label("Choose another…", systemImage: "photo") }
                Button(role: .destructive) { store.setPicture(nil, of: id) } label: { Label("Use the songs’ covers", systemImage: "square.grid.2x2") }
            } label: { Label("Cover", systemImage: "photo") }
        }
        Group {
            Button { Player.shared.playWithDiscoveries(list.tunes) } label: { Label("Shuffle with new songs", systemImage: "sparkles") }
            Button { Put.next(list.tunes) } label: { Label("Play next", systemImage: "text.line.first.and.arrowtriangle.forward") }
            Button { Put.last(list.tunes) } label: { Label("Add to queue", systemImage: "text.append") }
            Menu { KeepButtons(tunes: list.tunes, folder: list.name) } label: { Label("Download all", systemImage: "arrow.down.circle") }
            Menu {
                Button { share(list, .json) } label: { Label("For Transformer", systemImage: "doc"); Text("A JSON file that brings back every song") }
                Button { share(list, .m3u8) } label: { Label("For other players", systemImage: "doc.text"); Text("An M3U8 file with names and links") }
                Button { parcel = Parcel(items: [ListWriter.text(list.tunes)]) } label: { Label("As text", systemImage: "text.alignleft") }
            } label: { Label("Share playlist", systemImage: "square.and.arrow.up") }.disabled(list.tunes.isEmpty)
        }
        Divider()
        Button(role: .destructive) { deleting = true } label: { Label("Delete playlist", systemImage: "trash") }
    }

    private func remove(_ gone: [Tune]) {
        guard !gone.isEmpty else { return }
        Player.shared.say(gone.count == 1 ? "Removed “\(gone[0].title)”" : "Removed \(gone.count) songs", undo: store.remove(Set(gone.map(\.id)), from: id))
    }

    private func share(_ list: MusicStore.Playlist, _ kind: ListWriter.Kind) {
        do { parcel = Parcel(items: [try ListWriter.file(list.name, list.tunes, as: kind)]) } catch { library.failure = error.localizedDescription }
    }

    private func use(_ photo: PhotosPickerItem) {
        Task {
            guard let data = try? await photo.loadTransferable(type: Data.self), let small = await Pictures.square(data) else { return Player.shared.say("This picture couldn't be read.") }
            store.setPicture(small, of: id)
        }
    }
}

/// Songs that would go with a playlist, to add with one tap.
private struct FittingSongs: View {
    let list: MusicStore.Playlist
    @ObservedObject private var store = MusicStore.shared
    @State private var found: [Tune] = []
    @State private var round = 0
    @State private var shown = -1
    @State private var isLooking = true

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Goes with this playlist").font(.headline).accessibilityAddTraits(.isHeader)
                Spacer()
                if isLooking { ProgressView().controlSize(.small) } else {
                    Button { round += 1 } label: { Image(systemName: "arrow.clockwise").frame(width: 40, height: 40).contentShape(Rectangle()) }.accessibilityLabel("Show others")
                }
            }
            ForEach(found) { tune in
                HStack(spacing: 8) {
                    TuneRow(tune: tune, among: found)
                    Button { store.add([tune], to: list.id); found.removeAll { $0.id == tune.id } } label: { Image(systemName: "plus.circle").font(.title3).frame(width: 40, height: 44).contentShape(Rectangle()) }
                        .foregroundStyle(.white.opacity(0.8)).accessibilityLabel("Add \(tune.title)")
                }
            }
            if !isLooking, found.isEmpty { Text("Nothing was found right now.").font(.footnote).foregroundStyle(.secondary) }
        }
        .buttonStyle(.plain).padding(.top, 18)
        .task(id: round) {
            // Coming back from another page isn't a reason to look again.
            guard shown != round else { return }
            isLooking = true
            let new = (try? await ForYou.shared.fitting(list.tunes, round: round)) ?? []
            guard !Task.isCancelled else { return }
            found = new
            if !new.isEmpty { shown = round }
            isLooking = false
        }
    }
}

@MainActor func summary(_ tunes: [Tune]) -> String {
    let length = tunes.compactMap(\.duration).reduce(0, +), count = tunes.count == 1 ? "1 song" : "\(tunes.count) songs"
    guard length > 60 else { return count }
    let minutes = Int(length / 60)
    return count + " · " + (minutes >= 60 ? "\(minutes / 60) hr \(minutes % 60) min" : "\(minutes) min")
}

/// The user's own audio files, wherever they are in the Files tab.
enum LocalMusic {
    @MainActor static var known: [String: Tune] = [:]

    static func find() -> [Tune] {
        var found: [(Tune, Date)] = []
        let all = FileManager.default.enumerator(at: Paths.documents, includingPropertiesForKeys: [.contentModificationDateKey], options: [.skipsHiddenFiles, .skipsPackageDescendants])
        while let url = all?.nextObject() as? URL {
            if FileKind.quick(url) == .audio { found.append((.file(url), (try? url.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate ?? .distantPast)) }
        }
        return found.sorted { $0.1 > $1.1 }.map(\.0)
    }

    /// Fills in the name, artist and album written in the file.
    static func read(_ tune: Tune) async -> Tune {
        guard let url = tune.fileURL else { return tune }
        var tune = tune
        let asset = AVURLAsset(url: url)
        if let known = try? await asset.load(.commonMetadata) {
            func text(_ id: AVMetadataIdentifier) async -> String? {
                let value = try? await AVMetadataItem.metadataItems(from: known, filteredByIdentifier: id).first?.load(.stringValue)
                return value?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false ? value : nil
            }
            tune.title = await text(.commonIdentifierTitle) ?? tune.title
            tune.artist = await text(.commonIdentifierArtist)
            tune.album = await text(.commonIdentifierAlbumName)
            if let length = try? await asset.load(.duration).seconds, length.isFinite, length > 0 { tune.duration = length }
        }
        if tune.duration == nil { tune.duration = Media.probe(url)?.duration }
        return tune
    }
}

// MARK: Pages

/// An album, artist, playlist, mood, or whatever a link leads to.
struct MusicPageView: View {
    let title: String
    let art: Tune?
    let load: () async throws -> MusicPage
    @EnvironmentObject private var library: Library
    @ObservedObject private var store = MusicStore.shared
    @State private var page: MusicPage?
    @State private var problem: Downloader.Problem?
    @State private var attempt = 0
    @State private var reading = false
    @State private var isGone = false
    @State private var arrived: Date?
    @State private var picking = SongPicking()
    @Environment(\.heroHeight) private var heroHeight

    private var isArtist: Bool { art?.kind == "artist" }
    private var isBare: Bool { art?.kind == "mood" || art?.kind == "releases" }
    private var name: String { let found = page?.title ?? ""; return found.isEmpty ? title : found }
    private var cover: Tune { Tune(kind: art?.kind ?? "playlist", source: "page", key: art?.key ?? name, title: name, art: page?.art ?? art?.art) }

    var body: some View {
        if isBare { list } else {
            list.namedPage(name, $isGone, after: isArtist ? heroHeight - 150 : 280)
                .ignoresSafeArea(edges: isArtist ? .top : [])
                .background(PageGlow(tune: page == nil && art?.art == nil ? nil : cover))
        }
    }

    private var list: some View {
        ScrollView {
            // Not lazy: there are only a few shelves, and a page that guesses its own height jumps when one comes back to it.
            VStack(alignment: .leading, spacing: 24) {
                if isArtist { ArtistHero(artist: cover, detail: page?.detail ?? art?.detail, songs: page?.songs ?? [], height: heroHeight).measuresScrolling() } else if !isBare { header }
                if let page {
                    ForEach(Array(page.shelves.enumerated()), id: \.offset) { n, shelf in
                        if shelf.title.isEmpty, shelf.items.contains(where: \.plays) {
                            LazyVStack(spacing: 2) { ForEach(shelf.items) { TuneRow(tune: $0, among: shelf.items, numbered: art?.kind == "album").cascades($0, in: shelf.items, arrived).pickable($0, $picking) } }.padding(.horizontal, 20)
                        } else if shelf.title.isEmpty {
                            LazyVGrid(columns: [GridItem(.adaptive(minimum: 148), spacing: 16, alignment: .top)], alignment: .leading, spacing: 20) { ForEach(shelf.items) { TuneCard(tune: $0).cascades($0, in: shelf.items, arrived) } }.padding(.horizontal, 20)
                        } else { ShelfView(shelf: shelf, stacked: isArtist && n == 0, after: min(9, n * 4)).environment(\.arrived, arrived) }
                    }
                    if let about = page.about { aboutText(about) }
                } else { Waiting(problem: problem, shape: .rows) { attempt += 1 } }
            }
            .padding(.bottom, 24)
        }
        .navigationTitle(isBare ? name : "").navigationBarTitleDisplayMode(isBare ? .large : .inline)
        .toolbar {
            if let page {
                ToolbarItemGroup(placement: .primaryAction) {
                    if picking.isOn { Button("Done") { picking.stop() }.fontWeight(.semibold) } else {
                        if let art, !isBare, art.kind != "song" {
                            Button { store.toggleSaved(saved) } label: { Image(systemName: store.keeps(art) ? "bookmark.fill" : "bookmark") }.accessibilityLabel(store.keeps(art) ? "Remove from library" : "Save to library")
                        }
                        if !page.songs.isEmpty { menu(page) }
                    }
                }
            }
        }
        .picksSongs($picking, among: rows, folder: folder)
        .task(id: attempt) {
            guard page == nil else { return }
            problem = nil
            do { let new = try await load(); withAnimation(Motion.fade) { arrived = Date(); page = new } } catch { if !Task.isCancelled { problem = error.problem } }
        }
    }

    /// The songs that stand below each other. Those in columns can't be picked.
    private var rows: [Tune] { page?.shelves.filter { $0.title.isEmpty }.flatMap(\.items).filter(\.plays) ?? [] }

    /// What's remembered when this page is saved: with its real name and cover.
    private var saved: Tune {
        var tune = art ?? cover
        tune.title = name
        tune.art = tune.art ?? page?.art
        return tune
    }

    private var header: some View {
        VStack(spacing: 16) {
            LivelyCover(side: 256) { CoverView(tune: cover, radius: 14, before: art) }.measuresScrolling()
            VStack(spacing: 5) {
                Text(name).font(.title2.weight(.bold)).multilineTextAlignment(.center)
                if let artist = page?.artist {
                    Button(artist) { if let id = page?.artistId { library.music.append(.page(Tune(kind: "artist", source: "youtube", key: id, title: artist))) } }
                        .font(.headline.weight(.regular)).foregroundStyle(.white.opacity(0.8)).disabled(page?.artistId == nil)
                }
                if let detail = page?.detail ?? art?.detail { Text(detail).font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center) }
            }
            if let page, !page.songs.isEmpty { PlayButtons(tunes: page.songs).frame(maxWidth: 420) }
            if let page, page.songs.count > 1, art?.kind != "artist" {
                HStack(spacing: 12) {
                    Menu { KeepButtons(tunes: page.songs, folder: folder) } label: { Label("Download", systemImage: "arrow.down.circle").frame(maxWidth: .infinity, minHeight: 44) }
                    Button { store.makePlaylist(name, page.songs); Player.shared.say("Saved to your playlists"); Transfer.shared.resume(again: true) } label: { Label("Save as playlist", systemImage: "plus").frame(maxWidth: .infinity, minHeight: 44) }
                }
                .font(.subheadline.weight(.medium)).foregroundStyle(.white.opacity(0.85)).frame(maxWidth: 420)
            }
        }
        .frame(maxWidth: .infinity).padding(.horizontal, 24).padding(.top, 8)
    }

    private var folder: String { [page?.artist, name].compactMap { $0 }.joined(separator: " - ") }

    private func menu(_ page: MusicPage) -> some View {
        Menu {
            if !rows.isEmpty { Button { picking.start() } label: { Label("Select songs", systemImage: "checkmark.circle") } }
            Button { Put.next(page.songs) } label: { Label("Play next", systemImage: "text.line.first.and.arrowtriangle.forward") }
            Button { Put.last(page.songs) } label: { Label("Add to queue", systemImage: "text.append") }
            Button { library.filing = .init(tunes: page.songs) } label: { Label("Add to playlist…", systemImage: "music.note.list") }
            Menu { KeepButtons(tunes: page.songs, folder: folder) } label: { Label("Download all", systemImage: "arrow.down.circle") }
            if let radio = page.radio {
                Button { library.music.append(.page(Tune(kind: "playlist", source: "youtube", key: radio.hasPrefix("RD") ? radio : "RDAMPL" + radio, title: name + " radio", art: page.art ?? art?.art))) } label: { Label("Radio", systemImage: "dot.radiowaves.left.and.right") }
            }
            if let link = art?.page { ShareLink(item: link) { Label("Share link", systemImage: "square.and.arrow.up") } }
        } label: { Image(systemName: "ellipsis.circle") }.accessibilityLabel("More")
    }

    private func aboutText(_ about: String) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("About").font(.title3.weight(.semibold))
            Text(about).font(.subheadline).foregroundStyle(.secondary).lineLimit(reading ? nil : 4)
            Button(reading ? "Less" : "More") { reading.toggle() }.font(.subheadline.weight(.medium))
        }
        .padding(.horizontal, 20)
    }
}

/// How tall an artist's picture should be. Measured outside of the pages, where nothing moves.
private struct HeroHeight: EnvironmentKey { static let defaultValue: CGFloat = 420 }
private extension EnvironmentValues { var heroHeight: CGFloat { get { self[HeroHeight.self] } set { self[HeroHeight.self] = newValue } } }

// MARK: Search

struct SearchView: View {
    @EnvironmentObject private var library: Library
    @ObservedObject private var store = MusicStore.shared
    @State private var text = ""
    @State private var asked = ""
    @State private var filter = "all"
    @State private var words: [String] = []
    @State private var page: MusicPage?
    /// What the page answers.
    @State private var answered: Question?
    @State private var problem: Downloader.Problem?
    @State private var attempt = 0
    @State private var arrived: Date?
    /// Without internet, only this iPhone was searched.
    @State private var isFromHere = false
    @FocusState private var typing: Bool

    private static let filters = [("all", "All"), ("songs", "Songs"), ("artists", "Artists"), ("albums", "Albums"), ("videos", "Videos"), ("playlists", "Playlists"), ("soundcloud", "SoundCloud"), ("stations", "Radio stations")]
    private struct Question: Equatable { var text: String; var filter: String; var attempt: Int }

    /// Words to pick from, or what was found? Whoever only touches the field again still sees what was found.
    nonisolated static func suggests(_ text: String, asked: String, typing: Bool) -> Bool { asked.isEmpty || typing && text != asked }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 20) {
                if Self.suggests(text, asked: asked, typing: typing) { suggestions } else { results }
            }
            .padding(.vertical, 12)
        }
        .scrollDismissesKeyboard(.immediately)
        .safeAreaInset(edge: .top, spacing: 0) { bar }
        .navigationTitle("Search").navigationBarTitleDisplayMode(.inline)
        .onAppear { if asked.isEmpty { DispatchQueue.main.asyncAfter(deadline: .now() + 0.45) { typing = true } } }
        .task(id: text) {
            guard text != asked, !text.isEmpty else { return words = [] }
            try? await Task.sleep(nanoseconds: 220_000_000)
            guard !Task.isCancelled, let found = try? await Music.words(text), !Task.isCancelled else { return }
            words = found
        }
        .task(id: Question(text: asked, filter: filter, attempt: attempt)) {
            let question = Question(text: asked, filter: filter, attempt: attempt)
            // Coming back from a song or an album, everything is where it was. With internet again there's more to find.
            guard !asked.isEmpty, answered != question || isFromHere && !Offline.shared.isOn else { return }
            page = nil
            answered = nil
            problem = nil
            isFromHere = false
            if Offline.shared.isOn {
                // What's here can still be found.
                await Offline.shared.lookNow()
                // Goes through every folder, which takes a while with many files.
                let files = await Task.detached { LocalMusic.find() }.value
                guard !Task.isCancelled else { return }
                let words = asked.lowercased().split(separator: " "), all = Offline.shared.songs + files.map { LocalMusic.known[$0.id] ?? $0 }
                page = MusicPage(shelves: [Shelf(title: "On this iPhone", items: all.filter { tune in words.allSatisfy { (tune.title + " " + tune.line).lowercased().contains($0) } })])
                (answered, isFromHere, arrived) = (question, true, Date())
                return
            }
            do { let new = try await Music.search(asked, filter); withAnimation(Motion.fade) { arrived = Date(); page = new; answered = question } } catch { if !Task.isCancelled { problem = error.problem } }
        }
    }

    private var bar: some View {
        VStack(spacing: 10) {
            HStack(spacing: 10) {
                Image(systemName: "magnifyingglass").foregroundStyle(.secondary)
                TextField("Songs, artists, albums or a link", text: $text)
                    .focused($typing).submitLabel(.search).autocorrectionDisabled().textInputAutocapitalization(.never)
                    .onSubmit { ask(text) }
                    .accessibilityIdentifier("music-field")
                if !text.isEmpty { Button { text = ""; typing = true } label: { Image(systemName: "xmark.circle.fill") }.foregroundStyle(.secondary).accessibilityLabel("Clear") }
            }
            .padding(.horizontal, 16).frame(height: 48).glass(24)
            .padding(.horizontal, 16)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(Self.filters, id: \.0) { key, name in
                        Button { Feel.tick(); withAnimation(Motion.touch) { filter = key }; if !text.isEmpty { ask(text) } } label: {
                            Text(name).font(.subheadline.weight(.medium)).padding(.horizontal, 14).frame(height: 34)
                                .foregroundStyle(filter == key ? .black : .white)
                                .background { if filter == key { Capsule().fill(Theme.silver) } else { Capsule().fill(.white.opacity(0.08)) } }
                        }
                        .buttonStyle(.plain).accessibilityIdentifier("filter-" + key).accessibilityAddTraits(filter == key ? .isSelected : [])
                    }
                }
                .padding(.horizontal, 16)
            }
        }
        .padding(.vertical, 8)
        // The results go by behind this, so they mustn't shine through.
        .background(alignment: .bottom) {
            VStack(spacing: 0) {
                Theme.ink.opacity(0.97)
                LinearGradient(colors: [Theme.ink.opacity(0.97), Theme.ink.opacity(0)], startPoint: .top, endPoint: .bottom).frame(height: 16)
            }
            .padding(.bottom, -16).ignoresSafeArea(edges: .top).allowsHitTesting(false)
        }
    }

    @ViewBuilder private var suggestions: some View {
        let past = text.isEmpty
        VStack(alignment: .leading, spacing: 0) {
            if past, !store.all.searches.isEmpty {
                HStack { Text("Recent").font(.headline); Spacer(); Button("Clear") { store.forgetSearch(nil) }.font(.subheadline).foregroundStyle(.secondary) }.padding(.bottom, 6)
            }
            ForEach(past ? store.all.searches : words, id: \.self) { word in
                Button { ask(word) } label: {
                    HStack(spacing: 14) {
                        Image(systemName: past ? "clock" : "magnifyingglass").foregroundStyle(.secondary)
                        Text(word).lineLimit(1)
                        Spacer(minLength: 0)
                        Image(systemName: "arrow.up.left").font(.footnote).foregroundStyle(.tertiary)
                    }
                    .frame(minHeight: 46).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 20)
    }

    @ViewBuilder private var results: some View {
        if let page {
            if page.shelves.allSatisfy(\.items.isEmpty) { Text("Nothing was found for “\(asked)”.").foregroundStyle(.secondary).frame(maxWidth: .infinity).padding(40) }
            if let title = page.title, let tunes = page.shelves.first?.items, tunes.count > 1 {
                // A pasted link to an album or playlist.
                VStack(spacing: 14) {
                    Text(title).font(.title2.weight(.bold)).multilineTextAlignment(.center)
                    PlayButtons(tunes: tunes)
                    Button { store.makePlaylist(title, tunes); Player.shared.say("Saved to your playlists") } label: { Label("Save as playlist", systemImage: "plus") }.font(.subheadline.weight(.medium))
                }
                .frame(maxWidth: .infinity).padding(.horizontal, 20)
            }
            ForEach(page.shelves) { shelf in
                if shelf.title.isEmpty {
                    LazyVStack(spacing: 2) { ForEach(shelf.items) { TuneRow(tune: $0, among: page.title == nil ? [] : shelf.items).cascades($0, in: shelf.items, arrived) } }.padding(.horizontal, 20)
                } else { ShelfView(shelf: shelf, stacked: true, together: false).environment(\.arrived, arrived) }
            }
        } else { Waiting(problem: problem, shape: .rows) { attempt += 1 } }
    }

    private func ask(_ word: String) {
        let clean = word.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return }
        text = clean
        asked = clean
        typing = false
        // What didn't work the last time is worth another try.
        if isFromHere || problem != nil { attempt += 1 }
        store.searched(clean)
    }
}

/// Picks the playlist that songs go into.
struct FilingView: View {
    let tunes: [Tune]
    @ObservedObject private var store = MusicStore.shared
    @Environment(\.dismiss) private var dismiss
    @State private var naming = false
    @State private var name = ""

    var body: some View {
        NavigationStack {
            List {
                Button { naming = true } label: { Label("New playlist", systemImage: "plus").frame(minHeight: 44) }.plainRow()
                ForEach(store.all.playlists) { list in
                    Button {
                        let added = store.add(tunes, to: list.id)
                        Player.shared.say(added == 0 ? "Already in “\(list.name)”" : "Added to “\(list.name)”")
                        dismiss()
                    } label: {
                        HStack(spacing: 14) {
                            PlaylistCover(tunes: list.tunes, picture: list.picture).frame(width: 46, height: 46)
                            VStack(alignment: .leading, spacing: 2) { Text(list.name); Text(summary(list.tunes)).font(.footnote).foregroundStyle(.secondary) }
                            Spacer(minLength: 0)
                            if tunes.count == 1, list.tunes.contains(where: { $0.id == tunes[0].id }) { Image(systemName: "checkmark").foregroundStyle(.secondary) }
                        }
                        .frame(minHeight: 56).contentShape(Rectangle())
                    }
                    .plainRow()
                }
            }
            .buttonStyle(.plain).listStyle(.plain).scrollContentBackground(.hidden).background(Backdrop())
            .navigationTitle(tunes.count == 1 ? "Add to playlist" : "Add \(tunes.count) songs").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
            .alert("New playlist", isPresented: $naming) {
                TextField("Name", text: $name)
                Button("Create") { store.makePlaylist(name, tunes); Player.shared.say("Saved to your playlists"); dismiss() }
                Button("Cancel", role: .cancel) {}
            }
        }
        .presentationDetents([.medium, .large])
    }
}

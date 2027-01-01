import PhotosUI
import QuickLookThumbnailing
import SwiftUI
import UniformTypeIdentifiers

struct FileItem: Identifiable, Hashable {
    let url: URL
    let kind: FileKind
    let size: Int64
    let date: Date
    var id: URL { url }

    private static let keys: [URLResourceKey] = [.fileSizeKey, .contentModificationDateKey]

    init(_ url: URL) {
        let v = try? url.resourceValues(forKeys: Set(Self.keys))
        (self.url, kind, size, date) = (url, .quick(url), Int64(v?.fileSize ?? 0), v?.contentModificationDate ?? .distantPast)
    }

    static func list(_ folder: URL) -> [FileItem] {
        let urls = (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: keys, options: .skipsHiddenFiles)) ?? []
        return urls.filter { !($0.lastPathComponent == "Inbox" && folder == Paths.documents) }.map { FileItem($0) }
    }

    var detail: String {
        if kind == .folder {
            let n = (try? FileManager.default.contentsOfDirectory(atPath: url.path).filter { !$0.hasPrefix(".") }.count) ?? 0
            return n == 1 ? "1 item" : "\(n) items"
        }
        return ByteCountFormatter.string(fromByteCount: size, countStyle: .file) + " · " + date.formatted(date: .abbreviated, time: .omitted)
    }
}

struct FolderView: View {
    let folder: URL
    @EnvironmentObject private var library: Library
    @State private var editMode = EditMode.inactive
    @State private var items: [FileItem] = []
    @State private var selection = Set<URL>()
    @State private var search = ""
    @State private var picking = false
    @State private var pickingPhotos = false
    @State private var photos: [PhotosPickerItem] = []
    @State private var renaming: URL?
    @State private var newName = ""
    @State private var deleting: [URL] = []
    /// How many things are in the trash. Only the first folder leads there.
    @State private var trashed = 0
    @AppStorage("sort") private var sort = "date"
    @AppStorage("files-grid") private var isGrid = false
    private var isFirst: Bool { folder == Paths.documents }
    private var isPrivate: Bool { Vault.holds(folder) }

    private var shown: [FileItem] {
        let hits = search.isEmpty ? items : items.filter { $0.url.lastPathComponent.localizedCaseInsensitiveContains(search) }
        let top: Set<URL> = library.pins.isEmpty ? [] : Set(hits.map(\.url).filter { library.isPinned($0) })
        return hits.sorted { a, b in
            if !top.isEmpty, top.contains(a.url) != top.contains(b.url) { return top.contains(a.url) }
            if (a.kind == .folder) != (b.kind == .folder) { return a.kind == .folder }
            switch sort {
            case "name": return a.url.lastPathComponent.localizedStandardCompare(b.url.lastPathComponent) == .orderedAscending
            case "size": return a.size > b.size
            default: return a.date > b.date
            }
        }
    }
    private var chosen: [URL] { shown.map(\.url).filter(selection.contains) }

    var body: some View {
        Group {
            if items.isEmpty {
                // On a small screen, or lying down, this doesn't fit.
                GeometryReader { room in ScrollView { empty.frame(maxWidth: .infinity, minHeight: room.size.height) } }
            } else { files }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Backdrop())
        .navigationTitle(title)
        .toolbar { toolbar }
        .toolbar(editMode.isEditing ? .hidden : .automatic, for: .tabBar)
        .environment(\.editMode, $editMode)
        .onChange(of: editMode) { mode in library.isSelecting = mode.isEditing }
        .onDisappear { if editMode.isEditing { library.isSelecting = false } }
        .onAppear { library.isSelecting = editMode.isEditing }
        .task(id: library.version) { reload() }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.willEnterForegroundNotification)) { _ in reload() }
        .fileImporter(isPresented: $picking, allowedContentTypes: [.item, .folder], allowsMultipleSelection: true) { result in
            switch result {
            case .success(let urls): if !urls.isEmpty { library.add(urls) }
            case .failure(let error): library.failure = error.localizedDescription
            }
        }
        .photosPicker(isPresented: $pickingPhotos, selection: $photos, preferredItemEncoding: .current)
        .onChange(of: photos) { picked in if !picked.isEmpty { photos = []; library.add(photos: picked) } }
        .alert("Rename", isPresented: .init(get: { renaming != nil }, set: { if !$0 { renaming = nil } })) {
            TextField("Name", text: $newName).textInputAutocapitalization(.never).autocorrectionDisabled()
            Button("Rename") { [renaming] in if let renaming { library.rename(renaming, to: newName) } }
            Button("Cancel", role: .cancel) {}
        }
        .confirmationDialog(deleting.count == 1 ? "Delete “\(deleting[0].lastPathComponent)”?" : "Delete \(deleting.count) items?",
                            isPresented: .init(get: { !deleting.isEmpty }, set: { if !$0 { deleting = [] } }), titleVisibility: .visible) {
            Button("Delete", role: .destructive) { [deleting] in selection = []; Dust.away(deleting, after: 0.2) { library.delete(deleting) } }
        } message: { Text(isPrivate ? "This can't be undone." : "It stays in Recently deleted for 30 days.") }
    }

    private var title: String { isFirst ? "Transformer" : folder == Vault.home ? "Private" : folder.lastPathComponent }

    private var empty: some View {
        VStack(spacing: 14) {
            Image(systemName: isFirst ? "doc.zipper" : isPrivate ? "lock" : "folder").font(.system(size: 44, weight: .light)).foregroundStyle(Theme.silver)
                .frame(width: 112, height: 112).glass(32).padding(.bottom, 12)
            Text(isFirst ? "Download, open, unzip or convert anything" : folder == Vault.home ? "Nothing private yet" : "This folder is empty").font(.title2.weight(.semibold)).multilineTextAlignment(.center)
            Text(isPrivate ? "Hold a file and choose “Move to Private”, or add something here. No other app can see it." : "Add something from Files or Photos, or paste a link to a video, picture, file or profile.")
                .font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
            VStack(spacing: 12) {
                Button { picking = true } label: { Text("Choose files").frame(maxWidth: .infinity) }.buttonStyle(SilverButton())
                Button { pickingPhotos = true } label: { Text("Choose photos").frame(maxWidth: .infinity) }.buttonStyle(GlassButton())
                if !isPrivate { Button { library.linking = .init() } label: { Text("Download from a link").frame(maxWidth: .infinity) }.buttonStyle(GlassButton()).accessibilityIdentifier("empty-link") }
            }
            .frame(maxWidth: 300).padding(.top, 18)
            if isFirst { VStack(spacing: 8) { doors }.padding(.top, 22) }
        }
        .padding(32).frame(maxWidth: 480)
    }

    private var files: some View {
        Group { if isGrid { grid } else { list } }
            // Without a place of its own, iOS 26 can put it at the bottom, right under the bars there.
            .searchable(text: $search, placement: .navigationBarDrawer, prompt: "Search")
            .overlay { if shown.isEmpty { Text("Nothing matches “\(search)”").foregroundStyle(.secondary) } }
            .refreshable { reload() }
    }

    private var list: some View {
        List(selection: editMode.isEditing ? $selection : nil) {
            ForEach(shown) { item in row(item) }
            if showsDoors { doors }
        }
        .listStyle(.plain).scrollContentBackground(.hidden)
    }

    private func row(_ item: FileItem) -> some View {
        // Plain buttons, not navigation links: in a list with selection, taps on links didn't always arrive.
        Button { if !editMode.isEditing { library.path.append(item.url) } } label: {
            HStack {
                FileRow(item: item)
                Spacer(minLength: 0)
                if library.isPinned(item.url) { Image(systemName: "star.fill").font(.caption).foregroundStyle(Theme.silver).accessibilityLabel("Pinned") }
                Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary).accessibilityHidden(true)
            }
            // The whole pane is the button, up to its edges.
            .padding(.horizontal, 14).padding(.vertical, 6).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .allowsHitTesting(!editMode.isEditing)
        .accessibilityIdentifier(item.url.lastPathComponent)
        .pane(18)
        .canCrumble(item.url)
        .modifier(PlainRow())
        .contextMenu { menu(for: item) }
        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
            Button(role: .destructive) { deleting = [item.url] } label: { Label("Delete", systemImage: "trash") }.tint(.red)
            Button { library.converting = .init(urls: [item.url]) } label: { Label("Convert", systemImage: "arrow.triangle.2.circlepath") }.tint(Color(white: 0.32))
        }
        .swipeActions(edge: .leading) {
            if item.kind == .archive { Button { library.extract(item.url) } label: { Label("Extract", systemImage: "arrow.up.bin") }.tint(Color(white: 0.32)) }
            if !isPrivate { Button { library.togglePin(item.url) } label: { Label(library.isPinned(item.url) ? "Unpin" : "Pin", systemImage: library.isPinned(item.url) ? "star.slash" : "star") }.tint(Color(white: 0.25)) }
        }
    }

    private var grid: some View {
        ScrollView {
            VStack(spacing: 18) {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 102, maximum: 180), spacing: 10, alignment: .top)], spacing: 10) {
                    ForEach(shown) { item in tile(item) }
                }
                if showsDoors { VStack(spacing: 8) { doors } }
            }
            .padding(.horizontal, 16).padding(.vertical, 8)
        }
    }

    private func tile(_ item: FileItem) -> some View {
        let isChosen = selection.contains(item.url)
        return Button {
            if !editMode.isEditing { library.path.append(item.url) } else if isChosen { selection.remove(item.url) } else { selection.insert(item.url) }
        } label: {
            VStack(spacing: 6) {
                Thumbnail(item: item, side: 92).frame(height: 92).frame(maxWidth: .infinity)
                Text(item.url.lastPathComponent).font(.footnote).lineLimit(2, reservesSpace: true).truncationMode(.middle).multilineTextAlignment(.center)
                Text(item.detail).font(.caption2).foregroundStyle(.secondary).lineLimit(1)
            }
            .padding(10)
            .overlay(alignment: .topTrailing) { mark(item, isChosen) }
            .contentShape(Rectangle())
        }
        .buttonStyle(TileButton())
        .canCrumble(item.url)
        .accessibilityIdentifier(item.url.lastPathComponent)
        .accessibilityAddTraits(isChosen ? .isSelected : [])
        .contextMenu { menu(for: item) }
    }

    @ViewBuilder private func mark(_ item: FileItem, _ isChosen: Bool) -> some View {
        if editMode.isEditing {
            Image(systemName: isChosen ? "checkmark.circle.fill" : "circle").font(.title3).foregroundStyle(isChosen ? Color.white : Color.secondary).padding(8)
        } else if library.isPinned(item.url) {
            Image(systemName: "star.fill").font(.caption).foregroundStyle(Theme.silver).padding(10).accessibilityLabel("Pinned")
        }
    }

    // MARK: Ways to the hidden places

    private var showsDoors: Bool { isFirst && search.isEmpty && !editMode.isEditing }
    @ViewBuilder private var doors: some View {
        if trashed > 0 { door("Recently deleted", trashed == 1 ? "1 item" : "\(trashed) items", "trash", to: Trash.shared.home, id: "recently-deleted") }
        door("Private", "Only you can open it", "lock.fill", to: Vault.home, id: "private")
    }
    private func door(_ name: String, _ detail: String, _ symbol: String, to place: URL, id: String) -> some View {
        Button { library.path.append(place) } label: {
            HStack(spacing: 14) {
                Image(systemName: symbol).font(.body).foregroundStyle(Theme.silver).frame(width: 46, height: 34)
                VStack(alignment: .leading, spacing: 2) {
                    Text(name)
                    Text(detail).font(.footnote).foregroundStyle(.secondary)
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary).accessibilityHidden(true)
            }
            .padding(.horizontal, 14).padding(.vertical, 10).contentShape(Rectangle())
        }
        .buttonStyle(.plain).accessibilityIdentifier(id)
        .pane(18)
        .modifier(PlainRow())
    }

    @ViewBuilder private func menu(for item: FileItem) -> some View {
        Button { library.converting = .init(urls: [item.url]) } label: { Label(item.kind == .folder ? "Compress…" : "Convert…", systemImage: "arrow.triangle.2.circlepath") }
        if item.kind == .audio, !isPrivate {
            Button { Player.shared.play([.file(item.url)]) } label: { Label("Play in the background", systemImage: "play") }
            Button { Put.last([.file(item.url)]) } label: { Label("Add to queue", systemImage: "text.append") }
        }
        FileTools(url: item.url, kind: item.kind, library: library)
        if item.kind != .folder { Button { library.extract(item.url) } label: { Label("Extract contents", systemImage: "arrow.up.bin") } }
        ShareLink(item: item.url)
        Button { newName = item.url.lastPathComponent; renaming = item.url } label: { Label("Rename", systemImage: "pencil") }
        Button { library.moving = .init(urls: [item.url]) } label: { Label("Move…", systemImage: "folder") }
        FileKeeping(url: item.url, library: library)
        Divider()
        Button(role: .destructive) { deleting = [item.url] } label: { Label("Delete", systemImage: "trash") }
    }

    @ToolbarContentBuilder private var toolbar: some ToolbarContent {
        ToolbarItemGroup(placement: .navigationBarTrailing) {
            if editMode.isEditing {
                Button("Done") { editMode = .inactive; selection = [] }.fontWeight(.semibold)
            } else {
                Menu {
                    Button { editMode = .active } label: { Label("Select", systemImage: "checkmark.circle") }.disabled(items.isEmpty)
                    Button { library.newFolder() } label: { Label("New folder", systemImage: "folder.badge.plus") }
                    if !isPrivate { Button { library.tool = .send } label: { Label("Send to a computer", systemImage: "laptopcomputer.and.iphone") } }
                    Picker("Show as", selection: $isGrid) { Label("List", systemImage: "list.bullet").tag(false); Label("Grid", systemImage: "square.grid.2x2").tag(true) }
                    Picker("Sort by", selection: $sort) { Text("Newest first").tag("date"); Text("Name").tag("name"); Text("Largest first").tag("size") }
                } label: { Image(systemName: "ellipsis.circle") }.accessibilityLabel("More")
                if !isPrivate { Button { library.linking = .init() } label: { Image(systemName: "link") }.accessibilityLabel("Download from a link") }
                Menu {
                    Button { picking = true } label: { Label("From Files", systemImage: "folder") }
                    Button { pickingPhotos = true } label: { Label("From Photos", systemImage: "photo.on.rectangle") }
                    if !isPrivate { Button { library.linking = .init() } label: { Label("From a link", systemImage: "link") } }
                    if ScanView.isPossible { Button { library.tool = .scan } label: { Label("Scan paper", systemImage: "doc.viewfinder") } }
                } label: { Image(systemName: "plus") }.accessibilityLabel("Add files")
            }
        }
        ToolbarItem(placement: .navigationBarLeading) {
            if editMode.isEditing {
                Button(chosen.count == shown.count ? "Select none" : "Select all") { selection = chosen.count == shown.count ? [] : Set(shown.map(\.url)) }
            }
        }
        ToolbarItemGroup(placement: .bottomBar) {
            if editMode.isEditing {
                Button("Convert") { library.converting = .init(urls: chosen); editMode = .inactive; selection = [] }.disabled(chosen.isEmpty)
                Spacer()
                // As words they don't all fit since iOS 27, and the last one was put away behind three dots.
                Button { library.moving = .init(urls: chosen); editMode = .inactive; selection = [] } label: { Label("Move", systemImage: "folder") }.disabled(chosen.isEmpty)
                Spacer()
                ShareLink(items: chosen) { Label("Share", systemImage: "square.and.arrow.up") }.disabled(chosen.isEmpty)
                Spacer()
                Button(role: .destructive) { deleting = chosen } label: { Label("Delete", systemImage: "trash") }.disabled(chosen.isEmpty)
            }
        }
    }

    private func reload() {
        items = FileItem.list(folder)
        if isFirst { trashed = Trash.shared.items().count }
    }
}

/// A line of a list that looks like a pane of its own.
private struct PlainRow: ViewModifier {
    func body(content: Content) -> some View {
        content.listRowBackground(Color.clear).listRowSeparator(.hidden).listRowInsets(EdgeInsets(top: 4, leading: 16, bottom: 4, trailing: 16))
    }
}

/// The screens that change one file, for every menu that a file has.
struct FileTools: View {
    let url: URL
    let kind: FileKind
    let library: Library

    var body: some View {
        switch kind {
        case .video, .audio: Button { library.tool = .cut(url) } label: { Label("Cut…", systemImage: "scissors") }
        case .image: Button { library.tool = .edit(url) } label: { Label("Edit…", systemImage: "crop.rotate") }
        case .pdf where url.pathExtension.lowercased() == "pdf": Button { library.tool = .pages(url) } label: { Label("Pages…", systemImage: "rectangle.grid.2x2") }
        default: EmptyView()
        }
    }
}

/// Where a file is and how it's kept, for every menu that a file has.
struct FileKeeping: View {
    let url: URL
    let library: Library

    var body: some View {
        Button { library.duplicate([url]) } label: { Label("Duplicate", systemImage: "plus.square.on.square") }
        if Vault.holds(url) {
            Button { library.move([url], to: Paths.documents) } label: { Label("Move out of Private", systemImage: "lock.open") }
        } else {
            Button { library.togglePin(url) } label: { Label(library.isPinned(url) ? "Unpin" : "Pin to the top", systemImage: library.isPinned(url) ? "star.slash" : "star") }
            Button { library.move([url], to: Vault.home) } label: { Label("Move to Private", systemImage: "lock") }
        }
        Button { library.informing = .init(urls: [url]) } label: { Label("Info", systemImage: "info.circle") }
    }
}

/// Streams the original photo or video to disk instead of loading it into memory.
struct PickedMedia: Transferable {
    let url: URL
    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(importedContentType: .movie) { try PickedMedia($0.file) }
        FileRepresentation(importedContentType: .image) { try PickedMedia($0.file) }
    }
    init(_ file: URL) throws {
        url = try Paths.temporary().appendingPathComponent(file.lastPathComponent)
        try FileManager.default.copyItem(at: file, to: url)
    }
}

struct FileRow: View {
    let item: FileItem

    var body: some View {
        HStack(spacing: 14) {
            Thumbnail(item: item).frame(width: 46, height: 46)
            VStack(alignment: .leading, spacing: 3) {
                Text(item.url.lastPathComponent).lineLimit(2).truncationMode(.middle)
                Text(item.detail).font(.footnote).foregroundStyle(.secondary)
            }
        }
        .padding(.vertical, 4)
    }
}

struct Thumbnail: View {
    let item: FileItem
    var side: CGFloat = 46
    @State private var image: UIImage?

    static func symbol(_ kind: FileKind) -> String {
        switch kind {
        case .folder: return "folder.fill"
        case .image: return "photo"
        case .video: return "film"
        case .audio: return "waveform"
        case .pdf, .document: return "doc.richtext"
        case .table: return "tablecells"
        case .data, .text: return "curlybraces"
        case .subtitle: return "captions.bubble"
        case .model: return "cube"
        case .font: return "textformat"
        case .archive: return "doc.zipper"
        case .other: return "doc"
        }
    }

    var body: some View {
        ZStack {
            if let image {
                Image(uiImage: image).resizable().scaledToFit().clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
            } else {
                RoundedRectangle(cornerRadius: 12, style: .continuous).fill(.white.opacity(0.08))
                Image(systemName: Self.symbol(item.kind)).font(side > 60 ? Font.largeTitle.weight(.light) : Font.title3).foregroundStyle(Theme.silver)
            }
        }
        .accessibilityHidden(true)
        .task(id: item) {
            guard [.image, .video, .pdf, .document, .table, .model].contains(item.kind) else { return }
            let request = QLThumbnailGenerator.Request(fileAt: item.url, size: CGSize(width: side, height: side), scale: 3, representationTypes: .thumbnail)
            image = try? await QLThumbnailGenerator.shared.generateBestRepresentation(for: request).uiImage
        }
    }
}

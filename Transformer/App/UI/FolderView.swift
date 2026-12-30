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

    static func list(_ folder: URL) -> [FileItem] {
        let keys: [URLResourceKey] = [.fileSizeKey, .contentModificationDateKey]
        let urls = (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: keys, options: .skipsHiddenFiles)) ?? []
        return urls.filter { !($0.lastPathComponent == "Inbox" && folder == Paths.documents) }.map { url in
            let v = try? url.resourceValues(forKeys: Set(keys))
            return FileItem(url: url, kind: .quick(url), size: Int64(v?.fileSize ?? 0), date: v?.contentModificationDate ?? .distantPast)
        }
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
    @AppStorage("sort") private var sort = "date"

    private var shown: [FileItem] {
        let hits = search.isEmpty ? items : items.filter { $0.url.lastPathComponent.localizedCaseInsensitiveContains(search) }
        return hits.sorted { a, b in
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
            } else { list }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Backdrop())
        .navigationTitle(folder == Paths.documents ? "Transformer" : folder.lastPathComponent)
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
            Button("Delete", role: .destructive) { [deleting] in library.delete(deleting); selection = [] }
        } message: { Text("This can't be undone.") }
    }

    private var empty: some View {
        VStack(spacing: 14) {
            Image(systemName: folder == Paths.documents ? "doc.zipper" : "folder").font(.system(size: 44, weight: .light)).foregroundStyle(Theme.silver)
                .frame(width: 112, height: 112).glass(32).padding(.bottom, 12)
            Text(folder == Paths.documents ? "Download, open, unzip or convert anything" : "This folder is empty").font(.title2.weight(.semibold)).multilineTextAlignment(.center)
            Text("Add something from Files or Photos, or paste a link to a video, picture, file or profile.")
                .font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
            VStack(spacing: 12) {
                Button { picking = true } label: { Text("Choose files").frame(maxWidth: .infinity) }.buttonStyle(SilverButton())
                Button { pickingPhotos = true } label: { Text("Choose photos").frame(maxWidth: .infinity) }.buttonStyle(GlassButton())
                Button { library.linking = .init() } label: { Text("Download from a link").frame(maxWidth: .infinity) }.buttonStyle(GlassButton()).accessibilityIdentifier("empty-link")
            }
            .frame(maxWidth: 300).padding(.top, 18)
        }
        .padding(32).frame(maxWidth: 480)
    }

    private var list: some View {
        List(shown, selection: editMode.isEditing ? $selection : nil) { item in
            // Plain buttons, not navigation links: in a list with selection, taps on links didn't always arrive.
            Button { if !editMode.isEditing { library.path.append(item.url) } } label: {
                HStack {
                    FileRow(item: item)
                    Spacer(minLength: 0)
                    Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary).accessibilityHidden(true)
                }
                .contentShape(Rectangle())
            }
                .buttonStyle(.plain)
                .allowsHitTesting(!editMode.isEditing)
                .accessibilityIdentifier(item.url.lastPathComponent)
                .padding(.horizontal, 14).padding(.vertical, 6).pane(18)
                .listRowBackground(Color.clear).listRowSeparator(.hidden)
                .listRowInsets(EdgeInsets(top: 4, leading: 16, bottom: 4, trailing: 16))
                .contextMenu { menu(for: item) }
                .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                    Button(role: .destructive) { deleting = [item.url] } label: { Label("Delete", systemImage: "trash") }.tint(.red)
                    Button { library.converting = .init(urls: [item.url]) } label: { Label("Convert", systemImage: "arrow.triangle.2.circlepath") }.tint(Color(white: 0.32))
                }
                .swipeActions(edge: .leading) {
                    if item.kind == .archive { Button { library.extract(item.url) } label: { Label("Extract", systemImage: "arrow.up.bin") }.tint(Color(white: 0.32)) }
                }
        }
        .listStyle(.plain).scrollContentBackground(.hidden)
        // Without a place of its own, iOS 26 can put it at the bottom, right under the bars there.
        .searchable(text: $search, placement: .navigationBarDrawer, prompt: "Search")
        .overlay { if shown.isEmpty { Text("Nothing matches “\(search)”").foregroundStyle(.secondary) } }
        .refreshable { reload() }
    }

    @ViewBuilder private func menu(for item: FileItem) -> some View {
        Button { library.converting = .init(urls: [item.url]) } label: { Label(item.kind == .folder ? "Compress…" : "Convert…", systemImage: "arrow.triangle.2.circlepath") }
        if item.kind == .audio {
            Button { Player.shared.play([.file(item.url)]) } label: { Label("Play in the background", systemImage: "play") }
            Button { Put.last([.file(item.url)]) } label: { Label("Add to queue", systemImage: "text.append") }
        }
        if item.kind != .folder { Button { library.extract(item.url) } label: { Label("Extract contents", systemImage: "arrow.up.bin") } }
        ShareLink(item: item.url)
        Button { newName = item.url.lastPathComponent; renaming = item.url } label: { Label("Rename", systemImage: "pencil") }
        Button { library.moving = .init(urls: [item.url]) } label: { Label("Move…", systemImage: "folder") }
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
                    Picker("Sort by", selection: $sort) { Text("Newest first").tag("date"); Text("Name").tag("name"); Text("Largest first").tag("size") }
                } label: { Image(systemName: "ellipsis.circle") }.accessibilityLabel("More")
                Button { library.linking = .init() } label: { Image(systemName: "link") }.accessibilityLabel("Download from a link")
                Menu {
                    Button { picking = true } label: { Label("From Files", systemImage: "folder") }
                    Button { pickingPhotos = true } label: { Label("From Photos", systemImage: "photo.on.rectangle") }
                    Button { library.linking = .init() } label: { Label("From a link", systemImage: "link") }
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

    private func reload() { items = FileItem.list(folder) }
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
                Image(systemName: Self.symbol(item.kind)).font(.title3).foregroundStyle(Theme.silver)
            }
        }
        .accessibilityHidden(true)
        .task(id: item) {
            guard [.image, .video, .pdf, .document, .table, .model].contains(item.kind) else { return }
            let request = QLThumbnailGenerator.Request(fileAt: item.url, size: CGSize(width: 46, height: 46), scale: 3, representationTypes: .thumbnail)
            image = try? await QLThumbnailGenerator.shared.generateBestRepresentation(for: request).uiImage
        }
    }
}

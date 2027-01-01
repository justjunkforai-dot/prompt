import AVKit
import PDFKit
import QuickLook
import SwiftUI
import WebKit

/// Shows any file. Things iOS can't show are converted on the fly, and as a last resort every file has a byte view.
struct PreviewView: View {
    let url: URL
    /// Set when looking at a file that is still inside an archive.
    var peek: Peek?
    @EnvironmentObject private var library: Library

    struct Peek { let save: (() -> Void)?; let close: () -> Void }

    enum Mode {
        case loading, quickLook(URL), video(URL), pdf(Data), web(String), text, archive([Archive.Entry]), hex, failed(String)
    }
    @State private var mode = Mode.loading
    @State private var kind = FileKind.other
    @State private var choice = "auto"
    @State private var scratch: Scratch?
    /// When the file on screen was last changed.
    @State private var stamp: Date?
    /// What's on screen was chosen as this.
    @State private var shown: String?

    /// A folder for copies that are made only to be looked at. It goes with the page, but stays while another tab is open.
    private final class Scratch {
        let folder: URL
        init() throws { folder = try Paths.temporary() }
        deinit { try? FileManager.default.removeItem(at: folder) }
    }

    var body: some View {
        content
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Backdrop())
            .navigationTitle(url.lastPathComponent).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItemGroup(placement: .navigationBarTrailing) {
                    Menu {
                        Picker("View as", selection: $choice) { Text("Best view").tag("auto"); Text("Plain text").tag("text"); Text("Bytes").tag("hex"); Text("Archive contents").tag("archive") }
                        if kind == .audio, peek == nil, !Vault.holds(url) { Button { Player.shared.play([.file(url)]) } label: { Label("Play in the background", systemImage: "play") } }
                        if peek == nil { FileTools(url: url, kind: kind, library: library) }
                        ShareLink(item: url)
                        if peek == nil {
                            Divider()
                            FileKeeping(url: url, library: library)
                        }
                    } label: { Image(systemName: "ellipsis.circle") }.accessibilityLabel("More")
                    if let peek {
                        if let save = peek.save { Button("Save", action: save).fontWeight(.semibold) }
                    } else {
                        if kind == .archive { Button("Extract") { library.extract(url) } }
                        Button("Convert") { library.converting = .init(urls: [url]) }.fontWeight(.semibold)
                    }
                }
                ToolbarItem(placement: .navigationBarLeading) { if let peek { Button("Done", action: peek.close) } }
            }
            .task(id: choice) { await load() }
            // Saved over by one of the tools.
            .onChange(of: library.version) { _ in if let stamp, let now = Self.changed(url), now != stamp { Task { await load() } } }
    }

    @ViewBuilder private var content: some View {
        switch mode {
        case .loading: VStack(spacing: 12) { ProgressView(); Text("Opening…").foregroundStyle(.secondary) }
        case .quickLook(let file): QuickLookView(url: file)
        case .video(let file): PlayerView(url: file)
        case .pdf(let data): PDFPreview(data: data)
        case .web(let html): HTMLPreview(html: html)
        case .text: TextPreview(url: url)
        case .archive(let entries): ArchivePreview(url: url, entries: entries, isNested: peek != nil)
        case .hex: HexPreview(url: url)
        case .failed(let message):
            VStack(spacing: 14) {
                Image(systemName: "lock.doc").font(.largeTitle).foregroundStyle(.secondary)
                Text(message).multilineTextAlignment(.center)
                Button("Show bytes") { choice = "hex" }.buttonStyle(GlassButton())
            }.padding(32)
        }
    }

    private static func changed(_ url: URL) -> Date? { (try? FileManager.default.attributesOfItem(atPath: url.path))?[.modificationDate] as? Date }

    private func load() async {
        let now = Self.changed(url)
        // This runs again when somebody comes back from another tab. Then the page, or the place in the video, is still the one they left.
        if shown == choice, stamp == now { return }
        mode = .loading
        shown = nil
        scratch = nil
        stamp = now
        let url = url, choice = choice
        var mine: Scratch?
        do {
            let work = try Scratch(), folder = work.folder
            mine = work
            scratch = work
            // Leaving the screen stops the work, so it can't hold up the next conversion.
            let (found, result) = try await Task.detached { () -> (FileKind, Mode) in
                try await Paths.$scope.withValue(folder) {
                    let kind = FileKind.detect(url)
                    return (kind, try await Self.mode(for: url, kind: kind, choice: choice))
                }
            }.valueCancellingInner()
            // Meanwhile it may have been started anew, because the file was saved over.
            guard !Task.isCancelled, scratch === work else { return }
            (kind, mode, shown) = (found, result, choice)
        } catch { if !Task.isCancelled, scratch === mine { mode = .failed(error.localizedDescription) } }
    }

    nonisolated static func mode(for url: URL, kind: FileKind, choice: String) async throws -> Mode {
        switch choice {
        case "text": return .text
        case "hex": return .hex
        case "archive": return .archive(try Archive.list(url))
        default: break
        }
        let ext = url.pathExtension.lowercased()
        let system = await MainActor.run { QLPreviewController.canPreview(url as NSURL) }
        switch kind {
        case .image:
            if system, !["svg", "ico", "icns"].contains(ext) { return .quickLook(url) }
            let png = try Paths.temporary().appendingPathComponent(Paths.stem(url.lastPathComponent) + ".png")
            try await Images.write(try await Images.load(url)[0], to: png, ext: "png", quality: .best)
            return .quickLook(png)
        case .video, .audio:
            if try await AVURLAsset(url: url).load(.isPlayable) { return .video(url) }
            // mkv, avi, flac-in-ogg…: make a quick playable copy.
            var isVideo = kind == .video
            if let info = Media.probe(url) { isVideo = info.has_video != 0 }
            let copy = try Paths.temporary().appendingPathComponent("preview." + (isVideo ? "mp4" : "m4a"))
            try await Media.convert(url, to: copy, ext: copy.pathExtension, quality: .small, progress: { _ in })
            return .video(copy)
        case .archive:
            do { return .archive(try Archive.list(url)) } catch AppError.needsPassword { return .failed("The file list of this archive is locked. Tap Extract to enter the password.") }
        case .text, .data, .subtitle: return .text
        case .font: return .pdf(try Converter.fontSheet(url))
        case .model where !system || ["obj", "stl", "ply", "abc"].contains(ext):
            let copy = try Paths.temporary().appendingPathComponent("model.usdz")
            _ = try await Converter.convert(url, kind: .model, to: "usdz", group: "3D models", options: ConvertOptions(), into: copy.deletingLastPathComponent(), progress: { _ in })
            let made = try FileManager.default.contentsOfDirectory(at: copy.deletingLastPathComponent(), includingPropertiesForKeys: nil)
            return made.first.map { .quickLook($0) } ?? .hex
        case .document where ["md", "markdown", "epub", "fb2", "mobi", "azw", "azw3", "prc", "ipynb", "odt", "odp"].contains(ext),
             .table where ["ods", "sqlite", "sqlite3", "db", "tsv"].contains(ext):
            return .web(try await Converter.richDoc(url, kind: kind, ConvertOptions()).html())
        case .folder: return .hex
        case .other: return system && !ext.isEmpty ? .quickLook(url) : .hex
        default: return system ? .quickLook(url) : .web(try await Converter.richDoc(url, kind: kind, ConvertOptions()).html())
        }
    }
}

struct QuickLookView: UIViewControllerRepresentable {
    let url: URL
    func makeUIViewController(context: Context) -> QLPreviewController {
        let c = QLPreviewController()
        c.dataSource = context.coordinator
        return c
    }
    func updateUIViewController(_ c: QLPreviewController, context: Context) {}
    func makeCoordinator() -> Source { Source(url) }

    final class Source: NSObject, QLPreviewControllerDataSource {
        let url: URL
        init(_ url: URL) { self.url = url }
        func numberOfPreviewItems(in controller: QLPreviewController) -> Int { 1 }
        func previewController(_ controller: QLPreviewController, previewItemAt index: Int) -> QLPreviewItem { url as NSURL }
    }
}

struct PlayerView: View {
    @State private var player: AVPlayer
    init(url: URL) { _player = State(initialValue: AVPlayer(url: url)) }
    var body: some View {
        VideoPlayer(player: player)
            .onAppear { Player.shared.pause(); try? AVAudioSession.sharedInstance().setCategory(.playback) }
            .onDisappear { player.pause() }
    }
}

struct PDFPreview: UIViewRepresentable {
    let data: Data
    func makeUIView(context: Context) -> PDFView {
        let v = PDFView()
        v.autoScales = true
        v.backgroundColor = .clear
        v.document = PDFDocument(data: data)
        return v
    }
    func updateUIView(_ v: PDFView, context: Context) {}
}

struct HTMLPreview: UIViewRepresentable {
    let html: String
    func makeUIView(context: Context) -> WKWebView {
        let c = WKWebViewConfiguration()
        c.defaultWebpagePreferences.allowsContentJavaScript = false
        let v = WKWebView(frame: .zero, configuration: c)
        v.navigationDelegate = context.coordinator
        v.loadHTMLString(html, baseURL: nil)
        return v
    }
    func updateUIView(_ v: WKWebView, context: Context) {}
    func makeCoordinator() -> Links { Links() }

    /// Links open in Safari instead of replacing the document.
    final class Links: NSObject, WKNavigationDelegate {
        func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction) async -> WKNavigationActionPolicy {
            guard action.navigationType == .linkActivated, let url = action.request.url else { return .allow }
            if ["http", "https", "mailto", "tel"].contains(url.scheme ?? "") { await UIApplication.shared.open(url) }
            return .cancel
        }
    }
}

struct TextPreview: View {
    let url: URL
    private static let limit = 2 << 20
    @State private var text: String?

    var body: some View {
        Group {
            if let text {
                VStack(spacing: 0) {
                    if Archive.fileSize(url) > Self.limit { Text("Showing the first 2 MB").font(.footnote).foregroundStyle(.secondary).padding(8) }
                    PlainText(text: text)
                }
            } else { ProgressView() }
        }
        .task { text = await Task.detached { [url] in Self.read(url) }.value }
    }

    nonisolated private static func read(_ url: URL) -> String {
        let size = Archive.fileSize(url)
        var data = FileKind.readHead(url, 2 << 20)
        // Don't cut a UTF-8 character in half.
        if size > Int64(data.count) { while let last = data.last, last & 0xC0 == 0x80 { data.removeLast() }; if let last = data.last, last >= 0xC0 { data.removeLast() } }
        return decodeText(data)
    }

    struct PlainText: UIViewRepresentable {
        let text: String
        func makeUIView(context: Context) -> UITextView {
            let v = UITextView()
            v.isEditable = false
            v.backgroundColor = .clear
            v.textColor = UIColor(white: 0.9, alpha: 1)
            v.font = UIFontMetrics(forTextStyle: .footnote).scaledFont(for: .monospacedSystemFont(ofSize: 13, weight: .regular))
            v.adjustsFontForContentSizeCategory = true
            v.textContainerInset = UIEdgeInsets(top: 14, left: 12, bottom: 80, right: 12)
            v.isFindInteractionEnabled = true
            v.text = text
            return v
        }
        func updateUIView(_ v: UITextView, context: Context) {}
    }
}

struct ArchivePreview: View {
    let url: URL
    let entries: [Archive.Entry]
    /// An archive inside an archive: files can be looked at, but saving starts from the outer one.
    var isNested = false
    @EnvironmentObject private var library: Library
    @State private var search = ""
    @State private var opening: Int?
    @State private var peeking: Peeked?

    private struct Peeked: Identifiable { let id = UUID(); let file: URL; let path: String; let folder: URL }

    private var shown: [Archive.Entry] { search.isEmpty ? entries : entries.filter { $0.path.localizedCaseInsensitiveContains(search) } }

    var body: some View {
        List {
            Section {
                ForEach(shown) { e in
                    HStack(spacing: 12) {
                        Button { look(at: e) } label: { row(e) }
                            .buttonStyle(.plain).disabled(e.isFolder).accessibilityIdentifier(e.path)
                        if opening == e.id { ProgressView() }
                        else if !e.isFolder, !isNested {
                            Button { library.extract(url, only: [e.path]) } label: { Image(systemName: "arrow.down.circle") }
                                .buttonStyle(.borderless).accessibilityLabel("Extract \(e.path)")
                        }
                    }
                    .listRowBackground(Color.clear).listRowSeparatorTint(.white.opacity(0.1))
                }
            } header: { Text(entries.count == 1 ? "1 item" : "\(entries.count) items") }
        }
        .listStyle(.plain).scrollContentBackground(.hidden)
        .searchable(text: $search, placement: .navigationBarDrawer, prompt: "Search in archive")
        .sheet(item: $peeking) { item in
            NavigationStack {
                PreviewView(url: item.file, peek: .init(save: isNested ? nil : { peeking = nil; library.extract(url, only: [item.path]) }, close: { peeking = nil }))
            }
            .preferredColorScheme(.dark)
            .onDisappear { try? FileManager.default.removeItem(at: item.folder) }
        }
    }

    private func row(_ e: Archive.Entry) -> some View {
        HStack(spacing: 12) {
            Image(systemName: e.isFolder ? "folder.fill" : Thumbnail.symbol(FileKind.quick(URL(fileURLWithPath: "/nowhere/" + e.path))))
                .foregroundStyle(e.isFolder ? Color.white : .secondary).frame(width: 26).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text((e.path as NSString).lastPathComponent).lineLimit(2)
                let parent = (e.path as NSString).deletingLastPathComponent
                if !parent.isEmpty { Text(parent).font(.caption).foregroundStyle(.secondary).lineLimit(1).truncationMode(.head) }
            }
            Spacer(minLength: 0)
            if e.isEncrypted { Image(systemName: "lock.fill").font(.caption).foregroundStyle(.secondary).accessibilityLabel("Locked") }
            if !e.isFolder, e.size >= 0 { Text(ByteCountFormatter.string(fromByteCount: e.size, countStyle: .file)).font(.footnote.monospacedDigit()).foregroundStyle(.secondary) }
        }
        .contentShape(Rectangle())
    }

    /// Opens one file without unpacking the rest.
    private func look(at entry: Archive.Entry) {
        guard !entry.isFolder, opening == nil else { return }
        if entry.isEncrypted, !isNested { return library.extract(url, only: [entry.path]) }  // asks for the password
        opening = entry.id
        Task {
            defer { opening = nil }
            do {
                let folder = try Paths.temporary()
                var isShown = false
                // Kept only when there's something in it to look at.
                defer { if !isShown { try? FileManager.default.removeItem(at: folder) } }
                let file = try await Task.detached { [url] () -> URL? in
                    try await Archive.extract(url, to: folder, only: [entry.path])
                    let files = FileManager.default.enumerator(at: folder, includingPropertiesForKeys: nil)?.allObjects as? [URL] ?? []
                    return files.first { FileKind.quick($0) != .folder }
                }.value
                guard let file else { return library.failure = "“\((entry.path as NSString).lastPathComponent)” couldn't be taken out of this archive." }
                isShown = true
                peeking = Peeked(file: file, path: entry.path, folder: folder)
            } catch AppError.needsPassword where !isNested { library.extract(url, only: [entry.path])
            } catch { library.failure = error.localizedDescription }
        }
    }
}

struct HexPreview: View {
    let url: URL
    private static let page = 8192, width = 8
    @State private var data = Data()
    @State private var index = 0

    private var pages: Int { max(1, (data.count + Self.page - 1) / Self.page) }

    var body: some View {
        VStack(spacing: 0) {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 3) {
                    let start = index * Self.page
                    ForEach(Array(stride(from: start, to: min(start + Self.page, data.count), by: Self.width)), id: \.self) { offset in
                        Text(Converter.hexRow(data, offset, Self.width)).font(.system(size: 12, design: .monospaced)).lineLimit(1).minimumScaleFactor(0.6)
                    }
                }
                .padding(12).frame(maxWidth: .infinity)
            }
            .id(index)
            if data.isEmpty { Text("This file is empty").foregroundStyle(.secondary).padding() }
            if pages > 1 {
                HStack {
                    Button { index -= 1 } label: { Image(systemName: "chevron.left") }.disabled(index == 0).accessibilityLabel("Previous page")
                    Spacer()
                    Text("Page \(index + 1) of \(pages)").font(.footnote.monospacedDigit())
                    Spacer()
                    Button { index += 1 } label: { Image(systemName: "chevron.right") }.disabled(index >= pages - 1).accessibilityLabel("Next page")
                }
                .padding(.horizontal, 24).padding(.vertical, 12).background(.ultraThinMaterial)
            }
        }
        .task { data = (try? Data(contentsOf: url, options: .mappedIfSafe)) ?? Data() }
    }
}

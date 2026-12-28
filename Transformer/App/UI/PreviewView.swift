import AVKit
import PDFKit
import QuickLook
import SwiftUI
import WebKit

/// Shows any file. Things iOS can't show are converted on the fly, and as a last resort every file has a byte view.
struct PreviewView: View {
    let url: URL
    @EnvironmentObject private var library: Library

    enum Mode {
        case loading, quickLook(URL), video(URL), pdf(Data), web(String), text, archive([Archive.Entry]), hex, failed(String)
    }
    @State private var mode = Mode.loading
    @State private var kind = FileKind.other
    @State private var choice = "auto"

    var body: some View {
        content
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Backdrop())
            .navigationTitle(url.lastPathComponent).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItemGroup(placement: .navigationBarTrailing) {
                    Menu {
                        Picker("View as", selection: $choice) { Text("Best view").tag("auto"); Text("Plain text").tag("text"); Text("Bytes").tag("hex"); Text("Archive contents").tag("archive") }
                        ShareLink(item: url)
                    } label: { Image(systemName: "ellipsis.circle") }.accessibilityLabel("More")
                    if kind == .archive { Button("Extract") { library.extract(url) } }
                    Button("Convert") { library.converting = .init(urls: [url]) }.fontWeight(.semibold)
                }
            }
            .task(id: choice) { await load() }
    }

    @ViewBuilder private var content: some View {
        switch mode {
        case .loading: VStack(spacing: 12) { ProgressView(); Text("Opening…").foregroundStyle(.secondary) }
        case .quickLook(let file): QuickLookView(url: file).ignoresSafeArea(edges: .bottom)
        case .video(let file): PlayerView(url: file).ignoresSafeArea(edges: .bottom)
        case .pdf(let data): PDFPreview(data: data).ignoresSafeArea(edges: .bottom)
        case .web(let html): HTMLPreview(html: html).ignoresSafeArea(edges: .bottom)
        case .text: TextPreview(url: url)
        case .archive(let entries): ArchivePreview(url: url, entries: entries)
        case .hex: HexPreview(url: url)
        case .failed(let message):
            VStack(spacing: 14) {
                Image(systemName: "lock.doc").font(.largeTitle).foregroundStyle(.secondary)
                Text(message).multilineTextAlignment(.center)
                Button("Show bytes") { choice = "hex" }.buttonStyle(GlassButton())
            }.padding(32)
        }
    }

    private func load() async {
        mode = .loading
        let url = url, choice = choice
        do {
            let (found, result) = try await withTaskCancellationHandler {
                try await Task.detached { () -> (FileKind, Mode) in
                    let kind = FileKind.detect(url)
                    return (kind, try await Self.mode(for: url, kind: kind, choice: choice))
                }.value
            } onCancel: {}
            guard !Task.isCancelled else { return }
            (kind, mode) = (found, result)
        } catch { if !Task.isCancelled { mode = .failed(error.localizedDescription) } }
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
            try await Media.convert(url, to: copy, ext: copy.pathExtension, quality: .balanced, progress: { _ in })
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
            .onAppear { try? AVAudioSession.sharedInstance().setCategory(.playback) }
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
        v.loadHTMLString(html, baseURL: nil)
        return v
    }
    func updateUIView(_ v: WKWebView, context: Context) {}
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
    @EnvironmentObject private var library: Library
    @State private var search = ""

    private var shown: [Archive.Entry] { search.isEmpty ? entries : entries.filter { $0.path.localizedCaseInsensitiveContains(search) } }

    var body: some View {
        List {
            Section {
                ForEach(shown) { e in
                    HStack(spacing: 12) {
                        Image(systemName: e.isFolder ? "folder.fill" : Thumbnail.symbol(FileKind.quick(URL(fileURLWithPath: "/nowhere/" + e.path))))
                            .foregroundStyle(e.isFolder ? Color.white : .secondary).frame(width: 26)
                        VStack(alignment: .leading, spacing: 2) {
                            Text((e.path as NSString).lastPathComponent).lineLimit(2)
                            let parent = (e.path as NSString).deletingLastPathComponent
                            if !parent.isEmpty { Text(parent).font(.caption).foregroundStyle(.secondary).lineLimit(1).truncationMode(.head) }
                        }
                        Spacer(minLength: 0)
                        if e.isEncrypted { Image(systemName: "lock.fill").font(.caption).foregroundStyle(.secondary).accessibilityLabel("Locked") }
                        if !e.isFolder, e.size >= 0 { Text(ByteCountFormatter.string(fromByteCount: e.size, countStyle: .file)).font(.footnote.monospacedDigit()).foregroundStyle(.secondary) }
                        if !e.isFolder {
                            Button { library.extract(url, only: [e.path]) } label: { Image(systemName: "arrow.down.circle") }
                                .buttonStyle(.borderless).accessibilityLabel("Extract \(e.path)")
                        }
                    }
                    .listRowBackground(Color.clear).listRowSeparatorTint(.white.opacity(0.1))
                }
            } header: { Text(entries.count == 1 ? "1 item" : "\(entries.count) items") }
        }
        .listStyle(.plain).scrollContentBackground(.hidden)
        .searchable(text: $search, prompt: "Search in archive")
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

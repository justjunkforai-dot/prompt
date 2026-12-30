import AVFoundation
import Metal
import ModelIO
import PDFKit
import SceneKit.ModelIO
import UIKit

struct TargetGroup: Identifiable {
    let title: String
    let formats: [String]
    var id: String { title }
}

struct ConvertOptions {
    var quality = Quality.balanced
    /// Opens a locked PDF or archive.
    var password: String?
    /// Locks a new zip or 7z.
    var newPassword: String?
}

enum Converter {
    // MARK: What can become what

    static func groups(for kind: FileKind, url: URL) -> [TargetGroup] {
        let pictures = TargetGroup(title: "Pictures", formats: Images.targets)
        let documents = TargetGroup(title: "Documents", formats: ["pdf"] + RichDoc.targets + ["pptx"])
        let tables = TargetGroup(title: "Tables", formats: ["xlsx", "csv", "tsv", "ods", "sql"])
        let video = TargetGroup(title: "Video", formats: Media.videoTargets)
        let animation = TargetGroup(title: "Animations", formats: Media.animationTargets)
        let audio = TargetGroup(title: "Audio", formats: Media.audioTargets)
        let speech = TargetGroup(title: "Read aloud", formats: ["mp3", "m4a", "wav", "ogg", "flac"])
        let data = TargetGroup(title: "Data", formats: Structured.targets)
        let archives = TargetGroup(title: "Archives", formats: Archive.writable.filter { kind != .folder || !Archive.singleFile.contains($0) })
        let raw = TargetGroup(title: "Raw bytes as text", formats: ["b64", "hex"])

        var out: [TargetGroup]
        switch kind {
        case .folder: return [archives]
        case .image: out = (Images.isAnimated(url) ? [animation] : []) + [pictures, documents, TargetGroup(title: "Video", formats: Media.videoTargets)]
        case .video: out = [video, animation, audio, TargetGroup(title: "Still picture", formats: Images.targets)]
        case .audio: out = [audio, TargetGroup(title: "Video with sound wave", formats: Media.videoTargets.filter { !["y4m", "mjpeg"].contains($0) }),
                            TargetGroup(title: "Picture of the sound wave", formats: ["png", "jpg", "webp"])]
        case .pdf: out = [TargetGroup(title: "Documents", formats: RichDoc.targets + ["pptx"]), pictures, speech]
        case .document, .text: out = [documents, pictures, tables, speech]
        case .table: out = [TargetGroup(title: "Tables", formats: ["xlsx", "csv", "tsv", "json", "ods", "sql", "xml", "yaml"]), TargetGroup(title: "Documents", formats: ["pdf", "docx", "html", "md", "txt", "rtf", "odt"]), pictures]
        case .data: out = [data, tables, TargetGroup(title: "Documents", formats: ["pdf", "docx", "html", "txt", "rtf", "md"]), pictures]
        case .subtitle: out = [TargetGroup(title: "Subtitles", formats: ["srt", "vtt", "ass"]), documents]
        case .model: out = [TargetGroup(title: "3D models", formats: ["usdz", "obj", "stl", "ply", "usdc", "usda"]), TargetGroup(title: "Pictures", formats: ["png", "jpg", "webp"])]
        case .font: out = [TargetGroup(title: "Sample sheet", formats: ["pdf", "png", "jpg"])]
        case .archive: out = [archives, TargetGroup(title: "Pictures inside, as one document", formats: ["pdf", "pptx"]), TargetGroup(title: "List of contents", formats: ["txt", "csv", "json"])]
        case .other: out = [TargetGroup(title: "Readable text inside", formats: ["txt", "pdf", "docx"])]
        }
        if kind != .archive { out.append(archives) }
        out.append(raw)
        // Turning a file into what it already is would be pointless, except to make it smaller.
        let ext = url.pathExtension.lowercased()
        let own = ["jpeg": "jpg", "tif": "tiff", "htm": "html", "yml": "yaml", "markdown": "md"][ext] ?? ext
        let keep: Set<FileKind> = [.image, .video, .audio]
        return out.map { TargetGroup(title: $0.title, formats: $0.formats.filter { keep.contains(kind) || $0 != own }) }.filter { !$0.formats.isEmpty }
    }

    static func fileExtension(_ format: String) -> String { ["alac": "m4a", "hex": "hex.txt", "b64": "b64.txt"][format] ?? format }

    // MARK: Converting

    /// Writes the result into `folder` and returns the new files. Not for the main thread.
    static func convert(_ url: URL, kind: FileKind, to format: String, group: String, options: ConvertOptions, into folder: URL,
                        progress: @escaping (Double) -> Void) async throws -> [URL] {
        let name = Paths.stem(url.lastPathComponent)
        let output = folder.appendingPathComponent("\(name).\(fileExtension(format))")
        switch group {
        case "Archives":
            if kind == .archive {
                // Unpack, then pack again in the new format.
                let contents = try Paths.temporary()
                if try await Archive.extract(url, to: contents, password: options.password, progress: { progress($0 / 2) }) != nil { throw damaged }
                let items = try FileManager.default.contentsOfDirectory(at: contents, includingPropertiesForKeys: nil).sorted { $0.path < $1.path }
                guard !items.isEmpty else { throw AppError.message("This archive is empty.") }
                // "gz" and friends hold one file; for more, tar.gz is what people mean.
                let bundle = Archive.singleFile.contains(format) && (items.count > 1 || FileKind.quick(items[0]) == .folder)
                let target = bundle ? folder.appendingPathComponent("\(name).tar.\(format)") : output
                try await Archive.create(target, from: items, format: bundle ? "tar." + format : format, password: options.newPassword) { progress(0.5 + $0 / 2) }
                return [target]
            } else {
                // "photo.jpg.gz" is how single-file formats remember the original name.
                let target = Archive.singleFile.contains(format) ? folder.appendingPathComponent("\(url.lastPathComponent).\(format)") : output
                try await Archive.create(target, from: [url], format: format, password: options.newPassword, progress: progress)
                return [target]
            }
        case "Raw bytes as text":
            try dump(url, hex: format == "hex", to: output, progress: progress)
            return [output]
        case "Read aloud":
            let text = try await richDoc(url, kind: kind, options).text()
            try await speak(text, to: output, format: format, quality: options.quality, progress: progress)
            return [output]
        default: break
        }

        switch kind {
        case .image:
            if group == "Animations" {  // keeps it moving; "Pictures" gives the first frame
                try await Media.convert(url, to: output, ext: format, quality: options.quality, progress: progress)
                return [output]
            }
            if Media.videoTargets.contains(format) {
                let animated = Images.isAnimated(url)
                var source = url
                if !animated {
                    source = try Paths.temporary().appendingPathComponent("still.png")
                    try await Images.write(try await Images.load(url)[0], to: source, ext: "png", quality: .best)
                }
                try await Media.imageToVideo(source, animated: animated, to: output, ext: format, quality: options.quality, progress: progress)
                return [output]
            }
            let images = try await Images.load(url)
            return try await fromImages(images, name: name, to: format, folder: folder, options: options, progress: progress) {
                RichDoc(title: name, blocks: RichDoc.paragraphs(try images.map(Images.recognizeText).joined(separator: "\n\n")))
            }
        case .video, .audio:
            if group.contains("icture") {
                let png = try Paths.temporary().appendingPathComponent("frame.png")
                try await Media.poster(url, to: png)
                try await Images.write(try await Images.load(png)[0], to: output, ext: format, quality: options.quality)
            } else {
                try await Media.convert(url, to: output, ext: format, quality: options.quality, progress: progress)
            }
            return [output]
        case .pdf:
            if Images.targets.contains(format) || format == "pptx" {
                let doc = try openPDF(url, options)
                return try await fromImages(pageCount: doc.pageCount, image: { i in doc.page(at: i).flatMap { Images.render($0, pixels: pixels(options.quality)) } },
                                            name: name, to: format, folder: folder, options: options, progress: progress)
            }
            try await richDoc(url, kind: kind, options, progress).write(to: output, ext: format)
            return [output]
        case .subtitle where ["srt", "vtt", "ass"].contains(format):
            try await Media.ffmpeg(["-i", url.path, output.path])
            return [output]
        case .model:
            return [try await model(url, to: output, format: format, options: options)]
        case .font:
            let pdf = try fontSheet(url)
            if format == "pdf" { try pdf.write(to: output); return [output] }
            try await Images.write(try Images.pages(of: pdf, pixels: 2000, opaque: true)[0], to: output, ext: format, quality: options.quality)
            return [output]
        case .archive:
            return [try await fromArchive(url, name: name, to: output, format: format, options: options, progress: progress)]
        case .table, .data:
            // Checked before reading: a JSON file with a typo should still become a PDF.
            let tabular = ["xlsx", "csv", "tsv", "ods", "sql"].contains(format) || (kind == .table && Tables.targets.contains(format))
            if tabular {
                guard let sheets = try await Self.sheets(url, kind: kind) else { throw AppError.message("This file has no list of records in it, so it can't become a table.") }
                switch format {
                case "xml", "yaml":
                    let value: Any = Dictionary(sheets.map { ($0.name, ["row": Tables.records($0)] as Any) }, uniquingKeysWith: { a, _ in a })
                    try Structured.write(value, to: output, ext: format)
                    return [output]
                case "html", "md":
                    try tableDoc(sheets, name).write(to: output, ext: format)
                    return [output]
                default: return try Tables.write(sheets, to: folder, name: name, ext: format)
                }
            }
            if kind == .data, Structured.targets.contains(format) {
                try Structured.write(try Structured.read(url), to: output, ext: format)
                return [output]
            }
        default: break
        }

        // Everything left is text-like: documents, code, tables as documents, unknown files.
        if format == "pdf" { try await documentPDF(url, kind: kind, options).write(to: output); return [output] }
        if Images.targets.contains(format) || format == "pptx" {
            guard let doc = PDFDocument(data: try await documentPDF(url, kind: kind, options)) else { throw AppError.message("This document couldn't be drawn.") }
            return try await fromImages(pageCount: doc.pageCount, image: { i in doc.page(at: i).flatMap { Images.render($0, pixels: pixels(options.quality)) } },
                                        name: name, to: format, folder: folder, options: options, progress: progress)
        }
        let doc = try await richDoc(url, kind: kind, options)
        if ["xlsx", "csv", "tsv", "ods", "sql"].contains(format) {
            let tables = doc.tables
            let sheets = tables.isEmpty
                ? [Sheet(name: name, rows: doc.text().split(separator: "\n", omittingEmptySubsequences: false).map { $0.components(separatedBy: "\t") })]
                : tables.enumerated().map { Sheet(name: tables.count == 1 ? name : "Table \($0 + 1)", rows: $1) }
            return try Tables.write(sheets, to: folder, name: name, ext: format)
        }
        try doc.write(to: output, ext: format)
        return [output]
    }

    /// Joins pictures, PDFs and documents into a single PDF.
    static func combine(_ urls: [URL], to output: URL, progress: @escaping (Double) -> Void) async throws {
        let out = PDFDocument()
        for (i, url) in urls.enumerated() {
            try Task.checkCancellation()
            let kind = FileKind.detect(url)
            let part: PDFDocument?
            switch kind {
            case .pdf: part = try openPDF(url, ConvertOptions())
            case .image:
                let temp = try Paths.temporary().appendingPathComponent("page.pdf")
                let images = try await Images.load(url)
                try Images.pdf(count: images.count, to: temp) { images[$0] }
                part = PDFDocument(url: temp)
            case .video, .audio, .archive, .folder, .model: throw AppError.message("“\(url.lastPathComponent)” can't be part of a PDF. Choose pictures, PDFs and documents.")
            default: part = PDFDocument(data: try await documentPDF(url, kind: kind, ConvertOptions()))
            }
            guard let part else { throw AppError.message("“\(url.lastPathComponent)” couldn't be read.") }
            for p in 0..<part.pageCount { if let page = part.page(at: p) { out.insert(page, at: out.pageCount) } }
            progress(Double(i + 1) / Double(urls.count))
        }
        guard out.write(to: output) else { throw AppError.message("The PDF couldn't be saved.") }
    }

    // MARK: Pictures

    private static func pixels(_ q: Quality) -> CGFloat { q == .small ? 1200 : q == .balanced ? 2200 : 3500 }

    private static func fromImages(_ images: [CGImage], name: String, to format: String, folder: URL, options: ConvertOptions,
                                   progress: @escaping (Double) -> Void, text: () throws -> RichDoc) async throws -> [URL] {
        if RichDoc.targets.contains(format) {
            var doc = try text()
            let output = folder.appendingPathComponent("\(name).\(format)")
            // Formats that can show the picture keep it, with the recognised text below.
            if ["docx", "rtf", "html", "epub", "odt", "fb2"].contains(format) { doc.blocks = images.compactMap { Images.pngData($0).flatMap(RichDoc.picture) } + doc.blocks }
            else if doc.isEmpty { throw AppError.message("No text was found in this picture.") }
            try doc.write(to: output, ext: format)
            return [output]
        }
        return try await fromImages(pageCount: images.count, image: { images[$0] }, name: name, to: format, folder: folder, options: options, progress: progress)
    }

    private static func fromImages(pageCount: Int, image: (Int) -> CGImage?, name: String, to format: String, folder: URL, options: ConvertOptions,
                                   progress: @escaping (Double) -> Void) async throws -> [URL] {
        guard pageCount > 0 else { throw AppError.message("This file has no pages.") }
        let output = folder.appendingPathComponent("\(name).\(format)")
        if format == "pdf" { try Images.pdf(count: pageCount, to: output, image: image); return [output] }
        if format == "pptx" { try Slides.write(count: pageCount, to: output, image: image); return [output] }
        var out: [URL] = []
        for i in 0..<pageCount {
            try Task.checkCancellation()
            guard let picture = autoreleasepool(invoking: { image(i) }) else { throw AppError.message("Page \(i + 1) couldn't be drawn.") }
            let target = pageCount == 1 ? output : folder.appendingPathComponent(String(format: "%@ %03d.%@", name, i + 1, format))
            try await Images.write(picture, to: target, ext: format, quality: options.quality)
            out.append(target)
            progress(Double(i + 1) / Double(pageCount))
        }
        return out
    }

    // MARK: Documents

    private static func openPDF(_ url: URL, _ options: ConvertOptions) throws -> PDFDocument {
        guard let doc = PDFDocument(url: url) else { throw AppError.message("This PDF is damaged.") }
        if doc.isLocked {
            guard let password = options.password else { throw AppError.needsPassword }
            guard doc.unlock(withPassword: password) else { throw AppError.wrongPassword }
        }
        return doc
    }

    /// Lines in a PDF are just positioned text; rebuild paragraphs from line lengths.
    static func paragraphs(fromLines text: String) -> [String] {
        let lines = text.components(separatedBy: "\n").map { $0.trimmingCharacters(in: .whitespaces) }
        let lengths = lines.map(\.count).filter { $0 > 0 }.sorted()
        guard !lengths.isEmpty else { return [] }
        let full = Double(lengths[Int(Double(lengths.count - 1) * 0.9)]) * 0.75
        var out: [String] = [], current = ""
        for line in lines {
            if line.isEmpty { if !current.isEmpty { out.append(current); current = "" }; continue }
            current = current.isEmpty ? line : current.hasSuffix("-") ? String(current.dropLast()) + line : current + " " + line
            if Double(line.count) < full { out.append(current); current = "" }
        }
        if !current.isEmpty { out.append(current) }
        return out
    }

    static func richDoc(_ url: URL, kind: FileKind, _ options: ConvertOptions, _ progress: (Double) -> Void = { _ in }) async throws -> RichDoc {
        let name = Paths.stem(url.lastPathComponent)
        if kind == .pdf {
            let pdf = try openPDF(url, options)
            var doc = RichDoc(title: name)
            for i in 0..<pdf.pageCount {
                try Task.checkCancellation()
                try autoreleasepool {
                    guard let page = pdf.page(at: i) else { return }
                    var text = page.string ?? ""
                    // Scanned page: read it from the picture.
                    if text.trimmingCharacters(in: .whitespacesAndNewlines).count < 8, let image = Images.render(page, pixels: 2400) { text = try Images.recognizeText(image) }
                    if i > 0 { doc.blocks.append(.rule) }
                    doc.blocks += paragraphs(fromLines: text).map { .paragraph(RichDoc.plain($0)) }
                }
                progress(Double(i + 1) / Double(pdf.pageCount))
            }
            guard !doc.isEmpty else { throw AppError.message("No text was found in this PDF.") }
            return doc
        }
        if kind == .image {
            return RichDoc(title: name, blocks: RichDoc.paragraphs(try (try await Images.load(url)).map(Images.recognizeText).joined(separator: "\n\n")))
        }
        if kind == .table, let sheets = try await sheets(url, kind: kind) { return tableDoc(sheets, name) }
        if let doc = try RichDoc.read(url, kind: kind) { return doc }
        if kind == .document || kind == .table {
            var doc = RichDoc.html(Data(try await WebRenderer.html(file: url).utf8))
            guard !doc.isEmpty else { throw AppError.message("No text could be read from this document.") }
            doc.title = name
            return doc
        }
        let strings = try readableText(url)
        guard !strings.isEmpty else { throw AppError.message("There is no readable text in this file.") }
        return RichDoc(title: name, blocks: [.code(strings)])
    }

    private static func tableDoc(_ sheets: [Sheet], _ name: String) -> RichDoc {
        RichDoc(title: name, blocks: sheets.flatMap { s -> [RichDoc.Block] in
            (sheets.count > 1 ? [.heading(2, RichDoc.plain(s.name))] : []) + [.table(s.rows.filter { !$0.isEmpty })]
        })
    }

    static func sheets(_ url: URL, kind: FileKind) async throws -> [Sheet]? {
        if kind == .data { return Structured.table(try Structured.read(url), name: Paths.stem(url.lastPathComponent)).map { [$0] } }
        if let sheets = try Tables.read(url) { return sheets }
        guard kind == .table else { return nil }
        // xls and numbers: let iOS open them, then take the tables from the page.
        let tables = RichDoc.html(Data(try await WebRenderer.html(file: url).utf8)).tables
        guard !tables.isEmpty else { throw AppError.message("No table could be read from this file.") }
        return tables.enumerated().map { Sheet(name: "Sheet \($0 + 1)", rows: $1) }
    }

    static func documentPDF(_ url: URL, kind: FileKind, _ options: ConvertOptions) async throws -> Data {
        let ext = url.pathExtension.lowercased()
        let native: Set = ["docx", "docm", "doc", "rtf", "html", "htm", "xhtml", "webarchive", "pptx", "ppsx", "ppt", "pages", "key", "xlsx", "xls", "numbers"]
        if native.contains(ext) {
            let slides = ["pptx", "ppsx", "ppt", "key"].contains(ext)
            do { return try await WebRenderer.pdf(file: url, landscape: slides) }
            catch is CancellationError { throw CancellationError() }
            catch { if !RichDoc.readable.contains(ext) && Tables.read(quietly: url) == nil { throw error } }
        }
        return try await WebRenderer.pdf(html: try await richDoc(url, kind: kind, options).html())
    }

    /// Runs of printable characters, like the Unix `strings` tool.
    static func readableText(_ url: URL) throws -> String {
        let data = try Data(contentsOf: url, options: .mappedIfSafe).prefix(20 << 20)
        var out: [UInt8] = [], run: [UInt8] = []
        for b in data {
            if (32..<127).contains(b) || b == 9 { run.append(b); continue }
            if run.count >= 6 { out += run; out.append(10) }
            run.removeAll(keepingCapacity: true)
        }
        if run.count >= 6 { out += run }
        return String(decoding: out, as: UTF8.self)
    }

    private static func dump(_ url: URL, hex: Bool, to output: URL, progress: (Double) -> Void) throws {
        if Archive.fileSize(url) > 200 << 20 { throw AppError.message("Files over 200 MB are too large for this.") }
        let data = try Data(contentsOf: url, options: .mappedIfSafe)
        if !hex { try data.base64EncodedData(options: [.lineLength76Characters, .endLineWithLineFeed]).write(to: output); return }
        FileManager.default.createFile(atPath: output.path, contents: nil)
        let file = try FileHandle(forWritingTo: output)
        defer { try? file.close() }
        for start in stride(from: 0, to: data.count, by: 1 << 16) {
            try Task.checkCancellation()
            try autoreleasepool {
                let end = min(start + 1 << 16, data.count)
                try file.write(contentsOf: Data(stride(from: start, to: end, by: 16).map { hexRow(data, $0, 16) + "\n" }.joined().utf8))
            }
            progress(Double(start) / Double(data.count))
        }
    }

    static func hexRow(_ data: Data, _ offset: Int, _ width: Int) -> String {
        let row = data[(data.startIndex + offset)..<min(data.startIndex + offset + width, data.endIndex)]
        let digits = Array("0123456789abcdef")
        var hex = ""
        for b in row { hex.append(digits[Int(b >> 4)]); hex.append(digits[Int(b & 15)]); hex.append(" ") }
        hex += String(repeating: "   ", count: width - row.count)
        let text = String(row.map { (32..<127).contains($0) ? Character(UnicodeScalar($0)) : "." })
        return String(format: "%08x  ", offset) + hex + " " + text
    }

    // MARK: Speech

    private static func speak(_ text: String, to output: URL, format: String, quality: Quality, progress: @escaping (Double) -> Void) async throws {
        let text = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { throw AppError.message("There is no text to read aloud.") }
        let wav = try Paths.temporary().appendingPathComponent("speech.caf")
        try await Speaker().write(text, to: wav, progress: progress)
        try await Media.convert(wav, to: output, ext: format, quality: quality, progress: { _ in })
    }

    // MARK: Archives, 3D, fonts

    /// Converting would quietly lose files, so it stops instead.
    private static let damaged = AppError.message("Some files in this archive are damaged. Use Extract to rescue the good ones.")

    private static func fromArchive(_ url: URL, name: String, to output: URL, format: String, options: ConvertOptions, progress: @escaping (Double) -> Void) async throws -> URL {
        if ["txt", "csv", "json"].contains(format) {
            let entries = try Archive.list(url, password: options.password)
            let rows = [["name", "size"]] + entries.map { [$0.path, $0.size < 0 ? "" : String($0.size)] }
            return try Tables.write([Sheet(name: name, rows: rows)], to: output.deletingLastPathComponent(), name: name, ext: format)[0]
        }
        // Comic books, scans in a zip…
        let contents = try Paths.temporary()
        if try await Archive.extract(url, to: contents, password: options.password, progress: { progress($0 / 2) }) != nil { throw damaged }
        let files = (FileManager.default.enumerator(at: contents, includingPropertiesForKeys: nil)?.allObjects as? [URL] ?? [])
            .filter { FileKind.quick($0) == .image }.sorted { $0.path.localizedStandardCompare($1.path) == .orderedAscending }
        guard !files.isEmpty else { throw AppError.message("There are no pictures inside this archive.") }
        if format == "pptx" {
            // A comic has hundreds of pages, so they're opened one at a time.
            var pages: [URL] = []
            let made = try Paths.temporary()
            for f in files {
                try Task.checkCancellation()
                if Images.isSingle(f) { pages.append(f); continue }
                for image in try await Images.load(f) {
                    pages.append(made.appendingPathComponent("\(pages.count).png"))
                    try await Images.write(image, to: pages[pages.count - 1], ext: "png", quality: .best)
                }
            }
            try Slides.write(count: pages.count, to: output) { n in
                progress(0.5 + Double(n) / Double(pages.count) / 2)
                return Images.first(pages[n])
            }
        } else { try await combine(files, to: output) { progress(0.5 + $0 / 2) } }
        return output
    }

    private static func model(_ url: URL, to output: URL, format: String, options: ConvertOptions) async throws -> URL {
        var asset = MDLAsset(url: url)
        if asset.count == 0, let scene = try? SCNScene(url: url) { asset = MDLAsset(scnScene: scene) }
        guard asset.count > 0 else { throw AppError.message("This 3D model couldn't be read.") }
        if ["png", "jpg", "webp"].contains(format) {
            let loaded = asset
            let image = try await MainActor.run { () throws -> CGImage in
                guard let device = MTLCreateSystemDefaultDevice() else { throw AppError.message("3D drawing isn't available on this device.") }
                loaded.loadTextures()
                let renderer = SCNRenderer(device: device, options: nil)
                renderer.scene = SCNScene(mdlAsset: loaded)
                renderer.autoenablesDefaultLighting = true
                guard let image = renderer.snapshot(atTime: 0, with: CGSize(width: 1600, height: 1600), antialiasingMode: .multisampling4X).cgImage else { throw AppError.message("This 3D model couldn't be drawn.") }
                return image
            }
            try await Images.write(image, to: output, ext: format, quality: options.quality)
            return output
        }
        if format == "usdz" {
            guard SCNScene(mdlAsset: asset).write(to: output, delegate: nil) else { throw AppError.message("This 3D model couldn't be saved as USDZ.") }
            return output
        }
        guard MDLAsset.canExportFileExtension(format) else { throw AppError.message("3D models can't become .\(format) on this device.") }
        try asset.export(to: output)
        return output
    }

    static func fontSheet(_ url: URL) throws -> Data {
        guard let fonts = CTFontManagerCreateFontDescriptorsFromURL(url as CFURL) as? [CTFontDescriptor], !fonts.isEmpty else { throw AppError.message("This font is damaged.") }
        let page = CGRect(x: 0, y: 0, width: 595, height: 842)
        return UIGraphicsPDFRenderer(bounds: page).pdfData { c in
            for descriptor in fonts {
                c.beginPage()
                var y: CGFloat = 40
                // Core Text fonts can be used directly; going through UIFont would need the font installed.
                func line(_ s: String, _ font: Any) {
                    let text = NSAttributedString(string: s, attributes: [.font: font])
                    let size = text.boundingRect(with: CGSize(width: 515, height: 800), options: .usesLineFragmentOrigin, context: nil).size
                    text.draw(with: CGRect(x: 40, y: y, width: 515, height: size.height + 4), options: .usesLineFragmentOrigin, context: nil)
                    y += size.height + 16
                }
                func sized(_ s: CGFloat) -> CTFont { CTFontCreateWithFontDescriptor(descriptor, s, nil) }
                line(CTFontCopyFullName(sized(12)) as String, UIFont.systemFont(ofSize: 13))
                line("Aa Bb Cc", sized(72))
                line("ABCDEFGHIJKLMNOPQRSTUVWXYZ\nabcdefghijklmnopqrstuvwxyz\n0123456789 !?&@#%()", sized(26))
                for s: CGFloat in [12, 16, 20, 28, 40] { line("The quick brown fox jumps over the lazy dog", sized(s)) }
            }
        }
    }
}

extension Tables {
    static func read(quietly url: URL) -> [Sheet]? { try? read(url) }
}

private final class Speaker {
    private let synthesizer = AVSpeechSynthesizer()

    func write(_ text: String, to url: URL, progress: @escaping (Double) -> Void) async throws {
        // Long texts are spoken piece by piece: one huge utterance can stall the synthesizer.
        var pieces: [String] = [], current = ""
        text.enumerateSubstrings(in: text.startIndex..., options: [.bySentences]) { s, _, _, _ in
            current += s ?? ""
            if current.count > 1500 { pieces.append(current); current = "" }
        }
        if !current.isEmpty { pieces.append(current) }
        let language = NSLinguisticTagger.dominantLanguage(for: String(text.prefix(2000)))
        final class Recording { var file: AVAudioFile? }
        let recording = Recording()
        for (i, piece) in pieces.enumerated() {
            try Task.checkCancellation()
            let utterance = AVSpeechUtterance(string: piece)
            utterance.voice = language.flatMap { AVSpeechSynthesisVoice(language: $0) } ?? AVSpeechSynthesisVoice(language: "en-US")
            let once = Flag()
            try await withCheckedThrowingContinuation { (done: CheckedContinuation<Void, Error>) in
                func finish(_ r: Result<Void, Error>) { if !once.isSet { once.set(); done.resume(with: r) } }
                DispatchQueue.global().asyncAfter(deadline: .now() + 180) { finish(.failure(AppError.message("The voice didn't respond."))) }
                synthesizer.write(utterance) { buffer in
                    guard let pcm = buffer as? AVAudioPCMBuffer, pcm.frameLength > 0 else { return finish(.success(())) }
                    do {
                        if recording.file == nil { recording.file = try AVAudioFile(forWriting: url, settings: pcm.format.settings, commonFormat: pcm.format.commonFormat, interleaved: pcm.format.isInterleaved) }
                        try recording.file?.write(from: pcm)
                    } catch { finish(.failure(error)) }
                }
            }
            progress(Double(i + 1) / Double(pieces.count))
        }
        guard recording.file != nil else { throw AppError.message("The voice couldn't be recorded.") }
        recording.file = nil  // closes it
    }
}

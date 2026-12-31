import CryptoKit
import ImageIO
import PDFKit
import UniformTypeIdentifiers

/// Everything there is to know about a file, ready to be shown and copied.
enum FileFacts {
    struct Fact: Identifiable, Equatable, Sendable {
        let name: String, value: String
        var id: String { name }
    }

    /// Reads from disk: call off the main thread.
    static func read(_ url: URL) -> [Fact] {
        let kind = FileKind.detect(url), values = try? url.resourceValues(forKeys: [.creationDateKey, .contentModificationDateKey])
        var facts = [Fact(name: "Name", value: url.lastPathComponent), Fact(name: "Kind", value: describe(url, kind))]
        func add(_ name: String, _ value: String?) { if let value, !value.isEmpty { facts.append(Fact(name: name, value: value)) } }
        if kind == .folder {
            let inside = contents(url)
            add("Size", bytes(inside.size))
            add("Contents", inside.files == 1 ? "1 file" : "\(inside.files) files")
        } else { add("Size", bytes(Archive.fileSize(url))) }
        switch kind {
        case .image: picture(url, add)
        case .video, .audio: media(url, add)
        case .pdf:
            if let document = PDFDocument(url: url) { add("Pages", document.isLocked ? "Locked with a password" : "\(document.pageCount)") }
        default: break
        }
        add("Made", values?.creationDate?.formatted(date: .long, time: .shortened))
        add("Changed", values?.contentModificationDate?.formatted(date: .long, time: .shortened))
        add("Folder", folder(url))
        return facts
    }

    /// The fingerprint of a file: two files with the same one are the same. Reads a little at a time, so size doesn't matter.
    static func sha256(_ url: URL) throws -> String {
        let input = try FileHandle(forReadingFrom: url)
        defer { try? input.close() }
        var hash = SHA256()
        while true {
            try Task.checkCancellation()
            let more = try autoreleasepool { () -> Bool in
                guard let chunk = try input.read(upToCount: 1 << 20), !chunk.isEmpty else { return false }
                hash.update(data: chunk)
                return true
            }
            if !more { break }
        }
        return hash.finalize().map { String(format: "%02x", $0) }.joined()
    }

    static func bytes(_ size: Int64) -> String {
        let short = ByteCountFormatter.string(fromByteCount: size, countStyle: .file)
        return size < 1000 ? short : short + " (\(size.formatted()) bytes)"
    }

    private static func describe(_ url: URL, _ kind: FileKind) -> String {
        if kind == .folder { return "Folder" }
        let ext = url.pathExtension, type: String? = ext.isEmpty ? nil : UTType(filenameExtension: ext)?.localizedDescription
        let known = type ?? kind.rawValue, name = known.prefix(1).uppercased() + String(known.dropFirst())
        return ext.isEmpty ? name : name + " (\(ext.uppercased()))"
    }

    private static func folder(_ url: URL) -> String {
        let parent = url.deletingLastPathComponent(), isPrivate = Vault.holds(url)
        let place = Paths.inside(parent, isPrivate ? Vault.home : Paths.documents) ?? parent.path, first = isPrivate ? "Private" : "Transformer"
        return place.isEmpty ? first : first + "/" + place
    }

    private static func contents(_ folder: URL) -> (files: Int, size: Int64) {
        var files = 0, size: Int64 = 0
        let all = FileManager.default.enumerator(at: folder, includingPropertiesForKeys: [.fileSizeKey, .isRegularFileKey], options: .skipsHiddenFiles)
        while let url = all?.nextObject() as? URL {
            guard let values = try? url.resourceValues(forKeys: [.fileSizeKey, .isRegularFileKey]), values.isRegularFile == true else { continue }
            files += 1
            size += Int64(values.fileSize ?? 0)
        }
        return (files, size)
    }

    private static func picture(_ url: URL, _ add: (String, String?) -> Void) {
        guard let source = CGImageSourceCreateWithURL(url as CFURL, nil), let all = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any],
              let width = all[kCGImagePropertyPixelWidth] as? Int, let height = all[kCGImagePropertyPixelHeight] as? Int else {
            // Formats that iOS doesn't know.
            if let info = Media.probe(url), info.width > 0 { add("Picture", dimensions(Int(info.width), Int(info.height))) }
            return
        }
        // From 5 on, the picture lies on its side in the file.
        let onItsSide = (all[kCGImagePropertyOrientation] as? Int ?? 1) >= 5
        add("Picture", onItsSide ? dimensions(height, width) : dimensions(width, height))
        let count = CGImageSourceGetCount(source)
        if count > 1 { add("Pictures inside", "\(count)") }
        let tells = PictureEdit.tells(url)
        add("Camera", tells.camera)
        if tells.place { add("Place", "The file says where it was taken") }
    }
    static func dimensions(_ width: Int, _ height: Int) -> String {
        let millions = Double(width * height) / 1_000_000
        return "\(width) × \(height)" + (millions >= 0.95 ? String(format: " (%.0f megapixels)", millions) : "")
    }

    private static func media(_ url: URL, _ add: (String, String?) -> Void) {
        guard let info = Media.probe(url) else { return }
        if info.has_video != 0 { add("Picture", "\(info.width) × \(info.height)") }
        if info.duration > 0 { add("Length", Cut.text(info.duration)) }
        if info.has_video != 0 { add("Video", codec(Media.string(info.video_codec))) }
        if info.has_audio != 0 { add("Sound", codec(Media.string(info.audio_codec))) }
        if info.duration > 0 {
            let rate = Double(Archive.fileSize(url)) * 8 / info.duration / 1000
            add("Bit rate", rate >= 10_000 ? String(format: "%.0f Mbit/s", rate / 1000) : rate >= 1000 ? String(format: "%.1f Mbit/s", rate / 1000) : String(format: "%.0f kbit/s", rate))
        }
    }
    private static func codec(_ name: String) -> String {
        let known = ["h264": "H.264", "hevc": "HEVC (H.265)", "av1": "AV1", "vp8": "VP8", "vp9": "VP9", "mpeg4": "MPEG-4", "prores": "ProRes", "aac": "AAC", "mp3": "MP3", "alac": "Apple Lossless", "flac": "FLAC", "opus": "Opus", "vorbis": "Vorbis", "ac3": "Dolby Digital", "eac3": "Dolby Digital Plus"]
        return known[name] ?? (name.hasPrefix("pcm_") ? "Uncompressed (PCM)" : name.uppercased())
    }
}

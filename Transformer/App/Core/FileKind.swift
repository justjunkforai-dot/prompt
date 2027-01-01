import Foundation

enum AppError: LocalizedError {
    case message(String)
    case needsPassword
    case wrongPassword
    case outOfSpace

    var errorDescription: String? {
        switch self {
        case .message(let text): return text
        case .needsPassword: return "This archive is password-protected."
        case .wrongPassword: return "That password is not correct."
        case .outOfSpace: return "Stopped: your iPhone is almost out of storage."
        }
    }
}

enum FileKind: String {
    case folder, image, video, audio, pdf, document, table, data, subtitle, model, font, archive, text, other

    static let extensions: [FileKind: Set<String>] = [
        .image: ["jpg", "jpeg", "jpe", "jfif", "png", "heic", "heif", "avif", "tif", "tiff", "gif", "bmp", "webp", "ico", "icns",
                 "jp2", "j2k", "jpf", "jls", "tga", "ras", "sun", "xwd", "fits", "dpx", "pfm", "phm", "apng", "pnm", "psd", "exr", "hdr", "svg", "dng", "cr2", "cr3", "nef", "arw", "orf", "rw2", "raf", "pef",
                 "srw", "ppm", "pgm", "pbm", "pam", "pcx", "dds", "xbm", "xpm", "qoi", "jxl", "sgi", "wbmp", "astc", "ktx"],
        .video: ["mp4", "m4v", "mov", "qt", "mkv", "webm", "avi", "wmv", "asf", "flv", "f4v", "mpg", "mpeg", "m2v", "vob", "ts", "mts",
                 "m2ts", "3gp", "3g2", "ogv", "rm", "rmvb", "divx", "mxf", "dv", "y4m", "nut", "amv", "swf", "mjpeg", "mjpg", "264", "h264", "265", "hevc", "ivf", "gxf", "roq", "bik", "smk", "wtv", "nsv"],
        .audio: ["mp3", "m4a", "m4b", "m4r", "aac", "wav", "wave", "flac", "ogg", "oga", "opus", "wma", "aif", "aiff", "aifc", "caf",
                 "ac3", "eac3", "dts", "amr", "ape", "wv", "mka", "au", "snd", "mp2", "spx", "tta", "voc", "ra", "gsm", "mpc", "alac", "weba", "w64", "rf64", "sbc", "g722", "aptx", "shn", "tak", "ofr", "dsf", "dff", "qcp", "awb", "adts"],
        .pdf: ["pdf", "ai"],
        .document: ["docx", "docm", "dotx", "doc", "rtf", "odt", "html", "htm", "xhtml", "webarchive", "md", "markdown", "epub",
                    "fb2", "mobi", "azw", "azw3", "prc", "ipynb", "pptx", "ppsx", "ppt", "odp", "pages", "key"],
        .table: ["xlsx", "xlsm", "xls", "ods", "csv", "tsv", "numbers", "sqlite", "sqlite3", "db"],
        .data: ["json", "yaml", "yml", "xml", "plist", "geojson", "gpx", "kml", "rss"],
        .subtitle: ["srt", "vtt", "ass", "ssa"],
        .model: ["obj", "stl", "ply", "usd", "usda", "usdc", "usdz", "abc"],
        .font: ["ttf", "otf", "ttc"],
        .archive: ["zip", "7z", "rar", "tar", "gz", "tgz", "bz2", "tbz", "tbz2", "xz", "txz", "lzma", "zst", "tzst", "iso", "cab", "lha",
                   "lzh", "cpio", "ar", "deb", "rpm", "jar", "war", "apk", "aab", "ipa", "cbz", "cbr", "cb7", "cbt", "xar", "z", "001",
                   "warc", "whl", "xpi", "crx", "vsix", "nupkg", "appx", "msix", "sketch", "xapk", "b64", "dmg", "wim", "swm", "esd", "vhd", "vhdx", "vdi", "vmdk",
                   "qcow", "qcow2", "img", "msi", "msp", "exe", "dll", "arj", "chm", "squashfs", "sqfs", "snap", "appimage", "hfs", "hfsx",
                   "apfs", "udf", "cramfs", "ext4", "ntfs", "fat", "simg", "lpimg", "pkg", "ova", "lz", "tlz", "taz", "ppmd", "apks", "apkm"],
        .text: ["txt", "text", "log", "swift", "c", "h", "m", "mm", "cpp", "hpp", "cc", "cs", "java", "kt", "js", "mjs", "jsx", "tsx",
                "py", "rb", "go", "rs", "php", "pl", "lua", "sh", "bash", "zsh", "bat", "ps1", "sql", "css", "scss", "less", "ini",
                "conf", "cfg", "toml", "env", "properties", "gradle", "tex", "r", "dart", "vue", "ics", "vcf", "eml", "diff", "patch"],
    ]

    private static let byExtension: [String: FileKind] = {
        var map: [String: FileKind] = [:]
        for (kind, list) in extensions { for ext in list { map[ext] = kind } }
        return map
    }()

    /// Cheap guess from the name, for lists.
    static func quick(_ url: URL) -> FileKind {
        var isDir: ObjCBool = false
        if FileManager.default.fileExists(atPath: url.path, isDirectory: &isDir), isDir.boolValue { return .folder }
        return byExtension[url.pathExtension.lowercased()] ?? .other
    }

    /// Looks inside the file, so wrong or missing extensions still work. Reads from disk: call off the main thread.
    static func detect(_ url: URL) -> FileKind {
        let guess = quick(url)
        if guess == .folder { return .folder }
        let head = readHead(url, 4096)
        if head.isEmpty { return guess == .other ? .text : guess }
        if let magic = fromMagic(head) {
            switch (magic, guess) {
            case (.archive, .document), (.archive, .table), (.archive, .model): return guess  // docx, xlsx, usdz… are zips
            case (.pdf, _): return .pdf
            case (.image, .document), (.image, .table): return .image
            case (.image, _): return .image
            case (.archive, _): return .archive
            default: return magic
            }
        }
        // ".ts" is both MPEG video and TypeScript.
        if url.pathExtension.lowercased() == "ts", head.first != 0x47, looksLikeText(head) { return .text }
        if guess != .other { return guess }
        if looksLikeText(head) { return .text }
        if Archive.canOpen(url) { return .archive }
        if let info = Media.probe(url) { return info.has_video != 0 ? .video : .audio }
        if (try? Archive.list(url)) != nil { return .archive }
        return .other
    }

    static func readHead(_ url: URL, _ count: Int) -> Data {
        guard let handle = try? FileHandle(forReadingFrom: url) else { return Data() }
        defer { try? handle.close() }
        return (try? handle.read(upToCount: count)) ?? Data()
    }

    static func looksLikeText(_ data: Data) -> Bool {
        if data.starts(with: [0xFF, 0xFE]) || data.starts(with: [0xFE, 0xFF]) { return true }
        if data.contains(0) { return false }
        let control = data.filter { $0 < 32 && ![9, 10, 12, 13, 27].contains($0) }.count
        return control * 50 <= data.count
    }

    private static func fromMagic(_ d: Data) -> FileKind? {
        func at(_ offset: Int, _ bytes: [UInt8]) -> Bool {
            d.count >= offset + bytes.count && Array(d[(d.startIndex + offset)..<(d.startIndex + offset + bytes.count)]) == bytes
        }
        func text(_ offset: Int, _ s: String) -> Bool { at(offset, Array(s.utf8)) }
        if text(0, "%PDF-") { return .pdf }
        if at(0, [0xFF, 0xD8, 0xFF]) || at(0, [0x89, 0x50, 0x4E, 0x47]) || text(0, "GIF8") || text(0, "8BPS") { return .image }
        if text(0, "RIFF") {
            if text(8, "WEBP") { return .image }
            if text(8, "WAVE") { return .audio }
            if text(8, "AVI ") { return .video }
        }
        if text(4, "ftyp") {
            if ["heic", "heix", "mif1", "msf1", "avif", "avis", "crx "].contains(where: { text(8, $0) }) { return .image }
            if ["M4A ", "M4B "].contains(where: { text(8, $0) }) { return .audio }
            return nil  // mp4 family: trust the extension, else FFmpeg decides
        }
        if at(0, [0x50, 0x4B, 3, 4]) || at(0, [0x50, 0x4B, 5, 6]) || text(0, "Rar!") || at(0, [0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C])
            || at(0, [0x1F, 0x8B]) || text(0, "BZh") || at(0, [0xFD, 0x37, 0x7A, 0x58, 0x5A]) || at(0, [0x28, 0xB5, 0x2F, 0xFD])
            || text(0, "MSCF") || text(257, "ustar") { return .archive }
        if text(0, "SQLite format 3") { return .table }
        if text(0, "ID3") || text(0, "fLaC") { return .audio }
        return nil
    }
}

/// Decodes text in whatever encoding it happens to be in.
func decodeText(_ data: Data) -> String {
    if data.isEmpty { return "" }
    if data.starts(with: [0xFF, 0xFE]) || data.starts(with: [0xFE, 0xFF]), let s = String(data: data, encoding: .utf16) { return s }
    if let s = String(data: data, encoding: .utf8) { return s.hasPrefix("\u{FEFF}") ? String(s.dropFirst()) : s }
    var converted: NSString?
    var lossy: ObjCBool = false
    _ = NSString.stringEncoding(for: data, encodingOptions: [.allowLossyKey: false], convertedString: &converted, usedLossyConversion: &lossy)
    return (converted as String?) ?? String(decoding: data, as: UTF8.self)
}

enum Paths {
    static let documents = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]

    /// Set while a job runs: everything it makes lands in here and disappears with it.
    @TaskLocal static var scope: URL?

    /// Runs `body` and then deletes all temporary files it made. Results must have been moved out by then.
    static func cleaningUp<T>(_ body: () async throws -> T) async throws -> T {
        let folder = try temporary()
        defer { try? FileManager.default.removeItem(at: folder) }
        return try await $scope.withValue(folder) { try await body() }
    }

    /// A fresh private folder. Leftovers are cleared at launch.
    static func temporary() throws -> URL {
        let url = (scope ?? FileManager.default.temporaryDirectory).appendingPathComponent("work-" + UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }

    /// Whether iOS put a file here because another app sent it. Folders of that name elsewhere belong to others.
    static func isInOurInbox(_ url: URL) -> Bool { contains(url, in: documents.appendingPathComponent("Inbox")) }
    static func isOurs(_ url: URL) -> Bool { contains(url, in: documents) }
    private static func contains(_ url: URL, in folder: URL) -> Bool {
        url.resolvingSymlinksInPath().path.hasPrefix(folder.resolvingSymlinksInPath().path + "/")
    }

    /// The same place has two names, with and without "/private" in front. This is always the short one.
    static func plain(_ url: URL) -> String { let path = url.standardizedFileURL.path; return path.hasPrefix("/private/") ? String(path.dropFirst(8)) : path }
    /// Where something is below a folder, like "Music/Song.mp3". Empty for the folder itself, nil when it's somewhere else.
    static func inside(_ url: URL, _ folder: URL) -> String? {
        let home = plain(folder), path = plain(url)
        return path == home ? "" : path.hasPrefix(home + "/") ? String(path.dropFirst(home.count + 1)) : nil
    }

    /// The folder where something was started, or the first one when that's gone by now.
    static func remaining(_ folder: URL) -> URL {
        var isFolder: ObjCBool = false
        if FileManager.default.fileExists(atPath: folder.path, isDirectory: &isFolder), isFolder.boolValue { return folder }
        return Vault.holds(folder) ? Vault.home : documents
    }

    static func cleanTemporary() {
        let fm = FileManager.default
        let left = ((try? fm.contentsOfDirectory(at: fm.temporaryDirectory, includingPropertiesForKeys: nil)) ?? []).filter { $0.lastPathComponent.hasPrefix("work-") }
        // What's new from now on has other names. An archive that was cut short can leave thousands of files, and the app shouldn't open only after those are gone.
        if !left.isEmpty { DispatchQueue.global(qos: .utility).async { for item in left { try? FileManager.default.removeItem(at: item) } } }
    }

    /// `folder/name`, or "name 2", "name 3"… when taken.
    static func unique(_ name: String, in folder: URL) -> URL {
        let first = folder.appendingPathComponent(name)
        guard FileManager.default.fileExists(atPath: first.path) else { return first }
        let base = stem(name), ext = String(name.dropFirst(base.count))
        for n in 2... {
            let url = folder.appendingPathComponent("\(base) \(n)\(ext)")
            if !FileManager.default.fileExists(atPath: url.path) { return url }
        }
        return first
    }

    /// File name without its extension, treating ".tar.gz" as one.
    static func stem(_ name: String) -> String {
        let ns = (name as NSString).deletingPathExtension
        if ns.isEmpty { return name }
        return ns.lowercased().hasSuffix(".tar") ? String(ns.dropLast(4)) : ns
    }
}

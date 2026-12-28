import Foundation

/// Archives and disk images. libarchive goes first (it streams, and reads odd file names well);
/// 7-Zip takes over for encryption and the many formats only it knows: dmg, msi, wim, vhd, exe…
enum Archive {
    struct Entry: Identifiable, Hashable {
        let id: Int
        let path: String
        let size: Int64
        let isFolder: Bool
        let isEncrypted: Bool
    }

    /// Formats this app can create. `gz`-style ones hold a single file.
    static let writable = ["zip", "7z", "tar", "tar.gz", "tar.bz2", "tar.xz", "tar.zst", "tar.lz", "tar.lzma", "tar.Z", "iso", "wim", "cpio",
                           "cbz", "cbt", "cb7", "jar", "gz", "bz2", "xz", "zst", "lz", "lzma", "Z"]
    static let singleFile: Set<String> = ["gz", "bz2", "xz", "zst", "lz", "lzma", "Z"]
    static let encryptable: Set<String> = ["zip", "7z", "cbz", "cb7"]

    private static let regular: UInt32 = 0o100000, directory: UInt32 = 0o040000
    // libarchive converts names through the C locale, which is ASCII-only by default.
    private static let locale: Void = { setlocale(LC_CTYPE, "UTF-8") }()

    // MARK: Reading

    private static func fail(_ a: OpaquePointer) -> AppError {
        .message("Couldn't read this archive: " + (archive_error_string(a).map { String(cString: $0) } ?? "it may be damaged."))
    }

    /// Multi-part archives (x.part1.rar, x.7z.001) are read as one when all the parts sit in the same folder.
    static func volumes(_ url: URL) -> [URL] {
        let name = url.lastPathComponent
        guard let r = name.range(of: #"(?<=\.part)0*1(?=\.rar$)|(?<=\.)001$"#, options: [.regularExpression, .caseInsensitive]) else { return [url] }
        let width = name[r].count
        var parts = [url]
        for n in 2... {
            let digits = String(n)
            let padded = String(repeating: "0", count: max(0, width - digits.count)) + digits
            let next = url.deletingLastPathComponent().appendingPathComponent(name.replacingCharacters(in: r, with: padded))
            guard FileManager.default.fileExists(atPath: next.path) else { break }
            parts.append(next)
        }
        return parts
    }

    private static func open<T>(_ url: URL, _ body: (OpaquePointer) throws -> T) throws -> T {
        _ = locale
        guard let a = archive_read_new() else { throw AppError.message("Out of memory.") }
        defer { archive_read_free(a) }
        archive_read_support_filter_all(a)
        // Not "all": the mtree reader would accept ordinary text files.
        for enable in [archive_read_support_format_zip, archive_read_support_format_7zip, archive_read_support_format_rar,
                       archive_read_support_format_rar5, archive_read_support_format_tar, archive_read_support_format_gnutar,
                       archive_read_support_format_cab, archive_read_support_format_iso9660, archive_read_support_format_lha,
                       archive_read_support_format_cpio, archive_read_support_format_ar, archive_read_support_format_warc,
                       archive_read_support_format_raw] { _ = enable(a) }
        var names: [UnsafePointer<CChar>?] = volumes(url).map { UnsafePointer(strdup($0.path)) } + [nil]
        defer { names.forEach { free(UnsafeMutablePointer(mutating: $0)) } }
        guard archive_read_open_filenames(a, &names, 65536) == ARCHIVE_OK else { throw fail(a) }
        return try body(a)
    }

    private static func name(_ entry: OpaquePointer) -> String {
        if let raw = archive_entry_pathname(entry) {
            let data = Data(bytes: raw, count: strlen(raw))
            if let s = String(data: data, encoding: .utf8) { return s }
            return decodeText(data)
        }
        return archive_entry_pathname_utf8(entry).map { String(cString: $0) } ?? "file"
    }

    /// The "raw" reader accepts any bytes, so it only counts when something was actually decompressed.
    private static func isPlainFile(_ a: OpaquePointer) -> Bool {
        archive_format(a) == ARCHIVE_FORMAT_RAW && archive_filter_count(a) <= 1
    }

    private static func forEach(_ url: URL, _ body: (OpaquePointer, OpaquePointer, String) throws -> Void) throws {
        try open(url) { a in
            var entry: OpaquePointer?
            while true {
                let r = archive_read_next_header(a, &entry)
                if r == ARCHIVE_EOF { return }
                guard r >= ARCHIVE_WARN, let entry else { throw fail(a) }
                if isPlainFile(a) { throw AppError.message("This file isn't an archive, so there's nothing to extract.") }
                let raw = archive_format(a) == ARCHIVE_FORMAT_RAW
                try body(a, entry, raw ? Paths.stem(url.lastPathComponent) : name(entry))
            }
        }
    }

    static func canOpen(_ url: URL) -> Bool {
        (try? open(url) { a -> Bool in
            var entry: OpaquePointer?
            return archive_read_next_header(a, &entry) >= ARCHIVE_WARN && !isPlainFile(a)
        }) ?? false
    }

    static func list(_ url: URL) throws -> [Entry] {
        do {
            var out: [Entry] = []
            try forEach(url) { _, e, path in
                out.append(Entry(id: out.count, path: path, size: archive_entry_size_is_set(e) != 0 ? archive_entry_size(e) : -1,
                                 isFolder: UInt32(archive_entry_filetype(e)) == directory, isEncrypted: archive_entry_is_encrypted(e) != 0))
            }
            return out
        } catch { return try list7z(url) }
    }

    /// Path components that are safe to create below the destination: no "..", no absolute paths.
    static func safeComponents(_ path: String) -> [String] {
        path.replacingOccurrences(of: "\\", with: "/").split(separator: "/").map(String.init)
            .filter { $0 != "." && $0 != ".." && !$0.contains("\0") }
            .map { $0.utf8.count <= 250 ? $0 : String($0.prefix(60)) + "." + String(($0 as NSString).pathExtension.prefix(20)) }
    }

    /// Extracts everything, or just the entries whose paths are in `only`.
    static func extract(_ url: URL, to folder: URL, password: String? = nil, only: Set<String>? = nil,
                        progress: @escaping (Double) -> Void = { _ in }) async throws {
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        if password == nil {
            do { return try extractStreaming(url, to: folder, only: only, progress: progress) }
            catch is CancellationError { throw CancellationError() }
            catch AppError.outOfSpace { throw AppError.outOfSpace }
            catch {}
        }
        try await extract7z(url, to: folder, password: password, only: only)
    }

    /// Synchronous, for the small zips inside documents.
    static func unpackDocument(_ url: URL, to folder: URL) throws {
        try extractStreaming(url, to: folder, only: nil, progress: { _ in })
    }

    private static func extractStreaming(_ url: URL, to folder: URL, only: Set<String>?, progress: (Double) -> Void) throws {
        let fm = FileManager.default
        let total = Double(volumes(url).reduce(0) { $0 + fileSize($1) })
        var sinceCheck: Int64 = .max
        try forEach(url) { a, e, path in
            try Task.checkCancellation()
            if let only, !only.contains(path) { return }
            let parts = safeComponents(path)
            guard !parts.isEmpty, parts[0] != "__MACOSX", parts.last != ".DS_Store" else { return }
            let target = parts.reduce(folder) { $0.appendingPathComponent($1) }
            if UInt32(archive_entry_filetype(e)) == directory {
                try fm.createDirectory(at: target, withIntermediateDirectories: true)
                return
            }
            try fm.createDirectory(at: target.deletingLastPathComponent(), withIntermediateDirectories: true)
            if let link = archive_entry_hardlink(e) {
                let source = safeComponents(String(cString: link)).reduce(folder) { $0.appendingPathComponent($1) }
                try? fm.copyItem(at: source, to: target)
                return
            }
            // Symbolic links and devices are skipped: they could point outside the folder.
            guard UInt32(archive_entry_filetype(e)) == regular else { return }
            guard fm.createFile(atPath: target.path, contents: nil) else { throw AppError.message("Couldn't create “\(parts.last!)”.") }
            let out = try FileHandle(forWritingTo: target)
            defer { try? out.close() }
            var buffer: UnsafeRawPointer?
            var size = 0
            var offset: Int64 = 0
            while true {
                let r = archive_read_data_block(a, &buffer, &size, &offset)
                if r == ARCHIVE_EOF { break }
                guard r >= ARCHIVE_WARN else { throw fail(a) }
                guard size > 0, let buffer else { continue }
                sinceCheck = sinceCheck.addingReportingOverflow(Int64(size)).overflow ? .max : sinceCheck + Int64(size)
                if sinceCheck > 32 << 20 {
                    sinceCheck = 0
                    try Task.checkCancellation()
                    try requireFreeSpace()
                    if total > 0 { progress(min(1, Double(archive_filter_bytes(a, -1)) / total)) }
                }
                try out.seek(toOffset: UInt64(offset))
                try out.write(contentsOf: Data(bytesNoCopy: UnsafeMutableRawPointer(mutating: buffer), count: size, deallocator: .none))
            }
        }
    }

    /// Stops runaway archives ("zip bombs") before they fill the phone.
    private static func requireFreeSpace() throws {
        let values = try? Paths.documents.resourceValues(forKeys: [.volumeAvailableCapacityKey])
        if let free = values?.volumeAvailableCapacity, free < 200 << 20 {
            throw AppError.outOfSpace
        }
    }

    // MARK: 7-Zip

    private static func log(_ url: URL) -> String { decodeText((try? Data(contentsOf: url)) ?? Data()) }

    private static func reason(_ output: String, password: String?) -> AppError {
        if output.contains("Wrong password") || output.contains("encrypted archive") {
            return password == nil ? .needsPassword : .message("That password is not correct.")
        }
        if output.contains("Cannot open the file as archive") || output.contains("Can not open the file as archive") {
            return .message("This file isn't an archive that can be opened, or it is damaged.")
        }
        let line = output.split(separator: "\n").first { $0.contains("ERROR") }.map(String.init) ?? "it may be damaged."
        return .message("Couldn't read this archive: \(line)")
    }

    private static func list7z(_ url: URL) throws -> [Entry] {
        let logFile = try Paths.temporary().appendingPathComponent("log.txt")
        let status = Engine.runBlocking(["7zz", "l", "-slt", "-ba", "-p", "--", url.path]) { af_7z_run($0, $1, logFile.path) }
        let output = log(logFile)
        guard status <= 1 else { throw reason(output, password: nil) }
        var out: [Entry] = []
        for block in output.components(separatedBy: "\n\n") {
            var fields: [Substring: Substring] = [:]
            for line in block.split(separator: "\n") {
                if let r = line.range(of: " = ") { fields[line[..<r.lowerBound]] = line[r.upperBound...] }
            }
            guard let path = fields["Path"] else { continue }
            let attributes = fields["Attributes"] ?? fields["Mode"] ?? ""
            out.append(Entry(id: out.count, path: String(path), size: Int64(fields["Size"] ?? "") ?? -1,
                             isFolder: fields["Folder"] == "+" || attributes.lowercased().hasPrefix("d"), isEncrypted: fields["Encrypted"] == "+"))
        }
        return out
    }

    private static func extract7z(_ url: URL, to folder: URL, password: String?, only: Set<String>?) async throws {
        try requireFreeSpace()
        let logFile = try Paths.temporary().appendingPathComponent("log.txt")
        var arguments = ["7zz", "x", "-y", "-aoa", "-bd", "-spd", "-p" + (password ?? ""), "-o" + folder.path, "--", url.path]
        if let only { arguments += only.sorted() }
        let status = try await Engine.run(arguments, start: { af_7z_run($0, $1, logFile.path) }, cancel: af_7z_cancel)
        // Links could point outside the folder, so none are kept.
        let fm = FileManager.default
        for case let item as URL in fm.enumerator(at: folder, includingPropertiesForKeys: [.isSymbolicLinkKey]) ?? .init()
        where (try? item.resourceValues(forKeys: [.isSymbolicLinkKey]))?.isSymbolicLink == true { try? fm.removeItem(at: item) }
        guard status <= 1 else { throw reason(log(logFile), password: password) }
    }

    private static func create7z(_ url: URL, from items: [URL], type: String, password: String?) async throws {
        let logFile = try Paths.temporary().appendingPathComponent("log.txt")
        var arguments = ["7zz", "a", "-y", "-bd", "-spd", "-t" + type]
        if let password, !password.isEmpty { arguments += ["-p" + password, type == "7z" ? "-mhe=on" : "-mem=AES256"] }
        let status = try await Engine.run(arguments + ["--", url.path] + items.map(\.path), start: { af_7z_run($0, $1, logFile.path) }, cancel: af_7z_cancel)
        guard status <= 1 else { throw reason(log(logFile), password: password) }
    }

    static func fileSize(_ url: URL) -> Int64 {
        Int64((try? url.resourceValues(forKeys: [.fileSizeKey]))?.fileSize ?? 0)
    }

    // MARK: Writing

    static func create(_ url: URL, from items: [URL], format: String, password: String? = nil,
                       progress: @escaping (Double) -> Void = { _ in }) async throws {
        let format = ["cbz": "zip", "jar": "zip", "cb7": "7z", "cbt": "tar"][format] ?? format
        if format == "wim" { return try await create7z(url, from: items, type: "wim", password: nil) }
        if let password, !password.isEmpty {
            guard encryptable.contains(format) else { throw AppError.message("Only zip and 7z can have a password.") }
            return try await create7z(url, from: items, type: format, password: password)
        }
        try createStreaming(url, from: items, format: format, progress: progress)
    }

    private static func createStreaming(_ url: URL, from items: [URL], format: String, progress: (Double) -> Void) throws {
        let fm = FileManager.default
        var files: [(name: String, url: URL, isFolder: Bool)] = []
        for item in items {
            let isFolder = FileKind.quick(item) == .folder
            files.append((item.lastPathComponent, item, isFolder))
            guard isFolder else { continue }
            let children = (fm.enumerator(atPath: item.path)?.allObjects as? [String] ?? []).sorted()
            for child in children where (child as NSString).lastPathComponent != ".DS_Store" {
                let full = item.appendingPathComponent(child)
                files.append((item.lastPathComponent + "/" + child, full, FileKind.quick(full) == .folder))
            }
        }
        if singleFile.contains(format), files.count != 1 || files[0].isFolder {
            throw AppError.message(".\(format) holds exactly one file. Choose tar.\(format) or zip for folders and groups of files.")
        }
        let total = Double(max(1, files.reduce(0) { $0 + ($1.isFolder ? 0 : fileSize($1.url)) }))
        var done = 0.0
        try write(url, format: format) { a in
            for file in files {
                try add(a, name: file.name, isFolder: file.isFolder, size: file.isFolder ? 0 : fileSize(file.url)) { emit in
                    let input = try FileHandle(forReadingFrom: file.url)
                    defer { try? input.close() }
                    while true {
                        try Task.checkCancellation()
                        let more = try autoreleasepool { () -> Bool in
                            guard let chunk = try input.read(upToCount: 1 << 20), !chunk.isEmpty else { return false }
                            try emit(chunk)
                            done += Double(chunk.count)
                            return true
                        }
                        if !more { break }
                        progress(done / total)
                    }
                }
            }
        }
    }

    /// Builds a zip from memory: docx, xlsx and epub are all zips. `stored` entries aren't compressed.
    static func zip(_ url: URL, entries: [(name: String, data: Data, stored: Bool)]) throws {
        try write(url, format: "zip") { a in
            for e in entries {
                _ = e.stored ? archive_write_zip_set_compression_store(a) : archive_write_zip_set_compression_deflate(a)
                try add(a, name: e.name, isFolder: false, size: Int64(e.data.count)) { emit in try emit(e.data) }
            }
        }
    }

    private static func write(_ url: URL, format: String, _ body: (OpaquePointer) throws -> Void) throws {
        _ = locale
        guard let a = archive_write_new() else { throw AppError.message("Out of memory.") }
        defer { archive_write_free(a) }
        func check(_ r: Int32) throws {
            if r < ARCHIVE_WARN { throw AppError.message(archive_error_string(a).map { String(cString: $0) } ?? "Couldn't write the archive.") }
        }
        switch format {
        case "zip":
            try check(archive_write_set_format_zip(a))
            archive_write_set_options(a, "zip:hdrcharset=UTF-8")
        case "7z": try check(archive_write_set_format_7zip(a))
        case "iso": try check(archive_write_set_format_iso9660(a))
        case "cpio": try check(archive_write_set_format_cpio_newc(a))
        case _ where singleFile.contains(format): try check(archive_write_set_format_raw(a))
        default: try check(archive_write_set_format_pax_restricted(a))
        }
        switch format.split(separator: ".").last {
        case "gz": try check(archive_write_add_filter_gzip(a))
        case "bz2": try check(archive_write_add_filter_bzip2(a))
        case "xz": try check(archive_write_add_filter_xz(a))
        case "zst": try check(archive_write_add_filter_zstd(a))
        case "lz": try check(archive_write_add_filter_lzip(a))
        case "lzma": try check(archive_write_add_filter_lzma(a))
        case "Z": try check(archive_write_add_filter_compress(a))
        default: break
        }
        try check(archive_write_open_filename(a, url.path))
        try body(a)
        try check(archive_write_close(a))
    }

    private static func add(_ a: OpaquePointer, name: String, isFolder: Bool, size: Int64,
                            _ body: ((Data) throws -> Void) throws -> Void) throws {
        guard let e = archive_entry_new() else { throw AppError.message("Out of memory.") }
        defer { archive_entry_free(e) }
        func fail() -> AppError { .message(archive_error_string(a).map { String(cString: $0) } ?? "Couldn't write the archive.") }
        archive_entry_set_pathname_utf8(e, name)
        archive_entry_set_filetype(e, isFolder ? directory : regular)
        archive_entry_set_perm(e, isFolder ? 0o755 : 0o644)
        archive_entry_set_size(e, size)
        archive_entry_set_mtime(e, time(nil), 0)
        guard archive_write_header(a, e) >= ARCHIVE_WARN else { throw fail() }
        if !isFolder {
            try body { chunk in
                let n = chunk.withUnsafeBytes { archive_write_data(a, $0.baseAddress, $0.count) }
                if n < 0 { throw fail() }
            }
        }
        guard archive_write_finish_entry(a) >= ARCHIVE_WARN else { throw fail() }
    }
}

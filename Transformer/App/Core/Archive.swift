import Foundation

/// Builds binary headers field by field.
struct LittleEndian {
    var data = Data()
    mutating func add8(_ values: Int...) { for n in values { data.append(UInt8(n & 255)) } }
    mutating func add16(_ values: Int...) { for n in values { add8(n, n >> 8) } }
    mutating func add32(_ values: Int...) { for n in values { add8(n, n >> 8, n >> 16, n >> 24) } }
}

/// zlib's function, which the method of the same name below would otherwise hide.
private func finishDeflate(_ stream: UnsafeMutablePointer<z_stream>) -> Int32 { deflate(stream, Z_FINISH) }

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
    /// libarchive converts names through the C locale, which is ASCII-only until changed. Not every system
    /// ships a UTF-8 one; without it, names that need converting are left to 7-Zip, which has its own tables.
    private static let hasUTF8Locale: Bool = ["UTF-8", "en_US.UTF-8", "C.UTF-8"].contains { (name: String) in setlocale(LC_CTYPE, name) != nil }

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
        _ = hasUTF8Locale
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

    private static func name(_ entry: OpaquePointer) -> String? {
        if let raw = archive_entry_pathname(entry) {
            let data = Data(bytes: raw, count: strlen(raw))
            if let s = String(data: data, encoding: .utf8) { return s }
            return decodeText(data)
        }
        return archive_entry_pathname_utf8(entry).map { String(cString: $0) }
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
                guard let path = raw ? Paths.stem(url.lastPathComponent) : name(entry) else { throw AppError.message("This archive has file names that can't be read.") }
                try body(a, entry, path)
            }
        }
    }

    static func canOpen(_ url: URL) -> Bool {
        (try? open(url) { a -> Bool in
            var entry: OpaquePointer?
            return archive_read_next_header(a, &entry) >= ARCHIVE_WARN && !isPlainFile(a)
        }) ?? false
    }

    static func list(_ url: URL, password: String? = nil) throws -> [Entry] {
        do {
            var out: [Entry] = []
            try forEach(url) { _, e, path in
                out.append(Entry(id: out.count, path: path, size: archive_entry_size_is_set(e) != 0 ? archive_entry_size(e) : -1,
                                 isFolder: UInt32(archive_entry_filetype(e)) == directory, isEncrypted: archive_entry_is_encrypted(e) != 0))
            }
            return out
        } catch { return try list7z(url, password) }
    }

    /// Path components that are safe to create below the destination: no "..", no absolute paths.
    static func safeComponents(_ path: String) -> [String] {
        var parts: [String] = []
        for piece in path.replacingOccurrences(of: "\\", with: "/").split(separator: "/") {
            let part = String(piece)
            if part == "." || part == ".." || part.contains("\0") { continue }
            // The file system allows 255 bytes per name.
            if part.utf8.count <= 250 { parts.append(part) } else { parts.append("\(part.prefix(60)).\((part as NSString).pathExtension.prefix(20))") }
        }
        return parts
    }

    /// What went wrong in an archive that could still be partly rescued.
    struct Damage {
        var files: [String]  // names that came out broken
        var isCutShort: Bool
        var good: Int

        var summary: String {
            let names = files.prefix(6).map { "• " + ($0 as NSString).lastPathComponent }.joined(separator: "\n") + (files.count > 6 ? "\n• and \(files.count - 6) more" : "")
            var text = good == 1 ? "1 file was rescued." : "\(good) files were rescued."
            if !files.isEmpty { text += "\n\nDamaged inside the archive:\n\(names)\n\nWhat could be read of them is saved as “(damaged)” and may play or open partly." }
            if isCutShort { text += "\n\nThe archive also stops too early, so files at its end may be missing." }
            return text + "\n\nThis usually means the download didn't finish properly. Downloading it again normally fixes it."
        }
    }

    /// Extracts everything, or just the entries whose paths are in `only`.
    /// A damaged archive doesn't fail as long as something in it is intact: the result then says what was lost.
    @discardableResult
    static func extract(_ url: URL, to folder: URL, password: String? = nil, only: Set<String>? = nil,
                        progress: @escaping (Double) -> Void = { _ in }) async throws -> Damage? {
        let fm = FileManager.default
        try fm.createDirectory(at: folder, withIntermediateDirectories: true)
        if password == nil {
            let before = Set((try? fm.contentsOfDirectory(atPath: folder.path)) ?? [])
            do { try extractStreaming(url, to: folder, only: only, progress: progress); return nil }
            catch is CancellationError { throw CancellationError() }
            catch AppError.outOfSpace { throw AppError.outOfSpace }
            catch {
                // 7-Zip starts from the beginning, so what's here already would come twice.
                for name in (try? fm.contentsOfDirectory(atPath: folder.path)) ?? [] where !before.contains(name) { try? fm.removeItem(at: folder.appendingPathComponent(name)) }
            }
        }
        return try await extract7z(url, to: folder, password: password, only: only)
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
            var target = parts.reduce(folder) { $0.appendingPathComponent($1) }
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
            // An archive can hold two files of the same name. Both are worth something.
            if fm.fileExists(atPath: target.path) { target = Paths.unique(target.lastPathComponent, in: target.deletingLastPathComponent()) }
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
            return password == nil ? .needsPassword : .wrongPassword
        }
        if output.contains("Cannot open the file as archive") || output.contains("Can not open the file as archive") {
            return .message("This file isn't an archive that can be opened, or it is damaged.")
        }
        if ["Data Error", "CRC Failed", "Unexpected end"].contains(where: output.contains) {
            return .message("This archive is damaged and nothing in it could be rescued. The download probably didn't finish; try downloading it again.")
        }
        // The reason sits on the "ERROR" line or right below it.
        let lines = output.split(separator: "\n").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
        let at = lines.firstIndex { $0.uppercased().contains("ERROR") }
        let reason = at.map { i in lines[i...].prefix(2).joined(separator: " ").replacingOccurrences(of: "ERROR: ", with: "") }
        return .message("This archive didn't work: \(reason ?? "it may be damaged").")
    }

    private static func list7z(_ url: URL, _ password: String?) throws -> [Entry] {
        let logFile = try Paths.temporary().appendingPathComponent("log.txt")
        // -bsp0: progress text would otherwise run into the first entry.
        let status = Engine.runBlocking(["7zz", "l", "-slt", "-ba", "-bd", "-bsp0", "-p" + (password ?? ""), "--", url.path]) { af_7z_run($0, $1, logFile.path) }
        let output = log(logFile)
        guard status <= 1 else { throw reason(output, password: password) }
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
        if out.isEmpty, !output.allSatisfy(\.isWhitespace) {
            throw AppError.message("The contents of this archive couldn't be listed: \(output.prefix(300))")
        }
        return out
    }

    private static func extract7z(_ url: URL, to folder: URL, password: String?, only: Set<String>?) async throws -> Damage? {
        try requireFreeSpace()
        let logFile = try Paths.temporary().appendingPathComponent("log.txt")
        var arguments = ["7zz", "x", "-y", "-aou", "-bd", "-bsp0", "-spd", "-p" + (password ?? ""), "-o" + folder.path, "--", url.path]
        if let only { arguments += only.sorted() }
        let full = Flag()
        let status = try await Engine.run(arguments, start: { af_7z_run($0, $1, logFile.path) }, cancel: af_7z_cancel) {
            if (try? requireFreeSpace()) == nil { full.set(); af_7z_cancel() }
        }
        if full.isSet { throw AppError.outOfSpace }
        removeLinks(in: folder)
        if status <= 1 { return nil }
        let output = log(logFile)
        guard status == 2, let damage = salvage(folder, output) else { throw reason(output, password: password) }
        return damage
    }

    /// After a failed extraction: sorts good files from broken ones. Nil when nothing usable came out.
    private static func salvage(_ folder: URL, _ output: String) -> Damage? {
        if output.contains("Wrong password") || output.contains("encrypted archive") || output.contains("Unsupported Method") { return nil }
        let fm = FileManager.default
        var broken: [String] = []
        for line in output.split(separator: "\n") where line.hasPrefix("ERROR: ") {
            // "ERROR: CRC Failed : folder/name.mp4"
            guard let separator = line.range(of: " : ") else { continue }
            let path = String(line[separator.upperBound...])
            let file = safeComponents(path).reduce(folder) { $0.appendingPathComponent($1) }
            broken.append(path)
            guard fm.fileExists(atPath: file.path) else { continue }
            if fileSize(file) == 0 { try? fm.removeItem(at: file); continue }
            let ext = file.pathExtension
            let name = file.deletingPathExtension().lastPathComponent + " (damaged)" + (ext.isEmpty ? "" : "." + ext)
            try? fm.moveItem(at: file, to: Paths.unique(name, in: file.deletingLastPathComponent()))
        }
        let left = (fm.enumerator(atPath: folder.path)?.allObjects as? [String] ?? [])
            .filter { FileKind.quick(folder.appendingPathComponent($0)) != .folder }
        guard !left.isEmpty else { return nil }
        let good = left.filter { !(($0 as NSString).deletingPathExtension.hasSuffix(" (damaged)")) }.count
        return Damage(files: broken, isCutShort: output.contains("Unexpected end"), good: good)
    }

    /// Links could point outside the folder, so none are kept.
    private static func removeLinks(in folder: URL) {
        let fm = FileManager.default
        guard let items = fm.enumerator(at: folder, includingPropertiesForKeys: [.isSymbolicLinkKey]) else { return }
        for case let item as URL in items {
            let values = try? item.resourceValues(forKeys: [.isSymbolicLinkKey])
            if values?.isSymbolicLink == true { try? fm.removeItem(at: item) }
        }
    }

    private static func create7z(_ url: URL, from items: [URL], type: String, password: String?) async throws {
        let logFile = try Paths.temporary().appendingPathComponent("log.txt")
        var arguments = ["7zz", "a", "-y", "-bd", "-bsp0", "-spd", "-t" + type]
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
            if format == "zip", !password.allSatisfy(\.isASCII) {
                throw AppError.message("Zip passwords can only use plain English letters, digits and symbols. Choose 7z to use any other characters.")
            }
            return try await create7z(url, from: items, type: format, password: password)
        }
        if !hasUTF8Locale, format == "zip" || format == "7z" { return try await create7z(url, from: items, type: format, password: nil) }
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

    /// Builds a zip from memory: docx, xlsx, odt and epub are all zips. Not done with libarchive, because it
    /// streams and so writes sizes after the data, which strict readers like LibreOffice reject.
    static func zip(_ url: URL, entries: [(name: String, data: Data, stored: Bool)]) throws {
        var body = Data(), directory = Data()
        for e in entries {
            let packed = e.stored ? e.data : try deflate(e.data)
            let sum = e.data.withUnsafeBytes { crc32(0, $0.bindMemory(to: UInt8.self).baseAddress, uInt($0.count)) }
            let name = Data(e.name.utf8)
            // Shared by the entry's own header and the directory at the end.
            var fields = LittleEndian()
            fields.add16(20, 0x0800, e.stored ? 0 : 8, 0, 0x21)  // version, UTF-8 names, method, 1 January 1980
            fields.add32(e.data.isEmpty ? 0 : Int(sum), packed.count, e.data.count)
            fields.add16(name.count, 0)

            var central = LittleEndian()
            central.add32(0x02014B50)
            central.add16(20)
            central.data.append(fields.data)
            central.add16(0, 0, 0)
            central.add32(0, body.count)
            directory.append(central.data)
            directory.append(name)

            var local = LittleEndian()
            local.add32(0x04034B50)
            local.data.append(fields.data)
            body.append(local.data)
            body.append(name)
            body.append(packed)
        }
        guard body.count < 0xFFFF_FFFF, entries.count < 0xFFFF else { throw AppError.message("This document is too large to save.") }
        var end = LittleEndian()
        end.add32(0x06054B50, 0)
        end.add16(entries.count, entries.count)
        end.add32(directory.count, body.count)
        end.add16(0)
        body.append(directory)
        body.append(end.data)
        try body.write(to: url)
    }

    private static func deflate(_ data: Data) throws -> Data {
        var stream = z_stream()
        guard deflateInit2_(&stream, Z_DEFAULT_COMPRESSION, Z_DEFLATED, -15, 8, Z_DEFAULT_STRATEGY, ZLIB_VERSION, Int32(MemoryLayout<z_stream>.size)) == Z_OK else { throw AppError.message("Out of memory.") }
        defer { deflateEnd(&stream) }
        var out = Data(count: Int(deflateBound(&stream, uLong(data.count))) + 16)
        let room = out.count
        let status: Int32 = data.withUnsafeBytes { input in
            out.withUnsafeMutableBytes { output in
                stream.next_in = UnsafeMutablePointer(mutating: input.bindMemory(to: UInt8.self).baseAddress)
                stream.avail_in = uInt(input.count)
                stream.next_out = output.bindMemory(to: UInt8.self).baseAddress
                stream.avail_out = uInt(room)
                return finishDeflate(&stream)
            }
        }
        guard status == Z_STREAM_END else { throw AppError.message("The document couldn't be compressed.") }
        out.count = room - Int(stream.avail_out)
        return out
    }

    private static func write(_ url: URL, format: String, _ body: (OpaquePointer) throws -> Void) throws {
        _ = hasUTF8Locale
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
        if hasUTF8Locale { archive_entry_set_pathname_utf8(e, name) } else { archive_entry_set_pathname(e, name) }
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

import AVFoundation
import PDFKit
import WebKit
import XCTest
@testable import Transformer

/// Runs the app's real converters on real files and reads every result back.
final class ConversionTests: XCTestCase {
    /// Where results are kept for a second opinion from other programs (LibreOffice, ffprobe…).
    private static let keep = ProcessInfo.processInfo.environment["RESULTS"].map { URL(fileURLWithPath: $0) }

    private func fixture(_ name: String) throws -> URL {
        let bundle = Bundle(for: Self.self)
        let source = try XCTUnwrap(bundle.url(forResource: name, withExtension: nil) ?? bundle.url(forResource: name, withExtension: nil, subdirectory: "Fixtures"), "missing \(name)")
        let copy = try Paths.temporary().appendingPathComponent(name)
        try FileManager.default.copyItem(at: source, to: copy)
        return copy
    }

    private func makePhoto() async throws -> URL {
        let url = try Paths.temporary().appendingPathComponent("photo.jpg")
        let image = UIGraphicsImageRenderer(size: CGSize(width: 320, height: 200), format: { let f = UIGraphicsImageRendererFormat(); f.scale = 1; return f }()).image { c in
            UIColor.white.setFill(); c.fill(CGRect(x: 0, y: 0, width: 320, height: 200))
            UIColor.systemRed.setFill(); c.fill(CGRect(x: 0, y: 150, width: 320, height: 50))
            ("HELLO WORLD" as NSString).draw(at: CGPoint(x: 20, y: 50), withAttributes: [.font: UIFont.boldSystemFont(ofSize: 38)])
        }
        try XCTUnwrap(image.jpegData(compressionQuality: 0.9)).write(to: url)
        return url
    }

    private func makeVideo() async throws -> URL {
        let url = try Paths.temporary().appendingPathComponent("clip.mp4")
        try await Media.ffmpeg(["-filter_complex", "testsrc=s=321x241:d=2,scale=320:240[v];sine=d=2[a]", "-map", "[v]", "-map", "[a]", "-c:v", "mpeg4", "-pix_fmt", "yuv420p", "-c:a", "aac", url.path])
        return url
    }

    private func makeSound() async throws -> URL {
        let url = try Paths.temporary().appendingPathComponent("tone.wav")
        try await Media.ffmpeg(["-filter_complex", "sine=d=2", url.path])
        return url
    }

    /// Converts into everything offered, collecting all failures instead of stopping at the first.
    private func convertToEverything(_ url: URL, expect kind: FileKind, skip: Set<String> = [], file: StaticString = #filePath, line: UInt = #line) async throws {
        XCTAssertEqual(FileKind.detect(url), kind, "wrong kind for \(url.lastPathComponent)", file: file, line: line)
        var failures: [String] = [], count = 0
        for group in Converter.groups(for: kind, url: url) where !skip.contains(group.title) {
            for format in group.formats {
                count += 1
                do {
                    let out = try Paths.temporary()
                    let made = try await Converter.convert(url, kind: kind, to: format, group: group.title, options: ConvertOptions(), into: out, progress: { _ in })
                    guard let first = made.first else { failures.append("\(format): nothing made"); continue }
                    try await verify(first, format: format, group: group.title)
                    if let keep = Self.keep {
                        let folder = keep.appendingPathComponent(url.lastPathComponent)
                        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
                        try? FileManager.default.copyItem(at: first, to: folder.appendingPathComponent(group.title.prefix(4) + "-" + first.lastPathComponent))
                    }
                } catch { failures.append("\(group.title)/\(format): \(error.localizedDescription)") }
            }
        }
        print("CHECKED \(url.lastPathComponent): \(count) formats, \(failures.count) failed")
        XCTAssert(failures.isEmpty, "\(url.lastPathComponent) → " + failures.joined(separator: " | "), file: file, line: line)
    }

    private func verify(_ url: URL, format: String, group: String) async throws {
        func need(_ ok: Bool, _ why: String) throws { if !ok { throw AppError.message(why) } }
        try need(Archive.fileSize(url) > 0, "empty file")
        if group == "Archives" { try need(!Archive.list(url).isEmpty, "empty archive"); return }
        if group == "Raw bytes as text" { return }
        if Images.targets.contains(format) && !(group == "Animations") {
            if format == "svg" { try need(try await !Images.load(url).isEmpty, "unreadable"); return }
            let image = try await Images.load(url)[0]
            try need(image.width >= 16 && image.height >= 16, "bad size \(image.width)x\(image.height)")
            return
        }
        if Media.videoTargets.contains(format) || (Media.audioTargets.contains(format)) {
            let info = try XCTUnwrap(Media.probe(url))
            try need(Media.audioTargets.contains(format) ? info.has_audio != 0 : info.has_video != 0, "missing stream")
            return
        }
        switch format {
        case "pdf": try need((PDFDocument(url: url)?.pageCount ?? 0) > 0, "no pages")
        case "docx", "odt", "epub", "rtf", "html", "md", "fb2", "pptx":
            try need(try await !Converter.richDoc(url, kind: .document, ConvertOptions()).isEmpty, "reads back empty")
        case "xlsx", "ods", "csv", "tsv": try need(try Tables.read(url)?.first?.rows.isEmpty == false, "reads back empty")
        case "json", "yaml", "plist": _ = try Structured.read(url)
        case "usdz", "obj", "stl", "ply", "usdc", "usda", "srt", "vtt", "ass", "xml", "sql", "tex", "txt": break
        default: break
        }
    }

    // MARK: One per kind, every format

    func testPhoto() async throws { try await convertToEverything(try await makePhoto(), expect: .image) }
    func testSVG() async throws { try await convertToEverything(try fixture("sample.svg"), expect: .image, skip: ["Video", "Documents"]) }
    func testVideo() async throws { try await convertToEverything(try await makeVideo(), expect: .video) }
    func testSound() async throws { try await convertToEverything(try await makeSound(), expect: .audio) }
    func testPDF() async throws { try await convertToEverything(try fixture("sample.pdf"), expect: .pdf, skip: ["Read aloud"]) }
    func testWord() async throws { try await convertToEverything(try fixture("sample.docx"), expect: .document, skip: ["Read aloud"]) }
    func testSpreadsheet() async throws { try await convertToEverything(try fixture("sample.xlsx"), expect: .table) }
    func testJSON() async throws { try await convertToEverything(try fixture("sample.json"), expect: .data) }
    func testSubtitles() async throws { try await convertToEverything(try fixture("sample.srt"), expect: .subtitle) }
    func testModel() async throws { try await convertToEverything(try fixture("cube.obj"), expect: .model) }
    func testArchive() async throws { try await convertToEverything(try fixture("sample.epub").renamed("book.zip"), expect: .archive, skip: ["Pictures inside, as one document"]) }
    func testUnknownBytes() async throws {
        let url = try Paths.temporary().appendingPathComponent("mystery.qqq")
        try Data([1, 0, 255, 254, 3] + Array("readable words here".utf8) + [0, 200, 7]).write(to: url)
        try await convertToEverything(url, expect: .other)
    }

    // MARK: Every input we claim to read

    func testAllDocumentInputs() async throws {
        for name in ["sample.docx", "sample.doc", "sample.rtf", "sample.odt", "sample.html", "sample.md", "sample.epub", "sample.mobi", "sample.ipynb", "sample.pptx",
                     "sample.ppt", "sample.odp", "sample.txt", "sample.swift", "sample.xlsx", "sample.xls", "sample.ods", "sample.csv", "sample.sqlite", "sample.json",
                     "sample.yaml", "sample.xml", "sample.pdf"] {
            do {
                let url = try fixture(name)
                let kind = FileKind.detect(url)
                let text = try await Converter.richDoc(url, kind: kind, ConvertOptions()).text()
                XCTAssert(text.contains("Hello"), "\(name) → text lost its words: \(text.prefix(200))")
                let made = try await Converter.convert(url, kind: kind, to: kind == .pdf ? "docx" : "pdf", group: "Documents", options: ConvertOptions(), into: Paths.temporary(), progress: { _ in })
                if kind != .pdf { XCTAssert(PDFDocument(url: made[0])?.string?.contains("Hello") == true, "\(name) → PDF lost its words") }
                if case .failed(let why) = try await PreviewView.mode(for: url, kind: kind, choice: "auto") { XCTFail("\(name) preview: \(why)") }
            } catch { XCTFail("\(name): \(error.localizedDescription)") }
        }
    }

    func testSpreadsheetInputsKeepCells() async throws {
        for name in ["sample.csv", "sample.xlsx", "sample.xls", "sample.ods"] {
            let url = try fixture(name)
            let sheets = try await Converter.sheets(url, kind: .table)
            let rows = try XCTUnwrap(sheets?.first?.rows)
            XCTAssertEqual(rows.dropFirst().first?.prefix(3).map { $0 }, ["Tea", "12", "hot, black"], name)
        }
    }

    func testFormattingSurvivesDocx() throws {
        let doc = RichDoc.markdown("# Title\n\nSome **bold** and [link](https://example.com)\n\n1. one\n2. two\n\n| a | b |\n|---|---|\n| 1 | 2 |\n")
        for ext in ["docx", "odt", "epub", "html"] {
            let url = try Paths.temporary().appendingPathComponent("x." + ext)
            try doc.write(to: url, ext: ext)
            let back = try XCTUnwrap(RichDoc.read(url, kind: .document))
            XCTAssertEqual(back.tables.first, [["a", "b"], ["1", "2"]], ext)
            XCTAssert(back.blocks.contains { if case .heading(1, let r) = $0 { return r.map(\.text).joined() == "Title" } else { return false } }, ext)
            XCTAssert(back.blocks.contains { if case .paragraph(let r) = $0 { return r.contains { $0.bold && $0.text == "bold" } } else { return false } }, ext)
        }
    }

    func testReadsTextInPictures() async throws {
        let url = try await makePhoto()
        let made = try await Converter.convert(url, kind: .image, to: "txt", group: "Documents", options: ConvertOptions(), into: Paths.temporary(), progress: { _ in })
        XCTAssert(try String(contentsOf: made[0], encoding: .utf8).uppercased().contains("HELLO"))
    }

    func testReadAloud() async throws {
        let made = try await Converter.convert(try fixture("sample.txt"), kind: .text, to: "mp3", group: "Read aloud", options: ConvertOptions(), into: Paths.temporary(), progress: { _ in })
        XCTAssertGreaterThan(try XCTUnwrap(Media.probe(made[0])).duration, 1)
    }

    // MARK: Archives

    private func sampleFolder() throws -> URL {
        let folder = try Paths.temporary().appendingPathComponent("Stuff")
        try FileManager.default.createDirectory(at: folder.appendingPathComponent("inner"), withIntermediateDirectories: true)
        try Data("hello".utf8).write(to: folder.appendingPathComponent("日本 é.txt"))
        try Data((0..<300_000).map { UInt8(truncatingIfNeeded: $0 &* 31 >> 3) }).write(to: folder.appendingPathComponent("inner/data.bin"))
        return folder
    }

    func testArchivesRoundTrip() async throws {
        let folder = try sampleFolder()
        for format in Archive.writable where !Archive.singleFile.contains(format) {
            do {
                let archive = try Paths.temporary().appendingPathComponent("a." + format), out = try Paths.temporary()
                try await Archive.create(archive, from: [folder], format: format)
                try await Archive.extract(archive, to: out)
                XCTAssertEqual(try String(contentsOf: out.appendingPathComponent("Stuff/日本 é.txt"), encoding: .utf8), "hello", format)
                XCTAssertEqual(try Data(contentsOf: out.appendingPathComponent("Stuff/inner/data.bin")), try Data(contentsOf: folder.appendingPathComponent("inner/data.bin")), format)
            } catch { XCTFail("\(format): \(error.localizedDescription)") }
        }
        for format in Archive.singleFile {
            let archive = try Paths.temporary().appendingPathComponent("data.bin." + format), out = try Paths.temporary()
            try await Archive.create(archive, from: [folder.appendingPathComponent("inner/data.bin")], format: format)
            try await Archive.extract(archive, to: out)
            XCTAssertEqual(try Data(contentsOf: out.appendingPathComponent("data.bin")).count, 300_000, format)
        }
    }

    func testPasswords() async throws {
        let folder = try sampleFolder()
        for (format, password) in [("zip", "s3cret"), ("7z", "s3cret é")] {
            let archive = try Paths.temporary().appendingPathComponent("locked." + format)
            try await Archive.create(archive, from: [folder], format: format, password: password)
            do { try await Archive.extract(archive, to: Paths.temporary()); XCTFail("\(format) opened without its password") } catch AppError.needsPassword {}
            do { try await Archive.extract(archive, to: Paths.temporary(), password: "wrong"); XCTFail("\(format) opened with a wrong password") } catch AppError.wrongPassword {}
            let out = try Paths.temporary()
            try await Archive.extract(archive, to: out, password: password)
            XCTAssert(FileManager.default.fileExists(atPath: out.appendingPathComponent("Stuff/inner/data.bin").path), format)
        }
        do { try await Archive.create(Paths.temporary().appendingPathComponent("x.zip"), from: [folder], format: "zip", password: "é"); XCTFail("zip took an accented password") } catch AppError.message {}
        do { try await Archive.extract(try fixture("locked.rar"), to: Paths.temporary()); XCTFail("locked.rar opened") } catch AppError.needsPassword {}
    }

    /// A locked list of files, turned into a table with the right password.
    func testListingALockedArchive() async throws {
        let archive = try Paths.temporary().appendingPathComponent("locked.7z")
        try await Archive.create(archive, from: [try sampleFolder()], format: "7z", password: "s3cret")
        XCTAssertThrowsError(try Archive.list(archive))
        XCTAssertTrue(try Archive.list(archive, password: "s3cret").contains { $0.path.hasSuffix("data.bin") })
        var options = ConvertOptions()
        options.password = "s3cret"
        let table = try await Converter.convert(archive, kind: .archive, to: "csv", group: "List of contents", options: options, into: Paths.temporary(), progress: { _ in })
        XCTAssertTrue(try String(contentsOf: XCTUnwrap(table.first), encoding: .utf8).contains("data.bin"))
    }

    /// Two files with one name in an archive: both come out.
    func testTwoFilesWithOneName() async throws {
        let archive = try Paths.temporary().appendingPathComponent("twice.zip"), out = try Paths.temporary()
        try Archive.zip(archive, entries: [("a.txt", Data("one".utf8), true), ("a.txt", Data("two".utf8), true)])
        try await Archive.extract(archive, to: out)
        let files = try FileManager.default.contentsOfDirectory(at: out, includingPropertiesForKeys: nil)
        XCTAssertEqual(Set(try files.map { try String(contentsOf: $0, encoding: .utf8) }), ["one", "two"])
    }

    func testForeignArchives() async throws {
        for name in ["rar4.rar", "rar5.rar", "sample.cab", "sample.lzh", "disk.dmg", "installer.pkg"] {
            // The last two are made by the build machine.
            guard let url = try? fixture(name) else { if name.hasPrefix("sample") || name.hasSuffix("rar") { XCTFail("missing \(name)") }; continue }
            do {
                XCTAssertEqual(FileKind.detect(url), .archive, name)
                XCTAssertFalse(try Archive.list(url).isEmpty, name)
                let out = try Paths.temporary()
                try await Archive.extract(url, to: out)
                XCTAssertFalse(try FileManager.default.contentsOfDirectory(atPath: out.path).isEmpty, name)
            } catch { XCTFail("\(name): \(error.localizedDescription)") }
        }
    }

    func testDamagedZipKeepsTheGoodFiles() async throws {
        let folder = try Paths.temporary().appendingPathComponent("Clips")
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        var random = SystemRandomNumberGenerator()
        for i in 1...4 { try Data((0..<200_000).map { _ in UInt8.random(in: 0...255, using: &random) }).write(to: folder.appendingPathComponent("\(i).mp4")) }
        let archive = try Paths.temporary().appendingPathComponent("a.zip"), out = try Paths.temporary()
        try await Archive.create(archive, from: [folder], format: "zip")
        let healthy = try await Archive.extract(archive, to: Paths.temporary())
        XCTAssertNil(healthy, "a healthy zip must not be called damaged")
        var bytes = try Data(contentsOf: archive)
        for i in 300_000..<300_500 { bytes[i] ^= 0x55 }
        try bytes.write(to: archive)
        let damage = try await Archive.extract(archive, to: out)
        XCTAssertEqual(damage?.good, 3)
        XCTAssertEqual(damage?.files.count, 1)
        XCTAssertEqual(try FileManager.default.contentsOfDirectory(atPath: out.appendingPathComponent("Clips").path).filter { !$0.contains("damaged") }.count, 3)
    }

    func testExtractsOneFile() async throws {
        let archive = try Paths.temporary().appendingPathComponent("a.zip"), out = try Paths.temporary()
        try await Archive.create(archive, from: [try sampleFolder()], format: "zip")
        try await Archive.extract(archive, to: out, only: ["Stuff/日本 é.txt"])
        XCTAssertEqual(try FileManager.default.subpathsOfDirectory(atPath: out.path).sorted(), ["Stuff", "Stuff/日本 é.txt"])
    }

    func testHostilePathsStayInside() {
        XCTAssertEqual(Archive.safeComponents("../../etc/passwd"), ["etc", "passwd"])
        XCTAssertEqual(Archive.safeComponents("/abs/./x"), ["abs", "x"])
        XCTAssertEqual(Archive.safeComponents("..\\..\\win.ini"), ["win.ini"])
    }

    // MARK: Behaviour

    func testCancellingStopsAndRecovers() async throws {
        let long = try Paths.temporary().appendingPathComponent("long.mp4")
        let task = Task { try await Media.ffmpeg(["-filter_complex", "testsrc=s=1280x720:d=3600", "-c:v", "mpeg4", long.path]) }
        try await Task.sleep(nanoseconds: 700_000_000)
        task.cancel()
        do { try await task.value; XCTFail("not cancelled") } catch is CancellationError {}
        _ = try await makeSound()
    }

    /// Guards against a miscompiled scaler or colour converter: files that open fine but look wrong.
    func testColoursSurvive() async throws {
        let colours: [UIColor] = [.init(red: 0.8, green: 0.1, blue: 0.1, alpha: 1), .init(red: 0.1, green: 0.7, blue: 0.2, alpha: 1), .init(red: 0.1, green: 0.2, blue: 0.8, alpha: 1), .init(white: 0.9, alpha: 1)]
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let picture = UIGraphicsImageRenderer(size: CGSize(width: 402, height: 302), format: format).image { c in
            for (i, colour) in colours.enumerated() { colour.setFill(); c.fill(CGRect(x: i % 2 * 201, y: i / 2 * 151, width: 201, height: 151)) }
        }
        let png = try Paths.temporary().appendingPathComponent("quarters.png")
        try XCTUnwrap(picture.pngData()).write(to: png)

        func quarters(_ url: URL) async throws -> [[Int]] {
            let image = try await Images.load(url)[0]
            let small = try XCTUnwrap(Images.draw(4, 4, true) { $0.interpolationQuality = .none; $0.draw(image, in: CGRect(x: 0, y: 0, width: 4, height: 4)) })
            let bytes = try XCTUnwrap(small.dataProvider?.data as Data?)
            return [(0, 0), (3, 0), (0, 3), (3, 3)].map { x, y in (0..<3).map { Int(bytes[y * small.bytesPerRow + x * 4 + $0]) } }
        }
        let expected = try await quarters(png)
        func compare(_ url: URL, _ name: String) async throws {
            for (got, want) in zip(try await quarters(url), expected) {
                for (g, w) in zip(got, want) where abs(g - w) > 45 { XCTFail("\(name): colours changed, \(got) instead of \(want)"); return }
            }
        }
        for ext in Images.targets where !["pbm", "pgm", "xbm", "wbmp", "fits", "exr", "hdr", "pfm", "phm", "ico", "icns"].contains(ext) {
            let made = try await Converter.convert(png, kind: .image, to: ext, group: "Pictures", options: ConvertOptions(), into: Paths.temporary(), progress: { _ in })
            try await compare(made[0], ext)
        }
        for ext in ["mp4", "mov", "webm", "avi", "wmv", "mpg", "3gp", "gif"] {
            let folder = try Paths.temporary(), video = folder.appendingPathComponent("v." + ext), frame = folder.appendingPathComponent("f.png")
            try await Media.imageToVideo(png, animated: false, to: video, ext: ext, quality: .best, progress: { _ in })
            try await Media.poster(video, to: frame)
            try await compare(frame, ext)
        }
    }

    func testCombinesIntoOnePDF() async throws {
        let out = try Paths.temporary().appendingPathComponent("all.pdf")
        try await Converter.combine([try await makePhoto(), try fixture("sample.pdf"), try fixture("sample.md")], to: out) { _ in }
        XCTAssertGreaterThanOrEqual(PDFDocument(url: out)?.pageCount ?? 0, 3)
    }

    func testWrongExtensionIsSeenThrough() async throws {
        let photo = try await makePhoto().renamed("notes.txt"), movie = try await makeVideo().renamed("movie")
        XCTAssertEqual(FileKind.detect(photo), .image)
        XCTAssertEqual(FileKind.detect(try fixture("sample.pdf").renamed("noext")), .pdf)
        XCTAssertEqual(FileKind.detect(try fixture("rar4.rar").renamed("thing.dat")), .archive)
        XCTAssertEqual(FileKind.detect(movie), .video)
    }

    func testJobsCleanUpAfterThemselves() async throws {
        let left = try await Paths.cleaningUp { () -> URL in
            let folder = try Paths.temporary()
            try Data([1]).write(to: folder.appendingPathComponent("x"))
            return folder
        }
        XCTAssertFalse(FileManager.default.fileExists(atPath: left.path))
    }

    func testAnimatedGIFKeepsMoving() async throws {
        let gif = try Paths.temporary().appendingPathComponent("a.gif")
        try await Media.convert(try await makeVideo(), to: gif, ext: "gif", quality: .small, progress: { _ in })
        XCTAssert(Converter.groups(for: .image, url: gif).contains { $0.title == "Animations" })
        let made = try await Converter.convert(gif, kind: .image, to: "gif", group: "Animations", options: ConvertOptions(), into: Paths.temporary(), progress: { _ in })
        XCTAssert(Images.isAnimated(made[0]))
    }

    func testLongPDFToSlides() async throws {
        let page = try fixture("sample.pdf"), long = try Paths.temporary().appendingPathComponent("long.pdf")
        try await Converter.combine(Array(repeating: page, count: 60), to: long) { _ in }
        let made = try await Converter.convert(long, kind: .pdf, to: "pptx", group: "Documents", options: ConvertOptions(), into: Paths.temporary(), progress: { _ in })
        XCTAssertGreaterThanOrEqual(try Archive.list(made[0]).filter { $0.path.hasPrefix("ppt/media/") }.count, 60)
    }

    // MARK: Downloading. The build machine serves Tests/Site on this address.

    private let site = "http://127.0.0.1:8765/"

    func testDownloaderRunsOnThisDevice() async throws {
        let got = try await Downloader.selfTest()
        print("CHECKED downloader: \(got)")
        XCTAssertEqual(got["javascript"] as? String, "[2,4] 21", "Apple's JavaScript engine")
        XCTAssertEqual((got["decrypted"] as? String)?.prefix(14), "secret message", "Apple's AES")
        XCTAssertEqual(got["solver"] as? Bool, true)
        XCTAssertGreaterThan(got["sites"] as? Int ?? 0, 1500)
    }

    func testDownloadsAFile() async throws {
        let found = try await Downloader.look(site + "files/notes.txt")
        XCTAssertEqual(found.mode, "one")
        let done = try await Downloader.fetch(found, [found.choices[0].id], into: Paths.temporary())
        XCTAssertEqual(done.files.first?.lastPathComponent, "notes.txt")
        XCTAssertEqual(try String(contentsOf: try XCTUnwrap(done.files.first), encoding: .utf8), "Hello from the web\n")
    }

    func testDownloadsAnEncryptedStream() async throws {
        let found = try await Downloader.look(site + "hls/master.m3u8")
        XCTAssertEqual(found.choices.map(\.label), ["180p", "Sound only"])
        let video = try await Downloader.fetch(found, [found.choices[0].id], into: Paths.temporary())
        let info = try XCTUnwrap(Media.probe(try XCTUnwrap(video.files.first)))
        XCTAssert(info.has_video != 0 && info.has_audio != 0, "picture and sound should be joined")
        XCTAssertEqual(info.duration, 3, accuracy: 0.5)
        let sound = try await Downloader.fetch(found, ["sound"], into: Paths.temporary())
        XCTAssertEqual(sound.files.first?.pathExtension, "m4a")
    }

    func testDownloadsAnAlbum() async throws {
        let found = try await Downloader.look(site + "album.html")
        XCTAssertEqual(found.title, "Holiday album")
        XCTAssertEqual(Set(found.choices.map(\.label)), ["Sunset", "Forest", "Notes"])
        let done = try await Downloader.fetch(found, found.choices.map(\.id), into: Paths.temporary())
        XCTAssertEqual(Set(done.files.map(\.lastPathComponent)), ["sunset.jpg", "forest.jpg", "notes.txt"])
    }

    func testProfilesAndProblems() async throws {
        let profile = try await Downloader.look("instagram.com/nasa")
        XCTAssertEqual(profile.mode, "profile")
        XCTAssert(Set(profile.choices.map(\.label)).isSuperset(of: ["Profile picture", "Posts", "Reels", "Stories", "Highlights"]))
        do { _ = try await Downloader.look(site + "missing"); XCTFail("found something at a dead link") } catch let problem as Downloader.Problem { XCTAssertFalse(problem.message.isEmpty) }
    }

    func testStoppingADownload() async throws {
        let task = Task { try await Downloader.look("http://10.255.255.1/never") }  // nobody answers there
        try await Task.sleep(nanoseconds: 1_000_000_000)
        task.cancel()
        do { _ = try await task.value; XCTFail("not stopped") } catch {}
        // And the next one works.
        let found = try await Downloader.look(site + "files/notes.txt")
        XCTAssertEqual(found.mode, "one")
    }

    @MainActor func testSignInsReachTheDownloader() async throws {
        let store = WKWebsiteDataStore.default().httpCookieStore
        let cookie = try XCTUnwrap(HTTPCookie(properties: [.domain: ".example.com", .path: "/", .name: "sessionid", .value: "abc123", .secure: "TRUE", .expires: Date(timeIntervalSinceNow: 9999)]))
        await store.setCookie(cookie)
        // In the simulator WebKit can need longer than the app is willing to wait for it.
        var known = await Browser.cookies(fresh: true)
        for _ in 0..<5 where known?.contains(where: { $0.name == "sessionid" }) != true { known = await Browser.cookies(fresh: true) }
        let file = try Browser.export(XCTUnwrap(known), to: Paths.temporary())
        let text = try String(contentsOf: try XCTUnwrap(file), encoding: .utf8)
        XCTAssert(text.hasPrefix("# Netscape HTTP Cookie File\n"))
        let line = try XCTUnwrap(text.split(separator: "\n").first { $0.contains("sessionid") }).components(separatedBy: "\t")
        XCTAssertEqual([line[0], line[1], line[2], line[3], line[5], line[6]], [".example.com", "TRUE", "/", "TRUE", "sessionid", "abc123"])
        // Python has to accept the file too.
        let found = try await Downloader.look(site + "files/notes.txt")
        XCTAssertEqual(found.mode, "one")
        await store.deleteCookie(cookie)
    }

    @MainActor func testBrowserSaysWhenAPageDoesNotOpen() async throws {
        let model = BrowserModel()
        func wait(_ what: String, until done: () -> Bool) async throws {
            for _ in 0..<300 where !done() { try await Task.sleep(nanoseconds: 100_000_000) }
            XCTAssert(done(), "\(what): at \(model.web.url?.absoluteString ?? "nowhere"), loading \(model.isLoading), problem \(model.problem ?? "none")")
        }
        model.go(site + "album.html")
        try await wait("a good page") { model.web.title == "Holiday album" && !model.isLoading }
        XCTAssertNil(model.problem)
        model.go("http://127.0.0.1:8766/closed")  // nobody is listening
        try await wait("a dead address") { model.problem != nil }
        let failed = await model.page()
        XCTAssertEqual(failed.url, "http://127.0.0.1:8766/closed", "Download must not take the page before it")
        model.go("http://127.0.0.1:1/nothing")  // WebKit refuses this port, silently
        try await wait("a refused address") { model.problem != nil && !model.isLoading }
        model.go(site + "album.html")
        try await wait("a good page again") { model.web.title == "Holiday album" && !model.isLoading }
        XCTAssertNil(model.problem, "the old problem should be gone")
        let page = await model.page()
        XCTAssertEqual(page.url, site + "album.html")
    }

    /// Real websites, from the build machine. Some always refuse data centres, so this only asks that most work.
    func testRealWebsites() async throws {
        let links = ["https://www.w3.org/WAI/ER/tests/xhtml/testfiles/resources/pdf/dummy.pdf", "https://www.dailymotion.com/video/x5kesuj", "https://x.com/NASA",
                     "https://www.tiktok.com/@nasa", "https://soundcloud.com/ethmusic/lostin-powers-she-so-heavy", "https://www.youtube.com/@NASA"]
        var worked = 0
        for link in links {
            do {
                let found = try await Downloader.look(link)
                let choice = try XCTUnwrap(found.mode == "profile" ? found.choices.first { $0.id == "avatar" } : found.choices.last { $0.id != "sound" } ?? found.choices.first)
                let done = try await Downloader.fetch(found, [choice.id], into: Paths.temporary())
                let file = try XCTUnwrap(done.files.first)
                print("CHECKED downloads \(link): \(file.lastPathComponent), \(Archive.fileSize(file)) bytes, \(FileKind.detect(file))")
                worked += 1
            } catch { print("CHECKED downloads \(link): no, \(error.localizedDescription.prefix(200))") }
        }
        XCTAssertGreaterThanOrEqual(worked, 3)
    }

    /// Only what iOS left in this app's own Inbox may be thrown away after it was copied.
    func testOnlyOurInboxIsCleaned() throws {
        XCTAssertTrue(Paths.isInOurInbox(Paths.documents.appendingPathComponent("Inbox/a.pdf")))
        for path in ["/private/var/mobile/Library/Mobile Documents/iCloud~other~app/Documents/Inbox/a.pdf", "/private/var/mobile/Containers/Shared/Other/Documents/Inbox/a.pdf", Paths.documents.appendingPathComponent("a.pdf").path, Paths.documents.appendingPathComponent("My/Inbox/a.pdf").path] {
            XCTAssertFalse(Paths.isInOurInbox(URL(fileURLWithPath: path)), path)
        }
    }

    /// The folder where a job started was deleted meanwhile: the result still gets a place.
    func testResultsSurviveADeletedFolder() throws {
        let made = try Paths.temporary().appendingPathComponent("result-\(UUID().uuidString.prefix(6)).txt")
        try Data("done".utf8).write(to: made)
        let kept = try Library.keep([made], name: "result", in: Paths.documents.appendingPathComponent("gone-\(UUID().uuidString)"))
        defer { kept.forEach { try? FileManager.default.removeItem(at: $0) } }
        XCTAssertEqual(try String(contentsOf: XCTUnwrap(kept.first), encoding: .utf8), "done")
        XCTAssertTrue(Paths.isOurs(kept[0]))
    }

    func testUniqueNames() throws {
        let folder = try Paths.temporary()
        try Data().write(to: folder.appendingPathComponent("a.tar.gz"))
        XCTAssertEqual(Paths.unique("a.tar.gz", in: folder).lastPathComponent, "a 2.tar.gz")
    }
}

private extension URL {
    func renamed(_ name: String) throws -> URL {
        let target = deletingLastPathComponent().appendingPathComponent(name)
        try FileManager.default.moveItem(at: self, to: target)
        return target
    }
}

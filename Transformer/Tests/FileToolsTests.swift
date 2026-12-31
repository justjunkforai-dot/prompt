import AVFoundation
import PDFKit
import XCTest
@testable import Transformer

/// The trash, the private folder and the small tools for single files.
@MainActor
final class FileToolsTests: XCTestCase {
    private let fm = FileManager.default

    private func write(_ text: String, to url: URL) throws -> URL {
        try fm.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try Data(text.utf8).write(to: url)
        return url
    }

    // MARK: Recently deleted

    func testTrash() throws {
        let home = try Paths.temporary(), trash = Trash(documents: home)
        XCTAssertTrue(trash.items().isEmpty)
        let file = try write("one", to: home.appendingPathComponent("A/B/x.txt"))
        let item = try trash.put(file)
        XCTAssertEqual(item.folder, "A/B")
        XCTAssertEqual(item.path, "A/B/x.txt")
        XCTAssertFalse(fm.fileExists(atPath: file.path))
        XCTAssertFalse(FileItem.list(home).contains { $0.url.lastPathComponent == ".trash" }, "nobody sees where it is")
        // The folder is made again.
        try fm.removeItem(at: home.appendingPathComponent("A"))
        XCTAssertEqual(try trash.restore(item).lastPathComponent, "x.txt")
        XCTAssertEqual(try String(contentsOf: file, encoding: .utf8), "one")
        XCTAssertTrue(trash.items().isEmpty)
        // Two of the same name, and a third in the old place.
        try trash.put(file)
        _ = try write("two", to: file)
        try trash.put(file)
        _ = try write("three", to: file)
        for item in trash.items() { try trash.restore(item) }
        XCTAssertEqual(Set(try fm.contentsOfDirectory(atPath: file.deletingLastPathComponent().path)), ["x.txt", "x 2.txt", "x 3.txt"])
    }

    func testTrashForgetsAfterThirtyDays() throws {
        let home = try Paths.temporary(), trash = Trash(documents: home), now = Date()
        try trash.put(try write("old", to: home.appendingPathComponent("old.txt")), now: now.addingTimeInterval(-86400 * 30.5))
        let new = try trash.put(try write("new", to: home.appendingPathComponent("new.txt")), now: now.addingTimeInterval(-86400 * 29.5))
        XCTAssertEqual(Trash.left(new, now: now), 1)
        trash.clean(now: now)
        XCTAssertEqual(trash.items().map(\.name), ["new.txt"])
        XCTAssertEqual(try fm.contentsOfDirectory(atPath: trash.home.path).count, 2, "one folder and the list")
        // Without its list it's all still there.
        try fm.removeItem(at: trash.home.appendingPathComponent("index.json"))
        trash.clean(now: now)
        XCTAssertEqual(trash.items().map(\.name), ["new.txt"])
        trash.remove(trash.items())
        XCTAssertTrue(trash.items().isEmpty)
    }

    /// A song that's deleted is gone from the music, and it's back with the file.
    func testDeletedSongsComeBack() throws {
        let library = Library(), store = MusicStore.shared
        let tune = Tune(kind: "song", source: "youtube", key: "trash-\(UUID().uuidString)", title: "Paper Boats"), folder = Paths.documents.appendingPathComponent("Trash test")
        let file = try write("sound", to: folder.appendingPathComponent("Paper Boats.m4a"))
        store.downloaded(tune, to: file, format: "m4a", kind: .m4a)
        library.togglePin(folder)
        XCTAssertTrue(library.isPinned(folder))
        library.delete([folder])
        XCTAssertNil(store.file(of: tune))
        XCTAssertTrue(store.removed.contains(tune.id))
        XCTAssertFalse(library.isPinned(folder))
        let item = try XCTUnwrap(Trash.shared.items().first { $0.name == "Trash test" })
        _ = try write("in the way", to: folder)
        library.restore([item])
        XCTAssertNil(library.failure)
        XCTAssertEqual(store.file(of: tune)?.path, "Trash test 2/Paper Boats.m4a")
        XCTAssertFalse(store.removed.contains(tune.id))
        for name in ["Trash test", "Trash test 2"] {
            let url = Paths.documents.appendingPathComponent(name)
            store.deleted(url)
            store.wantAgain([tune])
            try fm.removeItem(at: url)
        }
    }

    // MARK: Private

    func testPrivateFolder() throws {
        let library = Library(), store = MusicStore.shared
        let file = try write("secret", to: Paths.documents.appendingPathComponent("Secret test.wav")), tune = Tune.file(file)
        store.like([tune])
        library.togglePin(file)
        library.move([file], to: Vault.home)
        XCTAssertNil(library.failure)
        let hidden = Vault.home.appendingPathComponent("Secret test.wav")
        XCTAssertTrue(fm.fileExists(atPath: hidden.path))
        XCTAssertTrue(Vault.holds(hidden))
        XCTAssertFalse(Vault.holds(file))
        XCTAssertNil(Paths.inside(Vault.home, Paths.documents), "the Files app would see it")
        XCTAssertFalse(store.all.liked.contains { $0.id == tune.id })
        XCTAssertFalse(library.isPinned(file))
        // Leaving the app closes whatever shows it.
        library.path = [Vault.home, hidden]
        library.informing = .init(urls: [hidden])
        library.tool = .cut(hidden)
        library.leavePrivate()
        XCTAssertTrue(library.path.isEmpty)
        XCTAssertNil(library.informing)
        XCTAssertNil(library.tool)
        library.move([hidden], to: Paths.documents)
        XCTAssertTrue(fm.fileExists(atPath: file.path))
        try fm.removeItem(at: file)
    }

    // MARK: Pins and facts

    func testPinsFollowTheirFiles() throws {
        let library = Library(), folder = Paths.documents.appendingPathComponent("Pin test")
        let file = try write("a", to: folder.appendingPathComponent("a.txt"))
        library.togglePin(file)
        library.rename(folder, to: "Pin test, renamed")
        let new = Paths.documents.appendingPathComponent("Pin test, renamed")
        XCTAssertTrue(library.isPinned(new.appendingPathComponent("a.txt")))
        XCTAssertFalse(library.isPinned(file))
        library.togglePin(new.appendingPathComponent("a.txt"))
        XCTAssertFalse(library.pins.contains { $0.hasPrefix("Pin test") })
        try fm.removeItem(at: new)
    }

    func testFacts() throws {
        let file = try write("abc", to: try Paths.temporary().appendingPathComponent("abc.txt"))
        XCTAssertEqual(try FileFacts.sha256(file), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        let facts = Dictionary(uniqueKeysWithValues: FileFacts.read(file).map { ($0.name, $0.value) })
        XCTAssertEqual(facts["Name"], "abc.txt")
        XCTAssertTrue(facts["Kind"]?.hasSuffix("(TXT)") == true, facts["Kind"] ?? "")
        XCTAssertNotNil(facts["Changed"])
        XCTAssertEqual(FileFacts.dimensions(4032, 3024), "4032 × 3024 (12 megapixels)")
    }

    // MARK: Cutting

    func testCutTimes() {
        var cut = Cut(length: 12.34)
        XCTAssertTrue(cut.isWhole)
        XCTAssertTrue(cut.arguments.isEmpty)
        cut.start(at: 1.26)
        XCTAssertEqual(cut.start, 1.3, accuracy: 0.0001)
        cut.end(at: 12.31)
        XCTAssertEqual(cut.end, 12.34, "the very end stays the very end")
        XCTAssertEqual(cut.arguments, ["-ss", "1.30"])
        cut.end(at: 4)
        XCTAssertEqual(cut.arguments, ["-ss", "1.30", "-to", "4.00"])
        // Neither end can pass the other one, or leave the recording.
        cut.end(at: 0)
        XCTAssertEqual(cut.end, 1.8, accuracy: 0.0001)
        cut.start(at: 100)
        XCTAssertEqual(cut.start, 1.3, accuracy: 0.0001)
        cut.start(at: -5)
        XCTAssertEqual(cut.start, 0)
        cut.end(at: 100)
        XCTAssertTrue(cut.isWhole)
        XCTAssertEqual(cut.atMost(3).duration, 3, accuracy: 0.0001)
        XCTAssertEqual(cut.atMost(30), cut)
        XCTAssertEqual(Cut.text(62.5), "1:02.5")
        XCTAssertEqual(Cut.text(3725.04), "1:02:05.0")
        XCTAssertGreaterThan(Cut.pace(away: 0), Cut.pace(away: -90))
    }

    func testCuttingFiles() async throws {
        let folder = try Paths.temporary(), video = folder.appendingPathComponent("clip.mp4")
        try await Media.ffmpeg(["-filter_complex", "testsrc=s=321x241:d=6,scale=320:240[v];sine=d=6[a]", "-map", "[v]", "-map", "[a]", "-c:v", "mpeg4", "-g", "12", "-pix_fmt", "yuv420p", "-c:a", "aac", video.path])
        var part = Cut(length: 6)
        part.start(at: 1.7)
        part.end(at: 4.2)
        for ext in ["mp4", "mkv", "mp3", "m4a", "wav", "flac"] {
            let source = ext == "mp4" ? video : folder.appendingPathComponent("source." + ext)
            if ext != "mp4" { try await Media.convert(video, to: source, ext: ext, quality: .balanced, progress: { _ in }) }
            for isExact in [false, true] {
                let made = try await Media.cut(source, part, exact: isExact, into: try Paths.temporary(), progress: { _ in })
                let info = try XCTUnwrap(Media.probe(made), "\(ext) can't be read")
                XCTAssertEqual(made.lastPathComponent, Paths.stem(source.lastPathComponent) + " cut." + ext)
                XCTAssertEqual(info.duration, 2.5, accuracy: isExact ? 0.15 : 1, "\(ext), exact: \(isExact)")
                XCTAssertEqual(info.has_video != 0, ["mp4", "mkv"].contains(ext))
                XCTAssertNotEqual(info.has_audio, 0)
                print("CHECKED cut \(ext) exact \(isExact): \(info.duration) s")
            }
        }
        // Only without its sound.
        let silent = try await Media.cut(video, Cut(length: 6), exact: false, sound: false, into: try Paths.temporary(), progress: { _ in })
        let info = try XCTUnwrap(Media.probe(silent))
        XCTAssertEqual(silent.lastPathComponent, "clip without sound.mp4")
        XCTAssertEqual(info.has_audio, 0)
        XCTAssertNotEqual(info.has_video, 0)
        XCTAssertEqual(info.duration, 6, accuracy: 0.2)

        let ringtone = folder.appendingPathComponent("tone.m4r")
        try await Media.convert(video, to: ringtone, ext: "m4r", quality: .best, part: part, progress: { _ in })
        XCTAssertEqual(try XCTUnwrap(Media.probe(ringtone)).duration, 2.5, accuracy: 0.15)

        for time in [0, 2.5, 6] {
            let still = folder.appendingPathComponent("still \(time).jpg")
            try await Media.still(video, at: time, to: still)
            let picture = try await Images.load(still)[0]
            XCTAssertEqual(picture.width, 320, "at \(time)")
        }
    }

    // MARK: Pictures

    func testCropMaths() throws {
        let photo = CGSize(width: 4000, height: 3000)
        var edit = PictureEdit()
        XCTAssertFalse(edit.changesPicture)
        XCTAssertEqual(edit.result(photo), photo)
        // Frames lie down on wide pictures and stand on tall ones.
        edit.fit(PictureEdit.ratio(.wide, in: photo))
        XCTAssertEqual(edit.result(photo), CGSize(width: 4000, height: 2250))
        XCTAssertEqual(edit.crop.midY, 0.5, accuracy: 0.0001)
        edit.fit(PictureEdit.ratio(.wide, in: CGSize(width: 3000, height: 4000)))
        XCTAssertEqual(edit.result(CGSize(width: 3000, height: 4000)), CGSize(width: 2250, height: 4000))
        edit.fit(PictureEdit.ratio(.square, in: photo))
        XCTAssertEqual(edit.result(photo), CGSize(width: 3000, height: 3000))
        // A corner keeps the shape, and stays in the picture.
        let ratio = try XCTUnwrap(PictureEdit.ratio(.square, in: photo))
        edit.drag(.bottomRight, to: CGPoint(x: 0.5, y: 0.2), ratio: ratio)
        XCTAssertEqual(edit.crop.width / edit.crop.height, ratio, accuracy: 0.0001)
        XCTAssertEqual(edit.crop.minX, 0.125, accuracy: 0.0001)
        edit.drag(.topLeft, to: CGPoint(x: -3, y: -3), ratio: ratio)
        XCTAssertGreaterThanOrEqual(edit.crop.minX, -0.0001)
        XCTAssertGreaterThanOrEqual(edit.crop.minY, -0.0001)
        XCTAssertEqual(edit.crop.width / edit.crop.height, ratio, accuracy: 0.0001)
        edit.drag(.topLeft, to: CGPoint(x: 5, y: 5), ratio: nil)
        XCTAssertEqual(edit.crop.width, PictureEdit.least, accuracy: 0.0001, "never smaller than a finger can hold")
        edit.slide(CGRect(x: 0.2, y: 0.2, width: 0.5, height: 0.5), by: CGSize(width: 9, height: -9))
        XCTAssertEqual(edit.crop, CGRect(x: 0.5, y: 0, width: 0.5, height: 0.5))
        // Turned, the frame shows the same part of the picture.
        edit.turn()
        XCTAssertEqual(edit.crop, CGRect(x: 0.5, y: 0.5, width: 0.5, height: 0.5))
        XCTAssertEqual(edit.result(photo), CGSize(width: 1500, height: 2000))
        for _ in 0..<3 { edit.turn() }
        XCTAssertEqual(edit.quarter, 0)
        XCTAssertEqual(edit.crop, CGRect(x: 0.5, y: 0, width: 0.5, height: 0.5))
        edit.mirror()
        XCTAssertEqual(edit.crop.minX, 0)
        edit.mirror()
        XCTAssertEqual(edit.crop.minX, 0.5)
        edit.width = 500
        XCTAssertEqual(edit.result(photo), CGSize(width: 500, height: 375))
        edit.width = 1_000_000
        XCTAssertLessThan(edit.result(photo).width, 12_000)
        // Tilted by 45 degrees, a square needs its diagonal.
        edit.tilt = 45
        XCTAssertEqual(edit.growth(CGSize(width: 100, height: 100)), CGFloat(2).squareRoot(), accuracy: 0.0001)
    }

    /// Red, green, blue and white in the corners, so that it's clear which way is up.
    private func corners() throws -> CGImage {
        let image = Images.draw(400, 200, true) { c in
            for (n, colour) in [UIColor.red, .green, .blue, .white].enumerated() {
                c.setFillColor(colour.cgColor)
                // Counted from the bottom.
                c.fill(CGRect(x: n % 2 * 200, y: n < 2 ? 100 : 0, width: 200, height: 100))
            }
        }
        return try XCTUnwrap(image)
    }
    /// The colours in the corners, line by line: "RGBW".
    private func look(_ image: CGImage) throws -> String {
        let data = try XCTUnwrap(Images.draw(image.width, image.height, true) { $0.draw(image, in: CGRect(x: 0, y: 0, width: image.width, height: image.height)) }), bytes = try XCTUnwrap(data.dataProvider?.data as Data?)
        return [(0.1, 0.1), (0.9, 0.1), (0.1, 0.9), (0.9, 0.9)].map { (x, y) -> String in
            let place = Int(Double(data.height) * y) * data.bytesPerRow + Int(Double(data.width) * x) * 4, start = bytes.startIndex + place
            let (r, g, b) = (bytes[start] > 128, bytes[start + 1] > 128, bytes[start + 2] > 128)
            return r && g && b ? "W" : r ? "R" : g ? "G" : b ? "B" : "?"
        }.joined()
    }

    func testEditedPictures() async throws {
        let image = try corners()
        XCTAssertEqual(try look(image), "RGBW")
        var edit = PictureEdit()
        edit.turn()
        var made = try XCTUnwrap(edit.draw(image))
        XCTAssertEqual([made.width, made.height], [200, 400])
        XCTAssertEqual(try look(made), "BRWG", "a quarter turn clockwise")
        edit.mirror()
        made = try XCTUnwrap(edit.draw(image))
        XCTAssertEqual(try look(made), "RBGW", "left and right change places as they are on the screen")
        edit = PictureEdit()
        edit.crop = CGRect(x: 0.5, y: 0, width: 0.5, height: 0.5)
        made = try XCTUnwrap(edit.draw(image))
        XCTAssertEqual([made.width, made.height], [200, 100])
        XCTAssertEqual(try look(made), "GGGG")
        edit = PictureEdit()
        edit.tilt = 10
        edit.width = 100
        made = try XCTUnwrap(edit.draw(image))
        XCTAssertEqual([made.width, made.height], [100, 50])
        XCTAssertEqual(try look(made), "RGBW")
    }

    func testPlaceAndCameraAreRemoved() async throws {
        let folder = try Paths.temporary(), photo = folder.appendingPathComponent("photo.jpg")
        let details: [CFString: Any] = [kCGImagePropertyGPSDictionary: [kCGImagePropertyGPSLatitude: 52.5, kCGImagePropertyGPSLatitudeRef: "N", kCGImagePropertyGPSLongitude: 13.4, kCGImagePropertyGPSLongitudeRef: "E"] as [CFString: Any],
                                        kCGImagePropertyTIFFDictionary: [kCGImagePropertyTIFFModel: "Test camera"] as [CFString: Any]]
        try await Images.write(try corners(), to: photo, ext: "jpg", quality: .best, details: details)
        XCTAssertTrue(PictureEdit.tells(photo).place)
        XCTAssertEqual(PictureEdit.tells(photo).camera, "Test camera")
        // Other changes keep them.
        var edit = PictureEdit()
        edit.turn()
        let turned = try await edit.save(photo, into: try Paths.temporary())
        XCTAssertTrue(PictureEdit.tells(turned).place)
        XCTAssertEqual(PictureEdit.tells(turned).camera, "Test camera")
        let read = try await Images.load(turned)[0]
        XCTAssertEqual([read.width, read.height], [200, 400])
        for changes in [false, true] {
            var clean = PictureEdit()
            clean.isClean = true
            if changes { clean.width = 100 }
            let made = try await clean.save(photo, into: try Paths.temporary())
            XCTAssertFalse(PictureEdit.tells(made).place)
            XCTAssertNil(PictureEdit.tells(made).camera)
            let read = try await Images.load(made)[0]
            XCTAssertEqual(read.width, changes ? 100 : 400)
            print("CHECKED clean picture, changed: \(changes), \(Archive.fileSize(photo)) -> \(Archive.fileSize(made)) bytes")
        }
    }

    func testSavingOverAFile() throws {
        for isPrivate in [false, true] {
            if isPrivate { Vault.prepare() }
            let folder = isPrivate ? Vault.home : Paths.documents, file = try write("old", to: folder.appendingPathComponent("Replace test.txt"))
            let before = Trash.shared.items().count
            let made = try Library.replace(file, with: try write("new", to: try Paths.temporary().appendingPathComponent("Replace test.txt")))
            XCTAssertEqual(made.lastPathComponent, "Replace test.txt")
            XCTAssertEqual(try String(contentsOf: file, encoding: .utf8), "new")
            XCTAssertEqual(Trash.shared.items().count, before + (isPrivate ? 0 : 1))
            try fm.removeItem(at: file)
        }
        Trash.shared.remove(Trash.shared.items().filter { $0.name == "Replace test.txt" })
    }

    // MARK: Pages

    func testPageStack() {
        var stack = PageStack()
        stack.add(3, from: 0)
        stack.add(1, from: 1)
        let ids = stack.pages.map(\.id)
        func order() -> [String] { stack.pages.map { "\($0.source)\($0.number)" } }
        stack.move(ids[0], to: ids[2])
        XCTAssertEqual(order(), ["01", "02", "00", "10"])
        stack.move(ids[3], to: ids[1])
        XCTAssertEqual(order(), ["10", "01", "02", "00"])
        stack.move(ids[3], by: 1)
        XCTAssertEqual(order(), ["01", "10", "02", "00"])
        stack.move(ids[1], by: -1)
        XCTAssertEqual(order(), ["01", "10", "02", "00"], "there's nothing before the first one")
        stack.turn([ids[3]])
        stack.turn([ids[3], ids[0]])
        XCTAssertEqual(stack.pages.map(\.turns), [0, 2, 0, 1])
        stack.remove([ids[1], ids[2]])
        XCTAssertEqual(order(), ["10", "00"])
    }

    /// Pages with their number on them.
    private func booklet(_ name: String, _ count: Int, in folder: URL) throws -> URL {
        let url = folder.appendingPathComponent(name), box = CGRect(x: 0, y: 0, width: 300, height: 400)
        try UIGraphicsPDFRenderer(bounds: box).writePDF(to: url) { c in
            for n in 1...count {
                c.beginPage()
                ("\(name) page \(n)" as NSString).draw(at: CGPoint(x: 30, y: 40), withAttributes: [.font: UIFont.boldSystemFont(ofSize: 20)])
            }
        }
        return url
    }
    private func words(_ document: PDFDocument, _ page: Int) -> String { document.page(at: page)?.string?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "" }

    func testSortedPages() async throws {
        let folder = try Paths.temporary(), one = try booklet("One", 3, in: folder), two = try booklet("Two", 1, in: folder), source = PageSource()
        var stack = PageStack()
        for url in [one, two] { let new = try await source.add(url); stack.add(new.count, from: new.source) }
        let ids = stack.pages.map(\.id)
        stack.move(ids[3], to: ids[0])
        stack.turn([ids[0]])
        stack.remove([ids[1]])
        let picture = await source.picture(stack.pages[0], side: 200)
        XCTAssertNotNil(picture)
        let made = folder.appendingPathComponent("made.pdf"), locked = folder.appendingPathComponent("locked.pdf"), open = folder.appendingPathComponent("open.pdf")
        try await source.write(stack.pages, to: made)
        let document = try XCTUnwrap(PDFDocument(url: made))
        XCTAssertEqual(document.pageCount, 3)
        XCTAssertEqual([0, 1, 2].map { words(document, $0) }, ["Two page 1", "One page 1", "One page 3"])
        XCTAssertEqual([0, 1, 2].map { document.page(at: $0)?.rotation ?? -1 }, [0, 90, 0])
        // With a password, and without it again.
        try await source.write(stack.pages, to: locked, password: "test 1")
        XCTAssertEqual(PDFDocument(url: locked)?.isLocked, true)
        let other = PageSource()
        do { _ = try await other.add(locked); XCTFail("it's locked") } catch AppError.needsPassword {}
        do { _ = try await other.add(locked, password: "wrong"); XCTFail("the password is wrong") } catch AppError.wrongPassword {}
        let new = try await other.add(locked, password: "test 1")
        XCTAssertEqual(new.count, 3)
        var again = PageStack()
        again.add(new.count, from: new.source)
        try await other.write(again.pages, to: open)
        let freed = try XCTUnwrap(PDFDocument(url: open))
        XCTAssertFalse(freed.isLocked)
        XCTAssertFalse(freed.isEncrypted)
        XCTAssertEqual(words(freed, 1), "One page 1")
    }

    // MARK: Paper

    func testScannedPages() throws {
        XCTAssertNotNil(ScanPages.name().range(of: "^Scan [0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}\\.[0-9]{2}\\.pdf$", options: .regularExpression), ScanPages.name())
        // Large, and lying on its side as cameras save them.
        let folder = try Paths.temporary(), format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let wide = UIGraphicsImageRenderer(size: CGSize(width: 4000, height: 3000), format: format).image { c in
            UIColor.white.setFill()
            c.fill(CGRect(x: 0, y: 0, width: 4000, height: 3000))
        }
        let tall = UIImage(cgImage: try XCTUnwrap(wide.cgImage), scale: 1, orientation: .right)
        XCTAssertEqual(tall.size, CGSize(width: 3000, height: 4000))
        var pages: [URL] = []
        for (n, picture) in [tall, wide].enumerated() {
            let page = folder.appendingPathComponent("\(n).jpg")
            try ScanPages.write(picture, to: page)
            pages.append(page)
        }
        XCTAssertEqual(UIImage(contentsOfFile: pages[0].path)?.size, CGSize(width: 1950, height: 2600))
        let made = folder.appendingPathComponent("scan.pdf")
        try ScanPages.join(pages, to: made)
        let document = try XCTUnwrap(PDFDocument(url: made)), first = try XCTUnwrap(document.page(at: 0)), second = try XCTUnwrap(document.page(at: 1))
        XCTAssertEqual(document.pageCount, 2)
        XCTAssertEqual(first.bounds(for: .mediaBox).height, 842, accuracy: 1)
        XCTAssertEqual(second.bounds(for: .mediaBox).width, 842, accuracy: 1)
    }
}

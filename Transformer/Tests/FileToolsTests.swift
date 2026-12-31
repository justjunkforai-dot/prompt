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
}

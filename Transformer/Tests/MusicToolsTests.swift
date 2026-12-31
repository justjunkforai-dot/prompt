import AVFoundation
import XCTest
@testable import Transformer

/// What can be done with songs apart from playing them. No internet needed.
@MainActor
final class MusicToolsTests: XCTestCase {
    private func tune(_ title: String) -> Tune { Tune(kind: "song", source: "link", key: "https://example.com/" + title, title: title, artist: "Transformer", duration: 4) }

    private func tone(_ name: String, seconds: Double) throws -> URL {
        let url = try Paths.temporary().appendingPathComponent(name)
        try Samples.tone(seconds: seconds, pitch: 440).write(to: url)
        return url
    }

    private func wait(_ what: String, _ seconds: Double = 25, until done: () -> Bool) async throws {
        let end = Date().addingTimeInterval(seconds)
        while !done() {
            if Date() > end { return XCTFail("waited too long: \(what)") }
            try await Task.sleep(nanoseconds: 100_000_000)
        }
    }

    // MARK: Song details

    func testSoundInNumbers() async throws {
        let facts = await SoundFacts.of(try tone("numbers.wav", seconds: 3))
        XCTAssertEqual(facts.codec, "WAV")
        XCTAssertEqual(facts.rate, 22050)
        XCTAssertEqual(facts.channels, 1)
        XCTAssertEqual(facts.bitrate ?? 0, 352_800, accuracy: 4000)
        XCTAssertTrue(facts.text.hasSuffix("Mono"), facts.text)
        let nothing = await SoundFacts.of(try Paths.temporary().appendingPathComponent("nothing.mp3"))
        XCTAssertEqual(nothing.text, "")
        XCTAssertEqual(SoundFacts(codec: "Opus", bitrate: 134_400, rate: 48000, channels: 2).text, "Opus · 134 kbps · 48 kHz · Stereo")
    }

    func testWhenSongsCame() {
        let store = MusicStore.shared, song = tune("Came \(UUID().uuidString.prefix(5))"), name = Tune(kind: "song", source: "match", key: UUID().uuidString, title: "Only a name")
        XCTAssertNil(store.added(song))
        let list = store.makePlaylist("Mine", [song, name])
        let first = store.added(song)
        XCTAssertLessThan(abs(first?.timeIntervalSinceNow ?? -100), 5)
        XCTAssertNil(store.added(name), "a name isn't a song yet")
        store.toggleLike(song)
        XCTAssertEqual(store.added(song), first, "it was here already")
        store.deletePlaylist(list.id)
        store.toggleLike(song)
        XCTAssertNil(store.added(song), "gone is gone")
    }

    // MARK: Lyrics

    func testPickingLines() {
        let lines = LyricLine.from(Lyrics(lines: (0..<8).map { .init(time: Double($0) * 3, text: "Line \($0)") }, timed: true, from: nil))
        var pick = LyricsPick(4)
        XCTAssertTrue(pick.toggle(4))
        XCTAssertEqual(pick.text(lines), ["Line 4"], "one line always stays")
        for n in [6, 1, 2, 7] { XCTAssertTrue(pick.toggle(n)) }
        XCTAssertFalse(pick.toggle(3), "five are enough")
        XCTAssertEqual(pick.text(lines), ["Line 1", "Line 2", "Line 4", "Line 6", "Line 7"], "in the order they're sung")
        XCTAssertTrue(pick.toggle(1))
        XCTAssertTrue(pick.toggle(3))
        XCTAssertEqual(pick.text(lines).count, LyricsPick.most)
    }

    func testCardsAreDrawn() async throws {
        let cover = UIGraphicsImageRenderer(size: CGSize(width: 300, height: 300)).image { UIColor.orange.setFill(); $0.fill(CGRect(x: 0, y: 0, width: 300, height: 300)) }
        let tints = await LivingCoverView.glow(cover).tints
        XCTAssertEqual(tints.count, 4)
        let one = try XCTUnwrap(Pictures.draw(LyricsCard(tune: tune("Short"), lines: ["Only one line"], cover: cover, tints: tints)))
        let five = try XCTUnwrap(Pictures.draw(LyricsCard(tune: tune("Long"), lines: Array(repeating: "A line that is so long that it doesn't fit", count: 5), cover: nil, tints: [])))
        XCTAssertEqual(one.cgImage?.width, 1080)
        XCTAssertEqual(five.cgImage?.width, 1080)
        XCTAssertGreaterThan(five.size.height, one.size.height + 200, "it grows with the words")
        let replay = Replay([.init(tune: tune("Heard"), date: Date(), share: 1, skipped: false, automatic: false)], .always)
        let picture = try XCTUnwrap(Pictures.draw(ReplayPicture(title: "All time", replay: replay, cover: cover, tints: tints)))
        XCTAssertEqual(picture.cgImage?.width, 1080)
        XCTAssertEqual(picture.cgImage?.height, 1920)
    }
}

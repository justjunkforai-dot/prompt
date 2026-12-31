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
}

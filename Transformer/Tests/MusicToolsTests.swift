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

    override func setUp() async throws {
        Player.shared.close()
        UserDefaults.standard.set(false, forKey: "autoplay")
        UserDefaults.standard.set(0, forKey: "crossfade")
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

    // MARK: Repeating a part

    /// Counts how often the song goes back, and says how far it got.
    private func rounds(_ count: Int) async throws -> Double {
        let player = Player.shared
        var last = player.now, most = 0.0, found = 0
        let end = Date().addingTimeInterval(30)
        while found < count {
            if Date() > end { XCTFail("only \(found) rounds, at \(player.now)"); break }
            try await Task.sleep(nanoseconds: 40_000_000)
            let now = player.now
            if now < last - 0.8 { found += 1 }
            most = max(most, now)
            last = now
        }
        return most
    }

    func testPartsOfASong() {
        XCTAssertEqual(Player.part(3, 7, of: 10), 3...7)
        XCTAssertEqual(Player.part(7, 3, of: 10), 3...7, "in whatever order they were chosen")
        XCTAssertEqual(Player.part(8, 12, of: 10), 8...10)
        XCTAssertEqual(Player.part(8, 12, of: 0), 8...12, "nobody knows the length yet")
        XCTAssertNil(Player.part(5, 5.5, of: 10))
        XCTAssertNil(Player.part(9.5, 12, of: 10))
    }

    func testRepeatingAPart() async throws {
        let player = Player.shared
        defer { player.close() }
        player.play([Tune.file(try tone("part.wav", seconds: 12)), Tune.file(try tone("after.wav", seconds: 8))])
        try await wait("it should play") { player.clock.time > 0.4 }
        player.seek(to: 2)
        player.startLoop()
        XCTAssertEqual(player.loopStart ?? 0, 2, accuracy: 0.3)
        player.endLoop()
        XCTAssertNil(player.loop, "nothing is too short for a part")
        XCTAssertNotNil(player.loopStart, "it still waits for the end")
        player.seek(to: 4)
        player.endLoop()
        XCTAssertNil(player.loopStart)
        XCTAssertEqual(player.loop?.upperBound ?? 0, 4, accuracy: 0.3)
        let most = try await rounds(3)
        XCTAssertLessThan(most, 4.7, "it should turn back on time")
        XCTAssertTrue(player.isPlaying)
        XCTAssertEqual(player.index, 0)
        player.next()
        XCTAssertNil(player.loop, "another song has no part yet")
        XCTAssertEqual(player.index, 1)
    }

    func testRepeatingUpToTheEnd() async throws {
        let player = Player.shared
        defer { player.close() }
        player.play([Tune.file(try tone("end.wav", seconds: 4)), Tune.file(try tone("after end.wav", seconds: 8))])
        try await wait("it should play") { player.clock.time > 0.4 }
        player.repeatPart(2...4)
        _ = try await rounds(2)
        XCTAssertEqual(player.index, 0, "it doesn't go on to the next song")
        player.forgetLoop()
        try await wait("without the part it goes on") { player.index == 1 && player.clock.time > 0.3 }
        XCTAssertTrue(player.isPlaying)
    }

    // MARK: Undo

    func testSongsComeBackToTheirPlaces() {
        let songs = "abcdef".map { tune(String($0)) }
        func names(_ gone: String, _ now: String) -> String {
            MusicStore.putBack(Set(gone.map { tune(String($0)).id }), from: songs, into: now.map { tune(String($0)) }).map(\.title).joined()
        }
        XCTAssertEqual(names("bc", "adef"), "abcdef")
        XCTAssertEqual(names("af", "bcde"), "abcdef")
        XCTAssertEqual(names("abcdef", ""), "abcdef")
        XCTAssertEqual(names("b", "xacdef"), "xbacdef", "what came in the meantime stays")
        XCTAssertEqual(names("bc", "acdef"), "abcdef", "nothing is there twice")
        XCTAssertEqual(names("f", "a"), "af", "the end may be nearer now")
        let twice = "abca".map { tune(String($0)) }
        XCTAssertEqual(MusicStore.putBack([twice[0].id], from: twice, into: [twice[1], twice[2]]).map(\.title).joined(), "abca", "a song that was there twice comes back twice")
    }

    func testUndoInTheLibrary() throws {
        let store = MusicStore.shared, player = Player.shared, mark = String(UUID().uuidString.prefix(5)), songs = (1...4).map { tune("\(mark) \($0)") }
        let first = store.makePlaylist("Undo \(mark)", songs), other = store.makePlaylist("Other \(mark)")
        defer { store.deletePlaylist(first.id); store.deletePlaylist(other.id); store.unlike(Set(songs.map(\.id))) }
        let place = store.all.playlists.firstIndex { $0.id == first.id }
        player.say("Removed 2 songs", undo: store.remove([songs[0].id, songs[2].id], from: first.id))
        XCTAssertEqual(store.playlist(first.id)?.tunes, [songs[1], songs[3]])
        XCTAssertNotNil(player.remedy)
        player.takeBack()
        XCTAssertEqual(store.playlist(first.id)?.tunes, songs)
        XCTAssertNil(player.notice)
        XCTAssertNil(player.remedy)
        player.say("Deleted", undo: store.deletePlaylist(first.id))
        XCTAssertNil(store.playlist(first.id))
        player.takeBack()
        XCTAssertEqual(store.playlist(first.id)?.tunes, songs)
        XCTAssertEqual(store.all.playlists.firstIndex { $0.id == first.id }, place)
        store.like(all: songs)
        XCTAssertEqual(Array(store.all.liked.prefix(4)), songs)
        let undo = store.unlike([songs[1].id, songs[2].id])
        XCTAssertFalse(store.likes(songs[1]))
        undo.act()
        XCTAssertEqual(Array(store.all.liked.prefix(4)), songs)
        player.say("Something else")
        XCTAssertNil(player.remedy, "there's nothing to take back any more")
    }

    // MARK: A picture of one's own

    func testAPictureForAPlaylist() async throws {
        let store = MusicStore.shared, list = store.makePlaylist("Picture \(UUID().uuidString.prefix(5))", [tune("One")])
        let wide = UIGraphicsImageRenderer(size: CGSize(width: 900, height: 500)).image { c in
            UIColor.red.setFill(); c.fill(CGRect(x: 0, y: 0, width: 900, height: 500))
            UIColor.blue.setFill(); c.fill(CGRect(x: 200, y: 0, width: 500, height: 500))
        }
        let made = await Pictures.square(try XCTUnwrap(wide.pngData())), small = try XCTUnwrap(made), image = try XCTUnwrap(UIImage(data: small)?.cgImage)
        XCTAssertEqual([image.width, image.height], [600, 600])
        XCTAssertLessThan(small.count, 120_000)
        let nothing = await Pictures.square(Data("no picture".utf8))
        XCTAssertNil(nothing)
        store.setPicture(small, of: list.id)
        let name = try XCTUnwrap(store.playlist(list.id)?.picture)
        XCTAssertEqual(Beside.data("covers", name), small)
        let shown = await Covers.load(PlaylistCover.tune(name), 48)
        XCTAssertNotNil(shown, "it's shown like any other cover")
        // It moves to another phone with the backup.
        let backup = try store.backup()
        store.setPicture(nil, of: list.id)
        XCTAssertNil(store.playlist(list.id)?.picture)
        XCTAssertNil(Beside.data("covers", name))
        try store.restore(backup)
        XCTAssertEqual(store.playlist(list.id)?.picture, name)
        XCTAssertEqual(Beside.data("covers", name), small)
        store.setPicture(nil, of: list.id)
        store.deletePlaylist(list.id)
    }

    /// Playlists from before there were pictures, and those of a newer app.
    func testOldPlaylistsStillOpen() throws {
        let id = UUID().uuidString
        let old = try JSONDecoder().decode(MusicStore.Contents.self, from: Data(#"{"playlists":[{"id":"\#(id)","name":"Old","tunes":[]}],"something new":1}"#.utf8))
        XCTAssertEqual(old.playlists.first?.name, "Old")
        XCTAssertNil(old.playlists.first?.picture)
        XCTAssertTrue(old.added.isEmpty)
    }

    // MARK: Picking songs

    func testPickingSongs() {
        let songs = "abcd".map { tune(String($0)) }
        var picking = SongPicking()
        picking.start()
        XCTAssertTrue(picking.isOn)
        XCTAssertFalse(picking.hasAll([]))
        picking.toggle(songs[2])
        picking.toggle(songs[0])
        XCTAssertEqual(picking.chosen(songs), [songs[0], songs[2]], "in the order of the list")
        XCTAssertEqual(picking.chosen(Array(songs.prefix(2))), [songs[0]], "what a search hides isn't touched")
        picking.toggleAll(songs)
        XCTAssertTrue(picking.hasAll(songs))
        picking.toggle(songs[1])
        XCTAssertEqual(picking.chosen(songs).count, 3)
        picking.toggleAll(songs)
        picking.toggleAll(songs)
        XCTAssertTrue(picking.chosen(songs).isEmpty)
        picking.toggle(songs[1])
        picking.stop()
        XCTAssertFalse(picking.isOn)
        XCTAssertTrue(picking.picked.isEmpty)
    }
}

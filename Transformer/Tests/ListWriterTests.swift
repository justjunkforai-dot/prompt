import XCTest
@testable import Transformer

/// Playlists that leave the app, and come back.
@MainActor
final class ListWriterTests: XCTestCase {
    private let songs = [
        Tune(kind: "song", source: "youtube", key: "abc123", title: "Hello, World - Live", artist: "Mila & Tom", artistId: "UC1", album: "One", albumId: "MPRE1", art: "https://example.com/a.jpg", duration: 201, explicit: true, number: 3, twin: "xyz"),
        Tune(kind: "song", source: "soundcloud", key: "77", title: "“Grüße” 🎈", artist: "Zoë", duration: 95.5, url: "https://soundcloud.com/zoe/gruesse"),
        Tune(kind: "station", source: "radio", key: "r1", title: "Radio One", detail: "Jazz", url: "https://example.com/stream"),
        Tune(kind: "song", source: "match", key: "spotify:track:1", title: "Only a name", artist: "Somebody", album: "Two", duration: 180)]

    private func back(_ url: URL) throws -> Haul { ListReader.read(try Data(contentsOf: url), named: url.lastPathComponent) }

    func testPlaylistsComeBackAsTheyWere() throws {
        let url = try ListWriter.file("Summer / 2026: hits?", songs, as: .json)
        XCTAssertEqual(url.lastPathComponent, "Summer 2026 hits - Transformer playlist.json")
        XCTAssertTrue(Transfer.isExport(url), "the app opens its own playlists as playlists")
        let haul = try back(url), list = try XCTUnwrap(haul.lists.first)
        XCTAssertEqual(haul.lists.count, 1)
        XCTAssertEqual(list.name, "Summer / 2026: hits?")
        XCTAssertEqual(Array(list.tunes.prefix(3)), Array(songs.prefix(3)), "every detail is still there")
        XCTAssertEqual(list.tunes.last?.title, "Only a name")
        XCTAssertEqual(list.tunes.last?.artist, "Somebody")
        XCTAssertEqual(list.tunes.last?.source, "match")
    }

    func testFilesLeaveAsNames() throws {
        var file = Tune(kind: "song", source: "file", key: "Songs/Harbour.wav", title: "Harbour", artist: "Mila Storm", duration: 200)
        file.album = "First Songs"
        let tune = try XCTUnwrap(try back(try ListWriter.file("Mine", [file], as: .json)).lists.first?.tunes.first)
        XCTAssertEqual(tune.source, "match", "the file isn't on the other phone")
        XCTAssertEqual([tune.title, tune.artist, tune.album], ["Harbour", "Mila Storm", "First Songs"])
        XCTAssertFalse(String(decoding: try ListWriter.json("Mine", [file]), as: UTF8.self).contains("Songs/Harbour"))
    }

    func testPlaylistsForOtherPlayers() throws {
        let text = ListWriter.m3u8("Night\nDrive", songs), lines = text.components(separatedBy: "\n")
        XCTAssertEqual(lines.first, "#EXTM3U")
        XCTAssertEqual(lines[1], "#PLAYLIST:Night Drive")
        XCTAssertEqual(lines[2], "#EXTINF:201,Mila & Tom - Hello, World - Live")
        XCTAssertEqual(lines[3], "https://music.youtube.com/watch?v=abc123")
        XCTAssertEqual(lines[6], "#EXTINF:-1,Radio One")
        XCTAssertFalse(lines.dropLast().contains(""), "every song has an address")
        let list = try XCTUnwrap(try back(try ListWriter.file("Night Drive", songs, as: .m3u8)).lists.first)
        XCTAssertEqual(list.name, "Night Drive")
        XCTAssertEqual(list.tunes.count, songs.count)
        XCTAssertEqual(list.tunes[1].title, "“Grüße” 🎈")
        XCTAssertEqual(list.tunes[1].artist, "Zoë")
    }

    func testPlaylistsAsText() {
        XCTAssertEqual(ListWriter.text(Array(songs.suffix(2))), "Radio One\nSomebody - Only a name")
        XCTAssertEqual(ListWriter.text([]), "")
    }
}

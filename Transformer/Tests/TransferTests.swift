import XCTest
@testable import Transformer

/// Playlists from other apps.
final class TransferTests: XCTestCase {
    private func read(_ name: String, _ text: String) -> Haul { ListReader.read(Data(text.utf8), named: name) }
    private func names(_ list: Haul.List?) -> [String] { list?.tunes.map { $0.title + " / " + ($0.artist ?? "-") } ?? [] }

    func testReadingSpotifysOwnFiles() {
        let lists = read("Playlist1.json", #"{"playlists":[{"name":"Gym","items":[{"track":{"trackName":"Till I Collapse","artistName":"Eminem","albumName":"The Eminem Show","trackUri":"spotify:track:1"},"episode":null},{"track":null,"episode":{"name":"x"}}]},{"name":"Gym","items":[{"track":{"trackName":"One","artistName":"U2"}}]},{"name":"Empty","items":[]}]}"#)
        XCTAssertEqual(lists.lists.map(\.name), ["Gym", "Gym"])
        XCTAssertEqual(Set(lists.lists.map(\.id)).count, 2, "two playlists may have the same name")
        XCTAssertEqual(lists.lists[0].tunes.first?.key, "spotify:track:1")
        XCTAssertEqual(lists.lists[0].tunes.first?.album, "The Eminem Show")

        let mine = read("YourLibrary.json", #"{"tracks":[{"artist":"Adele","album":"25","track":"Hello","uri":"spotify:track:2"}],"albums":[{"artist":"Daft Punk","album":"Discovery"}],"artists":[{"name":"Queen"}],"shows":[],"bannedTracks":[]}"#)
        XCTAssertEqual(mine.lists.map(\.isLiked), [true])
        XCTAssertEqual(mine.albums.map(\.title), ["Discovery"])
        XCTAssertEqual(mine.artists.map(\.kind), ["artist"])

        let history = read("StreamingHistory_music_0.json", #"[{"endTime":"2024-05-01 10:22","artistName":"Queen","trackName":"Bohemian Rhapsody","msPlayed":354000},{"endTime":"2024-05-01 10:23","artistName":"X","trackName":"Skip","msPlayed":3000},{"endTime":"2024-05-01 10:25","artistName":"Y","trackName":"Half","msPlayed":25000}]"#)
        XCTAssertEqual(history.listens.map(\.tune.title), ["Bohemian Rhapsody", "Half"])
        XCTAssertEqual(history.listens.map(\.skipped), [false, true])
        let long = read("Streaming_History_Audio_2023_1.json", #"[{"ts":"2023-02-01T08:00:00Z","ms_played":200000,"master_metadata_track_name":"T","master_metadata_album_artist_name":"A","reason_end":"trackdone","skipped":false},{"ts":"2023-02-01T08:00:00Z","ms_played":20000,"master_metadata_track_name":null,"episode_name":"P"}]"#)
        XCTAssertEqual(long.listens.map(\.tune.artist), ["A"])
        XCTAssertTrue(read("Userdata.json", #"{"username":"x","country":"IN"}"#).isEmpty)
        XCTAssertTrue(read("SearchQueries.json", #"[{"platform":"IPHONE","searchQuery":"x"}]"#).isEmpty)
    }

    func testReadingTablesAndLists() {
        let table = read("liked_songs.csv", "\"Track URI\",\"Track Name\",\"Artist URI(s)\",\"Artist Name(s)\",\"Album Name\",\"Track Duration (ms)\"\n\"spotify:track:5\",\"Say \"\"Hi\"\", now\",\"x\",\"A, B\",\"L\",\"215000\"\r\n\"spotify:track:6\",\"Two\",\"x\",\"C\",\"\",\"61000\"\n")
        XCTAssertEqual(names(table.lists.first), ["Say \"Hi\", now / A, B", "Two / C"])
        XCTAssertEqual(table.lists.first?.tunes.map(\.duration), [215, 61])
        XCTAssertEqual(table.lists.first?.isLiked, true)
        let several = read("my music.csv", "Track name,Artist name,Album,Playlist name,Type\nOne,U2,X,Rock,Playlist\nHello,Adele,25,Soft,Playlist\nTwo,U2,,Rock,Playlist\n")
        XCTAssertEqual(several.lists.map(\.name), ["Rock", "Soft"])
        XCTAssertEqual(names(several.lists.first), ["One / U2", "Two / U2"])
        XCTAssertEqual(names(read("Summer.m3u8", "#EXTM3U\n#EXTINF:215,Adele - Hello\nhttp://x/1.mp3\n#EXTINF:-1,\nMusic/Blur%20-%20Song%202.mp3\n").lists.first), ["Hello / Adele", "Song 2 / Blur"])
        XCTAssertEqual(names(read("list.txt", "1. Adele - Hello\n2) Blur – Song 2\n03 - Queen - One Vision\nBohemian Rhapsody by Queen\n99 Luftballons\n7 Years - Lukas Graham\n").lists.first), ["Hello / Adele", "Song 2 / Blur", "One Vision / Queen", "Bohemian Rhapsody / Queen", "99 Luftballons / -", "Lukas Graham / 7 Years"])
        XCTAssertEqual(names(read("x.xspf", "<?xml version=\"1.0\"?><playlist version=\"1\"><trackList><track><title>A &amp; B</title><creator>C</creator></track></trackList></playlist>").lists.first), ["A & B / C"])
        let itunes = ListReader.read("Name\tArtist\tTime\nÄrger\tRosenstolz\t200\n".data(using: .utf16)!, named: "it.txt")
        XCTAssertEqual(names(itunes.lists.first), ["Ärger / Rosenstolz"])
        XCTAssertEqual(ListReader.pasted("Look: https://open.spotify.com/playlist/abc\nspotify:playlist:def https://open.spotify.com/playlist/abc").links, ["https://open.spotify.com/playlist/abc", "https://open.spotify.com/playlist/def"])
        XCTAssertEqual(names(ListReader.pasted("Adele - Hello\nU2 - One").lists.first), ["Hello / Adele", "One / U2"])
    }

    @MainActor func testWhichFilesAreExports() {
        XCTAssertTrue(["my_spotify_data.zip", "spotify_playlists.zip", "My Spotify Library.csv"].allSatisfy { Transfer.isExport(URL(fileURLWithPath: "/" + $0)) })
        XCTAssertFalse(["photos.zip", "spotify.mp3", "table.csv"].contains { Transfer.isExport(URL(fileURLWithPath: "/" + $0)) })
    }

    func testReadingAniTunesLibrary() throws {
        let song: [String: Any] = ["Name": "N", "Artist": "A", "Total Time": 200000, "Play Count": 9, "Play Date UTC": Date(timeIntervalSince1970: 1_700_000_000)]
        let whole: [String: Any] = ["Tracks": ["12": song], "Playlists": [["Name": "Library", "Master": true, "Playlist Items": [["Track ID": 12]]], ["Name": "Mine", "Playlist Items": [["Track ID": 12]]]]]
        let haul = ListReader.read(try PropertyListSerialization.data(fromPropertyList: whole, format: .xml, options: 0), named: "Library.xml")
        XCTAssertEqual(haul.lists.map(\.name), ["Mine"])
        XCTAssertEqual(haul.lists.first?.tunes.first?.duration, 200)
        XCTAssertEqual(haul.listens.count, 4)
    }

    /// A ZIP like the one Spotify sends.
    @MainActor func testBringingPlaylistsOver() async throws {
        let store = MusicStore.shared, transfer = Transfer.shared
        let folder = try Paths.temporary(), data = folder.appendingPathComponent("Spotify Account Data"), before = Set(store.all.playlists.map(\.id))
        defer { try? FileManager.default.removeItem(at: folder) }
        try FileManager.default.createDirectory(at: data, withIntermediateDirectories: true)
        let mark = "transfer-test-" + UUID().uuidString.prefix(6)
        func write(_ songs: [String]) throws {
            let rows = songs.map { #"{"track":{"trackName":"\#($0)","artistName":"\#(mark)"}}"# }.joined(separator: ",")
            try Data(#"{"playlists":[{"name":"\#(mark)","items":[\#(rows)]}]}"#.utf8).write(to: data.appendingPathComponent("Playlist1.json"))
            try Data(#"{"tracks":[{"artist":"\#(mark)","track":"Liked"}],"albums":[],"artists":[]}"#.utf8).write(to: data.appendingPathComponent("YourLibrary.json"))
            try Data("Read this first - it explains everything".utf8).write(to: data.appendingPathComponent("ReadMeFirst.txt"))
        }
        func bring() async throws {
            let zip = folder.appendingPathComponent("my_spotify_data.zip")
            try? FileManager.default.removeItem(at: zip)
            try await Archive.create(zip, from: [data], format: "zip")
            transfer.haul = nil
            transfer.read(files: [zip])
            for _ in 0..<100 where transfer.haul == nil && transfer.problem == nil { try await Task.sleep(nanoseconds: 100_000_000) }
            XCTAssertNil(transfer.problem)
            let haul = try XCTUnwrap(transfer.haul)
            XCTAssertEqual(haul.lists.map(\.name).sorted(), ["Liked songs", mark].sorted())
            transfer.bring(haul, Set(haul.lists.map(\.id)), albums: true, artists: true, history: true)
            XCTAssertNil(transfer.haul)
        }
        try write(["One", "Two", "One"])
        try await bring()
        let list = try XCTUnwrap(store.all.playlists.first { !before.contains($0.id) })
        XCTAssertEqual(list.tunes.map(\.title), ["One", "Two"])
        XCTAssertTrue(store.all.liked.contains { $0.artist == mark })

        // Found songs take the names' places, and two names for one song become one.
        let song = Tune(kind: "song", source: "youtube", key: mark, title: "One")
        store.found([list.tunes[0].id: song])
        XCTAssertEqual(store.playlist(list.id)?.tunes.map(\.source), ["youtube", "match"])

        // The same playlist again: only what's new, in the same place.
        try write(["One", "Two", "Three"])
        try await bring()
        XCTAssertEqual(store.playlist(list.id)?.tunes.map(\.title), ["One", "Two", "Three"])
        XCTAssertEqual(store.all.playlists.filter { !before.contains($0.id) }.count, 1)
        XCTAssertEqual(store.all.liked.filter { $0.artist == mark }.count, 1)
        store.found(Dictionary(uniqueKeysWithValues: list.tunes.map { ($0.id, song) }))
        XCTAssertEqual(store.playlist(list.id)?.tunes.map(\.title), ["One", "Three"])

        // What the user takes out doesn't come back with the next look at the other app.
        store.change(list.id) { $0.tunes.removeAll { $0.title == "Three" } }
        try write(["One", "Two", "Three", "Four"])
        try await bring()
        XCTAssertEqual(store.playlist(list.id)?.tunes.map(\.title), ["One", "Four"])

        store.deletePlaylist(list.id)
        store.forget(Set(store.names.filter { $0.artist == mark }.map(\.id)))
        XCTAssertFalse(store.names.contains { $0.artist == mark })
        XCTAssertTrue(transfer.doubts.isEmpty)
    }

    /// The real thing, when it's reachable.
    func testFindingRealSongs() async throws {
        let names = [ListReader.tune("Don't Stop Me Now - Remastered 2011", "Queen"), ListReader.tune("Hello", "Adele", album: "25"), ListReader.tune("Discovery", "Daft Punk", kind: "album"), ListReader.tune("Queen", nil, kind: "artist")].compactMap { $0 }
        let found: [Music.Match]
        do { found = try await Music.match(names) } catch { throw XCTSkip("the site didn't answer: \(error.localizedDescription)") }
        for (name, answer) in zip(names, found) { print("CHECKED music match \(name.title) -> \(answer.sure) \(answer.items.first?.title ?? "-") by \(answer.items.first?.artist ?? "-")") }
        try XCTSkipIf(found.contains { $0.failed == true }, "the site turned this computer away")
        XCTAssertEqual(found.map(\.sure), [true, true, true, true])
        XCTAssertEqual(found.map { $0.items.first?.kind }, ["song", "song", "album", "artist"])
    }
}

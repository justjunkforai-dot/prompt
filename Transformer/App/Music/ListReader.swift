import Foundation
#if canImport(FoundationXML)
import FoundationXML
#endif

/// What was brought along from another music app: names, not songs. The songs are found afterwards.
struct Haul {
    struct List: Identifiable, Hashable {
        var id: String
        var name: String
        var tunes: [Tune]
        /// Goes to the liked songs instead of becoming a playlist.
        var isLiked = false
        /// Ticked from the start.
        var isWanted = true
        /// What to know about it before choosing.
        var note: String?
    }
    var lists: [List] = []
    var albums: [Tune] = []
    var artists: [Tune] = []
    var listens: [Taste.Listen] = []
    /// Addresses that were found instead of names.
    var links: [String] = []

    var isEmpty: Bool { lists.isEmpty && albums.isEmpty && artists.isEmpty && listens.isEmpty && links.isEmpty }

    /// Two playlists can have the same name.
    mutating func add(_ list: List) {
        var list = list
        while lists.contains(where: { $0.id == list.id }) { list.id += "+" }
        lists.append(list)
    }

    static func + (a: Haul, b: Haul) -> Haul {
        var all = a
        for list in b.lists where !list.tunes.isEmpty {
            // Spotify cuts long histories and libraries into several files.
            if list.isLiked, let i = all.lists.firstIndex(where: \.isLiked) { all.lists[i].tunes += list.tunes; continue }
            all.add(list)
        }
        all.albums += b.albums
        all.artists += b.artists
        all.listens += b.listens
        all.links += b.links
        return all
    }
}

/// Reads playlists out of the files that other apps and services write.
enum ListReader {
    static let endings: Set<String> = ["json", "csv", "tsv", "txt", "xml", "plist", "m3u", "m3u8", "xspf", "pls"]

    static func read(_ data: Data, named file: String) -> Haul {
        let name = Self.name(of: file), ending = (file as NSString).pathExtension.lowercased()
        if let whole = try? JSONSerialization.jsonObject(with: data) { return json(whole, name) }
        if let whole = try? PropertyListSerialization.propertyList(from: data, format: nil) as? [String: Any] { return itunes(whole) }
        let text = words(data)
        if text.contains("<playlist"), text.contains("<trackList") { return .init(lists: [list(name, XSPF.read(data))].compactMap { $0 }) }
        if text.hasPrefix("#EXT") || ending.hasPrefix("m3u") { return .init(lists: [list(name, m3u(text))].compactMap { $0 }) }
        if ending == "pls" { return .init(lists: [list(name, lines(text.components(separatedBy: .newlines).filter { $0.hasPrefix("Title") }.map { String($0.drop { $0 != "=" }.dropFirst()) }.joined(separator: "\n")).tunes)].compactMap { $0 }) }
        return table(text, name) ?? list(name, lines(text))
    }

    /// Something that was pasted: links, or songs line by line.
    static func pasted(_ text: String) -> Haul {
        let addresses = text.split { $0.isWhitespace || $0 == "," }.map(String.init).filter { $0.range(of: #"^(https?://|spotify:|[\w.-]+\.(com|link|be)/)"#, options: .regularExpression) != nil }
        if !addresses.isEmpty {
            var seen = Set<String>()
            return .init(links: addresses.map { $0.hasPrefix("spotify:") ? "https://open.spotify.com/" + $0.dropFirst(8).replacingOccurrences(of: ":", with: "/") : $0.hasPrefix("http") ? $0 : "https://" + $0 }.filter { seen.insert($0).inserted })
        }
        return table(text, "Pasted songs") ?? list("Pasted songs", lines(text))
    }

    // MARK: Small helpers

    private static func name(of file: String) -> String {
        let plain = ((file as NSString).lastPathComponent as NSString).deletingPathExtension.replacingOccurrences(of: "_", with: " ").trimmingCharacters(in: .whitespaces)
        return plain.isEmpty ? "Imported" : plain
    }

    private static func words(_ data: Data) -> String {
        // iTunes writes its lists in UTF-16.
        if data.starts(with: [0xff, 0xfe]) || data.starts(with: [0xfe, 0xff]), let text = String(data: data, encoding: .utf16) { return text }
        let text = String(data: data, encoding: .utf8) ?? String(data: data, encoding: .windowsCP1252) ?? String(decoding: data, as: UTF8.self)
        return text.hasPrefix("\u{feff}") ? String(text.dropFirst()) : text
    }

    private static func list(_ name: String, _ tunes: [Tune]) -> Haul.List? { tunes.isEmpty ? nil : .init(id: name, name: name, tunes: tunes) }
    private static func list(_ name: String, _ found: (tunes: [Tune], links: [String])) -> Haul { .init(lists: [list(name, found.tunes)].compactMap { $0 }, links: found.tunes.isEmpty ? found.links : []) }

    static func tune(_ title: String?, _ artist: String?, album: String? = nil, seconds: Double? = nil, key: String? = nil, kind: String = "song") -> Tune? {
        guard let title = title?.trimmingCharacters(in: .whitespacesAndNewlines), !title.isEmpty else { return nil }
        let artist = artist?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "", album = album?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let own = key.flatMap { $0.isEmpty ? nil : $0 } ?? "\(kind == "song" ? "" : kind + " ")\(title) \(artist)".lowercased()
        return Tune(kind: kind, source: "match", key: own, title: title, artist: artist.isEmpty ? nil : artist, album: album.isEmpty || kind != "song" ? nil : album, duration: seconds.flatMap { $0 > 0 ? $0.rounded() : nil })
    }

    // MARK: JSON, like Spotify's own export

    private static func text(_ value: Any?) -> String? {
        if let text = value as? String { return text.isEmpty ? nil : text }
        if let row = value as? [String: Any] { return text(row["name"] ?? row["title"]) }
        if let several = value as? [Any] { let names = several.compactMap { text($0) }; return names.isEmpty ? nil : names.joined(separator: ", ") }
        return nil
    }
    private static func first(_ row: [String: Any], _ keys: [String]) -> Any? { keys.lazy.compactMap { row[$0] }.first { !($0 is NSNull) } }

    private static func tune(_ value: Any) -> Tune? {
        guard var row = value as? [String: Any] else { return nil }
        if let inner = first(row, ["track", "song", "item"]) as? [String: Any] { row = inner }
        if let mine = own(row) { return mine }
        let length = (first(row, ["duration_ms", "durationMs", "duration", "length"]) as? NSNumber)?.doubleValue
        return tune(text(first(row, ["trackName", "track_name", "master_metadata_track_name", "title", "name", "track", "song"])), text(first(row, ["artistName", "artist_name", "master_metadata_album_artist_name", "artists", "artist", "creator"])),
                    album: text(first(row, ["albumName", "album_name", "master_metadata_album_album_name", "album"])), seconds: length.map { $0 > 10000 ? $0 / 1000 : $0 },
                    key: text(first(row, ["trackUri", "track_uri", "spotify_track_uri", "uri"])))
    }

    /// A song in a playlist that this app wrote says where it's from. It doesn't have to be found again.
    private static func own(_ row: [String: Any]) -> Tune? {
        guard let source = row["source"] as? String, ["youtube", "soundcloud", "radio", "link"].contains(source), row["id"] is String, row["kind"] is String,
              let data = try? JSONSerialization.data(withJSONObject: row), let tune = try? JSONDecoder().decode(Tune.self, from: data) else { return nil }
        return tune.plays && !tune.title.isEmpty ? tune : nil
    }

    private static func json(_ whole: Any, _ name: String) -> Haul {
        var haul = Haul()
        func add(_ rows: [Any]?, called: String, liked: Bool = false) {
            let tunes = (rows ?? []).compactMap { tune($0) }
            if !tunes.isEmpty { haul.add(.init(id: called, name: called, tunes: tunes, isLiked: liked)) }
        }
        func playlist(_ value: Any) -> Bool {
            guard let row = value as? [String: Any], let songs = first(row, ["items", "tracks", "songs"]) else { return false }
            add(songs as? [Any] ?? (songs as? [String: Any])?["items"] as? [Any], called: text(first(row, ["name", "title"])) ?? name)
            return true
        }
        if let rows = whole as? [Any] {
            if rows.contains(where: { ($0 as? [String: Any]).map { $0["msPlayed"] != nil || $0["ms_played"] != nil } ?? false }) {
                haul.listens = rows.compactMap(listen)
            } else if !rows.map(playlist).contains(true) { add(rows, called: name) }
        } else if let row = whole as? [String: Any] {
            if let lists = row["playlists"] as? [Any] { lists.forEach { _ = playlist($0) } } else if row["name"] != nil || row["title"] != nil { _ = playlist(row) } else {
                // "YourLibrary.json"
                add(row["tracks"] as? [Any] ?? row["songs"] as? [Any], called: "Liked songs", liked: true)
                haul.albums = (row["albums"] as? [[String: Any]] ?? []).compactMap { tune(text($0["album"] ?? $0["name"]), text($0["artist"]), kind: "album") }
                haul.artists = (row["artists"] as? [[String: Any]] ?? []).compactMap { tune(text($0["name"]), nil, kind: "artist") }
            }
        }
        return haul
    }

    private static let day: DateFormatter = {
        let format = DateFormatter()
        (format.locale, format.timeZone, format.dateFormat) = (Locale(identifier: "en_US_POSIX"), TimeZone(identifier: "UTC"), "yyyy-MM-dd HH:mm")
        return format
    }()
    private static let moment = ISO8601DateFormatter()

    /// One line of a listening history.
    private static func listen(_ value: Any) -> Taste.Listen? {
        guard let row = value as? [String: Any], let tune = tune(row), let time = ((row["msPlayed"] ?? row["ms_played"]) as? NSNumber)?.doubleValue,
              let date = (row["endTime"] as? String).flatMap(day.date) ?? (row["ts"] as? String).flatMap(moment.date) else { return nil }
        let seconds = time / 1000, whole = row["reason_end"] as? String == "trackdone" || seconds >= 100
        // Under ten seconds somebody was only looking for something else.
        guard seconds >= 10 || whole else { return nil }
        let left = row["skipped"] as? Bool ?? (seconds < 30)
        return .init(tune: tune, date: date, share: whole ? 1 : min(0.75, seconds / 180), skipped: left && !whole, automatic: false)
    }

    // MARK: iTunes library

    private static func itunes(_ whole: [String: Any]) -> Haul {
        guard let tracks = whole["Tracks"] as? [String: [String: Any]] else { return Haul() }
        var known: [String: Tune] = [:], haul = Haul()
        for (id, row) in tracks {
            guard (row["Podcast"] as? Bool) != true, (row["Movie"] as? Bool) != true, (row["TV Show"] as? Bool) != true else { continue }
            let song = tune(row["Name"] as? String, row["Artist"] as? String, album: row["Album"] as? String, seconds: (row["Total Time"] as? NSNumber).map { $0.doubleValue / 1000 })
            known[id] = song
            if let song, let plays = row["Play Count"] as? Int, plays > 0, let last = row["Play Date UTC"] as? Date { haul.listens += Haul.listens(of: song, plays: plays, last: last) }
        }
        for row in whole["Playlists"] as? [[String: Any]] ?? [] {
            guard (row["Master"] as? Bool) != true, row["Distinguished Kind"] == nil, (row["Folder"] as? Bool) != true, let name = row["Name"] as? String else { continue }
            let tunes = (row["Playlist Items"] as? [[String: Any]] ?? []).compactMap { ($0["Track ID"] as? NSNumber).flatMap { known["\($0)"] } }
            if !tunes.isEmpty { haul.lists.append(.init(id: row["Playlist Persistent ID"] as? String ?? name, name: name, tunes: tunes)) }
        }
        return haul
    }

    // MARK: Tables

    /// Splits a table into its cells. Quotes may contain anything, even new lines.
    static func cells(_ text: String, _ separator: Character) -> [[String]] {
        var rows: [[String]] = [], row: [String] = [], cell = "", quoted = false, before: Character?
        for c in text {
            if quoted {
                if c == "\"" { quoted = false } else { cell.append(c) }
            } else if c == "\"" {
                if before == "\"" { cell.append(c) }  // two of them stand for one
                quoted = true
            } else if c == separator {
                row.append(cell); cell = ""
            } else if c.isNewline {
                row.append(cell); cell = ""
                if row.contains(where: { !$0.isEmpty }) { rows.append(row) }
                row = []
            } else { cell.append(c) }
            before = c
        }
        row.append(cell)
        if row.contains(where: { !$0.isEmpty }) { rows.append(row) }
        return rows
    }

    private static func table(_ text: String, _ name: String) -> Haul? {
        let head = text.prefix { !$0.isNewline }
        guard let separator = ["\t", ",", ";"].max(by: { a, b in head.filter { $0 == a }.count < head.filter { $0 == b }.count }), head.contains(separator) else { return nil }
        let rows = cells(text, separator), titles = (rows.first ?? []).map { String($0.lowercased().unicodeScalars.filter { $0.properties.isAlphabetic }.map(Character.init)) }
        func column(_ names: [String]) -> Int? { names.lazy.compactMap { titles.firstIndex(of: $0) }.first }
        guard let title = column(["trackname", "track", "title", "songname", "song", "name", "titre", "titel", "nombre", "titolo"]), let artist = column(["artistnames", "artistname", "artists", "artist", "creator", "artiste", "interpret", "künstler", "artista", "albumartistnames"]) else {
            // A list copied out of iTunes in some other language: name, then artist.
            guard separator == "\t", rows.count > 1, rows.allSatisfy({ $0.count > 1 }) else { return nil }
            return .init(lists: [list(name, rows.compactMap { tune($0[0], $0[1]) })].compactMap { $0 })
        }
        let album = column(["albumname", "album"]), length = column(["trackdurationms", "durationms", "duration", "time", "totaltime"]), playlist = column(["playlistname", "playlist"]), key = column(["trackuri", "spotifyuri", "uri"])
        var lists: [(name: String, tunes: [Tune])] = []
        for row in rows.dropFirst() {
            func cell(_ n: Int?) -> String? { n.flatMap { $0 < row.count && !row[$0].isEmpty ? row[$0] : nil } }
            guard let song = tune(cell(title), cell(artist), album: cell(album), seconds: cell(length).flatMap(seconds), key: cell(key)) else { continue }
            let home = cell(playlist) ?? name
            if let i = lists.lastIndex(where: { $0.name == home }) { lists[i].tunes.append(song) } else { lists.append((home, [song])) }
        }
        return .init(lists: lists.map { .init(id: $0.name, name: $0.name, tunes: $0.tunes, isLiked: ["liked", "liked songs", "favorite songs", "favourite songs"].contains($0.name.lowercased())) })
    }

    /// "215", "215000" (milliseconds) and "3:35".
    static func seconds(_ text: String) -> Double? {
        if text.contains(":") { return text.split(separator: ":").reduce(0) { $0 * 60 + (Double($1) ?? 0) } }
        return Double(text).map { $0 > 10000 ? $0 / 1000 : $0 }
    }

    // MARK: Lines

    private static func m3u(_ text: String) -> [Tune] {
        var found: [Tune] = [], about: (seconds: Double?, name: String)?
        for line in text.components(separatedBy: .newlines).map({ $0.trimmingCharacters(in: .whitespaces) }) where !line.isEmpty {
            if line.hasPrefix("#EXTINF:") {
                let rest = line.dropFirst(8), parts = rest.split(separator: ",", maxSplits: 1)
                about = (Double(parts.first.map { $0.prefix { $0.isNumber } } ?? ""), parts.count > 1 ? String(parts[1]) : "")
            } else if !line.hasPrefix("#") {
                let file = name(of: line.removingPercentEncoding ?? line), shown = about?.name.isEmpty == false ? about!.name : file
                if var song = song(shown) { song.duration = about?.seconds.flatMap { $0 > 0 ? $0 : nil }; found.append(song) }
                about = nil
            }
        }
        return found
    }

    /// "Artist - Title", with or without a number in front.
    private static func song(_ line: String) -> Tune? {
        let plain = line.replacingOccurrences(of: #"^\s*(\d{1,4}[.):]\s*|\d{1,3}\s+-\s+|[•*–-]\s+)"#, with: "", options: .regularExpression).trimmingCharacters(in: .whitespaces)
        for mark in [" - ", " – ", " — ", "\t"] {
            if let cut = plain.range(of: mark) { return tune(String(plain[cut.upperBound...]), String(plain[..<cut.lowerBound])) }
        }
        if let cut = plain.range(of: " by ", options: .backwards) { return tune(String(plain[..<cut.lowerBound]), String(plain[cut.upperBound...])) }
        return tune(plain, nil)
    }

    private static func lines(_ text: String) -> (tunes: [Tune], links: [String]) {
        let all = text.components(separatedBy: .newlines).map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
        let links = all.filter { $0.hasPrefix("http") }
        // Prose isn't a list of songs.
        guard links.count * 2 < all.count, all.count <= 20000 else { return ([], links) }
        return (all.filter { !$0.hasPrefix("http") && $0.count < 200 }.compactMap(song), links)
    }

    private final class XSPF: NSObject, XMLParserDelegate {
        private var found: [Tune] = [], row: [String: String] = [:], text = ""
        static func read(_ data: Data) -> [Tune] {
            let reader = XSPF(), parser = XMLParser(data: data)
            parser.delegate = reader
            parser.parse()
            return reader.found
        }
        func parser(_ parser: XMLParser, didStartElement name: String, namespaceURI: String?, qualifiedName: String?, attributes: [String: String] = [:]) { text = ""; if name == "track" { row = [:] } }
        func parser(_ parser: XMLParser, foundCharacters string: String) { text += string }
        func parser(_ parser: XMLParser, didEndElement name: String, namespaceURI: String?, qualifiedName: String?) {
            if name == "track" { if let song = ListReader.tune(row["title"], row["creator"], album: row["album"], seconds: row["duration"].flatMap(ListReader.seconds)) { found.append(song) } } else { row[name] = text }
        }
    }
}

extension Haul {
    /// Somebody else counted the plays, but only knows when the last one was. The others are spread over the weeks before.
    static func listens(of tune: Tune, plays: Int, last: Date) -> [Taste.Listen] {
        (0..<min(plays, 4)).map { .init(tune: tune, date: last.addingTimeInterval(-Double($0) * 86400 * 9), share: 1, skipped: false, automatic: false) }
    }

    /// The songs that were played most, when there's a history to tell.
    func favourites(_ name: String, count: Int = 100) -> List? {
        var plays: [String: (tune: Tune, count: Int)] = [:]
        for one in listens where one.share >= 0.8 { let key = Taste.song(one.tune); plays[key] = (one.tune, (plays[key]?.count ?? 0) + 1) }
        let best = plays.filter { $0.value.count > 2 }.sorted { ($0.value.count, $1.key) > ($1.value.count, $0.key) }.prefix(count).map(\.value.tune)
        return best.count < 10 ? nil : .init(id: "most played " + name, name: name, tunes: Array(best))
    }
}

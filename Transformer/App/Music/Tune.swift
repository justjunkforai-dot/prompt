import Foundation

/// Anything in the music part: something to play, or something to open.
struct Tune: Codable, Hashable, Identifiable {
    var kind: String  // song, video, station, artist, album, playlist, mood, releases
    var source: String  // youtube, soundcloud, radio, link, match (known by name only), file (the user's own)
    var key: String
    var title: String
    var artist: String?
    var artistId: String?
    var album: String?
    var albumId: String?
    var art: String?
    var duration: Double?
    var detail: String?
    var url: String?
    var explicit: Bool?
    var number: Int?
    /// The music video of a song, or the song of a music video.
    var twin: String?
    var params: String?
    /// Which one it is, on a page with several.
    var part: String?

    enum CodingKeys: String, CodingKey {
        case kind, source, key = "id", title, artist, artistId, album, albumId, art, duration, detail, url, explicit, number, twin, params, part
    }

    var id: String { source + ":" + key }
    var plays: Bool { ["song", "video", "station"].contains(kind) }
    var isLive: Bool { kind == "station" }

    var line: String {
        let parts = plays ? [artist, album] : [detail ?? artist]
        return parts.compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · ")
    }

    /// A page to share.
    var page: URL? {
        guard source == "youtube" else { return url.flatMap { URL(string: $0) } }
        switch kind {
        case "song", "video": return URL(string: "https://music.youtube.com/watch?v=" + key)
        case "album": return URL(string: "https://music.youtube.com/browse/" + key)
        case "artist": return URL(string: "https://music.youtube.com/channel/" + key)
        case "playlist": return URL(string: "https://music.youtube.com/playlist?list=" + key)
        default: return nil
        }
    }

    /// The cover, in about the size it will be shown at.
    func cover(_ points: Double) -> URL? {
        guard var art else { return nil }
        let pixels = Int(points * 3)
        if let size = art.range(of: #"=w\d+-h\d+"#, options: .regularExpression) { art.replaceSubrange(size, with: "=w\(pixels)-h\(pixels)") }
        if art.contains("sndcdn.com"), points > 60 { art = art.replacingOccurrences(of: "-large.", with: "-t500x500.") }
        if art.contains("i.ytimg.com/vi/"), points > 60 { art = art.replacingOccurrences(of: "/mqdefault.jpg", with: "/hq720.jpg") }
        return URL(string: art)
    }
    /// YouTube has a still picture of everything it plays. That's shown when the cover can't be had.
    func stills(_ points: Double) -> [URL] {
        guard source == "youtube", kind == "song" || kind == "video" else { return [] }
        return (points > 60 ? ["hq720", "mqdefault"] : ["mqdefault"]).compactMap { URL(string: "https://i.ytimg.com/vi/\(key)/\($0).jpg") }
    }

    var artistPage: Tune? { artistId.map { Tune(kind: "artist", source: "youtube", key: $0, title: artist ?? "") } }
    var albumPage: Tune? { albumId.map { Tune(kind: "album", source: "youtube", key: $0, title: album ?? "", art: art) } }

    static func file(_ url: URL) -> Tune {
        let path = url.standardizedFileURL.path, home = Paths.documents.standardizedFileURL.path + "/"
        return Tune(kind: "song", source: "file", key: path.hasPrefix(home) ? String(path.dropFirst(home.count)) : path, title: Paths.stem(url.lastPathComponent))
    }

    /// Where one of the user's own files is. The app's folder moves with every update, so only the end of the path is remembered.
    var fileURL: URL? {
        guard source == "file" else { return nil }
        return key.hasPrefix("/") ? URL(fileURLWithPath: key) : Paths.documents.appendingPathComponent(key)
    }
}

struct Shelf: Codable, Identifiable {
    var title: String
    var items: [Tune]
    var more: Tune?
    var id: String { title + (items.first?.id ?? "") }
}

struct MusicPage: Codable {
    var title: String?
    var artist: String?
    var artistId: String?
    var detail: String?
    var art: String?
    var about: String?
    var radio: String?
    var shelves: [Shelf]
    var songs: [Tune] { shelves.first?.items.filter(\.plays) ?? [] }
}

struct Lyrics: Codable {
    struct Line: Codable { var time: Double?; var text: String }
    var lines: [Line]
    var timed: Bool
    var from: String?
}

/// What a song is saved as.
enum SongFormat: String, CaseIterable, Identifiable {
    case original, mp3, m4a, mp4
    var id: String { rawValue }
    var name: String { self == .original ? "Original quality" : self == .mp4 ? "MP4 video" : rawValue.uppercased() }
    var about: String {
        switch self {
        case .original: return "Exactly what the site has, untouched"
        case .mp3: return "320 kbps, plays on everything"
        case .m4a: return "AAC, best for Apple devices"
        case .mp4: return "The music video"
        }
    }
    var symbol: String { self == .original ? "waveform" : self == .mp4 ? "film" : "music.note" }
}

enum SoundQuality: String, CaseIterable, Identifiable {
    case original, quick, small
    var id: String { rawValue }
    var name: String { self == .original ? "Original" : self == .quick ? "Fast start" : "Data saver" }
    var about: String {
        switch self {
        case .original: return "The best version the site has, exactly as it is. A song you tap starts at once in the best version iPhones can play right away; the ones after it are the original."
        case .quick: return "The best version that can start right away. Usually AAC, a little below the original."
        case .small: return "A small version for slow or expensive connections."
        }
    }
    static var isMobile = false
    static var chosen: SoundQuality {
        if isMobile, let choice = UserDefaults.standard.string(forKey: "mobile-quality").flatMap(SoundQuality.init) { return choice }
        return UserDefaults.standard.string(forKey: "sound-quality").flatMap(SoundQuality.init) ?? .original
    }
}

/// The Swift end of Downloader/music.py.
enum Music {
    /// A song that can be played now.
    struct Ready: Codable {
        var item: Tune
        var url: String?
        /// The sound, when it comes apart from the picture.
        var sound: String?
        /// A plainer version of a video, for when picture and sound can't be put together.
        var spare: String?
        var headers: [String: String]?
        var file: String?
        var format: String?
        var length: Double?
        var live: Bool?
        /// In LUFS, once it was measured.
        var loudness: Double?
    }

    static func words(_ text: String) async throws -> [String] {
        struct Result: Decodable { var words: [String] }
        return try await ask(Result.self, "suggest", ["text": text], slot: 6).words
    }
    static func search(_ text: String, _ filter: String) async throws -> MusicPage { try await ask(MusicPage.self, "search", ["text": text, "filter": filter], slot: 13) }
    static func home() async throws -> MusicPage { try await ask(MusicPage.self, "home", [:], slot: 14) }
    /// Pages that were open before are shown again when the site can't be reached.
    static func open(_ tune: Tune) async throws -> MusicPage {
        let name = tune.id + (tune.params ?? "")
        do {
            let page = try await ask(MusicPage.self, "open", ["item": try plain(tune)], slot: 2)
            if tune.kind == "album" || tune.kind == "playlist" { Beside.write(page, "pages", name) }
            return page
        } catch {
            if error is CancellationError { throw error }
            guard let kept = Beside.read(MusicPage.self, "pages", name) else { throw error }
            return kept
        }
    }
    static func link(_ url: String) async throws -> MusicPage { try await ask(MusicPage.self, "link", ["url": url], slot: 2) }

    struct Match: Decodable { var sure: Bool; var items: [Tune]; var failed: Bool? }
    /// What names from another app stand for, one answer for each.
    static func match(_ names: [Tune]) async throws -> [Match] {
        struct Result: Decodable { var found: [Match] }
        return try await ask(Result.self, "match", ["items": try names.map(plain)], slot: 11).found
    }

    static func lyrics(_ tune: Tune) async throws -> Lyrics {
        if let kept = Beside.read(Lyrics.self, "lyrics", tune.id) { return kept }
        let found = try await ask(Lyrics.self, "lyrics", ["item": try plain(tune)], slot: 5)
        if !found.lines.isEmpty { Beside.write(found, "lyrics", tune.id) }
        return found
    }

    static func next(_ tune: Tune) async throws -> [Tune] {
        struct Result: Decodable { var items: [Tune] }
        return try await ask(Result.self, "next", ["item": try plain(tune)], slot: 5).items
    }

    /// Songs whose address stopped working while they played. The next one comes another way.
    @MainActor static var stopped = Set<String>()

    struct Checkup: Decodable {
        struct Step: Decodable {
            var way: String, seconds: Double?, format: String?, begins: Double?, rest: Double?, error: String?
            enum CodingKeys: String, CodingKey { case way, seconds, format, begins, rest = "goes on", error }
        }
        var steps: [Step], signed: Bool, engine: String, title: String?

        var told: String {
            let names = ["quick": "Quick way", "member": "Quick, with your account", "account": "Slow, with your account"]
            let parts = steps.map { step -> String in
                let sound = [step.begins.map { "first sound after \($0) s" }, step.rest.map { "the rest after \($0) s" }].compactMap { $0 }.joined(separator: ", ")
                return ["\(names[step.way] ?? "Slow way"): \(step.seconds ?? 0) s", step.format, sound.isEmpty ? nil : sound, step.error.map { "Didn't work: \($0)" }].compactMap { $0 }.joined(separator: "\n")
            }
            return ([signed ? "Signed in to YouTube." : "Not signed in to YouTube.", title.map { "Tested with “\($0)”." }].compactMap { $0 } + parts + ["Engine \(engine)"]).joined(separator: "\n\n")
        }
    }
    /// Tries every way to a song, and how long each takes.
    static func checkup(_ tune: Tune?) async throws -> Checkup {
        var argument = try await Downloader.signIns(slot: 12)
        if let tune { argument["item"] = try plain(tune) }
        return try await ask(Checkup.self, "checkup", argument, slot: 12)
    }

    /// `ahead`: for the song after the one that plays. `whole`: fetch it all first, for sites that cut streams off.
    @MainActor static func prepare(_ tune: Tune, _ quality: SoundQuality, into folder: URL, ahead: Bool, whole: Bool = false, tap: Bool = false) async throws -> Ready {
        let slot = ahead ? 7 : 3
        // Opus has to be here from beginning to end before an iPhone plays it. Whoever tapped a song doesn't wait for that, unless they want to.
        let now = !ahead && !UserDefaults.standard.bool(forKey: "patient-original")
        var argument: [String: Any] = ["item": try plain(tune), "quality": quality.rawValue, "folder": folder.path, "whole": whole, "tap": tap, "now": now]
        if stopped.remove(tune.id) != nil { argument["again"] = true }
        argument.merge(try await Downloader.signIns(slot: slot)) { $1 }
        return try await ask(Ready.self, ahead ? "ahead" : "prepare", argument, slot: slot)
    }

    /// Fetches a whole song for later.
    static func stock(_ tune: Tune, into folder: URL) async throws -> Ready {
        var argument: [String: Any] = ["item": try plain(tune), "quality": SoundQuality.original.rawValue, "folder": folder.path, "whole": true, "tap": false]
        argument.merge(try await Downloader.signIns(slot: 10)) { $1 }
        let ready = try await ask(Ready.self, "stock", argument, slot: 10)
        guard ready.file != nil else { throw AppError.message("This one can't be kept.") }
        return ready
    }

    static func watch(_ tune: Tune, small: Bool) async throws -> Ready {
        var argument: [String: Any] = ["item": try plain(tune), "small": small]
        argument.merge(try await Downloader.signIns(slot: 3)) { $1 }
        return try await ask(Ready.self, "watch", argument, slot: 3)
    }

    static func local(_ file: URL, codec: String, into folder: URL) async throws -> URL {
        struct Result: Decodable { var file: String }
        return URL(fileURLWithPath: try await ask(Result.self, "local", ["path": file.path, "codec": codec, "folder": folder.path], slot: 3).file)
    }

    struct Kept: Decodable { var file: String; var format: String?; var item: Tune }
    /// `format`: original, mp3, m4a or mp4. `height` is for mp4: 0 is the best that plays everywhere, -1 the largest there is.
    static func keep(_ tune: Tune, format: String, height: Int, numbered: Bool, into folder: URL) async throws -> Kept {
        var argument: [String: Any] = ["item": try plain(tune), "format": format, "height": height, "numbered": numbered, "folder": folder.path]
        argument.merge(try await Downloader.signIns(slot: 4)) { $1 }
        return try await ask(Kept.self, "keep", argument, slot: 4)
    }

    private static func plain(_ tune: Tune) throws -> Any { try JSONSerialization.jsonObject(with: JSONEncoder().encode(tune)) }

    static func ask<T: Decodable>(_ type: T.Type, _ name: String, _ argument: [String: Any], slot: Int) async throws -> T {
        // Only the phone's own files work without a connection.
        if name != "local", await Offline.shared.isOn {
            throw await Downloader.Problem(message: Offline.shared.isChosen ? "Offline mode is on, so only what's on this iPhone plays." : "You're offline. Songs that are on this iPhone still play.")
        }
        var argument = argument
        argument["country"] = Locale.current.region?.identifier ?? ""
        let data = try await Downloader.call("music-" + name, argument, slot: slot)
        try Downloader.check(data)
        try Task.checkCancellation()
        return try JSONDecoder().decode(type, from: data)
    }
}

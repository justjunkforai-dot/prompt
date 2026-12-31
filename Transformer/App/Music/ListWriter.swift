import Foundation

/// Playlists as files and as text, for other apps and other people. `ListReader` reads all of them.
enum ListWriter {
    enum Kind: String { case m3u8, json }

    /// The file is called like the playlist, because some players only show that.
    static func file(_ name: String, _ tunes: [Tune], as kind: Kind) throws -> URL {
        let bad = CharacterSet(charactersIn: "/\\:?%*|\"<>").union(.controlCharacters)
        let clean = name.components(separatedBy: bad).map { $0.trimmingCharacters(in: CharacterSet(charactersIn: ". ")) }.filter { !$0.isEmpty }.joined(separator: " ")
        let title = clean.isEmpty ? "Playlist" : String(clean.prefix(80))
        let url = try Paths.temporary().appendingPathComponent(title + (kind == .json ? mark : "") + "." + kind.rawValue)
        try (kind == .json ? json(name, tunes) : Data(m3u8(name, tunes).utf8)).write(to: url)
        return url
    }
    /// By this the app knows its own playlists when they're opened with it.
    static let mark = " - Transformer playlist"

    static func m3u8(_ name: String, _ tunes: [Tune]) -> String {
        var lines = ["#EXTM3U", "#PLAYLIST:" + flat(name)]
        for tune in tunes {
            let length = tune.isLive ? -1 : Int((tune.duration ?? -1).rounded())
            lines.append("#EXTINF:\(length),\(line(tune))")
            // Every song needs an address, also one that has none.
            lines.append(tune.page?.absoluteString ?? named(tune.fileURL?.lastPathComponent ?? line(tune)))
        }
        return lines.joined(separator: "\n") + "\n"
    }

    static func json(_ name: String, _ tunes: [Tune]) throws -> Data {
        struct List: Encodable { var name: String; var tracks: [Tune] }
        let maker = JSONEncoder()
        maker.outputFormatting = [.prettyPrinted, .withoutEscapingSlashes]
        // Files stay on this phone, so what's in the list is their name.
        return try maker.encode(List(name: name, tracks: tunes.map { tune in
            tune.source == "file" ? ListReader.tune(tune.title, tune.artist, album: tune.album, seconds: tune.duration) ?? tune : tune
        }))
    }

    /// Line by line, to paste into a message.
    static func text(_ tunes: [Tune]) -> String { tunes.map(line).joined(separator: "\n") }

    private static func line(_ tune: Tune) -> String { flat([tune.artist, tune.title].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " - ")) }
    private static func flat(_ text: String) -> String { text.components(separatedBy: .newlines).joined(separator: " ") }
    private static func named(_ text: String) -> String { text.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? text }
}

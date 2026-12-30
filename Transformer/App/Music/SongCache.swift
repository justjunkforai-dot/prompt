import CryptoKit
import Foundation

/// Songs that were fetched to be played. The oldest go when there's no more room.
enum SongCache {
    private struct Note: Codable { var ready: Music.Ready; var date: Date; var tune: Tune? }
    private static let home = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("songs", isDirectory: true)

    /// Megabytes.
    static var limit: Int { UserDefaults.standard.object(forKey: "song-cache") as? Int ?? 1000 }

    static func folder(_ name: String) -> URL {
        let hash = SHA256.hash(data: Data(name.utf8)).prefix(12).map { String(format: "%02x", $0) }.joined()
        return home.appendingPathComponent(hash, isDirectory: true)
    }
    static func folder(_ tune: Tune, _ quality: SoundQuality) -> URL { folder(tune.id + "|" + quality.rawValue) }

    static func find(_ tune: Tune, _ quality: SoundQuality) -> Music.Ready? {
        let folder = folder(tune, quality)
        guard let data = try? Data(contentsOf: folder.appendingPathComponent("ready.json")), var note = try? JSONDecoder().decode(Note.self, from: data) else { return nil }
        if let file = note.ready.file {
            // Only the name counts: the app's folder moves with every update.
            let url = folder.appendingPathComponent((file as NSString).lastPathComponent)
            guard FileManager.default.fileExists(atPath: url.path) else { return nil }
            note.ready.file = url.path
            try? FileManager.default.setAttributes([.modificationDate: Date()], ofItemAtPath: folder.path)
            return note.ready
        }
        // Addresses stop working after some hours.
        return Date().timeIntervalSince(note.date) < 3600 * 2 ? note.ready : nil
    }

    /// An imported name became a real song: its file goes where that song is looked for from now on.
    static func claim(_ ready: Music.Ready, from name: Tune, _ quality: SoundQuality) -> Music.Ready {
        let old = folder(name, quality), new = folder(ready.item, quality)
        guard name.source == "match", old != new, let file = ready.file, file.hasPrefix(old.path) else { return ready }
        // Maybe it was played before under its real name.
        if let kept = find(ready.item, quality), kept.file != nil { try? FileManager.default.removeItem(at: old); return kept }
        try? FileManager.default.removeItem(at: new)
        guard (try? FileManager.default.moveItem(at: old, to: new)) != nil else { return ready }
        var ready = ready
        ready.file = new.appendingPathComponent((file as NSString).lastPathComponent).path
        return ready
    }

    static func remember(_ ready: Music.Ready, as asked: Tune, _ quality: SoundQuality) {
        let tune = asked.source == "match" ? ready.item : asked
        guard ready.live != true, let data = try? JSONEncoder().encode(Note(ready: ready, date: Date(), tune: tune)) else { return }
        for name in Set([asked.id, ready.item.id]) {
            // The file is only in the folder it was fetched into.
            let folder = folder(name + "|" + quality.rawValue)
            if let file = ready.file, !file.hasPrefix(folder.path) { continue }
            try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            try? data.write(to: folder.appendingPathComponent("ready.json"), options: .completeFileProtectionUntilFirstUserAuthentication)
        }
    }

    /// Songs that are here from beginning to end, the latest first.
    static func songs() -> [Tune] {
        var have = Set<String>()
        return all().sorted { $0.date > $1.date }.compactMap { folder in
            guard let data = try? Data(contentsOf: folder.url.appendingPathComponent("ready.json")), let note = try? JSONDecoder().decode(Note.self, from: data), let file = note.ready.file,
                  FileManager.default.fileExists(atPath: folder.url.appendingPathComponent((file as NSString).lastPathComponent).path) else { return nil }
            // Under the name it was asked for, because that's how it's found again; with what the site knows about it.
            var tune = note.ready.item
            if let asked = note.tune { tune.key = asked.key; tune.source = asked.source }
            return tune.source != "file" && have.insert(tune.id).inserted ? tune : nil
        }
    }

    static func forget(_ tune: Tune, _ quality: SoundQuality) { try? FileManager.default.removeItem(at: folder(tune, quality)) }

    private static func all() -> [(url: URL, size: Int, date: Date)] {
        let fm = FileManager.default
        return ((try? fm.contentsOfDirectory(at: home, includingPropertiesForKeys: [.contentModificationDateKey])) ?? []).map { folder in
            let files = (try? fm.contentsOfDirectory(at: folder, includingPropertiesForKeys: [.fileSizeKey])) ?? []
            return (folder, files.reduce(0) { $0 + ((try? $1.resourceValues(forKeys: [.fileSizeKey]))?.fileSize ?? 0) }, (try? folder.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate ?? .distantPast)
        }
    }
    static var size: Int { all().reduce(0) { $0 + $1.size } }

    /// `keeping`: folders of what's playing now or next.
    static func prune(keeping: [URL] = []) {
        var folders = all().sorted { $0.date > $1.date }, room = limit << 20
        let safe = Set(keeping.map(\.lastPathComponent))
        folders.removeAll { safe.contains($0.url.lastPathComponent) }
        for folder in folders {
            room -= folder.size
            if room < 0 { try? FileManager.default.removeItem(at: folder.url) }
        }
    }
    static func clear() { try? FileManager.default.removeItem(at: home) }
}

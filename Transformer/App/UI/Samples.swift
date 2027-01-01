#if DEBUG
import UIKit

/// Fills the app with a few files for the screen tests. Not part of the installable app.
enum Samples {
    /// A plain note as a WAV file.
    static func tone(seconds: Double, pitch: Double) -> Data {
        let rate = 22050, count = Int(seconds * Double(rate))
        var data = Data("RIFF".utf8)
        func add<T: FixedWidthInteger>(_ value: T) { withUnsafeBytes(of: value.littleEndian) { data.append(contentsOf: $0) } }
        add(UInt32(36 + count * 2)); data += Data("WAVEfmt ".utf8)
        add(UInt32(16)); add(UInt16(1)); add(UInt16(1)); add(UInt32(rate)); add(UInt32(rate * 2)); add(UInt16(2)); add(UInt16(16))
        data += Data("data".utf8); add(UInt32(count * 2))
        for n in 0..<count { add(Int16(sin(Double(n) * 2 * .pi * pitch / Double(rate)) * 6000)) }
        return data
    }

    /// Drums, a bass and a chord, in verses and choruses, so that there's something that moves and can be felt.
    static func song(bars count: Int, pitch: Double) -> Data {
        let rate = 22050.0, long = Int(rate * 2), seconds = Double(count) * 2
        var noise: UInt32 = 5
        /// One bar of two seconds, which is repeated.
        func bar(kick: Double, clap: Double, hat: Double, chord: Double) -> Data {
            var data = Data(capacity: long * 2)
            for n in 0..<long {
                let t = Double(n) / rate, beat = t.truncatingRemainder(dividingBy: 0.5), half = t.truncatingRemainder(dividingBy: 0.25), back = (t + 0.5).truncatingRemainder(dividingBy: 1)
                noise = noise &* 1_664_525 &+ 1_013_904_223
                let hiss = Double(noise >> 16) / 32768 - 1
                var value = kick * sin(2 * .pi * (52 * beat + 2.2 * (1 - exp(-beat * 30)))) * exp(-beat * 9)
                value += clap * hiss * exp(-back * 22) + hat * hiss * exp(-half * 70)
                let swell = 0.7 + 0.3 * sin(t * .pi)
                value += chord * swell * (sin(2 * .pi * pitch * t) + 0.7 * sin(2 * .pi * pitch * 1.25 * t) + 0.6 * sin(2 * .pi * pitch * 1.5 * t))
                let small = Int16(max(-1, min(1, value)) * 30000)
                withUnsafeBytes(of: small.littleEndian) { data.append(contentsOf: $0) }
            }
            return data
        }
        let quiet = bar(kick: 0, clap: 0, hat: 0.03, chord: 0.07), verse = bar(kick: 0.42, clap: 0, hat: 0.07, chord: 0.06), more = bar(kick: 0.5, clap: 0.16, hat: 0.1, chord: 0.09), chorus = bar(kick: 0.62, clap: 0.26, hat: 0.13, chord: 0.12)
        // The head of a plain note that's just as long, up to where the sound starts.
        var data = tone(seconds: 0, pitch: pitch)
        let size = Int(seconds * rate) * 2
        for (place, value) in [(4, UInt32(36 + size)), (40, UInt32(size))] { withUnsafeBytes(of: value.littleEndian) { data.replaceSubrange(place..<(place + 4), with: $0) } }
        for n in 0..<count {
            switch n % 25 {
            case 0..<2: data += quiet
            case 2..<9: data += verse
            case 9..<12: data += more
            case 12..<20: data += chorus
            case 20..<22: data += quiet
            default: data += more
            }
        }
        return data
    }

    /// Words for a song that doesn't exist, with a break in the middle.
    private static var lyrics: Lyrics {
        let lines: [(Double, String)] = [(5.5, "Lights are coming home tonight"), (8.5, "Over water, soft and slow"), (11.5, "Every window holds a fire"), (14.5, "Every fire wants to know"), (17.5, ""),
                                         (23, "Will you stay until the morning"), (26, "When the harbour turns to gold?"), (29, "I will keep the engine running"), (32, "I will keep you from the cold"), (36, "Lights are coming home")]
        return Lyrics(lines: lines.map { .init(time: $0.0, text: $0.1) }, timed: true, from: "the samples")
    }

    /// Stands in for a music library, which the simulator doesn't have.
    static var library: Haul {
        func songs(_ text: String) -> [Tune] {
            text.components(separatedBy: "; ").compactMap { line in let parts = line.components(separatedBy: " - "); return ListReader.tune(parts[1], parts[0]) }
        }
        let night = songs("The Weeknd - Blinding Lights; Daft Punk - Instant Crush; Kavinsky - Nightcall; M83 - Midnight City; Tame Impala - The Less I Know the Better; Arctic Monkeys - Do I Wanna Know?; Frank Ocean - Nights; Joji - Glimpse of Us")
        let gym = songs("Eminem - Till I Collapse; Kanye West - POWER; Survivor - Eye of the Tiger; Travis Scott - SICKO MODE; The Prodigy - Breathe; Rage Against the Machine - Killing in the Name")
        let liked = songs("Queen - Don't Stop Me Now; Adele - Hello; A.R. Rahman - Jai Ho; Coldplay - Viva la Vida; Billie Eilish - BIRDS OF A FEATHER")
        var haul = Haul()
        haul.lists = [.init(id: "sample 1", name: "Late night drive", tunes: night), .init(id: "sample 2", name: "Gym", tunes: gym), .init(id: "sample 3", name: "Favourite Songs", tunes: liked, isLiked: true),
                      .init(id: "sample library", name: "Library songs", tunes: night + gym + liked, isWanted: false, note: "Every song in your library")]
        haul.listens = liked.enumerated().map { .init(tune: $1, date: Date().addingTimeInterval(-86400 * Double($0 + 1)), share: 1, skipped: false, automatic: false) }
        return haul
    }

    /// Three covers, drawn here.
    private static func cover(_ n: Int) -> UIImage {
        let side = 900.0, looks: [[UIColor]] = [
            [UIColor(red: 0.99, green: 0.55, blue: 0.30, alpha: 1), UIColor(red: 0.86, green: 0.22, blue: 0.42, alpha: 1), UIColor(red: 1, green: 0.86, blue: 0.55, alpha: 1)],
            [UIColor(red: 0.05, green: 0.36, blue: 0.52, alpha: 1), UIColor(red: 0.02, green: 0.13, blue: 0.27, alpha: 1), UIColor(red: 0.30, green: 0.86, blue: 0.80, alpha: 1)],
            [UIColor(red: 0.36, green: 0.13, blue: 0.60, alpha: 1), UIColor(red: 0.08, green: 0.04, blue: 0.20, alpha: 1), UIColor(red: 0.98, green: 0.36, blue: 0.66, alpha: 1)]]
        let look = looks[n]
        return UIGraphicsImageRenderer(size: CGSize(width: side, height: side)).image { c in
            let context = c.cgContext, colors = [look[0], look[1]].map(\.cgColor) as CFArray
            context.drawLinearGradient(CGGradient(colorsSpace: nil, colors: colors, locations: nil)!, start: .zero, end: CGPoint(x: side * 0.4, y: side), options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])
            look[2].setFill()
            switch n {
            case 0: context.fillEllipse(in: CGRect(x: 250, y: 330, width: 400, height: 400))
            case 1:
                for row in 0..<7 {
                    let y = 430 + Double(row) * 68, wave = UIBezierPath()
                    wave.move(to: CGPoint(x: 0, y: y))
                    for x in stride(from: 0.0, through: side, by: 10) { wave.addLine(to: CGPoint(x: x, y: y + sin(x / 90 + Double(row) * 0.9) * 26)) }
                    wave.lineWidth = 14
                    look[2].withAlphaComponent(1 - Double(row) * 0.12).setStroke()
                    wave.stroke()
                }
            default:
                for line in 0..<9 { UIBezierPath(roundedRect: CGRect(x: 60 + Double(line * line) * 5, y: 150 + Double(line) * 70, width: 900, height: 26), cornerRadius: 13).fill(with: .normal, alpha: 1 - Double(line) * 0.09) }
            }
        }
    }

    /// Tells the test script when the app is stuck, so that it can look where.
    private static func watchForHangs() {
        let folder = URL(fileURLWithPath: "/tmp/results")
        guard FileManager.default.fileExists(atPath: folder.path) else { return }
        Thread.detachNewThread {
            while true {
                Thread.sleep(forTimeInterval: 1)
                let answered = DispatchSemaphore(value: 0)
                DispatchQueue.main.async { answered.signal() }
                if answered.wait(timeout: .now() + 6) == .timedOut {
                    try? Data("\(ProcessInfo.processInfo.processIdentifier)".utf8).write(to: folder.appendingPathComponent("hang"))
                    answered.wait()
                }
            }
        }
    }

    /// Mixes and new songs without internet and without having listened for weeks.
    @MainActor private static func mixes() {
        let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        let songs = LocalMusic.known.values.sorted { $0.title < $1.title }
        func turned(_ n: Int) -> [Tune] { Array(songs[n...] + songs[..<n]) }
        var page = ForYou.Page(), memory = Fresh.Memory()
        page.mixes = [Mix(id: "daily-1", title: "Daily Mix 1", detail: "Paper Boats and more", tunes: turned(1)), Mix(id: "daily-2", title: "Daily Mix 2", detail: "Mila Storm and more", tunes: turned(0))]
        page.weekly = Mix(id: "weekly", title: "Discover Weekly", detail: "New to you", tunes: turned(2))
        memory.songs = turned(1).map { Fresh.Arrival(tune: $0, date: Date()) }
        memory.checked = Date()
        try? JSONEncoder().encode(page).write(to: support.appendingPathComponent("for-you.json"))
        try? JSONEncoder().encode(memory).write(to: support.appendingPathComponent("fresh.json"))
    }

    /// Some weeks of listening, to look back at.
    @MainActor private static func history() {
        let mine = LocalMusic.known.values.sorted { $0.title < $1.title }
        let others = [("Low Tide", "Mila Storm", "Salt"), ("Glasshouse", "Paper Boats", "First Songs"), ("Second Floor", "Ada Quinn", "Rooms"), ("Copper Wire", "Ada Quinn", "Rooms"), ("Slow Train", "The Lanterns", "Night Maps")].map { title, artist, album in
            Tune(kind: "song", source: "match", key: title, title: title, artist: artist, album: album, duration: 210)
        }
        let songs = mine + others, calendar = Calendar.current, today = calendar.startOfDay(for: Date())
        var taste = Taste()
        for day in 1...60 where day % 11 != 8 {
            guard let date = calendar.date(byAdding: .day, value: -day, to: today) else { continue }
            for n in 0..<(9 + day % 4) {
                let song = songs[(n * n + day) % songs.count], time = date.addingTimeInterval(3600 * Double(n % 4 == 0 ? 8 : 20) + Double(n) * 220)
                taste.listens.append(.init(tune: song, date: time, share: n % 5 == 4 ? 0.1 : 1, skipped: n % 5 == 4, automatic: false))
            }
        }
        taste.listens.sort { $0.date < $1.date }
        let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? JSONEncoder().encode(taste).write(to: support.appendingPathComponent("taste.json"))
    }

    /// A PDF with three pages, and a video that arrives a moment later.
    @MainActor private static func tools(_ home: URL) {
        let page = CGRect(x: 0, y: 0, width: 420, height: 595)
        try? UIGraphicsPDFRenderer(bounds: page).writePDF(to: home.appendingPathComponent("Booklet.pdf")) { c in
            for (n, title) in ["Travel plan", "Day one", "Day two"].enumerated() {
                c.beginPage()
                (title as NSString).draw(at: CGPoint(x: 40, y: 48), withAttributes: [.font: UIFont.boldSystemFont(ofSize: 34)])
                UIColor(white: 0.85, alpha: 1).setFill()
                for line in 0..<(6 + n * 4) { UIBezierPath(roundedRect: CGRect(x: 40, y: 120 + line * 26, width: 340 - line % 3 * 60, height: 10), cornerRadius: 5).fill() }
            }
        }
        Task {
            guard let clip = try? Paths.temporary().appendingPathComponent("Clip.mp4") else { return }
            try? await Media.ffmpeg(["-filter_complex", "testsrc=s=640x360:d=8[v];sine=d=8[a]", "-map", "[v]", "-map", "[a]", "-c:v", "mpeg4", "-b:v", "2M", "-pix_fmt", "yuv420p", "-c:a", "aac", clip.path])
            try? FileManager.default.moveItem(at: clip, to: home.appendingPathComponent("Clip.mp4"))
            Offline.shared.library?.version += 1
        }
    }

    @MainActor static func prepareIfAsked() {
        let arguments = ProcessInfo.processInfo.arguments
        guard arguments.contains("-samples") || arguments.contains("-empty") else { return }
        watchForHangs()
        let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        for name in ["music.json", "queue.json", "taste.json", "for-you.json", "fresh.json", "transfer.json"] { try? FileManager.default.removeItem(at: support.appendingPathComponent(name)) }
        try? FileManager.default.removeItem(at: WidgetFeed.file)
        Equalizer.shared.sings = false
        UserDefaults.standard.set(true, forKey: "cover-hint")
        FrameLog.shared.begin()
        for name in ["music-part", "autoplay", "flow-mood", "even-loudness", "crossfade", "kept-lists", "fresh-news", "transfer-sync", "offline-mode", "smart-downloads", "removed-downloads", "sound-quality", "equalizer", "vinyl", "always-120", "frame-meter", "haptics", "haptics-part", "haptics-strength", "haptics-shift", "haptics-system", "pinned-files", "files-grid"] { UserDefaults.standard.removeObject(forKey: name) }
        let fm = FileManager.default, home = Paths.documents
        for url in (try? fm.contentsOfDirectory(at: home, includingPropertiesForKeys: nil)) ?? [] { try? fm.removeItem(at: url) }
        try? fm.removeItem(at: Vault.home)
        if #available(iOS 18.0, *) { SpinLab.open(arguments.contains("-spin-lab")) }
        guard arguments.contains("-samples") else { return }
        let photo = UIGraphicsImageRenderer(size: CGSize(width: 900, height: 600)).image { c in
            let colors = [UIColor(red: 0.13, green: 0.17, blue: 0.27, alpha: 1), UIColor(red: 0.93, green: 0.62, blue: 0.42, alpha: 1)].map(\.cgColor) as CFArray
            c.cgContext.drawLinearGradient(CGGradient(colorsSpace: nil, colors: colors, locations: nil)!, start: .zero, end: CGPoint(x: 0, y: 600), options: [])
            UIColor(red: 1, green: 0.9, blue: 0.75, alpha: 1).setFill()
            c.cgContext.fillEllipse(in: CGRect(x: 560, y: 260, width: 130, height: 130))
        }
        try? photo.jpegData(compressionQuality: 0.9)?.write(to: home.appendingPathComponent("Photo.jpg"))
        let doc = RichDoc.markdown("# Quarterly report\n\nSales grew in **every region**, led by the north.\n\n- Tea: up 12%\n- Coffee: up 30%\n\n| Region | Total |\n|---|---|\n| North | 4,200 |\n| South | 3,100 |\n")
        try? doc.write(to: home.appendingPathComponent("Report.docx"), ext: "docx")
        try? Data("Name,Amount\nTea,12\nCoffee,30\n".utf8).write(to: home.appendingPathComponent("Budget.csv"))
        try? Data("Shopping\n\nMilk, bread, lemons\n".utf8).write(to: home.appendingPathComponent("Notes.txt"))
        try? fm.createDirectory(at: home.appendingPathComponent("Songs"), withIntermediateDirectories: true)
        for (n, song) in [("Morning Light", 262.0, "Paper Boats"), ("Harbour", 330, "Mila Storm"), ("Night Train", 392, "The Long Way Home and Other Travellers")].enumerated() {
            let file = home.appendingPathComponent("Songs/\(song.0).wav"), art = support.appendingPathComponent("sample-cover-\(n).png")
            try? Self.song(bars: 100, pitch: song.1).write(to: file)
            try? cover(n).pngData()?.write(to: art)
            var tune = Tune.file(file)
            (tune.artist, tune.album, tune.art, tune.duration) = (song.2, "First Songs", art.absoluteString, 200)
            LocalMusic.known[tune.id] = tune
            if n == 1 { LyricsView.kept[tune.id] = lyrics }
        }
        if arguments.contains("-mixes") { mixes() }
        if arguments.contains("-history") { history() }
        if arguments.contains("-tools") { tools(home) }
        try? fm.createDirectory(at: home.appendingPathComponent("Projects"), withIntermediateDirectories: true)
        let jpg = photo.jpegData(compressionQuality: 0.7) ?? Data()
        try? Archive.zip(home.appendingPathComponent("Holiday.zip"), entries: (1...6).map { ("Holiday/Day \($0)/IMG_\(1000 + $0 * 7).jpg", jpg, true) } + [("Holiday/itinerary.txt", Data("Day 1".utf8), false)])
    }
}
#endif

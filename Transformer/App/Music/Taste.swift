import Foundation

/// What the user likes, worked out from what they do. It stays on the phone.
///
/// The sites know which songs belong together (what people play after each other); this knows the person.
/// `rank` brings the two together.
struct Taste: Codable {
    /// One song that was played, or tried.
    struct Listen: Codable {
        var tune: Tune
        var date: Date
        /// How much of it was heard, 0 to 1.
        var share: Double
        /// The user moved on before the end.
        var skipped: Bool
        /// Autoplay chose it.
        var automatic: Bool
    }

    var listens: [Listen] = []
    /// Artists picked at the start, before there was anything to learn from.
    var starters: [Tune] = []
    /// Songs and artists that shouldn't be suggested, by name.
    var blockedSongs: [String: String] = [:]
    var blockedArtists: [String: String] = [:]
    /// What was suggested before, so that discoveries don't repeat.
    var offered: [String: Date] = [:]

    init() {}
    /// Reads what's there, so that an update never forgets what was learned.
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        listens = try c.decodeIfPresent([Listen].self, forKey: .listens) ?? []
        starters = try c.decodeIfPresent([Tune].self, forKey: .starters) ?? []
        blockedSongs = try c.decodeIfPresent([String: String].self, forKey: .blockedSongs) ?? [:]
        blockedArtists = try c.decodeIfPresent([String: String].self, forKey: .blockedArtists) ?? [:]
        offered = try c.decodeIfPresent([String: Date].self, forKey: .offered) ?? [:]
    }

    // MARK: Names

    /// The same song has many addresses: album version, video, re-release. This is what they share.
    /// Asked for thousands of times whenever something is picked, so no regular expressions.
    static func song(_ tune: Tune) -> String {
        var name = String.UnicodeScalarView(), depth = 0, word = String.UnicodeScalarView()
        // Everything in brackets goes, and everything from "feat." on. A name that is all brackets stays.
        for scalar in (tune.title.lowercased() + " ").unicodeScalars {
            switch scalar {
            case "(", "[": depth += 1
            case ")", "]": depth = max(0, depth - 1)
            default: if depth > 0 { continue }
            }
            if scalar.properties.isAlphabetic || scalar.properties.numericType != nil { word.append(scalar); continue }
            if !name.isEmpty, word.elementsEqual("feat".unicodeScalars) || word.elementsEqual("ft".unicodeScalars) { word = .init(); break }
            name.append(contentsOf: word)
            word = .init()
        }
        if name.isEmpty { name = tune.title.lowercased().unicodeScalars.filter { $0.properties.isAlphabetic || $0.properties.numericType != nil }.reduce(into: .init()) { $0.append($1) } }
        return String(name) + "|" + (artists(tune).first ?? "")
    }

    static func artists(_ tune: Tune) -> [String] {
        (tune.kind == "artist" ? tune.title : tune.artist ?? "").lowercased().split { $0 == "," || $0 == "&" }.map { part in
            var name = part[...]
            while name.first == " " { name = name.dropFirst() }
            while name.last == " " { name = name.dropLast() }
            for ending in [" - topic", "vevo"] where name.hasSuffix(ending) { name = name.dropLast(ending.count) }
            return String(name)
        }.filter { !$0.isEmpty }
    }

    // MARK: Learning

    mutating func heard(_ listen: Listen) {
        listens.append(listen)
        if listens.count > 4000 { listens.removeFirst(listens.count - 4000) }
    }

    /// What one listen says: finishing a song is a yes, leaving early is a no, and louder when nobody asked for it.
    static func worth(_ listen: Listen) -> Double {
        if listen.share >= 0.8 { return 1 }
        // Something else was put on, which doesn't have to mean anything.
        if !listen.skipped { return listen.share >= 0.5 ? 1 : listen.share * 0.4 }
        if listen.share < 0.25 { return listen.automatic ? -1 : -0.6 }
        return listen.share - 0.35
    }

    /// Tastes change: a listen counts half after a month.
    private static func fade(_ date: Date, _ now: Date, days: Double = 30) -> Double { pow(0.5, max(0, now.timeIntervalSince(date)) / 86400 / days) }

    /// Morning, day, evening, night. Weekends are their own thing.
    static func moment(_ date: Date, _ calendar: Calendar = .current) -> Int {
        let hour = calendar.component(.hour, from: date)
        return (hour < 5 ? 3 : hour < 11 ? 0 : hour < 17 ? 1 : hour < 23 ? 2 : 3) + (calendar.isDateInWeekend(date) ? 4 : 0)
    }

    /// Everything the scores are made of, worked out once.
    struct Profile {
        var songs: [String: Double] = [:]
        var artists: [String: Double] = [:]
        /// How each artist does at this time of day, compared with usual.
        var now: [String: Double] = [:]
        var last: [String: Date] = [:]
        var plays: [String: Int] = [:]
        var tunes: [String: Tune] = [:]
        func artist(_ tune: Tune) -> Double { Taste.artists(tune).enumerated().map { (artists[$1] ?? 0) * ($0 == 0 ? 1 : 0.4) }.max { abs($0) < abs($1) } ?? 0 }
    }

    func profile(liked: [Tune] = [], kept: [Tune] = [], filed: [Tune] = [], at now: Date = Date()) -> Profile {
        var profile = Profile()
        let moment = Self.moment(now)
        func add(_ tune: Tune, _ value: Double, timely: Bool = false) {
            let key = Self.song(tune)
            profile.songs[key, default: 0] += value
            if profile.tunes[key] == nil || profile.tunes[key]?.source == "match" { profile.tunes[key] = tune }
            for (n, name) in Self.artists(tune).enumerated() {
                profile.artists[name, default: 0] += value * (n == 0 ? 1 : 0.4)
                if timely { profile.now[name, default: 0] += value }
            }
        }
        for listen in listens where !listen.tune.isLive {
            let key = Self.song(listen.tune)
            add(listen.tune, Self.worth(listen) * Self.fade(listen.date, now), timely: Self.moment(listen.date) == moment)
            if listen.share > 0.3 { profile.last[key] = max(profile.last[key] ?? .distantPast, listen.date); profile.plays[key, default: 0] += 1 }
        }
        for tune in liked { add(tune, 1.5) }
        for tune in kept { add(tune, 1) }
        // A long imported playlist shouldn't drown everything else.
        for tune in filed { add(tune, 0.8 * min(1, 60 / Double(max(1, filed.count)))) }
        // The first picks matter less the more there is to go by.
        let trust = 2.5 * max(0.15, 1 - Double(listens.count) / 60)
        for artist in starters { for name in Self.artists(artist).prefix(1) { profile.artists[name, default: 0] += trust } }
        return profile
    }

    // MARK: Choosing

    /// One song or artist to start from, and what people play along with it.
    struct Source { var weight: Double; var items: [Tune] }
    enum Goal {
        /// Known favourites and new songs mixed.
        case mix
        /// Only songs the user hasn't heard.
        case discover
        /// What comes after the song that plays.
        case next
    }

    /// Asked thousands of times in a row, and mostly nothing is blocked. Then the names needn't be looked at.
    func isBlocked(_ tune: Tune) -> Bool {
        !blockedSongs.isEmpty && blockedSongs[Self.song(tune)] != nil || !blockedArtists.isEmpty && Self.artists(tune).contains { blockedArtists[$0] != nil }
    }

    func rank(_ sources: [Source], for goal: Goal, _ profile: Profile, count: Int, luck: UInt64, now: Date = Date()) -> [Tune] {
        // A song that turns up high in several lists fits better than one that leads a single list.
        var fit: [String: Double] = [:], tunes: [String: Tune] = [:]
        for source in sources {
            var seen = Set<String>()
            for (place, tune) in source.items.enumerated() where tune.plays && !tune.isLive && (tune.duration ?? 200) < 900 && !isBlocked(tune) {
                let key = Self.song(tune)
                guard seen.insert(key).inserted else { continue }
                fit[key, default: 0] += source.weight / Double(12 + place)
                // The album version sounds better than the video.
                if tunes[key] == nil || tunes[key]?.kind == "video" && tune.kind == "song" { tunes[key] = tune }
            }
        }
        guard let most = fit.values.max(), most > 0 else { return [] }
        var random = Dice(luck)
        var scores: [(key: String, artist: String, score: Double)] = []
        for (key, value) in fit.sorted(by: { $0.key < $1.key }) {
            guard let tune = tunes[key] else { continue }
            let known = profile.songs[key], artist = Self.artists(tune).first ?? ""
            if goal == .discover, known != nil || offered[key].map({ now.timeIntervalSince($0) < 86400 * 60 }) == true { continue }
            var score = (value / most).squareRoot()
            score += (goal == .discover ? 0.15 : 0.4) * tanh(profile.artist(tune) / 3)
            score += 0.15 * tanh((profile.now[artist] ?? 0) / 2)
            if let known { score += known < -0.3 ? -0.8 : goal == .mix ? 0.2 * tanh(known) : 0 }
            // Nobody wants what they just heard.
            if let last = profile.last[key] { let hours = now.timeIntervalSince(last) / 3600; score -= hours < 12 ? 0.9 : hours < 48 ? 0.4 : hours < 120 ? 0.15 : 0 }
            if goal == .discover, (profile.artists[artist] ?? 0) > 4 { score -= 0.2 }
            score += random.next() * (goal == .next ? 0.08 : 0.14)
            scores.append((key, artist, score))
        }
        return Self.spread(scores.sorted { $0.score > $1.score }, count: count, most: goal == .discover ? 2 : goal == .next ? 6 : 4).compactMap { tunes[$0] }
    }

    /// Best first, without the same artist over and over.
    private static func spread(_ scores: [(key: String, artist: String, score: Double)], count: Int, most: Int) -> [String] {
        var rest = scores, picked: [String] = [], artists: [String] = []
        while picked.count < count, !rest.isEmpty {
            var best = -1, top = -Double.infinity
            for (i, one) in rest.prefix(80).enumerated() {
                let same = artists.filter { $0 == one.artist }.count
                if same >= most { continue }
                // The nearer the artist's last song, the worse. Twice in a row only when there's nobody else.
                let near = artists.lastIndex(of: one.artist).map { artists.count - 1 - $0 } ?? 9
                let score = one.score - (near == 0 ? 2.5 : near < 3 ? 0.6 : 0) - Double(same) * 0.08
                if score > top { (best, top) = (i, score) }
            }
            // Only artists that had their turn are left.
            guard best >= 0 else { if rest.count > 80 { rest.removeFirst(80); continue } else { break } }
            let one = rest.remove(at: best)
            picked.append(one.key)
            artists.append(one.artist)
        }
        return picked
    }

    /// The songs to start from: loved ones, chosen by lot so that every day brings others.
    func seeds(_ profile: Profile, count: Int, luck: UInt64) -> [(tune: Tune, weight: Double)] {
        var random = Dice(luck), used: [String: Int] = [:], picked: [(Tune, Double)] = []
        let loved = profile.songs.compactMap { key, score in profile.tunes[key].map { (key, $0, score + 0.25 * max(0, profile.artist($0))) } }.filter { $0.2 > 0.25 && !isBlocked($0.1) && $0.1.source != "file" }.sorted { ($0.2, $0.0) > ($1.2, $1.0) }.prefix(60)
        // Weighted draw: the higher the score, the likelier it comes early.
        for (_, tune, score) in loved.map({ ($0.0, $0.1, $0.2, pow(max(random.next(), 1e-9), 1 / $0.2)) }).sorted(by: { $0.3 > $1.3 }).map({ ($0.0, $0.1, $0.2) }) {
            let artist = Self.artists(tune).first ?? ""
            if used[artist, default: 0] >= 2 { continue }
            used[artist, default: 0] += 1
            picked.append((tune, min(3, score)))
            if picked.count == count { return picked }
        }
        for artist in starters.filter({ !isBlocked($0) }) where picked.count < count && used[Self.artists(artist).first ?? ""] == nil { picked.append((artist, 1)) }
        return picked
    }

    /// Puts sources that share artists together: one group for each side of someone's taste. A song that strayed in counts little next to an artist who's everywhere.
    static func groups(_ lists: [[Tune]], most: Int) -> [[Int]] {
        let counts = lists.map { list in Dictionary(list.prefix(40).compactMap { Self.artists($0).first }.map { ($0, 1) }, uniquingKeysWith: +) }
        let sizes = counts.map { all in Double(all.values.reduce(0) { $0 + $1 * $1 }).squareRoot() }
        let like: [[Double]] = lists.indices.map { a in
            lists.indices.map { b in
                let shared = counts[a].reduce(0) { sum, one in sum + one.value * (counts[b][one.key] ?? 0) }
                return Double(shared) / max(1, sizes[a] * sizes[b])
            }
        }
        var groups: [[Int]] = lists.indices.filter { !lists[$0].isEmpty }.map { [$0] }
        // The closest two become one, again and again, until what's left has little in common.
        while groups.count > 1 {
            var best = -1.0, to = 0, from = 0
            for a in groups.indices {
                for b in groups.indices where b > a {
                    var sum = 0.0
                    for x in groups[a] { for y in groups[b] { sum += like[x][y] } }
                    let fit = sum / Double(groups[a].count * groups[b].count)
                    if fit > best { (best, to, from) = (fit, a, b) }
                }
            }
            if best <= 0.22, groups.count <= most { break }
            groups[to] += groups.remove(at: from)
        }
        return groups.map { $0.sorted() }
    }
}

/// Luck that comes out the same all day.
struct Dice {
    private var state: UInt64
    init(_ seed: UInt64) { state = seed &* 0x9E3779B97F4A7C15 &+ 0x632BE59BD9B4E019 }
    /// 0 to 1.
    mutating func next() -> Double {
        state &+= 0x9E3779B97F4A7C15
        var z = state
        z = (z ^ (z >> 30)) &* 0xBF58476D1CE4E5B9
        z = (z ^ (z >> 27)) &* 0x94D049BB133111EB
        return Double((z ^ (z >> 31)) >> 11) / Double(1 << 53)
    }
}

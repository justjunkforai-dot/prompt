import Foundation

/// Decides what comes after the songs the user picked.
///
/// It follows the session: where it started, what was finished, liked or skipped since. The sites say which songs go
/// together, `Taste` says what this person likes, and this puts them in an order that's good to listen to.
/// Nothing in here waits for the internet, so the queue can be picked anew the moment something is skipped.
struct Flow: Codable {
    enum Mood: String, CaseIterable, Identifiable {
        case familiar, balanced, adventurous
        var id: String { rawValue }
        var name: String { self == .familiar ? "Favourites" : self == .balanced ? "Balanced" : "New music" }
        /// How many of the songs should be new to the user.
        var fresh: Double { self == .familiar ? 0.15 : self == .balanced ? 0.45 : 0.9 }
        static var chosen: Mood { UserDefaults.standard.string(forKey: "flow-mood").flatMap(Mood.init) ?? .balanced }
    }
    /// A song that was heard in this session, and how it went: above zero is good.
    struct Step: Codable { var tune: Tune; var worth: Double; var chosen: Bool }
    struct Pick: Equatable { var tune: Tune; var reason: String }

    /// A few of the songs it all began with.
    private(set) var start: [Tune] = []
    private(set) var steps: [Step] = []
    /// Endless music around one song, even when autoplay is off.
    var isRadio = false
    /// What people play along with a song, best first. Fetched again after a restart.
    private var lists: [String: [Tune]] = [:]
    private enum CodingKeys: String, CodingKey { case start, steps, isRadio }

    // MARK: Following the session

    mutating func begin(_ tunes: [Tune], radio: Bool = false) {
        let usable = tunes.filter(Self.isKnownToOthers)
        // Taken evenly from a long playlist, not just its beginning.
        start = usable.count <= 5 ? usable : (0..<5).map { usable[$0 * (usable.count - 1) / 4] }
        steps = []
        isRadio = radio
    }

    mutating func heard(_ tune: Tune, worth: Double, chosen: Bool) {
        steps.append(Step(tune: tune, worth: worth, chosen: chosen))
        if steps.count > 60 { steps.removeFirst(steps.count - 60) }
    }

    /// The heart changes what a song is worth, also after it was heard.
    mutating func liked(_ tune: Tune, _ on: Bool) {
        let key = Taste.song(tune)
        for i in steps.indices where Taste.song(steps[i].tune) == key { steps[i].worth = on ? 1.6 : 0.3 }
    }

    mutating func learned(_ tunes: [Tune], _ found: [[Tune]]) {
        for (tune, list) in zip(tunes, found) { lists[Taste.song(tune)] = list }
        if lists.count > 40 {
            let needed = Set((start + steps.suffix(12).map(\.tune) + tunes).map(Taste.song))
            lists = lists.filter { needed.contains($0.key) }
        }
    }
    func knows(_ tune: Tune) -> Bool { lists[Taste.song(tune)] != nil }

    /// Skips in a row, up to now.
    var streak: Int { steps.reversed().prefix { $0.worth < 0 }.count }

    /// Files without an artist mean nothing to anyone else.
    static func isKnownToOthers(_ tune: Tune) -> Bool { tune.plays && !tune.isLive && (tune.source != "file" || tune.artist != nil) }

    /// The songs that say where to go next, and how much each has to say.
    func seeds(now current: Tune?, chosen: Bool, else fallback: [Tune] = []) -> [(tune: Tune, weight: Double)] {
        var picked: [(tune: Tune, weight: Double)] = [], have = Set<String>()
        func add(_ tune: Tune, _ weight: Double) {
            guard picked.count < 5, Self.isKnownToOthers(tune), have.insert(Taste.song(tune)).inserted else { return }
            picked.append((tune, weight))
        }
        // A song this picked itself says less until it's clear that it's liked.
        if let current { add(current, chosen ? 1 : 0.55) }
        for (step, weight) in zip(steps.reversed().filter { $0.worth > 0.4 }, [0.9, 0.65, 0.45]) { add(step.tune, weight * min(1.4, step.worth) * (step.chosen ? 1.15 : 1)) }
        // Where it began keeps it from wandering off. After several skips that's what isn't wanted.
        let lost = streak >= 3
        if !start.isEmpty { for n in 0..<min(2, start.count) { add(start[(steps.count / 4 + n) % start.count], lost ? 0.25 : 0.7) } }
        if lost || picked.isEmpty { for tune in fallback.prefix(3) { add(tune, 0.8) } }
        return picked
    }

    // MARK: Picking

    func pick(_ count: Int, after seeds: [(tune: Tune, weight: Double)], queue: [Tune], taste: Taste, profile: Taste.Profile, mood: Mood, luck: UInt64, now: Date = Date()) -> [Pick] {
        struct Candidate { var key: String; var tune: Tune; var artist: String; var score: Double; var novelty: Double; var reason: String }
        let taken = Set((queue + steps.map(\.tune)).map(Taste.song))
        func usable(_ tune: Tune, _ key: String) -> Bool { !taken.contains(key) && tune.plays && !tune.isLive && (tune.duration ?? 200) < 900 && (tune.duration ?? 200) > 40 && !taste.isBlocked(tune) }

        // How well a song goes with the session: lists that agree count together.
        var fit: [String: Double] = [:], votes: [String: Int] = [:], tunes: [String: Tune] = [:], from: [String: (Double, Tune)] = [:], around: [String: Double] = [:]
        for seed in seeds {
            var seen = Set<String>()
            for (place, tune) in (lists[Taste.song(seed.tune)] ?? []).enumerated() {
                let key = Taste.song(tune)
                guard usable(tune, key), seen.insert(key).inserted else { continue }
                let value = seed.weight * 12 / Double(12 + place)
                fit[key, default: 0] += value
                votes[key, default: 0] += 1
                if value > from[key]?.0 ?? 0 { from[key] = (value, seed.tune) }
                // The album version sounds better than the video.
                if tunes[key] == nil || tunes[key]?.kind == "video" && tune.kind == "song" { tunes[key] = tune }
                if let artist = Taste.artists(tune).first { around[artist] = max(around[artist] ?? 0, value) }
            }
        }
        // The user's own favourites by artists that fit, which the sites may not have thought of.
        for (key, worth) in profile.songs where worth > 0.6 && fit[key] == nil && mood != .adventurous {
            guard let tune = profile.tunes[key], tune.source != "match", let artist = Taste.artists(tune).first, let near = around[artist], usable(tune, key) else { continue }
            fit[key] = near * 0.75
            tunes[key] = tune
        }
        guard let most = fit.values.max(), most > 0 else { return [] }

        // What's close to a skipped song isn't wanted either.
        var away: [String: Double] = [:]
        for (step, weight) in zip(steps.reversed().filter { $0.worth < -0.3 }, [0.45, 0.3, 0.2]) {
            for (place, tune) in (lists[Taste.song(step.tune)] ?? []).prefix(25).enumerated() { away[Taste.song(tune), default: 0] += weight * 8 / Double(8 + place) }
        }
        var session: [String: Double] = [:]  // how each artist did in this session
        for step in steps.suffix(20) { for artist in Taste.artists(step.tune).prefix(1) { session[artist, default: 0] += step.worth < 0 ? step.worth * 1.5 : step.worth * 0.5 } }

        let streak = Double(min(3, streak))
        var random = Dice(luck)
        var rest: [Candidate] = fit.sorted { $0.key < $1.key }.compactMap { key, value in
            guard let tune = tunes[key] else { return nil }
            let artist = Taste.artists(tune).first ?? "", known = profile.songs[key], close = profile.artist(tune)
            var score = (value / most).squareRoot() + 0.06 * Double(min(3, (votes[key] ?? 1) - 1))
            score += (0.3 + 0.12 * streak) * tanh(close / 3) + 0.12 * tanh((profile.now[artist] ?? 0) / 2) + 0.4 * tanh(session[artist] ?? 0)
            if let known { score += known < -0.3 ? -0.9 : 0.12 * tanh(known) }
            if let last = profile.last[key] { let hours = now.timeIntervalSince(last) / 3600; score -= hours < 6 ? 0.9 : hours < 24 ? 0.5 : hours < 72 ? 0.2 : 0 }
            score -= min(0.7, away[key] ?? 0)
            score += random.next() * 0.07
            let source = from[key]?.1
            let reason = (known ?? 0) > 0.6 ? "One of your favourites" : close > 1.5 ? "You play a lot of \(Self.name(tune))" : source.map { $0.kind == "artist" ? "Goes with \($0.title)" : "Goes with “\($0.title)”" } ?? ""
            return Candidate(key: key, tune: tune, artist: artist, score: score, novelty: known != nil ? 0 : close < 0.8 ? 1 : 0.6, reason: reason)
        }.sorted { $0.score > $1.score }

        // One after the other, because what's best depends on the song before.
        var line: [Candidate] = [], ranks: [String: [String: Int]] = [:]
        func places(of key: String) -> [String: Int] {
            if let known = ranks[key] { return known }
            let made = Dictionary((lists[key] ?? []).enumerated().map { (Taste.song($1), $0) }, uniquingKeysWith: min)
            ranks[key] = made
            return made
        }
        var before = queue.last.map(Taste.song) ?? "", artists = queue.suffix(3).map { Taste.artists($0).first ?? "" }
        // A radio of one artist may play them more often.
        let allowed = max(2, count / 6 + 1)
        while line.count < count, !rest.isEmpty {
            let recent = line.suffix(4), share = recent.isEmpty ? mood.fresh : recent.map(\.novelty).reduce(0, +) / Double(recent.count), near = places(of: before)
            var best = -1, top = -Double.infinity
            for (i, one) in rest.prefix(90).enumerated() {
                let same = line.filter { $0.artist == one.artist }.count
                if same >= allowed { continue }
                var score = one.score - Double(same) * 0.1
                if artists.last == one.artist { score -= 3 } else if artists.suffix(3).contains(one.artist) { score -= 0.8 }
                if let place = near[one.key] { score += 0.2 * 10 / Double(10 + place) }
                // New songs come in between known ones, as many as the user wants.
                score += (one.novelty - 0.5) * ((mood.fresh - share) * 1.4 + (mood.fresh - 0.45) * 1.2)
                // After a skip, something safe.
                if line.isEmpty, streak > 0 { score += 0.15 - 0.4 * one.novelty }
                if score > top { (best, top) = (i, score) }
            }
            guard best >= 0 else { if rest.count > 90 { rest.removeFirst(90); continue } else { break } }
            let one = rest.remove(at: best)
            line.append(one)
            before = one.key
            artists.append(one.artist)
        }
        return line.map { Pick(tune: $0.tune, reason: $0.reason) }
    }

    private static func name(_ tune: Tune) -> String { tune.artist?.components(separatedBy: ", ").first ?? "" }

    /// Without the internet: downloads, the best loved first, artists apart.
    static func offline(_ count: Int, from downloads: [Tune], queue: [Tune], taste: Taste, profile: Taste.Profile, luck: UInt64) -> [Pick] {
        let taken = Set(queue.suffix(200).map(Taste.song))
        var random = Dice(luck)
        let liked = downloads.filter { !taken.contains(Taste.song($0)) && !taste.isBlocked($0) }.map { ($0, tanh((profile.songs[Taste.song($0)] ?? 0) / 2) + random.next()) }.sorted { $0.1 > $1.1 }.prefix(count).map(\.0)
        return apart(liked, luck: luck) { Taste.artists($0).first ?? "" }.map { Pick(tune: $0, reason: "From your downloads") }
    }

    /// A shuffle that feels random: real chance often plays one artist three times in a row.
    static func apart<T>(_ items: [T], luck: UInt64, by group: (T) -> String) -> [T] {
        var random = Dice(luck)
        var groups: [String: [(T, Double)]] = [:]
        for item in items { groups[group(item), default: []].append((item, random.next())) }
        // Every group is spread over the whole length, each from another starting point.
        return groups.sorted { $0.key < $1.key }.flatMap { _, members -> [(T, Double)] in
            let step = 1 / Double(members.count), offset = random.next() * step
            return members.sorted { $0.1 < $1.1 }.enumerated().map { n, member in (member.0, offset + step * (Double(n) + (random.next() - 0.5) * 0.3)) }
        }.sorted { $0.1 < $1.1 }.map(\.0)
    }
}

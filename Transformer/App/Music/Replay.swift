import Foundation

/// A week, a month, a year or everything, looked back at: what was heard, how much of it, and when.
/// It's all worked out from the listening history on the phone.
struct Replay {
    enum Period: String, CaseIterable, Identifiable {
        case week, month, year, always
        var id: String { rawValue }
        var name: String { self == .always ? "All time" : rawValue.capitalized }

        /// From when to when. `back` leads to the week, month or year before. Nil: there's no beginning and no end.
        func span(back: Int = 0, at now: Date = Date(), _ calendar: Calendar = .current) -> DateInterval? {
            guard self != .always else { return nil }
            let part: Calendar.Component = self == .week ? .weekOfYear : self == .month ? .month : .year
            guard let date = calendar.date(byAdding: part, value: -back, to: now) else { return nil }
            return calendar.dateInterval(of: part, for: date)
        }

        /// What it's called: "This week", "3 – 9 Aug 2026", "August 2026", "2026".
        func title(back: Int = 0, at now: Date = Date(), _ calendar: Calendar = .current) -> String {
            guard let span = span(back: back, at: now, calendar) else { return name }
            if self == .week, back < 2 { return back == 0 ? "This week" : "Last week" }
            let format = DateIntervalFormatter()
            format.calendar = calendar
            format.timeZone = calendar.timeZone
            format.dateTemplate = self == .week ? "dMMMy" : self == .month ? "MMMMy" : "y"
            // A week ends on its last day, not at midnight after it.
            return format.string(from: span.start, to: self == .week ? span.end.addingTimeInterval(-1) : span.start)
        }
    }

    /// A song, an artist or an album, and how often it was there.
    struct Entry: Identifiable {
        let id: String
        var tune: Tune
        var plays = 0
        var seconds = 0.0
    }

    private(set) var seconds = 0.0
    private(set) var plays = 0
    /// The most played first.
    private(set) var songs: [Entry] = []
    /// Those with the most time first.
    private(set) var artists: [Entry] = []
    private(set) var albums: [Entry] = []
    /// The most days in a row with music.
    private(set) var streak = 0
    /// How many seconds were heard in each hour of the day.
    private(set) var hours = [Double](repeating: 0, count: 24)
    var minutes: Int { Int((seconds / 60).rounded()) }
    var isEmpty: Bool { plays == 0 }
    /// The hour with the most music.
    var hour: Int? { hours.indices.max { hours[$0] < hours[$1] }.flatMap { hours[$0] > 0 ? $0 : nil } }

    init(_ listens: [Taste.Listen], _ period: Period, back: Int = 0, at now: Date = Date(), _ calendar: Calendar = .current) {
        let span = period.span(back: back, at: now, calendar)
        // An interval counts its end as its own, but midnight belongs to the next day.
        let mine = listens.filter { one in !one.tune.isLive && span.map { one.date >= $0.start && one.date < $0.end } ?? true }
        let together = Self.bands(mine.map(\.tune))
        var songs: [String: Entry] = [:], artists: [String: Entry] = [:], albums: [String: Entry] = [:], days = Set<Date>()
        func add(_ tune: Tune, _ key: String, _ counts: Bool, _ time: Double, to all: inout [String: Entry]) {
            var entry = all[key] ?? Entry(id: key, tune: tune)
            // The one that can be opened, or found again, says the most.
            if ["name", "match"].contains(entry.tune.source), entry.tune.source != tune.source { let art = entry.tune.art; entry.tune = tune; entry.tune.art = tune.art ?? art }
            if entry.tune.art == nil { entry.tune.art = tune.art }
            entry.plays += counts ? 1 : 0
            entry.seconds += time
            all[key] = entry
        }
        for listen in mine {
            let tune = listen.tune, length = tune.duration ?? 200, time = max(0, min(1, listen.share)) * length
            seconds += time
            hours[calendar.component(.hour, from: listen.date)] += time
            // Leafing through songs isn't playing them.
            let counts = listen.share >= 0.5 || time >= 30
            if counts { plays += 1; days.insert(calendar.startOfDay(for: listen.date)) }
            add(tune, Taste.song(tune), counts, time, to: &songs)
            for (n, name) in Self.names(tune, together).enumerated() {
                let page = n == 0 ? tune.artistId : nil
                add(Tune(kind: "artist", source: page == nil ? "name" : "youtube", key: page ?? name.lowercased(), title: name, art: tune.art), name.lowercased(), counts, time, to: &artists)
            }
            if let album = tune.album, !album.isEmpty {
                let by = Taste.artists(tune).first ?? ""
                add(Tune(kind: "album", source: tune.albumId == nil ? "name" : "youtube", key: tune.albumId ?? album.lowercased() + "|" + by, title: album, artist: tune.artist, art: tune.art), album.lowercased() + "|" + by, counts, time, to: &albums)
            }
        }
        func best(_ all: [String: Entry], _ value: (Entry) -> (Double, Double)) -> [Entry] {
            all.filter { $0.value.plays > 0 }.sorted { a, b in
                let left = value(a.value), right = value(b.value)
                return left == right ? a.key < b.key : left > right
            }.map(\.value)
        }
        self.songs = best(songs) { (Double($0.plays), $0.seconds) }
        self.artists = best(artists) { ($0.seconds, Double($0.plays)) }
        self.albums = best(albums) { ($0.seconds, Double($0.plays)) }
        streak = Self.streak(days, calendar)
    }

    /// The longest row of days. A day isn't always 24 hours long.
    private static func streak(_ days: Set<Date>, _ calendar: Calendar) -> Int {
        var most = 0, row = 0, last: Date?
        for day in days.sorted() {
            let follows = last.flatMap { calendar.date(byAdding: .day, value: 1, to: $0) }.map { calendar.isDate($0, inSameDayAs: day) } ?? false
            row = follows ? row + 1 : 1
            most = max(most, row)
            last = day
        }
        return most
    }

    // MARK: Names

    private static func parts(_ tune: Tune) -> [String] {
        (tune.artist ?? "").split { $0 == "," || $0 == "&" }.map { part in
            var name = part.trimmingCharacters(in: .whitespaces)
            for ending in [" - topic", "vevo"] where name.lowercased().hasSuffix(ending) { name = String(name.dropLast(ending.count)) }
            return name
        }.filter { !$0.isEmpty }
    }

    /// "Earth, Wind & Fire" are one: names that are never seen without each other belong together.
    private static func bands(_ tunes: [Tune]) -> Set<String> {
        var homes: [String: Set<String>] = [:]
        for tune in tunes { if let whole = tune.artist { for name in parts(tune) { homes[name.lowercased(), default: []].insert(whole) } } }
        return Set(tunes.compactMap(\.artist).filter { whole in
            let names = parts(Tune(kind: "song", source: "name", key: "", title: "", artist: whole))
            return names.count > 1 && names.allSatisfy { homes[$0.lowercased()] == [whole] }
        })
    }

    private static func names(_ tune: Tune, _ bands: Set<String>) -> [String] {
        if let whole = tune.artist, bands.contains(whole) { return [whole] }
        return parts(tune)
    }

    // MARK: When

    /// What there is to look back at today: the month on the first of the next one, the week on Mondays.
    static func occasion(_ now: Date = Date(), _ calendar: Calendar = .current) -> Period? {
        if calendar.component(.day, from: now) == 1 { return .month }
        return calendar.component(.weekday, from: now) == 2 ? .week : nil
    }

    /// An hour the way this iPhone writes it: "9:00 PM", "21:00".
    static func clock(_ hour: Int, _ calendar: Calendar = .current) -> String {
        // On an ordinary day, so that no hour is missing.
        let date = calendar.date(from: DateComponents(year: 2025, month: 1, day: 15, hour: hour)) ?? Date()
        return date.formatted(date: .omitted, time: .shortened)
    }

    /// "2 hr 5 min"
    static func text(_ seconds: Double) -> String {
        let minutes = Int((seconds / 60).rounded())
        return minutes >= 60 ? "\(minutes / 60) hr \(minutes % 60) min" : "\(minutes) min"
    }
}

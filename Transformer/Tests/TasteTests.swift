import XCTest
@testable import Transformer

/// What the app suggests, and what it puts into the queue. No internet needed.
@MainActor
final class TasteTests: XCTestCase {
    private let now = Date(timeIntervalSince1970: 1_800_000_000)

    private func song(_ artist: String, _ n: Int, kind: String = "song") -> Tune {
        Tune(kind: kind, source: "youtube", key: "\(artist)-\(n)-\(kind)", title: "\(artist) song \(n)", artist: artist, duration: 200)
    }
    private func songs(_ artists: String..., each: Int = 6) -> [Tune] { (0..<each).flatMap { n in artists.map { song($0, n) } } }
    private func listen(_ tune: Tune, _ share: Double = 1, days: Double = 5, skipped: Bool = false, automatic: Bool = false) -> Taste.Listen {
        .init(tune: tune, date: now.addingTimeInterval(-86400 * days), share: share, skipped: skipped, automatic: automatic)
    }
    /// The most songs in a row by one artist.
    private func row(_ tunes: [Tune]) -> Int {
        var most = 0, count = 0, last = ""
        for tune in tunes { count = tune.artist == last ? count + 1 : 1; last = tune.artist ?? ""; most = max(most, count) }
        return most
    }

    func testTheSameSongIsRecognised() {
        func key(_ title: String, _ artist: String) -> String { Taste.song(Tune(kind: "song", source: "youtube", key: UUID().uuidString, title: title, artist: artist)) }
        XCTAssertEqual(key("Get Lucky (feat. Pharrell Williams) [Official Video]", "Daft Punk, Pharrell Williams"), key("Get Lucky", "Daft Punk"))
        XCTAssertEqual(key("Get Lucky feat. Nile Rodgers", "Daft Punk - Topic"), key("GET LUCKY", "Daft Punk"))
        XCTAssertNotEqual(key("One", "U2"), key("One", "Metallica"))
        XCTAssertNotEqual(key("Left", "A"), key("Le", "A"), "“ft” inside a word means nothing")
        XCTAssertFalse(key("(Interlude)", "A").hasPrefix("|"))
        XCTAssertFalse(key("तुम ही हो", "Arijit Singh").hasPrefix("|"))
    }

    func testWhatIsBlocked() {
        var taste = Taste()
        let one = song("Daft Punk", 1), other = song("Justice", 1)
        XCTAssertFalse(taste.isBlocked(one))
        taste.blockedSongs[Taste.song(one)] = one.title
        var again = one
        (again.key, again.title) = ("another", one.title + " (Official Video)")
        XCTAssertTrue(taste.isBlocked(one))
        XCTAssertTrue(taste.isBlocked(again), "the same song from somewhere else")
        XCTAssertFalse(taste.isBlocked(song("Daft Punk", 2)))
        XCTAssertFalse(taste.isBlocked(other))
        taste.blockedSongs = [:]
        taste.blockedArtists[Taste.artists(other)[0]] = "Justice"
        XCTAssertTrue(taste.isBlocked(other))
        XCTAssertFalse(taste.isBlocked(one))
    }

    /// A song without a cover shows the still picture YouTube has of it.
    func testStillPictures() {
        let bare = Tune(kind: "song", source: "youtube", key: "abc", title: "T")
        XCTAssertEqual(bare.stills(48).map(\.absoluteString), ["https://i.ytimg.com/vi/abc/mqdefault.jpg"])
        XCTAssertEqual(bare.stills(360).map(\.absoluteString), ["https://i.ytimg.com/vi/abc/hq720.jpg", "https://i.ytimg.com/vi/abc/mqdefault.jpg"])
        XCTAssertEqual(Tune(kind: "song", source: "youtube", key: "abc", title: "T", art: "https://i.ytimg.com/vi/abc/mqdefault.jpg").cover(360)?.lastPathComponent, "hq720.jpg")
        XCTAssertEqual(Tune(kind: "song", source: "soundcloud", key: "1", title: "T").stills(48), [])
        XCTAssertEqual(Tune(kind: "album", source: "youtube", key: "MPRE", title: "T").stills(48), [])
    }

    func testTasteFollowsWhatIsHeard() {
        var taste = Taste()
        for n in 0..<5 { taste.heard(listen(song("Loved", n))); taste.heard(listen(song("Hated", n), 0.05, skipped: true, automatic: true)) }
        let profile = taste.profile(at: now)
        XCTAssertGreaterThan(profile.artists["loved"] ?? 0, 2)
        XCTAssertLessThan(profile.artists["hated"] ?? 0, -2)
        let old = { () -> Taste in var t = Taste(); t.heard(self.listen(self.song("Old", 1), days: 90)); return t }().profile(at: now)
        XCTAssertLessThan(old.artists["old"] ?? 1, 0.2, "what was heard long ago counts less")

        let found = taste.rank([.init(weight: 1, items: songs("Hated", "Loved", "Other"))], for: .mix, profile, count: 9, luck: 1, now: now)
        let place = { (name: String) in found.firstIndex { $0.artist == name } ?? 99 }
        XCTAssertLessThan(place("Loved"), place("Hated"))
        XCTAssertEqual(row(found), 1)

        let new = taste.rank([.init(weight: 1, items: songs("Loved", "Other", "Third", each: 8))], for: .discover, profile, count: 30, luck: 1, now: now)
        XCTAssertTrue(Set(new.map(Taste.song)).isDisjoint(with: taste.listens.map { Taste.song($0.tune) }), "discoveries are songs that weren't heard")
        XCTAssertLessThanOrEqual(new.filter { $0.artist == "Other" }.count, 2)

        taste.blockedArtists["other"] = "Other"
        XCTAssertFalse(taste.rank([.init(weight: 1, items: songs("Other", "Third"))], for: .next, profile, count: 9, luck: 1, now: now).contains { $0.artist == "Other" })
    }

    func testMixesFollowTheSidesOfATaste() throws {
        var taste = Taste()
        let rock = ["R1", "R2", "R3", "R4", "R5"], calm = ["C1", "C2", "C3", "C4", "C5"]
        for name in rock.prefix(2) + calm.prefix(2) { for n in 0..<3 { taste.heard(listen(song(name, n))) } }
        let profile = taste.profile(at: now), seeds = taste.seeds(profile, count: 8, luck: 3)
        XCTAssertGreaterThanOrEqual(seeds.count, 4)
        let lists = seeds.map { seed in (0..<8).flatMap { n in (rock.contains(seed.tune.artist ?? "") ? rock : calm).map { song($0, n) } } }
        let mixes = ForYou.mixes(taste, profile, seeds, lists, 3, now)
        XCTAssertEqual(mixes.count, 2)
        for mix in mixes {
            let names = Set(mix.tunes.compactMap(\.artist))
            XCTAssertTrue(names.isSubset(of: rock) || names.isSubset(of: calm), "\(names)")
            XCTAssertGreaterThanOrEqual(mix.tunes.count, 10)
        }
        XCTAssertEqual(mixes, ForYou.mixes(taste, profile, seeds, lists, 3, now), "the same all day")
        let data = try JSONEncoder().encode(taste), empty = try JSONDecoder().decode(Taste.self, from: Data("{}".utf8))
        XCTAssertEqual(try JSONDecoder().decode(Taste.self, from: data).listens.count, taste.listens.count)
        XCTAssertEqual(empty.listens.count, 0)
    }

    /// Whoever likes two kinds of music gets a mix for each, on every day of the year: never one in which both are stirred together.
    func testOneMixForEachSide() {
        func kind(_ tune: Tune) -> Int { Int(tune.artist?.prefix(1) ?? "") ?? -1 }
        func around(_ tune: Tune) -> [Tune] {
            var dice = Dice(UInt64(Taste.song(tune).utf8.reduce(7) { ($0 &* 31 &+ Int($1)) & 0xffffff })), all: [Tune] = []
            for n in 0..<40 {
                // Every fifth song strayed in from somewhere else.
                let side = n % 5 == 4 ? Int(dice.next() * 6) : kind(tune), artist = Int(dice.next() * 10), which = Int(dice.next() * 12)
                let one = song("\(side)\(artist)", which)
                if !all.contains(where: { $0.key == one.key }) { all.append(one) }
            }
            return all
        }
        var taste = Taste()
        for n in 0..<90 { taste.heard(listen(song("\(n % 2)\(n % 5)", n % 6))) }
        let profile = taste.profile(at: now)
        var stirred: [Int] = []
        for day in 0..<365 {
            let seeds = taste.seeds(profile, count: 14, luck: UInt64(20270101 + day)), lists = seeds.map { around($0.tune) }
            if Taste.groups(lists, most: 5).contains(where: { group in Set(group.map { kind(seeds[$0].tune) }).count > 1 }) { stirred.append(day) }
        }
        XCTAssertEqual(stirred, [])
    }

    /// When there isn't enough for a weekly list, that's looked at again the next day and not with every page.
    func testTheWeeklyListIsLookedForOnceADay() throws {
        var page = ForYou.Page()
        XCTAssertTrue(page.wantsWeekly("1", "1", daily: false))
        page.searched = "1"
        XCTAssertFalse(page.wantsWeekly("1", "1", daily: false))
        XCTAssertTrue(page.wantsWeekly("1", "1", daily: true), "everything is made anew")
        XCTAssertTrue(page.wantsWeekly("2", "1", daily: false))
        page.week = "1"
        page.weekly = Mix(id: "weekly", title: "", detail: "", tunes: songs("A"))
        XCTAssertFalse(page.wantsWeekly("2", "1", daily: true), "this week's is there")
        XCTAssertTrue(page.wantsWeekly("2", "2", daily: false))
        // A page from before this was written down still opens.
        page.searched = nil
        XCTAssertEqual(try JSONDecoder().decode(ForYou.Page.self, from: JSONEncoder().encode(page)).week, "1")
    }

    func testWhatComesNext() {
        var taste = Taste()
        for n in 0..<4 { taste.heard(listen(song("Mine", n), days: 9)) }
        let profile = taste.profile(at: now), first = song("Start", 0)
        var flow = Flow()
        flow.begin([first], radio: true)
        let around = songs("Start", "Mine", "New1", "New2", "New3", "New4", "New5", each: 5)
        flow.learned([first], [around])
        let seeds = flow.seeds(now: first, chosen: true)
        func pick(_ flow: Flow, _ mood: Flow.Mood, queue: [Tune]? = nil) -> [Flow.Pick] { flow.pick(15, after: flow.seeds(now: first, chosen: true), queue: queue ?? [first], taste: taste, profile: profile, mood: mood, luck: 5, now: now) }
        XCTAssertEqual(seeds.count, 1)

        let line = pick(flow, .balanced)
        XCTAssertEqual(line.count, 15)
        XCTAssertFalse(line.contains { Taste.song($0.tune) == Taste.song(first) }, "nothing twice")
        XCTAssertEqual(row([first] + line.map(\.tune)), 1, "never one artist twice in a row")
        XCTAssertTrue(line.allSatisfy { !$0.reason.isEmpty })
        func mine(_ mood: Flow.Mood) -> Int { pick(flow, mood).prefix(8).filter { $0.tune.artist == "Mine" }.count }
        XCTAssertGreaterThan(mine(.familiar), mine(.adventurous))

        // Two songs by New1 are skipped: they shouldn't come soon again, and the first pick is a safe one.
        var tired = flow
        tired.heard(song("New1", 0), worth: -1, chosen: false)
        tired.heard(song("New1", 1), worth: -1, chosen: false)
        XCTAssertEqual(tired.streak, 2)
        let after = pick(tired, .balanced)
        XCTAssertFalse(after.prefix(8).contains { $0.tune.artist == "New1" })
        XCTAssertEqual(after.first?.tune.artist, "Mine")

        // Finished songs lead the way.
        tired.heard(song("New2", 0), worth: 1, chosen: false)
        XCTAssertEqual(tired.streak, 0)
        XCTAssertTrue(tired.seeds(now: first, chosen: true).contains { $0.tune.artist == "New2" })
        XCTAssertTrue(pick(Flow(), .balanced).isEmpty)
    }

    func testShufflingKeepsArtistsApart() {
        let list = songs("A", "B", "C", "D", each: 8)
        for luck in 1...20 {
            let mixed = Flow.apart(list, luck: UInt64(luck)) { $0.artist ?? "" }
            XCTAssertEqual(Set(mixed), Set(list))
            XCTAssertLessThanOrEqual(row(mixed), 2)
        }
        XCTAssertNotEqual(Flow.apart(list, luck: 1) { $0.artist ?? "" }, Flow.apart(list, luck: 2) { $0.artist ?? "" })
    }

    func testBigHistoriesAreQuick() {
        var taste = Taste()
        for n in 0..<4000 { taste.heard(listen(song("Artist \(n % 90)", n % 700), days: Double(n) / 50)) }
        let start = Date(), profile = taste.profile(at: now)
        var flow = Flow()
        let first = song("Artist 1", 1)
        flow.begin([first])
        flow.learned([first], [(0..<50).map { song("Artist \($0)", $0) }])
        XCTAssertFalse(flow.pick(25, after: flow.seeds(now: first, chosen: true), queue: [first], taste: taste, profile: profile, mood: .balanced, luck: 1).isEmpty)
        print("CHECKED taste of 4000 songs and a queue: \(Int(Date().timeIntervalSince(start) * 1000)) ms in an unoptimised build")
    }

    /// The queue in the real player: picks follow, a skip changes them, and the user's own songs stay where they are.
    func testThePlayerPicksAndLearns() async throws {
        let player = Player.shared, ask = player.askWhatFits
        player.close()
        ForYou.shared.forget()
        UserDefaults.standard.set(true, forKey: "autoplay")
        UserDefaults.standard.set("balanced", forKey: "flow-mood")
        defer { player.close(); player.askWhatFits = ask; ForYou.shared.forget(); UserDefaults.standard.set(false, forKey: "autoplay") }
        let folder = try Paths.temporary()
        /// Real files, so that they play; with artists, so that they mean something.
        func real(_ artist: String, _ n: Int) throws -> Tune {
            let url = folder.appendingPathComponent("\(artist) \(n).wav")
            if !FileManager.default.fileExists(atPath: url.path) { try Samples.tone(seconds: 60, pitch: 300).write(to: url) }
            var tune = Tune.file(url)
            tune.title = "\(artist) \(n)"
            tune.artist = artist
            tune.duration = 60
            return tune
        }
        let around = try (0..<5).flatMap { n in try ["Bad", "Good", "Fine", "Other", "More", "Last"].map { try real($0, n) } }
        var asked = 0
        player.askWhatFits = { tunes in asked += 1; return tunes.map { _ in around } }
        func wait(_ what: String, until done: () -> Bool) async throws {
            let end = Date().addingTimeInterval(20)
            while !done() { if Date() > end { return XCTFail("waited too long: \(what); \(player.comingUp.map(\.tune.title))") }; try await Task.sleep(nanoseconds: 100_000_000) }
        }
        player.play([try real("Start", 0)])
        try await wait("songs should follow") { player.comingUp.count > 8 }
        XCTAssertTrue(player.comingUp.allSatisfy(\.automatic))
        XCTAssertNotNil(player.comingUp.first?.reason)

        let wish = try real("Wish", 0)
        player.addToQueue([wish])
        XCTAssertEqual(player.comingUp.first?.tune, wish, "what the user picks comes first")

        // Skips until the wish and one more have gone by.
        try await wait("it should play") { player.clock.time > 0.5 }
        player.next()
        XCTAssertEqual(player.tune, wish)
        try await wait("the wish should play") { !player.isLoading && player.clock.time > 0.3 }
        player.next()
        try await wait("a pick should play") { !player.isLoading && player.clock.time > 0.3 }
        let skipped = try XCTUnwrap(player.tune?.artist)
        player.next()
        XCTAssertNotEqual(player.tune?.artist, skipped, "not the same artist after a skip")
        XCTAssertFalse(player.comingUp.prefix(3).contains { $0.tune.artist == skipped })
        XCTAssertEqual(ForYou.shared.taste.listens.filter(\.skipped).count, 3)
        XCTAssertGreaterThan(asked, 0)
        print("CHECKED queue after skips: \(player.comingUp.prefix(6).map { "\($0.tune.title) (\($0.reason ?? ""))" })")
        player.dropPicks()
        XCTAssertTrue(player.comingUp.isEmpty)
    }

    /// New songs come in by themselves; what was there when an artist was first looked at isn't news.
    @MainActor func testNewSongsComeInByThemselves() {
        func artist(_ name: String) -> Tune { Tune(kind: "artist", source: "youtube", key: "UC" + name, title: name) }
        func song(_ title: String, _ artist: String) -> Tune { var tune = Tune(kind: "song", source: "youtube", key: artist + title, title: title); tune.artist = artist; return tune }
        var memory = Fresh.Memory()
        let start = Date(timeIntervalSince1970: 1_800_000_000), both = [artist("A"), artist("B")]
        let first = memory.take(both, [.init(known: ["1"], songs: [song("Old", "A")]), .init(known: nil, songs: [])], now: start)
        XCTAssertEqual(first, [])
        XCTAssertEqual(memory.unseen, 0)
        XCTAssertEqual(memory.songs.map(\.tune.title), ["Old"])
        XCTAssertNil(memory.known["youtube:UCB"], "an artist that didn't answer is asked again")

        _ = memory.take([both[1]], [.init(known: ["7"], songs: [])], now: start)
        let later = start.addingTimeInterval(86400)
        let new = memory.take(both, [.init(known: ["1", "2"], songs: [song("One", "A"), song("Two", "A"), song("Old (Remastered)", "A")]), .init(known: ["7", "8"], songs: [song("Three", "B")])], now: later)
        XCTAssertEqual(new.map(\.title), ["One", "Three", "Two"])
        XCTAssertEqual(memory.songs.map(\.tune.title), ["One", "Three", "Two", "Old"])
        XCTAssertEqual(memory.unseen, 3)
        XCTAssertEqual(memory.known["youtube:UCA"], ["1", "2"])
        memory.seen = later
        XCTAssertEqual(memory.unseen, 0)
        XCTAssertEqual(memory.take(both, [.init(known: ["1", "2"], songs: []), .init(known: ["7", "8"], songs: [])], now: later), [])
    }

    /// The real thing, when it's reachable: an artist whose newest release isn't known yet.
    func testNewSongsOfRealArtists() async throws {
        let artist = Tune(kind: "artist", source: "youtube", key: "the weeknd", title: "The Weeknd")
        do {
            let first = try await Music.arrivals([artist], known: [:])
            guard let known = first.first?.known, !known.isEmpty else { throw XCTSkip("nothing recent, or the site didn't answer") }
            let again = try await Music.arrivals([artist], known: [artist.id: known]), new = try await Music.arrivals([artist], known: [artist.id: Array(known.dropFirst())])
            print("CHECKED music arrivals \(known.count) releases, first \(first[0].songs.first?.title ?? "-"), again \(again[0].songs.count), new \(new[0].songs.map(\.title).prefix(5))")
            XCTAssertEqual(again[0].songs.count, 0)
            XCTAssertFalse(new[0].songs.isEmpty)
        } catch let skip as XCTSkip { throw skip } catch { throw XCTSkip("the site didn't answer: \(error.localizedDescription)") }
    }
}

import XCTest
@testable import Transformer

/// Looking back at a week, a month or a year.
final class ReplayTests: XCTestCase {
    private func calendar(_ zone: String = "Europe/Berlin", firstDay: Int = 2) -> Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: zone)!
        calendar.locale = Locale(identifier: "en_GB")
        calendar.firstWeekday = firstDay
        return calendar
    }
    private func date(_ year: Int, _ month: Int, _ day: Int, _ hour: Int = 12, _ minute: Int = 0, in calendar: Calendar) -> Date {
        calendar.date(from: DateComponents(year: year, month: month, day: day, hour: hour, minute: minute))!
    }
    private func song(_ title: String, _ artist: String, album: String? = nil, seconds: Double? = 200, artistId: String? = nil) -> Tune {
        Tune(kind: "song", source: "youtube", key: title, title: title, artist: artist, artistId: artistId, album: album, duration: seconds)
    }
    private func listen(_ tune: Tune, _ date: Date, _ share: Double = 1) -> Taste.Listen { .init(tune: tune, date: date, share: share, skipped: share < 0.5, automatic: false) }

    func testReplayCountsOnlyItsOwnTime() {
        let days = calendar(), now = date(2026, 8, 12, in: days)  // a Wednesday
        let listens = [listen(song("A", "X"), date(2026, 8, 10, 0, 0, in: days)), listen(song("A", "X"), date(2026, 8, 12, 9, in: days)), listen(song("B", "Y"), date(2026, 8, 9, 23, 59, in: days)),
                       listen(song("C", "Z"), date(2026, 7, 31, 20, in: days)), listen(song("D", "Z"), date(2025, 12, 31, 23, in: days))]
        func titles(_ period: Replay.Period, _ back: Int = 0) -> [String] { Replay(listens, period, back: back, at: now, days).songs.map(\.tune.title).sorted() }
        XCTAssertEqual(titles(.week), ["A"], "the week begins on Monday at midnight")
        XCTAssertEqual(titles(.week, 1), ["B"])
        XCTAssertEqual(titles(.month), ["A", "B"])
        XCTAssertEqual(titles(.month, 1), ["C"])
        XCTAssertEqual(titles(.year), ["A", "B", "C"])
        XCTAssertEqual(titles(.year, 1), ["D"])
        XCTAssertEqual(titles(.always), ["A", "B", "C", "D"])
        XCTAssertTrue(Replay(listens, .month, back: 5, at: now, days).isEmpty)
    }

    func testReplayKnowsWhereItIs() {
        // The same moment is New Year's Eve in Los Angeles and New Year's Day in Berlin.
        let berlin = calendar(), west = calendar("America/Los_Angeles", firstDay: 1), moment = date(2026, 1, 1, 3, in: berlin)
        let one = [listen(song("A", "X"), moment)], later = date(2026, 1, 20, in: berlin)
        XCTAssertEqual(Replay(one, .year, at: later, berlin).plays, 1)
        XCTAssertEqual(Replay(one, .year, at: later, west).plays, 0)
        XCTAssertEqual(Replay(one, .year, back: 1, at: later, west).plays, 1)
        XCTAssertEqual(Replay(one, .always, at: later, berlin).hour, 3)
        XCTAssertEqual(Replay(one, .always, at: later, west).hour, 18)
        // Where weeks begin on Sunday, a Sunday belongs to the week after it.
        let sunday = [listen(song("A", "X"), date(2026, 8, 9, in: berlin))], tuesday = date(2026, 8, 11, in: berlin)
        XCTAssertEqual(Replay(sunday, .week, at: tuesday, berlin).plays, 0)
        XCTAssertEqual(Replay(sunday, .week, at: tuesday, calendar(firstDay: 1)).plays, 1)
    }

    func testReplayAddsUp() {
        let days = calendar(), now = date(2026, 8, 12, in: days), a = song("A", "X, Y", album: "One", seconds: 180), b = song("B", "Y", album: "One", seconds: nil)
        let replay = Replay([listen(a, now), listen(a, now, 0.5), listen(b, now, 0.1), listen(b, now, 1), listen(b, now, 0.05)], .always, at: now, days)
        XCTAssertEqual(replay.seconds, 180 * 1.5 + 200 * 1.15, accuracy: 0.01, "without a length it's taken as 200 seconds")
        XCTAssertEqual(replay.minutes, 8)
        XCTAssertEqual(replay.plays, 3, "leafing through songs isn't playing them")
        XCTAssertEqual(replay.songs.map(\.tune.title), ["A", "B"])
        XCTAssertEqual(replay.songs.map(\.plays), [2, 1])
        XCTAssertEqual(replay.artists.map(\.tune.title), ["Y", "X"])
        XCTAssertEqual(replay.artists.first?.seconds ?? 0, replay.seconds, accuracy: 0.01)
        XCTAssertEqual(Replay.text(replay.seconds), "8 min")
        XCTAssertEqual(Replay.text(7500), "2 hr 5 min")
    }

    func testReplayKeepsBandsTogether() {
        let days = calendar(), now = date(2026, 8, 12, in: days)
        let replay = Replay([listen(song("September", "Earth, Wind & Fire"), now), listen(song("Fantasy", "Earth, Wind & Fire"), now), listen(song("One", "Mila & Tom"), now), listen(song("Two", "Tom"), now)], .always, at: now, days)
        XCTAssertEqual(Set(replay.artists.map(\.tune.title)), ["Earth, Wind & Fire", "Mila", "Tom"])
    }

    func testReplayStreaks() {
        let days = calendar(), now = date(2026, 4, 20, in: days)
        // The clocks go forward on the 29th of March: that day has only 23 hours.
        let row = [27, 28, 29, 30].map { listen(song("A", "X"), date(2026, 3, $0, 23, 30, in: days)) }
        XCTAssertEqual(Replay(row, .always, at: now, days).streak, 4)
        XCTAssertEqual(Replay(row + [listen(song("A", "X"), date(2026, 4, 2, in: days))], .always, at: now, days).streak, 4)
        XCTAssertEqual(Replay(row.enumerated().filter { $0.offset != 2 }.map(\.element), .always, at: now, days).streak, 2)
        XCTAssertEqual(Replay([], .always, at: now, days).streak, 0)
        XCTAssertNil(Replay([], .always, at: now, days).hour)
    }

    func testReplayComesOnMondaysAndOnTheFirst() {
        let days = calendar()
        XCTAssertEqual(Replay.occasion(date(2026, 8, 10, in: days), days), .week)
        XCTAssertNil(Replay.occasion(date(2026, 8, 11, in: days), days))
        XCTAssertEqual(Replay.occasion(date(2026, 9, 1, in: days), days), .month)
        XCTAssertEqual(Replay.occasion(date(2026, 6, 1, in: days), days), .month, "the month matters more than the week")
    }

    func testReplayTitles() {
        let days = calendar(), now = date(2026, 8, 12, in: days)
        XCTAssertEqual(Replay.Period.week.title(at: now, days), "This week")
        XCTAssertEqual(Replay.Period.week.title(back: 1, at: now, days), "Last week")
        XCTAssertEqual(Replay.Period.always.title(at: now, days), "All time")
        XCTAssertTrue(Replay.Period.year.title(back: 1, at: now, days).contains("2025"))
        XCTAssertTrue(Replay.Period.month.title(back: 8, at: now, days).contains("2025"))
    }
}

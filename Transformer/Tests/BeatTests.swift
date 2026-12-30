import AVFoundation
import MediaPlayer
import XCTest
@testable import Transformer

/// What moves with the music really moves with the music.
@MainActor
final class BeatTests: XCTestCase {
    private static let first = 0.25, step = 0.5

    /// A drum every half second, a shaker in between, and a bass that hums along. The last quarter is quieter, and between `silence` there's nothing.
    private func song(_ name: String, seconds: Double, silence: Range<Double>? = nil) throws -> (url: URL, kicks: [Double]) {
        let rate = 22050.0
        // The same head as every sample, with other sound behind it.
        var data = Samples.tone(seconds: seconds, pitch: 440).prefix(44)
        let count = Int(seconds * rate)
        var sound = [Double](repeating: 0, count: count), kicks: [Double] = []
        for n in 0..<count { sound[n] = sin(Double(n) / rate * 2 * .pi * 55) * 0.1 }
        var at = Self.first
        var noise: UInt32 = 7
        while at < seconds - 0.5 {
            kicks.append(at)
            let start = Int(at * rate), between = Int((at + Self.step / 2) * rate)
            for n in 0..<Int(0.2 * rate) {
                let t = Double(n) / rate
                sound[start + n] += sin(2 * .pi * 60 * t) * exp(-t * 14) * 0.7
            }
            for n in 0..<Int(0.04 * rate) where between + n < count {
                noise = noise &* 1_664_525 &+ 1_013_904_223
                let hiss = Double(noise >> 16) / 32768 - 1
                sound[between + n] += hiss * exp(-Double(n) / rate * 90) * 0.3
            }
            at += Self.step
        }
        if let silence { kicks.removeAll { silence.contains($0) || silence.contains($0 + 0.2) } }
        for n in 0..<count {
            let t = Double(n) / rate
            var value = t > seconds * 0.75 ? sound[n] * 0.25 : sound[n]
            if silence?.contains(t) == true { value = 0 }
            let small = Int16(max(-1, min(1, value)) * 32000)
            withUnsafeBytes(of: small.littleEndian) { data.append(contentsOf: $0) }
        }
        let url = try Paths.temporary().appendingPathComponent(name)
        try Data(data).write(to: url)
        return (url, kicks)
    }

    private func wait(_ what: String, _ seconds: Double = 60, until done: () -> Bool) async throws {
        let end = Date().addingTimeInterval(seconds)
        while !done() {
            if Date() > end { return XCTFail("waited too long: \(what). Playing \(Player.shared.isPlaying), time \(Player.shared.clock.time), pulse \(Beat.shared.pulse?.level.count ?? -1), problem \(Player.shared.problem?.message ?? "none")") }
            try await Task.sleep(nanoseconds: 50_000_000)
        }
    }

    func testBeatIsFoundInASong() throws {
        let made = try song("beat.wav", seconds: 40, silence: 14..<18)
        let start = Date()
        let pulse = try XCTUnwrap(Pulse.read(made.url.path))
        let took = Date().timeIntervalSince(start)
        XCTAssertEqual(Double(pulse.level.count), 40 * Pulse.rate, accuracy: 2)
        XCTAssertEqual(pulse.bands.count, 4)
        XCTAssert(pulse.bands.allSatisfy { $0.count == pulse.level.count })
        let bass = pulse.bands[0]
        var worst = 0.0, weakest: Float = 1
        for kick in made.kicks where kick < 29 || kick > 35 {  // where it gets quieter, the ear needs a moment
            let place = Int(kick * Pulse.rate), near = max(0, place - 6)..<min(bass.count, place + 8)
            let top = try XCTUnwrap(near.max { bass[$0] < bass[$1] })
            worst = max(worst, abs(Double(top) / Pulse.rate - kick))
            weakest = min(weakest, bass[top])
            if place > 8 { XCTAssertLessThan(bass[place - 4], bass[top] * 0.6, "it should have calmed down before the drum at \(kick)") }
        }
        XCTAssertLessThan(worst, 0.035, "peaks belong to the drums")
        XCTAssertGreaterThan(weakest, 0.6, "also in the quiet part")
        // The shaker is in the treble, between the drums.
        let treble = pulse.bands[3], shake = Int((Self.first + Self.step * 6.5) * Pulse.rate)
        XCTAssertGreaterThan(treble[(shake - 1)...(shake + 2)].max() ?? 0, 0.6)
        XCTAssertLessThan(treble[shake - 4], 0.35)
        XCTAssertEqual(pulse.bands.map { $0[(16 * 50)..<(17 * 50)].max() ?? 1 }, [0, 0, 0, 0], "silence doesn't dance")
        // The shape of the song.
        let wave = pulse.wave(40)
        XCTAssertEqual(wave.count, 40)
        XCTAssertGreaterThan(wave.max() ?? 0, 0.95)
        XCTAssertLessThanOrEqual(wave.max() ?? 2, 1)
        XCTAssertGreaterThan(wave.min() ?? 0, 0)
        XCTAssertLessThan(wave[16], wave[5] * 0.3)
        XCTAssertLessThan(wave[36], wave[5] * 0.6)
        XCTAssertEqual(pulse.wave(5000).count, 5000)
        XCTAssertEqual(pulse.wave(0), [])
        XCTAssertGreaterThan(Pulse(bands: [], level: []).wave(8).min() ?? 0, 0)
        // Nothing to hear.
        XCTAssertNil(Pulse.read("/nothing"))
        let junk = try Paths.temporary().appendingPathComponent("junk.mp3")
        try Data(repeating: 65, count: 900).write(to: junk)
        XCTAssertNil(Pulse.read(junk.path))
        print("CHECKED music beat: \(made.kicks.count) drums, at most \(Int(worst * 1000)) ms off, weakest \(weakest), 40 seconds took \(took) s")
    }

    func testBeatMovesWithThePlayer() async throws {
        let player = Player.shared, beat = Beat.shared
        player.close()
        UserDefaults.standard.set(false, forKey: "autoplay")
        Equalizer.shared.isOn = false
        defer { player.close(); player.speed = 1 }
        XCTAssertNil(beat.dance("opacity", band: 0, from: 0, to: 1))
        let made = try song("dance.wav", seconds: 60)
        player.play([Tune.file(made.url)])
        try await wait("the beat should be known") { beat.isLive && player.clock.time > 0.5 }
        XCTAssertEqual(Double(beat.pulse?.level.count ?? 0), 60 * Pulse.rate, accuracy: 2)

        /// How far the peaks of an animation are from the drums that are heard, on average.
        func error() throws -> Double {
            let dance = try XCTUnwrap(beat.dance("opacity", band: 0, from: 10, to: 20) as? CAKeyframeAnimation)
            let moment = CACurrentMediaTime(), time = player.engine.currentTime().seconds, rate = Double(player.engine.rate)
            let values = try XCTUnwrap(dance.values as? [NSNumber]).map(\.doubleValue)
            XCTAssertEqual(dance.duration, Double(values.count - 1) / Pulse.rate, accuracy: 0.001)
            XCTAssertGreaterThanOrEqual(values.min() ?? 0, 10)
            XCTAssertLessThanOrEqual(values.max() ?? 99, 20.001)
            var all: [Double] = []
            for n in 1..<(values.count - 1) where values[n] > 16 && values[n] > values[n - 1] + 2 && values[n] >= values[n + 1] {
                let seen = dance.beginTime + Double(n) / Pulse.rate / Double(dance.speed)
                let heard = time + (seen - moment) * rate
                all.append(made.kicks.map { abs($0 - heard) }.min() ?? 9)
            }
            XCTAssertGreaterThan(all.count, 8)
            return all.reduce(0, +) / Double(max(1, all.count))
        }
        /// Computers that test this are busy sometimes, so it may take a few looks.
        func inStep(_ what: String) async throws -> Double {
            var best = 9.0
            for _ in 0..<20 {
                guard beat.isLive else { try await Task.sleep(nanoseconds: 300_000_000); continue }
                best = min(best, try error())
                if best < 0.05 { break }
                try await Task.sleep(nanoseconds: 400_000_000)
            }
            XCTAssertLessThan(best, 0.08, what)
            return best
        }
        let off = try await inStep("the peaks should be seen when the drums are heard")

        // Bars next to the song's name follow it, and lie down with it.
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 40, height: 40)), bars = BarsView(frame: CGRect(x: 0, y: 0, width: 17, height: 16))
        window.addSubview(bars)
        window.isHidden = false
        defer { window.isHidden = true }
        bars.show(moving: true, still: false)
        let one = try XCTUnwrap(bars.layer.sublayers?.first)
        try await wait("the bars should follow the sound", 20) { (one.animation(forKey: "dance") as? CAKeyframeAnimation)?.repeatCount == 0 }

        let before = beat.turn
        player.seek(to: 30.1)
        try await wait("a jump should start them again") { beat.turn > before && beat.isLive && player.clock.time > 30 }
        let after = try await inStep("also after a jump")
        player.speed = 1.5
        try await wait("faster") { (beat.dance("opacity", band: 0, from: 0, to: 1)?.speed ?? 0) == 1.5 }
        player.speed = 1

        player.pause()
        XCTAssertFalse(beat.isLive)
        XCTAssertNil(beat.dance("opacity", band: 0, from: 0, to: 1))
        XCTAssertNotNil(beat.pulse, "the song is still known")
        bars.show(moving: false, still: false)
        XCTAssertNil(one.animation(forKey: "dance"))
        XCTAssertEqual(one.bounds.height, 3.5)

        // Held under a finger, like a record.
        player.seek(to: 5)
        player.resume()
        try await wait("on it goes") { beat.isLive && player.clock.time > 5 && player.clock.time < 12 }
        player.hold(true)
        XCTAssertFalse(beat.isLive)
        player.preview(20)
        try await Task.sleep(nanoseconds: 1_300_000_000)
        XCTAssertTrue(player.isPlaying, "holding isn't pausing")
        XCTAssertEqual(player.clock.time, 20, "nothing else moves the time")
        XCTAssertNotEqual(player.engine.timeControlStatus, .playing)
        player.seek(to: 20)
        player.hold(false)
        try await wait("and on from there") { beat.isLive && player.clock.time > 20.3 }
        XCTAssertLessThan(player.clock.time, 30)
        player.preview(3)
        XCTAssertGreaterThan(player.clock.time, 20, "only while it's held")
        player.close()
        XCTAssertNil(beat.pulse)
        print("CHECKED music beat with the player: \(Int(off * 1000)) ms off, \(Int(after * 1000)) ms after a jump")
    }

    // MARK: Music to feel

    func testMusicHapticsKnowTheDrums() throws {
        let made = try song("feel.wav", seconds: 40, silence: 14..<18)
        let pulse = try XCTUnwrap(Pulse.read(made.url.path)), all = pulse.level.count
        for part in Feeling.Part.allCases {
            var thuds: [Double] = [], hits = 0
            // In pieces, like while it plays: nothing may be lost or doubled in between.
            for start in stride(from: 0, to: all, by: 173) {
                let feeling = Feeling(pulse, start..<min(all, start + 173), part)
                guard feeling.length > 0 else { continue }
                hits += feeling.hits.count
                thuds += feeling.hits.filter { $0.sharpness < 0.3 && $0.strength > 0.4 }.map { Double(start) / Pulse.rate + $0.time }
                XCTAssert(feeling.hits.allSatisfy { $0.strength > 0 && $0.strength <= 1 && $0.sharpness >= 0 && $0.sharpness <= 1 && $0.time >= 0 && $0.time < feeling.length })
                XCTAssert(feeling.hum.allSatisfy { $0 >= 0 && $0 <= 1 }, "\(feeling.hum)")
                XCTAssertEqual(feeling.hum.count, feeling.edge.count)
                XCTAssertGreaterThan(Double(feeling.hum.count) * Feeling.step, feeling.length - Feeling.step)
                XCTAssertLessThanOrEqual(try feeling.patterns(strength: 0.8, rate: 1.5).count, 2)
            }
            XCTAssertGreaterThan(hits, 20, part.rawValue)
            guard part == .beat else { continue }
            let found = made.kicks.filter { kick in thuds.contains { abs($0 - kick) < 0.045 } }.count
            XCTAssertGreaterThanOrEqual(found, made.kicks.count - 3, "drums that can be felt")
            XCTAssertLessThanOrEqual(thuds.count, made.kicks.count + 3, "and nothing where there's no drum")
            print("CHECKED music haptics: \(found) of \(made.kicks.count) drums felt, \(thuds.count) thuds, \(hits) taps")
        }
        let silence = Feeling(pulse, Int(14.4 * Pulse.rate)..<Int(17.8 * Pulse.rate), .whole)
        XCTAssertEqual(silence.hits, [])
        XCTAssertLessThan(silence.hum.max() ?? 1, 0.02)
        for part in Feeling.Part.allCases { XCTAssertGreaterThan(Feeling(Feeling.demo, 0..<Feeling.demo.level.count, part).hits.count, 3) }
        XCTAssertEqual(Feeling(pulse, all..<(all + 50), .whole).length, 0)
        XCTAssertEqual(Feeling(Pulse(bands: [], level: []), 0..<50, .whole).hits, [])
    }

    func testMusicHapticsFollowThePlayer() async throws {
        let player = Player.shared, haptics = MusicHaptics.shared
        player.close()
        UserDefaults.standard.set(false, forKey: "autoplay")
        var orders: [MusicHaptics.Order] = []
        haptics.listener = { orders.append($0) }
        (haptics.isOn, haptics.part, haptics.shift) = (true, .beat, 0)
        defer { haptics.listener = nil; haptics.isOn = false; haptics.part = .whole; player.close(); player.speed = 1 }
        let made = try song("follow.wav", seconds: 60), tune = Tune.file(made.url)
        XCTAssertFalse(haptics.isFelt)
        player.play([tune])
        try await wait("it should be felt") { haptics.isFelt && !orders.isEmpty && player.clock.time > 1.5 }

        /// How far taps are from the drums that are heard at that moment.
        func error() -> Double {
            guard let order = orders.last, player.engine.timeControlStatus == .playing else { return 9 }
            let now = CACurrentMediaTime(), time = player.engine.currentTime().seconds, rate = Double(player.engine.rate)
            let taps = Feeling(order.pulse, order.range, order.part).hits.filter { $0.sharpness < 0.3 && $0.strength > 0.4 }
            guard taps.count > 3, order.rate == rate else { return 9 }
            let all = taps.map { tap in
                let heard = time + (order.moment + tap.time / order.rate - now) * rate
                return made.kicks.map { abs($0 - heard) }.min() ?? 9
            }
            return all.reduce(0, +) / Double(all.count)
        }
        func inTime(_ what: String) async throws -> Double {
            var best = 9.0
            for _ in 0..<25 {
                best = min(best, error())
                if best < 0.04 { break }
                try await Task.sleep(nanoseconds: 300_000_000)
            }
            XCTAssertLessThan(best, 0.08, what)
            return best
        }
        let first = try await inTime("felt when it's heard")
        // One stretch follows the other without a gap.
        let wave = orders.last?.wave ?? 0, early = orders.filter { $0.wave == wave }.count
        try await wait("more should follow", 30) { orders.last?.wave != wave || orders.filter { $0.wave == wave }.count > early }
        let row = orders.filter { $0.wave == wave }
        for (one, two) in zip(row, row.dropFirst()) { XCTAssertEqual(one.range.upperBound, two.range.lowerBound) }

        orders = []
        player.seek(to: 31.3)
        try await wait("a jump starts anew") { !orders.isEmpty && player.clock.time > 31.3 }
        let jump = try await inTime("also after a jump")
        XCTAssertGreaterThan(orders.last?.range.lowerBound ?? 0, Int(31 * Pulse.rate))
        orders = []
        player.speed = 1.5
        try await wait("faster") { orders.last?.rate == 1.5 }
        let fast = try await inTime("also when it's faster")
        player.speed = 1

        player.pause()
        try await wait("nothing is felt when nothing is heard", 5) { !haptics.isFelt }
        player.resume()
        try await wait("on it goes", 15) { haptics.isFelt }
        // On the lock screen the system takes over, by the number of the recording. Never both.
        XCTAssertNil(haptics.code(of: tune))
        haptics.pretend("USUG11904206", for: tune, isAway: true)
        XCTAssertFalse(haptics.isFelt)
        XCTAssertEqual(haptics.code(of: tune), "USUG11904206")
        player.tellSystem()
        if #available(iOS 18.0, *) { XCTAssertEqual(MPNowPlayingInfoCenter.default().nowPlayingInfo?[MPNowPlayingInfoPropertyInternationalStandardRecordingCode] as? String, "USUG11904206") }
        haptics.pretend("USUG11904206", for: tune, isAway: false)
        XCTAssertTrue(haptics.isFelt)
        XCTAssertNil(haptics.code(of: tune))
        haptics.isOn = false
        XCTAssertFalse(haptics.isFelt)
        XCTAssertNil(haptics.code(of: tune))
        print("CHECKED music haptics with the player: \(Int(first * 1000)) ms off, \(Int(jump * 1000)) after a jump, \(Int(fast * 1000)) at one and a half times the speed")
    }

    func testRecordingsHaveNumbers() async throws {
        let tune = Tune(kind: "song", source: "match", key: "blinding lights", title: "Blinding Lights", artist: "The Weeknd")
        guard let code = await Recording.code(of: tune, 200) else { throw XCTSkip("the site didn't answer") }
        print("CHECKED music recording: \(code)")
        XCTAssertNotNil(code.range(of: "^[A-Z]{2}[A-Z0-9]{3}[0-9]{7}$", options: .regularExpression), code)
        let wrong = await Recording.code(of: tune, 911)
        XCTAssertNil(wrong, "a version that's much longer is another recording")
    }
}

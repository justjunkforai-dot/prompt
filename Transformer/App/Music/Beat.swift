import Combine
import QuartzCore
import UIKit

/// What moves with a song, fifty times a second: four parts of its sound, and how loud it is.
struct Pulse: Equatable {
    static let rate = 50.0
    /// Bass, low middle, high middle and treble. A drum is a peak in here that fades quickly.
    let bands: [[Float]]
    let level: [Float]
    /// Nobody draws the shape of a mix that goes on for hours, so only its start was looked at.
    var isWhole = true

    /// Listens through a file, which takes a moment. Nil when there's nothing to hear in it.
    static func read(_ path: String) -> Pulse? {
        let room = Int(rate) * 60 * 20
        var bytes = [UInt8](repeating: 0, count: room * 5)
        let count = Int(af_pulse(path, &bytes, Int32(room)))
        guard count > 1 else { return nil }
        let small: [Float] = (0..<256).map { Float($0) / 255 }
        var lines: [[Float]] = []
        for part in 0..<5 {
            var line = [Float](repeating: 0, count: count)
            for n in 0..<count { line[n] = small[Int(bytes[n * 5 + part])] }
            lines.append(line)
        }
        let level = lines.removeLast()
        return Pulse(bands: lines, level: level, isWhole: count < room)
    }

    /// The whole song in a few bars, from 0 to 1.
    func wave(_ count: Int) -> [Float] {
        guard count > 0 else { return [] }
        guard isWhole, !level.isEmpty else { return [Float](repeating: 0.3, count: count) }
        let step = Double(level.count) / Double(count)
        var bars: [Float] = []
        for bar in 0..<count {
            let from = min(level.count - 1, Int(Double(bar) * step))
            let to = min(level.count, max(from + 1, Int(Double(bar + 1) * step)))
            var peak: Float = 0, sum: Float = 0
            for value in level[from..<to] { peak = max(peak, value); sum += value * value }
            let usual: Float = (sum / Float(to - from)).squareRoot()
            bars.append(usual * 0.65 + peak * 0.35)
        }
        // Today's songs are loud from start to end. What makes them different is stretched a little.
        let most = max(bars.max() ?? 0, 0.01)
        return bars.map { bar in
            let part: Float = bar / most
            return max(0.06, part * (0.45 + 0.55 * part))
        }
    }
}

/// The beat of what plays, as animations that are in step with the sound. The sound itself is never touched: the file is listened to on the side.
@MainActor
final class Beat: ObservableObject {
    static let shared = Beat()
    /// Of the song that plays. Nil when it isn't known, like for songs that come straight from an address.
    @Published private(set) var pulse: Pulse?
    /// Goes up whenever running animations have to start again: another song, a jump, pause, a new speed, or the end of what was prepared.
    @Published private(set) var turn = 0
    /// What the player says: which second is heard, and how fast it goes on (0: silence). Nil while it doesn't know.
    var ask: () -> (time: Double, rate: Double)? = { (0, 0) }

    /// At this moment of the screen's clock, this second of the song was heard.
    private var anchor: (moment: Double, time: Double, rate: Double)?
    /// The second at which the running animations were made.
    private var made = 0.0
    private(set) var file: String?
    private var known: [(file: String, pulse: Pulse?)] = []
    private var studies: [String: Task<Pulse?, Never>] = [:]
    private var again: Task<Void, Never>?
    private var isAway = false
    private var watching: Set<AnyCancellable> = []
    /// This many seconds are handed over at a time.
    private static let stretch = 60.0
    private static let ear = Ear()

    /// One song at a time.
    private actor Ear { func hear(_ path: String) -> Pulse? { Task.isCancelled ? nil : Pulse.read(path) } }

    private init() {
        let center = NotificationCenter.default
        center.publisher(for: UIApplication.didEnterBackgroundNotification).sink { [weak self] _ in self?.isAway = true }.store(in: &watching)
        center.publisher(for: UIApplication.willEnterForegroundNotification).sink { [weak self] _ in self?.comeBack() }.store(in: &watching)
    }

    /// Sound comes out right now, and it's known what's in it.
    var isLive: Bool { position != nil }

    /// It never got a file to listen to.
    var isDeaf: Bool { file == nil }

    /// Which second is heard now. Nil when nothing is, or nothing is known about it.
    private var position: Double? {
        guard let anchor, let pulse else { return nil }
        let time = expected(anchor)
        return time < Double(pulse.level.count - 1) / Pulse.rate ? max(0, time) : nil
    }
    /// The same, and how fast it goes on, for what keeps time by itself.
    var pace: (time: Double, rate: Double)? {
        guard let position, let anchor else { return nil }
        return (position, anchor.rate)
    }
    private func expected(_ anchor: (moment: Double, time: Double, rate: Double)) -> Double { anchor.time + (CACurrentMediaTime() - anchor.moment) * anchor.rate }

    /// How strong a part of the sound is at this moment, from 0 to 1.
    func strength(_ band: Int) -> CGFloat {
        guard let position, let pulse, pulse.bands.indices.contains(band) else { return 0 }
        let line = pulse.bands[band], place = position * Pulse.rate, n = min(line.count - 2, Int(place))
        let part = CGFloat(place - Double(n))
        return CGFloat(line[n]) * (1 - part) + CGFloat(line[n + 1]) * part
    }

    /// Lets something move with one part of the sound, for the next minute. The system plays it by itself, at every frame the screen has.
    func dance(_ keyPath: String, band: Int, from low: CGFloat, to high: CGFloat) -> CAAnimation? {
        guard let anchor, let position, let pulse, pulse.bands.indices.contains(band) else { return nil }
        let line = pulse.bands[band]
        let first = max(0, min(line.count - 2, Int(position * Pulse.rate) - 1))
        let last = min(line.count - 1, first + Int(Self.stretch * Pulse.rate))
        let base = Float(low), more = Float(high - low)
        let dance = CAKeyframeAnimation(keyPath: keyPath)
        dance.values = line[first...last].map { NSNumber(value: base + more * $0) }
        dance.calculationMode = .linear
        dance.duration = Double(last - first) / Pulse.rate
        dance.speed = Float(anchor.rate)
        // The first of these values belongs to a moment that's just over.
        let ago = anchor.time - Double(first) / Pulse.rate
        dance.beginTime = anchor.moment - ago / anchor.rate
        dance.fillMode = .both
        dance.isRemovedOnCompletion = false
        dance.preferredFrameRateRange = Frames.full
        return dance
    }

    // MARK: What the player tells

    /// Another song starts, or the same one from elsewhere. Without a file nothing is known about it.
    func play(_ new: String?) {
        guard new != file || new != nil && pulse == nil else { return }
        // Where the song before was says nothing about this one.
        if new != file { anchor = nil }
        file = new
        for (path, study) in studies where path != new { study.cancel(); studies[path] = nil }
        guard let new else {
            guard pulse != nil else { return }
            pulse = nil
            return start()
        }
        if let ready = known.first(where: { $0.file == new }) {
            guard ready.pulse != nil || pulse != nil else { return }
            pulse = ready.pulse
            return start()
        }
        if pulse != nil { pulse = nil; start() }
        guard !isAway else { return }  // nobody would see it
        let study = study(new)
        Task(priority: .utility) {
            let found = await study.value
            guard file == new, let found, pulse == nil else { return }
            pulse = found
            start()
            check()
        }
    }

    /// The next song, so that it's known when it starts.
    func prepare(_ next: String) {
        guard !isAway, !known.contains(where: { $0.file == next }) else { return }
        _ = study(next)
    }

    private func study(_ path: String) -> Task<Pulse?, Never> {
        if let running = studies[path], !running.isCancelled { return running }
        let study = Task(priority: .utility) { () -> Pulse? in
            // Whoever leafs through songs doesn't need all of them listened to.
            try? await Task.sleep(nanoseconds: 200_000_000)
            guard !Task.isCancelled else { return nil }
            let found = await Self.ear.hear(path)
            // One that was called off says nothing about the file.
            if found != nil || !Task.isCancelled {
                known.removeAll { $0.file == path }
                known.append((path, found))
                if known.count > 8 { known.removeFirst() }
            }
            if !Task.isCancelled { studies[path] = nil }
            return found
        }
        studies[path] = study
        return study
    }

    /// Looks where the song is, and starts the animations again when they'd be out of step.
    func check() { check(within: 0.06) }

    private func check(within limit: Double) {
        guard let now = ask() else { return }
        guard now.rate > 0 else {
            again?.cancel()
            guard anchor != nil else { return }
            anchor = nil
            return start()
        }
        if let anchor, anchor.rate == now.rate, abs(expected(anchor) - now.time) < limit {
            // Before the animations run out, there are new ones. When nothing more is known about the sound, they end.
            let end = Double(pulse?.level.count ?? 0) / Pulse.rate
            if now.time > made + Self.stretch - 10 || made < end && now.time >= end { start() }
            return
        }
        anchor = (CACurrentMediaTime(), now.time, now.rate)
        start()
        // Right after a start the player doesn't know it exactly yet.
        guard limit > 0.03 else { return }
        again?.cancel()
        again = Task { [weak self] in
            for wait in [0.15, 0.35] {
                try? await Task.sleep(nanoseconds: UInt64(wait * 1e9))
                guard !Task.isCancelled else { return }
                self?.check(within: 0.025)
            }
        }
    }

    private func start() {
        if let anchor { made = expected(anchor) }
        if !isAway { turn += 1 }
    }

    private func comeBack() {
        isAway = false
        if pulse == nil, let file { play(file) }
        check()
        turn += 1
    }
}

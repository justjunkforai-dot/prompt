import Combine
import CoreHaptics
import MediaAccessibility
import QuartzCore
import SwiftUI

/// A stretch of a song for the fingers: taps where the drums are, and a hum that swells with the sound.
struct Feeling: Equatable, Sendable {
    enum Part: String, CaseIterable, Identifiable, Sendable {
        case whole, beat, voice
        var id: String { rawValue }
        var name: String { self == .whole ? "Whole song" : self == .beat ? "Drums and bass" : "Voice and melody" }
    }
    struct Hit: Equatable, Sendable {
        /// In seconds of the song, from the start of the stretch.
        var time: Double
        var strength: Float
        /// 0 is a thud, 1 a click.
        var sharpness: Float
    }

    private(set) var hits: [Hit] = []
    /// How strong and how sharp the hum is, every `Feeling.step` seconds.
    private(set) var hum: [Float] = [], edge: [Float] = []
    private(set) var length = 0.0

    private static let stride = 3
    static let step = Double(stride) / Pulse.rate

    /// `range` counts in pulses.
    init(_ pulse: Pulse, _ range: Range<Int>, _ part: Part) {
        let bands = pulse.bands, level = pulse.level, all = range.clamped(to: 0..<level.count)
        guard bands.count == 4, all.count > 1 else { return }
        length = Double(all.count) / Pulse.rate

        var found: [(place: Int, strength: Float, sharpness: Float)] = []
        func listen(_ band: Int, least: Float, _ base: Float, _ more: Float, _ sharpness: Float) {
            for peak in Self.peaks(bands[band], all, least) { found.append((peak.place, base + more * min(1, peak.height), sharpness)) }
        }
        switch part {
        case .whole:
            listen(0, least: 0.3, 0.45, 0.55, 0.15)
            listen(1, least: 0.3, 0.15, 0.3, 0.35)
            listen(2, least: 0.3, 0.25, 0.4, 0.55)
            listen(3, least: 0.14, 0.1, 0.22, 0.95)
        case .beat:
            listen(0, least: 0.25, 0.5, 0.5, 0.12)
            listen(2, least: 0.45, 0.25, 0.45, 0.6)
        case .voice:
            listen(1, least: 0.2, 0.25, 0.5, 0.3)
            listen(2, least: 0.35, 0.12, 0.25, 0.5)
        }
        found.sort { $0.place < $1.place }
        // What comes at the same time is one tap for a finger. The strongest decides when it comes, and mostly what it's like.
        var taps: [(place: Int, strength: Float, sharpness: Float)] = [], n = 0
        while n < found.count {
            var end = n + 1
            while end < found.count, found[end].place - found[n].place < 3 { end += 1 }
            var first = found[n], sum: Float = 0, weight: Float = 0, sharp: Float = 0
            for one in found[n..<end] {
                if one.strength > first.strength { first = one }
                let cube = one.strength * one.strength * one.strength
                sum += one.strength
                weight += cube
                sharp += cube * one.sharpness
            }
            taps.append((first.place, min(1, first.strength + (sum - first.strength) * 0.15), weight > 0 ? sharp / weight : first.sharpness))
            n = end
        }
        hits = taps.map { tap in
            // Quiet parts are gentler.
            let loud: Float = min(1, level[tap.place] * 1.3)
            return Hit(time: Double(tap.place - all.lowerBound) / Pulse.rate, strength: min(1, tap.strength * (0.5 + 0.5 * loud)), sharpness: tap.sharpness)
        }

        for place in Swift.stride(from: all.lowerBound, through: all.upperBound, by: Self.stride) {
            let near = max(0, min(place, level.count - 1) - 1)...min(level.count - 1, place + 1)
            func mean(_ line: [Float]) -> Float { near.reduce(Float(0)) { $0 + line[$1] } / Float(near.count) }
            let loud = mean(level), bass = mean(bands[0]), middle = mean(bands[1])
            switch part {
            case .whole: hum.append(loud * (0.25 + 0.75 * max(bass * 0.85, middle)) * 0.5)
            case .beat: hum.append(loud * bass * 0.45)
            case .voice: hum.append(loud * (0.15 + 0.85 * middle) * 0.75)
            }
            edge.append(0.08 + 0.4 * mean(bands[2]))
        }
    }

    /// Where a line jumps up. The top of the jump is where the drum is. Heights are measured against what's around: 1 is as high as the others.
    static func peaks(_ line: [Float], _ range: Range<Int>, _ least: Float) -> [(place: Int, height: Float)] {
        var found: [(place: Int, height: Float)] = []
        // Looks a little over both edges, so that nothing is lost or doubled between two stretches.
        var n = max(1, range.lowerBound - 8)
        let end = min(line.count - 1, range.upperBound + 8), reach = Int(1.5 * Pulse.rate)
        while n <= end {
            if line[n] > line[n - 1] + 0.01 {
                let foot = line[n - 1], start = n
                while n < end, line[n + 1] > line[n] + 0.01 { n += 1 }
                // What takes longer isn't a drum but something that swells.
                if n - start <= 5, range.contains(n) {
                    // Against the quieter side, or the first seconds after a loud part would be lost.
                    let before = line[max(0, n - reach)...n].max() ?? 0, after = line[n...min(line.count - 1, n + reach)].max() ?? 0
                    let top = max(0.2, min(before, after))
                    if line[n] - foot >= least * top { found.append((n, line[n] / top)) }
                }
            }
            n += 1
        }
        return found
    }

    /// The same for the machine in the phone.
    func patterns(strength: Float, rate: Double) throws -> [CHHapticPattern] {
        var all: [CHHapticPattern] = []
        if !hits.isEmpty {
            all.append(try CHHapticPattern(events: hits.map { hit in
                CHHapticEvent(eventType: .hapticTransient, parameters: [.init(parameterID: .hapticIntensity, value: hit.strength * strength), .init(parameterID: .hapticSharpness, value: hit.sharpness)], relativeTime: hit.time / rate)
            }, parameterCurves: []))
        }
        if hum.count > 1, (hum.max() ?? 0) > 0.02 {
            let whole = CHHapticEvent(eventType: .hapticContinuous, parameters: [.init(parameterID: .hapticIntensity, value: 1), .init(parameterID: .hapticSharpness, value: 0)], relativeTime: 0, duration: length / rate)
            let step = Self.step / rate
            all.append(try CHHapticPattern(events: [whole], parameterCurves: Self.curves(.hapticIntensityControl, hum.map { $0 * strength }, step) + Self.curves(.hapticSharpnessControl, edge, step)))
        }
        return all
    }

    /// One curve can't have more than sixteen points, so it takes several.
    private static func curves(_ what: CHHapticDynamicParameter.ID, _ line: [Float], _ step: Double) -> [CHHapticParameterCurve] {
        Swift.stride(from: 0, to: line.count - 1, by: 15).map { first in
            let last = min(line.count - 1, first + 15)
            let points = (first...last).map { CHHapticParameterCurve.ControlPoint(relativeTime: Double($0 - first) * step, value: line[$0]) }
            return CHHapticParameterCurve(parameterID: what, controlPoints: points, relativeTime: Double(first) * step)
        }
    }

    /// A few bars to try it with.
    static let demo: Pulse = {
        let count = Int(4 * Pulse.rate)
        func line(_ gap: Int, _ first: Int, _ fall: Float, _ high: Float) -> [Float] {
            (0..<count).map { n in n < first ? 0 : high * exp(-Float((n - first) % gap) / Float(Pulse.rate) / fall) }
        }
        let voice: [Float] = (0..<count).map { n in 0.5 + 0.45 * sin(Float(n) / Float(count) * 4 * .pi) }
        return Pulse(bands: [line(25, 5, 0.24, 1), voice, line(50, 30, 0.17, 0.95), line(12, 5, 0.14, 0.7)], level: [Float](repeating: 0.85, count: count))
    }()
}

/// The part of the phone that taps. Away from the main thread, so that it never costs a picture on the screen.
private actor Motor {
    private var engine: CHHapticEngine?
    private var isRunning = false
    private var players: [(player: CHHapticAdvancedPatternPlayer, end: Double)] = []
    /// Goes up when something else is to be felt. Whatever belongs to an older one comes too late.
    private var wave = 0
    private let lost: @Sendable () -> Void

    init(lost: @escaping @Sendable () -> Void) { self.lost = lost }

    func play(_ order: MusicHaptics.Order) {
        guard order.wave >= wave else { return }
        silence(order.wave)
        do {
            let engine = try running()
            var range = order.range, moment = order.moment
            let now = CACurrentMediaTime()
            players.removeAll { $0.end < now }
            if moment < now + 0.01 {
                // Waking the motor up took a while. What's over by now is left out.
                let steps = Int(((now + 0.03 - moment) * order.rate * Pulse.rate).rounded(.up))
                guard range.count > steps + 2 else { return }
                range = (range.lowerBound + steps)..<range.upperBound
                moment += Double(steps) / Pulse.rate / order.rate
            }
            let feeling = Feeling(order.pulse, range, order.part)
            for pattern in try feeling.patterns(strength: order.strength, rate: order.rate) {
                let player = try engine.makeAdvancedPlayer(with: pattern)
                try player.start(atTime: engine.currentTime + max(0, moment - CACurrentMediaTime()))
                players.append((player, moment + feeling.length / order.rate + 0.2))
            }
        } catch {
            #if DEBUG
            print("HAPTICS don't work: \(error)")
            #endif
            isRunning = false
            engine = nil
        }
    }

    func silence(_ new: Int) {
        guard new > wave else { return }
        wave = new
        for (player, _) in players {
            player.isMuted = true
            try? player.stop(atTime: CHHapticTimeImmediate)
            try? player.cancel()
        }
        players = []
    }

    /// Lets the motor sleep, unless there's something new to do.
    func rest(_ old: Int) {
        guard old == wave, isRunning else { return }
        engine?.stop()
        isRunning = false
    }

    private func running() throws -> CHHapticEngine {
        if let engine, isRunning { return engine }
        let engine = try self.engine ?? Self.make { [weak self] in
            guard let self else { return }
            Task { await self.stopped() }
        }
        self.engine = engine
        try engine.start()
        isRunning = true
        return engine
    }

    /// The system took it away, for a call for example.
    private func stopped() {
        guard isRunning else { return }
        isRunning = false
        players = []
        lost()
    }

    /// It reports on threads of its own.
    nonisolated private static func make(_ stopped: @escaping @Sendable () -> Void) throws -> CHHapticEngine {
        let engine = try CHHapticEngine()
        engine.playsHapticsOnly = true
        engine.stoppedHandler = { _ in stopped() }
        engine.resetHandler = { stopped() }
        return engine
    }
}

/// Music to feel. Every song whose file is on the phone can be felt, because its own sound says where the taps belong.
@MainActor
final class MusicHaptics: ObservableObject {
    static let shared = MusicHaptics()

    /// A stretch of a song to be felt from a certain moment on.
    struct Order: Sendable {
        var wave: Int, pulse: Pulse, range: Range<Int>, part: Feeling.Part, strength: Float, rate: Double, moment: Double
    }

    @Published var isOn: Bool { didSet { guard isOn != oldValue else { return }; save("haptics", isOn); refresh(anew: true); prepare() } }
    @Published var part: Feeling.Part { didSet { save("haptics-part", part.rawValue); refresh(anew: true) } }
    @Published var strength: Double { didSet { save("haptics-strength", strength) } }
    /// For those who feel it before they hear it, or after. In seconds.
    @Published var shift: Double { didSet { save("haptics-shift", shift) } }
    /// Something is felt right now.
    @Published private(set) var isFelt = false

    static let isPossible = CHHapticEngine.capabilitiesForHardware().supportsHaptics
    /// Computers that take pictures of the app don't have a motor, but should show the button.
    static var isOffered: Bool {
        #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("-samples") { return true }
        #endif
        return isPossible
    }
    /// The one Control Center has, where iOS knows it.
    static let symbol = UIImage(systemName: "apple.haptics.and.music.note") != nil ? "apple.haptics.and.music.note" : "iphone.radiowaves.left.and.right"
    static let symbolOff = UIImage(systemName: "apple.haptics.and.music.note.slash") != nil ? "apple.haptics.and.music.note.slash" : symbol

    /// For the tests, which have no motor: gets everything that would be felt.
    var listener: ((Order) -> Void)?

    private lazy var motor = Motor { Task { @MainActor in MusicHaptics.shared.refresh(anew: true) } }
    private var loop: Task<Void, Never>?
    private var wave = 0
    /// What the running stretch goes by.
    private var base: (moment: Double, time: Double, rate: Double, file: String?)?
    private(set) var isAway = false
    private var fetching: Task<Void, Never>?, looking: Task<Void, Never>?
    private var codes: [String: String] = [:]
    private var watching: Set<AnyCancellable> = []
    private let store = UserDefaults.standard

    private init() {
        isOn = store.bool(forKey: "haptics")
        part = store.string(forKey: "haptics-part").flatMap(Feeling.Part.init) ?? .whole
        strength = store.object(forKey: "haptics-strength") as? Double ?? 0.85
        shift = store.double(forKey: "haptics-shift")
        let center = NotificationCenter.default
        Beat.shared.$turn.dropFirst().receive(on: DispatchQueue.main).sink { [weak self] _ in self?.refresh() }.store(in: &watching)
        center.publisher(for: UIApplication.didEnterBackgroundNotification).sink { [weak self] _ in self?.away(true) }.store(in: &watching)
        center.publisher(for: UIApplication.willEnterForegroundNotification).sink { [weak self] _ in self?.follow(); self?.away(false) }.store(in: &watching)
        if #available(iOS 18.0, *) {
            center.publisher(for: MAMusicHapticsManager.activeStatusDidChangeNotification).receive(on: DispatchQueue.main).sink { [weak self] _ in self?.follow() }.store(in: &watching)
        }
        // Not right here: this may have been asked for by the player while that one is still being made.
        DispatchQueue.main.async { [weak self] in self?.follow() }
    }

    private func save(_ key: String, _ value: Any) { store.set(value, forKey: key) }

    // MARK: The button in Control Center

    /// Whether Music Haptics is on for the whole phone.
    static var isOnInControlCenter: Bool {
        if #available(iOS 18.0, *) { return MAMusicHapticsManager.shared.isActive }
        return false
    }

    /// Whoever switches it there means this app as well. It can still be switched here on its own.
    private func follow() {
        let new = Self.isOnInControlCenter, old = store.object(forKey: "haptics-system") as? Bool
        guard new != old else { return }
        save("haptics-system", new)
        if new || old != nil { isOn = new }
        prepare()
    }

    // MARK: Taps in time

    private func away(_ now: Bool) {
        guard isAway != now else { return }
        isAway = now
        refresh(anew: true)
        Player.shared.tellSystem()
    }

    /// Starts again when what's felt isn't what's heard any more.
    func refresh(anew: Bool = false) {
        let beat = Beat.shared
        guard isOn, !isAway, Self.isPossible || listener != nil, beat.pulse != nil, let pace = beat.pace else { return stop() }
        let now = CACurrentMediaTime()
        if !anew, loop != nil, let base, base.rate == pace.rate, base.file == beat.file, abs(base.time + (now - base.moment) * base.rate - pace.time) < 0.02 { return }
        base = (now, pace.time, pace.rate, beat.file)
        wave += 1
        loop?.cancel()
        let mine = wave, first = Int(((pace.time + 0.1 * pace.rate) * Pulse.rate).rounded(.up))
        loop = Task { await run(mine, from: first) }
        if !isFelt { isFelt = true }
    }

    private func stop() {
        guard loop != nil else { return }
        loop?.cancel()
        loop = nil
        base = nil
        isFelt = false
        wave += 1
        let mine = wave
        guard Self.isPossible else { return }
        Task { [motor] in
            await motor.silence(mine)
            try? await Task.sleep(nanoseconds: 4_000_000_000)
            await motor.rest(mine)
        }
    }

    /// Hands over a few seconds at a time, a little ahead of the sound.
    private func run(_ mine: Int, from first: Int) async {
        var next = first
        while !Task.isCancelled, let pulse = Beat.shared.pulse, let pace = Beat.shared.pace {
            let now = CACurrentMediaTime(), place = Double(next) / Pulse.rate
            if place < pace.time + 3 * pace.rate, next < pulse.level.count - 1 {
                let range = next..<min(pulse.level.count, next + Int(6 * Pulse.rate))
                let order = Order(wave: mine, pulse: pulse, range: range, part: part, strength: Float(strength), rate: pace.rate, moment: now + (place - pace.time) / pace.rate + shift)
                if let listener { listener(order) } else { await motor.play(order) }
                next = range.upperBound
            }
            try? await Task.sleep(nanoseconds: 700_000_000)
        }
    }

    /// Plays a few bars without music.
    func demonstrate() {
        guard !isFelt, Self.isPossible else { return }
        wave += 1
        let order = Order(wave: wave, pulse: Feeling.demo, range: 0..<Feeling.demo.level.count, part: part, strength: Float(strength), rate: 1, moment: CACurrentMediaTime() + 0.1)
        Task { [motor] in
            await motor.play(order)
            try? await Task.sleep(nanoseconds: 7_000_000_000)
            await motor.rest(order.wave)
        }
    }

    // MARK: What a song needs for it

    /// Called when a song starts, and when this is switched on.
    func prepare() {
        fetching?.cancel()
        looking?.cancel()
        guard let tune = Player.shared.tune, !tune.isLive else { return }
        // A song that had to start at once isn't the original yet. Next time it is.
        let isBetter = SoundQuality.chosen == .original && !SoundQuality.isMobile
        guard isOn || isBetter else { return }
        // Without its file nobody knows what's in a song. It's fetched on the side, unless data is to be saved.
        let quality = SoundQuality.chosen
        if isOn && Self.isPossible || isBetter, tune.source != "file", quality != .small, quality == .original || !SoundQuality.isMobile {
            fetching = Task {
                try? await Task.sleep(nanoseconds: 5_000_000_000)
                guard !Task.isCancelled, Beat.shared.isDeaf || isBetter, !Player.shared.showsVideo, !Offline.shared.isOn, SongCache.find(tune, quality)?.file == nil else { return }
                if let ready = try? await Music.stock(tune, into: SongCache.folder(tune, quality)) {
                    SongCache.remember(ready, as: tune, quality)
                    Task.detached(priority: .background) { SongCache.prune(keeping: [SongCache.folder(tune, quality)]) }
                }
            }
        }
        // Apple's own haptics go by the number of the recording. They go on when the screen is locked.
        guard isOn, Self.isOnInControlCenter, codes[tune.id] == nil else { return }
        looking = Task {
            try? await Task.sleep(nanoseconds: 1_500_000_000)
            guard !Task.isCancelled, let code = await Recording.code(of: tune, Player.shared.clock.length), !Task.isCancelled else { return }
            codes[tune.id] = code
            Player.shared.tellSystem()
        }
    }

    /// For the system, which plays its own haptics to songs it knows. Only when nothing comes from here, or both would be felt.
    func code(of tune: Tune) -> String? { isOn && (isAway || Beat.shared.isDeaf) ? codes[tune.id] : nil }

    #if DEBUG
    func pretend(_ code: String?, for tune: Tune, isAway: Bool) { codes[tune.id] = code; self.isAway = isAway; refresh(anew: true) }
    #endif
}

/// Every recording has a number that's the same everywhere (ISRC). Deezer's public list knows it.
enum Recording {
    private struct Page: Decodable { var data: [Song]? }
    private struct Song: Decodable {
        struct Artist: Decodable { var name: String? }
        var id: Int, title: String?, duration: Double?, isrc: String?, artist: Artist?
    }

    private static func ask<T: Decodable>(_ path: String, _ query: String? = nil) async -> T? {
        guard var address = URLComponents(string: "https://api.deezer.com/" + path) else { return nil }
        if let query { address.queryItems = [.init(name: "q", value: query), .init(name: "limit", value: "12")] }
        guard let url = address.url, let answer = try? await URLSession.shared.data(from: url) else { return nil }
        return try? JSONDecoder().decode(T.self, from: answer.0)
    }

    static func code(of tune: Tune, _ length: Double) async -> String? {
        guard let artist = Taste.artists(tune).first else { return nil }
        let name = Taste.song(tune), title = tune.title.replacingOccurrences(of: "\"", with: ""), seconds = length > 0 ? length : tune.duration ?? 0
        for query in ["artist:\"\(artist)\" track:\"\(title)\"", "\(artist) \(title)"] {
            let page: Page? = await ask("search", query)
            // The same words can belong to a live version. Its length gives it away.
            let song = page?.data?.first { song in
                guard let other = ListReader.tune(song.title, song.artist?.name), Taste.song(other) == name else { return false }
                return abs((song.duration ?? 0) - seconds) <= 3
            }
            guard let song else { continue }
            if let code = song.isrc { return code }
            let whole: Song? = await ask("track/\(song.id)")
            return whole?.isrc
        }
        return nil
    }
}

// MARK: On screen

/// A ring that jumps with the bass, behind the button.
struct Thump: UIViewRepresentable {
    final class Ring: UIView {
        private let ring = CALayer()
        private var watching: AnyCancellable?
        var isOn = false { didSet { if isOn != oldValue { dance() } } }

        override init(frame: CGRect) {
            super.init(frame: frame)
            isUserInteractionEnabled = false
            ring.borderColor = UIColor.white.cgColor
            ring.borderWidth = 1.5
            ring.opacity = 0
            layer.addSublayer(ring)
            watching = Beat.shared.$turn.dropFirst().receive(on: DispatchQueue.main).sink { [weak self] _ in self?.dance() }
        }
        required init?(coder: NSCoder) { fatalError("not used") }

        override func layoutSubviews() {
            super.layoutSubviews()
            CATransaction.begin()
            CATransaction.setDisableActions(true)
            ring.bounds = bounds
            ring.position = CGPoint(x: bounds.midX, y: bounds.midY)
            ring.cornerRadius = bounds.width / 2
            CATransaction.commit()
        }
        override func didMoveToWindow() { super.didMoveToWindow(); dance() }

        private func dance() {
            ring.removeAllAnimations()
            guard isOn, window != nil, !UIAccessibility.isReduceMotionEnabled else { return }
            if let size = Beat.shared.dance("transform.scale", band: 0, from: 0.98, to: 1.34) { ring.add(size, forKey: "size") }
            if let light = Beat.shared.dance("opacity", band: 0, from: 0, to: 0.75) { ring.add(light, forKey: "light") }
        }
    }
    let isOn: Bool
    func makeUIView(context: Context) -> Ring { let ring = Ring(); ring.isOn = isOn; return ring }
    func updateUIView(_ ring: Ring, context: Context) { ring.isOn = isOn }
}

struct HapticsSettings: View {
    @ObservedObject private var haptics = MusicHaptics.shared

    private var about: String {
        guard MusicHaptics.isPossible else { return "This device has no motor for it. iPhones have one." }
        var text = "It's worked out on the phone from the song's own file, so it works with any song that has one. Live radio and videos don't."
        if #available(iOS 18.0, *) { text += " While the screen is locked, Apple's own Music Haptics takes over for songs it knows, if it's on in Control Center. To find them, the names of songs you play are looked up at Deezer." }
        return text
    }

    var body: some View {
        if MusicHaptics.isOffered {
            Section {
                Toggle(isOn: $haptics.isOn) {
                    VStack(alignment: .leading, spacing: 3) { Text("Feel the music"); Text("The phone taps and hums along with the song. The Music Haptics button in Control Center switches it too.").font(.footnote).foregroundStyle(.secondary) }
                }
                .accessibilityIdentifier("haptics-switch")
                if haptics.isOn {
                    Picker("What you feel", selection: $haptics.part) { ForEach(Feeling.Part.allCases) { Text($0.name).tag($0) } }.accessibilityIdentifier("haptics-part")
                    slider("Strength", $haptics.strength, 0.3...1, "\(Int((haptics.strength * 100).rounded())) %")
                    slider("Timing", $haptics.shift, -0.3...0.3, haptics.shift == 0 ? "In time" : String(format: "%+ld ms", Int((haptics.shift * 1000).rounded())))
                    if !haptics.isFelt { Button { haptics.demonstrate() } label: { Label("Try it without music", systemImage: "hand.tap") }.disabled(!MusicHaptics.isPossible) }
                }
            } header: { Text("Music Haptics") } footer: { Text(about) }
        }
    }

    private func slider(_ name: String, _ value: Binding<Double>, _ range: ClosedRange<Double>, _ text: String) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack { Text(name); Spacer(); Text(text).foregroundStyle(.secondary).monospacedDigit() }
            Slider(value: value, in: range, step: name == "Timing" ? 0.02 : 0.05) { Text(name) } onEditingChanged: { if !$0 { haptics.refresh(anew: true) } }
                .tint(Color(white: 0.7)).accessibilityIdentifier("haptics-" + name.lowercased()).accessibilityValue(text)
        }
    }
}

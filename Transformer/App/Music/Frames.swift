import SwiftUI
import UIKit.UIGestureRecognizerSubclass

/// Whoever wants to know where fingers are, without taking the touch away from anybody.
@MainActor
protocol TouchListener: AnyObject {
    /// The place is in the window.
    func touched(_ phase: UITouch.Phase, _ place: CGPoint)
}

/// Keeps the screen at its full speed. iPhones with a 120 Hz screen fall back to 60 or less whenever they think that nobody would notice; this tells them otherwise.
@MainActor
final class Frames: NSObject, ObservableObject {
    static let shared = Frames()
    #if targetEnvironment(simulator) && arch(x86_64)
    /// Test computers without a graphics chip, which would do nothing else than draw.
    static let full = CAFrameRateRange(minimum: 8, maximum: 20, preferred: 15)
    #else
    static let full = CAFrameRateRange(minimum: 80, maximum: 120, preferred: 120)
    #endif
    /// For what goes on and on. Switched to saving, slow things take it slowly.
    static var endless: CAFrameRateRange { always || full.maximum < 60 ? full : CAFrameRateRange(minimum: 15, maximum: 60, preferred: 30) }
    /// Also while nobody touches anything. Otherwise only while something moves, which is easier on the battery.
    static var always: Bool { UserDefaults.standard.object(forKey: "always-120") as? Bool ?? true }
    /// The most this screen can show.
    static var most: Int { UIScreen.main.maximumFramesPerSecond }

    /// Pictures in the last second, while they're counted.
    @Published private(set) var rate = 0
    /// Shows the number on top of everything.
    @Published var isCounting = UserDefaults.standard.bool(forKey: "frame-meter") {
        didSet { UserDefaults.standard.set(isCounting, forKey: "frame-meter"); begin() }
    }

    struct Touch { var place: CGPoint; var time = Date(); var lasted = 0.0 }
    /// The last few, newest at the end.
    private(set) var touches: [Touch] = []

    private var link: CADisplayLink?
    private var until: CFTimeInterval = 0
    private var holders: Set<String> = []
    private var jobs: [ObjectIdentifier: (serial: Int, job: (CFTimeInterval) -> Bool)] = [:]
    private var serial = 0
    private var counted = 0, since: CFTimeInterval = 0
    private let listeners = NSHashTable<AnyObject>.weakObjects()
    private weak var window: UIWindow?

    // MARK: Moving

    /// Something moves for a while.
    func move(_ seconds: Double = 1.2) {
        until = max(until, CACurrentMediaTime() + seconds)
        begin()
    }

    /// Something moves until further notice.
    func hold(_ who: String, _ on: Bool) {
        if on { holders.insert(who); begin() } else { holders.remove(who) }
    }

    /// Called before every picture, with the time at which it'll be seen, until it returns false.
    func run(_ who: AnyObject, _ job: @escaping (CFTimeInterval) -> Bool) {
        serial += 1
        jobs[ObjectIdentifier(who)] = (serial, job)
        begin()
    }
    func stop(_ who: AnyObject) { jobs[ObjectIdentifier(who)] = nil }

    private func begin() {
        if link == nil {
            let new = CADisplayLink(target: self, selector: #selector(tick))
            new.preferredFrameRateRange = Self.full
            new.add(to: .main, forMode: .common)
            link = new
        }
        guard link?.isPaused == true || since == 0 else { return }
        link?.isPaused = false
        counted = 0
        since = CACurrentMediaTime()
    }

    @objc private func tick(_ link: CADisplayLink) {
        let now = link.targetTimestamp
        // Whoever starts something new while finishing stays in.
        for (who, one) in jobs where !one.job(now) && jobs[who]?.serial == one.serial { jobs[who] = nil }
        counted += 1
        let passed = link.timestamp - since
        if passed >= 0.5 {
            if isCounting { rate = min(Self.most, Int((Double(counted) / passed).rounded())) }
            #if DEBUG
            FrameLog.shared.note(Double(counted) / passed)
            #endif
            counted = 0
            since = link.timestamp
        }
        if now > until, holders.isEmpty, jobs.isEmpty, !isCounting { link.isPaused = true }
    }

    // MARK: Fingers

    func listen(_ who: TouchListener) { listeners.add(who) }

    /// Looks at every touch in this window, and leaves all of them to whom they belong.
    fileprivate func watch(_ window: UIWindow) {
        guard window !== self.window else { return }
        self.window = window
        window.addGestureRecognizer(Bystander { [weak self] phase, place in self?.touched(phase, place) })
    }

    private func touched(_ phase: UITouch.Phase, _ place: CGPoint) {
        // Whatever follows a touch, a spring or a list that rolls on, is over after this.
        move(2)
        if phase == .began { touches = touches.suffix(5) + [Touch(place: place)] } else if !touches.isEmpty { touches[touches.count - 1].lasted = -touches[touches.count - 1].time.timeIntervalSinceNow }
        for case let who as TouchListener in listeners.allObjects { who.touched(phase, place) }
    }
}

/// Sees the first finger and never recognises anything, so it can't get in anyone's way.
private final class Bystander: UIGestureRecognizer {
    private let tell: (UITouch.Phase, CGPoint) -> Void
    private var finger: UITouch?

    init(_ tell: @escaping (UITouch.Phase, CGPoint) -> Void) {
        self.tell = tell
        super.init(target: nil, action: nil)
        cancelsTouchesInView = false
        delaysTouchesBegan = false
        delaysTouchesEnded = false
    }
    override func canPrevent(_ other: UIGestureRecognizer) -> Bool { false }
    override func canBePrevented(by other: UIGestureRecognizer) -> Bool { false }
    override func shouldRequireFailure(of other: UIGestureRecognizer) -> Bool { false }
    override func shouldBeRequiredToFail(by other: UIGestureRecognizer) -> Bool { false }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        guard finger == nil, let new = touches.first else { return }
        finger = new
        tell(.began, new.location(in: nil))
    }
    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent) {
        if let finger, touches.contains(finger) { tell(.moved, finger.location(in: nil)) }
    }
    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) { over(touches, .ended, event) }
    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) { over(touches, .cancelled, event) }
    private func over(_ touches: Set<UITouch>, _ phase: UITouch.Phase, _ event: UIEvent) {
        if let finger, touches.contains(finger) {
            tell(phase, finger.location(in: nil))
            self.finger = nil
        }
        // Done once the last finger is gone: then it starts over.
        if event.allTouches?.allSatisfy({ $0.phase == .ended || $0.phase == .cancelled }) != false { state = .failed }
    }
    override func reset() { finger = nil }
}

/// Finds the window that everything is in.
struct FrameWatch: UIViewRepresentable {
    final class Finder: UIView {
        override func didMoveToWindow() { if let window { Frames.shared.watch(window) } }
    }
    func makeUIView(context: Context) -> Finder {
        let view = Finder()
        view.isUserInteractionEnabled = false
        return view
    }
    func updateUIView(_ view: Finder, context: Context) {}
}

/// How many pictures a second the screen really shows, for whoever wants to see it with their own eyes.
struct FrameMeter: View {
    @ObservedObject private var frames = Frames.shared

    var body: some View {
        if frames.isCounting {
            Text("\(frames.rate) FPS").font(.caption.monospacedDigit().weight(.bold)).foregroundStyle(frames.rate >= Frames.most - 6 ? .white : .yellow)
                .padding(.horizontal, 10).padding(.vertical, 5).background(.black.opacity(0.78), in: Capsule())
                .allowsHitTesting(false).accessibilityIdentifier("frame-meter")
        }
    }
}

/// How it moves, in the music's settings.
struct FrameSettings: View {
    @ObservedObject private var frames = Frames.shared
    @AppStorage("always-120") private var always = true
    @AppStorage("vinyl") private var vinyl = false

    private var about: String {
        if ProcessInfo.processInfo.isLowPowerModeEnabled { return "Low Power Mode is on: iOS then stops at 60 pictures a second in every app." }
        return Frames.most >= 120 ? "This iPhone's screen shows up to 120 pictures a second, and the app uses all of them." : "This iPhone's screen shows \(Frames.most) pictures a second at most, and the app uses all of them. iPhones with ProMotion, like the Pro models since the 13, show 120."
    }

    var body: some View {
        Section {
            Toggle(isOn: $always) { note("Always at full speed", "Also while nobody touches anything. Off, slow movements save battery.") }.accessibilityIdentifier("always-120")
            Toggle(isOn: $frames.isCounting) { note("Show frames per second", "A small number at the top of the screen.") }.accessibilityIdentifier("frame-meter-switch")
            Toggle(isOn: $vinyl) { note("Covers as records", "Or hold the cover in the player for a moment. Turn a record with a finger to wind the song.") }.accessibilityIdentifier("vinyl-switch")
        } header: { Text("Motion") } footer: { Text(about) }
    }

    private func note(_ title: String, _ about: String) -> some View {
        VStack(alignment: .leading, spacing: 3) { Text(title); Text(about).font(.footnote).foregroundStyle(.secondary) }
    }
}

extension CAAnimation {
    /// At the full speed of the screen.
    @discardableResult func smooth() -> Self { preferredFrameRateRange = Frames.full; return self }
}

#if DEBUG
/// For the tests: how long the app was busy between two pictures, written down twice a second together with what was going on.
@MainActor
final class FrameLog {
    static let shared = FrameLog()
    private var started: CFTimeInterval = 0
    private var longest = 0.0, busy = 0.0, late = 0
    private var file: FileHandle?
    private let step = URL(fileURLWithPath: "/tmp/results/step")

    /// Called at the start of the app when there's somebody to read it.
    func begin() {
        let url = URL(fileURLWithPath: "/tmp/results/frames.txt")
        guard file == nil, FileManager.default.fileExists(atPath: "/tmp/results") else { return }
        if !FileManager.default.fileExists(atPath: url.path) { FileManager.default.createFile(atPath: url.path, contents: nil) }
        file = try? FileHandle(forWritingTo: url)
        _ = try? file?.seekToEnd()
        // From waking up until everything is handed over to be drawn.
        let awake = CFRunLoopObserverCreateWithHandler(nil, CFRunLoopActivity.afterWaiting.rawValue, true, -4_000_000) { [weak self] _, _ in MainActor.assumeIsolated { self?.started = CACurrentMediaTime() } }
        let asleep = CFRunLoopObserverCreateWithHandler(nil, CFRunLoopActivity.beforeWaiting.rawValue, true, 4_000_000) { [weak self] _, _ in
            MainActor.assumeIsolated {
                guard let self, self.started > 0 else { return }
                let time = CACurrentMediaTime() - self.started
                self.longest = max(self.longest, time)
                self.busy += time
                if time > 1 / 60.0 { self.late += 1 }
                self.started = 0
            }
        }
        CFRunLoopAddObserver(CFRunLoopGetMain(), awake, .commonModes)
        CFRunLoopAddObserver(CFRunLoopGetMain(), asleep, .commonModes)
    }

    func note(_ rate: Double) {
        guard let file else { return }
        let doing = (try? String(contentsOf: step, encoding: .utf8)) ?? "-"
        let line = String(format: "%@ fps %.0f longest %.1f busy %.0f%% late %d\n", doing, rate, longest * 1000, busy / 0.5 * 100, late)
        try? file.write(contentsOf: Data(line.utf8))
        (longest, busy, late) = (0, 0, 0)
    }
}
#endif

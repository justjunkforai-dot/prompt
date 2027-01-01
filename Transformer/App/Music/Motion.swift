import Combine
import MediaPlayer
import SwiftUI

/// How things move. Few springs, used everywhere, so that the whole app feels like one piece.
enum Motion {
    /// The big player going up and down.
    static let card = Animation.spring(response: 0.5, dampingFraction: 0.87)
    /// The cover, which may bounce a little.
    static let cover = Animation.spring(response: 0.52, dampingFraction: 0.66)
    /// One part of a screen making room for another.
    static let swap = Animation.spring(response: 0.46, dampingFraction: 0.84)
    /// Things under a finger.
    static let touch = Animation.spring(response: 0.3, dampingFraction: 0.62)
    static let fade = Animation.easeInOut(duration: 0.28)
}

/// Small taps in the hand.
@MainActor
enum Feel {
    private static let soft = UIImpactFeedbackGenerator(style: .soft), light = UIImpactFeedbackGenerator(style: .light), pick = UISelectionFeedbackGenerator()
    static func tap() { light.impactOccurred(intensity: 0.7) }
    static func land() { soft.impactOccurred() }
    static func tick() { pick.selectionChanged() }
    static func success() { UINotificationFeedbackGenerator().notificationOccurred(.success) }
}

// MARK: Symbols that move

extension View {
    /// When a symbol becomes another one, it's redrawn stroke by stroke.
    @ViewBuilder func redraws() -> some View { if #available(iOS 17.0, *) { contentTransition(.symbolEffect(.replace)) } else { self } }
}

/// Play and pause, turning into each other.
struct PlayGlyph: View {
    let isPlaying: Bool
    var size: CGFloat = 22

    var body: some View {
        ZStack {
            Image(systemName: "play.fill").scaleEffect(isPlaying ? 0.35 : 1).opacity(isPlaying ? 0 : 1)
            Image(systemName: "pause.fill").scaleEffect(isPlaying ? 1 : 0.35).opacity(isPlaying ? 1 : 0)
        }
        .font(.system(size: size, weight: .bold))
        .animation(.spring(response: 0.34, dampingFraction: 0.64), value: isPlaying)
    }
}

/// The two triangles of "next". On every press they move on by one, and a new one follows.
struct SkipGlyph: View {
    /// Goes up with every press.
    let count: Int
    var size: CGFloat = 22
    var back = false
    @State private var step: CGFloat = 0

    var body: some View {
        let width = size * 0.84
        ZStack {
            triangle.scaleEffect(max(0.01, step), anchor: .leading).opacity(Double(step)).offset(x: width * (-0.5 - (1 - step) * 0.4))
            triangle.offset(x: width * (-0.5 + step))
            triangle.scaleEffect(max(0.01, 1 - step), anchor: .trailing).opacity(Double(1 - step)).offset(x: width * (0.5 + step * 0.4))
        }
        .frame(width: size * 2, height: size * 1.2)
        .scaleEffect(x: back ? -1 : 1)
        .onChange(of: count) { _ in
            // At its end the picture is the same as at its start, so nobody sees this.
            step = 0
            withAnimation(.spring(response: 0.42, dampingFraction: 0.76)) { step = 1 }
        }
    }

    private var triangle: some View { Image(systemName: "play.fill").font(.system(size: size, weight: .bold)) }
}

/// A round glow under the finger, and a spring when it lets go.
struct GlowButton: ButtonStyle {
    var size: CGFloat = 76
    /// Told when the finger goes down and up, for buttons that do more when they're held.
    var pressed: ((Bool) -> Void)?

    func makeBody(configuration: Configuration) -> some View {
        let down = configuration.isPressed
        configuration.label
            .scaleEffect(down ? 0.82 : 1)
            .frame(width: size, height: size)
            .background { Circle().fill(.white.opacity(down ? 0.17 : 0)).scaleEffect(down ? 0.96 : 1.16) }
            .contentShape(Circle())
            .animation(down ? .easeOut(duration: 0.13) : .spring(response: 0.44, dampingFraction: 0.58), value: down)
            .onChange(of: down) { pressed?($0) }
    }
}

/// Next and previous. Held down, they wind through the song.
struct SkipButton: View {
    var back = false
    var size: CGFloat = 30
    var room: CGFloat = 76
    var touched: () -> Void = {}
    @State private var count = 0
    @State private var winding: Task<Void, Never>?
    @State private var wound = false

    var body: some View {
        Button {
            guard !wound else { return wound = false }
            count += 1
            touched()
            Feel.tap()
            if back { Player.shared.previous() } else { Player.shared.next() }
        } label: { SkipGlyph(count: count, size: size, back: back) }
            .buttonStyle(GlowButton(size: room) { down in
                winding?.cancel()
                guard down else { return }
                wound = false
                winding = Task {
                    try? await Task.sleep(nanoseconds: 550_000_000)
                    while !Task.isCancelled {
                        wound = true
                        touched()
                        Feel.tick()
                        Player.shared.seek(to: Player.shared.clock.time + (back ? -3 : 3))
                        try? await Task.sleep(nanoseconds: 240_000_000)
                    }
                }
            })
            .accessibilityLabel(back ? "Previous song" : "Next song")
    }
}

/// Bars that dance next to the song that plays, and lie down when it's paused. When the song is known, each one follows its own part of the sound.
struct PlayingBars: View {
    var moving: Bool
    @Environment(\.accessibilityReduceMotion) private var still

    var body: some View {
        Bars(moving: moving, still: still)
            .frame(width: 17, height: 16)
            .accessibilityElement().accessibilityLabel(moving ? "Playing" : "Paused")
    }

    private struct Bars: UIViewRepresentable {
        let moving: Bool, still: Bool
        func makeUIView(context: Context) -> BarsView { BarsView() }
        func updateUIView(_ view: BarsView, context: Context) { view.show(moving: moving, still: still) }
    }
}

/// The bars themselves. The system moves them on its own, so they never stutter, whatever the app is doing.
final class BarsView: UIView {
    private enum Mood { case lying, still, dreaming, dancing }
    private let bars = (0..<4).map { _ in CALayer() }
    private var mood = Mood.lying
    private var moving = false, still = false
    private var watching: Set<AnyCancellable> = []
    private static let key = "bounds.size.height"
    private static let low: CGFloat = 3.5, high: CGFloat = 15

    override init(frame: CGRect) {
        super.init(frame: frame)
        isUserInteractionEnabled = false
        for bar in bars {
            bar.backgroundColor = UIColor.white.cgColor
            bar.cornerRadius = 1.3
            bar.bounds = CGRect(x: 0, y: 0, width: 2.6, height: Self.low)
            bar.actions = ["bounds": NSNull(), "position": NSNull()]
            layer.addSublayer(bar)
        }
    }
    required init?(coder: NSCoder) { fatalError("not used") }

    override func layoutSubviews() {
        super.layoutSubviews()
        for (n, bar) in bars.enumerated() { bar.position = CGPoint(x: bounds.midX - 6.9 + CGFloat(n) * 4.6, y: bounds.midY) }
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        watching = []
        guard window != nil else { return }
        Beat.shared.$turn.dropFirst().sink { [weak self] _ in self?.refresh() }.store(in: &watching)
        // While the app is away, the system may forget what was moving.
        NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification).sink { [weak self] _ in self?.mood = .lying; self?.refresh() }.store(in: &watching)
        mood = .lying
        refresh()
    }

    func show(moving: Bool, still: Bool) {
        guard moving != self.moving || still != self.still else { return }
        (self.moving, self.still) = (moving, still)
        refresh()
    }

    private func refresh() {
        guard window != nil else { return }
        let new: Mood = !moving ? .lying : still ? .still : Beat.shared.isLive ? .dancing : .dreaming
        // What goes on by itself isn't started again.
        if new == mood, new == .dreaming { return }
        for (n, bar) in bars.enumerated() {
            let from = bar.presentation()?.bounds.height ?? bar.bounds.height
            bar.removeAllAnimations()
            var rest = Self.low, now = Self.low
            switch new {
            case .lying: break
            case .still: rest = [7, 12, 9, 5][n]; now = rest
            case .dreaming:
                bar.add(Self.dream(n), forKey: "dance")
                now = Self.height(n, Self.moment)
            case .dancing:
                guard let dance = Beat.shared.dance(Self.key, band: n, from: Self.low, to: Self.high) else { break }
                bar.add(dance, forKey: "dance")
                now = Self.low + (Self.high - Self.low) * Beat.shared.strength(n)
            }
            bar.bounds.size.height = rest
            if abs(from - now) > 0.6 { bar.add(Self.settle(from - now, softly: new == .lying || new == .still), forKey: "settle") }
        }
        mood = new
    }

    /// Takes what's left of the last height away, on top of whatever moves the bar now.
    private static func settle(_ rest: CGFloat, softly: Bool) -> CAAnimation {
        let settle: CABasicAnimation
        if softly {
            let spring = CASpringAnimation(keyPath: key)
            spring.stiffness = 300
            spring.damping = 22
            spring.duration = spring.settlingDuration
            settle = spring
        } else {
            settle = CABasicAnimation(keyPath: key)
            settle.duration = 0.22
            settle.timingFunction = CAMediaTimingFunction(name: .easeOut)
        }
        settle.fromValue = rest
        settle.toValue = 0
        settle.isAdditive = true
        settle.preferredFrameRateRange = Frames.full
        return settle
    }

    // MARK: When nobody knows the beat

    /// Everything in here repeats after this many seconds, without a seam.
    private static let round = 12.0
    private static var moment: Double { CACurrentMediaTime().truncatingRemainder(dividingBy: round) }

    private static func height(_ n: Int, _ time: Double) -> CGFloat {
        let slow: Double = [6, 8, 9, 11][n], quick: Double = [10, 9, 14, 13][n], own = Double(n) * 1.7
        let turn: Double = time / round * 2 * Double.pi
        let a: Double = sin(turn * slow + own) * 0.6
        let b: Double = sin(turn * quick + own * 2) * 0.4
        return low + (high - low) * CGFloat(abs(a + b))
    }

    private static let dreams: [[NSNumber]] = (0..<4).map { n in
        (0...300).map { step in NSNumber(value: Double(height(n, Double(step) / 300 * round))) }
    }

    private static func dream(_ n: Int) -> CAAnimation {
        let dream = CAKeyframeAnimation(keyPath: key)
        dream.values = dreams[n]
        dream.calculationMode = .linear
        dream.duration = round
        // All bars everywhere are at the same place, also after they were gone.
        dream.beginTime = CACurrentMediaTime() - moment
        dream.repeatCount = .infinity
        dream.isRemovedOnCompletion = false
        dream.preferredFrameRateRange = Frames.full
        return dream
    }
}

// MARK: Text

/// A title that's too long for its place wanders through it.
struct Marquee: View {
    let text: String
    let font: Font
    @State private var whole: CGFloat = 0
    @State private var room: CGFloat = 0
    @State private var gone = false
    @Environment(\.accessibilityReduceMotion) private var still
    private let gap: CGFloat = 44

    private var wanders: Bool { whole > room + 1 && room > 0 && !still }

    var body: some View {
        Text(text).font(font).lineLimit(1)
            .opacity(wanders ? 0 : 1)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background { GeometryReader { box in Color.clear.onAppear { room = box.size.width }.onChange(of: box.size.width) { room = $0 } } }
            .background(alignment: .leading) {
                Text(text).font(font).lineLimit(1).fixedSize().hidden().accessibilityHidden(true)
                    .background { GeometryReader { box in Color.clear.onAppear { whole = box.size.width }.onChange(of: box.size.width) { whole = $0 } } }
            }
            .overlay(alignment: .leading) {
                if wanders {
                    HStack(spacing: gap) { Text(text); Text(text) }.font(font).lineLimit(1).fixedSize()
                        .offset(x: gone ? -(whole + gap) : 0)
                        .frame(width: room, alignment: .leading)
                        .mask {
                            HStack(spacing: 0) {
                                LinearGradient(colors: [.black.opacity(gone ? 0 : 1), .black], startPoint: .leading, endPoint: .trailing).frame(width: 14)
                                Color.black
                                LinearGradient(colors: [.black, .clear], startPoint: .leading, endPoint: .trailing).frame(width: 22)
                            }
                        }
                        .accessibilityHidden(true)
                }
            }
            .task(id: text + "\(Int(whole)) \(Int(room))") {
                gone = false
                guard wanders else { return }
                let time = Double(whole + gap) / 34
                while !Task.isCancelled {
                    try? await Task.sleep(nanoseconds: 2_600_000_000)
                    guard !Task.isCancelled else { return }
                    Frames.shared.move(time)
                    withAnimation(.linear(duration: time)) { gone = true }
                    try? await Task.sleep(nanoseconds: UInt64(time * 1e9))
                    // The second copy is now where the first one was.
                    var plain = Transaction()
                    plain.disablesAnimations = true
                    withTransaction(plain) { gone = false }
                }
            }
    }
}

// MARK: Bars to drag

/// A line that gets thicker under the finger, and stretches like rubber past its ends.
struct StretchBar: View {
    let value: Double
    var isEnabled = true
    @Binding var held: Double?
    /// The value grows by itself, half a second at a time.
    var glides = false
    /// The shape of the song. When it's known, the line grows into it under the finger.
    var wave: (() -> [Float]?)?
    /// While the finger moves.
    var moved: ((Double) -> Void)?
    /// A part that's marked, as parts of the whole.
    var marks: ClosedRange<Double>?
    let ended: (Double) -> Void
    @State private var start: Double?
    @GestureState private var isTouched = false
    @State private var pull: CGFloat = 0
    @State private var bars: [Float] = []
    @State private var grown: CGFloat = 0
    /// Where the finger came down, or left: there the wave begins.
    @State private var grip: CGFloat = 0.5

    var body: some View {
        GeometryReader { box in
            let width = max(box.size.width, 1), shown = min(1, max(0, held ?? value)), down = held != nil, waves = down && !bars.isEmpty
            ZStack(alignment: .leading) {
                Rectangle().fill(.white.opacity(down ? 0.28 : 0.2))
                GlideLine(part: shown, glides: glides, isHeld: down).opacity(down ? 1 : 0.78)
            }
            .frame(height: down && !waves ? 13 : WaveShape.line)
            .clipShape(Capsule())
            .opacity(waves ? 0 : 1)
            .animation(waves ? .easeOut(duration: 0.1) : .easeIn(duration: 0.1).delay(0.2), value: waves)
            .overlay {
                // It's taller than the bar, but the bar doesn't need more room for it.
                if !bars.isEmpty {
                    waveform(width * CGFloat(shown)).frame(width: width, height: WaveShape.up * 2)
                        .opacity(waves ? 1 : 0)
                        .animation(waves ? .easeOut(duration: 0.08) : .easeIn(duration: 0.12).delay(0.22), value: waves)
                }
            }
            .scaleEffect(x: 1 + abs(pull) / width + (down ? 0.018 : 0), y: 1 - abs(pull) / 130, anchor: pull == 0 ? .center : pull > 0 ? .leading : .trailing)
            .overlay(alignment: .leading) { if let marks { PartMarks(part: marks, width: width) } }
            .frame(maxHeight: .infinity)
            .contentShape(Rectangle())
            .gesture(DragGesture(minimumDistance: 0)
                .updating($isTouched) { _, on, _ in on = true }
                .onChanged { drag in
                    guard isEnabled else { return }
                    // The bar moves with the finger, it doesn't jump to it.
                    let from = start ?? shown, aim = from + Double(drag.translation.width / width), new = min(1, max(0, aim))
                    if start == nil { start = from; swell(shown); withAnimation(Motion.touch) { held = new } } else {
                        if (new == 0 || new == 1), held != new { Feel.tick() }
                        held = new
                    }
                    let over: CGFloat = CGFloat(aim - new) * width, give: CGFloat = 34 * (1 - 1 / (abs(over) / 90 + 1))
                    pull = over < 0 ? -give : give
                    moved?(new)
                }
                .onEnded { _ in
                    if let held { grip = CGFloat(held); ended(held) }
                    letGo()
                })
            // iOS took the finger away, for a call or an alert. Nobody chose a place then.
            .onChange(of: isTouched) { if !$0, start != nil { letGo() } }
        }
        .frame(height: 28)
    }

    private func letGo() {
        start = nil
        subside()
        withAnimation(.spring(response: 0.36, dampingFraction: 0.6)) { held = nil; pull = 0 }
    }

    // MARK: The wave

    private func waveform(_ done: CGFloat) -> some View {
        let shape = WaveShape(heights: bars, grown: grown, grip: grip)
        return ZStack(alignment: .leading) {
            shape.fill(.white.opacity(0.28))
            shape.fill(.white).mask(alignment: .leading) { Rectangle().frame(width: done) }
        }
    }

    private func swell(_ place: Double) {
        guard let new = wave?(), !new.isEmpty else { return }
        grip = CGFloat(place)
        grown = 0
        bars = new
        // It has to be there as a line before it can grow.
        DispatchQueue.main.async { if start != nil { withAnimation(.spring(response: 0.5, dampingFraction: 0.66)) { grown = 1 } } }
    }

    private func subside() {
        guard !bars.isEmpty else { return }
        withAnimation(.spring(response: 0.34, dampingFraction: 0.9)) { grown = 0 }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { if start == nil { bars = [] } }
    }
}

/// Two posts, and light between them.
private struct PartMarks: View {
    let part: ClosedRange<Double>
    let width: CGFloat

    var body: some View {
        let from: CGFloat = CGFloat(part.lowerBound) * width, to: CGFloat = CGFloat(part.upperBound) * width
        ZStack(alignment: .leading) {
            if to > from {
                Rectangle().fill(.white.opacity(0.34)).frame(width: to - from, height: 12).offset(x: from)
                post.offset(x: to - 1.5)
            }
            post.offset(x: from - 1.5)
        }
        .frame(width: width, alignment: .leading)
        .allowsHitTesting(false).accessibilityHidden(true)
        .transition(.opacity)
    }

    private var post: some View { Capsule().fill(.white).frame(width: 3, height: 18).shadow(color: .black.opacity(0.5), radius: 2) }
}

/// A song as it looks when one sees its sound. It grows out of a line, first where the finger is.
struct WaveShape: Shape {
    /// How thick the line is, and how far the loudest part goes above and below it.
    static let line: CGFloat = 6.5, up: CGFloat = 26, down: CGFloat = 13
    var heights: [Float]
    /// 0 is the line, 1 the whole wave. Springs may go a little further.
    var grown: CGFloat
    /// Where the finger is, from 0 to 1.
    var grip: CGFloat
    var animatableData: CGFloat { get { grown } set { grown = newValue } }

    func path(in rect: CGRect) -> Path {
        var path = Path()
        let step: CGFloat = rect.width / CGFloat(max(1, heights.count)), half: CGFloat = Self.line / 2
        for (n, height) in heights.enumerated() {
            let middle: CGFloat = (CGFloat(n) + 0.5) * step, away: CGFloat = abs(middle / max(1, rect.width) - grip)
            // The further away, the later it starts. All of them arrive together.
            let wished: CGFloat = grown * 1.7 - away * 0.7
            let own: CGFloat = max(0, min(max(1, grown), wished)), calm: CGFloat = min(1, own), loud = CGFloat(height)
            let above: CGFloat = half + (Self.up * loud - half) * own
            let below: CGFloat = half + (Self.down * loud - half) * own
            let wide: CGFloat = step * (1 - 0.4 * calm), top: CGFloat = max(1.2, above), bottom: CGFloat = max(1.2, below)
            let bar = CGRect(x: rect.minX + middle - wide / 2, y: rect.midY - top, width: wide, height: top + bottom)
            let round: CGFloat = wide / 2 * calm
            path.addRoundedRect(in: bar, cornerSize: CGSize(width: round, height: round), style: .circular)
        }
        return path
    }
}

/// The played part of a bar. While a song plays, the system moves it along by itself: nothing has to be worked out for every picture.
private struct GlideLine: UIViewRepresentable {
    let part: Double
    let glides: Bool
    let isHeld: Bool
    func makeUIView(context: Context) -> GlideLineView { GlideLineView() }
    func updateUIView(_ view: GlideLineView, context: Context) { view.show(part, glides: glides, isHeld: isHeld) }
}

private final class GlideLineView: UIView {
    private let done = CALayer()
    private var part: Double?

    init() {
        super.init(frame: .zero)
        isUserInteractionEnabled = false
        clipsToBounds = true
        // As long as the bar. Its right end is where the song is.
        done.anchorPoint = CGPoint(x: 1, y: 0.5)
        done.backgroundColor = UIColor.white.cgColor
        layer.addSublayer(done)
    }
    required init?(coder: NSCoder) { fatalError("not used") }

    override func layoutSubviews() {
        super.layoutSubviews()
        if done.bounds.width != bounds.width { done.removeAnimation(forKey: "glide") }
        place()
    }

    private func place() {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        done.bounds = bounds
        done.position = CGPoint(x: bounds.width * CGFloat(part ?? 0), y: bounds.midY)
        CATransaction.commit()
    }

    func show(_ new: Double, glides: Bool, isHeld: Bool) {
        guard new != part else { return }
        let old = part, from = done.presentation()?.position.x ?? done.position.x
        part = new
        done.removeAnimation(forKey: "glide")
        place()
        guard let old, !isHeld, window != nil, bounds.width > 0 else { return }
        let move = CABasicAnimation(keyPath: "position.x")
        move.fromValue = from
        move.toValue = done.position.x
        if glides, new > old, new - old < 0.1 {
            // The next step comes in half a second. A bit longer, so that it never stands still in between.
            move.duration = 0.56
            move.timingFunction = CAMediaTimingFunction(name: .linear)
        } else {
            move.duration = 0.28
            move.timingFunction = CAMediaTimingFunction(name: .easeInEaseOut)
        }
        move.preferredFrameRateRange = Frames.full
        done.add(move, forKey: "glide")
    }
}

/// How loud the iPhone is.
@MainActor
final class SystemVolume: ObservableObject {
    static let shared = SystemVolume()
    @Published private(set) var level: Double
    /// Apple gives no other way to change the volume than with its own slider. This one sits where nobody sees it.
    let view = MPVolumeView(frame: CGRect(x: 0, y: 0, width: 120, height: 30))
    private var watching: NSKeyValueObservation?

    private init() {
        let session = AVAudioSession.sharedInstance()
        level = Double(session.outputVolume)
        watching = session.observe(\.outputVolume, options: [.new]) { [weak self] _, change in
            guard let new = change.newValue else { return }
            Task { @MainActor in self?.level = Double(new) }
        }
    }

    func set(_ new: Double) {
        level = new
        view.subviews.compactMap { $0 as? UISlider }.first?.setValue(Float(new), animated: false)
    }
}

struct VolumeBar: View {
    var touched: () -> Void = {}
    @ObservedObject private var volume = SystemVolume.shared
    @State private var held: Double?

    private struct Hidden: UIViewRepresentable {
        func makeUIView(context: Context) -> UIView {
            let box = UIView(), slider = SystemVolume.shared.view
            slider.alpha = 0.011
            slider.isUserInteractionEnabled = false
            slider.isAccessibilityElement = false
            slider.accessibilityElementsHidden = true
            box.clipsToBounds = true
            box.addSubview(slider)
            return box
        }
        func updateUIView(_ view: UIView, context: Context) {}
    }

    var body: some View {
        let shown = held ?? volume.level
        HStack(spacing: 11) {
            Image(systemName: "speaker.fill").scaleEffect(held != nil && shown <= 0 ? 1.25 : 1)
            StretchBar(value: volume.level, held: $held, moved: { volume.set($0) }) { volume.set($0); touched() }
            Image(systemName: "speaker.wave.3.fill").scaleEffect(held != nil && shown >= 1 ? 1.25 : 1)
        }
        .font(.footnote).foregroundStyle(.white.opacity(held == nil ? 0.55 : 1))
        .animation(Motion.touch, value: held == nil)
        .background { Hidden().frame(width: 1, height: 1).accessibilityHidden(true) }
        .accessibilityElement(children: .ignore).accessibilityLabel("Volume").accessibilityValue("\(Int(shown * 100)) percent").accessibilityIdentifier("volume")
        .accessibilityAdjustableAction { volume.set(min(1, max(0, volume.level + ($0 == .increment ? 0.0625 : -0.0625)))) }
    }
}

// MARK: Waiting

/// Soft light that runs over things that aren't here yet.
struct Shimmer: ViewModifier {
    @Environment(\.accessibilityReduceMotion) private var still
    func body(content: Content) -> some View {
        content.overlay { if !still { PassingLight().allowsHitTesting(false) } }.mask(content)
    }
}

/// One soft band of light that crosses its place again and again, moved by the system alone.
private struct PassingLight: UIViewRepresentable {
    func makeUIView(context: Context) -> PassingLightView { PassingLightView() }
    func updateUIView(_ view: PassingLightView, context: Context) {}
}

private final class PassingLightView: UIView {
    private let band = CAGradientLayer()

    init() {
        super.init(frame: .zero)
        isUserInteractionEnabled = false
        clipsToBounds = true
        band.startPoint = CGPoint(x: 0, y: 0.5)
        band.endPoint = CGPoint(x: 1, y: 0.5)
        band.colors = [UIColor(white: 1, alpha: 0).cgColor, UIColor(white: 1, alpha: 0.13).cgColor, UIColor(white: 1, alpha: 0).cgColor]
        layer.addSublayer(band)
    }
    required init?(coder: NSCoder) { fatalError("not used") }

    override func layoutSubviews() {
        super.layoutSubviews()
        let wide = bounds.width, size = CGSize(width: wide * 0.7, height: bounds.height)
        guard wide > 0, band.bounds.size != size else { return }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        band.frame = CGRect(origin: CGPoint(x: -wide * 0.8, y: 0), size: size)
        CATransaction.commit()
        let pass = CABasicAnimation(keyPath: "transform.translation.x")
        pass.fromValue = 0
        pass.toValue = wide * 1.9
        pass.duration = 1.5
        pass.repeatCount = .infinity
        pass.isRemovedOnCompletion = false  // goes on after the app was in the background
        pass.preferredFrameRateRange = Frames.full
        band.add(pass, forKey: "pass")
    }
}

/// The shape of what's coming, instead of a wheel.
struct Skeleton: View {
    enum Kind { case shelves, rows }
    var kind = Kind.shelves

    var body: some View {
        VStack(alignment: .leading, spacing: 30) {
            if kind == .shelves {
                ForEach(0..<3, id: \.self) { _ in
                    VStack(alignment: .leading, spacing: 14) {
                        bone(150, 17)
                        HStack(spacing: 14) { ForEach(0..<4, id: \.self) { _ in VStack(alignment: .leading, spacing: 8) { bone(148, 148, 14); bone(110, 11); bone(74, 10) } } }
                    }
                }
            } else {
                VStack(alignment: .leading, spacing: 14) {
                    ForEach(0..<9, id: \.self) { n in HStack(spacing: 12) { bone(48, 48, 8); VStack(alignment: .leading, spacing: 8) { bone([190, 150, 220][n % 3], 13); bone([110, 140, 90][n % 3], 10) } } }
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 20)
        .modifier(Shimmer()).clipped()
        .accessibilityElement().accessibilityLabel("Loading")
    }

    private func bone(_ width: CGFloat, _ height: CGFloat, _ radius: CGFloat = 6) -> some View {
        RoundedRectangle(cornerRadius: radius, style: .continuous).fill(.white.opacity(0.075)).frame(width: width, height: height)
    }
}

// MARK: What newer versions of iOS do better

extension View {
    /// A symbol that jumps when something happened.
    @ViewBuilder func bounces(_ value: some Equatable) -> some View {
        if #available(iOS 17.0, *) { symbolEffect(.bounce, value: value) } else { self }
    }

    /// Rows come to rest at the edge of a card.
    @ViewBuilder func snaps() -> some View {
        if #available(iOS 17.0, *) { scrollTargetBehavior(.viewAligned) } else { self }
    }
    @ViewBuilder func snapTargets() -> some View {
        if #available(iOS 17.0, *) { scrollTargetLayout() } else { self }
    }

    /// Cards step back a little where they leave the screen.
    @ViewBuilder func recedes() -> some View {
        if #available(iOS 17.0, *) {
            scrollTransition(.interactive, axis: .horizontal) { card, phase in card.scaleEffect(phase.isIdentity ? 1 : 0.93).opacity(phase.isIdentity ? 1 : 0.6) }
        } else { self }
    }

    /// The place a page grows out of.
    @ViewBuilder func zoomSource(_ id: String) -> some View { modifier(ZoomSource(id: id)) }
    /// The page that grows out of it.
    @ViewBuilder func zoomsFrom(_ route: MusicRoute) -> some View { modifier(ZoomTarget(route: route)) }
}

/// Which card on screen a page was opened from.
@MainActor
enum Zoom {
    static var sources: [MusicRoute: String] = [:]
}

private struct ZoomSpace: EnvironmentKey { static let defaultValue: Namespace.ID? = nil }
extension EnvironmentValues { var zoomSpace: Namespace.ID? { get { self[ZoomSpace.self] } set { self[ZoomSpace.self] = newValue } } }

private struct ZoomSource: ViewModifier {
    let id: String
    @Environment(\.zoomSpace) private var space
    func body(content: Content) -> some View {
        if #available(iOS 18.0, *), let space { content.matchedTransitionSource(id: id, in: space) } else { content }
    }
}

private struct ZoomTarget: ViewModifier {
    let route: MusicRoute
    @Environment(\.zoomSpace) private var space
    func body(content: Content) -> some View {
        if #available(iOS 18.0, *), let space, let source = Zoom.sources[route] { content.navigationTransition(.zoom(sourceID: source, in: space)) } else { content }
    }
}

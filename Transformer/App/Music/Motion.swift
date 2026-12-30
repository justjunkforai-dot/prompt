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
    @State private var count = 0
    @State private var winding: Task<Void, Never>?
    @State private var wound = false

    var body: some View {
        Button {
            guard !wound else { return wound = false }
            count += 1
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
                        Feel.tick()
                        Player.shared.seek(to: Player.shared.clock.time + (back ? -3 : 3))
                        try? await Task.sleep(nanoseconds: 240_000_000)
                    }
                }
            })
            .accessibilityLabel(back ? "Previous song" : "Next song")
    }
}

/// Bars that dance next to the song that plays, and lie down when it's paused.
struct PlayingBars: View {
    var moving: Bool
    @Environment(\.accessibilityReduceMotion) private var still

    var body: some View {
        TimelineView(.animation(minimumInterval: 1 / 30, paused: !moving || still)) { line in
            HStack(alignment: .center, spacing: 2) {
                ForEach(0..<4, id: \.self) { n in Capsule().fill(.white).frame(width: 2.6, height: height(n, line.date)) }
            }
            .animation(moving ? nil : .spring(response: 0.35, dampingFraction: 0.7), value: moving)
        }
        .frame(width: 17, height: 16)
        .accessibilityElement().accessibilityLabel(moving ? "Playing" : "Paused")
    }

    private func height(_ n: Int, _ date: Date) -> CGFloat {
        guard moving else { return 3.5 }
        if still { return [7, 12, 9, 5][n] }
        let time: Double = date.timeIntervalSinceReferenceDate, own: Double = Double(n) * 1.7
        let slow: Double = sin(time * (3.1 + own * 0.6) + own), quick: Double = sin(time * (5.3 - own * 0.4) + own * 2)
        return CGFloat(3.5 + 11.5 * abs(slow * 0.6 + quick * 0.4))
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
    /// While the finger moves.
    var moved: ((Double) -> Void)?
    let ended: (Double) -> Void
    @State private var start: Double?
    @State private var pull: CGFloat = 0

    var body: some View {
        GeometryReader { box in
            let width = max(box.size.width, 1), shown = min(1, max(0, held ?? value)), down = held != nil
            ZStack(alignment: .leading) {
                Rectangle().fill(.white.opacity(down ? 0.28 : 0.2))
                Rectangle().fill(.white.opacity(down ? 1 : 0.78)).frame(width: width * shown)
                    .animation(down ? nil : glides ? .linear(duration: 0.5) : Motion.fade, value: value)
            }
            .frame(height: down ? 13 : 6.5)
            .clipShape(Capsule())
            .scaleEffect(x: 1 + abs(pull) / width + (down ? 0.018 : 0), y: 1 - abs(pull) / 130, anchor: pull == 0 ? .center : pull > 0 ? .leading : .trailing)
            .frame(maxHeight: .infinity)
            .contentShape(Rectangle())
            .gesture(DragGesture(minimumDistance: 0)
                .onChanged { drag in
                    guard isEnabled else { return }
                    // The bar moves with the finger, it doesn't jump to it.
                    let from = start ?? shown, aim = from + Double(drag.translation.width / width), new = min(1, max(0, aim))
                    if start == nil { start = from; withAnimation(Motion.touch) { held = new } } else {
                        if (new == 0 || new == 1), held != new { Feel.tick() }
                        held = new
                    }
                    let over: CGFloat = CGFloat(aim - new) * width, give: CGFloat = 34 * (1 - 1 / (abs(over) / 90 + 1))
                    pull = over < 0 ? -give : give
                    moved?(new)
                }
                .onEnded { _ in
                    if let held { ended(held) }
                    start = nil
                    withAnimation(.spring(response: 0.36, dampingFraction: 0.6)) { held = nil; pull = 0 }
                })
        }
        .frame(height: 28)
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
    @State private var on = false
    @Environment(\.accessibilityReduceMotion) private var still
    func body(content: Content) -> some View {
        content
            .overlay {
                GeometryReader { box in
                    LinearGradient(colors: [.clear, .white.opacity(0.13), .clear], startPoint: .leading, endPoint: .trailing)
                        .frame(width: box.size.width * 0.7).offset(x: on ? box.size.width * 1.1 : -box.size.width * 0.8)
                }
                .opacity(still ? 0 : 1)
            }
            .mask(content)
            .onAppear { withAnimation(.linear(duration: 1.5).repeatForever(autoreverses: false)) { on = true } }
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

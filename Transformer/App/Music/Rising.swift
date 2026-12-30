import SwiftUI

// Text that comes alive. Everything here draws the system's own glyphs one by one, so it's right in every script.

/// Which song's name is new on screen. The same name turning up somewhere else later, like in the big player, just stands there.
@MainActor
private enum Newest {
    static var song = "", since = Date.distantPast
    static func rises(_ id: String) -> Bool {
        if id != song { song = id; since = Date() }
        return !UIAccessibility.isReduceMotionEnabled && Date().timeIntervalSince(since) < 0.5
    }
}

/// Written from the right, like Arabic or Hebrew. The first letter decides.
private func isFromTheRight(_ text: String) -> Bool {
    guard let first = text.unicodeScalars.first(where: { $0.properties.isAlphabetic }) else { return false }
    switch first.value {
    case 0x0590...0x08FF, 0xFB1D...0xFDFF, 0xFE70...0xFEFF, 0x10800...0x10FFF, 0x1E800...0x1EFFF: return true
    default: return false
    }
}

@available(iOS 18.0, *)
private extension TextRenderer {
    /// How far into the text a glyph is, from 0 to 1, over all lines.
    func order(_ glyph: CGRect, in line: CGRect, _ number: Int, of count: Int, _ fromTheRight: Bool) -> Double {
        let along = Double((glyph.midX - line.minX) / max(1, line.width)), part = min(1, max(0, fromTheRight ? 1 - along : along))
        return (Double(number) + part) / Double(max(1, count))
    }
    func plain(_ layout: Text.Layout, _ context: GraphicsContext) {
        for line in layout { for run in line { context.draw(run) } }
    }
}

// MARK: Names of songs

/// The name of a song that just started rises glyph by glyph out of a blur. Older versions of iOS only fade it in.
struct Rising: ViewModifier {
    private let fromTheRight: Bool
    private let wait: Double
    @State private var part: Double

    @MainActor init(song: String, text: String, wait: Double = 0) {
        fromTheRight = isFromTheRight(text)
        self.wait = wait
        _part = State(initialValue: Newest.rises(song) ? 0 : 1)
    }

    func body(content: Content) -> some View {
        if #available(iOS 18.0, *) {
            content.textRenderer(RisingText(part: part, fromTheRight: fromTheRight)).onAppear {
                guard part < 1 else { return }
                Frames.shared.move(wait + 1)
                withAnimation(.linear(duration: 0.68).delay(wait)) { part = 1 }
            }
        } else { content }
    }
}

@available(iOS 18.0, *)
private struct RisingText: TextRenderer {
    /// 0 is before the first glyph, 1 when all of them stand.
    var part: Double
    var fromTheRight: Bool
    var animatableData: Double { get { part } set { part = newValue } }
    var displayPadding: EdgeInsets { EdgeInsets(top: 10, leading: 10, bottom: 16, trailing: 10) }

    func draw(layout: Text.Layout, in context: inout GraphicsContext) {
        guard part < 1 else { return plain(layout, context) }
        let count = layout.count
        for (n, line) in layout.enumerated() {
            let box = line.typographicBounds.rect
            for run in line {
                for glyph in run {
                    let place = glyph.typographicBounds.rect
                    // Each takes a bit more than half of the time, the last one ends with the end.
                    let own = min(1, max(0, (part - 0.42 * order(place, in: box, n, of: count, fromTheRight)) / 0.58))
                    guard own > 0 else { continue }
                    var copy = context
                    if own < 1 {
                        let stand = 1 - exp(-6 * own) * cos(5.5 * own)
                        copy.opacity = min(1, own * 2.2)
                        copy.translateBy(x: 0, y: place.height * 0.6 * CGFloat(1 - stand))
                        let blur = CGFloat(1 - own) * 6
                        if blur > 0.3 { copy.addFilter(.blur(radius: blur)) }
                    }
                    copy.draw(glyph)
                }
            }
        }
    }
}

// MARK: Lyrics

/// A line of lyrics. When its turn comes, light runs through it.
struct LitText: View {
    let text: String
    let font: Font
    let isNow: Bool
    /// How bright it is while others are sung.
    let light: Double
    /// How blurred it is then.
    var soft: CGFloat = 0

    private static var sweeps: Bool {
        if #available(iOS 18.0, *) { return !UIAccessibility.isReduceMotionEnabled }
        return false
    }

    var body: some View {
        // Two of them on top of each other: that way only the one with the light on it is ever drawn again.
        ZStack(alignment: .topLeading) {
            rest.opacity(isNow ? 0.42 : light)
            if isNow { words.modifier(Sweep(text)).transition(.asymmetric(insertion: Self.sweeps ? .identity : .opacity, removal: .opacity)) }
        }
        .foregroundStyle(.white)
    }

    /// A blur is worked out anew for every picture on the screen, for every line, even when nothing changes. So a soft line is
    /// drawn once and then moved around as a picture. It gets sharper in one step: while it moves, nobody can tell.
    @ViewBuilder private var rest: some View {
        if soft > 0 {
            words.blur(radius: soft).animation(nil, value: soft).padding(Self.edge).drawingGroup().padding(-Self.edge).transition(.opacity)
        } else { words.transition(.opacity) }
    }

    /// Room for what a blur spills over.
    private static let edge: CGFloat = 12

    private var words: some View {
        Text(text).font(font).lineSpacing(1).multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
    }
}

private struct Sweep: ViewModifier {
    private let fromTheRight: Bool
    @State private var part: Double
    @MainActor init(_ text: String) {
        fromTheRight = isFromTheRight(text)
        _part = State(initialValue: UIAccessibility.isReduceMotionEnabled ? 1 : 0)
    }

    func body(content: Content) -> some View {
        if #available(iOS 18.0, *) {
            content.textRenderer(SweptText(part: part, fromTheRight: fromTheRight))
                .onAppear { if part < 1 { withAnimation(.linear(duration: 0.46)) { part = 1 } } }
        } else { content }
    }
}

@available(iOS 18.0, *)
private struct SweptText: TextRenderer {
    var part: Double
    var fromTheRight: Bool
    var animatableData: Double { get { part } set { part = newValue } }
    var displayPadding: EdgeInsets { EdgeInsets(top: 14, leading: 14, bottom: 14, trailing: 14) }

    func draw(layout: Text.Layout, in context: inout GraphicsContext) {
        guard part < 1 else { return plain(layout, context) }
        let count = layout.count, front = part * 1.34
        for (n, line) in layout.enumerated() {
            let box = line.typographicBounds.rect
            for run in line {
                for glyph in run {
                    let reached = (front - order(glyph.typographicBounds.rect, in: box, n, of: count, fromTheRight)) / 0.34
                    guard reached > 0 else { continue }
                    var copy = context
                    if reached < 1 {
                        copy.opacity = reached * reached * (3 - 2 * reached)
                        // The front of the light glows.
                        copy.addFilter(.shadow(color: .white.opacity(0.85 * (1 - reached)), radius: 9))
                    }
                    copy.draw(glyph)
                }
            }
        }
    }
}

// MARK: Rows

private struct ArrivalTime: EnvironmentKey { static let defaultValue: Date? = nil }
extension EnvironmentValues {
    /// When what's on this page came. Its first rows rise in one after the other then.
    var arrived: Date? { get { self[ArrivalTime.self] } set { self[ArrivalTime.self] = newValue } }
}

private struct Cascade: ViewModifier {
    let place: Int
    let rise: CGFloat
    @State private var isAway: Bool

    /// Decided once, when the row is made: what scrolls in later, or comes back, is simply there.
    @MainActor init(place: Int, rise: CGFloat, arrived: Date?) {
        self.place = place
        self.rise = UIAccessibility.isReduceMotionEnabled ? 0 : rise
        let isNew = arrived.map { $0.timeIntervalSinceNow > -0.8 } ?? false
        _isAway = State(initialValue: isNew && place < 13)
    }

    func body(content: Content) -> some View {
        content
            .scaleEffect(isAway && rise > 0 ? 0.94 : 1)
            .offset(y: isAway ? rise : 0)
            .opacity(isAway ? 0 : 1)
            .onAppear {
                guard isAway else { return }
                if place == 0 { Frames.shared.move(1.4) }
                let move: Animation = rise > 0 ? .spring(response: 0.52, dampingFraction: 0.78).delay(Double(place) * 0.035) : .easeOut(duration: 0.25)
                withAnimation(move) { isAway = false }
            }
    }
}

extension View {
    /// Comes in after the ones before it, when its page has just arrived.
    func cascades(_ place: Int, _ arrived: Date?, rise: CGFloat = 30) -> some View { modifier(Cascade(place: place, rise: rise, arrived: arrived)) }
    /// The same for one song of many.
    func cascades(_ tune: Tune, in tunes: [Tune], _ arrived: Date?, after: Int = 0, rise: CGFloat = 30) -> some View {
        cascades(arrived == nil ? 99 : after + (tunes.prefix(13).firstIndex { $0.id == tune.id } ?? 99), arrived, rise: rise)
    }
}

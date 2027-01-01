import SwiftUI
import WidgetKit

/// Lets something in a widget turn all the time. Widgets are pictures that can't run any code, with one exception: the hands of clocks,
/// which the system turns by itself. iOS has a part for that, which it doesn't explain to others, and which can be fetched by its name.
/// So whatever turns here is, as far as iOS knows, the hand of a clock that's in a hurry.
/// If a later iOS doesn't have that part any more, nothing breaks: then it lies still.
@available(iOS 18.0, *)
enum Spin {
    /// What the part wants to know about the clock.
    private struct Clock: Encodable {
        struct Middle: Encodable {
            func encode(to encoder: Encoder) throws {
                var list = encoder.unkeyedContainer()
                try list.encode(0.5)
                try list.encode(0.5)
            }
        }
        var period: Double
        var timeZone = TimeZone(secondsFromGMT: 0) ?? .current
        var anchor = Middle()
        /// Since iOS 27 it has to be said. It doesn't wait for whole seconds then.
        var honorIdealizedDate = false
    }
    enum Trouble: Error { case noPart, notReadable, notForViews }

    /// Turns once in so many seconds.
    static func hand(every seconds: Double, zone: TimeZone? = nil, ideal: Bool = false) throws -> any ViewModifier {
        guard let part = _typeByName("9WidgetKit24_ClockHandRotationEffectV") else { throw Trouble.noPart }
        guard let readable = part as? any Decodable.Type else { throw Trouble.notReadable }
        let made = try JSONDecoder().decode(readable, from: try {
            var clock = Clock(period: seconds, honorIdealizedDate: ideal)
            if let zone { clock.timeZone = zone }
            return try JSONEncoder().encode(clock)
        }())
        guard let hand = made as? any ViewModifier else { throw Trouble.notForViews }
        return hand
    }
    /// 33 and a third turns a minute, like a long-playing record.
    static let record: (any ViewModifier)? = try? hand(every: 1.8)
}

@available(iOS 18.0, *)
extension View {
    /// Goes around forever. Without the part from iOS it stays as it is.
    func turns(_ hand: (any ViewModifier)?) -> AnyView {
        func with(_ modifier: some ViewModifier) -> AnyView { AnyView(self.modifier(modifier)) }
        return hand.map { with($0) } ?? AnyView(self)
    }
}

@available(iOS 18.0, *)
extension View {
    /// Goes around once in so many seconds: in widgets with the clock's hand, on the page in the app with the app's own clock.
    @ViewBuilder func goesAround(every seconds: Double) -> some View {
        #if WIDGETS
        self.turns(try? Spin.hand(every: seconds))
        #else
        TimelineView(.animation) { frame in self.rotationEffect(.degrees((frame.date.timeIntervalSinceReferenceDate / seconds).truncatingRemainder(dividingBy: 1) * 360)) }
        #endif
    }
}

/// The other way to turn something, step by step, with nothing but what Apple explains to everyone: the seconds of a running clock.
/// They're written in a font in which every other digit is a full square and the rest is empty, and they're a mask over pictures
/// that are each turned a little further. Each clock started a moment after the one before, so that one picture after the other appears.
@available(iOS 18.0, *)
struct StepTurn<Content: View>: View {
    let side: CGFloat
    /// An even number. Once around takes two seconds.
    var steps = 20
    let date: Date
    @ViewBuilder let content: () -> Content

    /// An even second in the past, so that it goes on where it was each time the widget is drawn anew.
    private var start: Date { Date(timeIntervalSinceReferenceDate: (date.timeIntervalSinceReferenceDate / 2).rounded(.down) * 2 - 60) }

    var body: some View {
        ZStack {
            ForEach(0..<steps / 2, id: \.self) { layer($0) }
            ZStack { ForEach(steps / 2..<steps, id: \.self) { layer($0) } }.mask { window(1) }
        }
        .frame(width: side, height: side)
    }
    private func layer(_ n: Int) -> some View {
        content().rotationEffect(.degrees(360 * Double(n) / Double(steps))).frame(width: side, height: side).mask { window(2 * Double(n) / Double(steps)) }
    }
    /// Open for a second and closed for a second, from so many seconds after an even one.
    private func window(_ after: TimeInterval) -> some View {
        Text(start + after, style: .timer).font(.custom("TransformerBlink-Regular", fixedSize: side)).multilineTextAlignment(.trailing).lineLimit(1)
            .frame(width: side * 9, height: side).offset(x: -side * 4).frame(width: side, height: side).clipped()
    }
}

/// Bars that go up and down while there's music. A bar is a slit, and behind it is a large disc that turns around a point beside its middle:
/// what's seen of it rises and falls. Each has its own time, so they never look the same.
@available(iOS 18.0, *)
struct FaceBars: View {
    var high: CGFloat = 13
    var color = Color.white
    @Environment(\.accessibilityReduceMotion) private var isCalm
    private static let times: [Double] = [0.94, 1.31, 0.72, 1.13]
    private static let rest: [CGFloat] = [0.55, 1, 0.7, 0.4]

    var body: some View {
        HStack(alignment: .bottom, spacing: high * 0.17) {
            ForEach(0..<4, id: \.self) { n in
                let wide = high * 0.2
                Color.clear.frame(width: wide, height: high)
                    .overlay(alignment: .bottom) { if isCalm { Rectangle().fill(color).frame(height: high * Self.rest[n]) } }
                    .overlay(alignment: .top) { if !isCalm { disc(n) } }
                    .clipShape(Capsule())
            }
        }
        .frame(height: high).accessibilityHidden(true)
    }

    /// Its upper edge goes from the top of the slit to a little above the bottom.
    private func disc(_ n: Int) -> some View {
        let radius = high * 2, beside = high * 0.38, side = (radius + beside) * 2
        return Circle().fill(color).frame(width: radius * 2, height: radius * 2).offset(y: -beside).frame(width: side, height: side)
            .rotationEffect(.degrees(Double(n) * 97)).goesAround(every: Self.times[n])
    }
}

/// The cover's light, which wanders slowly behind everything while there's music.
@available(iOS 18.0, *)
struct FaceDrift: View {
    let color: Color
    @Environment(\.accessibilityReduceMotion) private var isCalm

    var body: some View {
        GeometryReader { box in
            let side = max(box.size.width, box.size.height) * 1.3
            if !isCalm {
                ZStack {
                    light(0.85, side * 0.42).offset(x: -side * 0.24, y: -side * 0.1)
                    light(0.55, side * 0.34).offset(x: side * 0.27, y: side * 0.06)
                }
                .frame(width: side, height: side).goesAround(every: 16).position(x: box.size.width / 2, y: box.size.height / 2)
            }
        }
        .accessibilityHidden(true)
    }
    private func light(_ strength: Double, _ radius: CGFloat) -> some View {
        Circle().fill(RadialGradient(colors: [color.opacity(strength), color.opacity(strength * 0.35), color.opacity(0)], center: .center, startRadius: 0, endRadius: radius)).frame(width: radius * 2, height: radius * 2)
    }
}

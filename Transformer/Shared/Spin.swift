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

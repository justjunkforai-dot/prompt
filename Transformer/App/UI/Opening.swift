import SwiftUI

/// The sign of the app: two streams that become one T. It's the same shape as on the icon (see TransformerWindows/scripts/icon.js),
/// on a field of 1024 by 1024, out of straight lines and quarter circles.
enum Sign {
    private static let wide: CGFloat = 146, top: CGFloat = 292, round: CGFloat = 190, left: CGFloat = 269, low: CGFloat = 739
    private static func colour(_ hex: Int) -> Color { Color(.sRGB, red: Double(hex >> 16 & 255) / 255, green: Double(hex >> 8 & 255) / 255, blue: Double(hex & 255) / 255) }
    static let cool = [0x35DBFF, 0x4F7BFF, 0x8B4DFF, 0xA24BFF].map(colour), warm = [0xFFA257, 0xFF4F8B, 0xC445DE, 0x8B4DFF].map(colour)
    private static func paint(_ colours: [Color]) -> GraphicsContext.Shading {
        .linearGradient(Gradient(stops: zip(colours, [0, 0.41, 0.8, 1]).map { .init(color: $0, location: $1) }), startPoint: CGPoint(x: 196, y: 260), endPoint: CGPoint(x: 512, y: 812))
    }

    /// The way of the left stream: in from the side, around the corner and down.
    static let line = Path { path in
        path.move(to: CGPoint(x: left, y: top))
        path.addLine(to: CGPoint(x: 512 - round, y: top))
        path.addArc(center: CGPoint(x: 512 - round, y: top + round), radius: round, startAngle: .degrees(-90), endAngle: .zero, clockwise: false)
        path.addLine(to: CGPoint(x: 512, y: low))
    }
    /// What the left stream covers once it's all there.
    static let edge = Path(line.cgPath.copy(strokingWithWidth: wide, lineCap: .round, lineJoin: .round, miterLimit: 10))
    static let mirror = CGAffineTransform(a: -1, b: 0, c: 0, d: 1, tx: 1024, ty: 0)
    /// Both together, without what's inside.
    static let whole = Path(edge.cgPath.normalized().union(edge.applying(mirror).cgPath.normalized()))

    /// Draws it in a square. `left` and `right` say how far each stream has come.
    static func draw(_ pen: GraphicsContext, side: CGFloat, at place: CGPoint, left: CGFloat = 1, right: CGFloat = 1, light: Double = 1) {
        var pen = pen
        pen.translateBy(x: place.x, y: place.y)
        pen.scaleBy(x: side / 1024, y: side / 1024)
        pen.opacity = light
        func stroke(_ more: CGFloat = 0) -> StrokeStyle { StrokeStyle(lineWidth: wide + more, lineCap: .round, lineJoin: .round) }
        if left > 0 { pen.stroke(left >= 1 ? line : line.trimmedPath(from: 0, to: left), with: paint(cool), style: stroke()) }
        guard right > 0 else { return }
        let way = right >= 1 ? line : line.trimmedPath(from: 0, to: right)
        // The shadow of the right one on the left one.
        if left > 0.3 {
            var under = pen
            under.clip(to: edge)
            under.concatenate(mirror)
            for more in [CGFloat(84), 60, 38, 18] { under.stroke(way, with: .color(.black.opacity(0.10)), style: stroke(more)) }
        }
        pen.concatenate(mirror)
        pen.stroke(way, with: paint(warm), style: stroke())
    }
}

/// How the app opens: two streams flow in and become the T of the icon, and then one flies through it into the app.
/// It never keeps a finger waiting: what's under it works from the start.
struct OpeningLayer: View {
    /// Once every time the app starts.
    private static var isOver = false
    @State private var isOver = OpeningLayer.isOver
    @State private var clock = Clock()
    @Environment(\.accessibilityReduceMotion) private var isStill

    static let comes = 0.52, flies = 0.62
    /// Tests that look at the pictures of something else don't have to sit through it.
    private static let isSkipped = ProcessInfo.processInfo.arguments.contains("-no-opening")

    /// Seconds since it could be seen. A picture that's late doesn't make it jump.
    private final class Clock {
        private var flies = false
        /// Told once: now what's behind it comes nearer.
        func fly() {
            guard !flies else { return }
            flies = true
            DispatchQueue.main.async { Nearer.go() }
        }
        private var last: Date?
        private(set) var time = 0.0
        private var waits = 0
        func step(_ now: Date) -> Double {
            defer { last = now }
            guard let last else { return 0 }
            let passed = now.timeIntervalSince(last)
            // The first pictures of an app take their time.
            if time == 0, passed > 0.045, waits < 8 { waits += 1; return 0 }
            time += min(0.05, max(0, passed))
            return time
        }
    }

    var body: some View {
        if !isOver, !Self.isSkipped {
            TimelineView(.animation) { now in
                Canvas { pen, size in
                    let time = clock.step(now.date)
                    Self.draw(pen, size, time, isStill: isStill)
                    if time >= Self.comes { clock.fly() }
                    if time >= Self.comes + Self.flies { DispatchQueue.main.async { end() } }
                }
            }
            .background { Nearer() }
            .ignoresSafeArea()
            .allowsHitTesting(false)
            .accessibilityHidden(true)
            .onAppear { Frames.shared.move(2) }
            // Whatever happens, it goes away.
            .task { try? await Task.sleep(nanoseconds: 3_500_000_000); end() }
        }
    }
    private func end() {
        // If it took too long for the flight, what's behind it still has to find its place.
        clock.fly()
        (Self.isOver, isOver) = (true, true)
    }

    private static func soft(_ x: Double) -> Double { let t = min(1, max(0, x)); return t * t * (3 - 2 * t) }

    static func draw(_ pen: GraphicsContext, _ size: CGSize, _ time: Double, isStill: Bool = false) {
        let flight = min(1, max(0, (time - comes) / flies)), all = Path(CGRect(origin: .zero, size: size).insetBy(dx: -2, dy: -2)), ink = Theme.charcoal
        if isStill { return pen.fill(all, with: .color(ink.opacity(1 - flight))) }
        // Everything is shown a little larger at first, and this with it.
        let side = max(209, min(min(size.width, size.height) * 0.5, 340)) / CGFloat(Nearer.much), middle = CGPoint(x: size.width / 2, y: size.height / 2)
        if flight <= 0 {
            pen.fill(all, with: .color(ink))
            let part = min(1, max(0, time / comes))
            // One after the other, fast at first.
            func come(_ from: Double) -> Double { 1 - pow(1 - min(1, max(0, (part - from) / (1 - from))), 2.6) }
            let left = come(0), light = min(1, part * 5), reach = side * CGFloat(0.4 + 0.5 * left)
            let glow = Gradient(colors: [Sign.cool[2].opacity(0.30 * light), Sign.cool[2].opacity(0)])
            pen.fill(Path(ellipseIn: CGRect(x: middle.x - reach, y: middle.y - reach, width: reach * 2, height: reach * 2)), with: .radialGradient(glow, center: middle, startRadius: 0, endRadius: reach))
            return Sign.draw(pen, side: side, at: CGPoint(x: middle.x - side / 2, y: middle.y - side / 2), left: CGFloat(part > 0 ? max(0.001, left) : 0), right: CGFloat(come(0.16)), light: light)
        }
        // A little back before the jump, and then faster and faster.
        let unit = side / 1024, far = Double(max(size.width, size.height) / 2 / unit / 42)
        let back = 1 - 0.10 * sin(min(1, flight / 0.24) * .pi)
        let run: Double = min(1, max(0, (flight - 0.16) / 0.84))
        let grown = CGFloat(exp(log(far) * pow(run, 1.9)) * back), scale = unit * grown
        let low = middle.y + (470 - 512) * unit
        let move = CGAffineTransform(translationX: middle.x, y: low).scaledBy(x: scale, y: scale).translatedBy(x: -512, y: -470)
        // The T becomes fifty times as large as the screen. Only what's on the screen of it is drawn, with a little more around it, so that the glow of the cut isn't seen.
        let more: CGFloat = 48
        let seen = CGRect(x: (-more - middle.x) / scale + 512, y: (-more - low) / scale + 470, width: (size.width + 2 * more) / scale, height: (size.height + 2 * more) / scale)
        let hole = Path(Sign.whole.cgPath.intersection(CGPath(rect: seen, transform: nil))).applying(move), open = min(1, max(0, (flight - 0.10) / 0.30))
        // Everything but the T stays dark.
        var wall = hole
        wall.addPath(all)
        pen.fill(wall, with: .color(ink), style: FillStyle(eoFill: true))
        // The T itself turns from paint into glass.
        if open < 1 { Sign.draw(pen, side: side * grown, at: CGPoint(x: middle.x - 512 * scale, y: middle.y + (470 - 512) * unit - 470 * scale), light: 1 - soft(open)) }
        // And its edge glows in all its colours as it flies by.
        let rim = open * pow(1 - flight, 0.6), reach = 320 * min(scale, size.width / 300)
        let colours = Gradient(colors: Array(Sign.cool.prefix(3)) + Sign.warm.prefix(3).reversed())
        var edge = pen
        let rims: [(CGFloat, Double)] = [(30, 0.06), (16, 0.12), (7, 0.28), (2.2, 0.95)]
        for (wide, light) in rims {
            edge.opacity = rim * light
            edge.stroke(hole, with: .linearGradient(colours, startPoint: CGPoint(x: middle.x - reach, y: 0), endPoint: CGPoint(x: middle.x + reach, y: 0)), lineWidth: wide)
        }
    }

    /// What's behind the T settles into its place while one flies through it. Only the picture of it moves: a finger finds everything where it belongs.
    private struct Nearer: UIViewRepresentable {
        static let much = 1.16
        private static weak var page: CALayer?
        private static func move(to end: Double, _ seconds: Double) {
            let near = CABasicAnimation(keyPath: "transform.scale")
            near.fromValue = much
            near.toValue = end
            near.duration = seconds
            near.timingFunction = CAMediaTimingFunction(controlPoints: 0.2, 0.6, 0.25, 1)
            page?.add(near.smooth(), forKey: "nearer")
        }
        @MainActor static func go() { move(to: 1, OpeningLayer.flies); page = nil }

        final class Scout: UIView {
            override func didMoveToWindow() {
                super.didMoveToWindow()
                guard !OpeningLayer.isOver, Nearer.page == nil, !UIAccessibility.isReduceMotionEnabled, let view = window?.rootViewController?.view else { return }
                Nearer.page = view.layer
                Nearer.move(to: Nearer.much, 4)
            }
        }
        func makeUIView(context: Context) -> Scout { let view = Scout(); view.isUserInteractionEnabled = false; return view }
        func updateUIView(_ view: Scout, context: Context) {}
    }
}

import Combine
import SwiftUI

/// The colours of a cover, as soft pools of light that drift slowly around each other.
/// Everything out of focus is worked out once. After that the system only turns a few pictures, which costs next to nothing.
struct LivingCover: UIViewRepresentable {
    let image: UIImage?
    /// Nothing is behind the glass yet, or the song has no cover: then the pools are graphite and steel.
    var isPlain = false
    /// How dark it has to be for white text. 1 leaves the colours alone.
    var strength = 1.0
    /// Where new colours come from, in parts of the view. Nil lets them fade in.
    var source: UnitPoint?
    /// The light moves with the music.
    var dances = false

    func makeUIView(context: Context) -> LivingCoverView { LivingCoverView() }
    func updateUIView(_ view: LivingCoverView, context: Context) {
        view.source = source.map { CGPoint(x: $0.x, y: $0.y) }
        view.dances = dances
        if image != nil || isPlain { view.show(image, strength) }
    }
}

final class LivingCoverView: UIView {
    private var scene: CALayer?
    private var shown: ObjectIdentifier?
    private var work: Task<Void, Never>?
    private var placed = CGSize.zero
    private static let plain = NSObject()
    var source: CGPoint?
    var dances = false { didSet { if dances != oldValue { listen() } } }
    private var beat: AnyCancellable?

    override init(frame: CGRect) {
        super.init(frame: frame)
        clipsToBounds = true
        isUserInteractionEnabled = false
    }
    required init?(coder: NSCoder) { fatalError("not used") }

    func show(_ image: UIImage?, _ strength: Double) {
        let id = image.map(ObjectIdentifier.init) ?? ObjectIdentifier(Self.plain)
        guard id != shown else { return }
        shown = id
        work?.cancel()
        if let ready = Self.made.object(forKey: Self.key(image, strength)) { return change(to: ready.pools) }
        work = Task { [weak self] in
            let pools = await Self.pools(image, strength)
            guard !Task.isCancelled, let self, let pools else { return }
            self.change(to: pools)
        }
    }

    // MARK: Worked out before

    /// Holds on to the picture too: as long as it's here, no other one can have its address.
    private final class Made {
        let image: UIImage?, pools: Pools
        init(_ image: UIImage?, _ pools: Pools) { (self.image, self.pools) = (image, pools) }
    }
    private static let made: NSCache<NSString, Made> = { let c = NSCache<NSString, Made>(); c.countLimit = 16; return c }()
    private static func key(_ image: UIImage?, _ strength: Double) -> NSString {
        let id = image.map { ObjectIdentifier($0) } ?? ObjectIdentifier(plain)
        return "\(id.hashValue) \(strength)" as NSString
    }
    private static func pools(_ image: UIImage?, _ strength: Double) async -> Pools? {
        if let ready = made.object(forKey: key(image, strength)) { return ready.pools }
        guard let pools = await Task.detached(priority: .userInitiated, operation: { Pools(image, strength) }).value else { return nil }
        made.setObject(Made(image, pools), forKey: key(image, strength))
        return pools
    }
    /// So that the colours are there at once when they're needed.
    static func prepare(_ image: UIImage?) async { _ = await pools(image, 1) }
    /// The light around a cover, as wide as one and a half covers.
    static func glow(_ image: UIImage?) async -> (light: CGImage?, halo: CGImage?, tints: [UIColor]) {
        guard image != nil, let pools = await pools(image, 1) else { return (nil, nil, []) }
        return (pools.glow, pools.halo, pools.tints)
    }

    private func change(to pools: Pools) {
        let new = CALayer(), old = scene
        let base = CALayer()
        base.contents = pools.base
        base.contentsGravity = .resize
        base.magnificationFilter = .trilinear
        new.addSublayer(base)
        for pool in pools.pools {
            // An arm that turns around the middle, with a pool of colour at its end.
            let arm = CALayer(), light = CALayer()
            light.contents = pool
            arm.addSublayer(light)
            new.addSublayer(arm)
        }
        layer.addSublayer(new)
        scene = new
        placed = .zero
        place()
        dance()
        if let old, let source, window != nil, bounds.width > 0, !UIAccessibility.isReduceMotionEnabled { return bloom(new, over: old, from: source) }
        if old != nil || window != nil {
            let appear = CABasicAnimation(keyPath: "opacity")
            appear.fromValue = 0
            appear.toValue = 1
            appear.duration = old == nil ? 0.5 : 1.1
            appear.timingFunction = CAMediaTimingFunction(name: .easeInEaseOut)
            new.add(appear.smooth(), forKey: "appear")
        }
        if let old { DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) { old.removeFromSuperlayer() } }
    }

    /// The new colours spread from the cover over everything, like ink in water, with a soft edge of light in front.
    private func bloom(_ new: CALayer, over old: CALayer, from source: CGPoint) {
        let middle = CGPoint(x: new.bounds.midX + (source.x - 0.5) * bounds.width, y: new.bounds.midY + (source.y - 0.5) * bounds.height)
        // Big enough to reach the furthest corner with the part that covers completely.
        let far = hypot(max(source.x, 1 - source.x) * bounds.width, max(source.y, 1 - source.y) * bounds.height), size = far * 2 / Self.solid * 1.04
        let hole = CALayer(), front = CALayer()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        for (part, picture) in [(hole, Self.disc), (front, Self.ring)] {
            part.contents = picture
            part.bounds = CGRect(x: 0, y: 0, width: size, height: size)
            part.position = middle
        }
        new.mask = hole
        front.opacity = 0
        new.addSublayer(front)
        CATransaction.commit()
        let grow = CABasicAnimation(keyPath: "transform.scale")
        grow.fromValue = 0.04
        grow.toValue = 1
        grow.duration = 1.15
        grow.timingFunction = CAMediaTimingFunction(controlPoints: 0.32, 0.02, 0.24, 1)
        let glow = CAKeyframeAnimation(keyPath: "opacity")
        glow.values = [0, 0.55, 0.3, 0]
        glow.keyTimes = [0, 0.18, 0.55, 0.9]
        glow.duration = grow.duration
        hole.add(grow.smooth(), forKey: "grow")
        front.add(grow, forKey: "grow")
        front.add(glow.smooth(), forKey: "glow")
        Frames.shared.move(1.3)
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.1) {
            // Now it covers everything, so the edge isn't needed any more.
            CATransaction.begin()
            CATransaction.setDisableActions(true)
            new.mask = nil
            front.removeFromSuperlayer()
            old.removeFromSuperlayer()
            CATransaction.commit()
        }
    }

    /// How much of the disc covers completely, seen from its middle.
    private static let solid = 0.72
    private static let disc = round { r in r < solid ? 1 : 1 - smooth((r - solid) / (1 - solid)) }
    private static let ring = round { r in let away = (r - 0.8) / 0.13; return 0.5 * exp(-away * away) * (1 - smooth((r - 0.9) / 0.1)) }
    private static func smooth(_ x: Double) -> Double { let t = min(1, max(0, x)); return t * t * (3 - 2 * t) }
    /// White that's as strong at a distance from the middle as it's told.
    private static func round(_ light: (Double) -> Double) -> CGImage? {
        let n = 256, half = Double(n - 1) / 2
        var bytes = [UInt8](repeating: 0, count: n * n * 4)
        for y in 0..<n { for x in 0..<n {
            let dx = (Double(x) - half) / half, dy = (Double(y) - half) / half
            let value = UInt8(max(0, min(1, light((dx * dx + dy * dy).squareRoot()))) * 255)
            for c in 0..<4 { bytes[(y * n + x) * 4 + c] = value }
        } }
        return bytes.withUnsafeMutableBytes { CGContext(data: $0.baseAddress, width: n, height: n, bitsPerComponent: 8, bytesPerRow: n * 4, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)?.makeImage() }
    }

    // MARK: The music

    private func listen() {
        beat = dances ? Beat.shared.$turn.receive(on: DispatchQueue.main).sink { [weak self] _ in self?.dance() } : nil
        if !dances { dance() }
    }

    /// Every pool of light follows its own part of the sound.
    private func dance() {
        for (n, arm) in (scene?.sublayers ?? []).dropFirst().prefix(4).enumerated() {
            arm.removeAnimation(forKey: "beat")
            guard dances, !UIAccessibility.isReduceMotionEnabled, let beat = Beat.shared.dance("opacity", band: [0, 1, 0, 2][n], from: 0.62, to: 1) else { continue }
            arm.add(beat, forKey: "beat")
        }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        place()
    }

    private func place() {
        guard let scene, bounds.width > 0, bounds.size != placed else { return }
        // While it grows or shrinks, the colours are only cut off differently. They don't start over.
        if placed != .zero, bounds.width <= placed.width, bounds.height <= placed.height { return center(scene) }
        placed = bounds.size
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        let side = hypot(bounds.width, bounds.height)
        scene.bounds = CGRect(x: 0, y: 0, width: side, height: side)
        center(scene)
        for (n, part) in (scene.sublayers ?? []).prefix(5).enumerated() {
            part.frame = scene.bounds
            guard n > 0, let light = part.sublayers?.first else { continue }
            let i = n - 1, size = side * [0.95, 0.8, 0.9, 0.7][i % 4], away = side * [0.24, 0.3, 0.2, 0.33][i % 4], angle = CGFloat(i) * .pi / 2 + 0.6
            light.bounds = CGRect(x: 0, y: 0, width: size, height: size)
            light.position = CGPoint(x: side / 2 + cos(angle) * away, y: side / 2 + sin(angle) * away)
            guard !UIAccessibility.isReduceMotionEnabled else { continue }
            part.add(turn([44.0, 61, 53, 78][i % 4], i % 2 == 0 ? 1 : -1), forKey: "turn")
            light.add(turn([37.0, 49, 71, 58][i % 4], i % 2 == 0 ? -1 : 1), forKey: "turn")
            let breathe = CABasicAnimation(keyPath: "transform.scale")
            breathe.fromValue = 0.85
            breathe.toValue = 1.2
            breathe.duration = [13.0, 17, 11, 15][i % 4]
            breathe.autoreverses = true
            breathe.timingFunction = CAMediaTimingFunction(name: .easeInEaseOut)
            light.add(endless(breathe), forKey: "breathe")
        }
        CATransaction.commit()
    }

    private func center(_ scene: CALayer) {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        scene.position = CGPoint(x: bounds.midX, y: bounds.midY)
        CATransaction.commit()
    }

    private func turn(_ seconds: Double, _ way: Double) -> CAAnimation {
        let turn = CABasicAnimation(keyPath: "transform.rotation.z")
        turn.fromValue = 0
        turn.toValue = 2 * Double.pi * way
        turn.duration = seconds
        return endless(turn)
    }

    private func endless(_ animation: CABasicAnimation) -> CAAnimation {
        animation.repeatCount = .infinity
        animation.isRemovedOnCompletion = false  // goes on after the app was in the background
        animation.preferredFrameRateRange = Frames.endless
        return animation
    }
}

/// A cover out of focus: the whole of it, and four round pools from its corners.
private struct Pools {
    var base: CGImage
    var pools: [CGImage] = []
    /// The light that the cover throws on what's behind it.
    var glow: CGImage?
    /// The same around a record.
    var halo: CGImage?
    /// One lively colour from every quarter.
    var tints: [UIColor] = []
    private static let side = 48

    init?(_ image: UIImage?, _ strength: Double) {
        let n = Self.side
        var pixels = [Double](repeating: 0, count: n * n * 3)
        if let picture = image?.cgImage {
            var bytes = [UInt8](repeating: 0, count: n * n * 4)
            // The middle square, like the cover shows it.
            let w = Double(picture.width), h = Double(picture.height), scale = Double(n) / max(1, min(w, h))
            bytes.withUnsafeMutableBytes { raw in
                let context = CGContext(data: raw.baseAddress, width: n, height: n, bitsPerComponent: 8, bytesPerRow: n * 4, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)
                context?.interpolationQuality = .medium
                context?.draw(picture, in: CGRect(x: (Double(n) - w * scale) / 2, y: (Double(n) - h * scale) / 2, width: w * scale, height: h * scale))
            }
            for i in 0..<n * n { for c in 0..<3 { pixels[i * 3 + c] = Double(bytes[i * 4 + c]) / 255 } }
        } else {
            // Graphite with a little steel.
            let corners: [[Double]] = [[0.25, 0.26, 0.285], [0.085, 0.088, 0.10], [0.055, 0.056, 0.064], [0.17, 0.18, 0.205]]
            for y in 0..<n { for x in 0..<n { for c in 0..<3 {
                let u = Double(x) / Double(n - 1), v = Double(y) / Double(n - 1)
                pixels[(y * n + x) * 3 + c] = (corners[0][c] * (1 - u) + corners[1][c] * u) * (1 - v) + (corners[2][c] * (1 - u) + corners[3][c] * u) * v
            } } }
        }
        // Livelier colours, but never so bright that white text gets lost on them.
        var light = 0.0
        let lively = image == nil ? 1 : 1.45
        for i in 0..<n * n {
            let r = pixels[i * 3], g = pixels[i * 3 + 1], b = pixels[i * 3 + 2], y = 0.299 * r + 0.587 * g + 0.114 * b
            light += y
            for (c, v) in [r, g, b].enumerated() { pixels[i * 3 + c] = min(1, max(0, y + (v - y) * lively)) }
        }
        light /= Double(n * n)
        if image != nil {
            var bright = pixels
            let lift = min(2.2, 0.62 / max(light, 0.05))
            for i in bright.indices { bright[i] = min(1, bright[i] * max(1, lift)) }
            for _ in 0..<2 { Self.soften(&bright, n, 4) }
            glow = Self.picture(bright, n, x: 0, y: 0, side: n, edge: .square)
            halo = Self.picture(bright, n, x: 0, y: 0, side: n, edge: .ring)
            for (x, y) in [(12, 12), (36, 12), (36, 36), (12, 36)] {
                let i = (y * n + x) * 3, most = max(bright[i], bright[i + 1], bright[i + 2], 0.05)
                tints.append(UIColor(red: bright[i] / most, green: bright[i + 1] / most, blue: bright[i + 2] / most, alpha: 1))
            }
        }
        let limit = 0.36 * strength, factor = light > limit ? limit / light : image == nil ? 1 : min(1.25, limit / max(light, 0.01))
        for i in pixels.indices { pixels[i] = min(1, pixels[i] * factor) }
        for _ in 0..<3 { Self.soften(&pixels, n, 5) }
        guard let whole = Self.picture(pixels, n, x: 0, y: 0, side: n, edge: .none) else { return nil }
        base = whole
        // Each pool shows more than its quarter, so that neighbours share colours.
        let part = n * 5 / 8
        for (x, y) in [(0, 0), (n - part, 0), (n - part, n - part), (0, n - part)] {
            if let pool = Self.picture(pixels, n, x: x, y: y, side: part, edge: .round) { pools.append(pool) }
        }
    }

    /// The average of the neighbours, first along the rows, then along the columns.
    private static func soften(_ pixels: inout [Double], _ n: Int, _ reach: Int) {
        for down in [false, true] {
            let old = pixels
            for a in 0..<n { for b in 0..<n { for c in 0..<3 {
                var sum = 0.0
                for k in -reach...reach {
                    let i = min(n - 1, max(0, b + k))
                    sum += old[(down ? i * n + a : a * n + i) * 3 + c]
                }
                pixels[(down ? b * n + a : a * n + b) * 3 + c] = sum / Double(2 * reach + 1)
            } } }
        }
    }

    private enum Edge { case none, round, square, ring }
    /// Enlarged smoothly, and for pools with an edge that fades to nothing.
    private static func picture(_ pixels: [Double], _ n: Int, x: Int, y: Int, side: Int, edge: Edge) -> CGImage? {
        let size = 128
        var bytes = [UInt8](repeating: 255, count: size * size * 4)
        for j in 0..<size { for i in 0..<size {
            let u = Double(x) + Double(i) / Double(size - 1) * Double(side - 1), v = Double(y) + Double(j) / Double(size - 1) * Double(side - 1)
            let x0 = Int(u), y0 = Int(v), x1 = min(n - 1, x0 + 1), y1 = min(n - 1, y0 + 1), fx = u - Double(x0), fy = v - Double(y0)
            var alpha = 1.0
            let dx = Double(i) / Double(size - 1) * 2 - 1, dy = Double(j) / Double(size - 1) * 2 - 1
            if edge == .round {
                let t = max(0, min(1, 1 - (dx * dx + dy * dy).squareRoot()))
                alpha = t * t * (3 - 2 * t)
            } else if edge == .ring {
                let t = max(0, 1 - max(0, (dx * dx + dy * dy).squareRoot() - 0.56) / 0.44)
                alpha = t * t * (3 - 2 * t)
            } else if edge == .square {
                // Full behind the cover, which is two thirds as wide, and gone at the edge.
                let ax = max(0, abs(dx) - 0.56), ay = max(0, abs(dy) - 0.56), t = max(0, 1 - (ax * ax + ay * ay).squareRoot() / 0.44)
                alpha = t * t * (3 - 2 * t)
            }
            // A little noise hides the steps between dark shades.
            let noise = (Double((i &* 73 &+ j &* 151 &+ i &* j &* 37) & 255) / 255 - 0.5) / 255
            for c in 0..<3 {
                let top = pixels[(y0 * n + x0) * 3 + c] * (1 - fx) + pixels[(y0 * n + x1) * 3 + c] * fx
                let bottom = pixels[(y1 * n + x0) * 3 + c] * (1 - fx) + pixels[(y1 * n + x1) * 3 + c] * fx
                bytes[(j * size + i) * 4 + c] = UInt8(max(0, min(255, ((top * (1 - fy) + bottom * fy + noise) * alpha * 255).rounded())))
            }
            bytes[(j * size + i) * 4 + 3] = UInt8(alpha * 255)
        } }
        return bytes.withUnsafeMutableBytes { raw in
            CGContext(data: raw.baseAddress, width: size, height: size, bitsPerComponent: 8, bytesPerRow: size * 4, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)?.makeImage()
        }
    }
}

/// The background of the player and of pages: the living colours of whatever is shown.
struct CoverGlow: View {
    let tune: Tune?
    var strength = 1.0
    var source: UnitPoint?
    var dances = false
    @State private var image: UIImage?
    @State private var looked = false

    var body: some View {
        LivingCover(image: image ?? tune.flatMap { Covers.ready($0, 48) }, isPlain: looked && image == nil, strength: strength, source: source, dances: dances)
            .accessibilityHidden(true)
            .task(id: tune?.art ?? tune?.id) {
                guard let tune else { return }
                let found = await Covers.load(tune, 48)
                guard !Task.isCancelled else { return }
                image = found
                looked = true
            }
    }
}

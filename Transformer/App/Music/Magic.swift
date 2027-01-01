import Metal
import QuartzCore
import SwiftUI

/// What the graphics chip draws over the whole app: a wave that runs through everything, and dust that the wind takes.
/// It works with a picture of what's there, so nothing underneath has to know about it. While nothing happens there's nothing here.
@MainActor
final class Magic {
    static let shared = Magic()
    /// The pane above everything, see `SkyLayer`.
    weak var home: UIView? { didSet { if home !== oldValue { Self.start() } } }

    /// Something that's drawn for a while. Places and sizes are points in the pane.
    private struct Act {
        enum Kind { case wave, dust }
        var kind: Kind, picture: MTLTexture
        /// Where the picture was.
        var place: CGRect
        var seconds: Double
        /// What the shader has to know at this moment: where there's something to draw, and eight numbers.
        var facts: (Double) -> (CGRect, [Float])
        var start: CFTimeInterval?
    }
    private var acts: [Act] = []
    private var layer: CAMetalLayer?
    private var isShown = false

    private init() {
        // Nothing may be drawn in the background.
        NotificationCenter.default.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { _ in
            MainActor.assumeIsolated { Magic.shared.acts = []; Magic.shared.leave() }
        }
    }

    private var canDraw: Bool { Self.kit != nil && home?.window != nil && !UIAccessibility.isReduceMotionEnabled && UIApplication.shared.applicationState == .active }

    // MARK: What it can do

    /// A wave runs from here through the whole app. The place is in the window.
    func wave(from place: CGPoint, _ colour: UIColor, _ power: Double) {
        guard canDraw, let home, let root = home.window?.rootViewController, root.presentedViewController == nil, !acts.contains(where: { $0.kind == .wave }) else { return }
        let whole = home.bounds, at = home.convert(place, from: nil)
        guard let picture = shoot(root.view, [whole], scale: 2)?.first else { return }
        var red: CGFloat = 1, green: CGFloat = 1, blue: CGFloat = 1, full: CGFloat = 1
        colour.getRed(&red, green: &green, blue: &blue, alpha: &full)
        // As far as the corner that's the farthest away.
        let far = Double(hypot(max(at.x, whole.width - at.x), max(at.y, whole.height - at.y)))
        let light = [Double(red), Double(green), Double(blue)]
        put(Act(kind: .wave, picture: picture, place: whole, seconds: 0.9) { part in
            let rest: Double = 1 - part, front: Double = (1 - rest * rest) * far * 1.12, high: Double = power * rest * rest * min(1, part / 0.06), wide: Double = 54 + 70 * part
            let reach = CGFloat(front + 2.7 * wide)
            let ring = CGRect(x: at.x - reach, y: at.y - reach, width: reach * 2, height: reach * 2).intersection(whole)
            let first: [Float] = [Float(at.x), Float(at.y), Float(front), Float(wide), Float(26 * high)]
            return (ring, first + light.map { Float($0 * high) })
        })
    }

    /// What's in these places of the window turns to dust. False when it can't.
    func dust(_ places: [CGRect], of view: UIView) -> Bool {
        guard canDraw, let home, !places.isEmpty else { return false }
        let scale = home.window?.screen.scale ?? 3
        // On the grid of the screen, so that nothing looks different at first.
        let spots = places.map { place -> CGRect in
            let here = home.convert(place, from: nil)
            return CGRect(x: (here.minX * scale).rounded() / scale, y: (here.minY * scale).rounded() / scale, width: (here.width * scale).rounded() / scale, height: (here.height * scale).rounded() / scale)
        }
        guard let pictures = shoot(view, spots, scale: scale), pictures.count == spots.count else { return false }
        for (n, (picture, spot)) in zip(pictures, spots).enumerated() {
            let pause = Double(n) * 0.045, seed = Float.random(in: 0..<50)
            let room = CGRect(x: spot.minX - 40, y: spot.minY - 170, width: spot.width + 240, height: spot.height + 210)
            // Until it's its turn, it lies there as if nothing had happened.
            put(Act(kind: .dust, picture: picture, place: spot, seconds: Dust.seconds + pause) { part in
                let own = max(0, part * (Dust.seconds + pause) - pause) / Dust.seconds
                return (room, [Float(own), 2.2, seed, 0, 0, 0, 0, 0])
            })
        }
        return true
    }

    /// Pictures of these places, as they look right now. The background in them is there, too.
    private func shoot(_ view: UIView, _ places: [CGRect], scale: CGFloat) -> [MTLTexture]? {
        guard let kit = Self.kit, let home, let first = places.first, let colours = CGColorSpace(name: CGColorSpace.sRGB) else { return nil }
        let all = places.dropFirst().reduce(first) { $0.union($1) }
        let wide = Int((all.width * scale).rounded()), high = Int((all.height * scale).rounded())
        guard wide > 0, high > 0, wide <= 8192, high <= 8192 else { return nil }
        let kind = CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue
        guard let context = CGContext(data: nil, width: wide, height: high, bitsPerComponent: 8, bytesPerRow: wide * 4, space: colours, bitmapInfo: kind), let bytes = context.data else { return nil }
        context.translateBy(x: 0, y: CGFloat(high))
        context.scaleBy(x: scale, y: -scale)
        let corner = view.convert(all.origin, from: home)
        UIGraphicsPushContext(context)
        let works = view.drawHierarchy(in: CGRect(x: view.bounds.minX - corner.x, y: view.bounds.minY - corner.y, width: view.bounds.width, height: view.bounds.height), afterScreenUpdates: false)
        UIGraphicsPopContext()
        guard works else { return nil }
        return places.compactMap { place in
            let x = Int(((place.minX - all.minX) * scale).rounded()), y = Int(((place.minY - all.minY) * scale).rounded())
            let w = min(wide - x, Int((place.width * scale).rounded())), h = min(high - y, Int((place.height * scale).rounded()))
            guard w > 0, h > 0 else { return nil }
            let plan = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: .bgra8Unorm, width: w, height: h, mipmapped: false)
            plan.usage = .shaderRead
            guard let texture = kit.device.makeTexture(descriptor: plan) else { return nil }
            texture.replace(region: MTLRegionMake2D(0, 0, w, h), mipmapLevel: 0, withBytes: bytes + y * context.bytesPerRow + x * 4, bytesPerRow: context.bytesPerRow)
            return texture
        }
    }

    // MARK: Drawing

    private func put(_ act: Act) {
        guard let kit = Self.kit, let home else { return }
        if layer == nil {
            let new = CAMetalLayer()
            new.device = kit.device
            new.isOpaque = false
            new.pixelFormat = .bgra8Unorm
            new.colorspace = CGColorSpace(name: CGColorSpace.sRGB)
            new.framebufferOnly = true
            new.presentsWithTransaction = true
            new.contentsScale = home.window?.screen.scale ?? 3
            CATransaction.begin()
            CATransaction.setDisableActions(true)
            new.frame = home.bounds
            new.drawableSize = CGSize(width: (home.bounds.width * new.contentsScale).rounded(), height: (home.bounds.height * new.contentsScale).rounded())
            home.layer.insertSublayer(new, at: 0)
            CATransaction.commit()
            layer = new
        }
        acts.append(act)
        Frames.shared.run(self) { [weak self] now in self?.draw(now) ?? false }
    }

    private func leave() {
        layer?.removeFromSuperlayer()
        layer = nil
        isShown = false
    }

    private func draw(_ now: CFTimeInterval) -> Bool {
        for i in acts.indices where acts[i].start == nil { acts[i].start = now }
        acts.removeAll { now - ($0.start ?? now) >= $0.seconds }
        guard !acts.isEmpty, let kit = Self.kit, let layer, let home else { leave(); return false }
        // Without a place to draw to, time goes on all the same.
        guard let drawable = layer.nextDrawable(), let work = kit.queue.makeCommandBuffer() else { return true }
        let pass = MTLRenderPassDescriptor()
        pass.colorAttachments[0].texture = drawable.texture
        pass.colorAttachments[0].loadAction = .clear
        pass.colorAttachments[0].clearColor = MTLClearColor(red: 0, green: 0, blue: 0, alpha: 0)
        pass.colorAttachments[0].storeAction = .store
        guard let pen = work.makeRenderCommandEncoder(descriptor: pass) else { return true }
        for act in acts {
            let (room, facts) = act.facts(min(1, max(0, now - (act.start ?? now)) / act.seconds))
            guard !room.isNull, room.width > 0, room.height > 0 else { continue }
            let frame: [CGFloat] = [room.minX, room.minY, room.width, room.height, home.bounds.width, home.bounds.height, act.place.minX, act.place.minY, act.place.width, act.place.height]
            let values: [Float] = frame.map { Float($0) } + facts
            pen.setRenderPipelineState(act.kind == .wave ? kit.wave : kit.dust)
            pen.setVertexBytes(values, length: values.count * MemoryLayout<Float>.stride, index: 0)
            pen.setFragmentBytes(values, length: values.count * MemoryLayout<Float>.stride, index: 0)
            pen.setFragmentTexture(act.picture, index: 0)
            pen.drawPrimitives(type: .triangleStrip, vertexStart: 0, vertexCount: 4)
        }
        pen.endEncoding()
        if isShown {
            layer.presentsWithTransaction = false
            work.present(drawable)
            work.commit()
        } else {
            // The first picture appears together with the layer.
            work.commit()
            work.waitUntilScheduled()
            drawable.present()
            isShown = true
        }
        return true
    }

    // MARK: Getting ready

    private final class Kit: @unchecked Sendable {
        let device: MTLDevice, queue: MTLCommandQueue, wave: MTLRenderPipelineState, dust: MTLRenderPipelineState

        /// Takes a moment. Nil where there's no graphics chip that can do it.
        init?() {
            guard let device = MTLCreateSystemDefaultDevice(), let queue = device.makeCommandQueue() else { return nil }
            do {
                let library = try device.makeLibrary(source: Magic.source, options: nil)
                func build(_ name: String) throws -> MTLRenderPipelineState {
                    let plan = MTLRenderPipelineDescriptor()
                    plan.vertexFunction = library.makeFunction(name: "magic_corner")
                    plan.fragmentFunction = library.makeFunction(name: name)
                    let target = plan.colorAttachments[0]!
                    target.pixelFormat = .bgra8Unorm
                    target.isBlendingEnabled = true
                    target.sourceRGBBlendFactor = .one
                    target.sourceAlphaBlendFactor = .one
                    target.destinationRGBBlendFactor = .oneMinusSourceAlpha
                    target.destinationAlphaBlendFactor = .oneMinusSourceAlpha
                    return try device.makeRenderPipelineState(descriptor: plan)
                }
                (self.device, self.queue, self.wave, self.dust) = (device, queue, try build("magic_wave"), try build("magic_dust"))
            } catch {
                #if DEBUG
                print("MAGIC doesn't work: \(error)")
                #endif
                return nil
            }
        }
    }

    private static var kit: Kit?
    private static var building: Task<Kit?, Never>?
    static var isReady: Bool { kit != nil }

    /// Builds the shaders out of sight. It's enough to ask once, asking more often does no harm.
    static func start() {
        guard building == nil else { return }
        let work = Task.detached(priority: .utility) { Kit() }
        building = work
        Task { kit = await work.value }
    }
    /// For whoever can't do without.
    static func ready() async -> Bool { start(); if let building { kit = await building.value }; return isReady }

    // say: 0-3 where to draw, 4-5 how large the pane is, 6-9 where the picture was. From 10 on it's different for each.
    nonisolated static let source = """
    #include <metal_stdlib>
    using namespace metal;

    struct Spot { float4 at [[position]]; float2 p; };

    vertex Spot magic_corner(uint n [[vertex_id]], constant float *say [[buffer(0)]]) {
        float2 at = float2(say[0], say[1]) + float2(float(n & 1), float(n >> 1)) * float2(say[2], say[3]);
        Spot s;
        s.at = float4(at.x / say[4] * 2.0 - 1.0, 1.0 - at.y / say[5] * 2.0, 0.0, 1.0);
        s.p = at - float2(say[6], say[7]);
        return s;
    }

    // 10-11 where it began, 12 how far it is, 13 how wide, 14 how much it bends, 15-17 its light.
    fragment float4 magic_wave(Spot s [[stage_in]], constant float *say [[buffer(0)]], texture2d<float> picture [[texture(0)]]) {
        constexpr sampler look(filter::linear, address::clamp_to_edge);
        float2 size = float2(say[8], say[9]), away = s.p - float2(say[10], say[11]);
        float far = length(away), x = (far - say[12]) / say[13];
        // Before the front nothing has happened yet, and far behind it the lake is calm again.
        float there = smoothstep(-5.0, -3.4, x) * (1.0 - smoothstep(1.9, 2.6, x)) * min(1.0, say[14] * 0.6);
        if (there <= 0.0) return float4(0.0);
        float crest = exp(-x * x), trail = x < 0.0 ? 0.34 * exp(x * 0.9) * sin(x * 3.4) : 0.0;
        float2 way = away / max(far, 1.0) * (-x * crest * 2.0 + trail) * say[14];
        float3 c = float3(picture.sample(look, (s.p + way * 1.34) / size).r, picture.sample(look, (s.p + way) / size).g, picture.sample(look, (s.p + way * 0.66) / size).b);
        float shine = crest * 0.20 + max(0.0, -x) * crest * 0.34;
        c = clamp(c + float3(say[15], say[16], say[17]) * shine, 0.0, 1.0);
        return float4(c * there, there);
    }

    static float chance(float2 p) {
        float2 q = fract(p * float2(0.1031, 0.1030) + 0.137);
        q += dot(q, q.yx + 33.33);
        return fract((q.x + q.y) * q.x);
    }

    static float noise(float2 p) {
        float2 i = floor(p), f = fract(p);
        float2 u = f * f * (3.0 - 2.0 * f);
        return mix(mix(chance(i), chance(i + float2(1.0, 0.0)), u.x), mix(chance(i + float2(0.0, 1.0)), chance(i + float2(1.0, 1.0)), u.x), u.y) * 2.0 - 1.0;
    }

    // Each grain belongs to one of several winds. So for each place it's enough to ask each wind which grain it would have brought here.
    // 10 how far it is, 11 how large a grain is, 12 chance.
    fragment float4 magic_dust(Spot s [[stage_in]], constant float *say [[buffer(0)]], texture2d<float> picture [[texture(0)]]) {
        constexpr sampler look(filter::linear, address::clamp_to_zero);
        float2 size = float2(say[8], say[9]), p = s.p;
        float part = say[10], grain = say[11], seed = say[12];
        float4 sum = float4(0.0);
        for (int n = 0; n < 6; n++) {
            float k = float(n), own = 0.0;
            // It begins on the right and eats its way to the left.
            float2 from = p;
            for (int again = 0; again < 2; again++) {
                float along = clamp(from.x / size.x, 0.0, 1.0);
                float edge = noise(float2(from.y / 26.0 + seed, 3.0)) * 0.06;
                own = clamp(part * 1.5 - (1.0 - along) * 0.5 + edge - k * 0.02, 0.0, 1.0);
                float push = own * own;
                float2 wind = float2((40.0 + 24.0 * k) * push, -(26.0 + 20.0 * fmod(k * 2.0, 5.0)) * push);
                float2 whirl = float2(noise(p / 34.0 + seed + k * 7.0), noise(p / 34.0 - seed + k * 5.0)) * 30.0 * push;
                from = p - wind - whirl;
            }
            float2 cell = floor(from / grain);
            if (floor(chance(cell + seed) * 6.0) != k) continue;
            float2 middle = (cell + 0.5) * grain;
            if (own > 0.0 && (middle.x < 0.0 || middle.y < 0.0 || middle.x > size.x || middle.y > size.y)) continue;
            float left = 1.0 - own;
            // First whole, then round, then gone.
            float round = own <= 0.0 ? 1.0 : clamp((grain * (0.35 + 0.55 * left) * (1.0 - 0.6 * own) - length(from - middle)) / 0.5 + 0.5, 0.0, 1.0);
            float4 c = picture.sample(look, (own <= 0.0 ? from : middle) / size);
            c.rgb += own * left * 0.65 * c.a * dot(c.rgb, float3(0.4));
            sum += c * (round * left * left * (3.0 - 2.0 * left));
        }
        return clamp(sum, 0.0, 1.0);
    }
    """
}

/// What's removed turns to dust.
@MainActor
final class Dust: ObservableObject {
    static let shared = Dust()
    nonisolated static let seconds = 0.95
    /// Their dust is there instead.
    @Published private(set) var gone: Set<AnyHashable> = []
    private struct Weak { weak var spot: Spot? }
    private var spots: [AnyHashable: Weak] = [:]
    private static let most = 9

    /// Those that can be seen turn to dust. As soon as there's room to close, it removes them for real; that happens in any case.
    /// A question that was answered needs a moment to go away.
    static func away<ID: Hashable>(_ ids: [ID], after wait: Double = 0, _ remove: @escaping () -> Void) {
        guard wait == 0 || UIAccessibility.isReduceMotionEnabled || !Magic.isReady else {
            DispatchQueue.main.asyncAfter(deadline: .now() + wait) { away(ids, remove) }
            return
        }
        guard let window = Magic.shared.home?.window, let root = window.rootViewController?.view else { return remove() }
        // Only what can be seen of it, and nothing in a sheet, where the dust would be behind it.
        let places = ids.compactMap { id -> CGRect? in
            guard let spot = shared.spots[AnyHashable(id)]?.spot, spot.window === window, spot.isDescendant(of: root) else { return nil }
            var place = spot.convert(spot.bounds, to: nil).intersection(window.bounds), view = spot.superview
            while let now = view {
                if let list = now as? UIScrollView { place = place.intersection(list.convert(list.bounds.inset(by: list.adjustedContentInset), to: nil)) }
                view = now.superview
            }
            return !place.isNull && place.width > 20 && place.height > 8 ? place : nil
        }
        guard Magic.shared.dust(Array(places.prefix(most)), of: root) else { return remove() }
        let those = Set(ids.map { AnyHashable($0) })
        // The dust looks like what it was at first, so nobody sees them change places.
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.035) { shared.gone.formUnion(those) }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.42) { remove() }
        // If it's still there, or there again, one wants to see it.
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.1) { shared.gone.subtract(those) }
    }

    /// Lies behind a row and knows where it is, but only when it's asked. So it costs nothing while a list moves.
    fileprivate final class Spot: UIView {
        var id: AnyHashable? { didSet { if id != oldValue { tell() } } }
        override func didMoveToWindow() { super.didMoveToWindow(); tell() }
        private func tell() {
            guard window != nil, let id else { return }
            if Dust.shared.spots.count > 300 { Dust.shared.spots = Dust.shared.spots.filter { $0.value.spot?.window != nil } }
            Dust.shared.spots[id] = Weak(spot: self)
        }
    }
    fileprivate struct Marks: UIViewRepresentable {
        let id: AnyHashable
        func makeUIView(context: Context) -> Spot { let spot = Spot(); spot.isUserInteractionEnabled = false; spot.id = id; return spot }
        func updateUIView(_ spot: Spot, context: Context) { spot.id = id }
    }
}

private struct CanCrumble: ViewModifier {
    let id: AnyHashable
    @ObservedObject private var dust = Dust.shared
    func body(content: Content) -> some View {
        content.opacity(dust.gone.contains(id) ? 0 : 1).background { Dust.Marks(id: id).accessibilityHidden(true) }
    }
}

extension View {
    /// Something that can turn to dust, see `Dust.away`.
    func canCrumble(_ id: some Hashable) -> some View { modifier(CanCrumble(id: AnyHashable(id))) }
}

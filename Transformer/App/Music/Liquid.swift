import Combine
import Metal
import QuartzCore
import UIKit

/// Covers that behave like liquid glass: a new one flows over the old one, and a finger leaves rings like on water.
/// It's drawn by the graphics chip, and only while something moves. The rest of the time there's nothing here.
@MainActor
final class Liquid {
    /// Lies over the cover, in the same size. Hidden while nothing happens.
    let layer = CAMetalLayer()
    var isRunning: Bool { wave != nil || !drops.isEmpty }

    /// One cover on its way over another.
    private struct Melt {
        var old: MTLTexture, new: Picture
        var seed = Float.random(in: 0..<40)
        /// When its first picture was seen.
        var start: CFTimeInterval?
        var done: () -> Void
    }
    private struct Drop { var place: CGPoint, strength: CGFloat, start: CFTimeInterval? }

    private var wave: Melt?
    private var drops: [Drop] = []
    /// What the rings run over when no cover is on its way.
    private var base: Picture?
    /// What was drawn last.
    private var last: (values: [Float], old: MTLTexture, new: MTLTexture)?
    /// Which way the front runs, and where the lamp is: 1 is to the left.
    private var side: Float = 1
    private var isShown = false
    private var watching: AnyCancellable?

    static let meltTime = 0.95, dropTime = 1.75
    private static let mostDrops = 6
    nonisolated private static let largest = 1080

    init() {
        layer.isHidden = true
        layer.isOpaque = false
        layer.pixelFormat = .bgra8Unorm
        layer.colorspace = CGColorSpace(name: CGColorSpace.sRGB)
        layer.framebufferOnly = true
        let nothing = NSNull()
        layer.actions = ["bounds": nothing, "position": nothing, "hidden": nothing, "contents": nothing, "contentsScale": nothing]
        // Nothing may be drawn in the background, so whatever runs is at its end then.
        watching = NotificationCenter.default.publisher(for: UIApplication.didEnterBackgroundNotification).sink { [weak self] _ in self?.finish() }
    }

    func resize(_ size: CGSize, _ scale: CGFloat) {
        let pixels = CGSize(width: (size.width * scale).rounded(), height: (size.height * scale).rounded())
        guard pixels.width >= 1, pixels.height >= 1, pixels != layer.drawableSize else { return }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        layer.contentsScale = scale
        layer.drawableSize = pixels
        CATransaction.commit()
    }

    // MARK: What it can do

    /// The new cover flows over the old one. False when it can't, then the covers have to change some other way.
    /// `done` is called when nothing but the new cover is left, right before this goes out of sight.
    func melt(from old: UIImage, to new: UIImage, way: CGFloat, done: @escaping () -> Void) -> Bool {
        guard let kit = Self.kit, canDraw, let next = Self.find(new) else { return false }
        var under: MTLTexture? = Self.find(old)?.texture
        if isRunning, isShown, let last, let still = Self.still(kit, last.values, last.old, last.new) {
            // One was on its way already. The next one flows over whatever can be seen right now.
            under = still
            drops = []
        }
        guard let start = under else { return false }
        let before = wave?.done
        wave = nil
        before?()
        side = way < 0 ? -1 : 1
        wave = Melt(old: start, new: next, done: done)
        go()
        return true
    }

    /// Rings from where the finger was. The place goes from 0 to 1, down and to the right.
    func ripple(on image: UIImage, at place: CGPoint, strength: CGFloat) {
        guard canDraw else { return }
        if wave == nil {
            guard let picture = Self.find(image) else {
                Task { await Self.prepare(image) }
                return
            }
            base = picture
        }
        if drops.count >= Self.mostDrops { drops.removeFirst() }
        drops.append(Drop(place: place, strength: strength, start: nil))
        go()
    }

    private var canDraw: Bool { Self.isReady && layer.drawableSize.width >= 1 && UIApplication.shared.applicationState != .background }

    // MARK: Drawing

    private func go() {
        layer.device = Self.kit?.device
        if !isShown { layer.presentsWithTransaction = true }
        Frames.shared.run(self) { [weak self] now in self?.draw(now) ?? false }
    }

    /// Everything is where it should end up.
    private func finish() {
        let done = wave?.done
        wave = nil
        drops = []
        last = nil
        base = nil
        side = 1
        done?()
        layer.isHidden = true
        isShown = false
    }

    private func draw(_ now: CFTimeInterval) -> Bool {
        if wave != nil, wave?.start == nil { wave?.start = now }
        for i in drops.indices where drops[i].start == nil { drops[i].start = now }
        drops.removeAll { now - ($0.start ?? now) >= Self.dropTime }
        if let over = wave, now - (over.start ?? now) >= Self.meltTime {
            base = over.new
            wave = nil
            over.done()
        }
        guard isRunning, let kit = Self.kit, let old = wave?.old ?? base?.texture, let new = wave?.new.texture ?? base?.texture else {
            finish()
            return isRunning
        }
        let values = facts(now)
        layer.isHidden = false
        if isShown { layer.presentsWithTransaction = false }
        // Without a place to draw to, time goes on all the same.
        guard let drawable = layer.nextDrawable(), let work = kit.queue.makeCommandBuffer() else {
            layer.isHidden = !isShown
            return true
        }
        Self.paint(kit, work, drawable.texture, values, old, new)
        last = (values, old, new)
        if isShown {
            work.present(drawable)
            work.commit()
        } else {
            // The first picture appears together with the layer, or an old one would flash up.
            work.commit()
            work.waitUntilScheduled()
            drawable.present()
            isShown = true
        }
        return true
    }

    /// What the shader has to know, see there.
    private func facts(_ now: CFTimeInterval) -> [Float] {
        var say = [Float](repeating: 0, count: 32)
        say[1] = side
        say[3] = Float(drops.count)
        say[5] = -1
        if let wave {
            let time = max(0, now - (wave.start ?? now)), part = min(1, time / Self.meltTime)
            let run = 1 - pow(1 - part, 1.4)
            say[0] = Float(-0.33 + 1.72 * run)
            say[2] = Float(time)
            say[4] = wave.seed
            say[5] = Float(Self.smooth(0, 0.10, part) * (1 - Self.smooth(0.72, 1, part)))
            say[6] = Float(0.10 * run)
            say[7] = Float(0.20 * (1 - Self.smooth(0, 1, part)))
        }
        for (n, drop) in drops.prefix(Self.mostDrops).enumerated() {
            let age = max(0, now - (drop.start ?? now)), calm = exp(-age * 2.1)
            let fade = Self.smooth(0, 0.07, age) * (1 - Self.smooth(1.35, Self.dropTime, age))
            let place = 8 + n * 4
            say[place] = Float(drop.place.x)
            say[place + 1] = Float(drop.place.y)
            say[place + 2] = Float(age)
            say[place + 3] = Float(Double(drop.strength) * 0.095 * calm * fade)
        }
        return say
    }

    private static func smooth(_ from: Double, _ to: Double, _ x: Double) -> Double {
        let t = min(1, max(0, (x - from) / (to - from)))
        return t * t * (3 - 2 * t)
    }

    private static func paint(_ kit: Kit, _ work: MTLCommandBuffer, _ target: MTLTexture, _ values: [Float], _ old: MTLTexture, _ new: MTLTexture) {
        let pass = MTLRenderPassDescriptor()
        pass.colorAttachments[0].texture = target
        pass.colorAttachments[0].loadAction = .dontCare
        pass.colorAttachments[0].storeAction = .store
        guard let pen = work.makeRenderCommandEncoder(descriptor: pass) else { return }
        pen.setRenderPipelineState(kit.pipeline)
        pen.setFragmentBytes(values, length: values.count * MemoryLayout<Float>.stride, index: 0)
        pen.setFragmentTexture(old, index: 0)
        pen.setFragmentTexture(new, index: 1)
        pen.drawPrimitives(type: .triangle, vertexStart: 0, vertexCount: 3)
        pen.endEncoding()
    }

    /// What can be seen right now, as a picture of its own.
    private static func still(_ kit: Kit, _ values: [Float], _ old: MTLTexture, _ new: MTLTexture) -> MTLTexture? {
        let plan = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: .bgra8Unorm, width: new.width, height: new.height, mipmapped: false)
        plan.usage = [.renderTarget, .shaderRead]
        plan.storageMode = .private
        guard let target = kit.device.makeTexture(descriptor: plan), let work = kit.queue.makeCommandBuffer() else { return nil }
        paint(kit, work, target, values, old, new)
        work.commit()
        return target
    }

    // MARK: Getting ready

    private final class Kit: @unchecked Sendable {
        let device: MTLDevice, queue: MTLCommandQueue, pipeline: MTLRenderPipelineState

        /// Takes a moment. Nil where there's no graphics chip that can do it.
        init?() {
            guard let device = MTLCreateSystemDefaultDevice(), let queue = device.makeCommandQueue(), let pipeline = Self.build(device) else { return nil }
            (self.device, self.queue, self.pipeline) = (device, queue, pipeline)
        }

        private static func build(_ device: MTLDevice) -> MTLRenderPipelineState? {
            do {
                let library = try device.makeLibrary(source: Liquid.source, options: nil), plan = MTLRenderPipelineDescriptor()
                plan.vertexFunction = library.makeFunction(name: "liquid_corner")
                plan.fragmentFunction = library.makeFunction(name: "liquid_picture")
                plan.colorAttachments[0].pixelFormat = .bgra8Unorm
                return try device.makeRenderPipelineState(descriptor: plan)
            } catch {
                #if DEBUG
                print("LIQUID doesn't work: \(error)")
                #endif
                return nil
            }
        }
    }

    /// A cover where the graphics chip can reach it. Holds on to the image: as long as it's here, no other one can have its address.
    private final class Picture: @unchecked Sendable {
        let image: UIImage, texture: MTLTexture

        init?(_ image: UIImage, _ device: MTLDevice) {
            guard let picture = image.cgImage else { return nil }
            let wide = CGFloat(picture.width), high = CGFloat(picture.height), side = min(Liquid.largest, min(picture.width, picture.height))
            guard side > 0 else { return nil }
            let plan = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: .bgra8Unorm, width: side, height: side, mipmapped: true)
            plan.usage = .shaderRead
            guard let texture = device.makeTexture(descriptor: plan), let colours = CGColorSpace(name: CGColorSpace.sRGB) else { return nil }
            // The middle square, like the cover shows it, and smaller copies for when it's shown small.
            for level in 0..<texture.mipmapLevelCount {
                let length = max(1, side >> level), scale = CGFloat(length) / min(wide, high)
                let kind = CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue
                guard let context = CGContext(data: nil, width: length, height: length, bitsPerComponent: 8, bytesPerRow: length * 4, space: colours, bitmapInfo: kind) else { return nil }
                context.setFillColor(gray: 0.13, alpha: 1)
                context.fill(CGRect(x: 0, y: 0, width: length, height: length))
                context.interpolationQuality = .high
                let left = (CGFloat(length) - wide * scale) / 2, low = (CGFloat(length) - high * scale) / 2
                context.draw(picture, in: CGRect(x: left, y: low, width: wide * scale, height: high * scale))
                guard let bytes = context.data else { return nil }
                texture.replace(region: MTLRegionMake2D(0, 0, length, length), mipmapLevel: level, withBytes: bytes, bytesPerRow: context.bytesPerRow)
            }
            (self.image, self.texture) = (image, texture)
        }
    }

    private static var kit: Kit?
    private static var building: Task<Kit?, Never>?
    private static let pictures: NSCache<NSNumber, Picture> = { let c = NSCache<NSNumber, Picture>(); c.countLimit = 4; return c }()

    static var isReady: Bool { kit != nil }

    /// Builds the shader out of sight. It's enough to ask once, asking more often does no harm.
    static func start() {
        guard building == nil else { return }
        let work = Task.detached(priority: .utility) { Kit() }
        building = work
        Task { kit = await work.value }
    }

    /// Gets a cover ready, so that it can flow or ripple at once.
    static func prepare(_ image: UIImage) async {
        guard find(image) == nil else { return }
        start()
        guard let kit = await building?.value else { return }
        Self.kit = kit
        let picture = await Task.detached(priority: .userInitiated) { Picture(image, kit.device) }.value
        if let picture { pictures.setObject(picture, forKey: key(image)) }
    }

    private static func key(_ image: UIImage) -> NSNumber { NSNumber(value: ObjectIdentifier(image).hashValue) }
    private static func find(_ image: UIImage) -> Picture? { pictures.object(forKey: key(image)) }

    // MARK: The shader

    // Built on the phone, because not every Mac that builds this app can do it.
    // say: 0 where the front is, 1 which way it runs, 2 seconds, 3 how many drops, 4 chance, 5 how high the wave is (below 0: none),
    // 6 how far the old cover moved, 7 how far the new one still has to. From 8 on, four for each drop: x, y, age, strength.
    nonisolated static let source = """
    #include <metal_stdlib>
    using namespace metal;

    struct Corner { float4 at [[position]]; float2 uv; };

    vertex Corner liquid_corner(uint n [[vertex_id]]) {
        float2 p = float2(float((n << 1) & 2), float(n & 2));
        Corner c;
        c.at = float4(p.x * 2.0 - 1.0, 1.0 - p.y * 2.0, 0.0, 1.0);
        c.uv = p;
        return c;
    }

    static float chance(float2 p) {
        float2 q = fract(p * float2(0.1031, 0.1030) + 0.137);
        q += dot(q, q.yx + 33.33);
        return fract((q.x + q.y) * q.x);
    }

    static float noise(float2 p) {
        float2 i = floor(p), f = fract(p);
        float2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
        float low = mix(chance(i), chance(i + float2(1.0, 0.0)), u.x);
        float high = mix(chance(i + float2(0.0, 1.0)), chance(i + float2(1.0, 1.0)), u.x);
        return mix(low, high, u.y) * 2.0 - 1.0;
    }

    // How far a place is in front of the liquid. Negative: it's covered already.
    static float ahead(float2 uv, constant float *say) {
        float along = say[1] > 0.0 ? 1.0 - uv.x : uv.x;
        float time = say[2], seed = say[4];
        float lobes = sin(uv.y * 5.4 + seed + time * 2.4) * 0.060 + noise(float2(uv.y * 2.3 + seed, time * 0.9)) * 0.115;
        float folds = noise(float2(uv.y * 4.6 + seed + 7.0, along * 1.6 - time * 1.3)) * 0.045;
        return along - say[0] + lobes + folds + (uv.y - 0.5) * 0.10;
    }

    // How high the liquid stands: a steep lip in front, a long back, small waves behind.
    static float height(float d) {
        float lip = d / 0.060, back = d / 0.125;
        float body = d > 0.0 ? exp(-lip * lip) : exp(-back * back);
        float after = d < 0.0 ? (1.0 - cos(d * 30.0)) * exp(d * 5.5) * 0.13 : 0.0;
        return body + after;
    }

    fragment float4 liquid_picture(Corner c [[stage_in]], constant float *say [[buffer(0)]],
                                   texture2d<float> old [[texture(0)]], texture2d<float> fresh [[texture(1)]]) {
        constexpr sampler look(filter::linear, mip_filter::linear, address::mirrored_repeat);
        float2 uv = c.uv, slope = float2(0.0), tilt = float2(0.0);
        float covered = 0.0, shadow = 0.0, lipped = 0.0, line = 0.0, swell = say[5];
        float2 oldShift = float2(0.0), freshShift = float2(0.0);

        if (swell >= 0.0) {
            float d = ahead(uv, say), e = 0.003;
            float here = height(d);
            float right = height(ahead(uv + float2(e, 0.0), say)), below = height(ahead(uv + float2(0.0, e), say));
            slope = float2(right - here, below - here) / e * swell;
            covered = 1.0 - smoothstep(-0.0035, 0.0035, d);
            float behind = max(d, 0.0) / 0.10;
            shadow = exp(-behind * behind) * (1.0 - covered) * swell;
            lipped = here * shadow;
            float thin = (d + 0.004) / 0.0055;
            line = exp(-thin * thin) * swell;
            oldShift.x = say[1] * say[6];
            freshShift.x = -say[1] * say[7];
        }

        tilt = slope * 0.085;

        // Rings from where a finger was.
        int drops = int(say[3]);
        for (int n = 0; n < drops; n++) {
            constant float *drop = say + 8 + n * 4;
            float2 away = uv - float2(drop[0], drop[1]);
            float far = length(away) + 0.0001, age = drop[2];
            float x = far - age * 0.62;
            float width = 0.075 + age * 0.05;
            float behind = x < 0.0 ? width * 2.4 : width;
            float hull = exp(-(x * x) / (behind * behind));
            float wave = 58.0 - age * 14.0;
            float inside = smoothstep(0.0, 0.05, far);
            float rise = (-sin(x * wave) * wave - cos(x * wave) * 2.0 * x / (behind * behind)) * hull;
            float2 push = away / far * rise * drop[3] * inside;
            slope += push;
            tilt += push * (0.15 + age * 0.16);
        }

        // Glass: it bends what's behind it, and every colour a little differently.
        float2 bend = -slope * 0.0062;
        float reach = length(bend);
        bend *= 0.16 / (0.16 + reach);
        float2 oldAt = uv + oldShift + bend, freshAt = uv + freshShift + bend;
        float2 split = bend * 0.075;
        float3 before = float3(old.sample(look, oldAt - split, bias(-0.6)).r, old.sample(look, oldAt, bias(-0.6)).g, old.sample(look, oldAt + split, bias(-0.6)).b);
        float3 after = float3(fresh.sample(look, freshAt - split, bias(-0.6)).r, fresh.sample(look, freshAt, bias(-0.6)).g, fresh.sample(look, freshAt + split, bias(-0.6)).b);
        // The lip is clear: what's coming shines through it already.
        before = mix(before * (1.0 - 0.30 * shadow), after, lipped * 0.42);
        float3 colour = mix(before, after, covered);

        // Light on its surface: a lamp where it's going, and a weaker one behind.
        float3 up = normalize(float3(-tilt, 1.0));
        float2 lamp = float2(say[1] > 0.0 ? -0.82 : 0.82, -0.57);
        float facing = dot(up.xy, lamp), across = dot(up.xy, float2(-lamp.y, lamp.x)) / 0.55;
        float near = (facing - 0.50) / 0.075, soft = max(facing, 0.0), far_side = max(-facing - 0.18, 0.0);
        float spread = exp(-across * across);
        float glint = exp(-near * near) * spread * 0.82 + far_side * far_side * 0.55;
        float rim = 1.0 - up.z;
        colour *= 1.0 + facing * 0.18;
        colour += (float3(1.0) - colour) * min(glint + soft * soft * 0.20 + rim * rim * 0.10 + line * 0.30, 1.0);
        return float4(clamp(colour, 0.0, 1.0), 1.0);
    }
    """
}

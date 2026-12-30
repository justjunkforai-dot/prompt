import Combine
import CoreMotion
import SwiftUI

/// The cover in the big player, as if it was a real thing: it tilts with the phone and under the finger, throws its light on what's behind it, melts into the next one, and turns into a record.
/// Only a few pictures that the system moves around: SwiftUI has nothing to do with it, so it stays smooth whatever else happens.
struct CoverStage: UIViewRepresentable {
    let tune: Tune
    /// Its number in the queue. Tells which way the next one comes from.
    var place: Int
    /// In the middle of the open player.
    var isBig: Bool
    var isPlaying: Bool
    var isRecord: Bool
    /// Thrown out by hand: then the next one is just there.
    var cuts: Bool
    /// Tapped twice, at this place in the window. With the colours of the cover.
    var twice: (CGPoint, [UIColor]) -> Void
    /// Held for a moment.
    var held: () -> Void

    func makeUIView(context: Context) -> CoverStageView { CoverStageView() }
    func updateUIView(_ view: CoverStageView, context: Context) {
        (view.twice, view.held) = (twice, held)
        view.show(tune, place, cuts: cuts)
        view.look = .init(isBig: isBig, isPlaying: isPlaying, isRecord: isRecord)
    }
}

/// A layer that does what it's told at once.
private final class Still: CALayer { override func action(forKey event: String) -> CAAction? { nil } }
private final class StillGradient: CAGradientLayer { override func action(forKey event: String) -> CAAction? { nil } }

/// Something on a spring, moved on by hand from picture to picture.
private struct Spring {
    var value = 0.0, speed = 0.0, aim = 0.0
    var stiff: Double, damp: Double

    /// False when it has come to rest.
    mutating func step(_ time: Double) -> Bool {
        var left = time
        while left > 0 {
            let part = min(left, 1 / 240)
            speed += ((aim - value) * stiff - speed * damp) * part
            value += speed * part
            left -= part
        }
        guard abs(aim - value) < 0.0006, abs(speed) < 0.006 else { return true }
        value = aim
        speed = 0
        return false
    }
}

final class CoverStageView: UIView, TouchListener {
    struct Look: Equatable { var isBig = false, isPlaying = false, isRecord = false }
    var look = Look() { didSet { if look != oldValue { looksDifferent(oldValue) } } }
    var twice: (CGPoint, [UIColor]) -> Void = { _, _ in }
    var held: () -> Void = {}

    // From back to front.
    private let aura = Still(), glow = Still(), room = Still(), card = Still(), shade = Still(), face = Still(), symbol = Still(), shine = StillGradient()
    private let liquid = Liquid()
    private let record = Record()
    private var image: UIImage?
    private var tints: [UIColor] = []
    private var shownKey: String?, shownPlace = 0
    private var changing: Task<Void, Never>?
    private var watching: Set<AnyCancellable> = []
    private var laid = CGSize.zero, shaded = CGPoint.zero

    // What moves
    private var leanX = Spring(stiff: 130, damp: 15), leanY = Spring(stiff: 130, damp: 15), flip = Spring(stiff: 78, damp: 12.4)
    private var press = CGPoint.zero
    private var isAwake = false, last: CFTimeInterval = 0
    private let motion = CMMotionManager()
    private var level: CGPoint?
    private var side: CGFloat { max(bounds.width, 1) }
    private var isStill: Bool { UIAccessibility.isReduceMotionEnabled }

    override init(frame: CGRect) {
        super.init(frame: frame)
        isUserInteractionEnabled = false
        var deep = CATransform3DIdentity
        deep.m34 = -1 / 850
        room.sublayerTransform = deep
        layer.addSublayer(aura)
        aura.addSublayer(glow)
        aura.opacity = 0
        layer.addSublayer(room)
        room.addSublayer(card)
        for part in [shade, face, record.layer] as [CALayer] { card.addSublayer(part) }
        shade.shadowColor = UIColor.black.cgColor
        face.backgroundColor = UIColor(white: 0.13, alpha: 1).cgColor
        face.masksToBounds = true
        face.contentsGravity = .resizeAspectFill
        face.borderColor = UIColor(white: 1, alpha: 0.12).cgColor
        face.borderWidth = 0.5
        face.addSublayer(symbol)
        face.addSublayer(liquid.layer)
        face.addSublayer(shine)
        symbol.contentsGravity = .center
        shine.startPoint = CGPoint(x: 0.1, y: 0)
        shine.endPoint = CGPoint(x: 0.9, y: 1)
        shine.colors = [0, 0, 0.20, 0.30, 0.10, 0, 0].map { UIColor(white: 1, alpha: $0).cgColor }
        shine.locations = [0, 0.38, 0.47, 0.5, 0.56, 0.64, 1]
        shine.opacity = 0
        record.layer.isHidden = true
        Frames.shared.listen(self)
        Beat.shared.$turn.receive(on: DispatchQueue.main).sink { [weak self] _ in self?.dance() }.store(in: &watching)
        // The arm wanders on.
        Player.shared.clock.$time.throttle(for: 2, scheduler: DispatchQueue.main, latest: true).sink { [weak self] _ in if self?.look.isRecord == true { self?.wake() } }.store(in: &watching)
        NotificationCenter.default.addObserver(self, selector: #selector(back), name: UIApplication.didBecomeActiveNotification, object: nil)
        NotificationCenter.default.addObserver(self, selector: #selector(away), name: UIApplication.didEnterBackgroundNotification, object: nil)
    }
    required init?(coder: NSCoder) { fatalError("not used") }

    // MARK: Where things are

    override func layoutSubviews() {
        super.layoutSubviews()
        guard bounds.size != laid, bounds.width > 0 else { return }
        laid = bounds.size
        let whole = CGRect(origin: .zero, size: bounds.size), middle = CGPoint(x: whole.midX, y: whole.midY)
        for part in [room, card, shade, face] as [CALayer] { part.bounds = whole; part.position = middle }
        aura.bounds = whole
        aura.position = middle
        glow.bounds = CGRect(x: 0, y: 0, width: side * 1.5, height: side * 1.5)
        glow.position = middle
        symbol.frame = whole
        liquid.layer.frame = whole
        shine.bounds = CGRect(x: 0, y: 0, width: side * 2.2, height: side * 2.2)
        record.resize(side)
        // How far it is on its way from the small player to the middle of the screen.
        let size = Float(min(1, max(0, (side - 66) / 220)))
        shade.shadowOpacity = 0.5 * size
        shade.shadowRadius = 4 + 24 * CGFloat(size)
        if window != nil { liquid.resize(bounds.size, window?.screen.scale ?? 3) }
        pose()
    }

    /// Turned and tilted the way it is right now.
    private func pose() {
        let part = min(1.2, max(-0.2, flip.value)), isBack = part > 0.5
        let turn = part * .pi - (isBack ? .pi : 0), lift = 1 - 0.1 * sin(min(1, max(0, part)) * .pi)
        var place = CATransform3DMakeScale(lift, lift, 1)
        place = CATransform3DRotate(place, turn + leanX.value * 0.15, 0, 1, 0)
        place = CATransform3DRotate(place, -leanY.value * 0.15, 1, 0, 0)
        card.transform = place
        face.isHidden = isBack
        record.layer.isHidden = !isBack
        // On its way to being a record, the cover gets round.
        let plain: CGFloat = 8 + 6 * min(1, max(0, (side - 40) / 200)), round = min(1, max(0, CGFloat(part) * 2.2)), corner = plain + (side / 2 - plain) * round * round * (3 - 2 * round)
        face.cornerRadius = corner
        // Only when it changes: working out a shadow is the most expensive thing here.
        if shaded != CGPoint(x: side, y: corner) {
            shaded = CGPoint(x: side, y: corner)
            shade.shadowPath = UIBezierPath(roundedRect: shade.bounds, cornerRadius: corner).cgPath
        }
        let drop = 2 + 15 * min(1, max(0, (side - 66) / 220))
        shade.shadowOffset = CGSize(width: CGFloat(-leanX.value) * 12, height: drop - CGFloat(leanY.value) * 8)
        // Light runs over it when it's tilted.
        let far = min(1, hypot(leanX.value, leanY.value))
        shine.opacity = Float(far * 0.75)
        shine.position = CGPoint(x: side * (0.5 + CGFloat(leanX.value) * 0.75), y: side * (0.5 + CGFloat(leanY.value) * 0.75))
        record.shine(CGFloat(leanX.value - leanY.value) * 0.5)
    }

    // MARK: What it shows

    func show(_ tune: Tune, _ place: Int, cuts: Bool) {
        let key = tune.art ?? tune.id
        guard key != shownKey else { shownPlace = place; return }
        let isFirst = shownKey == nil, way: CGFloat = place >= shownPlace ? 1 : -1
        (shownKey, shownPlace) = (key, place)
        changing?.cancel()
        if isFirst || cuts, let ready = Covers.ready(tune, 360) ?? Covers.rough(tune) { put(ready) }
        changing = Task { [weak self] in
            if !isFirst, !cuts {
                // The old one waits a moment for the new one, so that they can flow into each other.
                Task { _ = await Covers.load(tune, 360) }
                for _ in 0..<8 where Covers.ready(tune, 360) == nil { try? await Task.sleep(nanoseconds: 45_000_000) }
                guard !Task.isCancelled else { return }
                await self?.become(Covers.ready(tune, 360) ?? Covers.rough(tune), way)
            }
            guard !Task.isCancelled else { return }
            let found = await Covers.load(tune, 360)
            guard !Task.isCancelled, let self else { return }
            if found == nil || found !== self.image { self.fade(to: found) }
            let light = await LivingCoverView.glow(await Covers.load(tune, 48))
            guard !Task.isCancelled else { return }
            self.tints = light.tints
            self.change(self.glow, "contents", to: light.light, 0.6)
            if let found { await Liquid.prepare(found) }
        }
    }

    /// The old cover melts, and the new one flows in.
    private func become(_ new: UIImage?, _ way: CGFloat) async {
        guard let new, let old = image, look.isBig, !look.isRecord, !isStill, window != nil else { return fade(to: new) }
        await Liquid.prepare(old)
        await Liquid.prepare(new)
        guard !Task.isCancelled else { return }
        Frames.shared.move(1.4)
        if liquid.melt(from: old, to: new, way: way, done: { [weak self] in if self?.image === new { self?.put(new) } }) { image = new } else { fade(to: new) }
    }

    /// At once.
    private func put(_ new: UIImage?) {
        image = new
        face.contents = new?.cgImage
        symbol.contents = new == nil ? Self.note : nil
        symbol.contentsScale = 3
        if look.isRecord { record.show(new, animated: true) }
    }

    private func fade(to new: UIImage?) {
        let old = face.contents
        put(new)
        guard old != nil, let picture = new?.cgImage else { return }
        let fade = CABasicAnimation(keyPath: "contents")
        fade.fromValue = old
        fade.toValue = picture
        fade.duration = 0.4
        face.add(fade.smooth(), forKey: "fade")
        Frames.shared.move(0.6)
    }

    private static let note = UIImage(systemName: "music.note", withConfiguration: UIImage.SymbolConfiguration(pointSize: 110, weight: .light))?.withTintColor(UIColor(white: 0.8, alpha: 1), renderingMode: .alwaysOriginal).cgImage

    private func change(_ layer: CALayer, _ key: String, to value: Any?, _ seconds: Double) {
        let move = CABasicAnimation(keyPath: key)
        move.fromValue = layer.presentation()?.value(forKeyPath: key) ?? layer.value(forKeyPath: key)
        layer.setValue(value, forKeyPath: key)
        guard let value, move.fromValue != nil, window != nil else { return }
        move.toValue = value
        move.duration = seconds
        move.timingFunction = CAMediaTimingFunction(name: .easeInEaseOut)
        layer.add(move.smooth(), forKey: "change " + key)
        Frames.shared.move(seconds + 0.1)
    }

    private func looksDifferent(_ old: Look) {
        if look.isBig != old.isBig || look.isPlaying != old.isPlaying {
            change(aura, "opacity", to: Float(look.isBig ? look.isPlaying ? 1 : 0.22 : 0), look.isBig ? 0.7 : 0.25)
            dance()
        }
        if look.isBig != old.isBig { sense() }
        if look.isRecord != old.isRecord {
            flip.aim = look.isRecord ? 1 : 0
            // On its way back into the small player there's less time.
            (flip.stiff, flip.damp) = look.isBig ? (78, 12.4) : (240, 28)
            if isStill || window == nil { flip.value = flip.aim; pose() }
            if look.isRecord { record.show(image, animated: false) }
        }
        // Pressing play sends a wave through it.
        if look.isPlaying, !old.isPlaying, old.isBig, look.isBig, !look.isRecord, !isStill, let image { liquid.ripple(on: image, at: CGPoint(x: 0.5, y: 0.5), strength: 0.55) }
        wake()
    }

    /// The light around the cover, and the cover itself a little, follow the bass.
    private func dance() {
        for (part, key) in [(glow, "opacity"), (glow, "transform.scale"), (room, "transform.scale")] as [(CALayer, String)] { part.removeAnimation(forKey: "beat " + key) }
        glow.opacity = 0.62
        guard look.isBig, !isStill else { return }
        if let light = Beat.shared.dance("opacity", band: 0, from: 0.5, to: 1) { glow.add(light, forKey: "beat opacity") }
        if let size = Beat.shared.dance("transform.scale", band: 0, from: 0.95, to: 1.09) { glow.add(size, forKey: "beat transform.scale") }
        if let size = Beat.shared.dance("transform.scale", band: 0, from: 1, to: 1.014) { room.add(size, forKey: "beat transform.scale") }
    }

    // MARK: From picture to picture

    private func wake() {
        guard !isAwake, window != nil else { return }
        isAwake = true
        last = 0
        Frames.shared.run(self) { [weak self] now in self?.step(now) ?? false }
    }

    private func step(_ now: CFTimeInterval) -> Bool {
        let time = last == 0 ? 1 / 120 : min(0.05, max(0, now - last))
        last = now
        let tilt = tilted(time)
        leanX.aim = min(1, max(-1, Double(tilt.x + press.x)))
        leanY.aim = min(1, max(-1, Double(tilt.y + press.y)))
        let x = leanX.step(time), y = leanY.step(time), turns = flip.step(time)
        if x || y || turns { pose() }
        var spins = false
        if look.isRecord || flip.value > 0.4 { spins = record.step(time, now, plays: look.isPlaying && look.isRecord) }
        isAwake = x || y || turns || spins || motion.isDeviceMotionActive
        return isAwake
    }

    /// How the phone is held, compared with how it was held a few seconds ago.
    private func tilted(_ time: Double) -> CGPoint {
        guard motion.isDeviceMotionActive, let pull = motion.deviceMotion?.gravity else { return .zero }
        var now = CGPoint(x: pull.x, y: -pull.y)
        switch window?.windowScene?.interfaceOrientation {
        case .landscapeRight?: now = CGPoint(x: -pull.y, y: -pull.x)
        case .landscapeLeft?: now = CGPoint(x: pull.y, y: pull.x)
        case .portraitUpsideDown?: now = CGPoint(x: -pull.x, y: pull.y)
        default: break
        }
        guard let rest = level else { level = now; return .zero }
        let follow = CGFloat(min(1, time / 2.5))
        level = CGPoint(x: rest.x + (now.x - rest.x) * follow, y: rest.y + (now.y - rest.y) * follow)
        return CGPoint(x: (now.x - rest.x) * 2.3, y: (now.y - rest.y) * 2.3)
    }

    private func sense() {
        guard look.isBig, !isStill, window != nil, motion.isDeviceMotionAvailable else { motion.stopDeviceMotionUpdates(); level = nil; return }
        // First it opens, then it starts to feel.
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { [weak self] in
            guard let self, self.look.isBig, self.window != nil, !self.motion.isDeviceMotionActive, UIApplication.shared.applicationState != .background else { return }
            self.level = nil
            self.motion.deviceMotionUpdateInterval = 1 / 100
            self.motion.startDeviceMotionUpdates()
            self.wake()
        }
    }

    /// The music keeps the app awake while the phone is locked. The sensors don't have to be.
    @objc private func away() { motion.stopDeviceMotionUpdates(); level = nil }
    @objc private func back() { sense(); dance(); record.rest(); isAwake = false; wake() }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        if window == nil {
            motion.stopDeviceMotionUpdates()
            Frames.shared.stop(self)
            isAwake = false
            letGo()
        } else {
            laid = .zero
            setNeedsLayout()
            wake()
            sense()
            dance()
        }
    }

    // MARK: Fingers

    private var began: (place: CGPoint, time: Date)?
    private var before: (place: CGPoint, time: Date)?
    private var holding: DispatchWorkItem?
    private var isScratching = false

    func touched(_ phase: UITouch.Phase, _ place: CGPoint) {
        switch phase {
        case .began:
            guard look.isBig, alpha > 0, reaches(place) else { began = nil; return }
            let here = convert(place, from: nil), away = hypot(here.x - side / 2, here.y - side / 2) / side
            guard look.isRecord ? away < 0.5 : bounds.contains(here) else { began = nil; return }
            began = (place, Date())
            let onLabel = away < Record.label
            if look.isRecord, !onLabel { grab(here) } else {
                if !isStill { press = CGPoint(x: (here.x / side - 0.5) * 1.7, y: (here.y / side - 0.5) * 1.7) }
                let hold = DispatchWorkItem { [weak self] in
                    guard let self, self.began != nil else { return }
                    self.began = nil
                    self.letGo()
                    Feel.land()
                    self.held()
                }
                holding = hold
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.48, execute: hold)
            }
            wake()
        case .moved, .stationary:
            if isScratching { return turn(convert(place, from: nil)) }
            guard let start = began, hypot(place.x - start.place.x, place.y - start.place.y) > 11 else { return }
            // It's going somewhere: not a tap.
            began = nil
            letGo()
        default:
            let start = began
            began = nil
            let scratched = isScratching && abs(record.turned) > 0.06
            letGo()
            guard phase == .ended, let start, -start.time.timeIntervalSinceNow < 0.4, !scratched else { return }
            tapped(place)
        }
    }

    private func tapped(_ place: CGPoint) {
        let here = convert(place, from: nil), isSecond = before.map { -$0.time.timeIntervalSinceNow < 0.38 && hypot($0.place.x - place.x, $0.place.y - place.y) < 60 } ?? false
        if let image, !look.isRecord, !isStill { liquid.ripple(on: image, at: CGPoint(x: here.x / side, y: here.y / side), strength: isSecond ? 1 : 0.75) }
        if isSecond { before = nil; twice(place, tints) } else { before = (place, Date()); Feel.tap() }
    }

    /// Nothing lies on top of it, like a menu or a sheet.
    private func reaches(_ place: CGPoint) -> Bool {
        guard let window, let root = window.rootViewController, root.presentedViewController == nil, let hit = window.hitTest(place, with: nil) else { return false }
        return hit.isDescendant(of: root.view)
    }

    private func letGo() {
        holding?.cancel()
        holding = nil
        press = .zero
        if isScratching {
            isScratching = false
            let time = songTime()
            record.release()
            if abs(record.turned) > 0.06 { Player.shared.seek(to: time) }
            Player.shared.hold(false)
        }
        wake()
    }

    // MARK: Scratching

    /// A real record would need half a minute of turning to get to the chorus.
    private static let secondsPerTurn = 12.0
    private var startedAt = 0.0
    private var ticked = 0

    private func grab(_ place: CGPoint) {
        guard !Player.shared.isLive, !Player.shared.isLoading else { return }
        isScratching = true
        startedAt = Player.shared.now
        ticked = 0
        Player.shared.hold(true)
        Feel.tap()
        record.grab(at: atan2(place.y - side / 2, place.x - side / 2))
    }

    private func turn(_ place: CGPoint) {
        record.turn(to: atan2(place.y - side / 2, place.x - side / 2))
        let notch = Int((record.turned / (.pi / 10)).rounded())
        if notch != ticked { ticked = notch; Feel.tick() }
        Player.shared.preview(songTime())
    }

    private func songTime() -> Double {
        let length = Player.shared.clock.length
        return min(length > 0 ? length : .infinity, max(0, startedAt + record.turned / (2 * .pi) * Self.secondsPerTurn))
    }
}

// MARK: The record

/// Vinyl with the cover on its label, and an arm that wanders inwards as the song goes on.
@MainActor
private final class Record {
    static let label = Pressing.label
    let layer: CALayer = Still()
    private let disc = Still(), light = Still(), arm = Still()
    private var shown: ObjectIdentifier?
    private var making: Task<Void, Never>?
    private var side: CGFloat = 0
    // The disc
    private var angle = 0.0, speed = 0.0
    /// Since then it turns by itself, from that angle.
    private var alone: (since: CFTimeInterval, from: Double, speed: Double)?
    private var hand: (angle: Double, time: CFTimeInterval)?
    private(set) var turned = 0.0
    private var throwSpeed = 0.0
    // The arm
    private var reach = Spring(value: -11, aim: -11, stiff: 60, damp: 13)
    private static let pivot = CGPoint(x: 0.94, y: 0.08)

    init() {
        for part in [disc, light, arm] as [CALayer] { layer.addSublayer(part) }
        light.contents = Pressing.gloss
        arm.contents = Pressing.arm
        arm.anchorPoint = Pressing.armPivot
        arm.shadowColor = UIColor.black.cgColor
        arm.shadowOpacity = 0
    }

    func resize(_ side: CGFloat) {
        self.side = side
        let whole = CGRect(x: 0, y: 0, width: side, height: side), middle = CGPoint(x: side / 2, y: side / 2)
        for part in [layer, disc, light] as [CALayer] { part.bounds = whole; part.position = middle }
        arm.bounds = CGRect(x: 0, y: 0, width: side * Pressing.armSize.width, height: side * Pressing.armSize.height)
        arm.position = CGPoint(x: side * Self.pivot.x, y: side * Self.pivot.y)
        // In the corner there's no room for it.
        arm.opacity = Float(min(1, max(0, (side - 150) / 90)))
    }

    func show(_ image: UIImage?, animated: Bool) {
        let id = image.map { ObjectIdentifier($0) }
        guard shown == nil || id != shown else { return }
        shown = id
        making?.cancel()
        making = Task { [weak self] in
            let new = await Task.detached(priority: .userInitiated) { Pressing.disc(image?.cgImage) }.value
            guard !Task.isCancelled, let self else { return }
            let old = self.disc.contents
            self.disc.contents = new
            guard animated, let old, let new else { return }
            // The arm steps aside for the new record.
            self.reach.value = -11
            let fade = CABasicAnimation(keyPath: "contents")
            fade.fromValue = old
            fade.toValue = new
            fade.duration = 0.45
            self.disc.add(fade.smooth(), forKey: "fade")
        }
    }

    func shine(_ turn: CGFloat) { light.transform = CATransform3DMakeRotation(turn, 0, 0, 1) }

    /// False when it goes on alone, or lies still.
    func step(_ time: Double, _ now: CFTimeInterval, plays: Bool) -> Bool {
        let clock = Player.shared.clock, part = clock.length > 0 ? min(1, max(0, clock.time / clock.length)) : 0
        reach.aim = plays || hand != nil ? 1 + 23 * part : -11
        let swings = reach.step(time)
        if swings { arm.transform = CATransform3DMakeRotation(CGFloat(reach.value * .pi / 180), 0, 0, 1) }
        if hand != nil {
            throwSpeed *= exp(-time * 9)
            place()
            return true
        }
        // 33 and a third turns a minute.
        let wanted = plays ? 2 * Double.pi / 1.8 * Double(Player.shared.speed) : 0
        if let alone, alone.speed == wanted { return swings }
        stop(now)
        speed += (wanted - speed) * (1 - exp(-time / (plays ? 0.3 : 0.42)))
        angle += speed * time
        if abs(wanted - speed) < 0.04 {
            speed = wanted
            if wanted > 0 { goAlone(now) } else { place(); return swings }
        }
        place()
        return true
    }

    private func place() { disc.transform = CATransform3DMakeRotation(CGFloat(angle), 0, 0, 1) }

    /// At its speed, the system turns it without any help.
    private func goAlone(_ now: CFTimeInterval) {
        alone = (now, angle, speed)
        let turn = CABasicAnimation(keyPath: "transform.rotation.z")
        turn.fromValue = angle
        turn.toValue = angle + 2 * .pi
        turn.duration = 2 * .pi / speed
        turn.repeatCount = .infinity
        turn.beginTime = now
        turn.fillMode = .backwards
        turn.isRemovedOnCompletion = false
        disc.add(turn.smooth(), forKey: "turn")
    }

    private func stop(_ now: CFTimeInterval) {
        guard let was = alone else { return }
        angle = (was.from + (now - was.since) * was.speed).truncatingRemainder(dividingBy: 2 * .pi)
        speed = was.speed
        alone = nil
        disc.removeAnimation(forKey: "turn")
        place()
    }
    /// After the app was away, it starts over.
    func rest() { stop(CACurrentMediaTime()) }

    func grab(at finger: Double) {
        stop(CACurrentMediaTime())
        (turned, throwSpeed, speed) = (0, 0, 0)
        hand = (finger, CACurrentMediaTime())
    }
    func turn(to finger: Double) {
        guard let was = hand else { return }
        var way = finger - was.angle
        if way > .pi { way -= 2 * .pi } else if way < -.pi { way += 2 * .pi }
        let now = CACurrentMediaTime(), time = max(0.004, now - was.time)
        angle += way
        turned += way
        throwSpeed = throwSpeed * 0.6 + way / time * 0.4
        hand = (finger, now)
    }
    /// It keeps the speed of the hand, and finds back to its own.
    func release() {
        hand = nil
        speed = min(30, max(-30, throwSpeed))
    }

}

/// What records are made of. Drawn once, away from the main thread.
private enum Pressing {
    /// How big the label is, in parts of the width.
    static let label = 0.2
    /// The arm's picture, in parts of the cover, and what it turns around in there.
    static let armSize = CGSize(width: 0.22, height: 0.74), armPivot = CGPoint(x: 0.5, y: 0.17)

    /// Vinyl with this label, seen from above.
    static func disc(_ cover: CGImage?) -> CGImage? {
        let n = 1020, whole = CGRect(x: 0, y: 0, width: n, height: n), middle = CGPoint(x: n / 2, y: n / 2)
        guard let c = CGContext(data: nil, width: n, height: n, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return nil }
        if let vinyl { c.draw(vinyl, in: whole) }
        let radius = CGFloat(n) * CGFloat(label), circle = CGRect(x: middle.x - radius, y: middle.y - radius, width: radius * 2, height: radius * 2)
        c.saveGState()
        c.addEllipse(in: circle)
        c.clip()
        c.setFillColor(gray: 0.2, alpha: 1)
        c.fill(circle)
        if let cover {
            let w = CGFloat(cover.width), h = CGFloat(cover.height), scale = radius * 2 / max(1, min(w, h))
            c.interpolationQuality = .high
            c.draw(cover, in: CGRect(x: middle.x - w * scale / 2, y: middle.y - h * scale / 2, width: w * scale, height: h * scale))
        }
        c.restoreGState()
        // A pressed edge around the label, and the hole.
        c.setStrokeColor(gray: 0, alpha: 0.55)
        c.setLineWidth(5)
        c.strokeEllipse(in: circle)
        c.setStrokeColor(gray: 1, alpha: 0.16)
        c.setLineWidth(1.5)
        c.strokeEllipse(in: circle.insetBy(dx: 5, dy: 5))
        for (size, gray) in [(17.0, 0.75), (13.5, 0.03)] as [(CGFloat, CGFloat)] {
            c.setFillColor(gray: gray, alpha: 1)
            c.fillEllipse(in: CGRect(x: middle.x - size, y: middle.y - size, width: size * 2, height: size * 2))
        }
        return c.makeImage()
    }

    /// The grooves, with the gaps between the songs.
    private static let vinyl: CGImage? = {
        let n = 1020, middle = CGFloat(n) / 2, edge = middle - 3
        guard let c = CGContext(data: nil, width: n, height: n, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return nil }
        func ring(_ r: CGFloat, _ gray: CGFloat, _ alpha: CGFloat, _ width: CGFloat) {
            c.setStrokeColor(gray: gray, alpha: alpha)
            c.setLineWidth(width)
            c.strokeEllipse(in: CGRect(x: middle - r, y: middle - r, width: r * 2, height: r * 2))
        }
        c.setFillColor(gray: 0.045, alpha: 1)
        c.fillEllipse(in: CGRect(x: middle - edge, y: middle - edge, width: edge * 2, height: edge * 2))
        var luck: UInt32 = 7
        var r = CGFloat(n) * 0.232
        while r < edge - 16 {
            luck = luck &* 1_103_515_245 &+ 12345
            let loud = CGFloat((luck >> 16) & 255) / 255
            ring(r, 1, 0.022 + 0.06 * loud, 1)
            r += 2.6
        }
        for gap in [0.292, 0.351, 0.402, 0.449] as [CGFloat] { ring(CGFloat(n) * gap, 0.02, 1, 5); ring(CGFloat(n) * gap + 3, 1, 0.09, 1) }
        ring(edge - 7, 0.09, 1, 9)
        ring(edge - 1.5, 1, 0.20, 2)
        return c.makeImage()
    }()

    /// Two fans of light that stay where the lamp is while the record turns under them.
    static let gloss: CGImage? = {
        let n = 512, half = Double(n) / 2
        var bytes = [UInt8](repeating: 0, count: n * n * 4)
        for y in 0..<n { for x in 0..<n {
            let dx = Double(x) + 0.5 - half, dy = Double(y) + 0.5 - half, r = (dx * dx + dy * dy).squareRoot() / Double(n)
            guard r > label + 0.004, r < 0.493 else { continue }
            let turn = atan2(dy, dx) + 0.72
            let narrow = pow(abs(cos(turn)), 26.0), wide = pow(abs(cos(turn + 0.12)), 6.0), cross = pow(abs(sin(turn)), 40.0)
            let edge = min(1, (0.493 - r) / 0.012, (r - label - 0.004) / 0.012)
            let light = (narrow * 0.27 + wide * 0.085 + cross * 0.05) * edge * (0.75 + r * 0.6)
            let value = UInt8(max(0, min(255, light * 255)))
            for c in 0..<4 { bytes[(y * n + x) * 4 + c] = value }
        } }
        return bytes.withUnsafeMutableBytes { CGContext(data: $0.baseAddress, width: n, height: n, bitsPerComponent: 8, bytesPerRow: n * 4, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)?.makeImage() }
    }()

    /// The arm, pointing straight down.
    static let arm: CGImage? = {
        let size = CGSize(width: armSize.width * 1020, height: armSize.height * 1020), look = UIGraphicsImageRendererFormat()
        look.scale = 1
        return UIGraphicsImageRenderer(size: size, format: look).image { drawing in
            let c = drawing.cgContext, x = size.width * armPivot.x, y = size.height * armPivot.y, needle = y + 0.56 * 1020
            func metal(_ path: CGPath, _ width: CGFloat) {
                // Dark edges and a bright line along the middle make it round.
                for (part, gray) in [(1.0, 0.24), (0.78, 0.52), (0.5, 0.80), (0.2, 0.97)] as [(CGFloat, CGFloat)] {
                    c.setStrokeColor(gray: gray, alpha: 1)
                    c.setLineWidth(width * part)
                    c.addPath(path)
                    c.strokePath()
                }
            }
            c.setLineCap(.round)
            c.setLineJoin(.round)
            c.setShadow(offset: CGSize(width: -9, height: 14), blur: 16, color: UIColor.black.withAlphaComponent(0.6).cgColor)
            c.beginTransparencyLayer(auxiliaryInfo: nil)
            let tube = CGMutablePath()
            tube.move(to: CGPoint(x: x, y: y - 62))
            tube.addLine(to: CGPoint(x: x, y: y + 330))
            tube.addQuadCurve(to: CGPoint(x: x - 7, y: needle - 74), control: CGPoint(x: x + 6, y: y + 440))
            metal(tube, 13)
            // The weight at its end
            let weight = CGRect(x: x - 23, y: y - 112, width: 46, height: 62)
            for (inset, gray) in [(0.0, 0.16), (4, 0.30), (12, 0.44), (19, 0.58)] as [(CGFloat, CGFloat)] {
                c.setFillColor(gray: gray, alpha: 1)
                c.addPath(CGPath(roundedRect: weight.insetBy(dx: inset, dy: min(3, inset)), cornerWidth: 5, cornerHeight: 5, transform: nil))
                c.fillPath()
            }
            // The head with the needle
            c.saveGState()
            c.translateBy(x: x - 8, y: needle - 40)
            c.rotate(by: 0.16)
            c.setFillColor(gray: 0.10, alpha: 1)
            c.addPath(CGPath(roundedRect: CGRect(x: -17, y: -38, width: 34, height: 78), cornerWidth: 7, cornerHeight: 7, transform: nil))
            c.fillPath()
            c.setFillColor(gray: 0.86, alpha: 1)
            c.addPath(CGPath(roundedRect: CGRect(x: -17, y: -38, width: 34, height: 9), cornerWidth: 3, cornerHeight: 3, transform: nil))
            c.fillPath()
            c.setFillColor(gray: 0.32, alpha: 1)
            c.fill(CGRect(x: -10, y: -20, width: 20, height: 2.5))
            c.fill(CGRect(x: -10, y: -12, width: 20, height: 2.5))
            c.restoreGState()
            // What it turns on
            for (r, gray) in [(40.0, 0.20), (36, 0.34), (24, 0.13), (17, 0.72), (12, 0.90)] as [(CGFloat, CGFloat)] {
                c.setFillColor(gray: gray, alpha: 1)
                c.fillEllipse(in: CGRect(x: x - r, y: y - r, width: r * 2, height: r * 2))
            }
            c.endTransparencyLayer()
        }.cgImage
    }()
}

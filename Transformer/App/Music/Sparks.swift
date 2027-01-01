import SwiftUI
import UIKit

/// A pane above everything else that only shows things. It never gets in the way of a finger.
final class AirView: UIView {
    override init(frame: CGRect) {
        super.init(frame: frame)
        isUserInteractionEnabled = false
        accessibilityElementsHidden = true
    }
    required init?(coder: NSCoder) { fatalError("not used") }

    /// Shows a layer for a while, then takes it away again.
    fileprivate func put(_ part: CALayer, for seconds: Double) {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        layer.addSublayer(part)
        CATransaction.commit()
        DispatchQueue.main.asyncAfter(deadline: .now() + seconds) { part.removeFromSuperlayer() }
    }

    /// Light that leaves a place in the shape of what's there.
    fileprivate func ring(_ shape: CGPath, at place: CGPoint, _ color: UIColor, width: CGFloat, from: CGFloat, to: CGFloat, seconds: Double) {
        let ring = CAShapeLayer()
        ring.path = shape
        ring.position = place
        ring.fillColor = nil
        ring.strokeColor = color.cgColor
        ring.opacity = 0
        put(ring, for: seconds + 0.1)
        func change(_ path: String, _ start: CGFloat, _ end: CGFloat) -> CABasicAnimation {
            let part = CABasicAnimation(keyPath: path)
            part.fromValue = start
            part.toValue = end
            return part
        }
        let all = CAAnimationGroup()
        all.animations = [change("transform.scale", from, to), change("opacity", 0.9, 0), change("lineWidth", width, 0.4)]
        all.duration = seconds
        all.timingFunction = CAMediaTimingFunction(controlPoints: 0.12, 0.7, 0.3, 1)
        all.preferredFrameRateRange = Frames.full
        ring.add(all, forKey: "ring")
    }
}

/// Where something is at one moment of its flight.
private struct Pose {
    var place: CGPoint
    var size: CGFloat = 1
    /// Turned in the plane of the screen.
    var turn: CGFloat = 0
    /// Turned around its own upright axis, like a thrown card.
    var spin: CGFloat = 0
    var light: CGFloat = 1

    var transform: CATransform3D {
        var whole = CATransform3DIdentity
        whole.m34 = spin == 0 ? 0 : -1 / 520
        whole = CATransform3DRotate(whole, turn, 0, 0, 1)
        whole = CATransform3DRotate(whole, spin, 0, 1, 0)
        return CATransform3DScale(whole, size, size, 1)
    }
}

private extension CALayer {
    /// Plays a whole movement. Every step is worked out now and belongs to the system from then on, so nothing on the way can make it stumble.
    func act(for seconds: Double, after wait: Double = 0, _ pose: (Double) -> Pose) {
        let steps = max(2, Int(seconds * 120))
        let poses: [Pose] = (0...steps).map { pose(Double($0) / Double(steps)) }
        var parts: [CAAnimation] = []
        func track(_ path: String, _ values: [Any]) {
            let part = CAKeyframeAnimation(keyPath: path)
            part.values = values
            part.calculationMode = .linear
            part.duration = seconds
            part.preferredFrameRateRange = Frames.full
            parts.append(part)
        }
        track("position", poses.map { NSValue(cgPoint: $0.place) })
        track("transform", poses.map { NSValue(caTransform3D: $0.transform) })
        track("opacity", poses.map { NSNumber(value: Double($0.light)) })
        let all = CAAnimationGroup()
        all.animations = parts
        all.duration = seconds
        all.beginTime = CACurrentMediaTime() + wait
        all.fillMode = .both
        all.isRemovedOnCompletion = false  // whoever put it there takes the whole layer away
        all.preferredFrameRateRange = Frames.full
        add(all, forKey: "act")
    }
}

/// A place on the way from one point to another, around a third.
private func curve(_ from: CGPoint, _ bend: CGPoint, _ to: CGPoint, _ part: CGFloat) -> CGPoint {
    let rest: CGFloat = 1 - part
    let a: CGFloat = rest * rest, b: CGFloat = 2 * rest * part, c: CGFloat = part * part
    let x: CGFloat = a * from.x + b * bend.x + c * to.x
    let y: CGFloat = a * from.y + b * bend.y + c * to.y
    return CGPoint(x: x, y: y)
}

private func soft(_ part: Double) -> CGFloat { let p = min(1, max(0, part)); return CGFloat(p * p * (3 - 2 * p)) }

// MARK: Hearts

/// A heart where the finger was, a shower of small ones, and the big one flies into the button that remembers it.
@MainActor
enum Hearts {
    fileprivate static weak var air: AirView?
    private static let pop = 0.5, flight = 0.48, side: CGFloat = 104

    /// All places are places in the window.
    static func burst(at place: CGPoint, to target: CGPoint?, colors: [UIColor], landed: (() -> Void)? = nil) {
        guard let air, air.window != nil else { landed?(); return }
        let from = air.convert(place, from: nil), goal = target.map { air.convert($0, from: nil) }
        let tints: [UIColor] = colors.isEmpty ? [.white] : colors.prefix(4).map { vivid($0) }
        let heart = big(tints[0])
        if UIAccessibility.isReduceMotionEnabled {
            let seconds = 0.9
            heart.act(for: seconds) { part in Pose(place: from, light: CGFloat(sin(part * .pi))) }
            air.put(heart, for: seconds)
            DispatchQueue.main.asyncAfter(deadline: .now() + seconds / 2) { landed?() }
            return
        }
        Frames.shared.move(2)
        shower(tints, from, air)
        if !Player.shared.showsVideo { Magic.shared.wave(from: place, tints[0], 0.75) }
        air.ring(CGPath(ellipseIn: CGRect(x: -46, y: -46, width: 92, height: 92), transform: nil), at: from, .white, width: 9, from: 0.35, to: 2.3, seconds: 0.62)
        air.ring(CGPath(ellipseIn: CGRect(x: -46, y: -46, width: 92, height: 92), transform: nil), at: from, tints[tints.count - 1], width: 16, from: 0.2, to: 1.7, seconds: 0.5)

        let tilt = CGFloat.random(in: 0.1...0.3) * (Bool.random() ? 1 : -1)
        let high = CGPoint(x: from.x, y: from.y - 16)
        let total = pop + (goal == nil ? 0.75 : flight)
        let aim = goal ?? high, side: CGFloat = high.x + (aim.x - high.x) * 0.3, over: CGFloat = min(high.y, aim.y) - 110
        let bend = CGPoint(x: side, y: max(50, over))
        heart.act(for: total) { part in
            let time = part * total
            if time < pop {
                // It springs up, a little too big at first.
                let grown = CGFloat(1 - exp(-9 * time) * cos(17 * time))
                return Pose(place: CGPoint(x: from.x, y: from.y - 16 * grown), size: max(0.01, grown), turn: tilt * grown, light: CGFloat(min(1, time / 0.05)))
            }
            guard let goal else {
                // Nowhere to go: up and away.
                let gone = (time - pop) / 0.75, lift = soft(gone)
                let sway = CGFloat(sin(gone * 5)) * 12
                return Pose(place: CGPoint(x: high.x + sway, y: high.y - 130 * lift), size: 1 - 0.3 * lift, turn: tilt * (1 - lift), light: CGFloat(1 - gone * gone))
            }
            let gone = (time - pop) / flight, way = CGFloat(pow(gone, 1.9)), swing = CGFloat(sin(gone * .pi))
            let turn: CGFloat = tilt * (1 - way - 2 * swing), light = CGFloat(min(1, (1 - gone) / 0.1))
            return Pose(place: curve(high, bend, goal, way), size: 1 - 0.79 * way, turn: turn, light: light)
        }
        air.put(heart, for: total + 0.05)
        if goal != nil || landed != nil { DispatchQueue.main.asyncAfter(deadline: .now() + total - 0.03) { landed?() } }
    }

    private static func big(_ tint: UIColor) -> CALayer {
        let whole = CALayer(), glow = CAGradientLayer(), heart = CALayer()
        whole.bounds = CGRect(x: 0, y: 0, width: side, height: side)
        glow.type = .radial
        glow.frame = whole.bounds.insetBy(dx: -side * 0.55, dy: -side * 0.55)
        glow.startPoint = CGPoint(x: 0.5, y: 0.5)
        glow.endPoint = CGPoint(x: 1, y: 1)
        glow.colors = [tint.withAlphaComponent(0.6).cgColor, tint.withAlphaComponent(0.18).cgColor, tint.withAlphaComponent(0).cgColor]
        glow.locations = [0, 0.5, 1]
        heart.frame = whole.bounds
        heart.contents = picture(side, .white, pale(tint))
        whole.addSublayer(glow)
        whole.addSublayer(heart)
        whole.opacity = 0
        return whole
    }

    private static func shower(_ tints: [UIColor], _ place: CGPoint, _ air: AirView) {
        let shower = CAEmitterLayer()
        shower.frame = air.bounds
        shower.emitterPosition = place
        shower.emitterShape = .circle
        shower.emitterMode = .outline
        shower.emitterSize = CGSize(width: 34, height: 34)
        shower.renderMode = .additive
        shower.beginTime = CACurrentMediaTime()
        let share = 1 / Float(tints.count)
        shower.emitterCells = tints.flatMap { tint -> [CAEmitterCell] in
            let heart = cell(small, tint, rate: 190 * share, speed: 250, size: 0.62), spark = cell(dot, pale(tint), rate: 380 * share, speed: 330, size: 0.5)
            heart.spinRange = 5
            spark.lifetime = 0.6
            return [heart, spark]
        }
        air.put(shower, for: 1.9)
        // Only a moment's worth of them.
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.1) {
            CATransaction.begin()
            CATransaction.setDisableActions(true)
            shower.birthRate = 0
            CATransaction.commit()
        }
    }

    private static func cell(_ picture: CGImage?, _ tint: UIColor, rate: Float, speed: CGFloat, size: CGFloat) -> CAEmitterCell {
        let cell = CAEmitterCell()
        cell.contents = picture
        cell.contentsScale = UIScreen.main.scale
        cell.color = tint.cgColor
        cell.birthRate = rate
        cell.lifetime = 0.95
        cell.lifetimeRange = 0.35
        cell.velocity = speed
        cell.velocityRange = speed * 0.6
        cell.emissionRange = .pi * 2
        cell.yAcceleration = 460
        cell.scale = size
        cell.scaleRange = size * 0.6
        cell.scaleSpeed = -size * 0.55
        cell.alphaSpeed = -0.95
        return cell
    }

    private static let small = picture(22, .white, .white)
    private static let dot: CGImage? = UIGraphicsImageRenderer(size: CGSize(width: 12, height: 12)).image { c in
        let colors = [UIColor.white.cgColor, UIColor.white.withAlphaComponent(0).cgColor] as CFArray
        guard let light = CGGradient(colorsSpace: nil, colors: colors, locations: [0.25, 1]) else { return }
        c.cgContext.drawRadialGradient(light, startCenter: CGPoint(x: 6, y: 6), startRadius: 0, endCenter: CGPoint(x: 6, y: 6), endRadius: 6, options: [])
    }.cgImage

    private static func picture(_ side: CGFloat, _ top: UIColor, _ bottom: UIColor) -> CGImage? {
        let look = UIImage.SymbolConfiguration(pointSize: side * 0.8, weight: .bold)
        guard let symbol = UIImage(systemName: "heart.fill", withConfiguration: look)?.withTintColor(.white, renderingMode: .alwaysOriginal) else { return nil }
        let scale = side / max(symbol.size.width, symbol.size.height), wide = symbol.size.width * scale, high = symbol.size.height * scale
        return UIGraphicsImageRenderer(size: CGSize(width: side, height: side)).image { c in
            symbol.draw(in: CGRect(x: (side - wide) / 2, y: (side - high) / 2, width: wide, height: high))
            guard let shade = CGGradient(colorsSpace: nil, colors: [top.cgColor, bottom.cgColor] as CFArray, locations: nil) else { return }
            c.cgContext.setBlendMode(.sourceIn)
            c.cgContext.drawLinearGradient(shade, start: .zero, end: CGPoint(x: 0, y: side), options: [])
        }.cgImage
    }

    /// Colours of a dark cover would be lost on its own dark background.
    private static func vivid(_ color: UIColor) -> UIColor {
        var h: CGFloat = 0, s: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        guard color.getHue(&h, saturation: &s, brightness: &b, alpha: &a) else { return .white }
        return UIColor(hue: h, saturation: min(1, s * 1.1), brightness: max(0.92, b), alpha: 1)
    }
    /// Halfway to white.
    private static func pale(_ color: UIColor) -> UIColor {
        var h: CGFloat = 0, s: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        guard color.getHue(&h, saturation: &s, brightness: &b, alpha: &a) else { return .white }
        return UIColor(hue: h, saturation: s * 0.5, brightness: 1, alpha: 1)
    }
}

/// Goes over the big player.
struct HeartsLayer: View {
    private struct Air: UIViewRepresentable {
        func makeUIView(context: Context) -> AirView { let view = AirView(); Hearts.air = view; return view }
        func updateUIView(_ view: AirView, context: Context) { Hearts.air = view }
    }
    var body: some View { Air().ignoresSafeArea().allowsHitTesting(false).accessibilityHidden(true) }
}

// MARK: Covers that fly into the queue

/// Counts the covers that landed in the small player.
@MainActor
final class Catch: ObservableObject {
    static let shared = Catch()
    @Published fileprivate(set) var count = 0
}

/// Songs that go into the queue really go there: their covers fly into the small player.
@MainActor
enum Sky {
    /// Where the finger was: on what opened the menu, or on the song itself.
    enum Start { case menu, finger }
    fileprivate static weak var air: AirView?
    private static let side: CGFloat = 92

    static func fly(_ tune: Tune, more: Int) { fly(Array(repeating: tune, count: max(1, min(3, more + 1)))) }

    static func fly(_ tunes: [Tune], from start: Start = .menu) {
        guard !tunes.isEmpty, let air, let window = air.window, !CardState.shared.isHere, let small = CardState.shared.place else { return }
        let middle = CGPoint(x: small.minX + MiniFace.inset + MiniFace.coverSize / 2, y: small.midY)
        let goal = air.convert(middle, from: nil), from = air.convert(finger(start, window), from: nil)
        guard !UIAccessibility.isReduceMotionEnabled else { return land(goal, air) }
        let far = hypot(goal.x - from.x, goal.y - from.y), seconds = 0.64 + min(0.16, Double(far) / 4000)
        Frames.shared.move(seconds + 1.2)
        for (n, tune) in tunes.prefix(3).enumerated() {
            let wait = Double(n) * 0.12, art = picture(tune), number = CGFloat(n)
            // Each one takes its own way.
            let beside: CGFloat = from.x + (goal.x - from.x) * 0.22 + number * 34, over: CGFloat = min(from.y, goal.y) - 130 + number * 26
            let bend = CGPoint(x: beside, y: max(44, over))
            let way: CGFloat = goal.x < from.x ? -1 : 1, end = MiniFace.coverSize / side
            func pose(_ part: Double) -> Pose {
                let gone = soft(part), arc = CGFloat(sin(Double(gone) * .pi))
                let size: CGFloat = 0.5 + (end - 0.5) * gone + 0.52 * arc
                let comes: Double = min(1, part * 14), goes: Double = min(1, (1 - part) * 16)
                let spin: CGFloat = 2 * CGFloat.pi * gone * way
                return Pose(place: curve(from, bend, goal, gone), size: size, turn: 0.3 * arc * way, spin: spin, light: CGFloat(comes * goes))
            }
            // What the eye keeps of something quick.
            for k in (1...4).reversed() {
                let ghost = plate(art, isGhost: true), faint = 0.26 - CGFloat(k) * 0.05
                ghost.act(for: seconds, after: wait + Double(k) * 0.022) { part in
                    var now = pose(part)
                    now.light *= faint
                    return now
                }
                air.put(ghost, for: seconds + wait + 0.2)
            }
            let cover = plate(art, isGhost: false)
            cover.act(for: seconds, after: wait) { pose($0) }
            air.put(cover, for: seconds + wait + 0.05)
            DispatchQueue.main.asyncAfter(deadline: .now() + wait + seconds - 0.05) { [weak air] in if let air { land(goal, air) } }
        }
    }

    private static func land(_ place: CGPoint, _ air: AirView) {
        Feel.land()
        Catch.shared.count += 1
        let half = MiniFace.coverSize / 2, box = CGRect(x: -half, y: -half, width: 2 * half, height: 2 * half)
        air.ring(UIBezierPath(roundedRect: box, cornerRadius: MiniFace.coverRadius).cgPath, at: place, .white, width: 5, from: 1, to: 2.1, seconds: 0.55)
    }

    private static func finger(_ start: Start, _ window: UIWindow) -> CGPoint {
        let touches = Frames.shared.touches
        guard let last = touches.last, last.time.timeIntervalSinceNow > -60 else { return CGPoint(x: window.bounds.midX, y: window.bounds.midY) }
        // A menu takes one touch to open and one to choose from it, unless the finger opened it, slid to the word and let go there.
        guard start == .menu, last.lasted <= 0.5, touches.count > 1 else { return last.place }
        return touches[touches.count - 2].place
    }

    private static func plate(_ picture: CGImage?, isGhost: Bool) -> CALayer {
        let whole = CALayer(), face = CALayer(), box = CGRect(x: 0, y: 0, width: side, height: side), corner = MiniFace.coverRadius * side / MiniFace.coverSize
        whole.bounds = box
        whole.opacity = 0
        face.frame = box
        face.contents = picture
        face.contentsGravity = .resizeAspectFill
        face.cornerRadius = corner
        face.cornerCurve = .continuous
        face.masksToBounds = true
        whole.addSublayer(face)
        guard !isGhost else { return whole }
        face.borderWidth = 0.7
        face.borderColor = UIColor(white: 1, alpha: 0.22).cgColor
        whole.shadowPath = UIBezierPath(roundedRect: box, cornerRadius: corner).cgPath
        whole.shadowColor = UIColor.black.cgColor
        whole.shadowOpacity = 0.5
        whole.shadowRadius = 16
        whole.shadowOffset = CGSize(width: 0, height: 10)
        return whole
    }

    /// Whatever size is here already. This is no moment to load anything.
    private static func picture(_ tune: Tune) -> CGImage? {
        if let image = (Covers.ready(tune, 148) ?? Covers.rough(tune) ?? Covers.ready(tune, 48))?.cgImage { return image }
        return UIGraphicsImageRenderer(size: CGSize(width: side, height: side)).image { c in
            UIColor(white: 0.13, alpha: 1).setFill()
            c.fill(CGRect(x: 0, y: 0, width: side, height: side))
            let look = UIImage.SymbolConfiguration(pointSize: side * 0.36, weight: .light)
            guard let note = UIImage(systemName: "music.note", withConfiguration: look)?.withTintColor(UIColor(white: 0.86, alpha: 1), renderingMode: .alwaysOriginal) else { return }
            note.draw(at: CGPoint(x: (side - note.size.width) / 2, y: (side - note.size.height) / 2))
        }.cgImage
    }
}

/// Goes over everything, also over the small player.
struct SkyLayer: View {
    private struct Air: UIViewRepresentable {
        func makeUIView(context: Context) -> AirView { let view = AirView(); Sky.air = view; Magic.shared.home = view; return view }
        func updateUIView(_ view: AirView, context: Context) { Sky.air = view; Magic.shared.home = view }
    }
    var body: some View { Air().ignoresSafeArea().allowsHitTesting(false).accessibilityHidden(true) }
}

/// Puts songs into the queue, for everybody to see.
@MainActor
enum Put {
    static func next(_ tunes: [Tune], from start: Sky.Start = .menu) { show(tunes, start); Player.shared.playNext(tunes) }
    static func last(_ tunes: [Tune], from start: Sky.Start = .menu) { show(tunes, start); Player.shared.addToQueue(tunes) }

    private static func show(_ tunes: [Tune], _ start: Sky.Start) {
        // With nothing in the queue they start to play instead.
        guard Player.shared.tune != nil else { return }
        Sky.fly(Array(tunes.lazy.filter(\.plays).prefix(3)), from: start)
    }
}

import SwiftUI
import XCTest
@testable import Transformer

final class MotionTests: XCTestCase {
    func testLyricsBecomeLines() {
        let lines = LyricLine.from(Lyrics(lines: [.init(time: 9, text: "One"), .init(time: 12, text: "Two"), .init(time: 15, text: ""), .init(time: 16, text: "Three"), .init(time: 20, text: "♪"), .init(time: 28, text: "Four"), .init(time: 33, text: "")], timed: true))
        XCTAssertEqual(lines.map(\.text), ["", "One", "Two", "Three", "", "Four"])
        XCTAssertEqual(lines.map(\.isDots), [true, false, false, false, true, false], "dots before the first line and in the long break, not in the short one")
        XCTAssertEqual(lines[4].end, 28)
        XCTAssertEqual(lines.map(\.id), Array(0..<6))
        XCTAssertEqual(LyricLine.current(lines, at: 0), 0)
        XCTAssertEqual(LyricLine.current(lines, at: 8.7), 0)
        XCTAssertEqual(LyricLine.current(lines, at: 8.8), 1)
        XCTAssertEqual(LyricLine.current(lines, at: 24), 4)
        XCTAssertEqual(LyricLine.current(lines, at: 500), 5)
        let early = LyricLine.from(Lyrics(lines: [.init(time: 1, text: "Hey")], timed: true))
        XCTAssertNil(LyricLine.current(early, at: 0.2))
        XCTAssertNil(LyricLine.current([], at: 3))
        XCTAssertEqual(LyricLine.from(Lyrics(lines: [.init(text: "a"), .init(text: "")], timed: false)).map(\.text), ["a", ""])
    }

    /// On every screen: nothing on top of each other, nothing outside.
    func testThePlayerFitsEveryScreen() {
        let phones: [(CGSize, EdgeInsets)] = [
            (.init(width: 320, height: 568), .init(top: 20, leading: 0, bottom: 0, trailing: 0)), (.init(width: 375, height: 667), .init(top: 20, leading: 0, bottom: 0, trailing: 0)),
            (.init(width: 375, height: 812), .init(top: 50, leading: 0, bottom: 34, trailing: 0)), (.init(width: 402, height: 874), .init(top: 62, leading: 0, bottom: 34, trailing: 0)),
            (.init(width: 440, height: 956), .init(top: 62, leading: 0, bottom: 34, trailing: 0)), (.init(width: 874, height: 402), .init(top: 0, leading: 62, bottom: 21, trailing: 62)),
            (.init(width: 667, height: 375), .init(top: 0, leading: 0, bottom: 0, trailing: 0)), (.init(width: 820, height: 1180), .init(top: 24, leading: 0, bottom: 20, trailing: 0)), (.init(width: 1180, height: 820), .init(top: 24, leading: 0, bottom: 20, trailing: 0))]
        for (size, insets) in phones {
            for side in [CardState.Side.cover, .lyrics, .queue] {
                for quiet in [false, true] {
                    let plan = CardPlan(size, insets, side: side, quiet: quiet, nameHeight: 54), at = "\(size) \(side) \(quiet)"
                    let screen = CGRect(origin: .zero, size: size).insetBy(dx: -0.5, dy: -0.5)
                    XCTAssert(screen.contains(plan.cover), "cover \(plan.cover) \(at)")
                    XCTAssert(screen.contains(plan.names), "names \(plan.names) \(at)")
                    XCTAssertEqual(plan.cover.width, plan.cover.height, accuracy: 0.01)
                    XCTAssertGreaterThanOrEqual(plan.cover.width, 54, at)
                    XCTAssertGreaterThan(plan.names.width, 120, at)
                    XCTAssertFalse(plan.cover.insetBy(dx: 0.5, dy: 0.5).intersects(plan.names.insetBy(dx: 0.5, dy: 0.5)), "cover and names \(at)")
                    XCTAssertFalse(plan.names.insetBy(dx: 0.5, dy: 0.5).intersects(plan.controls.insetBy(dx: 0.5, dy: 0.5)), "names and controls \(at)")
                    if side != .cover {
                        XCTAssertGreaterThan(plan.stage.height, 90, at)
                        XCTAssertFalse(plan.stage.insetBy(dx: 0.5, dy: 0.5).intersects(plan.controls.insetBy(dx: 0.5, dy: 0.5)), "stage and controls \(at)")
                    }
                    if !(quiet && side == .lyrics && size.width < size.height) { XCTAssert(screen.contains(plan.controls), "controls \(plan.controls) \(at)") }
                }
            }
        }
    }

    /// The background is made from any cover, also from strange ones, and white text stays readable on it.
    @MainActor func testLivingBackgrounds() async throws {
        func plain(_ color: UIColor, _ size: CGSize) -> UIImage { UIGraphicsImageRenderer(size: size).image { color.setFill(); $0.fill(CGRect(origin: .zero, size: size)) } }
        for image in [plain(.white, .init(width: 300, height: 300)), plain(.red, .init(width: 640, height: 360)), plain(.black, .init(width: 3, height: 3)), nil] {
            let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 200, height: 400)), view = LivingCoverView(frame: window.bounds)
            window.addSubview(view)
            window.isHidden = false
            view.show(image, 1)
            for _ in 0..<60 where view.layer.sublayers?.isEmpty != false { try await Task.sleep(nanoseconds: 50_000_000) }
            let scene = try XCTUnwrap(view.layer.sublayers?.first, "the colours should appear")
            XCTAssertEqual(scene.sublayers?.count, 5)
            // The layer's own picture, without the animations.
            let shot = UIGraphicsImageRenderer(size: CGSize(width: 20, height: 40)).image { c in c.cgContext.scaleBy(x: 0.1, y: 0.1); view.layer.render(in: c.cgContext) }
            var pixels = [UInt8](repeating: 0, count: 20 * 40 * 4)
            let picture = try XCTUnwrap(shot.cgImage)
            pixels.withUnsafeMutableBytes { CGContext(data: $0.baseAddress, width: 20, height: 40, bitsPerComponent: 8, bytesPerRow: 80, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)?.draw(picture, in: CGRect(x: 0, y: 0, width: 20, height: 40)) }
            var light = 0.0
            for place in stride(from: 0, to: pixels.count, by: 4) {
                let red = Double(pixels[place]), green = Double(pixels[place + 1]), blue = Double(pixels[place + 2])
                let sum: Double = red * 0.299 + green * 0.587 + blue * 0.114
                light = max(light, sum)
            }
            XCTAssertLessThan(light, 130, "too bright for white text")
            window.isHidden = true
        }
    }
}

import SwiftUI
import Metal
import XCTest
@testable import Transformer

final class MotionTests: XCTestCase {
    /// The shaders are only put together while the app runs, so nothing else notices a mistake in them.
    @MainActor func testWaveAndDustCanBeDrawn() async throws {
        try XCTSkipIf(MTLCreateSystemDefaultDevice() == nil, "no graphics chip here")
        let works = await Magic.ready()
        XCTAssert(works)
        // And what's there is removed even when it can't turn to dust.
        let done = expectation(description: "removed")
        Dust.away(["nothing like that"]) { done.fulfill() }
        await fulfillment(of: [done], timeout: 2)
    }

    /// One flies through the T, so it has to be open where the streams are, and nowhere else.
    func testTheSignIsOpen() {
        // Between the two streams there's a notch at the top, which ends at 300.
        for place in [CGPoint(x: 512, y: 312), CGPoint(x: 290, y: 292), CGPoint(x: 734, y: 292), CGPoint(x: 512, y: 470), CGPoint(x: 512, y: 760)] { XCTAssert(Sign.whole.contains(place), "\(place)") }
        for place in [CGPoint(x: 300, y: 500), CGPoint(x: 724, y: 500), CGPoint(x: 512, y: 150), CGPoint(x: 512, y: 860)] { XCTAssertFalse(Sign.whole.contains(place), "\(place)") }
    }

    /// Nobody sees the app before the T opens, and nothing of the opening is left at the end.
    @MainActor func testTheOpeningCoversTheApp() throws {
        func look(_ time: Double) throws -> [UInt8] {
            let page = ImageRenderer(content: Canvas { pen, size in OpeningLayer.draw(pen, size, time) }.frame(width: 200, height: 400))
            page.scale = 1
            let image = try XCTUnwrap(page.cgImage)
            var dots = [UInt8](repeating: 0, count: 200 * 400 * 4)
            let paper = try XCTUnwrap(CGContext(data: &dots, width: 200, height: 400, bitsPerComponent: 8, bytesPerRow: 800, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue))
            paper.draw(image, in: CGRect(x: 0, y: 0, width: 200, height: 400))
            return stride(from: 3, to: dots.count, by: 4).map { dots[$0] }
        }
        for time in [0, 0.1, 0.3, OpeningLayer.comes] { XCTAssertEqual(try look(time).min(), 255, "the app shows through after \(time) seconds") }
        let end = try look(OpeningLayer.comes + OpeningLayer.flies * 0.999), rest = end.reduce(0) { $0 + Int($1) } / end.count
        XCTAssertLessThan(rest, 12, "something is left of it")
        print("CHECKED the colour while the app starts: \(UIColor(named: "LaunchBackground").map { "\($0)" } ?? "isn't there")")
    }

    /// A page opens with the cover that was touched, however large it's needed there.
    func testCoversAreKnownInEverySize() async throws {
        func tune(_ art: String) -> Tune { var tune = Tune(kind: "album", source: "youtube", key: art, title: "A"); tune.art = art; return tune }
        XCTAssertEqual(Covers.name(tune("https://lh3.googleusercontent.com/abc=w120-h120-l90-rj")), Covers.name(tune("https://lh3.googleusercontent.com/abc=w544-h544-l90-rj")))
        XCTAssertNotEqual(Covers.name(tune("https://a.b/c?x=w1")), Covers.name(tune("https://a.b/c?x=w2")))
        let file = FileManager.default.temporaryDirectory.appendingPathComponent("cover-\(UUID().uuidString).png")
        let picture = UIGraphicsImageRenderer(size: CGSize(width: 900, height: 900)).image { UIColor.red.setFill(); $0.fill(CGRect(x: 0, y: 0, width: 900, height: 900)) }
        try XCTUnwrap(picture.pngData()).write(to: file)
        let one = tune(file.absoluteString)
        XCTAssertNil(Covers.rough(one))
        let card = await Covers.load(one, 148)
        XCTAssertNotNil(card)
        XCTAssertNotNil(Covers.rough(one), "the page can show this right away")
        // From here on the file isn't needed for smaller ones.
        try FileManager.default.removeItem(at: file)
        let small = await Covers.load(one, 48)
        XCTAssertEqual(small.map { $0.size.width * $0.scale } ?? 0, 144, accuracy: 3)
    }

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

    /// Text that was pulled away comes back to the song, also when it was paused in between.
    @MainActor func testLyricsFollowAgain() async {
        var asked = 0
        let follows = await LyricLine.mayFollow(after: 0.05) { asked += 1; return asked > 2 }
        XCTAssertTrue(follows)
        XCTAssertEqual(asked, 3, "not while it's paused")
        let again = Task { @MainActor in await LyricLine.mayFollow(after: 0.05) { false } }
        try? await Task.sleep(nanoseconds: 200_000_000)
        again.cancel()
        let stays = await again.value
        XCTAssertFalse(stays, "it was pulled again")
    }

    /// A cover that didn't come is asked for again, but not one that can't come.
    func testCoversAreAskedForAgain() async {
        func tries(_ tune: Tune, works: Int = 99) async -> (count: Int, found: Bool) {
            var count = 0
            let image = await Covers.insist(tune, 50, waits: [0.01, 0.01, 0.01]) { _, _ in count += 1; return count == works ? UIImage() : nil }
            return (count, image != nil)
        }
        let far = Tune(kind: "song", source: "soundcloud", key: "a", title: "A", art: "https://a.b/c.jpg")
        let third = await tries(far, works: 3), never = await tries(far)
        XCTAssertEqual(third.count, 3)
        XCTAssertTrue(third.found)
        XCTAssertEqual(never.count, 4)
        XCTAssertFalse(never.found)
        let still = await tries(Tune(kind: "song", source: "youtube", key: "a", title: "A"))
        XCTAssertEqual(still.count, 4, "there's always a picture of the video")
        let bare = await tries(Tune(kind: "song", source: "soundcloud", key: "a", title: "A")), own = await tries(Tune(kind: "song", source: "file", key: "a", title: "A", art: "file:///a.png"))
        XCTAssertEqual(bare.count, 1)
        XCTAssertEqual(own.count, 1)
    }

    /// Touching the search field doesn't take away what was found. Typing something else does.
    func testWhatWasFoundStays() {
        XCTAssertTrue(SearchView.suggests("", asked: "", typing: false))
        XCTAssertTrue(SearchView.suggests("d", asked: "", typing: true))
        XCTAssertFalse(SearchView.suggests("daft punk", asked: "daft punk", typing: true))
        XCTAssertTrue(SearchView.suggests("daft", asked: "daft punk", typing: true))
        XCTAssertFalse(SearchView.suggests("daft", asked: "daft punk", typing: false))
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
                    let plan = CardPlan(size, insets, side: side, quiet: quiet, gone: quiet, nameHeight: 54), at = "\(size) \(side) \(quiet)"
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

    /// Lying down, the page without any files is higher than the screen: its last button has to come out above the bars.
    @MainActor func testEmptyPageLyingDown() async throws {
        let folder = try Paths.temporary().appendingPathComponent("nothing", isDirectory: true)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        for size in [CGSize(width: 874, height: 402), CGSize(width: 667, height: 375), CGSize(width: 320, height: 568)] {
            let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
            let window = UIWindow(windowScene: scene)
            window.frame = CGRect(origin: .zero, size: size)
            window.rootViewController = UIHostingController(rootView: TabView { NavigationStack { FolderView(folder: folder).endsAboveBars() }.tabItem { Text("Files") } }.environmentObject(Library()))
            window.isHidden = false
            func rooms(_ view: UIView) -> [UIScrollView] { ((view as? UIScrollView).map { [$0] } ?? []) + view.subviews.flatMap(rooms) }
            var found: UIScrollView?
            for _ in 0..<100 where found == nil {
                try await Task.sleep(nanoseconds: 50_000_000)
                found = rooms(window).first { $0.contentSize.height > 250 && $0.bounds.width > size.width * 0.8 }
            }
            if found == nil { print("CHECKED empty page at \(size): only \(rooms(window).map { "\($0.bounds.size) with \($0.contentSize)" }) in \(window.bounds.size)") }
            let room = try XCTUnwrap(found, "the page should scroll at \(size)")
            let seen = room.bounds.height - room.adjustedContentInset.top - room.adjustedContentInset.bottom
            print("CHECKED empty page at \(size): \(room.contentSize.height) high, \(seen) of it seen, room at the bottom \(room.adjustedContentInset.bottom), scrolls: \(room.isScrollEnabled)")
            XCTAssert(room.isScrollEnabled)
            if size.height < 420 { XCTAssertGreaterThan(room.contentSize.height, seen, "lying down there's more than fits") }
            XCTAssertGreaterThan(room.adjustedContentInset.bottom, 30, "the last button ends above the bars")
            window.isHidden = true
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

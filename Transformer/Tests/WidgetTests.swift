import SwiftUI
import WidgetKit
import XCTest
@testable import Transformer

/// What the widgets are told, how it gets to them, and what their buttons do.
@MainActor
final class WidgetTests: XCTestCase {
    private func wait(_ what: String, _ seconds: Double = 25, until done: () -> Bool) async throws {
        let end = Date().addingTimeInterval(seconds)
        while !done() {
            guard Date() < end else { XCTFail(what); throw CancellationError() }
            try await Task.sleep(nanoseconds: 50_000_000)
        }
    }

    private func song(_ name: String) throws -> Tune {
        let url = try Paths.temporary().appendingPathComponent(name)
        try Samples.tone(seconds: 30, pitch: 330).write(to: url)
        return Tune.file(url)
    }

    // Each kind of button for Control Center for itself: WidgetKit stops the whole process when it doesn't like one.
    func testControlForSearching() throws {
        guard #available(iOS 18.0, *) else { throw XCTSkip("no controls here") }
        _ = ControlWidgetButton(action: GoIntent("search")) { Label("Search music", systemImage: "magnifyingglass") }
    }
    func testControlForPressing() throws {
        guard #available(iOS 18.0, *) else { throw XCTSkip("no controls here") }
        _ = ControlWidgetButton(action: PressIntent("next")) { Label("Next song", systemImage: "forward.fill") }
    }
    func testControlForSwitching() throws {
        guard #available(iOS 18.0, *) else { throw XCTSkip("no controls here") }
        _ = ControlWidgetToggle("Transformer", isOn: true, action: PlayingIntent()) { on in Label(on ? "Playing" : "Paused", systemImage: "play.fill") }
    }

    func testTimeGoingByIsNoNews() {
        var one = Board.sample, two = one
        let start = Date()
        one.now?.isMoving = true
        one.now?.began = start
        one.now?.ends = start.addingTimeInterval(200)
        two = one
        two.date = start.addingTimeInterval(30)
        two.now?.time = 104
        two.now?.began = start.addingTimeInterval(0.4)
        two.now?.ends = start.addingTimeInterval(200.4)
        XCTAssertTrue(two.says(theSameAs: one))
        two.now?.began = start.addingTimeInterval(-40)
        XCTAssertFalse(two.says(theSameAs: one), "somebody jumped to another place in the song")
        two = one
        two.now?.isLiked = false
        XCTAssertFalse(two.says(theSameAs: one))
        let asleep = one.asleep()
        XCTAssertEqual(asleep.now?.isPlaying, false, "no app, no music")
        XCTAssertNil(asleep.now?.ends)
        XCTAssertEqual(Board.unpack(one.packed()), one)
        XCTAssertNil(Board.unpack(Data("nonsense".utf8)))
    }

    /// Tools that install the app with a free Apple ID give the shared folder another name. It's in the paper that comes with it.
    func testFindingTheSharedFolder() {
        let paper = Data([0x30, 0x82, 0x01]) + Data("""
        <?xml version="1.0" encoding="UTF-8"?><plist version="1.0"><dict><key>Entitlements</key><dict>\
        <key>com.apple.security.application-groups</key><array><string>group.other</string><string>group.com.transformer.anyformat.AB12CD34EF</string></array></dict>\
        <key>TeamIdentifier</key><array><string>AB12CD34EF</string></array></dict></plist>
        """.utf8) + Data([0xA0, 0x00, 0xFF])
        let permit = Mailbox.permit(in: paper)
        XCTAssertEqual(permit["TeamIdentifier"] as? [String], ["AB12CD34EF"])
        XCTAssertEqual(Mailbox.groups(permit), ["group.com.transformer.anyformat.AB12CD34EF", "group.other", Mailbox.usual])
        XCTAssertEqual(Mailbox.groups(Mailbox.permit(in: Data("no paper".utf8))), [Mailbox.usual])
    }

    /// Without a shared folder the app hands the board over by itself.
    func testHandingTheBoardOver() async throws {
        let desk = FrontDesk(), board = Board.sample
        defer { desk.close() }
        let data = try XCTUnwrap(board.packed()), sealed = try XCTUnwrap(Mailbox.seal(data))
        XCTAssertNil(sealed.range(of: Data("Harbour".utf8)), "other apps mustn't be able to read it")
        XCTAssertNil(Mailbox.open(Data(sealed.dropLast()) + [0]))
        await desk.offer(sealed, anew: false)
        let started = Date(), got = await Mailbox.ask()
        XCTAssertEqual(Board.unpack(got), board)
        print("CHECKED widgets: \(sealed.count) bytes handed over in \(Int(Date().timeIntervalSince(started) * 1000)) ms")
        // With pictures it's a lot more.
        var large = board
        large.now?.song.cover = Data((0..<400_000).map { UInt8(truncatingIfNeeded: $0 &* 31) })
        for anew in [false, true, true] {
            large.unseen += 1
            await desk.offer(try XCTUnwrap(large.packed().flatMap(Mailbox.seal)), anew: anew)
            let next = await Mailbox.ask()
            XCTAssertEqual(Board.unpack(next), large)
        }
        async let one = Mailbox.ask()
        async let two = Mailbox.ask()
        let both = await [one, two]
        XCTAssertEqual(both.compactMap(Board.unpack), [large, large], "several widgets ask at once")
    }

    func testButtonsOnWidgets() async throws {
        guard #available(iOS 18.0, *) else { throw XCTSkip("no widgets here") }
        let feed = WidgetFeed.shared, player = Player.shared
        player.close()
        addTeardownBlock { @MainActor in feed.stop(); player.close() }
        feed.start()
        let songs = try [song("widget one.wav"), song("widget two.wav"), song("widget three.wav")]
        player.play(songs)
        try await wait("the widgets should hear about the song") { feed.board.now?.song.title == "widget one" && feed.board.now?.isMoving == true }
        let now = try XCTUnwrap(feed.board.now)
        XCTAssertEqual(try XCTUnwrap(now.ends).timeIntervalSince(try XCTUnwrap(now.began)), now.length, accuracy: 0.1)
        XCTAssertEqual(feed.board.next.map(\.title), ["widget two", "widget three"])
        await feed.press("toggle")
        XCTAssertFalse(player.isPlaying)
        XCTAssertEqual(feed.board.now?.isPlaying, false, "the widget is told before the button is done")
        await feed.press("play")
        XCTAssertTrue(player.isPlaying)
        await feed.press("next")
        XCTAssertEqual(feed.board.now?.song.title, "widget two")
        let last = try XCTUnwrap(feed.board.next.last)
        await feed.press("jump:" + last.id)
        XCTAssertEqual(feed.board.now?.song.title, "widget three")
        let wasLiked = MusicStore.shared.likes(songs[2])
        await feed.press("like")
        XCTAssertEqual(feed.board.now?.isLiked, !wasLiked)
        await feed.press("like")
        XCTAssertEqual(MusicStore.shared.likes(songs[2]), wasLiked)
        await feed.press("pause")
        XCTAssertFalse(player.isPlaying)
        for nonsense in ["", "jump:nothing", "mix:nothing", "choice:nothing", "dance"] { await feed.press(nonsense) }
        XCTAssertEqual(player.tune?.title, "widget three")
        let kept = await Mailbox.latest()
        XCTAssertEqual(kept?.now?.song.title, "widget three", "and this is what a widget reads")
        XCTAssertEqual(kept?.now?.isPlaying, false)
    }

    /// The record on the Home Screen turns with a part of iOS that isn't explained anywhere. Here it shows at once whether a new iOS still has it.
    func testRecordCanTurn() throws {
        guard #available(iOS 18.0, *) else { throw XCTSkip("no widgets here") }
        let hand = try Spin.hand(every: 1.8)
        print("CHECKED spin: \(String(describing: hand).prefix(300))")
        XCTAssertNotNil(Spin.record)
        // Widgets with pictures that are too large stay empty.
        let disc = try XCTUnwrap(Pressing.disc(nil, pixels: 540))
        XCTAssertEqual(disc.width, 540)
        for (size, box) in [(FaceSize.small, CGSize(width: 170, height: 170)), (.medium, CGSize(width: 364, height: 170)), (.large, CGSize(width: 364, height: 382))] {
            let drawer = ImageRenderer(content: VinylFace(board: .sample, size: size).frame(width: box.width, height: box.height))
            XCTAssertNotNil(drawer.cgImage)
        }
        // The other way: only the middle goes around, and it's as large as the label. Boards from before don't know it.
        let middle = try XCTUnwrap(Pressing.middle(of: disc))
        XCTAssertEqual(middle.width, 160)
        var board = Board.sample
        XCTAssertNil(Board.unpack(board.packed())?.inSteps)
        board.inSteps = true
        XCTAssertEqual(Board.unpack(board.packed())?.inSteps, true)
        XCTAssertFalse(board.says(theSameAs: .sample), "the widgets have to hear about it")
    }

    func testColoursAreReadable() throws {
        for color in [UIColor.white, .black, .red, .yellow, UIColor(red: 0.1, green: 0.2, blue: 0.9, alpha: 1)] {
            let picture = UIGraphicsImageRenderer(size: CGSize(width: 40, height: 40)).image { color.setFill(); $0.fill(CGRect(x: 0, y: 0, width: 40, height: 40)) }
            let tint = WidgetFeed.tint(of: picture), light = 0.299 * tint[0] + 0.587 * tint[1] + 0.114 * tint[2]
            XCTAssertLessThan(light, 0.63, "white letters have to stand out")
            XCTAssertGreaterThan(tint.max() ?? 0, 0.25, "and it mustn't look switched off")
        }
    }
}

import XCTest
@testable import Transformer

/// The ways into the app from its icon, from Shortcuts and from links.
@MainActor
final class DoorsTests: XCTestCase {
    /// iOS hands links and files to the running app in the same way, so this also stands for "Open in Transformer".
    func testLinksReachTheRunningApp() async throws {
        let library = try XCTUnwrap(Offline.shared.library, "the app these tests live in has a screen")
        library.tab = .files
        library.music = []
        let link = try XCTUnwrap(URL(string: "transformer:search"))
        let isOpen = await UIApplication.shared.open(link)
        XCTAssertTrue(isOpen)
        let end = Date().addingTimeInterval(20)
        while library.music != [.search], Date() < end { try await Task.sleep(nanoseconds: 100_000_000) }
        XCTAssertEqual(library.music, [.search])
        XCTAssertEqual(library.tab, .music)
        library.music = []
        library.tab = .files
    }

    func testWaysIntoTheApp() throws {
        XCTAssertEqual(Doors.Way("mix"), .mix)
        XCTAssertEqual(Doors.Way("//Search/"), .search)
        XCTAssertEqual(Doors.Way("listen:https://youtu.be/x?t=1"), .listen("https://youtu.be/x?t=1"))
        XCTAssertEqual(Doors.Way("download:https://a.b/c"), .download("https://a.b/c"))
        XCTAssertEqual(Doors.Way("https://a.b/C"), .download("https://a.b/C"))
        XCTAssertNil(Doors.Way(" / "))
        XCTAssertNil(Doors.Way("listen:"))
        let library = Library(), doors = Doors.shared, player = Player.shared
        player.close()
        doors.enter(.search, library)
        XCTAssertEqual(library.tab, .music)
        XCTAssertEqual(library.music, [.search])
        doors.enter(.listen("https://a.b/c"), library)
        XCTAssertEqual(library.music, [.link("https://a.b/c")])
        doors.enter(.download("https://a.b/c"), library)
        XCTAssertEqual(library.linking?.address, "https://a.b/c")
        XCTAssertNil(doors.way)
        // Every choice in the menu on the icon leads somewhere.
        let items = try XCTUnwrap(Bundle.main.object(forInfoDictionaryKey: "UIApplicationShortcutItems") as? [[String: Any]])
        XCTAssertEqual(items.count, 4)
        for item in items {
            let type = try XCTUnwrap(item["UIApplicationShortcutItemType"] as? String), way = try XCTUnwrap(Doors.Way(type))
            if case .download = way { XCTFail("nobody knows what \(type) means") }
            XCTAssertNotNil(UIImage(systemName: try XCTUnwrap(item["UIApplicationShortcutItemIconSymbolName"] as? String)))
        }
    }
}

@MainActor
final class WidgetDoorsTests: XCTestCase {
    /// Where the widgets lead.
    func testWaysFromWidgets() {
        XCTAssertEqual(Doors.Way("player"), .player)
        XCTAssertEqual(Doors.Way("show:Daily-1"), .show("Daily-1"))
        for quick in Quick.allCases { if case .download = Doors.Way(quick.door) { XCTFail("“\(quick.door)” leads nowhere") } }
        let library = Library(), doors = Doors.shared
        library.tab = .files
        doors.enter(.show("fresh"), library)
        XCTAssertEqual(library.tab, .music)
        XCTAssertEqual(library.music, [.mix("fresh")])
        doors.enter(.files, library)
        XCTAssertEqual(library.tab, .files)
        doors.enter(.likes, library)
        XCTAssertEqual(library.music, [.liked])
        doors.enter(.downloads, library)
        XCTAssertEqual(library.music, [.downloads])
        doors.enter(.music, library)
        XCTAssertEqual(library.music, [])
    }
}

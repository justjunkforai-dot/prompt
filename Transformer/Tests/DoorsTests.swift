import XCTest
@testable import Transformer

/// The ways into the app from its icon, from Shortcuts and from links.
@MainActor
final class DoorsTests: XCTestCase {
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

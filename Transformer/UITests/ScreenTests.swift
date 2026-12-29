import XCTest

/// Walks through the app like a person would, saving a picture of each screen.
final class ScreenTests: XCTestCase {
    private let app = XCUIApplication()

    private func snap(_ name: String) {
        guard let folder = ProcessInfo.processInfo.environment["RESULTS"] else { return }
        let url = URL(fileURLWithPath: folder).appendingPathComponent("screens")
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        try? XCUIScreen.main.screenshot().pngRepresentation.write(to: url.appendingPathComponent(name + ".png"))
    }

    /// On failure, shows what was really on screen.
    override func tearDown() {
        if (testRun?.failureCount ?? 0) > 0 {
            snap("failed-" + name.filter(\.isLetter))
            print("SCREEN-TREE\n" + app.debugDescription.prefix(6000))
        }
        super.tearDown()
    }

    func testWalkthrough() throws {
        continueAfterFailure = false
        app.launchArguments = ["-empty"]
        app.launch()
        XCTAssert(app.buttons["Choose files"].waitForExistence(timeout: 20))
        snap("1-empty")
        app.terminate()

        app.launchArguments = ["-samples"]
        app.launch()
        let word = app.buttons["Report.docx"].firstMatch
        XCTAssert(word.waitForExistence(timeout: 20))
        sleep(4)
        snap("2-files")

        word.tap()
        XCTAssert(app.buttons["Convert"].waitForExistence(timeout: 20))
        sleep(6)
        snap("3-document")
        app.buttons["Convert"].tap()
        XCTAssert(app.buttons["pdf"].waitForExistence(timeout: 20))
        sleep(1)
        snap("4-convert")
        app.buttons["pdf"].tap()
        XCTAssert(app.staticTexts["Report.pdf"].waitForExistence(timeout: 60), "conversion result should appear")
        snap("5-done")
        app.buttons["Open"].tap()
        sleep(4)
        snap("6-pdf")

        app.navigationBars.buttons.element(boundBy: 0).tap()
        sleep(1)
        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.buttons["Holiday.zip"].firstMatch.tap()
        XCTAssert(app.buttons["Extract"].waitForExistence(timeout: 20))
        sleep(1)
        snap("7-archive")
        app.buttons["Extract"].firstMatch.tap()
        sleep(3)
        snap("8-extracted")
        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.buttons["Photo.jpg"].firstMatch.tap()
        XCTAssert(app.buttons["Convert"].waitForExistence(timeout: 20))
        app.buttons["Convert"].tap()
        XCTAssert(app.buttons["png"].waitForExistence(timeout: 20))
        sleep(1)
        snap("9-photo-formats")
        app.buttons["png"].tap()
        XCTAssert(app.staticTexts["Photo.png"].waitForExistence(timeout: 60), "png should appear")
    }

    func testLookingInsideAZipAndMoving() throws {
        continueAfterFailure = false
        app.launchArguments = ["-samples"]
        app.launch()
        XCTAssert(app.buttons["Holiday.zip"].firstMatch.waitForExistence(timeout: 20))
        app.buttons["Holiday.zip"].firstMatch.tap()
        XCTAssert(app.buttons["Holiday/itinerary.txt"].waitForExistence(timeout: 20))
        app.buttons["Holiday/itinerary.txt"].tap()
        XCTAssert(app.buttons["Done"].waitForExistence(timeout: 20), "the file should open without extracting")
        sleep(1)
        snap("10-inside-zip")
        app.buttons["Done"].tap()

        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssert(app.buttons["Notes.txt"].firstMatch.waitForExistence(timeout: 10))
        app.buttons["Notes.txt"].firstMatch.press(forDuration: 1.2)
        XCTAssert(app.buttons["Move…"].waitForExistence(timeout: 10))
        snap("11-menu")
        app.buttons["Move…"].tap()
        XCTAssert(app.navigationBars.buttons["Cancel"].waitForExistence(timeout: 10))
        sleep(1)
        snap("12-move")
        app.buttons["to Projects"].tap()
        XCTAssert(app.buttons["Notes.txt"].firstMatch.waitToVanish(timeout: 10), "the file should have left this folder")
        app.buttons["Projects"].firstMatch.tap()
        XCTAssert(app.buttons["Notes.txt"].firstMatch.waitForExistence(timeout: 10), "the file should be in the new folder")
    }

    private func find(_ link: String) {
        let field = app.textFields["link"]
        XCTAssert(field.waitForExistence(timeout: 10))
        field.tap()
        field.typeText(link + "\n")
    }

    func testDownloadingFromLinks() throws {
        continueAfterFailure = false
        app.launchArguments = ["-empty"]
        app.launch()
        app.buttons["Download from a link"].firstMatch.tap()
        XCTAssert(app.textFields["link"].waitForExistence(timeout: 10))
        sleep(2)
        snap("20-link")

        find("instagram.com/nasa")
        XCTAssert(app.buttons["choice-avatar"].waitForExistence(timeout: 60), "profile parts should appear")
        sleep(1)
        snap("21-profile")
        app.buttons["choice-posts"].tap()
        XCTAssert(app.buttons["download-part"].waitForExistence(timeout: 10))
        sleep(1)
        snap("22-posts")
        app.navigationBars["Posts"].buttons.firstMatch.tap()

        app.buttons["Clear"].tap()
        find("http://127.0.0.1:8765/hls/master.m3u8")
        XCTAssert(app.buttons["choice-q180"].waitForExistence(timeout: 60))
        sleep(1)
        snap("23-qualities")
        app.buttons["Clear"].tap()
        find("http://127.0.0.1:8765/album.html")
        let get = app.buttons["Download 3"]
        XCTAssert(get.waitForExistence(timeout: 60))
        sleep(3)
        snap("24-album")
        get.tap()
        XCTAssert(app.buttons["Holiday album"].firstMatch.waitForExistence(timeout: 60), "the album should arrive as a folder")
        sleep(1)
        snap("25-downloaded")

        app.buttons["Download from a link"].firstMatch.tap()
        XCTAssert(app.buttons["Open the browser"].waitForExistence(timeout: 10))
        app.textFields["link"].tap()
        app.textFields["link"].typeText("http://127.0.0.1:8765/album.html")
        app.buttons["Open the browser"].tap()
        XCTAssert(app.buttons["Close the browser"].waitForExistence(timeout: 20))
        XCTAssert(app.webViews.links["Notes"].waitForExistence(timeout: 30), "the page should load")
        sleep(1)
        snap("26-browser")
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Download'")).allElementsBoundByIndex.last { $0.isHittable }?.tap()
        XCTAssert(app.buttons["Download 3"].waitForExistence(timeout: 60), "Download in the browser should look the page up")

        app.buttons["Clear"].tap()
        app.textFields["link"].typeText("http://127.0.0.1:1/nothing")
        app.buttons["Open the browser"].tap()
        XCTAssert(app.staticTexts["This page didn't open"].waitForExistence(timeout: 30))
        snap("27-browser-problem")
        let bar = app.textFields.matching(NSPredicate(format: "placeholderValue == 'Address or search'")).firstMatch
        bar.tap()
        sleep(1)
        bar.typeText("http://127.0.0.1:8765/album.html\n")
        XCTAssert(app.webViews.links["Notes"].waitForExistence(timeout: 30), "a good address should open after a bad one")
        XCTAssertFalse(app.staticTexts["This page didn't open"].exists)
    }
}

private extension XCUIElement {
    func waitToVanish(timeout: TimeInterval) -> Bool {
        let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: self)
        return XCTWaiter().wait(for: [gone], timeout: timeout) == .completed
    }
}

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
}

private extension XCUIElement {
    func waitToVanish(timeout: TimeInterval) -> Bool {
        let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: self)
        return XCTWaiter().wait(for: [gone], timeout: timeout) == .completed
    }
}

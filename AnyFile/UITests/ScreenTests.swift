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

    func testWalkthrough() throws {
        continueAfterFailure = false
        app.launchArguments = ["-empty"]
        app.launch()
        XCTAssert(app.buttons["Choose files"].waitForExistence(timeout: 20))
        snap("1-empty")
        app.terminate()

        app.launchArguments = ["-samples"]
        app.launch()
        let word = app.staticTexts["Report.docx"]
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
        app.staticTexts["Holiday.zip"].tap()
        XCTAssert(app.buttons["Extract"].waitForExistence(timeout: 20))
        sleep(1)
        snap("7-archive")
        app.buttons["Extract"].firstMatch.tap()
        sleep(3)
        snap("8-extracted")
        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.staticTexts["Photo.jpg"].tap()
        XCTAssert(app.buttons["Convert"].waitForExistence(timeout: 20))
        app.buttons["Convert"].tap()
        XCTAssert(app.buttons["png"].waitForExistence(timeout: 20))
        sleep(1)
        snap("9-photo-formats")
        app.buttons["png"].tap()
        XCTAssert(app.staticTexts["Photo.png"].waitForExistence(timeout: 60), "png should appear")
    }
}

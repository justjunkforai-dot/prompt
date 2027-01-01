import XCTest

/// Walks through the app like a person would, saving a picture of each screen.
final class ScreenTests: XCTestCase {
    fileprivate let app = XCUIApplication()

    override func setUpWithError() throws { step("-") }

    /// Written down next to the measured frame times.
    private func step(_ name: String) {
        guard let folder = ProcessInfo.processInfo.environment["RESULTS"] else { return }
        try? Data(name.utf8).write(to: URL(fileURLWithPath: folder).appendingPathComponent("step"))
    }

    fileprivate func snap(_ name: String) {
        guard let folder = ProcessInfo.processInfo.environment["RESULTS"] else { return }
        let url = URL(fileURLWithPath: folder).appendingPathComponent("screens")
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        try? XCUIScreen.main.screenshot().pngRepresentation.write(to: url.appendingPathComponent(name + ".png"))
    }

    /// On failure, shows what was really on screen.
    override func tearDown() {
        // Here and not in the test: a failure ends that one on the spot.
        defer { XCUIDevice.shared.orientation = .portrait }
        // Also after a failure, or the film would never end.
        if let folder = ProcessInfo.processInfo.environment["RESULTS"] { try? FileManager.default.removeItem(atPath: folder + "/film") }
        if (testRun?.failureCount ?? 0) > 0 {
            snap("failed-" + name.filter(\.isLetter))
            print("SCREEN-TREE\n" + app.debugDescription.prefix(6000))
        }
        super.tearDown()
    }

    func testWalkthrough() throws {
        continueAfterFailure = false
        start(["-empty"], in: "Files")
        XCTAssert(app.buttons["Choose files"].waitForExistence(timeout: 20))
        snap("1-empty")
        app.terminate()

        start(["-samples"], in: "Files")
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
        checkBottom(["Dismiss", "Music", "Files"])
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

        // Picking several files: their buttons get the bottom of the screen for themselves.
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssert(app.buttons["Dismiss"].waitForExistence(timeout: 10))
        app.buttons["More"].firstMatch.tap()
        app.buttons["Select"].firstMatch.tap()
        XCTAssert(app.buttons["Move"].waitForExistence(timeout: 10))
        sleep(1)
        snap("9b-select")
        XCTAssertFalse(app.buttons["Dismiss"].exists, "nothing should cover the buttons")
        checkBottom(["Convert", "Move", "Share", "Delete"])
        app.buttons["Done"].firstMatch.tap()
        XCTAssert(app.buttons["Dismiss"].waitForExistence(timeout: 10), "the result comes back")
    }

    func testLookingInsideAZipAndMoving() throws {
        continueAfterFailure = false
        start(["-samples"], in: "Files")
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

    /// Rows further down only exist once they've been scrolled to.
    @discardableResult private func reach(_ name: String) -> XCUIElement {
        let row = app.buttons[name].firstMatch
        for _ in 0..<5 where !(row.waitForExistence(timeout: 2) && row.isHittable) { app.swipeUp(velocity: .slow) }
        if !(row.exists && row.isHittable) { for _ in 0..<5 where !(row.exists && row.isHittable) { app.swipeDown(velocity: .slow) } }
        XCTAssert(row.exists, "\(name) isn't in the list")
        return row
    }
    /// Holds a file, and chooses something from its menu.
    private func useMenu(_ item: String, of file: String) {
        reach(file).press(forDuration: 1.2)
        let button = app.buttons[item].firstMatch
        XCTAssert(button.waitForExistence(timeout: 10), "\(item) isn't in the menu of \(file)")
        if !button.isHittable { app.swipeUp(velocity: .slow) }
        button.tap()
    }
    private func goBack() { app.navigationBars.buttons.element(boundBy: 0).tap() }

    /// The trash, the private folder and every tool for single files. The camera and Face ID don't exist here.
    func testFileTools() throws {
        continueAfterFailure = false
        start(["-samples", "-tools", "-open-private"], in: "Files")

        // Deleted, and back again.
        useMenu("Delete", of: "Notes.txt")
        XCTAssert(app.staticTexts["It stays in Recently deleted for 30 days."].waitForExistence(timeout: 10))
        sleep(1)
        snap("110-delete")
        app.buttons.matching(NSPredicate(format: "label == 'Delete'")).firstMatch.tap()
        XCTAssert(app.buttons["Notes.txt"].firstMatch.waitToVanish(timeout: 10))
        reach("recently-deleted").tap()
        XCTAssert(app.buttons["restore Notes.txt"].waitForExistence(timeout: 10))
        sleep(1)
        snap("111-recently-deleted")
        app.buttons["restore Notes.txt"].tap()
        XCTAssert(app.buttons["restore Notes.txt"].waitToVanish(timeout: 10))
        goBack()
        reach("Notes.txt")

        useMenu("Info", of: "Photo.jpg")
        XCTAssert(app.navigationBars["Info"].waitForExistence(timeout: 10))
        XCTAssert(app.descendants(matching: .any)["info Picture"].firstMatch.waitForExistence(timeout: 10))
        sleep(1)
        snap("112-info")
        app.navigationBars["Info"].buttons["Done"].tap()
        XCTAssert(app.navigationBars["Info"].waitToVanish(timeout: 10))

        useMenu("Pin to the top", of: "Report.docx")
        app.buttons["More"].firstMatch.tap()
        XCTAssert(app.buttons["Grid"].firstMatch.waitForExistence(timeout: 10))
        app.buttons["Grid"].firstMatch.tap()
        sleep(3)
        snap("113-grid")
        app.buttons["More"].firstMatch.tap()
        XCTAssert(app.buttons["List"].firstMatch.waitForExistence(timeout: 10))
        app.buttons["List"].firstMatch.tap()
        sleep(1)

        useMenu("Edit…", of: "Photo.jpg")
        XCTAssert(app.buttons["Square"].waitForExistence(timeout: 20))
        app.buttons["Square"].tap()
        app.buttons["Rotate"].firstMatch.tap()
        sleep(1)
        let sides = app.staticTexts["edit-size"].label.components(separatedBy: CharacterSet.decimalDigits.inverted).filter { !$0.isEmpty }
        XCTAssert(sides.count == 2 && sides[0] == sides[1], "a square has equal sides: \(sides)")
        snap("114-edit")
        tapLow("edit-save")
        reach("Photo 2.jpg")

        XCTAssert(app.buttons["Clip.mp4"].firstMatch.waitForExistence(timeout: 90), "the sample video should be ready by now")
        useMenu("Cut…", of: "Clip.mp4")
        XCTAssert(app.buttons["cut-play"].waitForExistence(timeout: 60))
        let handle = app.descendants(matching: .any)["cut-handle-End"].firstMatch
        XCTAssert(handle.waitForExistence(timeout: 10))
        let grip = handle.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        grip.press(forDuration: 0.2, thenDragTo: grip.withOffset(CGVector(dx: -140, dy: 0)))
        sleep(2)
        XCTAssertNotEqual(app.staticTexts["cut-End"].label, "0:08.0", "the handle should move with the finger")
        snap("115-cut")
        tapLow("cut-save")
        reach("Clip cut.mp4")

        useMenu("Pages…", of: "Booklet.pdf")
        XCTAssert(app.buttons["page 3"].waitForExistence(timeout: 20))
        app.buttons["page 2"].tap()
        app.buttons["pages-Rotate"].tap()
        sleep(2)
        snap("116-pages")
        app.buttons["pages-Delete"].tap()
        XCTAssert(app.buttons["page 3"].waitToVanish(timeout: 10))
        app.buttons["pages-save"].firstMatch.tap()
        XCTAssert(app.buttons["Save as a copy"].waitForExistence(timeout: 10))
        app.buttons["Save as a copy"].tap()
        reach("Booklet 2.pdf")

        app.buttons["More"].firstMatch.tap()
        XCTAssert(app.buttons["Send to a computer"].waitForExistence(timeout: 10))
        app.buttons["Send to a computer"].tap()
        XCTAssert(app.navigationBars["Send to a computer"].waitForExistence(timeout: 10))
        // A machine without a network has no address to show.
        print("CHECKED address for the computer: \(app.descendants(matching: .any)["desk-address"].firstMatch.waitForExistence(timeout: 10))")
        sleep(1)
        snap("117-send")
        app.navigationBars["Send to a computer"].buttons["Done"].tap()

        useMenu("Move to Private", of: "Budget.csv")
        XCTAssert(app.buttons["Budget.csv"].firstMatch.waitToVanish(timeout: 10))
        reach("private").tap()
        XCTAssert(app.buttons["Budget.csv"].firstMatch.waitForExistence(timeout: 10), "it should be in the private folder now")
        sleep(1)
        snap("118-private")
        // Closed as soon as the app isn't in front.
        XCUIDevice.shared.press(.home)
        sleep(2)
        app.activate()
        XCTAssert(app.tabBars.buttons["Files"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Budget.csv"].firstMatch.waitForExistence(timeout: 3), "nothing private should still be open")
    }
    /// Buttons at the end of a small page inside the screen.
    private func tapLow(_ name: String) {
        let button = app.buttons[name].firstMatch
        XCTAssert(button.waitForExistence(timeout: 10))
        for _ in 0..<4 where !button.isHittable { app.scrollViews.firstMatch.swipeUp(velocity: .slow) }
        button.tap()
    }

    /// The app begins with music. Everything else is one tap away.
    private func start(_ arguments: [String], in tab: String = "Music") {
        app.launchArguments = arguments
        app.launch()
        let music = app.tabBars.buttons["Music"]
        XCTAssert(music.waitForExistence(timeout: 20))
        XCTAssert(music.isSelected, "music comes first")
        if tab != "Music" { app.tabBars.buttons[tab].tap() }
    }

    /// Nothing at the bottom of the screen lies on top of something else.
    private func checkBottom(_ names: [String]) {
        let frames = names.map { app.buttons[$0].firstMatch.frame }, tabs = ["Music", "Files"]
        for (n, one) in frames.enumerated() {
            XCTAssertFalse(one.isEmpty, "\(names[n]) should be there")
            // iOS 27 itself lets the areas of two tabs run into each other a little.
            for (m, two) in frames.enumerated() where m > n && !(tabs.contains(names[n]) && tabs.contains(names[m])) { XCTAssertFalse(one.insetBy(dx: 1, dy: 1).intersects(two), "\(names[n]) and \(names[m]) overlap: \(one) \(two)") }
        }
        let field = app.searchFields.firstMatch
        if field.exists, field.isHittable { for (n, one) in frames.enumerated() { XCTAssertFalse(one.intersects(field.frame), "\(names[n]) covers the search") } }
    }

    /// How often the first tap is lost, and when. A finger doesn't wait for a list to come to rest, and it doesn't always hit the middle.
    func testFirstTaps() throws {
        continueAfterFailure = true
        executionTimeAllowance = 15 * 60
        var lost: [String] = []
        for letters in ["", "UICTContentSizeCategoryAccessibilityL"] {
            start(["-samples"] + (letters.isEmpty ? [] : ["-UIPreferredContentSizeCategoryName", letters]), in: "Files")
            let zip = app.buttons["Holiday.zip"].firstMatch, open = app.buttons["Extract"].firstMatch, size = letters.isEmpty ? "normal letters" : "big letters"
            XCTAssert(zip.waitForExistence(timeout: 20))
            sleep(3)
            func check(_ what: String, wait: Double, at place: CGVector = CGVector(dx: 0.5, dy: 0.5), before: () -> Void = {}) {
                before()
                usleep(UInt32(wait * 1_000_000))
                guard isInSight(zip) else { print("CHECKED first tap, \(size), \(what), \(wait) s: not in sight"); return }
                let frame = zip.frame
                zip.coordinate(withNormalizedOffset: place).tap()
                let works = open.waitForExistence(timeout: 5)
                print("CHECKED first tap, \(size), \(what), \(wait) s: \(works ? "opened" : "LOST"), \(frame) -> \(works ? .zero : zip.frame)")
                if !works { lost.append("\(size), \(what), \(wait) s"); snap("120-lost-\(lost.count)"); if open.exists == false { zip.tap(); _ = open.waitForExistence(timeout: 5) } }
                if open.exists { app.navigationBars.buttons.element(boundBy: 0).tap(); _ = zip.waitForExistence(timeout: 5) }
            }
            check("at rest", wait: 1)
            for wait in [0, 0.5, 1.5] { check("after coming back", wait: wait) }
            for (name, place) in [("left edge", CGVector(dx: 0.055, dy: 0.5)), ("right edge", CGVector(dx: 0.945, dy: 0.5)), ("upper edge", CGVector(dx: 0.5, dy: 0.12)), ("lower edge", CGVector(dx: 0.5, dy: 0.88))] { check(name, wait: 1, at: place) }
            for wait in [0, 0.5, 1, 2, 4] { check("after pulling down", wait: wait) { app.swipeDown() } }
            for wait in [0, 0.5, 1, 2] { check("after going down and up", wait: wait) { app.swipeUp(); app.swipeDown() } }
            for wait in [0.0, 1.0] { check("after many swipes", wait: wait) { for _ in 0..<5 { app.swipeUp() }; for _ in 0..<7 where !isInSight(zip) { app.swipeDown() } } }
            app.terminate()
        }
        print("CHECKED first taps: \(lost.count) lost: \(lost.joined(separator: "; "))")
        XCTAssert(lost.isEmpty, "\(lost.count) first taps were lost: \(lost.joined(separator: "; "))")
    }

    /// Not under the bar at the top: for the system a line that lies there can be touched, but the bar gets the finger.
    private func isInSight(_ line: XCUIElement) -> Bool {
        guard line.exists, line.isHittable else { return false }
        let bar = app.navigationBars.firstMatch
        return line.frame.minY >= (bar.exists ? bar.frame.maxY : 60) - 1
    }

    /// The last line of a long list has to come out above the small player, not under it.
    private func checkEnd(_ what: String) {
        for _ in 0..<5 { app.swipeUp() }
        sleep(1)
        let bar = app.buttons["mini-player"].frame, lines = app.collectionViews.firstMatch.cells.allElementsBoundByIndex.map(\.frame)
        XCTAssertFalse(lines.isEmpty, "\(what) should have lines")
        if let last = lines.map(\.maxY).max() { XCTAssertLessThanOrEqual(last, bar.minY + 1, "the end of \(what) is covered") }
    }

    /// Very large letters, and the phone lying on its side: everything can still be reached.
    func testBigLettersAndLyingDown() throws {
        continueAfterFailure = false
        start(["-samples", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityL"])
        XCTAssert(app.buttons["music-search"].waitForExistence(timeout: 20))
        app.buttons["Library"].firstMatch.tap()
        let mine = app.buttons["library-On this iPhone"]
        XCTAssert(mine.waitForExistence(timeout: 10))
        for _ in 0..<4 where !mine.isHittable { app.swipeUp() }
        mine.tap()
        XCTAssert(app.buttons["tune-Harbour"].waitForExistence(timeout: 20))
        app.buttons["tune-Harbour"].tap()
        XCTAssert(app.buttons["mini-player"].waitForExistence(timeout: 20))
        // The library is longer than the screen. Its last words come out above the small player too.
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssert(app.buttons["library-Saved"].waitForExistence(timeout: 10))
        for _ in 0..<5 { app.swipeUp() }
        sleep(1)
        snap("69-big-library")
        let words = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Make a playlist'")).firstMatch
        XCTAssert(words.exists)
        XCTAssertLessThanOrEqual(words.frame.maxY, app.buttons["mini-player"].frame.minY + 1, "the end of the library is covered")
        app.tabBars.buttons["Files"].tap()
        XCTAssert(app.buttons["Projects"].firstMatch.waitForExistence(timeout: 10))
        checkEnd("the files")
        snap("70-big-files")
        let zip = app.buttons["Holiday.zip"].firstMatch
        for _ in 0..<7 where !isInSight(zip) { app.swipeDown() }
        // A list that still moves only stops when it's touched.
        sleep(2)
        zip.tap()
        if !app.buttons["Extract"].waitForExistence(timeout: 10) {
            print("CHECKED big letters: the first tap on Holiday.zip did nothing. Its place: \(zip.frame), can be touched: \(zip.isHittable), others with its name: \(app.buttons.matching(identifier: "Holiday.zip").allElementsBoundByIndex.compactMap { try? $0.snapshot().frame })")
            snap("70b-big-files-tapped")
            zip.tap()
            print("CHECKED big letters: the second tap worked: \(app.buttons["Extract"].waitForExistence(timeout: 10))")
            XCTFail("the first tap should open the archive")
        }
        checkEnd("the archive")
        snap("71-big-archive")
        app.buttons["mini-player"].tap()
        XCTAssert(app.buttons["now-toggle"].waitForExistence(timeout: 10))
        sleep(2)
        snap("72-big-player")
        let controls = ["like", "now-more", "now-previous", "now-toggle", "now-next", "now-queue"]
        checkBottom(controls)
        XCUIDevice.shared.orientation = .landscapeLeft
        sleep(3)
        snap("73-lying-player")
        checkBottom(controls)
        app.terminate()

        // Turned after the start, like a person does it. An app that starts on its side can get the test's fingers in the wrong places.
        XCUIDevice.shared.orientation = .portrait
        app.launchArguments = ["-empty"]
        app.launch()
        app.tabBars.buttons["Files"].firstMatch.tap()
        let link = app.buttons["empty-link"].firstMatch
        XCTAssert(link.waitForExistence(timeout: 20))
        XCUIDevice.shared.orientation = .landscapeLeft
        sleep(3)
        print("CHECKED lying down: the app is \(app.frame), the button at \(link.frame)")
        for _ in 0..<4 where !link.isHittable {
            // Beside the tabs and the buttons.
            let from = app.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: 0.75))
            from.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: 0.25)))
            print("CHECKED lying down: after a finger up, the button is at \(link.frame)")
        }
        // After turning, the finger of the test can still be upright: then up is to the side.
        for _ in 0..<2 where !link.isHittable { app.swipeLeft(); print("CHECKED lying down: a finger to the left, reached: \(link.isHittable)") }
        for _ in 0..<2 where !link.isHittable { app.swipeRight(); print("CHECKED lying down: a finger to the right, reached: \(link.isHittable)") }
        sleep(1)
        snap("74-lying-empty")
        XCTAssert(link.isHittable, "the last button can be reached")
    }

    private func find(_ link: String) {
        let field = app.textFields["link"]
        XCTAssert(field.waitForExistence(timeout: 10))
        field.tap()
        field.typeText(link + "\n")
    }

    func testDownloadingFromLinks() throws {
        continueAfterFailure = false
        start(["-empty"], in: "Files")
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

extension ScreenTests {
    /// The user's own songs: works without the internet.
    func testMusic() throws {
        continueAfterFailure = false
        start(["-samples"])
        XCTAssert(app.buttons["music-search"].waitForExistence(timeout: 20))
        app.buttons["Library"].firstMatch.tap()
        XCTAssert(app.buttons["library-On this iPhone"].waitForExistence(timeout: 10))
        sleep(1)
        snap("30-library")
        app.buttons["library-On this iPhone"].tap()
        XCTAssert(app.buttons["tune-Harbour"].waitForExistence(timeout: 20), "songs from the Files tab should be listed")
        app.buttons["tune-Harbour"].tap()
        XCTAssert(app.buttons["mini-player"].waitForExistence(timeout: 20))
        sleep(2)
        snap("31-own-songs")
        app.buttons["mini-player"].tap()
        XCTAssert(app.buttons["now-toggle"].waitForExistence(timeout: 10))
        sleep(2)
        snap("32-now-playing")
        app.buttons["like"].tap()
        app.buttons["now-queue"].tap()
        sleep(1)
        snap("33-queue")
        app.buttons["now-more"].tap()
        XCTAssert(app.buttons["Equalizer"].waitForExistence(timeout: 10))
        snap("34-song-menu")
        app.buttons["Equalizer"].tap()
        XCTAssert(app.switches["equalizer"].firstMatch.waitForExistence(timeout: 10))
        app.buttons["Bass boost"].tap()
        sleep(1)
        snap("35-equalizer")
        app.buttons["Done"].firstMatch.tap()
        app.buttons["now-more"].tap()
        XCTAssert(app.buttons["Add to playlist…"].waitForExistence(timeout: 10))
        app.buttons["Add to playlist…"].tap()
        XCTAssert(app.buttons["New playlist"].waitForExistence(timeout: 10))
        app.buttons["New playlist"].tap()
        XCTAssert(app.alerts.textFields.firstMatch.waitForExistence(timeout: 10))
        // Since iOS 27 the field waits to be touched.
        app.alerts.textFields.firstMatch.tap()
        app.alerts.textFields.firstMatch.typeText("Evening")
        app.alerts.buttons["Create"].tap()
        sleep(2)
        app.buttons["now-close"].tap()
        XCTAssert(app.buttons["mini-player"].waitForExistence(timeout: 10))
        // A swipe skips, and that's all it does.
        sleep(1)
        app.buttons["mini-player"].swipeLeft()
        sleep(2)
        XCTAssertFalse(app.buttons["now-close"].exists, "a swipe on the small player shouldn't open the big one")
        XCTAssertFalse(app.buttons["mini-player"].label.contains("Harbour"), "a swipe to the left should skip")
        app.navigationBars.buttons.element(boundBy: 0).tap()
        let list = app.buttons["playlist-Evening"]
        XCTAssert(list.waitForExistence(timeout: 10), "the new playlist should be in the library")
        for _ in 0..<3 where list.frame.maxY > app.buttons["mini-player"].frame.minY { app.swipeUp(velocity: .slow) }
        sleep(1)
        list.tap()
        XCTAssert(app.buttons["play-all"].waitForExistence(timeout: 10))
        sleep(1)
        snap("36-playlist")
        app.tabBars.buttons["Files"].tap()
        XCTAssert(app.buttons["Songs"].firstMatch.waitForExistence(timeout: 10))
        XCTAssert(app.buttons["mini-player"].exists, "the music goes on in the Files tab")
        snap("37-files-with-player")
    }

    /// Looking back, picking songs, taking something back, lines as a picture, details, a part again and again, and the queue as a playlist.
    func testMusicTools() throws {
        continueAfterFailure = false
        start(["-samples", "-history", "-monday"])
        XCTAssert(app.buttons["replay-card"].waitForExistence(timeout: 20), "on Mondays there's last week to look back at")
        sleep(1)
        snap("100-replay-card")
        app.buttons["replay-card"].tap()
        XCTAssert(app.buttons["replay-share"].waitForExistence(timeout: 10))
        XCTAssert(app.buttons["replay-all-Songs"].waitForExistence(timeout: 10), "more than five songs were heard")
        sleep(1)
        snap("101-replay")
        app.buttons["replay-share"].tap()
        XCTAssert(app.images["replay-picture"].waitForExistence(timeout: 20))
        sleep(1)
        snap("102-replay-picture")
        app.navigationBars.buttons["Close"].firstMatch.tap()
        sleep(1)
        app.navigationBars.buttons.element(boundBy: 0).tap()

        app.buttons["Library"].firstMatch.tap()
        XCTAssert(app.buttons["library-Replay"].waitForExistence(timeout: 10))
        app.buttons["library-On this iPhone"].tap()
        XCTAssert(app.buttons["tune-Harbour"].waitForExistence(timeout: 20))
        choose("Select songs")
        XCTAssert(app.buttons["pick-Harbour"].waitForExistence(timeout: 10))
        app.buttons["pick-Harbour"].tap()
        app.buttons["Select all"].tap()
        XCTAssert(app.buttons["Select none"].waitForExistence(timeout: 5), "all of them are picked now")
        sleep(1)
        snap("103-picking")
        app.buttons["picked-playlist"].tap()
        XCTAssert(app.buttons["New playlist"].waitForExistence(timeout: 10))
        app.buttons["New playlist"].tap()
        XCTAssert(app.alerts.textFields.firstMatch.waitForExistence(timeout: 10))
        app.alerts.textFields.firstMatch.tap()
        app.alerts.textFields.firstMatch.typeText("Evening")
        app.alerts.buttons["Create"].tap()
        sleep(2)
        XCTAssertFalse(app.buttons["pick-Harbour"].exists, "the picking is over")
        app.navigationBars.buttons.element(boundBy: 0).tap()

        let list = app.buttons["playlist-Evening"], song = app.buttons["tune-Harbour"]
        XCTAssert(list.waitForExistence(timeout: 10))
        for _ in 0..<3 where !list.isHittable { app.swipeUp(velocity: .slow) }
        list.tap()
        XCTAssert(song.waitForExistence(timeout: 10))
        sleep(1)
        choose("Select songs", picture: "104-playlist-menu")
        XCTAssert(app.buttons["pick-Harbour"].waitForExistence(timeout: 10))
        for _ in 0..<3 where app.buttons["pick-Harbour"].frame.maxY > app.buttons["picked-remove"].frame.minY - 30 { app.swipeUp(velocity: .slow) }
        app.buttons["pick-Harbour"].tap()
        app.buttons["picked-remove"].tap()
        XCTAssert(app.buttons["undo"].waitForExistence(timeout: 5))
        sleep(1)
        XCTAssertFalse(song.exists, "it was taken out")
        snap("105-undo")
        app.buttons["undo"].tap()
        XCTAssert(song.waitForExistence(timeout: 5), "and it came back")
        sleep(1)

        song.tap()
        XCTAssert(app.buttons["mini-player"].waitForExistence(timeout: 20))
        sleep(1)
        app.buttons["mini-player"].tap()
        XCTAssert(app.buttons["now-toggle"].waitForExistence(timeout: 10))
        sleep(1)
        // Paused, so that the lines stay where they are.
        app.buttons["now-toggle"].tap()
        app.buttons["now-lyrics"].tap()
        let line = app.buttons["Over water, soft and slow"]
        XCTAssert(line.waitForExistence(timeout: 10))
        sleep(1)
        line.press(forDuration: 1.2)
        XCTAssert(app.images["lyrics-picture"].waitForExistence(timeout: 20), "holding a line opens the card")
        app.buttons["line-Every window holds a fire"].tap()
        sleep(1)
        snap("106-lyrics-card")
        app.navigationBars.buttons["Close"].firstMatch.tap()
        sleep(1)
        app.buttons["now-lyrics"].tap()
        sleep(1)

        app.buttons["now-more"].tap()
        XCTAssert(app.buttons["Song details"].waitForExistence(timeout: 10))
        app.buttons["Song details"].tap()
        XCTAssert(app.descendants(matching: .any)["detail-From"].firstMatch.waitForExistence(timeout: 10))
        sleep(4)
        snap("107-song-details")
        app.navigationBars.buttons["Done"].firstMatch.tap()
        sleep(1)

        app.buttons["now-toggle"].tap()
        app.buttons["now-more"].tap()
        XCTAssert(app.buttons["Song details"].waitForExistence(timeout: 10))
        // The menu is longer than the screen is high. On a busy Mac a swipe over it sometimes counts as a tap, and then the details are open: they're closed, and it's tried again.
        for turn in 0..<8 where !app.buttons["Repeat a part"].exists {
            if app.descendants(matching: .any)["detail-From"].firstMatch.exists { app.navigationBars.buttons["Done"].firstMatch.tap(); sleep(1) }
            if !app.buttons["Song details"].exists { app.buttons["now-more"].tap(); sleep(1) }
            guard app.buttons["Song details"].exists, !app.buttons["Repeat a part"].exists else { continue }
            if turn % 4 < 2 { app.buttons["Song details"].swipeDown(velocity: .fast) } else { app.buttons["Song details"].swipeUp(velocity: .fast) }
            sleep(1)
        }
        XCTAssert(app.buttons["Repeat a part"].waitForExistence(timeout: 10))
        app.buttons["Repeat a part"].tap()
        XCTAssert(app.buttons["Begin here"].waitForExistence(timeout: 10))
        app.buttons["Begin here"].tap()
        XCTAssert(app.buttons["loop"].waitForExistence(timeout: 5))
        sleep(4)
        app.buttons["loop"].tap()
        sleep(1)
        snap("108-repeating-a-part")
        XCTAssertEqual(app.buttons["loop"].label, "Stop repeating the part")
        app.buttons["loop"].tap()

        app.buttons["now-queue"].tap()
        // iOS 27 doesn't always call a menu a button.
        let save = app.descendants(matching: .any).matching(NSPredicate(format: "identifier == 'queue-save' OR label == 'Save the queue as a playlist'")).firstMatch
        if !save.waitForExistence(timeout: 10) { for start in 0..<4 { print("CHECKED tree queue: " + app.debugDescription.dropFirst(start * 900).prefix(900).replacingOccurrences(of: "\n", with: " | ")) } }
        XCTAssert(save.exists, "the queue can be saved")
        // The queue has to have come to rest first.
        sleep(2)
        save.tap()
        if !app.buttons["Save as a new playlist…"].waitForExistence(timeout: 6) { print("CHECKED the queue's menu didn't open at first"); snap("108b-queue-menu"); save.tap() }
        XCTAssert(app.buttons["Save as a new playlist…"].waitForExistence(timeout: 10))
        app.buttons["Save as a new playlist…"].tap()
        XCTAssert(app.alerts.buttons["Save"].waitForExistence(timeout: 10))
        app.alerts.buttons["Save"].tap()
        sleep(1)
        snap("109-queue-saved")
        app.buttons["now-close"].tap()
    }

    /// Something from the menu at the top.
    private func choose(_ name: String, picture: String? = nil) {
        app.navigationBars.buttons["More"].firstMatch.tap()
        XCTAssert(app.buttons[name].waitForExistence(timeout: 10))
        if let picture { sleep(1); snap(picture) }
        app.buttons[name].tap()
    }

    /// The real services. When one of them is down or turns this computer away, that's not the app's fault.
    func testMusicFromTheInternet() throws {
        continueAfterFailure = true
        start(["-empty"])
        guard app.staticTexts["Charts"].waitForExistence(timeout: 90) || app.buttons["See all"].firstMatch.exists else { snap("40-home"); throw XCTSkip("the front page didn't come") }
        sleep(6)
        snap("40-home")
        app.buttons["music-search"].tap()
        let field = app.textFields["music-field"]
        XCTAssert(field.waitForExistence(timeout: 10))
        sleep(1)
        field.tap()
        field.typeText("daft pu")
        sleep(4)
        snap("41-suggestions")
        field.typeText("nk\n")
        guard app.staticTexts["Songs"].waitForExistence(timeout: 60) else { snap("42-results"); throw XCTSkip("no search results") }
        sleep(4)
        snap("42-results")
        let artist = app.buttons.matching(NSPredicate(format: "identifier IN {'tune-Daft Punk', 'card-Daft Punk'}")).firstMatch
        if artist.waitForExistence(timeout: 5) {
            film("pages")
            artist.tap()
            sleep(4)  // A slow Mac can't draw the page and answer questions about it at the same time.
            _ = app.buttons["play-all"].waitForExistence(timeout: 60)
            sleep(5)
            snap("43-artist")
            app.swipeUp()
            sleep(2)
            let album = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'card-'")).firstMatch
            if album.exists, album.isHittable {
                album.tap()
                _ = app.buttons["play-all"].waitForExistence(timeout: 60)
                sleep(4)
                snap("44-album")
                app.navigationBars.buttons.element(boundBy: 0).tap()
                sleep(2)
            }
            app.navigationBars.buttons.element(boundBy: 0).tap()
            XCTAssert(artist.waitForExistence(timeout: 3), "coming back, the results should still be there")
            sleep(2)
            film(nil)
        }
        let chip = app.buttons["filter-soundcloud"], first = app.buttons["filter-songs"]
        XCTAssert(first.waitForExistence(timeout: 10))
        // Asking whether something outside the screen can be tapped counts as a failure, so look at where it is.
        let screen = app.windows.firstMatch.frame, row = first.frame.midY
        for _ in 0..<5 where !chip.exists || chip.frame.maxX > screen.width {
            let from = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: screen.width * 0.8, dy: row))
            from.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: screen.width * 0.2, dy: row)))
            sleep(1)
        }
        chip.tap()
        let song = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'tune-'")).firstMatch
        guard song.waitForExistence(timeout: 60) else { throw XCTSkip("SoundCloud didn't answer") }
        sleep(3)
        snap("45-soundcloud")
        song.tap()
        XCTAssert(app.buttons["mini-player"].waitForExistence(timeout: 20))
        app.buttons["mini-player"].tap()
        let plays = app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'kbps' OR label CONTAINS 'lossless'")).firstMatch.waitForExistence(timeout: 60)
        sleep(3)
        snap("46-streaming")
        if !plays { throw XCTSkip("SoundCloud didn't let this computer play") }
        app.buttons["now-lyrics"].tap()
        sleep(6)
        snap("47-lyrics")
    }
}

extension ScreenTests {
    /// Asks the script around the tests to film the screen, until it's asked to stop.
    private func film(_ name: String?) {
        guard let folder = ProcessInfo.processInfo.environment["RESULTS"] else { return }
        let wish = URL(fileURLWithPath: folder).appendingPathComponent("film")
        guard let name else {
            try? FileManager.default.removeItem(at: wish)
            usleep(1_800_000)
            return
        }
        try? Data(name.utf8).write(to: wish)
        let rolling = URL(fileURLWithPath: folder).appendingPathComponent("filming").path, began = Date()
        while !FileManager.default.fileExists(atPath: rolling), Date().timeIntervalSince(began) < 60 { usleep(200_000) }
        print("CHECKED the camera for \(name): \(FileManager.default.fileExists(atPath: rolling) ? "rolling" : "not rolling") after \(Date().timeIntervalSince(began)) s")
        sleep(1)
    }

    /// The small player opens wherever it's touched, on its cover and its edges too, and when the thumb slips a little.
    func testSmallPlayer() throws {
        start(["-samples"])
        XCTAssert(app.buttons["music-search"].waitForExistence(timeout: 20))
        app.buttons["Library"].firstMatch.tap()
        XCTAssert(app.buttons["library-On this iPhone"].waitForExistence(timeout: 10))
        app.buttons["library-On this iPhone"].tap()
        XCTAssert(app.buttons["tune-Harbour"].waitForExistence(timeout: 20))
        app.buttons["tune-Harbour"].tap()
        let mini = app.buttons["mini-player"]
        XCTAssert(mini.waitForExistence(timeout: 20))
        sleep(2)
        let place = mini.frame
        var lost: [String] = [], all = 0
        // Where, and how far the thumb slips.
        let middle = place.height / 2
        let touches: [(CGFloat, CGFloat, CGFloat, CGFloat)] = [
            (30, middle, 0, 0), (16, middle, 0, 0), (30, 9, 0, 0), (30, place.height - 9, 0, 0), (90, 7, 0, 0), (90, place.height - 7, 0, 0), (place.width * 0.55, middle, 0, 0),
            (30, middle, 8, 3), (90, middle, 13, 4), (90, middle, -14, 2), (120, middle, 3, -14), (120, middle, 2, 13), (60, middle, 11, 11),
        ]
        for (x, y, right, down) in touches {
            let from = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: place.minX + x, dy: place.minY + y))
            if right == 0, down == 0 { from.tap() } else { from.press(forDuration: 0.04, thenDragTo: from.withOffset(CGVector(dx: right, dy: down)), withVelocity: .fast, thenHoldForDuration: 0) }
            all += 1
            let opened = app.buttons["now-toggle"].waitForExistence(timeout: 4)
            print("CHECKED small player at \(Int(x)),\(Int(y)), slipped by \(Int(right)),\(Int(down)): \(opened ? "opened" : "LOST")")
            if !opened { lost.append("\(Int(x)),\(Int(y)) + \(Int(right)),\(Int(down))"); continue }
            sleep(1)
            app.buttons["now-close"].tap()
            XCTAssert(mini.waitForExistence(timeout: 10), "the player closes")
            sleep(1)
        }
        print("CHECKED small player: \(lost.count) of \(all) lost: \(lost)")
        XCTAssert(lost.isEmpty, "the small player didn't answer: \(lost)")
    }

    /// Beside the lyrics the buttons go away after five seconds. Whoever touches one while it fades means that button; later a touch only brings them back.
    func testFadingButtons() throws {
        continueAfterFailure = false
        start(["-samples", "-fade-seconds", "12"])
        XCTAssert(app.buttons["music-search"].waitForExistence(timeout: 20))
        app.buttons["Library"].firstMatch.tap()
        XCTAssert(app.buttons["library-On this iPhone"].waitForExistence(timeout: 10))
        app.buttons["library-On this iPhone"].tap()
        XCTAssert(app.buttons["tune-Harbour"].waitForExistence(timeout: 20))
        app.buttons["tune-Harbour"].tap()
        XCTAssert(app.buttons["mini-player"].waitForExistence(timeout: 20))
        sleep(1)
        app.buttons["mini-player"].tap()
        XCTAssert(app.buttons["now-lyrics"].waitForExistence(timeout: 10))
        sleep(1)
        let origin = app.coordinate(withNormalizedOffset: .zero)
        func center(_ name: String) -> XCUICoordinate { let place = app.buttons[name].frame; return origin.withOffset(CGVector(dx: place.midX, dy: place.midY)) }
        let queue = center("now-queue"), lyrics = center("now-lyrics")
        var opened: [Double: Bool] = [:]
        for wait in [0.3, 6.5, 8, 21] {
            // The five seconds begin when the lyrics come. A touch on a line wouldn't do: it only winds the song.
            if app.buttons["now-lyrics"].isSelected { lyrics.tap(); sleep(1) }
            XCTAssertFalse(app.buttons["now-lyrics"].isSelected)
            lyrics.tap()
            let began = Date()
            usleep(UInt32(wait * 1_000_000))
            queue.tap()
            let took = Date().timeIntervalSince(began)
            sleep(1)
            let isQueue = app.buttons["now-queue"].exists && app.buttons["now-queue"].isSelected
            opened[wait] = isQueue
            print("CHECKED fading buttons: touched between \(wait) and \(String(format: "%.1f", took)) s: \(isQueue ? "the queue opened" : app.buttons["now-queue"].exists ? "the buttons came back" : "NOTHING")")
            XCTAssert(app.buttons["now-queue"].exists, "after a touch the buttons are there")
        }
        XCTAssertEqual(opened[0.3], true, "the queue opens")
        XCTAssertEqual(opened[6.5], true, "while they fade")
        XCTAssertEqual(opened[8], true, "while they fade")
        XCTAssertEqual(opened[21], false, "a touch on nothing only brings the buttons back")
    }

    /// Everything that moves, one after the other.
    func testMotion() throws {
        continueAfterFailure = false
        start(["-samples"])
        XCTAssert(app.buttons["music-search"].waitForExistence(timeout: 20))
        app.buttons["Library"].firstMatch.tap()
        XCTAssert(app.buttons["library-On this iPhone"].waitForExistence(timeout: 10))
        app.buttons["library-On this iPhone"].tap()
        XCTAssert(app.buttons["tune-Harbour"].waitForExistence(timeout: 20))
        film("motion")
        step("start a song")
        app.buttons["tune-Harbour"].tap()
        let mini = app.buttons["mini-player"]
        XCTAssert(mini.waitForExistence(timeout: 20))
        sleep(1)
        snap("70-mini")
        // Into the queue: the cover flies into the small player.
        step("fly to the queue")
        app.buttons["More about Night Train"].tap()
        XCTAssert(app.buttons["Add to queue"].waitForExistence(timeout: 10))
        app.buttons["Add to queue"].tap()
        usleep(250_000)
        snap("70b-flying")
        sleep(2)
        step("open the player")
        mini.tap()
        XCTAssert(app.buttons["now-toggle"].waitForExistence(timeout: 10))
        sleep(2)
        snap("71-player")
        let cover = app.coordinate(withNormalizedOffset: CGVector(dx: 0.36, dy: 0.32)), middle = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.345))
        step("ripple")
        cover.tap()
        usleep(150_000)
        snap("71b-ripple")
        sleep(1)
        step("hearts")
        cover.doubleTap()
        usleep(120_000)
        snap("71c-hearts")
        sleep(2)
        XCTAssertEqual(app.buttons["like"].label, "Remove from liked", "two taps on the cover like the song")
        app.buttons["now-toggle"].tap()
        sleep(1)
        snap("72-paused")
        app.buttons["now-toggle"].tap()
        sleep(1)
        step("next song")
        app.buttons["now-next"].tap()
        usleep(200_000)
        snap("73-melting")
        sleep(3)
        snap("73b-next-song")
        // Held, the cover turns into a record, and a finger turns the record.
        step("record")
        cover.press(forDuration: 0.8)
        sleep(3)
        snap("73c-record")
        step("scratch")
        let position = app.descendants(matching: .any)["position"].firstMatch, before = position.value as? String ?? ""
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.345)).press(forDuration: 0.1, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.45, dy: 0.46)), withVelocity: 300, thenHoldForDuration: 0.3)
        sleep(1)
        print("CHECKED scratching: \(before) -> \(position.value as? String ?? "")")
        XCTAssert(app.buttons["now-toggle"].isHittable, "turning the record shouldn't close the player")
        middle.press(forDuration: 0.8)
        sleep(2)
        // The bar grows into the song's own waveform under the finger.
        step("scrub")
        position.press(forDuration: 0.8)
        let from = position.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: 0.5)), to = position.coordinate(withNormalizedOffset: CGVector(dx: 0.7, dy: 0.5))
        from.press(forDuration: 0.4, thenDragTo: to, withVelocity: 200, thenHoldForDuration: 0.8)
        sleep(1)
        step("previous song")
        // Once for the beginning of this song, and again for the one before, which has lyrics.
        app.buttons["now-previous"].doubleTap()
        sleep(2)
        // A busy Mac may make one of two quick touches.
        for _ in 0..<3 where app.buttons["like"].label != "Remove from liked" { print("CHECKED previous: one of two touches arrived"); app.buttons["now-previous"].tap(); sleep(1) }
        XCTAssertEqual(app.buttons["like"].label, "Remove from liked", "back at the song that was liked")
        step("lyrics")
        app.buttons["now-lyrics"].tap()
        sleep(3)
        snap("74-lyrics")
        XCTAssertFalse(app.staticTexts["No lyrics were found for this one."].exists, "the first song has lyrics")
        app.buttons["sing"].tap()
        sleep(1)
        snap("74b-sing")
        app.buttons["sing"].tap()
        sleep(7)
        snap("75-lyrics-alone")
        XCTAssert(app.buttons["now-wake"].waitForExistence(timeout: 10), "the controls should step aside")
        // They only stay for a moment, and this computer isn't always quick enough.
        let queue = app.buttons["now-queue"], height = app.windows.firstMatch.frame.height
        for _ in 0..<5 where !queue.isSelected {
            if app.buttons["now-wake"].exists { app.buttons["now-wake"].tap() }
            usleep(700_000)
            if queue.exists, queue.frame.maxY < height { queue.tap() }
            usleep(700_000)
        }
        step("queue")
        sleep(2)
        snap("76-queue")
        app.buttons["now-queue"].tap()
        sleep(1)
        // Music to feel: the button sends out rings with the bass.
        step("haptics")
        app.buttons["now-haptics"].tap()
        sleep(2)
        XCTAssert(app.buttons["now-haptics"].isSelected)
        snap("76b-haptics")
        // Pulled down slowly, held, and let go.
        step("pull down")
        let top = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3)), low = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.62))
        top.press(forDuration: 0.05, thenDragTo: low, withVelocity: 500, thenHoldForDuration: 0.6)
        XCTAssert(app.tabBars.buttons["Files"].waitForExistence(timeout: 10), "pulling should close the player")
        sleep(1)
        snap("77-closed")
        film(nil)
        step("-")
        // Pulled only a little, it springs back.
        mini.tap()
        XCTAssert(app.buttons["now-toggle"].waitForExistence(timeout: 10))
        sleep(1)
        top.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.36)), withVelocity: 200, thenHoldForDuration: 0.4)
        sleep(1)
        XCTAssert(app.buttons["now-toggle"].isHittable, "a small pull shouldn't close it")
        app.buttons["now-close"].tap()
        XCTAssert(app.tabBars.buttons["Files"].waitForExistence(timeout: 10))
    }

    /// Everything that's drawn over the whole app: the opening, the wave, records that roll, and dust. The film shows whether it's beautiful.
    func testMagic() throws {
        continueAfterFailure = false
        // Once before, so that the film doesn't show how long the first start takes.
        start(["-samples", "-tools"])
        XCTAssert(app.buttons["music-search"].waitForExistence(timeout: 20))
        film("magic")
        step("open the app")
        app.terminate()
        sleep(1)
        start(["-samples", "-tools"])
        sleep(2)
        app.buttons["Library"].firstMatch.tap()
        XCTAssert(app.buttons["library-On this iPhone"].waitForExistence(timeout: 10))
        app.buttons["library-On this iPhone"].tap()
        let song = app.buttons["tune-Harbour"]
        XCTAssert(song.waitForExistence(timeout: 20))
        song.tap()
        let mini = app.buttons["mini-player"], toggle = app.buttons["now-toggle"]
        XCTAssert(mini.waitForExistence(timeout: 20))
        sleep(1)
        mini.tap()
        XCTAssert(toggle.waitForExistence(timeout: 10))
        sleep(2)
        step("wave")
        toggle.tap()
        sleep(1)
        toggle.tap()
        usleep(250_000)
        snap("120-wave")
        sleep(2)
        step("into a record")
        let record = app.buttons["Turn it into a record"].firstMatch
        XCTAssert(record.isHittable, "the record has its own button")
        record.tap()
        sleep(3)
        snap("121-record")
        XCTAssert(app.buttons["Show the cover"].firstMatch.exists)
        step("wave from the needle")
        toggle.tap()
        sleep(1)
        toggle.tap()
        sleep(3)
        step("next record")
        app.buttons["now-next"].tap()
        usleep(250_000)
        snap("122-next-record")
        sleep(4)
        snap("123-next-record")
        step("heart")
        app.buttons["like"].tap()
        sleep(2)
        app.buttons["Show the cover"].firstMatch.tap()
        sleep(2)
        app.buttons["now-close"].tap()
        XCTAssert(app.tabBars.buttons["Files"].waitForExistence(timeout: 10))
        sleep(1)
        app.tabBars.buttons["Files"].tap()
        step("dust")
        useMenu("Delete", of: "Notes.txt")
        XCTAssert(app.staticTexts["It stays in Recently deleted for 30 days."].waitForExistence(timeout: 10))
        sleep(1)
        app.buttons.matching(NSPredicate(format: "label == 'Delete'")).firstMatch.tap()
        XCTAssert(app.buttons["Notes.txt"].firstMatch.waitToVanish(timeout: 10))
        sleep(2)
        snap("124-after-the-dust")
        reach("recently-deleted").tap()
        XCTAssert(app.buttons["Empty"].waitForExistence(timeout: 10))
        sleep(1)
        app.buttons["Empty"].tap()
        let sure = app.buttons.matching(NSPredicate(format: "label == 'Delete for good'")).firstMatch
        XCTAssert(sure.waitForExistence(timeout: 10))
        sleep(1)
        sure.tap()
        XCTAssert(app.buttons["restore Notes.txt"].waitToVanish(timeout: 10))
        sleep(2)
        film(nil)
        step("-")
    }

    /// Playlists from other apps: choosing them, bringing them over, and the songs being found.
    func testTransfer() throws {
        continueAfterFailure = false
        start(["-samples", "-music-part", "library"])
        XCTAssert(app.buttons["transfer"].waitForExistence(timeout: 20))
        app.buttons["transfer"].tap()
        XCTAssert(app.buttons["transfer-apple"].waitForExistence(timeout: 10))
        sleep(1)
        snap("80-transfer")
        app.buttons["transfer-spotify"].tap()
        XCTAssert(app.buttons["spotify-file"].waitForExistence(timeout: 5))
        sleep(1)
        snap("81-spotify")
        app.buttons["transfer-spotify"].tap()
        sleep(1)
        app.buttons["transfer-apple"].tap()
        XCTAssert(app.buttons["choose-Gym"].waitForExistence(timeout: 20))
        sleep(1)
        snap("82-choose")
        XCTAssert(app.buttons["transfer-go"].label.contains("19"), app.buttons["transfer-go"].label)
        app.buttons["transfer-go"].tap()
        XCTAssert(app.buttons["transfer-apple"].waitForExistence(timeout: 10))
        sleep(2)
        snap("83-finding")
        app.navigationBars.buttons.element(boundBy: 0).tap()
        let gym = app.buttons["playlist-Gym"]
        for _ in 0..<4 where !gym.isHittable { app.swipeUp() }
        sleep(10)
        snap("84-library")
        gym.tap()
        XCTAssert(app.buttons["play-all"].waitForExistence(timeout: 10))
        sleep(3)
        snap("85-playlist")
    }

    func testOffline() throws {
        continueAfterFailure = false
        start(["-samples", "-offline-mode", "YES"])
        XCTAssert(app.buttons["offline-shuffle"].waitForExistence(timeout: 20), "the user's own songs play without internet")
        sleep(1)
        snap("60-offline")
        app.buttons["offline-shuffle"].tap()
        XCTAssert(app.buttons["mini-player"].waitForExistence(timeout: 20))
        app.buttons["Music settings"].tap()
        XCTAssert(app.switches["offline-mode"].firstMatch.waitForExistence(timeout: 10))
        sleep(1)
        snap("61-music-settings")
        let haptics = app.switches["haptics-switch"].firstMatch
        for _ in 0..<6 where !(haptics.exists && haptics.isHittable) { app.swipeUp(velocity: .slow) }
        XCTAssert(haptics.exists)
        haptics.switches.firstMatch.tap()
        // What appears below it may be outside of the screen, and then it doesn't exist yet.
        let strength = app.sliders["haptics-strength"]
        for _ in 0..<4 where !strength.waitForExistence(timeout: 2) { app.swipeUp(velocity: .slow) }
        XCTAssert(strength.exists)
        sleep(1)
        snap("62-haptics-settings")
        app.buttons["Done"].firstMatch.tap()
        // A link opens the app and leads to the right place, also when it wasn't running. The script around the tests hands it to
        // iOS: what XCTest has for this starts the app, but often without the link.
        guard let folder = ProcessInfo.processInfo.environment["RESULTS"] else { return }
        app.terminate()
        try Data("transformer:search".utf8).write(to: URL(fileURLWithPath: folder).appendingPathComponent("link"))
        let ask = XCUIApplication(bundleIdentifier: "com.apple.springboard").buttons["Open"].firstMatch
        if ask.waitForExistence(timeout: 20) { ask.tap() }
        XCTAssert(app.wait(for: .runningForeground, timeout: 40), "a link should open the app")
        XCTAssert(app.navigationBars["Search"].waitForExistence(timeout: 40), "and lead to where it says")
        sleep(1)
        snap("63-door")
    }

    /// Choosing artists, the mixes made from them, and the queue that follows.
    func testMadeForYou() throws {
        continueAfterFailure = true
        start(["-empty"])
        XCTAssert(app.buttons["choose-artists"].waitForExistence(timeout: 30))
        sleep(1)
        snap("50-make-it-yours")
        app.buttons["choose-artists"].tap()
        let artists = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'artist-'"))
        guard artists.firstMatch.waitForExistence(timeout: 90) else { snap("51-artists"); throw XCTSkip("the artists didn't come") }
        for n in [0, 1, 3, 4] where artists.element(boundBy: n).exists { artists.element(boundBy: n).tap(); usleep(600_000) }
        sleep(4)
        snap("51-artists")
        app.navigationBars.buttons["Done"].tap()
        let mix = app.buttons["mix-daily-1"]
        guard mix.waitForExistence(timeout: 120) else { snap("52-mixes"); throw XCTSkip("the mixes didn't come") }
        sleep(25)
        snap("52-mixes")
        app.swipeUp()
        sleep(3)
        snap("53-more-mixes")
        app.swipeDown()
        sleep(1)
        mix.tap()
        XCTAssert(app.buttons["play-all"].waitForExistence(timeout: 10))
        sleep(3)
        snap("54-daily-mix")
        // The list that fills itself with new songs.
        app.navigationBars.buttons.firstMatch.tap()
        sleep(2)
        app.swipeDown()
        app.segmentedControls.buttons["Library"].tap()
        let fresh = app.buttons["fresh"]
        XCTAssert(fresh.waitForExistence(timeout: 90), "the new songs didn't come")
        sleep(1)
        snap("55-library-just-out")
        guard fresh.exists else { return }
        fresh.tap()
        XCTAssert(app.switches["fresh-news"].waitForExistence(timeout: 10))
        sleep(3)
        snap("56-just-out")
    }
}

/// The widgets, on a real Home Screen.
extension ScreenTests {
    private var home: XCUIApplication { XCUIApplication(bundleIdentifier: "com.apple.springboard") }

    /// Writes down what's on the Home Screen: every iOS calls its buttons something else.
    private func tell(_ what: String) {
        let lines = home.debugDescription.split(separator: "\n").map { $0.trimmingCharacters(in: .whitespaces) }.filter { $0.contains("label: '") || $0.contains("identifier: '") }
        let short = lines.map { $0.replacingOccurrences(of: "0x[0-9a-f]+, ", with: "", options: .regularExpression).prefix(150) }
        for start in stride(from: 0, to: min(short.count, 72), by: 8) { print("CHECKED tree \(what): " + short[start..<min(start + 8, short.count)].joined(separator: " | ")) }
    }

    private func any(_ label: String, in place: XCUIApplication) -> XCUIElement { place.descendants(matching: .any).matching(NSPredicate(format: "label ==[c] %@", label)).firstMatch }

    /// Taps the first of these that comes.
    @discardableResult private func tapFirst(_ choices: [XCUIElement], _ what: String, timeout: TimeInterval = 15) -> Bool {
        let end = Date().addingTimeInterval(timeout)
        repeat {
            if let found = choices.first(where: { $0.exists && $0.isHittable }) { found.tap(); return true }
            usleep(300_000)
        } while Date() < end
        tell("without \(what)")
        snap("80-without-" + what.filter(\.isLetter))
        XCTFail("the Home Screen should have \(what)")
        return false
    }

    /// Like a person: hold the Home Screen, Edit, Add Widget, search, choose the size, add.
    private func addWidget(_ page: Int, _ picture: String? = nil) {
        let board = home
        if !board.buttons["Edit"].exists, !board.buttons["Done"].exists {
            board.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.72)).press(forDuration: 2.5)
            if board.buttons["Edit Home Screen"].waitForExistence(timeout: 2) { board.buttons["Edit Home Screen"].tap() }
        }
        tapFirst([board.buttons["Edit"].firstMatch, board.buttons["Add Widget"].firstMatch, board.buttons["Add"].firstMatch], "Edit")
        if board.buttons["Add Widget"].firstMatch.waitForExistence(timeout: 4), !board.searchFields.firstMatch.exists { board.buttons["Add Widget"].firstMatch.tap() }
        let search = board.searchFields.firstMatch
        XCTAssert(search.waitForExistence(timeout: 30), "the gallery should open")
        search.tap()
        search.typeText("Transformer")
        sleep(2)
        let gallery = board.collectionViews.containing(NSPredicate(format: "label CONTAINS[c] 'Transformer'")).firstMatch
        tapFirst([gallery.cells.matching(NSPredicate(format: "label BEGINSWITH[c] 'Transformer'")).firstMatch, board.cells.staticTexts["Transformer"].firstMatch, board.cells.containing(NSPredicate(format: "label ==[c] 'Transformer'")).firstMatch,
                  board.buttons.matching(NSPredicate(format: "label ==[c] 'Transformer' AND identifier != 'Transformer'")).firstMatch], "the app in the gallery", timeout: 20)
        let add = board.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'Add Widget'")).firstMatch
        if !add.waitForExistence(timeout: 20) { tell("the gallery page"); snap("80-gallery-page"); XCTFail("the page with the widgets should open") }
        for _ in 0..<page { board.swipeLeft(); usleep(700_000) }
        sleep(1)
        if let picture { snap(picture) }
        add.tap()
        sleep(2)
        tapFirst([board.buttons["Done"].firstMatch], "Done")
        sleep(2)
    }

    private func playHarbour(_ more: [String] = []) {
        app.launchArguments = ["-samples", "-mixes"] + more
        app.launch()
        XCTAssert(app.buttons["Library"].firstMatch.waitForExistence(timeout: 30))
        app.buttons["Library"].firstMatch.tap()
        XCTAssert(app.buttons["library-On this iPhone"].waitForExistence(timeout: 10))
        app.buttons["library-On this iPhone"].tap()
        XCTAssert(app.buttons["tune-Harbour"].waitForExistence(timeout: 20))
        app.buttons["tune-Harbour"].tap()
        XCTAssert(app.buttons["mini-player"].waitForExistence(timeout: 20))
    }

    /// The switches and buttons for Control Center.
    func testControlCenter() throws {
        guard #available(iOS 18.0, *) else { throw XCTSkip("no controls here") }
        continueAfterFailure = false
        playHarbour()
        XCUIDevice.shared.press(.home)
        sleep(2)
        let board = home
        func pullDown() { board.coordinate(withNormalizedOffset: CGVector(dx: 0.93, dy: 0.003)).press(forDuration: 0.1, thenDragTo: board.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.6))); sleep(2) }
        pullDown()
        snap("91-control-center")
        tell("control center")
        let edit = NSPredicate(format: "label CONTAINS[c] 'Edit' OR label CONTAINS[c] 'Customize' OR label ==[c] 'Add'"), adding = board.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'Add a Control'")).firstMatch
        if board.buttons.matching(edit).firstMatch.waitForExistence(timeout: 5) { board.buttons.matching(edit).firstMatch.tap() } else {
            board.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.86)).press(forDuration: 2)
        }
        if !adding.waitForExistence(timeout: 8) { tell("editing controls"); snap("92-editing-controls") }
        XCTAssert(adding.exists, "a control can be added")
        adding.tap()
        let search = board.searchFields.firstMatch
        XCTAssert(search.waitForExistence(timeout: 20))
        search.tap()
        search.typeText("Transformer")
        sleep(3)
        snap("92-control-gallery")
        tell("control gallery")
        let play = board.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS[c] 'Play and pause' OR label CONTAINS[c] 'Transformer, P'")).firstMatch
        XCTAssert(play.waitForExistence(timeout: 10), "the controls are in the gallery")
        play.tap()
        sleep(2)
        snap("93-control-added")
        tell("control added")
        XCUIDevice.shared.press(.home)
        sleep(1)
        XCUIDevice.shared.press(.home)
        sleep(1)
        pullDown()
        snap("94-controls")
        let mine = board.descendants(matching: .any).matching(NSPredicate(format: "(elementType == %d OR elementType == %d) AND (label BEGINSWITH[c] 'Transformer')", XCUIElement.ElementType.switch.rawValue, XCUIElement.ElementType.button.rawValue)).firstMatch
        XCTAssert(mine.waitForExistence(timeout: 10), "the control should be in Control Center")
        print("CHECKED widgets: the control says \(mine.label), \(String(describing: mine.value))")
        mine.tap()
        sleep(4)
        print("CHECKED widgets: after a tap it says \(mine.label), \(String(describing: mine.value))")
        snap("95-control-tapped")
        XCUIDevice.shared.press(.home)
        app.activate()
        XCTAssert(app.buttons["mini-toggle"].firstMatch.waitForExistence(timeout: 20) || app.buttons["Play"].firstMatch.exists)
        snap("96-paused-by-the-control")
    }

    /// A part of the screen, small and grey, to compare it with what's there a moment later.
    private func look(at place: CGRect) -> [UInt8] {
        let side = 48, screen = XCUIScreen.main.screenshot().image, scale = screen.scale
        guard let whole = screen.cgImage, let part = whole.cropping(to: CGRect(x: place.minX * scale, y: place.minY * scale, width: place.width * scale, height: place.height * scale)),
              let paper = CGContext(data: nil, width: side, height: side, bitsPerComponent: 8, bytesPerRow: side, space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue) else { return [] }
        paper.interpolationQuality = .medium
        paper.draw(part, in: CGRect(x: 0, y: 0, width: side, height: side))
        guard let dots = paper.data else { return [] }
        return Array(UnsafeRawBufferPointer(start: dots, count: side * side))
    }
    /// How much moved between two looks, on average and per dot, from 0 to 255.
    private func change(_ one: [UInt8], _ two: [UInt8]) -> Double {
        guard one.count == two.count, !one.isEmpty else { return -1 }
        return Double(zip(one, two).reduce(0) { $0 + abs(Int($1.0) - Int($1.1)) }) / Double(one.count)
    }

    private func widgets(on board: XCUIElement) -> [CGRect] {
        board.icons.matching(NSPredicate(format: "label ==[c] 'Transformer'")).allElementsBoundByIndex.compactMap { try? $0.snapshot().frame }
    }

    /// Which ways to turn something in a widget work on this iOS. It only tells, and never fails for that.
    func testSpinLab() throws {
        guard #available(iOS 18.0, *) else { throw XCTSkip("no widgets here") }
        continueAfterFailure = false
        playHarbour(["-spin-lab"])
        sleep(4)
        XCUIDevice.shared.press(.home)
        sleep(2)
        let board = home
        addWidget(2)
        sleep(6)
        snap(ProcessInfo.processInfo.environment["LAB"] == nil ? "95-spin-lab" : "96-spin-lab-old")
        let boxes = widgets(on: board).filter { $0.width > 250 && $0.height > 250 && board.frame.contains($0) }
        let box = try XCTUnwrap(boxes.first), side: CGFloat = 96, gap: CGFloat = 12
        let middle = CGPoint(x: box.midX, y: box.minY + min(box.width, box.height) / 2)
        func cell(_ n: Int) -> CGRect { CGRect(x: middle.x + CGFloat(n % 3 - 1) * (side + gap) - side / 2, y: middle.y + CGFloat(n / 3 - 1) * (side + gap) - side / 2, width: side, height: side) }
        film("lab")
        let names = ["hand 1.8", "hand 60", "ideal 1.8", "ideal 60", "shape 1.8", "table", "timer", "blink", "hand 10"], kind = ProcessInfo.processInfo.environment["LAB"] ?? "lab"
        var looks: [[[UInt8]]] = []
        for _ in 0..<7 { looks.append(names.indices.map { look(at: cell($0)) }); usleep(150_000) }
        for (n, name) in names.enumerated() {
            let changes = zip(looks, looks.dropFirst()).map { change($0[n], $1[n]) }
            print("CHECKED \(kind) \(name): \(changes.map { String(format: "%.1f", $0) }.joined(separator: " "))")
        }
        sleep(3)
        film(nil)
    }

    /// The record on the Home Screen really turns while the music plays, and lies still when it's paused.
    func testVinylWidget() throws {
        guard #available(iOS 18.0, *) else { throw XCTSkip("no widgets here") }
        executionTimeAllowance = 900  // both ways to turn, on a Mac that's sometimes very busy
        continueAfterFailure = false
        playHarbour()
        sleep(4)
        XCUIDevice.shared.press(.home)
        sleep(2)
        let board = home
        addWidget(1, "91-vinyl-gallery")
        addWidget(2)
        sleep(3)
        snap("92-vinyl")
        tell("vinyl")
        let pause = any("Pause", in: board), play = any("Play", in: board)
        XCTAssert(pause.waitForExistence(timeout: 20), "the record player should play")
        let area = board.frame
        let boxes = board.icons.matching(NSPredicate(format: "label ==[c] 'Transformer'")).allElementsBoundByIndex.compactMap { try? $0.snapshot().frame }.filter { $0.width > 250 && area.contains($0) }.sorted { $0.minY < $1.minY }
        print("CHECKED vinyl: the widgets are at \(boxes)")
        let medium = try XCTUnwrap(boxes.first { $0.height < 250 }), large = try XCTUnwrap(boxes.first { $0.height > 250 })
        // Only the labels: nothing else there moves. In the medium one the record is on the left, in the large one it's at the top.
        func label(_ box: CGRect) -> CGRect {
            let side = box.height < 250 ? box.height * 0.86 : min(box.width * 0.72, box.height - 128)
            let middle = box.height < 250 ? CGPoint(x: box.minX + box.height * 0.07 + side / 2, y: box.midY) : CGPoint(x: box.midX, y: box.minY + 14 + side / 2)
            return CGRect(x: middle.x - side * 0.19, y: middle.y - side * 0.19, width: side * 0.38, height: side * 0.38)
        }
        func moves(_ what: String) -> [Double] {
            [medium, large].map { box in
                var looks: [[UInt8]] = []
                for _ in 0..<6 { looks.append(look(at: label(box))); usleep(230_000) }
                let changes = zip(looks, looks.dropFirst()).map { change($0, $1) }
                print("CHECKED vinyl \(what): \(changes.map { String(format: "%.1f", $0) }.joined(separator: " "))")
                return changes.sorted()[changes.count / 2]
            }
        }
        /// Where the button for playing is in the widget that's tapped, and how bright it is there: it's a white disc, and iOS dims it until the widget has been drawn anew.
        let button = pause.frame
        func light() -> Double { let dots = look(at: button); return Double(dots.reduce(0) { $0 + Int($1) }) / Double(max(1, dots.count)) }
        /// Seconds until the widget that was tapped looks awake again.
        func wakes(_ what: String, _ bright: Double) -> Double {
            let start = Date()
            usleep(300_000)
            while light() < bright * 0.85, Date().timeIntervalSince(start) < 9 { usleep(150_000) }
            let time = Date().timeIntervalSince(start)
            print("CHECKED vinyl: after \(what) the tapped widget was awake again in \(String(format: "%.1f", time)) s")
            return time
        }
        film("vinyl")
        let playing = moves("playing"), bright = light()
        pause.tap()
        let slept = wakes("a pause", bright)
        XCTAssert(play.waitForExistence(timeout: 15), "the button should pause")
        // The widget that was tapped is drawn anew right away. When the others are is up to iOS, and on a busy Mac that takes its time.
        let since = Date()
        while Date().timeIntervalSince(since) < 30 {
            let one = look(at: label(medium)); usleep(400_000)
            let two = look(at: label(medium)); usleep(400_000)
            if change(one, two) < 0.5, change(two, look(at: label(medium))) < 0.5 { break }
        }
        print("CHECKED vinyl: the other widget lay still \(String(format: "%.1f", Date().timeIntervalSince(since))) s later")
        sleep(1)
        snap("93-vinyl-paused")
        let paused = moves("paused")
        play.tap()
        XCTAssert(pause.waitForExistence(timeout: 15), "and play on")
        sleep(4)
        let again = moves("playing on")
        any("Next song", in: board).tap()
        sleep(5)
        snap("94-vinyl-next")
        film(nil)
        for (n, name) in ["medium", "large"].enumerated() {
            XCTAssertLessThan(paused[n], 0.5, "the \(name) record should lie still when the music is paused")
            // In the simulator of iOS 27 nothing in widgets goes on by itself, not even the seconds of a running clock. There only a real iPhone can tell.
            if #available(iOS 27.0, *) { continue }
            XCTAssertGreaterThan(playing[n], 2, "the \(name) record should turn while the music plays")
            XCTAssertGreaterThan(again[n], 2, "and turn again")
        }
        if #unavailable(iOS 27.0) { XCTAssertLessThan(slept, 6, "the widget that was tapped should show it soon") }
        // The other way to turn it, which somebody can choose on the page about widgets.
        app.terminate()
        playHarbour(["-record-in-steps", "YES"])
        sleep(4)
        XCUIDevice.shared.press(.home)
        sleep(2)
        // It comes back to the page with the app, and the widgets may be on another one.
        func isHere() -> Bool { [pause, play].contains { $0.exists && area.contains($0.frame) } }
        if !isHere() { XCUIDevice.shared.press(.home); sleep(2) }
        for _ in 0..<4 where !isHere() { board.swipeLeft(); sleep(1) }
        XCTAssert(isHere(), "the widgets should still be there")
        sleep(4)
        snap("94-vinyl-in-steps")
        _ = moves("in steps")
    }

    func testWidgets() throws {
        guard #available(iOS 18.0, *) else { throw XCTSkip("no widgets here") }
        continueAfterFailure = false
        playHarbour()
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssert(app.buttons["Music settings"].firstMatch.waitForExistence(timeout: 10))
        app.buttons["Music settings"].firstMatch.tap()
        let row = app.buttons["widgets"].firstMatch
        for _ in 0..<8 where !(row.exists && row.isHittable) { app.swipeUp(velocity: .slow) }
        row.tap()
        XCTAssert(app.navigationBars["Widgets"].waitForExistence(timeout: 10))
        sleep(2)
        snap("80-widgets-page")
        XCTAssertFalse(app.staticTexts["no-widgets"].exists, "the app should bring its widgets along")
        app.swipeUp(velocity: .slow)
        sleep(1)
        snap("81-widgets-page")
        app.swipeUp(velocity: .slow)
        sleep(1)
        snap("82-widgets-page")
        app.swipeUp()
        sleep(1)
        snap("83-widgets-page")
        print("CHECKED widgets: \(app.staticTexts["widgets-state"].label)")

        XCUIDevice.shared.press(.home)
        sleep(2)
        let board = home
        addWidget(4, "84-gallery")
        snap("85-now-playing")
        tell("now playing")
        let song = board.staticTexts.matching(NSPredicate(format: "label == 'Harbour'")).firstMatch
        XCTAssert(song.waitForExistence(timeout: 20), "the widget should show the song")
        let pause = any("Pause", in: board), play = any("Play", in: board)
        XCTAssert(pause.waitForExistence(timeout: 10), "and that it's playing")
        pause.tap()
        XCTAssert(play.waitForExistence(timeout: 15), "the button should pause")
        sleep(4)
        XCTAssert(play.exists, "and it stays like that once the app has answered")
        any("Next song", in: board).tap()
        XCTAssert(song.waitToVanish(timeout: 20), "the next song should come")
        sleep(3)
        snap("86-next-song")

        // The app isn't running. The button wakes it, and the music plays without it being seen.
        app.terminate()
        sleep(3)
        if pause.exists { print("CHECKED widgets: still says that it's playing after the app was closed") }
        any(play.exists ? "Play" : "Pause", in: board).tap()
        sleep(8)
        snap("87-woken")
        print("CHECKED widgets: after a button on a closed app its state is \(app.state.rawValue), 3 is in the background")
        XCTAssertNotEqual(app.state, .runningForeground, "the app stays out of sight")
        XCTAssertNotEqual(app.state, .notRunning, "but it runs")
        XCTAssert(pause.exists, "and plays")

        // The other kinds. Three pages each: small, medium, large.
        addWidget(7)
        addWidget(12)
        snap("88-home")
        tell("home")
        let mix = any("Daily Mix 1", in: board)
        XCTAssert(mix.waitForExistence(timeout: 20), "the mixes should be there")
        mix.tap()
        sleep(5)
        snap("89-mix")
        // The Home Screen has a button of the same name at the bottom.
        // Widgets come and go while they're drawn anew, so only their places at one moment count.
        let area = board.frame
        let searches = board.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Search")).allElementsBoundByIndex.compactMap { try? $0.snapshot().frame }.filter { !$0.isEmpty && area.contains($0) }
        print("CHECKED widgets: called Search are \(searches)")
        // iOS 27 doesn't tell about each button in a widget any more. The four lie in the four corners of the first widget, and this one comes first.
        let small = widgets(on: board).filter { $0.width > 120 && $0.width < 200 && area.contains($0) }
        let first = try XCTUnwrap(small.min { $0.minY < $1.minY })
        let upper: [CGRect] = searches.filter { $0.midY < area.midY }
        let highest: CGRect = upper.min { $0.minY < $1.minY } ?? CGRect(x: first.minX + first.width * 0.27, y: first.minY + first.height * 0.27, width: 0, height: 0)
        board.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: highest.midX - area.minX, dy: highest.midY - area.minY)).tap()
        XCTAssert(app.wait(for: .runningForeground, timeout: 30), "this one opens the app")
        XCTAssert(app.navigationBars["Search"].waitForExistence(timeout: 20), "at the search")
        snap("90-search")
    }
}

private extension XCUIElement {
    func waitToVanish(timeout: TimeInterval) -> Bool {
        let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: self)
        return XCTWaiter().wait(for: [gone], timeout: timeout) == .completed
    }
}

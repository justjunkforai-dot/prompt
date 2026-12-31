import XCTest
@testable import Transformer

/// Talks to the app's web server like a browser would, over the phone's connection to itself.
final class WebDeskTests: XCTestCase {
    private var root: URL!
    private var desk: WebDesk!
    private var home = URL(string: "http://127.0.0.1")!
    private var browser: URLSession!
    private var cookie: String?
    private let events = Events()

    private final class Events: @unchecked Sendable {
        private let lock = NSLock()
        private var all: [WebDesk.Event] = []
        func add(_ event: WebDesk.Event) { lock.lock(); all.append(event); lock.unlock() }
        var heard: [WebDesk.Event] { lock.lock(); defer { lock.unlock() }; return all }
        var port: UInt16? { heard.compactMap { event -> UInt16? in if case .ready(let port) = event { return port }; return nil }.last }
        var arrived: [String] { heard.compactMap { event -> String? in if case .arrived(let url) = event { return url.lastPathComponent }; return nil } }
    }

    override func setUp() async throws {
        root = try Paths.temporary()
        for (path, text) in ["Notes #1.txt": "hello", "Music/Töne.mp3": "sound", ".trash/1/gone.txt": "secret", "Inbox/new.txt": "secret"] {
            let url = root.appendingPathComponent(path)
            try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
            try Data(text.utf8).write(to: url)
        }
        try FileManager.default.createSymbolicLink(at: root.appendingPathComponent("link"), withDestinationURL: root.deletingLastPathComponent())
        let events = events
        desk = WebDesk(root: root, code: "123456") { events.add($0) }
        desk.secondsPerMistake = 0.02
        desk.open(ports: [0])
        let end = Date().addingTimeInterval(20)
        while events.port == nil, Date() < end { try await Task.sleep(nanoseconds: 20_000_000) }
        let port = try XCTUnwrap(events.port, "the server didn't start")
        home = try XCTUnwrap(URL(string: "http://127.0.0.1:\(port)"))
        browser = URLSession(configuration: .ephemeral)
    }
    override func tearDown() async throws {
        desk.close()
        browser.invalidateAndCancel()
        try? FileManager.default.removeItem(at: root)
    }

    @discardableResult
    private func ask(_ path: String, _ method: String = "GET", body: Data? = nil, fields: [String: String] = [:]) async throws -> (status: Int, data: Data, answer: HTTPURLResponse) {
        var request = URLRequest(url: try XCTUnwrap(URL(string: home.absoluteString + path), path))
        request.httpMethod = method
        // Like a browser does it. When exactly iOS sends cookies by itself is its own secret.
        request.httpShouldHandleCookies = false
        if let cookie { request.setValue(cookie, forHTTPHeaderField: "Cookie") }
        for (name, value) in fields { request.setValue(value, forHTTPHeaderField: name) }
        let (data, response): (Data, URLResponse)
        if let body { (data, response) = try await browser.upload(for: request, from: body) } else { (data, response) = try await browser.data(for: request) }
        let answer = try XCTUnwrap(response as? HTTPURLResponse)
        if let new = answer.value(forHTTPHeaderField: "Set-Cookie") { cookie = new.components(separatedBy: ";")[0] }
        return (answer.statusCode, data, answer)
    }
    private func enter(_ code: String) async throws -> Int { try await ask("/code", "POST", body: Data(code.utf8)).status }
    private func names(_ path: String) async throws -> Set<String> {
        let data = try await ask(path).data, list = try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: Any]), items = try XCTUnwrap(list["items"] as? [[String: Any]])
        return Set(items.compactMap { $0["name"] as? String })
    }

    func testNothingWithoutTheCode() async throws {
        let page = try await ask("/")
        XCTAssertEqual(page.status, 200)
        XCTAssertTrue(String(decoding: page.data, as: UTF8.self).contains("<title>Transformer</title>"))
        XCTAssertNotNil(page.answer.value(forHTTPHeaderField: "Content-Security-Policy"))
        for path in ["/list/", "/file/Notes%20%231.txt", "/zip/", "/other"] {
            let status = try await ask(path).status
            XCTAssertEqual(status, 401, path)
        }
        let put = try await ask("/file/a.txt", "PUT", body: Data("x".utf8)).status
        XCTAssertEqual(put, 401)
        XCTAssertFalse(FileManager.default.fileExists(atPath: root.appendingPathComponent("a.txt").path))
        let wrong = try await enter("000000"), right = try await enter("123 456"), list = try await ask("/list/").status
        XCTAssertEqual([wrong, right, list], [403, 200, 200])
    }

    func testTenWrongCodesCloseIt() async throws {
        for n in 1...9 {
            let status = try await enter("00000\(n)")
            XCTAssertEqual(status, 403)
        }
        let last = try await enter("999999")
        XCTAssertEqual(last, 429)
        // Not even the right one helps now.
        try await Task.sleep(nanoseconds: 1_500_000_000)
        let after = try? await enter("123456")
        XCTAssertNil(after, "nobody answers any more")
    }

    func testListsAndFiles() async throws {
        _ = try await enter("123456")
        let first = try await names("/list/"), music = try await names("/list/Music")
        XCTAssertEqual(first, ["Notes #1.txt", "Music"], "nothing hidden, no inbox and no links to elsewhere")
        XCTAssertEqual(music, ["Töne.mp3"])
        let file = try await ask("/file/Notes%20%231.txt")
        XCTAssertEqual(String(decoding: file.data, as: UTF8.self), "hello")
        XCTAssertEqual(file.answer.value(forHTTPHeaderField: "Content-Disposition"), "attachment; filename=\"Notes _1.txt\"; filename*=UTF-8''Notes%20%231.txt")
        let part = try await ask("/file/Notes%20%231.txt", fields: ["Range": "bytes=1-3"])
        XCTAssertEqual(part.status, 206)
        XCTAssertEqual(String(decoding: part.data, as: UTF8.self), "ell")
        XCTAssertEqual(part.answer.value(forHTTPHeaderField: "Content-Range"), "bytes 1-3/5")
        let head = try await ask("/file/Notes%20%231.txt", "HEAD")
        XCTAssertEqual(head.status, 200)
        XCTAssertTrue(head.data.isEmpty)
        XCTAssertEqual(head.answer.value(forHTTPHeaderField: "Content-Length"), "5")
        // No way out of the folder.
        for path in ["/file/..%2F..%2Fetc%2Fpasswd", "/list/..%2F..", "/file/.trash/1/gone.txt", "/file/%2Etrash/1/gone.txt", "/list/.trash", "/list/Inbox", "/file/Inbox/new.txt", "/list/link", "/zip/link", "/file/Music"] {
            let status = try await ask(path).status
            XCTAssertEqual(status, 404, path)
        }
        XCTAssertNil(desk.place(["a\0b"]))
        let delete = try await ask("/file/Notes%20%231.txt", "DELETE").status
        XCTAssertEqual(delete, 405)
    }

    func testFoldersAsZip() async throws {
        _ = try await enter("123456")
        for (path, wanted) in [("/zip/Music", ["Music/Töne.mp3"]), ("/zip/", ["Music/Töne.mp3", "Notes #1.txt"])] {
            let made = try await ask(path)
            XCTAssertEqual(made.status, 200)
            let zip = try Paths.temporary().appendingPathComponent("a.zip")
            try made.data.write(to: zip)
            let entries = try Archive.list(zip).filter { !$0.isFolder }.map { $0.path.precomposedStringWithCanonicalMapping }
            XCTAssertEqual(Set(entries), Set(wanted), path)
        }
    }

    func testFilesComingIn() async throws {
        _ = try await enter("123456")
        // Larger than what's held in memory at a time.
        let big = Data((0..<3_000_000).map { UInt8(truncatingIfNeeded: $0 &* 31 >> 3) })
        for (path, name) in [("/file/big.bin", "big.bin"), ("/file/big.bin", "big 2.bin"), ("/file/New/Deep/big.bin", "New/Deep/big.bin")] {
            let made = try await ask(path, "PUT", body: big)
            XCTAssertEqual(made.status, 201)
            XCTAssertEqual(try Data(contentsOf: root.appendingPathComponent(name)), big, name)
        }
        XCTAssertEqual(events.arrived, ["big.bin", "big 2.bin", "big.bin"])
        // Names are cleaned, and nothing gets into the hidden places.
        let hidden = try await ask("/file/..%2Fevil.txt", "PUT", body: Data("x".utf8)).status, inbox = try await ask("/file/Inbox/x.txt", "PUT", body: Data("x".utf8)).status, link = try await ask("/file/link/x.txt", "PUT", body: Data("x".utf8)).status
        XCTAssertEqual([hidden, inbox, link], [201, 403, 403])
        XCTAssertTrue(FileManager.default.fileExists(atPath: root.appendingPathComponent("-evil.txt").path))
        XCTAssertFalse(FileManager.default.fileExists(atPath: root.deletingLastPathComponent().appendingPathComponent("evil.txt").path))
    }

    func testReadingRequests() throws {
        let request = try XCTUnwrap(WebDesk.Request(Data("GET /file/My%20Music/a.mp3?x=1 HTTP/1.1\r\nHost: a\r\nCOOKIE: a=b; desk=xyz\r\nContent-Length: 12".utf8)))
        XCTAssertEqual(request.method, "GET")
        XCTAssertEqual(request.parts, ["file", "My Music", "a.mp3"])
        XCTAssertEqual(request.pass, "xyz")
        XCTAssertEqual(request.length, 12)
        for text in ["", "GET", "GET / FTP/1.0", "GET http://a/ HTTP/1.1", "hello there you"] { XCTAssertNil(WebDesk.Request(Data(text.utf8)), text) }
        XCTAssertEqual(WebDesk.stretch(nil, of: 10), .all)
        XCTAssertEqual(WebDesk.stretch("bytes=2-", of: 10), .part(2, 9))
        XCTAssertEqual(WebDesk.stretch("bytes=2-50", of: 10), .part(2, 9))
        XCTAssertEqual(WebDesk.stretch("bytes=-3", of: 10), .part(7, 9))
        XCTAssertEqual(WebDesk.stretch("bytes=10-", of: 10), .impossible)
        XCTAssertEqual(WebDesk.stretch("bytes=5-2", of: 10), .all)
        XCTAssertEqual(WebDesk.stretch("bytes=0-1,4-5", of: 10), .all)
    }
}

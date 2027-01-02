import Foundation
import WebKit

/// The Swift end of Downloader/grab.py: finds what a link leads to and fetches it.
enum Downloader {
    struct Choice: Decodable, Identifiable, Hashable {
        let id: String
        let label: String
        let kind: String  // video, audio, picture, file, profile
        var detail: String?
        var size: Int64?
        var thumbnail: String?
        var recommended: Bool?
        /// A profile part with one thing in it, like the profile picture.
        var single: Bool?
        /// The address of a profile part.
        var url: String?
    }

    struct Found: Decodable {
        let token: String
        let url: String
        let site: String
        let title: String
        /// one: pick a quality. many: pick any number of things. profile: pick a part.
        let mode: String
        let choices: [Choice]
        var thumbnail: String?
        var detail: String?
        var warning: String?
        /// Set when only the beginning of something long is listed: the choice that fetches all of it.
        var everything: String?
        var who: String?
        var signIn: Bool?
    }

    struct Problem: LocalizedError {
        let message: String
        /// Opening the page in the browser may help.
        var browser = false
        var errorDescription: String? { message }
    }

    /// How much of a profile or album to fetch.
    struct Extent {
        var count = 0  // 0: everything
        var onlyNew = true
        var captions = false
    }

    struct Fetched {
        var files: [URL] = []
        var saved = 0, skipped = 0, failed = 0
        var reason = ""
        var stopped = false
    }

    // MARK: Starting

    /// Called with (slot, fraction or -1, text). Slot 0 is looking, slot 1 fetching, slot 4 saving music.
    static let progress = Listeners()
    private static let bundle = Bundle.main.bundleURL.appendingPathComponent("python", isDirectory: true)
    /// Newer yt-dlp and gallery-dl than the app came with. Loaded first.
    private static let updates = support.appendingPathComponent("downloader", isDirectory: true)
    private static let support: URL = {
        let url = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }()

    /// Nil once Python runs, else why it doesn't. Takes a moment the first time.
    private static let startProblem: String? = {
        let caches = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("downloader", isDirectory: true)
        try? FileManager.default.createDirectory(at: caches, withIntermediateDirectories: true)
        dropOldUpdates()
        setenv("TRANSFORMER_CACHE", caches.path, 1)
        setenv("TRANSFORMER_DATA", support.path, 1)
        setenv("HOME", NSHomeDirectory(), 1)
        let library = bundle.appendingPathComponent("lib/python3.13").path
        let paths = [library, library + "/lib-dynload", updates.path, bundle.appendingPathComponent("packages").path, bundle.appendingPathComponent("app").path]
        var pointers: [UnsafePointer<CChar>?] = paths.map { UnsafePointer(strdup($0)) }
        defer { pointers.forEach { free(UnsafeMutablePointer(mutating: $0)) } }
        let problem = tf_python_start(Bundle.main.executablePath ?? CommandLine.arguments[0], bundle.path, caches.appendingPathComponent("bytecode").path, &pointers, Int32(paths.count), { slot, fraction, text in
            Downloader.progress.send(Int(slot), fraction, text.map { String(cString: $0) } ?? "")
        }, { count, arguments in
            let list = (0..<Int(count)).compactMap { arguments?[$0].map { String(cString: $0) } }
            // Songs shouldn't have to wait for a long conversion just to get a new wrapper.
            if list.count > 7, list[0] == "-i", Array(list[2...6]) == ["-map", "0:a:0", "-vn", "-c:a", "copy"] {
                let output = list[list.count - 1], failed = af_copy_sound(list[1], output)
                // The other way of writing this kind makes files that don't play.
                if failed == 0 || output.hasSuffix(".caf") { return failed == 0 ? 0 : 1 }
            }
            return Engine.runBlocking(["ffmpeg", "-nostdin", "-hide_banner", "-y"] + list, start: af_ffmpeg_run)
        })
        defer { free(problem) }
        return problem.map { String(cString: $0) }
    }()

    /// What was updated before the app itself was would hide something newer.
    private static func dropOldUpdates() {
        func newest(_ folder: URL) -> String? {
            let names = (try? FileManager.default.contentsOfDirectory(atPath: folder.path)) ?? []
            return names.filter { $0.hasPrefix("yt_dlp-") && $0.hasSuffix(".dist-info") }.max { $0.compare($1, options: .numeric) == .orderedAscending }
        }
        guard let ours = newest(bundle.appendingPathComponent("packages")), let updated = newest(updates) else { return }
        if ours.compare(updated, options: .numeric) == .orderedDescending { forgetUpdates() }
    }

    // MARK: Calling

    /// Calls in one slot wait for each other; different slots run side by side. The numbers are the ones in grab.py and music.py.
    fileprivate static let queues = (0..<16).map { DispatchQueue(label: "downloader-\($0)") }

    static func call(_ name: String, _ argument: [String: Any], slot: Int) async throws -> Data {
        let json = String(decoding: try JSONSerialization.data(withJSONObject: argument), as: UTF8.self)
        let cancelled = Flag()
        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { (done: CheckedContinuation<Data, Error>) in
                queues[slot].async {
                    if cancelled.isSet { return done.resume(throwing: CancellationError()) }
                    tf_python_cancel(Int32(slot), 0)
                    var text: String?, failed: Int32 = 0
                    let finished = DispatchSemaphore(value: 0)
                    let thread = Thread {
                        if let problem = startProblem {
                            (text, failed) = (problem, 1)
                        } else if let result = tf_python_call(name, json, &failed) {
                            text = String(cString: result)
                            free(result)
                        }
                        finished.signal()
                    }
                    thread.stackSize = 16 << 20  // Python and the page scripts it runs nest deeply
                    thread.start()
                    // The cancel is repeated in case it arrived while the call was only just starting. Looked at often: whoever is next in this slot waits for it.
                    while finished.wait(timeout: .now() + 0.05) == .timedOut { if cancelled.isSet { tf_python_cancel(Int32(slot), 1) } }
                    tf_python_cancel(Int32(slot), 0)  // must not linger: whoever looks at this slot next would stop too
                    if failed != 0 { return done.resume(throwing: Problem(message: "The downloader stopped working: \((text ?? "unknown error").suffix(400))")) }
                    done.resume(returning: Data((text ?? "{}").utf8))
                }
            }
        } onCancel: {
            // Only a flag: what runs in this slot right now may be somebody else's. The loop above passes it on.
            cancelled.set()
        }
    }

    private struct Trouble: Decodable { var error: String?; var browser: Bool?; var cancelled: Bool? }

    static func check(_ data: Data) throws {
        guard let trouble = try? JSONDecoder().decode(Trouble.self, from: data) else { return }
        if let error = trouble.error { throw Problem(message: error, browser: trouble.browser ?? false) }
    }

    /// `media` and `title` come from the built-in browser, when the page was opened there.
    static func look(_ link: String, media: [String] = [], title: String? = nil) async throws -> Found {
        var argument: [String: Any] = ["url": link]
        if !media.isEmpty { argument["media"] = media }
        if let title { argument["title"] = title }
        argument.merge(try await signIns(slot: 0)) { $1 }
        let data = try await call("look", argument, slot: 0)
        try check(data)
        try Task.checkCancellation()
        return try JSONDecoder().decode(Found.self, from: data)
    }

    /// Who the user is signed in as in the built-in browser, for the engine. Every slot has a file of its own.
    static func signIns(slot: Int) async throws -> [String: Any] {
        let folder = try Paths.temporary()
        defer { try? FileManager.default.removeItem(at: folder) }
        // Kept outside the temporary folder: fetching needs them later.
        let kept = support.appendingPathComponent(slot == 0 ? "cookies.txt" : "cookies-\(slot).txt"), last: [String: Any] = ["cookies": kept.path, "agent": Browser.agent]
        // Somebody who looks at a link may have signed in a moment ago; music mustn't wait that long.
        guard let known = await Browser.cookies(fresh: slot == 0) else { return FileManager.default.fileExists(atPath: kept.path) ? last : [:] }
        guard let cookies = try Browser.export(known, to: folder) else { try? FileManager.default.removeItem(at: kept); return [:] }
        // In one step: somebody else may be writing or reading it in this very moment.
        guard rename(cookies.path, kept.path) == 0 else { throw CocoaError(.fileWriteUnknown) }
        try? FileManager.default.setAttributes([.protectionKey: FileProtectionType.completeUntilFirstUserAuthentication], ofItemAtPath: kept.path)
        return last
    }

    /// Picks from what was found. Single things land in `folder`; an `extent` saves a whole part straight into it.
    static func fetch(_ found: Found, _ ids: [String], into folder: URL, extent: Extent? = nil) async throws -> Fetched {
        var argument: [String: Any] = ["token": found.token, "ids": ids, "folder": folder.path]
        if let extent {
            argument["count"] = extent.count
            argument["onlyNew"] = extent.onlyNew
            argument["captions"] = extent.captions
        } else { argument["single"] = true }
        let data = try await call("fetch", argument, slot: 1)
        try check(data)

        struct Result: Decodable {
            struct File: Decodable { let video: String; let name: String }
            var files: [File]?
            var saved: Int?, skipped: Int?, failed: Int?
            var reason: String?
            var cancelled: Bool?
        }
        let result = try JSONDecoder().decode(Result.self, from: data)
        var fetched = Fetched(saved: result.saved ?? 0, skipped: result.skipped ?? 0, failed: result.failed ?? 0, reason: result.reason ?? "", stopped: result.cancelled ?? false)
        if fetched.stopped, fetched.saved == 0 { throw CancellationError() }
        for file in result.files ?? [] {
            // The engine names finished videos "finished.mp4": give them their real name.
            let made = URL(fileURLWithPath: file.video)
            var name = file.name
            if made.deletingPathExtension().lastPathComponent == "finished" { name += "." + made.pathExtension }
            let target = Paths.unique(name, in: folder)
            try FileManager.default.moveItem(at: made, to: target)
            fetched.files.append(target)
        }
        fetched.saved = max(fetched.saved, fetched.files.count)
        return fetched
    }

    /// Returns what to tell the user.
    static func update() async throws -> String {
        try? FileManager.default.createDirectory(at: updates, withIntermediateDirectories: true)
        let fresh = support.appendingPathComponent("downloader-new", isDirectory: true)
        try? FileManager.default.removeItem(at: fresh)
        try FileManager.default.createDirectory(at: fresh, withIntermediateDirectories: true)
        let data = try await call("update", ["folder": fresh.path], slot: 1)
        try check(data)
        struct Result: Decodable { let updated: Bool; let versions: [String: String] }
        let result = try JSONDecoder().decode(Result.self, from: data)
        let list = result.versions.sorted { $0.key < $1.key }.map { "\($0.key) \($0.value)" }.joined(separator: "\n")
        guard result.updated else { return "You already have the newest version.\n\n\(list)" }
        // Only the freshly downloaded packages are replaced.
        for item in try FileManager.default.contentsOfDirectory(at: fresh, includingPropertiesForKeys: nil) {
            // The label with the version on it has another name each time.
            if item.pathExtension == "dist-info", let name = item.lastPathComponent.components(separatedBy: "-").first {
                for old in (try? FileManager.default.contentsOfDirectory(at: updates, includingPropertiesForKeys: nil)) ?? [] where old.pathExtension == "dist-info" && old.lastPathComponent.hasPrefix(name + "-") { try? FileManager.default.removeItem(at: old) }
            }
            let target = updates.appendingPathComponent(item.lastPathComponent)
            try? FileManager.default.removeItem(at: target)
            try FileManager.default.moveItem(at: item, to: target)
        }
        return "Updated. Close Transformer completely and open it again to use the new version.\n\n\(list)"
    }

    /// Goes back to what the app came with, in case an update doesn't work.
    static func forgetUpdates() { try? FileManager.default.removeItem(at: updates) }
    static var hasUpdates: Bool { FileManager.default.fileExists(atPath: updates.path) }

    static func selfTest() async throws -> [String: Any] {
        let data = try await call("selftest", ["cipher": "a1721b078bfe98ebe9157fdc49bdd765"], slot: 1)
        try check(data)
        return try JSONSerialization.jsonObject(with: data) as? [String: Any] ?? [:]
    }

    /// Hands progress to whoever is showing it, on the main thread.
    final class Listeners: @unchecked Sendable {
        private let lock = NSLock()
        private var handlers: [Int: @MainActor (Double, String) -> Void] = [:]

        func set(_ slot: Int, _ handler: (@MainActor (Double, String) -> Void)?) { lock.lock(); handlers[slot] = handler; lock.unlock() }

        func send(_ slot: Int, _ fraction: Double, _ text: String) {
            lock.lock()
            let handler = handlers[slot]
            lock.unlock()
            if let handler { Task { @MainActor in handler(fraction, text) } }
        }
    }
}

/// What the built-in browser and the downloader share: who the user is signed in as.
enum Browser {
    /// What Safari calls itself. Sites send plain web views a poorer page, or none.
    static let agentSuffix = "Version/18.5 Mobile/15E148 Safari/604.1"
    static let agent = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) " + agentSuffix

    /// Writes the browser's cookies in the format download tools read. Nil when there are none.
    static func export(_ cookies: [HTTPCookie], to folder: URL) throws -> URL? {
        guard !cookies.isEmpty else { return nil }
        var text = "# Netscape HTTP Cookie File\n"
        for c in cookies where !c.name.contains("\t") && !c.value.contains("\t") && !c.value.contains("\n") {
            let everywhere = c.domain.hasPrefix(".")
            let expires = c.expiresDate.map { String(Int($0.timeIntervalSince1970)) } ?? ""  // empty: until the browser closes
            text += [c.domain, everywhere ? "TRUE" : "FALSE", c.path, c.isSecure ? "TRUE" : "FALSE", expires, c.name, c.value].joined(separator: "\t") + "\n"
        }
        let url = folder.appendingPathComponent("cookies.txt")
        try Data(text.utf8).write(to: url)
        return url
    }

    /// Whether somebody is signed in to YouTube here.
    @MainActor static func isMember() async -> Bool {
        let names = Set((await cookies(fresh: true) ?? []).filter { $0.domain.hasSuffix("youtube.com") }.map(\.name))
        return names.contains("LOGIN_INFO") && names.contains { $0.hasSuffix("SAPISID") }
    }

    /// WebKit answers from a program of its own, which can be slow to start, or put to sleep by iOS while music plays with the
    /// screen off. Then what it said last has to do. Nil when it never said anything.
    @MainActor static func cookies(fresh: Bool) async -> [HTTPCookie]? {
        let began = Date(), patience: Double = fresh ? 10 : known != nil || isSlow ? 0.4 : 1
        let answer: [HTTPCookie]? = await withCheckedContinuation { done in
            let reply = Reply(done)
            ask { list in known = list; isSlow = false; reply.give(list) }
            Task {
                try? await Task.sleep(nanoseconds: UInt64(patience * 1e9))
                if reply.isOpen { isSlow = true; reply.give(known) }
            }
        }
        if ProcessInfo.processInfo.environment["TRANSFORMER_DEBUG"] != nil, Date().timeIntervalSince(began) > 0.9 { print("CHECKED the browser's sign-ins took \(Date().timeIntervalSince(began)) s, answered: \(!isSlow)") }
        return answer
    }

    /// The tests put a browser here that doesn't answer.
    @MainActor static var ask: @MainActor (@escaping @MainActor ([HTTPCookie]) -> Void) -> Void = { answer in
        WKWebsiteDataStore.default().httpCookieStore.getAllCookies { list in Task { @MainActor in answer(list) } }
    }
    @MainActor static var known: [HTTPCookie]?
    @MainActor private static var isSlow = false

    @MainActor private final class Reply {
        private var done: CheckedContinuation<[HTTPCookie]?, Never>?
        var isOpen: Bool { done != nil }
        init(_ done: CheckedContinuation<[HTTPCookie]?, Never>) { self.done = done }
        func give(_ cookies: [HTTPCookie]?) { done?.resume(returning: cookies); done = nil }
    }

    @MainActor static func signOutEverywhere() async {
        await WKWebsiteDataStore.default().removeData(ofTypes: WKWebsiteDataStore.allWebsiteDataTypes(), modifiedSince: .distantPast)
        known = nil
        let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        for name in ["cookies.txt"] + (1..<Downloader.queues.count).map({ "cookies-\($0).txt" }) { try? FileManager.default.removeItem(at: support.appendingPathComponent(name)) }
    }
}

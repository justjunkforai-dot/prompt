import PhotosUI
import SwiftUI

/// Keeps the screen on for as long as somebody has a reason for it.
@MainActor
enum Awake {
    private static var reasons = Set<String>()
    static func set(_ reason: String, _ on: Bool) {
        if on { reasons.insert(reason) } else { reasons.remove(reason) }
        UIApplication.shared.isIdleTimerDisabled = !reasons.isEmpty
    }
}

/// The user's files plus the queue of work being done on them.
@MainActor
final class Library: ObservableObject {
    /// @Sendable matters: without it these closures would inherit the main actor and freeze the screen while converting.
    typealias Work = @Sendable (@escaping @Sendable (Double) -> Void) async throws -> Made
    struct Made {
        var urls: [URL]
        /// Something the user should know even though it worked.
        var note: String?
        /// Show the result straight away.
        var opens = false
    }

    /// Downloads wait for the internet, not for the processor, so they get their own line.
    enum Lane: CaseIterable { case files, links, music }
    enum Tab: Hashable { case music, files }

    struct Job: Identifiable {
        let id: UUID
        let lane: Lane
        let title: String
        let work: Work
        let name: String
        var retry: ((String) -> Void)?
        var progress = 0.0
        /// What's happening right now, like "12 of 25 · 3.1 MB/s".
        var detail = ""
        /// For several songs in one job: which one, and how many.
        var part = 0, parts = 1
        /// Its name is nobody's business once Private is closed.
        var isPrivate = false
    }
    struct Selection: Identifiable { let id = UUID(); let urls: [URL]; var isPrivate: Bool { urls.contains(where: Vault.holds) } }
    struct PasswordRequest { let name: String; let wasWrong: Bool; let retry: (String) -> Void; var isPrivate = false }

    /// The app begins with music.
    @Published var tab = Library.firstTab
    /// While files are being picked, the bottom of the screen belongs to the buttons for them.
    @Published var isSelecting = false
    @Published var path: [URL] = []
    /// Where the music tab is.
    @Published var music: [MusicRoute] = []
    /// Songs on their way into a playlist.
    @Published var filing: Songs?
    struct Songs: Identifiable { let id = UUID(); let tunes: [Tune] }
    /// The song whose details are shown.
    @Published var details: Tune?
    @Published var jobs: [Job] = []
    @Published var result: URL?
    @Published var failure: String?
    @Published var note: String?
    @Published var passwordRequest: PasswordRequest?
    private var waitingForPassword: [PasswordRequest] = []
    @Published var moving: Selection?
    /// The link screen, with what to look up straight away (empty: ask).
    @Published var linking: Link?
    struct Link: Identifiable { let id = UUID(); var address = "" }
    @Published var converting: Selection?
    /// Bumped whenever files change, so open folders reload.
    @Published var version = 0
    /// The files whose details are on screen.
    @Published var informing: Selection?
    /// A screen of its own for something bigger.
    @Published var tool: Tool?
    enum Tool: Identifiable {
        case cut(URL), edit(URL), pages(URL), send, scan
        var id: String { "\(self)" }
        var file: URL? {
            switch self {
            case .cut(let url), .edit(let url), .pages(let url): return url
            case .send, .scan: return nil
            }
        }
    }
    /// What stays at the top, as places seen from the first folder.
    @Published private(set) var pins = Set(UserDefaults.standard.stringArray(forKey: "pinned-files") ?? []) {
        didSet { UserDefaults.standard.set(pins.sorted(), forKey: "pinned-files") }
    }

    private var running: [UUID: Task<Void, Never>] = [:]

    private static var firstTab: Tab {
        #if DEBUG
        // Tests of single parts live in a quiet app that doesn't load the music page on the side.
        if ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil { return .files }
        #endif
        return .music
    }

    /// Where new files go: the folder on screen.
    var currentFolder: URL {
        // Nothing new belongs into what was deleted.
        guard let last = path.last, Paths.inside(last, Trash.shared.home) == nil else { return Paths.documents }
        return FileKind.quick(last) == .folder ? last : last.deletingLastPathComponent()
    }

    func open(_ url: URL) {
        result = nil
        tab = .files
        if path.last != url { path.append(url) }
    }

    // MARK: Queue

    private func enqueue(_ title: String, name: String, lane: Lane = .files, id: UUID = UUID(), retry: ((String) -> Void)? = nil, _ work: @escaping Work) {
        jobs.append(Job(id: id, lane: lane, title: title, work: work, name: name, retry: retry, isPrivate: lane == .files && Vault.holds(currentFolder)))
        startWaiting()
    }

    private func startWaiting() {
        for lane in Lane.allCases {
            if let job = jobs.first(where: { $0.lane == lane }), running[job.id] == nil { start(job) }
        }
        Awake.set("work", !jobs.isEmpty)
    }

    private func update(_ id: UUID, _ change: (inout Job) -> Void) {
        if let i = jobs.firstIndex(where: { $0.id == id }) { change(&jobs[i]) }
    }

    private func start(_ job: Job) {
        result = nil
        if job.lane == .links {
            Downloader.progress.set(1) { fraction, text in
                self.update(job.id) { $0.detail = text; $0.progress = fraction.isFinite ? max(0, min(1, fraction)) : 0 }
            }
        }
        if job.lane == .music {
            Downloader.progress.set(4) { fraction, text in
                self.update(job.id) {
                    $0.progress = (Double($0.part) + (fraction.isFinite ? max(0, min(1, fraction)) : 0)) / Double($0.parts)
                    $0.detail = $0.parts > 1 ? "\($0.part + 1) of \($0.parts) · \(text)" : text
                }
            }
        }
        // Finish what we can if the user switches apps.
        var background = UIBackgroundTaskIdentifier.invalid
        background = UIApplication.shared.beginBackgroundTask { UIApplication.shared.endBackgroundTask(background); background = .invalid }
        running[job.id] = Task {
            let report: @Sendable (Double) -> Void = { value in
                Task { @MainActor in if value.isFinite { self.update(job.id) { $0.progress = min(1, max($0.progress, value)) } } }
            }
            do {
                let made = try await Task.detached(priority: .userInitiated) { [work = job.work] in
                    try await Paths.cleaningUp {
                        let made = try await work(report)
                        for url in made.urls where Vault.holds(url) { Vault.protect(url) }
                        return made
                    }
                }.valueCancellingInner()
                UINotificationFeedbackGenerator().notificationOccurred(made.note == nil ? .success : .warning)
                if let text = made.note { note = note.map { $0 + "\n\n" + text } ?? text }
                let isHidden = job.isPrivate && !Vault.shared.isOpen
                if made.opens, !isHidden, let url = made.urls.first { open(url) } else { result = isHidden ? nil : made.urls.first }
            } catch is CancellationError {
            } catch AppError.needsPassword { askPassword(job, wasWrong: false)
            } catch AppError.wrongPassword { askPassword(job, wasWrong: true)
            } catch { if job.isPrivate, !Vault.shared.isOpen { fail("Something with a private file didn't work.", about: "") } else { fail(error.localizedDescription, about: job.name) } }
            if background != .invalid { UIApplication.shared.endBackgroundTask(background) }
            jobs.removeAll { $0.id == job.id }
            running[job.id] = nil
            version += 1
            startWaiting()
        }
    }

    /// The job at the front of each line: what's running now.
    var active: [Job] { Lane.allCases.compactMap { lane in jobs.first { $0.lane == lane } } }

    func cancel(_ job: Job) {
        if let task = running[job.id] { task.cancel() } else { jobs.removeAll { $0.id == job.id } }
    }

    /// Several files can fail in a row; none of the messages should get lost.
    private func fail(_ text: String, about name: String) {
        let line = name.isEmpty || text.contains(name) ? text : "\(name): \(text)"
        failure = failure.map { $0 + "\n\n" + line } ?? line
    }

    private func askPassword(_ job: Job, wasWrong: Bool) {
        guard !job.isPrivate || Vault.shared.isOpen else { return fail("A private file is locked with a password. Open Private and try again.", about: "") }
        guard let retry = job.retry else { return fail(AppError.needsPassword.localizedDescription, about: job.name) }
        let request = PasswordRequest(name: job.name, wasWrong: wasWrong, retry: retry, isPrivate: job.isPrivate)
        if passwordRequest == nil { passwordRequest = request } else { waitingForPassword.append(request) }
    }

    func passwordAnswered() {
        passwordRequest = nil
        guard !waitingForPassword.isEmpty else { return }
        // The alert has to finish closing before the next one can open.
        Task {
            try? await Task.sleep(nanoseconds: 600_000_000)
            if passwordRequest == nil, !waitingForPassword.isEmpty { passwordRequest = waitingForPassword.removeFirst() }
        }
    }

    // MARK: Actions

    /// Copies files in from other apps.
    func add(_ urls: [URL], thenOpen: Bool = false) {
        let folder = currentFolder
        enqueue(urls.count == 1 ? "Adding \(urls[0].lastPathComponent)" : "Adding \(urls.count) files", name: "") { _ in
            Made(urls: try urls.map { url in
                let scoped = url.startAccessingSecurityScopedResource()
                defer { if scoped { url.stopAccessingSecurityScopedResource() } }
                let target = Paths.unique(url.lastPathComponent, in: Paths.remaining(folder))
                var failed: NSError?, inner: Error?
                // The coordinator downloads iCloud files first.
                NSFileCoordinator().coordinate(readingItemAt: url, options: [], error: &failed) { source in
                    do { try FileManager.default.copyItem(at: source, to: target) } catch { inner = error }
                }
                if let error = failed ?? inner { throw error }
                // iOS leaves files sent by other apps in our Inbox; they'd take up space twice.
                if Paths.isInOurInbox(url) { try? FileManager.default.removeItem(at: url) }
                return target
            }, opens: thenOpen && urls.count == 1)
        }
    }

    func add(photos: [PhotosPickerItem]) {
        let folder = currentFolder
        enqueue(photos.count == 1 ? "Adding 1 item from Photos" : "Adding \(photos.count) items from Photos", name: "") { progress in
            var made: [URL] = []
            for (i, item) in photos.enumerated() {
                try Task.checkCancellation()
                guard let file = try await item.loadTransferable(type: PickedMedia.self) else { continue }
                let target = Paths.unique(file.url.lastPathComponent, in: Paths.remaining(folder))
                try FileManager.default.moveItem(at: file.url, to: target)
                made.append(target)
                progress(Double(i + 1) / Double(photos.count))
            }
            guard !made.isEmpty else { throw AppError.message("Nothing could be added from Photos.") }
            return Made(urls: made)
        }
    }

    /// Fetches picked things from a link. An `extent` means a whole part of a profile, which gets its own folder.
    func download(_ found: Downloader.Found, _ ids: [String], named name: String, extent: Downloader.Extent? = nil) {
        let here = currentFolder
        enqueue("Downloading \(name)", name: "", lane: .links) { _ in
            let clean = name.replacingOccurrences(of: "/", with: "-").trimmingCharacters(in: CharacterSet(charactersIn: ". "))
            if let extent {
                // The same folder every time, so "only new ones" adds to it.
                let home = here.appendingPathComponent(String(clean.prefix(80)), isDirectory: true)
                let isNew = !FileManager.default.fileExists(atPath: home.path)
                do {
                    let done = try await Downloader.fetch(found, ids, into: home, extent: extent)
                    if done.saved == 0, isNew { try? FileManager.default.removeItem(at: home) }
                    return Made(urls: done.saved > 0 || !isNew ? [home] : [], note: Self.summary(done, extent))
                } catch {
                    if isNew, (try? FileManager.default.contentsOfDirectory(atPath: home.path).isEmpty) == true { try? FileManager.default.removeItem(at: home) }
                    throw error
                }
            }
            let done = try await Downloader.fetch(found, ids, into: try Paths.temporary())
            let missing = done.failed > 0 ? "\(done.files.count) downloaded, \(done.failed) didn't work: \(done.reason)" : nil
            return Made(urls: try Self.keep(done.files, name: String(clean.prefix(80)), in: here), note: missing)
        }
    }

    /// Saves songs into Documents/Music, where the Files app sees them too. Albums and playlists get a folder.
    func keep(_ tunes: [Tune], as format: SongFormat, height: Int = 0, folder name: String? = nil, quietly: Bool = false, done: (() -> Void)? = nil) {
        let store = MusicStore.shared
        let wanted = tunes.filter { $0.plays && !$0.isLive && $0.source != "file" && store.file(of: $0)?.kind != format.rawValue }
        guard !wanted.isEmpty else { done?(); return quietly ? () : Player.shared.say(tunes.count == 1 ? "You already have this one." : "You already have all of these.") }
        let id = UUID()
        enqueue(wanted.count == 1 ? "Saving \(wanted[0].title)" : "Saving \(wanted.count) songs", name: "", lane: .music, id: id) { [weak self] _ in
            var home = Paths.documents.appendingPathComponent("Music", isDirectory: true)
            if let name {
                let clean = name.replacingOccurrences(of: "/", with: "-").trimmingCharacters(in: CharacterSet(charactersIn: ". "))
                home.appendPathComponent(clean.isEmpty ? "Songs" : String(clean.prefix(80)), isDirectory: true)
            }
            try FileManager.default.createDirectory(at: home, withIntermediateDirectories: true)
            var saved: [URL] = [], failed: [String] = [], reason = ""
            defer { if let done { Task { @MainActor in done() } } }
            for (n, tune) in wanted.enumerated() {
                try Task.checkCancellation()
                // A long list may outlast the Wi-Fi.
                if quietly, await !Offline.shared.mayFetch { break }
                await self?.step(id, n, wanted.count)
                do {
                    let folder = try Paths.temporary()
                    defer { try? FileManager.default.removeItem(at: folder) }
                    let made = try await Music.keep(tune, format: format.rawValue, height: height, numbered: name != nil && tune.number != nil, into: folder)
                    let file = URL(fileURLWithPath: made.file), target = Paths.unique(file.lastPathComponent, in: home)
                    try FileManager.default.moveItem(at: file, to: target)
                    saved.append(target)
                    await MainActor.run {
                        store.downloaded(tune, to: target, format: made.format, kind: format)
                        if made.item.id != tune.id { store.downloaded(made.item, to: target, format: made.format, kind: format) }
                    }
                    // So that everything about it is there without internet.
                    await Covers.keep(tune)
                    if format != .mp4 { _ = try? await Music.lyrics(tune) }
                } catch is CancellationError { throw CancellationError() } catch {
                    if wanted.count == 1, !quietly { throw error }
                    failed.append(tune.title)
                    reason = error.localizedDescription
                }
            }
            if quietly { return Made(urls: []) }
            guard let first = saved.first else { throw AppError.message(reason) }
            let note = failed.isEmpty ? nil : "\(saved.count) saved. \(failed.count) didn't work: \(failed.prefix(5).joined(separator: ", "))\(failed.count > 5 ? "…" : "").\n\n\(reason)"
            return Made(urls: [wanted.count == 1 ? first : home], note: note)
        }
    }

    private func step(_ id: UUID, _ part: Int, _ parts: Int) { update(id) { $0.part = part; $0.parts = parts } }

    nonisolated private static func summary(_ done: Downloader.Fetched, _ extent: Downloader.Extent) -> String? {
        var lines: [String] = []
        if done.stopped { lines.append("Stopped. \(done.saved) were saved and are in the folder.") }
        if done.failed > 0 { lines.append("\(done.failed) didn't work: \(done.reason)") }
        if done.saved == 0, done.skipped > 0 { lines.append("Nothing new: you already have all \(done.skipped).") }
        if done.saved == 0, done.skipped == 0, done.failed == 0 { lines.append("There was nothing to download here.") }
        if !lines.isEmpty, done.saved > 0, !done.stopped { lines.insert("\(done.saved) saved.", at: 0) }
        return lines.isEmpty ? nil : lines.joined(separator: "\n\n")
    }

    func move(_ urls: [URL], to folder: URL) {
        let hides = Vault.holds(folder)
        if hides { Vault.prepare() }
        for url in urls where url.deletingLastPathComponent().standardizedFileURL != folder.standardizedFileURL {
            let target = Paths.unique(url.lastPathComponent, in: folder)
            do { try FileManager.default.moveItem(at: url, to: target) } catch { fail(error.localizedDescription, about: url.lastPathComponent); continue }
            if hides || Vault.holds(url) { Vault.protect(target, hides) }
            if hides { MusicStore.shared.forget(url); MusicStore.shared.deleted(url) } else { MusicStore.shared.moved(url, to: target) }
            pinned(url, isNow: hides ? nil : target)
            if path.last == url { path.removeLast() }
        }
        result = nil
        version += 1
    }

    func convert(_ urls: [URL], to format: String, group: String, options: ConvertOptions) {
        for url in urls {
            let folder = url.deletingLastPathComponent(), name = url.lastPathComponent
            enqueue("Converting \(name) to \(format)", name: name, retry: { [weak self] password in
                var unlocked = options
                unlocked.password = password
                self?.convert([url], to: format, group: group, options: unlocked)
            }) { progress in
                let temp = try Paths.temporary()
                let made = try await Converter.convert(url, kind: FileKind.detect(url), to: format, group: group, options: options, into: temp, progress: progress)
                try Task.checkCancellation()
                return Made(urls: try Self.keep(made, name: Paths.stem(name), in: folder))
            }
        }
    }

    /// Moves finished files next to the original; several files get a folder of their own.
    nonisolated static func keep(_ made: [URL], name: String, in folder: URL) throws -> [URL] {
        let fm = FileManager.default, folder = Paths.remaining(folder)
        if made.count == 1 {
            let target = Paths.unique(made[0].lastPathComponent, in: folder)
            try fm.moveItem(at: made[0], to: target)
            return [target]
        }
        let home = Paths.unique(name, in: folder)
        try fm.createDirectory(at: home, withIntermediateDirectories: true)
        for item in made { try fm.moveItem(at: item, to: home.appendingPathComponent(item.lastPathComponent)) }
        return [home]
    }

    func extract(_ url: URL, only: Set<String>? = nil, password: String? = nil) {
        let folder = url.deletingLastPathComponent(), name = url.lastPathComponent
        enqueue("Extracting \(name)", name: name, retry: { [weak self] in self?.extract(url, only: only, password: $0) }) { progress in
            let temp = try Paths.temporary()
            let damage = try await Archive.extract(url, to: temp, password: password, only: only, progress: progress)
            let items = try FileManager.default.contentsOfDirectory(at: temp, includingPropertiesForKeys: nil)
            guard !items.isEmpty else { throw AppError.message("This archive is empty.") }
            return Made(urls: try Self.keep(items, name: Paths.stem(name), in: folder), note: damage?.summary)
        }
    }

    func compress(_ urls: [URL], format: String, options: ConvertOptions) {
        guard let first = urls.first else { return }
        let folder = first.deletingLastPathComponent()
        let name = urls.count == 1 ? Paths.stem(first.lastPathComponent) : "Archive"
        enqueue("Compressing \(urls.count) items", name: name) { progress in
            let target = try Paths.temporary().appendingPathComponent("\(name).\(format)")
            try await Archive.create(target, from: urls, format: format, password: options.newPassword, progress: progress)
            return Made(urls: try Self.keep([target], name: name, in: folder))
        }
    }

    func combine(_ urls: [URL]) {
        guard let first = urls.first else { return }
        enqueue("Making one PDF", name: "") { progress in
            let target = try Paths.temporary().appendingPathComponent("Combined.pdf")
            try await Converter.combine(urls, to: target, progress: progress)
            return Made(urls: try Self.keep([target], name: "Combined", in: first.deletingLastPathComponent()))
        }
    }

    /// Into the trash, for 30 days. What's private goes at once, because everybody can look into the trash.
    func delete(_ urls: [URL]) {
        for url in urls {
            do {
                if Vault.holds(url) { try FileManager.default.removeItem(at: url); continue }
                try Trash.shared.put(url, songs: try? JSONEncoder().encode(MusicStore.shared.downloads(at: url)))
                MusicStore.shared.deleted(url)
                pinned(url, isNow: nil)
            } catch { failure = error.localizedDescription }
        }
        if let result, urls.contains(result) { self.result = nil }
        version += 1
    }

    func restore(_ items: [Trash.Item]) {
        for item in items {
            do {
                let url = try Trash.shared.restore(item)
                guard let songs = item.songs, let mine = try? JSONDecoder().decode([String: MusicStore.Download].self, from: songs) else { continue }
                MusicStore.shared.restored(mine, from: item.path, to: url)
            } catch { fail(error.localizedDescription, about: item.name) }
        }
        version += 1
    }

    /// For good.
    func empty(_ items: [Trash.Item]) {
        Task {
            await Task.detached(priority: .userInitiated) { Trash.shared.remove(items) }.value
            version += 1
        }
    }

    func duplicate(_ urls: [URL]) {
        enqueue(urls.count == 1 ? "Duplicating \(urls[0].lastPathComponent)" : "Duplicating \(urls.count) items", name: "") { _ in
            Made(urls: try urls.map { url in
                let target = Paths.unique(url.lastPathComponent, in: url.deletingLastPathComponent())
                try FileManager.default.copyItem(at: url, to: target)
                return target
            })
        }
    }

    // MARK: Cutting

    func cut(_ url: URL, _ part: Cut, exact: Bool, sound: Bool) {
        let folder = url.deletingLastPathComponent(), name = url.lastPathComponent
        enqueue("Cutting \(name)", name: name) { progress in
            let made = try await Media.cut(url, part, exact: exact, sound: sound, into: try Paths.temporary(), progress: progress)
            return Made(urls: try Self.keep([made], name: name, in: folder))
        }
    }

    func ringtone(_ url: URL, _ part: Cut) {
        let folder = url.deletingLastPathComponent(), name = url.lastPathComponent
        enqueue("Making a ringtone", name: name) { progress in
            let made = try Paths.temporary().appendingPathComponent(Paths.stem(name) + ".m4r")
            try await Media.convert(url, to: made, ext: "m4r", quality: .best, part: part.atMost(30), progress: progress)
            return Made(urls: try Self.keep([made], name: name, in: folder))
        }
    }

    func still(_ url: URL, at time: Double) {
        let folder = url.deletingLastPathComponent(), name = url.lastPathComponent
        enqueue("Saving a picture", name: name) { _ in
            let made = try Paths.temporary().appendingPathComponent(Paths.stem(name) + ".jpg")
            try await Media.still(url, at: time, to: made)
            return Made(urls: try Self.keep([made], name: name, in: folder))
        }
    }

    // MARK: Pictures

    func edit(_ url: URL, _ edit: PictureEdit, over: Bool) {
        let folder = url.deletingLastPathComponent(), name = url.lastPathComponent
        enqueue("Saving \(name)", name: name) { _ in
            let made = try await edit.save(url, into: try Paths.temporary())
            return Made(urls: over ? [try Self.replace(url, with: made)] : try Self.keep([made], name: name, in: folder))
        }
    }

    // MARK: Pages

    /// Makes a PDF of what was just scanned.
    func save(_ paper: Paper) {
        let folder = currentFolder, name = ScanPages.name(), count = paper.count
        enqueue("Saving \(name)", name: name) { progress in
            let home = try Paths.temporary(), made = home.appendingPathComponent(name)
            var pages: [URL] = []
            for n in 0..<count {
                try Task.checkCancellation()
                let picture = await paper.picture(n), page = home.appendingPathComponent("\(n).jpg")
                try autoreleasepool { try ScanPages.write(picture, to: page) }
                pages.append(page)
                progress(Double(n + 1) / Double(count) * 0.9)
            }
            try ScanPages.join(pages, to: made)
            return Made(urls: try Self.keep([made], name: name, in: folder))
        }
    }

    /// Writes a PDF with these pages. All of them, or only some for one of their own.
    func savePages(_ url: URL, _ source: PageSource, _ pages: [PageStack.Page], password: String?, over: Bool, name: String) {
        guard !pages.isEmpty else { return }
        let folder = url.deletingLastPathComponent()
        enqueue("Saving \(name)", name: name) { _ in
            let made = try Paths.temporary().appendingPathComponent(name)
            try await source.write(pages, to: made, password: password)
            return Made(urls: over ? [try Self.replace(url, with: made)] : try Self.keep([made], name: name, in: folder))
        }
    }

    /// Puts something new where a file was. That one goes into the trash, or away when it's private.
    nonisolated static func replace(_ url: URL, with made: URL) throws -> URL {
        let fm = FileManager.default, folder = url.deletingLastPathComponent()
        if Vault.holds(url) {
            // First the new one, so that there's never none.
            let target = Paths.unique(made.lastPathComponent, in: folder)
            try fm.moveItem(at: made, to: target)
            try fm.removeItem(at: url)
            let own = folder.appendingPathComponent(made.lastPathComponent)
            guard target != own, !fm.fileExists(atPath: own.path) else { return target }
            try fm.moveItem(at: target, to: own)
            return own
        }
        let old = try Trash.shared.put(url), target = Paths.unique(made.lastPathComponent, in: folder)
        do { try fm.moveItem(at: made, to: target) } catch { _ = try? Trash.shared.restore(old); throw error }
        return target
    }

    // MARK: At the top

    func isPinned(_ url: URL) -> Bool { Paths.inside(url, Paths.documents).map(pins.contains) ?? false }
    func togglePin(_ url: URL) {
        guard let place = Paths.inside(url, Paths.documents), !place.isEmpty else { return }
        if pins.remove(place) == nil { pins.insert(place) }
    }
    /// A file or a folder is somewhere else now, or gone.
    private func pinned(_ old: URL, isNow new: URL?) {
        guard let from = Paths.inside(old, Paths.documents), !from.isEmpty else { return }
        let to = new.flatMap { Paths.inside($0, Paths.documents) }
        let next = Set(pins.compactMap { pin -> String? in
            guard pin == from || pin.hasPrefix(from + "/") else { return pin }
            return to.map { $0 + pin.dropFirst(from.count) }
        })
        if next != pins { pins = next }
    }

    // MARK: Private

    /// The app is left, which closes it: nothing from it stays on screen.
    func leavePrivate() {
        // Paper that was meant for Private would end up outside.
        if tool?.id == Tool.scan.id, Vault.holds(currentFolder) { tool = nil }
        if let first = path.firstIndex(where: { Vault.holds($0) }) { path.removeSubrange(first...); isSelecting = false }
        if converting?.isPrivate == true { converting = nil }
        if moving?.isPrivate == true { moving = nil }
        if informing?.isPrivate == true { informing = nil }
        if let file = tool?.file, Vault.holds(file) { tool = nil }
        if let result, Vault.holds(result) { self.result = nil }
        // The questions for passwords have names of files in them.
        if passwordRequest?.isPrivate == true { passwordRequest = nil }
        waitingForPassword.removeAll(where: \.isPrivate)
    }

    func rename(_ url: URL, to name: String) {
        let clean = name.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: "/", with: "-")
        guard !clean.isEmpty, clean != url.lastPathComponent, !clean.hasPrefix(".") else { return }
        let target = Paths.unique(clean, in: url.deletingLastPathComponent())
        do { try FileManager.default.moveItem(at: url, to: target); MusicStore.shared.moved(url, to: target); pinned(url, isNow: target) } catch { failure = error.localizedDescription }
        version += 1
    }

    func newFolder() {
        do { try FileManager.default.createDirectory(at: Paths.unique("New Folder", in: currentFolder), withIntermediateDirectories: true) } catch { failure = error.localizedDescription }
        version += 1
    }
}

extension Task where Failure == Error {
    /// Awaits a detached task and passes our own cancellation on to it.
    func valueCancellingInner() async throws -> Success {
        try await withTaskCancellationHandler { try await value } onCancel: { cancel() }
    }
}

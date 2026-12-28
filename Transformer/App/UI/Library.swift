import PhotosUI
import SwiftUI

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

    struct Job: Identifiable {
        let id = UUID()
        let title: String
        let work: Work
        let name: String
        var retry: ((String) -> Void)?
    }
    struct Selection: Identifiable { let id = UUID(); let urls: [URL] }
    struct PasswordRequest { let name: String; let wasWrong: Bool; let retry: (String) -> Void }

    @Published var path: [URL] = []
    @Published var jobs: [Job] = []
    @Published var progress = 0.0
    @Published var result: URL?
    @Published var failure: String?
    @Published var note: String?
    @Published var passwordRequest: PasswordRequest?
    private var waitingForPassword: [PasswordRequest] = []
    @Published var moving: Selection?
    @Published var converting: Selection?
    /// Bumped whenever files change, so open folders reload.
    @Published var version = 0

    private var running: Task<Void, Never>?

    /// Where new files go: the folder on screen.
    var currentFolder: URL {
        guard let last = path.last else { return Paths.documents }
        return FileKind.quick(last) == .folder ? last : last.deletingLastPathComponent()
    }

    func open(_ url: URL) {
        result = nil
        if path.last != url { path.append(url) }
    }

    // MARK: Queue

    private func enqueue(_ title: String, name: String, retry: ((String) -> Void)? = nil, _ work: @escaping Work) {
        jobs.append(Job(title: title, work: work, name: name, retry: retry))
        if jobs.count == 1 { runNext() }
    }

    private func runNext() {
        guard let job = jobs.first else { UIApplication.shared.isIdleTimerDisabled = false; return }
        progress = 0
        result = nil
        UIApplication.shared.isIdleTimerDisabled = true
        // Finish what we can if the user switches apps.
        var background = UIBackgroundTaskIdentifier.invalid
        background = UIApplication.shared.beginBackgroundTask { UIApplication.shared.endBackgroundTask(background); background = .invalid }
        running = Task {
            let report: @Sendable (Double) -> Void = { value in Task { @MainActor in if value.isFinite { self.progress = min(1, max(self.progress, value)) } } }
            do {
                let made = try await Task.detached(priority: .userInitiated) { [work = job.work] in
                    try await Paths.cleaningUp { try await work(report) }
                }.valueCancellingInner()
                UINotificationFeedbackGenerator().notificationOccurred(made.note == nil ? .success : .warning)
                note = made.note
                if made.opens, let url = made.urls.first { open(url) } else { result = made.urls.first }
            } catch is CancellationError {
            } catch AppError.needsPassword { askPassword(job, wasWrong: false)
            } catch AppError.wrongPassword { askPassword(job, wasWrong: true)
            } catch { fail(error.localizedDescription, about: job.name) }
            if background != .invalid { UIApplication.shared.endBackgroundTask(background) }
            jobs.removeFirst()
            version += 1
            runNext()
        }
    }

    func cancel() { running?.cancel() }

    /// Several files can fail in a row; none of the messages should get lost.
    private func fail(_ text: String, about name: String) {
        let line = name.isEmpty || text.contains(name) ? text : "\(name): \(text)"
        failure = failure.map { $0 + "\n\n" + line } ?? line
    }

    private func askPassword(_ job: Job, wasWrong: Bool) {
        guard let retry = job.retry else { return fail(AppError.needsPassword.localizedDescription, about: job.name) }
        let request = PasswordRequest(name: job.name, wasWrong: wasWrong, retry: retry)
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
                let target = Paths.unique(url.lastPathComponent, in: folder)
                var failed: NSError?, inner: Error?
                // The coordinator downloads iCloud files first.
                NSFileCoordinator().coordinate(readingItemAt: url, options: [], error: &failed) { source in
                    do { try FileManager.default.copyItem(at: source, to: target) } catch { inner = error }
                }
                if let error = failed ?? inner { throw error }
                // iOS leaves files sent by other apps in our Inbox; they'd take up space twice.
                if url.path.contains("/Documents/Inbox/") { try? FileManager.default.removeItem(at: url) }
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
                let target = Paths.unique(file.url.lastPathComponent, in: folder)
                try FileManager.default.moveItem(at: file.url, to: target)
                made.append(target)
                progress(Double(i + 1) / Double(photos.count))
            }
            guard !made.isEmpty else { throw AppError.message("Nothing could be added from Photos.") }
            return Made(urls: made)
        }
    }

    func move(_ urls: [URL], to folder: URL) {
        for url in urls where url.deletingLastPathComponent().standardizedFileURL != folder.standardizedFileURL {
            do { try FileManager.default.moveItem(at: url, to: Paths.unique(url.lastPathComponent, in: folder)) } catch { fail(error.localizedDescription, about: url.lastPathComponent) }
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
    nonisolated private static func keep(_ made: [URL], name: String, in folder: URL) throws -> [URL] {
        let fm = FileManager.default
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

    func delete(_ urls: [URL]) {
        for url in urls { do { try FileManager.default.removeItem(at: url) } catch { failure = error.localizedDescription } }
        if let result, urls.contains(result) { self.result = nil }
        version += 1
    }

    func rename(_ url: URL, to name: String) {
        let clean = name.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: "/", with: "-")
        guard !clean.isEmpty, clean != url.lastPathComponent, !clean.hasPrefix(".") else { return }
        do { try FileManager.default.moveItem(at: url, to: Paths.unique(clean, in: url.deletingLastPathComponent())) } catch { failure = error.localizedDescription }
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

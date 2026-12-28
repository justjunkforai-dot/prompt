import Foundation

/// FFmpeg and 7-Zip are command-line programs compiled into the app. Both keep global state,
/// so they run one at a time, each on its own big-stack thread.
enum Engine {
    private static let queue = DispatchQueue(label: "engine")

    static func run(_ arguments: [String], start: @escaping (Int32, UnsafeMutablePointer<UnsafeMutablePointer<CChar>?>) -> Int32,
                    cancel: @escaping () -> Void, tick: @escaping () -> Void = {}) async throws -> Int32 {
        let cancelled = Flag()
        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { (done: CheckedContinuation<Int32, Error>) in
                queue.async {
                    let status = runNow(arguments, start: start, cancel: cancel, tick: tick, cancelled: cancelled)
                    if cancelled.isSet { done.resume(throwing: CancellationError()) } else { done.resume(returning: status) }
                }
            }
        } onCancel: { cancelled.set() }
    }

    /// Blocking variant. Never call it on the main thread.
    static func runBlocking(_ arguments: [String], start: @escaping (Int32, UnsafeMutablePointer<UnsafeMutablePointer<CChar>?>) -> Int32) -> Int32 {
        queue.sync { runNow(arguments, start: start, cancel: {}, tick: {}, cancelled: Flag()) }
    }

    private static func runNow(_ arguments: [String], start: @escaping (Int32, UnsafeMutablePointer<UnsafeMutablePointer<CChar>?>) -> Int32,
                               cancel: @escaping () -> Void, tick: @escaping () -> Void, cancelled: Flag) -> Int32 {
        if cancelled.isSet { return -1 }
        let timer = DispatchSource.makeTimerSource(queue: .global())
        timer.schedule(deadline: .now() + 0.2, repeating: 0.2)
        timer.setEventHandler {
            // Re-sent until it sticks, in case the cancel arrived while the engine was still starting.
            if cancelled.isSet { cancel() }
            tick()
        }
        timer.resume()
        var status: Int32 = 0
        let finished = DispatchSemaphore(value: 0)
        let thread = Thread {
            var argv: [UnsafeMutablePointer<CChar>?] = arguments.map { strdup($0) } + [nil]
            let owned = argv
            status = start(Int32(arguments.count), &argv)
            owned.forEach { free($0) }
            finished.signal()
        }
        thread.stackSize = 8 << 20
        thread.start()
        finished.wait()
        timer.cancel()
        return status
    }
}

final class Flag: @unchecked Sendable {
    private let lock = NSLock()
    private var value = false
    var isSet: Bool { lock.lock(); defer { lock.unlock() }; return value }
    func set() { lock.lock(); value = true; lock.unlock() }
}

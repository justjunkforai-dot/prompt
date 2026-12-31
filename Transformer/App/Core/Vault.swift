import Combine
import LocalAuthentication
import UIKit

/// The private folder. It's in the app's inner storage, where neither the Files app nor a computer can look, and iOS keeps
/// its files encrypted while the phone is locked. It opens for the owner and closes as soon as the app is left.
@MainActor
final class Vault: ObservableObject {
    static let shared = Vault()
    nonisolated static let home = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("private", isDirectory: true)

    @Published private(set) var isOpen = false
    /// The app isn't in front, and iOS may be taking the picture for its list of open apps.
    @Published private(set) var isCovered = false
    private var watching: Set<AnyCancellable> = []

    private init() {
        let center = NotificationCenter.default
        center.publisher(for: UIApplication.didEnterBackgroundNotification).sink { [weak self] _ in self?.close() }.store(in: &watching)
        center.publisher(for: UIApplication.willResignActiveNotification).sink { [weak self] _ in self?.isCovered = true }.store(in: &watching)
        center.publisher(for: UIApplication.didBecomeActiveNotification).sink { [weak self] _ in self?.isCovered = false }.store(in: &watching)
    }

    /// Asks who's there. Nil when it's open, otherwise what to say, which is nothing when the user changed their mind.
    func open() async -> String? {
        #if DEBUG
        // There's no face in the simulator.
        if ProcessInfo.processInfo.arguments.contains("-open-private") { Self.prepare(); isOpen = true; return nil }
        #endif
        let context = LAContext()
        guard context.canEvaluatePolicy(.deviceOwnerAuthentication, error: nil) else { return "Private opens with Face ID, Touch ID or the code of your iPhone. Set one of them up in the iPhone's settings first." }
        do {
            guard try await context.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: "Opens your private folder.") else { return "" }
            Self.prepare()
            isOpen = true
            return nil
        } catch {
            let quiet: [LAError.Code] = [.userCancel, .appCancel, .systemCancel]
            if let code = (error as? LAError)?.code, quiet.contains(code) { return "" }
            return error.localizedDescription
        }
    }

    func close() { isOpen = false }

    // MARK: Files

    nonisolated static func holds(_ url: URL) -> Bool { Paths.inside(url, home) != nil }

    /// New files in it are protected like the folder.
    nonisolated static func prepare() {
        try? FileManager.default.createDirectory(at: home, withIntermediateDirectories: true, attributes: [.protectionKey: FileProtectionType.complete])
    }

    /// Files bring their protection along when they're moved, so it's changed for each of them.
    nonisolated static func protect(_ url: URL, _ on: Bool = true) {
        let fm = FileManager.default, kind: FileProtectionType = on ? .complete : .completeUntilFirstUserAuthentication
        let inner: [String] = (fm.enumerator(atPath: url.path)?.allObjects as? [String] ?? []).map { url.path + "/" + $0 }
        for path in [url.path] + inner { try? fm.setAttributes([.protectionKey: kind], ofItemAtPath: path) }
    }
}

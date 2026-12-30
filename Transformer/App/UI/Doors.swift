import AppIntents
import SwiftUI

/// Ways into the app from outside: the menu on its icon, Shortcuts, Siri, and links from other apps.
@MainActor
final class Doors: ObservableObject {
    static let shared = Doors()

    enum Way: Equatable {
        case mix, liked, search, paste, download(String), listen(String)

        /// "mix", "listen:https://…", or just an address, which is something to download.
        init?(_ text: String) {
            let text = text.trimmingCharacters(in: .whitespacesAndNewlines)
            switch text.trimmingCharacters(in: CharacterSet(charactersIn: "/")).lowercased() {
            case "": return nil
            case "mix": self = .mix
            case "liked": self = .liked
            case "search": self = .search
            case "paste": self = .paste
            default:
                for (word, isMusic) in [("listen:", true), ("download:", false)] where text.lowercased().hasPrefix(word) {
                    let address = String(text.dropFirst(word.count))
                    guard !address.isEmpty else { return nil }
                    self = isMusic ? .listen(address) : .download(address)
                    return
                }
                self = .download(text)
            }
        }
    }

    /// Where somebody wants to go. It waits here until there's a screen.
    @Published private(set) var way: Way?

    func open(_ text: String) { if let new = Way(text) { way = new } }
    func open(_ new: Way) { way = new }

    func enter(_ way: Way, _ library: Library) {
        self.way = nil
        let player = Player.shared
        switch way {
        case .mix, .liked:
            let choice: MusicChoice = way == .mix ? .mix : .liked, tunes = choice.tunes
            library.tab = .music
            // The first time there's nothing to play yet, but there's a place where it begins.
            guard !tunes.isEmpty else { library.music = way == .mix ? [] : [.liked]; return player.isOpen = false }
            Task {
                // Right after the start nobody has looked yet what's on the phone.
                await Offline.shared.lookNow()
                player.play(tunes, shuffled: way == .liked)
            }
        case .search:
            player.isOpen = false
            library.tab = .music
            library.music = [.search]
        case .paste:
            player.isOpen = false
            let text = UIPasteboard.general.hasStrings ? UIPasteboard.general.string?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "" : ""
            library.linking = .init(address: text.lowercased().hasPrefix("http") ? text : "")
        case .download(let address):
            player.isOpen = false
            library.linking = .init(address: address)
        case .listen(let address):
            player.isOpen = false
            library.tab = .music
            library.music = [.link(address)]
        }
    }
}

/// Hears what was chosen on the app's icon.
final class Porter: NSObject, UIApplicationDelegate {
    func application(_ application: UIApplication, configurationForConnecting session: UISceneSession, options: UIScene.ConnectionOptions) -> UISceneConfiguration {
        if let item = options.shortcutItem { Doors.shared.open(item.type) }
        let scene = UISceneConfiguration(name: nil, sessionRole: session.role)
        scene.delegateClass = ScenePorter.self
        return scene
    }
}

final class ScenePorter: NSObject, UIWindowSceneDelegate {
    func windowScene(_ windowScene: UIWindowScene, performActionFor item: UIApplicationShortcutItem, completionHandler: @escaping (Bool) -> Void) {
        Doors.shared.open(item.type)
        completionHandler(true)
    }
}

// MARK: Building blocks for the Shortcuts app. A shortcut can sit in the share menu of every other app.

struct PlayLinkIntent: AppIntent {
    static var title: LocalizedStringResource = "Play a link"
    static var description = IntentDescription("Opens a song, album or playlist from a link to YouTube, SoundCloud, Spotify and others in the Music tab.")
    static var openAppWhenRun = true
    @Parameter(title: "Link") var link: URL
    @MainActor func perform() async throws -> some IntentResult { Doors.shared.open(.listen(link.absoluteString)); return .result() }
}

struct DownloadLinkIntent: AppIntent {
    static var title: LocalizedStringResource = "Download a link"
    static var description = IntentDescription("Shows what can be downloaded from a link, like a video, a picture or a profile.")
    static var openAppWhenRun = true
    @Parameter(title: "Link") var link: URL
    @MainActor func perform() async throws -> some IntentResult { Doors.shared.open(.download(link.absoluteString)); return .result() }
}

struct LikeSongIntent: AppIntent {
    static var title: LocalizedStringResource = "Like this song"
    static var description = IntentDescription("Likes the song that's playing.")
    @MainActor func perform() async throws -> some IntentResult & ProvidesDialog {
        guard let tune = Player.shared.tune else { throw SpokenProblem(text: "Nothing is playing.") }
        if !MusicStore.shared.likes(tune) { MusicStore.shared.toggleLike(tune) }
        Player.shared.tellSystem()
        return .result(dialog: "“\(tune.title)” is in your liked songs.")
    }
}

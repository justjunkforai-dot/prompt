import AppIntents
import Foundation

/// A button on a widget. iOS wakes the app in the background for it, which then does what the word says.
/// This file is part of the app and of the widgets, but only the app can do anything.
@available(iOS 17.0, *)
struct PressIntent: AudioPlaybackIntent {
    static var title: LocalizedStringResource = "Widget button"
    static var isDiscoverable = false
    static var authenticationPolicy: IntentAuthenticationPolicy = .alwaysAllowed
    @Parameter(title: "What") var what: String

    init() {}
    init(_ what: String) { self.what = what }

    @MainActor func perform() async throws -> some IntentResult {
        #if !WIDGETS
        await WidgetFeed.shared.press(what)
        #endif
        return .result()
    }
}

/// A button that opens the app at a certain place. It takes the same words as links that begin with "transformer:".
@available(iOS 17.0, *)
struct GoIntent: AppIntent {
    static var title: LocalizedStringResource = "Open Transformer"
    static var isDiscoverable = false
    static var openAppWhenRun = true
    @Parameter(title: "Place") var place: String

    init() {}
    init(_ place: String) { self.place = place }

    @MainActor func perform() async throws -> some IntentResult {
        #if !WIDGETS
        Doors.shared.open(place)
        #endif
        return .result()
    }
}

/// The switch in Control Center.
@available(iOS 18.0, *)
struct PlayingIntent: SetValueIntent, AudioPlaybackIntent {
    static var title: LocalizedStringResource = "Play or pause Transformer"
    static var isDiscoverable = false
    static var authenticationPolicy: IntentAuthenticationPolicy = .alwaysAllowed
    @Parameter(title: "Playing") var value: Bool

    init() {}

    @MainActor func perform() async throws -> some IntentResult {
        #if !WIDGETS
        await WidgetFeed.shared.press(value ? "play" : "pause")
        #endif
        return .result()
    }
}

@available(iOS 18.0, *)
struct FeelingIntent: SetValueIntent {
    static var title: LocalizedStringResource = "Feel the music"
    static var isDiscoverable = false
    @Parameter(title: "On") var value: Bool

    init() {}

    @MainActor func perform() async throws -> some IntentResult {
        #if !WIDGETS
        await WidgetFeed.shared.press(value ? "feel" : "numb")
        #endif
        return .result()
    }
}

/// What the quick buttons can do. The user chooses which ones are on the widget.
enum Quick: String, CaseIterable, Codable, Identifiable, AppEnum {
    case search, mix, liked, link, phone, weekly, often, files

    var id: String { rawValue }
    static var typeDisplayRepresentation: TypeDisplayRepresentation = "Button"
    static var caseDisplayRepresentations: [Quick: DisplayRepresentation] = [
        .search: "Search music", .mix: "Play my mix", .liked: "Shuffle liked songs", .link: "Paste a link",
        .phone: "Shuffle downloads", .weekly: "Play discoveries", .often: "Play favourites", .files: "Files",
    ]
    var name: String {
        switch self {
        case .search: return "Search"
        case .mix: return "My mix"
        case .liked: return "Liked"
        case .link: return "Paste link"
        case .phone: return "Downloads"
        case .weekly: return "Discover"
        case .often: return "Favourites"
        case .files: return "Files"
        }
    }
    var symbol: String {
        switch self {
        case .search: return "magnifyingglass"
        case .mix: return "play.fill"
        case .liked: return "heart.fill"
        case .link: return "link"
        case .phone: return "arrow.down.circle.fill"
        case .weekly: return "sparkles"
        case .often: return "repeat"
        case .files: return "folder.fill"
        }
    }
    /// These start music without opening the app.
    var plays: Bool { ![.search, .link, .files].contains(self) }
    /// Where it leads when it opens the app, also when there's nothing to play yet.
    var door: String {
        switch self {
        case .search: return "search"
        case .link: return "paste"
        case .files: return "files"
        case .liked: return "likes"
        case .phone: return "downloads"
        case .mix, .weekly, .often: return "music"
        }
    }
}

/// Which widget is which. Never changed: iOS remembers the widgets on the Home Screen by these.
enum WidgetKind {
    static let now = "now", vinyl = "vinyl", mixes = "mixes", fresh = "fresh", quick = "quick", quickLock = "quick-lock"
    static let playControl = "control-play", feelControl = "control-haptics"
}

import AppIntents

/// "Hey Siri, play my mix in Transformer", and building blocks for the Shortcuts app.
enum MusicChoice: String, AppEnum {
    case mix, liked, weekly, often, phone
    static var typeDisplayRepresentation: TypeDisplayRepresentation = "Music"
    static var caseDisplayRepresentations: [MusicChoice: DisplayRepresentation] = [
        .mix: "my mix", .liked: "my liked songs", .weekly: "my discoveries", .often: "my favourites", .phone: "my downloads"
    ]

    @MainActor var tunes: [Tune] {
        let mine = ForYou.shared, store = MusicStore.shared
        switch self {
        case .mix: return mine.page.mixes.first?.tunes ?? mine.page.quick
        case .liked: return store.all.liked.filter(\.plays)
        case .weekly: return mine.page.weekly?.tunes ?? []
        case .often: return mine.onRepeat.isEmpty ? store.mostPlayed : mine.onRepeat
        case .phone: return Offline.shared.songs
        }
    }
}

/// Siri only reads out messages of this kind; for others it says that something went wrong.
struct SpokenProblem: Error, CustomLocalizedStringResourceConvertible {
    var text: String
    var localizedStringResource: LocalizedStringResource { "\(text)" }
}

struct PlayMusicIntent: AppIntent {
    static var title: LocalizedStringResource = "Play my music"
    static var description = IntentDescription("Plays a mix, your liked songs, or what's on this iPhone.")
    static var openAppWhenRun = true
    @Parameter(title: "Music", default: .mix) var choice: MusicChoice

    @MainActor func perform() async throws -> some IntentResult {
        // Right after the start nobody has looked yet what's on the phone.
        await Offline.shared.lookNow()
        let tunes = choice.tunes
        guard !tunes.isEmpty else { throw SpokenProblem(text: "There's nothing in there yet. Play and like some songs first.") }
        Player.shared.play(tunes, shuffled: choice != .mix && choice != .weekly)
        return .result()
    }
}

struct PlaySongIntent: AppIntent {
    static var title: LocalizedStringResource = "Play a song"
    static var description = IntentDescription("Finds a song by its name and plays it, and similar songs after it.")
    static var openAppWhenRun = true
    @Parameter(title: "Song or artist", requestValueDialog: "What do you want to hear?") var name: String

    @MainActor func perform() async throws -> some IntentResult {
        let page: MusicPage
        do { page = try await Music.search(name, "songs") } catch { throw SpokenProblem(text: error.localizedDescription) }
        guard let tune = page.shelves.flatMap(\.items).first(where: \.plays) else { throw SpokenProblem(text: "Nothing was found for “\(name)”.") }
        Player.shared.play([tune])
        return .result()
    }
}

struct PauseMusicIntent: AppIntent {
    static var title: LocalizedStringResource = "Pause or go on"
    static var description = IntentDescription("Pauses the music, or goes on where it stopped.")
    @MainActor func perform() async throws -> some IntentResult { Player.shared.toggle(); return .result() }
}

struct NextSongIntent: AppIntent {
    static var title: LocalizedStringResource = "Next song"
    static var description = IntentDescription("Skips to the next song.")
    @MainActor func perform() async throws -> some IntentResult { Player.shared.next(); return .result() }
}

struct HapticsIntent: AppIntent {
    static var title: LocalizedStringResource = "Music Haptics on or off"
    static var description = IntentDescription("Switches the taps that go with the music in Transformer.")
    @MainActor func perform() async throws -> some IntentResult { MusicHaptics.shared.isOn.toggle(); return .result() }
}

struct TransformerShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: PlayMusicIntent(), phrases: ["Play \(\.$choice) in \(.applicationName)", "Play music in \(.applicationName)"], shortTitle: "Play my music", systemImageName: "play.fill")
        AppShortcut(intent: PlaySongIntent(), phrases: ["Play a song in \(.applicationName)", "Find a song in \(.applicationName)"], shortTitle: "Play a song", systemImageName: "magnifyingglass")
        AppShortcut(intent: NextSongIntent(), phrases: ["Next song in \(.applicationName)", "Skip in \(.applicationName)"], shortTitle: "Next song", systemImageName: "forward.fill")
        AppShortcut(intent: LikeSongIntent(), phrases: ["Like this song in \(.applicationName)"], shortTitle: "Like this song", systemImageName: "heart.fill")
        AppShortcut(intent: HapticsIntent(), phrases: ["Music haptics in \(.applicationName)", "Feel the music in \(.applicationName)"], shortTitle: "Music Haptics", systemImageName: "hand.tap")
    }
}

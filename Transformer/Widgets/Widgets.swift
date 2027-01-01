import AppIntents
import SwiftUI
import WidgetKit

@main
struct AllWidgets: WidgetBundle {
    var body: some Widget {
        VinylWidget()
        NowWidget()
        MixesWidget()
        FreshWidget()
        QuickWidget()
        QuickLockWidget()
        Controls().body
    }
}

struct Controls: WidgetBundle {
    var body: some Widget {
        PlayControl()
        NextControl()
        MixControl()
        LikedControl()
        SearchControl()
        LinkControl()
        FeelControl()
    }
}

// MARK: Where they get what they show

struct Moment: TimelineEntry {
    var date: Date
    var board: Board?
}

struct Teller: TimelineProvider {
    /// Into how many steps a song is divided, for what has to be somewhere else as it goes on.
    var steps = 1

    func placeholder(in context: Context) -> Moment { Moment(date: Date(), board: .sample) }

    func getSnapshot(in context: Context, completion: @escaping (Moment) -> Void) {
        let isShop = context.isPreview
        Task { completion(Moment(date: Date(), board: await Self.look(isShop))) }
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<Moment>) -> Void) {
        let isShop = context.isPreview
        Task {
            let line = Self.line(await Self.look(isShop), steps: steps)
            #if DEBUG
            let now = line.entries.first?.board?.now
            Diary.note("\(context.family) asks: \(now?.song.title ?? "nothing"), playing \(now?.isPlaying ?? false), moving \(now?.isMoving ?? false), cover \(now?.song.cover?.count ?? 0), \(line.entries.count) entries")
            #endif
            completion(line)
        }
    }

    /// Where widgets are chosen, an empty one says nothing about what it's for.
    static func look(_ isShop: Bool) async -> Board? {
        let board = await Mailbox.latest()
        return isShop && board?.now == nil ? .sample : board
    }

    /// The app says when something changes. If it doesn't any more, the music is over when the song is.
    static func line(_ board: Board?, steps: Int = 1) -> Timeline<Moment> {
        let start = Date()
        var moments = [Moment(date: start, board: board)]
        if var later = board, let now = later.now, now.isPlaying, let ends = now.ends {
            // Turning in steps takes many layers, and iOS doesn't give widgets much room.
            let steps = board?.inSteps == true ? min(steps, 4) : steps
            let left = ends.timeIntervalSince(start), each = max(12, now.length / Double(steps))
            if steps > 1, left > each { for n in 1...Int(left / each) { moments.append(Moment(date: start.addingTimeInterval(Double(n) * each), board: board)) } }
            later.now?.isPlaying = false
            later.now?.isMoving = false
            later.now?.time = 0
            moments.append(Moment(date: max(ends, start).addingTimeInterval(20), board: later))
        }
        return Timeline(entries: moments, policy: .after((moments.last?.date ?? start).addingTimeInterval(4 * 3600)))
    }
}

extension WidgetFamily {
    var face: FaceSize { self == .systemSmall ? .small : self == .systemMedium ? .medium : .large }
}

// MARK: Home Screen

struct VinylWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: WidgetKind.vinyl, provider: Teller(steps: 12)) { VinylRoom(moment: $0) }
            .configurationDisplayName("Record player")
            .description("Your song as a record that turns while it plays, with the cover in the middle.")
            .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
            .contentMarginsDisabled()
    }
}

private struct VinylRoom: View {
    let moment: Moment
    @Environment(\.widgetFamily) private var family

    var body: some View {
        face
            .containerBackground(for: .widget) { FaceBackground(song: moment.board?.now?.song, isAlive: moment.board?.now?.isMoving == true) }
            .widgetURL(Face.door("player"))
    }

    @ViewBuilder private var face: some View {
        #if DEBUG
        if SpinLab.isOpen, family == .systemLarge { SpinLab(now: moment.board?.now) } else { VinylFace(board: moment.board, size: family.face, date: moment.date) }
        #else
        VinylFace(board: moment.board, size: family.face, date: moment.date)
        #endif
    }
}

struct NowWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: WidgetKind.now, provider: Teller()) { NowRoom(moment: $0) }
            .configurationDisplayName("Now playing")
            .description("The song that's playing, with buttons that work right here.")
            .supportedFamilies([.systemSmall, .systemMedium, .systemLarge, .accessoryRectangular, .accessoryCircular, .accessoryInline])
            .contentMarginsDisabled()
    }
}

private struct NowRoom: View {
    let moment: Moment
    @Environment(\.widgetFamily) private var family

    var body: some View {
        switch family {
        case .accessoryInline: inline
        case .accessoryCircular:
            ZStack { AccessoryWidgetBackground(); LockPlayFace(board: moment.board) }.containerBackground(.clear, for: .widget)
        case .accessoryRectangular:
            LockSongFace(board: moment.board).containerBackground(.clear, for: .widget).widgetURL(Face.door("player"))
        default:
            NowFace(board: moment.board, size: family.face)
                .containerBackground(for: .widget) { FaceBackground(song: moment.board?.now?.song, isAlive: moment.board?.now?.isMoving == true) }
                .widgetURL(Face.door("player"))
        }
    }

    private var inline: some View {
        let now = moment.board?.now
        return Label(now.map { "\($0.song.title) · \($0.song.artist)" } ?? "Transformer", systemImage: now?.isPlaying == true ? "waveform" : "music.note")
            .containerBackground(.clear, for: .widget).widgetURL(Face.door("player"))
    }
}

struct MixesWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: WidgetKind.mixes, provider: Teller()) { MixesRoom(moment: $0) }
            .configurationDisplayName("Made for you")
            .description("Your mixes. A tap plays them, and the app stays closed.")
            .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
            .contentMarginsDisabled()
    }
}

private struct MixesRoom: View {
    let moment: Moment
    @Environment(\.widgetFamily) private var family

    var body: some View {
        MixesFace(board: moment.board, size: family.face)
            .containerBackground(for: .widget) { FaceBackground(isAlive: moment.board?.now?.isMoving == true) }.widgetURL(Face.door("music"))
    }
}

struct FreshWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: WidgetKind.fresh, provider: Teller()) { FreshRoom(moment: $0) }
            .configurationDisplayName("Just Out")
            .description("New songs of the artists you like, as soon as they're out.")
            .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
            .contentMarginsDisabled()
    }
}

private struct FreshRoom: View {
    let moment: Moment
    @Environment(\.widgetFamily) private var family

    var body: some View {
        FreshFace(board: moment.board, size: family.face)
            .containerBackground(for: .widget) { FaceBackground(song: moment.board?.fresh.first, isAlive: moment.board?.now?.isMoving == true) }.widgetURL(Face.door("show:fresh"))
    }
}

// MARK: Quick buttons, which the user chooses

struct QuickSetup: WidgetConfigurationIntent {
    static var title: LocalizedStringResource = "Quick buttons"
    static var description = IntentDescription("Which buttons are on the widget.")
    @Parameter(title: "First button", default: .search) var first: Quick
    @Parameter(title: "Second button", default: .mix) var second: Quick
    @Parameter(title: "Third button", default: .liked) var third: Quick
    @Parameter(title: "Fourth button", default: .link) var fourth: Quick
}

struct OneQuickSetup: WidgetConfigurationIntent {
    static var title: LocalizedStringResource = "Quick button"
    static var description = IntentDescription("What the button does.")
    @Parameter(title: "Button", default: .mix) var button: Quick
}

struct QuickMoment: TimelineEntry {
    var date = Date()
    var board: Board?
    var chosen: [Quick] = [.search, .mix, .liked, .link]
}

struct QuickTeller: AppIntentTimelineProvider {
    func placeholder(in context: Context) -> QuickMoment { QuickMoment(board: .sample) }
    func snapshot(for setup: QuickSetup, in context: Context) async -> QuickMoment { await look(setup) }
    func timeline(for setup: QuickSetup, in context: Context) async -> Timeline<QuickMoment> { Timeline(entries: [await look(setup)], policy: .after(Date().addingTimeInterval(4 * 3600))) }
    private func look(_ setup: QuickSetup) async -> QuickMoment { QuickMoment(board: await Mailbox.latest(), chosen: [setup.first, setup.second, setup.third, setup.fourth]) }
}

struct OneQuickTeller: AppIntentTimelineProvider {
    func placeholder(in context: Context) -> QuickMoment { QuickMoment(board: .sample, chosen: [.mix]) }
    func snapshot(for setup: OneQuickSetup, in context: Context) async -> QuickMoment { await look(setup) }
    func timeline(for setup: OneQuickSetup, in context: Context) async -> Timeline<QuickMoment> { Timeline(entries: [await look(setup)], policy: .after(Date().addingTimeInterval(4 * 3600))) }
    private func look(_ setup: OneQuickSetup) async -> QuickMoment { QuickMoment(board: await Mailbox.latest(), chosen: [setup.button]) }
}

struct QuickWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: WidgetKind.quick, intent: QuickSetup.self, provider: QuickTeller()) { QuickRoom(moment: $0) }
            .configurationDisplayName("Quick buttons")
            .description("Search, your mix, liked songs, a link to download. Hold the widget to choose others.")
            .supportedFamilies([.systemSmall, .systemMedium])
            .contentMarginsDisabled()
    }
}

private struct QuickRoom: View {
    let moment: QuickMoment
    @Environment(\.widgetFamily) private var family

    var body: some View {
        QuickFace(board: moment.board, size: family.face, chosen: moment.chosen)
            .containerBackground(for: .widget) { FaceBackground(isAlive: moment.board?.now?.isMoving == true) }
    }
}

struct QuickLockWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: WidgetKind.quickLock, intent: OneQuickSetup.self, provider: OneQuickTeller()) { QuickLockRoom(moment: $0) }
            .configurationDisplayName("Quick button")
            .description("One button for the Lock Screen: your mix, liked songs, search and more.")
            .supportedFamilies([.accessoryCircular])
    }
}

private struct QuickLockRoom: View {
    let moment: QuickMoment
    private var quick: Quick { moment.chosen.first ?? .mix }

    var body: some View {
        ZStack {
            AccessoryWidgetBackground()
            if quick.plays, moment.board?.ready.contains(quick.rawValue) == true {
                Button(intent: PressIntent("choice:" + quick.rawValue)) { sign }.buttonStyle(.plain)
            } else { sign }
        }
        .containerBackground(.clear, for: .widget).widgetURL(Face.door(quick.door)).accessibilityLabel(quick.name)
    }
    private var sign: some View { Image(systemName: quick.symbol).font(.system(size: 22, weight: .semibold)).frame(maxWidth: .infinity, maxHeight: .infinity).contentShape(Circle()).widgetAccentable() }
}

// MARK: Control Center

struct PlayState: ControlValueProvider {
    let previewValue = false
    func currentValue() async throws -> Bool {
        guard let now = await Mailbox.latest()?.now, now.isPlaying else { return false }
        return now.ends.map { $0 > Date().addingTimeInterval(-20) } ?? true
    }
}
struct FeelState: ControlValueProvider {
    let previewValue = true
    func currentValue() async throws -> Bool { await Mailbox.latest()?.haptics ?? false }
}

struct PlayControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: WidgetKind.playControl, provider: PlayState()) { isPlaying in
            ControlWidgetToggle("Transformer", isOn: isPlaying, action: PlayingIntent()) { on in
                Label(on ? "Playing" : "Paused", systemImage: on ? "pause.fill" : "play.fill")
            }
        }
        .displayName("Play and pause").description("Goes on with your music, or pauses it.")
    }
}

struct FeelControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: WidgetKind.feelControl, provider: FeelState()) { isOn in
            ControlWidgetToggle("Feel the music", isOn: isOn, action: FeelingIntent()) { on in
                Label(on ? "On" : "Off", systemImage: on ? "iphone.radiowaves.left.and.right" : "iphone.slash")
            }
        }
        .displayName("Feel the music").description("The taps that go with songs in Transformer.")
    }
}

struct NextControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "control-next") {
            ControlWidgetButton(action: PressIntent("next")) { Label("Next song", systemImage: "forward.fill") }
        }
        .displayName("Next song").description("Skips to the next song in Transformer.")
    }
}

struct MixControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "control-mix") {
            ControlWidgetButton(action: PressIntent("choice:mix")) { Label("My mix", systemImage: "square.stack.3d.up.fill") }
        }
        .displayName("Play my mix").description("Starts today's mix.")
    }
}

struct LikedControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "control-liked") {
            ControlWidgetButton(action: PressIntent("choice:liked")) { Label("Liked songs", systemImage: "heart.fill") }
        }
        .displayName("Shuffle liked songs").description("Plays the songs you like in any order.")
    }
}

struct SearchControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "control-search") {
            ControlWidgetButton(action: GoIntent("search")) { Label("Search music", systemImage: "magnifyingglass") }
        }
        .displayName("Search music").description("Opens the search in Transformer.")
    }
}

struct LinkControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "control-link") {
            ControlWidgetButton(action: GoIntent("paste")) { Label("Paste a link", systemImage: "link") }
        }
        .displayName("Paste a link").description("Downloads what you've copied a link to.")
    }
}

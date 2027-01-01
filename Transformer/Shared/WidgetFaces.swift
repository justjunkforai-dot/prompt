import AppIntents
import SwiftUI
import WidgetKit

// What the widgets look like. The app shows the same faces on the page where it explains them.

enum FaceSize { case small, medium, large }

@available(iOS 18.0, *)
enum Face {
    static let ink = Color(red: 0.035, green: 0.037, blue: 0.043)
    static let charcoal = Color(red: 0.105, green: 0.109, blue: 0.122)
    static let silver = LinearGradient(colors: [.white, Color(white: 0.68)], startPoint: .top, endPoint: .bottom)
    static let edge = LinearGradient(colors: [.white.opacity(0.28), .white.opacity(0.05), .white.opacity(0.10)], startPoint: .topLeading, endPoint: .bottomTrailing)
    static func door(_ place: String) -> URL { URL(string: "transformer:" + place) ?? URL(fileURLWithPath: "/") }
    static func color(_ tint: [Double]) -> Color { tint.count == 3 ? Color(red: tint[0], green: tint[1], blue: tint[2]) : charcoal }
}

/// A cover, or its colour when there's no picture.
@available(iOS 18.0, *)
struct FaceCover: View {
    let song: Board.Song?
    var radius: CGFloat = 10
    @Environment(\.widgetRenderingMode) private var mode

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
        ZStack {
            if let picture = song?.cover.flatMap({ UIImage(data: $0) }) {
                // On a tinted or clear Home Screen iOS paints everything in one colour. Covers stay what they are.
                Image(uiImage: picture).resizable().widgetAccentedRenderingMode(.fullColor).scaledToFill()
            } else {
                Rectangle().fill(mode == .fullColor ? AnyShapeStyle(Face.color(song?.tint ?? []).gradient) : AnyShapeStyle(.white.opacity(0.14)))
                Image(systemName: "music.note").font(.system(size: 18, weight: .medium)).foregroundStyle(.white.opacity(0.75))
            }
        }
        .aspectRatio(1, contentMode: .fit)
        .clipShape(shape)
        .overlay { shape.strokeBorder(.white.opacity(0.12), lineWidth: 0.5) }
        .accessibilityHidden(true)
    }
}

/// Behind everything: black glass with the cover's light in it.
@available(iOS 18.0, *)
struct FaceBackground: View {
    var song: Board.Song?
    /// The light wanders while there's music.
    var isAlive = false

    var body: some View {
        ZStack {
            LinearGradient(colors: [Face.charcoal, Face.ink], startPoint: .top, endPoint: .bottom)
            if let song {
                let color = Face.color(song.tint)
                RadialGradient(colors: [color.opacity(isAlive ? 0.45 : 0.85), color.opacity(0)], center: UnitPoint(x: 0.1, y: 0), startRadius: 0, endRadius: 300)
                RadialGradient(colors: [color.opacity(isAlive ? 0.25 : 0.45), color.opacity(0)], center: UnitPoint(x: 1, y: 1), startRadius: 0, endRadius: 240)
                if isAlive { FaceDrift(color: color).transition(.opacity) }
                LinearGradient(colors: [.black.opacity(0.08), .black.opacity(0.42)], startPoint: .top, endPoint: .bottom)
            } else {
                RadialGradient(colors: [.white.opacity(0.12), .clear], center: UnitPoint(x: 0.12, y: 0.02), startRadius: 0, endRadius: 220)
                if isAlive { FaceDrift(color: .white.opacity(0.16)).transition(.opacity) }
            }
        }
    }
}

// MARK: Controls

/// Round, and it turns at once under the finger, before the app has answered.
@available(iOS 18.0, *)
struct RoundToggle: ToggleStyle {
    var on: String, off: String, side: CGFloat
    /// Silver with a black sign. Only where iOS leaves the colours alone.
    var isLoud = false
    var isBare = false

    func makeBody(configuration: Configuration) -> some View {
        Image(systemName: configuration.isOn ? on : off)
            .font(.system(size: side * (isBare ? 0.5 : 0.42), weight: .bold))
            .foregroundStyle(isLoud ? Color.black : Color.white)
            .contentTransition(.symbolEffect(.replace))
            .frame(width: side, height: side)
            .background { if !isBare { Circle().fill(isLoud ? AnyShapeStyle(Face.silver) : AnyShapeStyle(.white.opacity(0.2))) } }
            .contentShape(Circle())
    }
}

@available(iOS 18.0, *)
struct PlayToggle: View {
    let isPlaying: Bool
    var side: CGFloat = 40
    @Environment(\.widgetRenderingMode) private var mode

    var body: some View {
        Toggle(isOn: isPlaying, intent: PressIntent("toggle")) { Text(isPlaying ? "Pause" : "Play") }
            .toggleStyle(RoundToggle(on: "pause.fill", off: "play.fill", side: side, isLoud: mode == .fullColor)).accessibilityLabel(isPlaying ? "Pause" : "Play")
    }
}

@available(iOS 18.0, *)
struct LikeToggle: View {
    let isLiked: Bool
    var side: CGFloat = 34

    var body: some View {
        Toggle(isOn: isLiked, intent: PressIntent("like")) { Text("Like") }
            .toggleStyle(RoundToggle(on: "heart.fill", off: "heart", side: side, isBare: true)).accessibilityLabel(isLiked ? "Unlike" : "Like")
    }
}

@available(iOS 18.0, *)
struct SkipKey: View {
    var back = false
    var side: CGFloat = 34

    var body: some View {
        Button(intent: PressIntent(back ? "previous" : "next")) {
            Image(systemName: back ? "backward.fill" : "forward.fill").font(.system(size: side * 0.5, weight: .semibold)).foregroundStyle(.white)
                .frame(width: side, height: side).contentShape(Rectangle())
        }
        .buttonStyle(.plain).accessibilityLabel(back ? "Previous song" : "Next song")
    }
}

/// Moves by itself while the song plays: iOS draws it, the app isn't asked.
@available(iOS 18.0, *)
struct FaceProgress: View {
    let now: Board.Now

    var body: some View {
        Group {
            if now.length <= 0 {
                Capsule().fill(.white.opacity(0.25)).frame(height: 4)
            } else if now.isMoving, let began = now.began, let ends = now.ends, began < ends {
                ProgressView(timerInterval: began...ends, countsDown: false, label: { EmptyView() }, currentValueLabel: { EmptyView() })
            } else {
                ProgressView(value: min(max(0, now.time), now.length), total: now.length)
            }
        }
        .progressViewStyle(.linear).tint(.white).accessibilityHidden(true)
    }
}

// MARK: Now playing

@available(iOS 18.0, *)
struct NowFace: View {
    let board: Board?
    let size: FaceSize

    var body: some View {
        if let now = board?.now {
            switch size {
            case .small: small(now)
            case .medium: medium(now)
            case .large: large(now)
            }
        } else { NothingFace(board: board, size: size) }
    }

    private func names(_ song: Board.Song, _ title: Font, _ artist: Font) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(song.title).font(title).foregroundStyle(.white).lineLimit(1)
            Text(song.artist).font(artist).foregroundStyle(.white.opacity(0.66)).lineLimit(1)
        }
        .id(song.id).transition(.push(from: .bottom))
    }

    /// The cover, with the bars in its corner while there's music.
    private func cover(_ now: Board.Now, _ radius: CGFloat, _ bars: CGFloat) -> some View {
        FaceCover(song: now.song, radius: radius).id(now.song.id).transition(.push(from: .trailing))
            .overlay(alignment: .bottomTrailing) {
                if now.isMoving {
                    FaceBars(high: bars).padding(bars * 0.45).background(.black.opacity(0.5), in: RoundedRectangle(cornerRadius: bars * 0.55, style: .continuous)).padding(bars * 0.4)
                        .transition(.scale(scale: 0.5).combined(with: .opacity))
                }
            }
    }

    private func small(_ now: Board.Now) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .top) {
                cover(now, 12, 11).frame(width: 66, height: 66)
                Spacer(minLength: 4)
                PlayToggle(isPlaying: now.isPlaying, side: 42)
            }
            Spacer(minLength: 8)
            names(now.song, .system(size: 15, weight: .semibold), .system(size: 13))
            FaceProgress(now: now).padding(.top, 8)
        }
        .padding(16)
    }

    private func medium(_ now: Board.Now) -> some View {
        HStack(spacing: 14) {
            cover(now, 14, 15).aspectRatio(1, contentMode: .fit)
            VStack(alignment: .leading, spacing: 0) {
                HStack(alignment: .top, spacing: 4) {
                    names(now.song, .system(size: 17, weight: .semibold), .system(size: 14))
                    Spacer(minLength: 0)
                    LikeToggle(isLiked: now.isLiked).padding(.top, -4).padding(.trailing, -6)
                }
                Spacer(minLength: 4)
                FaceProgress(now: now)
                Spacer(minLength: 6)
                keys(now, 46)
            }
        }
        .padding(16)
    }

    private func keys(_ now: Board.Now, _ side: CGFloat) -> some View {
        HStack {
            SkipKey(back: true, side: 40)
            Spacer(minLength: 0)
            PlayToggle(isPlaying: now.isPlaying, side: side)
            Spacer(minLength: 0)
            SkipKey(side: 40)
        }
        .padding(.horizontal, 10)
    }

    private func large(_ now: Board.Now) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 14) {
                cover(now, 14, 14).frame(width: 96, height: 96)
                names(now.song, .system(size: 20, weight: .bold), .system(size: 15))
                Spacer(minLength: 0)
                LikeToggle(isLiked: now.isLiked, side: 38)
            }
            FaceProgress(now: now).padding(.top, 14)
            keys(now, 50).padding(.horizontal, 34).padding(.top, 8)
            Rectangle().fill(.white.opacity(0.12)).frame(height: 0.5).padding(.vertical, 10)
            if let next = board?.next, !next.isEmpty {
                Text("Coming up").font(.system(size: 13, weight: .semibold)).foregroundStyle(.white.opacity(0.6)).padding(.bottom, 6)
                ForEach(next.prefix(3)) { song in
                    Button(intent: PressIntent("jump:" + song.id)) { SongLine(song: song, side: 34) }.buttonStyle(.plain)
                    Spacer(minLength: 0)
                }
            } else {
                Spacer(minLength: 0)
                Text("Nothing is waiting after this song.").font(.system(size: 13)).foregroundStyle(.white.opacity(0.55)).frame(maxWidth: .infinity)
                Spacer(minLength: 0)
            }
        }
        .padding(16)
    }
}

@available(iOS 18.0, *)
struct SongLine: View {
    let song: Board.Song
    var side: CGFloat = 36

    var body: some View {
        HStack(spacing: 10) {
            FaceCover(song: song, radius: 7).frame(width: side, height: side)
            VStack(alignment: .leading, spacing: 1) {
                Text(song.title).font(.system(size: 14, weight: .medium)).foregroundStyle(.white).lineLimit(1)
                Text(song.artist).font(.system(size: 12)).foregroundStyle(.white.opacity(0.6)).lineLimit(1)
            }
            Spacer(minLength: 0)
        }
        .contentShape(Rectangle()).id(song.id).transition(.push(from: .bottom))
    }
}

/// Before the first song, or after the queue was cleared.
@available(iOS 18.0, *)
struct NothingFace: View {
    let board: Board?
    let size: FaceSize
    @Environment(\.widgetRenderingMode) private var mode
    /// What can be played with one tap.
    private var choice: Quick? { [.mix, .liked, .phone].first { board?.ready.contains($0.rawValue) == true } }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Image(systemName: "music.note").font(.system(size: 24, weight: .semibold)).foregroundStyle(mode == .fullColor ? AnyShapeStyle(Face.silver) : AnyShapeStyle(.white))
            Spacer(minLength: 6)
            Text("Nothing is playing").font(.system(size: size == .small ? 15 : 18, weight: .semibold)).foregroundStyle(.white).lineLimit(2)
            if let choice {
                Button(intent: PressIntent("choice:" + choice.rawValue)) { pill(choice.name, choice.symbol) }.buttonStyle(.plain).padding(.top, 10)
            } else {
                Text("Tap to find some music").font(.system(size: 13)).foregroundStyle(.white.opacity(0.6)).padding(.top, 2)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .padding(16)
    }

    private func pill(_ name: String, _ symbol: String) -> some View {
        Label(name, systemImage: symbol).font(.system(size: 14, weight: .semibold)).lineLimit(1)
            .foregroundStyle(mode == .fullColor ? Color.black : Color.white)
            .frame(maxWidth: size == .small ? .infinity : 180, minHeight: 36)
            .background(mode == .fullColor ? AnyShapeStyle(Face.silver) : AnyShapeStyle(.white.opacity(0.2)), in: Capsule())
    }
}

// MARK: Mixes

/// The fanned covers from the app.
@available(iOS 18.0, *)
struct FaceMix: View {
    let mix: Board.Mix
    var radius: CGFloat = 16
    @Environment(\.widgetRenderingMode) private var mode
    private static let turns: [Double] = [-5, 7, 16]
    private static let places = [CGPoint(x: -0.09, y: 0.03), CGPoint(x: 0.09, y: -0.02), CGPoint(x: 0.23, y: 0.01)]

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: radius, style: .continuous), isPlain = mode != .fullColor
        GeometryReader { box in
            let side = min(box.size.width, box.size.height)
            ZStack(alignment: .bottomLeading) {
                if isPlain { Rectangle().fill(.white.opacity(0.10)) } else { FaceBackground(song: mix.covers.first) }
                ZStack {
                    ForEach(Array(mix.covers.prefix(3).enumerated().reversed()), id: \.offset) { n, song in
                        FaceCover(song: song, radius: side * 0.05).frame(width: side * 0.44, height: side * 0.44)
                            .shadow(color: .black.opacity(isPlain ? 0 : 0.4), radius: 5, y: 3)
                            .rotationEffect(.degrees(Self.turns[n])).offset(x: side * Self.places[n].x, y: side * Self.places[n].y)
                    }
                }
                .frame(width: box.size.width, height: box.size.height * 0.68).frame(maxHeight: .infinity, alignment: .top)
                if !isPlain { LinearGradient(colors: [.clear, .black.opacity(0.6)], startPoint: .center, endPoint: .bottom) }
                HStack(alignment: .lastTextBaseline, spacing: 4) {
                    Text(mix.title).font(.system(size: max(12, side * 0.115), weight: .bold)).foregroundStyle(.white).lineLimit(2).minimumScaleFactor(0.7)
                    Spacer(minLength: 0)
                    Image(systemName: mix.plays ? "play.fill" : mix.symbol).font(.system(size: max(10, side * 0.085), weight: .semibold)).foregroundStyle(.white.opacity(0.9))
                }
                .padding(side * 0.085)
            }
        }
        .clipShape(shape).overlay { shape.strokeBorder(Face.edge, lineWidth: 0.6) }
        .accessibilityElement(children: .ignore).accessibilityLabel(mix.title)
    }
}

@available(iOS 18.0, *)
struct MixesFace: View {
    let board: Board?
    let size: FaceSize

    var body: some View {
        if let mixes = board?.mixes, !mixes.isEmpty {
            switch size {
            case .small: card(mixes[0], radius: 0)
            case .medium:
                VStack(alignment: .leading, spacing: 8) {
                    title
                    HStack(spacing: 10) {
                        ForEach(mixes.prefix(3)) { card($0).aspectRatio(1, contentMode: .fit) }
                        if mixes.count < 3 { Spacer(minLength: 0) }
                    }
                }
                .padding(14)
            case .large:
                VStack(alignment: .leading, spacing: 10) {
                    title
                    HStack(spacing: 10) { ForEach(mixes.prefix(2)) { card($0) } }
                    if mixes.count > 2 { HStack(spacing: 10) { ForEach(mixes.dropFirst(2).prefix(2)) { card($0) } } }
                }
                .padding(16)
            }
        } else { HintFace(symbol: "square.stack.3d.up", title: "Your mixes", text: "Choose a few artists in the app and your mixes appear here.") }
    }

    private var title: some View { Text("Made for you").font(.system(size: 14, weight: .semibold)).foregroundStyle(.white.opacity(0.8)) }

    @ViewBuilder private func card(_ mix: Board.Mix, radius: CGFloat = 16) -> some View {
        if mix.plays { Button(intent: PressIntent("mix:" + mix.id)) { FaceMix(mix: mix, radius: radius) }.buttonStyle(.plain) } else {
            Button(intent: GoIntent("show:" + mix.id)) { FaceMix(mix: mix, radius: radius) }.buttonStyle(.plain)
        }
    }
}

@available(iOS 18.0, *)
struct HintFace: View {
    let symbol: String, title: String, text: String

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Image(systemName: symbol).font(.system(size: 22, weight: .semibold)).foregroundStyle(.white.opacity(0.9))
            Spacer(minLength: 4)
            Text(title).font(.system(size: 15, weight: .semibold)).foregroundStyle(.white)
            Text(text).font(.system(size: 12)).foregroundStyle(.white.opacity(0.62)).lineLimit(4).minimumScaleFactor(0.85)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading).padding(16)
    }
}

// MARK: New songs

@available(iOS 18.0, *)
struct FreshFace: View {
    let board: Board?
    let size: FaceSize
    @Environment(\.widgetRenderingMode) private var mode

    var body: some View {
        if let songs = board?.fresh, let first = songs.first {
            switch size {
            case .small: hero(first).padding(16)
            case .medium:
                HStack(spacing: 14) {
                    hero(first).frame(width: 118)
                    list(songs.dropFirst().prefix(3))
                }
                .padding(16)
            case .large:
                VStack(alignment: .leading, spacing: 8) {
                    badge
                    list(songs.prefix(6))
                }
                .padding(16)
            }
        } else { HintFace(symbol: "bolt.fill", title: "Just Out", text: "New songs of the artists you like come here by themselves.") }
    }

    private var badge: some View {
        HStack(spacing: 5) {
            Image(systemName: "bolt.fill").font(.system(size: 11, weight: .bold))
            Text("Just Out").font(.system(size: 13, weight: .semibold))
            if let new = board?.unseen, new > 0 {
                Text("\(new)").font(.system(size: 11, weight: .bold)).foregroundStyle(mode == .fullColor ? Color.black : Color.white).contentTransition(.numericText())
                    .padding(.horizontal, 6).padding(.vertical, 1.5).background(mode == .fullColor ? AnyShapeStyle(Face.silver) : AnyShapeStyle(.white.opacity(0.22)), in: Capsule())
            }
        }
        .foregroundStyle(.white.opacity(0.9)).lineLimit(1)
    }

    private func hero(_ song: Board.Song) -> some View {
        Button(intent: PressIntent("fresh:" + song.id)) {
            VStack(alignment: .leading, spacing: 0) {
                badge
                Spacer(minLength: 6)
                FaceCover(song: song, radius: 10).frame(maxHeight: 64).id(song.id).transition(.push(from: .trailing))
                Spacer(minLength: 6)
                Text(song.title).font(.system(size: 14, weight: .semibold)).foregroundStyle(.white).lineLimit(1)
                Text(song.artist).font(.system(size: 12)).foregroundStyle(.white.opacity(0.66)).lineLimit(1)
            }
            .frame(maxWidth: .infinity, alignment: .leading).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private func list(_ songs: ArraySlice<Board.Song>) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(Array(songs)) { song in
                Button(intent: PressIntent("fresh:" + song.id)) { SongLine(song: song) }.buttonStyle(.plain)
                if song.id != songs.last?.id { Spacer(minLength: 0) }
            }
            if songs.count < 3 { Spacer(minLength: 0) }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }
}

// MARK: Quick buttons

@available(iOS 18.0, *)
struct QuickFace: View {
    let board: Board?
    let size: FaceSize
    var chosen: [Quick] = [.search, .mix, .liked, .link]

    var body: some View {
        if size == .small {
            Grid(horizontalSpacing: 10, verticalSpacing: 10) {
                GridRow { tile(place(0)); tile(place(1)) }
                GridRow { tile(place(2)); tile(place(3)) }
            }
            .padding(14)
        } else {
            let rest = Quick.allCases.filter { !chosen.contains($0) }
            Grid(horizontalSpacing: 10, verticalSpacing: 10) {
                GridRow { ForEach(0..<4, id: \.self) { tile(place($0)) } }
                GridRow { ForEach(rest.prefix(4)) { tile($0) } }
            }
            .padding(14)
        }
    }

    private func place(_ n: Int) -> Quick { chosen.indices.contains(n) ? chosen[n] : Quick.allCases[n] }

    /// Music starts right here. Everything else, and what's empty still, opens the app.
    @ViewBuilder private func tile(_ quick: Quick) -> some View {
        if quick.plays, board?.ready.contains(quick.rawValue) == true {
            Button(intent: PressIntent("choice:" + quick.rawValue)) { face(quick) }.buttonStyle(.plain)
        } else if size == .small {
            Button(intent: GoIntent(quick.door)) { face(quick) }.buttonStyle(.plain)
        } else { Link(destination: Face.door(quick.door)) { face(quick) } }
    }

    private func face(_ quick: Quick) -> some View {
        let shape = RoundedRectangle(cornerRadius: 16, style: .continuous)
        return VStack(spacing: 6) {
            Image(systemName: quick.symbol).font(.system(size: 19, weight: .semibold)).frame(height: 22)
            Text(quick.name).font(.system(size: 11, weight: .medium)).lineLimit(1).minimumScaleFactor(0.75)
        }
        .foregroundStyle(.white).padding(.horizontal, 3)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(.white.opacity(0.10), in: shape).overlay { shape.strokeBorder(Face.edge, lineWidth: 0.6) }
        .contentShape(shape)
    }
}

// MARK: Lock Screen

@available(iOS 18.0, *)
struct LockSongFace: View {
    let board: Board?

    var body: some View {
        if let now = board?.now {
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 5) {
                    Image(systemName: now.isPlaying ? "waveform" : "pause.fill").font(.system(size: 12, weight: .bold))
                    Text(now.song.title).font(.system(size: 15, weight: .semibold)).lineLimit(1)
                }
                .widgetAccentable()
                Text(now.song.artist).font(.system(size: 13)).opacity(0.8).lineLimit(1)
                FaceProgress(now: now).padding(.top, 3)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        } else {
            Label("Nothing is playing", systemImage: "music.note").font(.system(size: 14, weight: .medium)).frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

/// A button with the song's progress around it.
@available(iOS 18.0, *)
struct LockPlayFace: View {
    let board: Board?

    var body: some View {
        let now = board?.now
        ZStack {
            if let now { ring(now) }
            if let now {
                Toggle(isOn: now.isPlaying, intent: PressIntent("toggle")) { Text(now.isPlaying ? "Pause" : "Play") }
                    .toggleStyle(RoundToggle(on: "pause.fill", off: "play.fill", side: 44, isBare: true)).accessibilityLabel(now.isPlaying ? "Pause" : "Play")
            } else { Image(systemName: "music.note").font(.system(size: 20, weight: .semibold)) }
        }
        .widgetAccentable()
    }

    @ViewBuilder private func ring(_ now: Board.Now) -> some View {
        if now.length > 0, now.isMoving, let began = now.began, let ends = now.ends, began < ends {
            ProgressView(timerInterval: began...ends, countsDown: false, label: { EmptyView() }, currentValueLabel: { EmptyView() }).progressViewStyle(.circular)
        } else if now.length > 0 {
            ProgressView(value: min(max(0, now.time), now.length), total: now.length).progressViewStyle(.circular)
        }
    }
}

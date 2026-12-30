import AVKit
import SwiftUI

/// What plays, above the tab bar on every screen.
struct MiniPlayer: View {
    @ObservedObject private var player = Player.shared

    var body: some View {
        VStack(spacing: 8) {
            if let notice = player.notice, !player.isOpen { NoticeText(text: notice) }
            if let tune = player.tune {
                HStack(spacing: 12) {
                    Button { player.isOpen = true } label: {
                        HStack(spacing: 12) {
                            CoverView(tune: tune, size: 42, radius: 9)
                            VStack(alignment: .leading, spacing: 1) {
                                Text(tune.title).font(.subheadline.weight(.semibold)).lineLimit(1)
                                if let by = tune.artist ?? tune.detail, !by.isEmpty { Text(by).font(.caption).foregroundStyle(.white.opacity(0.65)).lineLimit(1) }
                            }
                            Spacer(minLength: 0)
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain).accessibilityIdentifier("mini-player").accessibilityLabel("Now playing: \(tune.title)")
                    Button { player.toggle() } label: {
                        ZStack { if player.isBuffering { ProgressView() } else { Image(systemName: player.isPlaying ? "pause.fill" : "play.fill").font(.title3) } }.frame(width: 40, height: 44).contentShape(Rectangle())
                    }
                    .accessibilityLabel(player.isPlaying ? "Pause" : "Play").accessibilityIdentifier("mini-toggle")
                    Button { player.next() } label: { Image(systemName: "forward.fill").font(.body).frame(width: 40, height: 44).contentShape(Rectangle()) }.accessibilityLabel("Next song")
                }
                .foregroundStyle(.white)
                .padding(.leading, 9).padding(.trailing, 8).padding(.vertical, 8)
                .background(alignment: .bottom) { MiniProgress(clock: player.clock) }
                .frame(maxWidth: 560)
                .glass(20, smoked: true)
                .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
                .shadow(color: .black.opacity(0.4), radius: 16, y: 7)
                .padding(.horizontal, 10)
                .contextMenu {
                    TuneMenu(tune: tune)
                    Button(role: .destructive) { player.close() } label: { Label("Stop and clear", systemImage: "xmark") }
                }
                .gesture(DragGesture(minimumDistance: 24).onEnded { drag in
                    if drag.translation.height < -30 { player.isOpen = true } else if drag.translation.width < -60 { player.next() } else if drag.translation.width > 60 { player.previous() }
                })
            }
        }
        .padding(.bottom, player.tune == nil ? 0 : 6)
        .animation(.easeInOut(duration: 0.25), value: player.notice)
        .animation(.easeInOut(duration: 0.25), value: player.tune == nil)
    }
}

private struct MiniProgress: View {
    @ObservedObject var clock: Player.Clock
    var body: some View {
        GeometryReader { room in
            Rectangle().fill(.white.opacity(0.75)).frame(width: clock.length > 0 ? room.size.width * min(1, clock.time / clock.length) : 0, height: 2)
        }
        .frame(height: 2).accessibilityHidden(true)
    }
}

struct NoticeText: View {
    let text: String
    var body: some View {
        Text(text).font(.footnote.weight(.medium)).foregroundStyle(.white).multilineTextAlignment(.center)
            .padding(.horizontal, 16).padding(.vertical, 10).glass(18, smoked: true).padding(.horizontal, 20)
            .transition(.opacity)
    }
}

/// The big player.
struct NowPlayingView: View {
    @EnvironmentObject private var library: Library
    @ObservedObject private var player = Player.shared
    @ObservedObject private var store = MusicStore.shared
    enum Side { case cover, lyrics, queue }
    @State private var side = Side.cover
    @State private var equalizer = false

    var body: some View {
        GeometryReader { room in
            let wide = room.size.width > room.size.height
            ZStack {
                AmbientCover(tune: player.tune)
                if let tune = player.tune {
                    let layout = wide ? AnyLayout(HStackLayout(spacing: 32)) : AnyLayout(VStackLayout(spacing: 0))
                    layout {
                        stage(tune, room.size, wide).frame(maxWidth: .infinity, maxHeight: .infinity)
                        controls(tune).frame(maxWidth: wide ? 420 : 560)
                    }
                    .padding(.horizontal, 26).padding(.top, wide ? 20 : 30).padding(.bottom, 10)
                }
            }
            .overlay(alignment: .top) { if let notice = player.notice { NoticeText(text: notice).padding(.top, 14) } }
        }
        .foregroundStyle(.white)
        .presentationDragIndicator(.visible)
        .sheet(isPresented: $equalizer) { EqualizerView() }
        .modifier(PlayerSheets(active: true))
        .animation(.easeInOut(duration: 0.3), value: side)
    }

    // MARK: Upper half

    @ViewBuilder private func stage(_ tune: Tune, _ room: CGSize, _ wide: Bool) -> some View {
        switch side {
        case .cover:
            if player.showsVideo {
                ZStack {
                    VideoStage(engine: player.engine)
                    if player.isLoading { ProgressView().controlSize(.large) }
                }
                .aspectRatio(16 / 9, contentMode: .fit).clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                .shadow(color: .black.opacity(0.5), radius: 30, y: 16)
            } else {
                CoverView(tune: tune, radius: 18)
                    .frame(maxWidth: 420, maxHeight: 420)
                    .scaleEffect(player.isPlaying ? 1 : 0.86)
                    .shadow(color: .black.opacity(player.isPlaying ? 0.55 : 0.3), radius: 34, y: 18)
                    .animation(.spring(response: 0.45, dampingFraction: 0.75), value: player.isPlaying)
                    .padding(.vertical, 12)
            }
        case .lyrics: LyricsView(tune: tune)
        case .queue: QueueView()
        }
    }

    // MARK: Lower half

    private func controls(_ tune: Tune) -> some View {
        VStack(spacing: 18) {
            HStack(spacing: 14) {
                VStack(alignment: .leading, spacing: 3) {
                    Text(tune.title).font(.title3.weight(.bold)).lineLimit(1).accessibilityIdentifier("now-title")
                    if let by = tune.artist ?? tune.detail, !by.isEmpty {
                        Button(by) { if let artist = tune.artistPage { Go.open(artist, library) } }
                            .font(.body).foregroundStyle(.white.opacity(0.65)).lineLimit(1).disabled(tune.artistId == nil)
                    }
                }
                Spacer(minLength: 0)
                Button { store.toggleLike(tune); UIImpactFeedbackGenerator(style: .light).impactOccurred() } label: {
                    Image(systemName: store.likes(tune) ? "heart.fill" : "heart").font(.title3).frame(width: 42, height: 44).contentShape(Rectangle())
                }
                .accessibilityLabel(store.likes(tune) ? "Remove from liked" : "Like").accessibilityIdentifier("like")
                Menu { more(tune) } label: { Image(systemName: "ellipsis").font(.title3).frame(width: 42, height: 44).background(.white.opacity(0.12), in: Circle()).contentShape(Circle()) }
                    .accessibilityLabel("More").accessibilityIdentifier("now-more")
            }
            Scrubber(clock: player.clock, isLive: player.isLive, format: player.format) { player.seek(to: $0) }
            HStack {
                small("shuffle", on: player.isShuffled, "Shuffle") { player.toggleShuffle() }
                Spacer()
                Button { player.previous() } label: { Image(systemName: "backward.fill").font(.title).frame(width: 60, height: 60).contentShape(Rectangle()) }.accessibilityLabel("Previous song")
                Spacer()
                Button { player.toggle() } label: {
                    ZStack {
                        Circle().fill(Theme.silver)
                        if player.isBuffering { ProgressView().tint(.black).controlSize(.large) } else {
                            Image(systemName: player.isPlaying ? "pause.fill" : "play.fill").font(.system(size: 30)).foregroundStyle(.black).offset(x: player.isPlaying ? 0 : 2)
                        }
                    }
                    .frame(width: 72, height: 72)
                }
                .buttonStyle(PressedCard()).accessibilityLabel(player.isPlaying ? "Pause" : "Play").accessibilityIdentifier("now-toggle")
                Spacer()
                Button { player.next() } label: { Image(systemName: "forward.fill").font(.title).frame(width: 60, height: 60).contentShape(Rectangle()) }.accessibilityLabel("Next song")
                Spacer()
                small(player.repeats == .one ? "repeat.1" : "repeat", on: player.repeats != .off, "Repeat") { player.nextRepeat() }
            }
            HStack {
                small("quote.bubble", on: side == .lyrics, "Lyrics") { side = side == .lyrics ? .cover : .lyrics }
                Spacer()
                if ["youtube", "match"].contains(tune.source) || tune.kind == "video" {
                    small("play.rectangle", on: player.showsVideo, "Video") { side = .cover; player.setVideo(!player.showsVideo) }
                    Spacer()
                }
                AirPlayButton().frame(width: 44, height: 44).accessibilityLabel("Speakers and headphones")
                Spacer()
                Menu { SleepMenu() } label: { Image(systemName: player.sleep == nil ? "moon.zzz" : "moon.zzz.fill").font(.body).frame(width: 44, height: 44).foregroundStyle(.white.opacity(player.sleep == nil ? 0.7 : 1)) }.accessibilityLabel("Sleep timer")
                Spacer()
                small("list.bullet", on: side == .queue, "Queue") { side = side == .queue ? .cover : .queue }
            }
        }
    }

    private func small(_ symbol: String, on: Bool, _ name: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol).font(.body.weight(on ? .semibold : .regular)).frame(width: 44, height: 44)
                .foregroundStyle(.white.opacity(on ? 1 : 0.7))
                .background { if on { Circle().fill(.white.opacity(0.18)) } }
                .contentShape(Rectangle())
        }
        .accessibilityLabel(name).accessibilityAddTraits(on ? .isSelected : []).accessibilityIdentifier("now-" + name.lowercased())
    }

    @ViewBuilder private func more(_ tune: Tune) -> some View {
        TuneMenu(tune: tune)
        Divider()
        Button { equalizer = true } label: { Label("Equalizer", systemImage: "slider.vertical.3") }
        Menu {
            Picker("Speed", selection: $player.speed) { ForEach([Float(0.5), 0.75, 0.9, 1, 1.1, 1.25, 1.5, 2], id: \.self) { Text($0 == 1 ? "Normal" : "\($0.formatted())×").tag($0) } }
        } label: { Label("Speed", systemImage: "gauge.with.needle") }
        Button(role: .destructive) { player.close() } label: { Label("Stop and clear", systemImage: "xmark") }
    }
}

private struct SleepMenu: View {
    @ObservedObject private var player = Player.shared
    var body: some View {
        if case .at(let date) = player.sleep { Text("Stops at \(date.formatted(date: .omitted, time: .shortened))") }
        ForEach([5, 15, 30, 45, 60, 90], id: \.self) { minutes in Button("\(minutes) minutes") { player.setSleep(.at(Date().addingTimeInterval(Double(minutes) * 60))) } }
        Button { player.setSleep(.endOfSong) } label: { if player.sleep == .endOfSong { Label("End of this song", systemImage: "checkmark") } else { Text("End of this song") } }
        if player.sleep != nil { Button("Turn off", role: .destructive) { player.setSleep(nil) } }
    }
}

/// The cover, large and out of focus, behind everything.
private struct AmbientCover: View {
    let tune: Tune?
    @State private var image: UIImage?
    var body: some View {
        ZStack {
            Theme.ink
            if let image {
                // The clear colour gives the size; the picture only fills it.
                Color.clear.overlay { Image(uiImage: image).resizable().scaledToFill() }.clipped().blur(radius: 70, opaque: true).saturation(1.25).opacity(0.62)
            }
            LinearGradient(colors: [.black.opacity(0.25), .black.opacity(0.72)], startPoint: .top, endPoint: .bottom)
        }
        .ignoresSafeArea()
        .animation(.easeInOut(duration: 0.6), value: image)
        .accessibilityHidden(true)
        .task(id: tune?.id) { if let tune { image = await Covers.load(tune, 48) } }
    }
}

private struct Scrubber: View {
    @ObservedObject var clock: Player.Clock
    let isLive: Bool
    let format: String
    let seek: (Double) -> Void
    @State private var dragging: Double?

    var body: some View {
        let length = max(clock.length, 0.1), shown = dragging ?? clock.time
        VStack(spacing: 6) {
            GeometryReader { room in
                ZStack(alignment: .leading) {
                    Capsule().fill(.white.opacity(0.22))
                    Capsule().fill(.white).frame(width: isLive ? room.size.width : room.size.width * min(1, max(0, shown / length)))
                }
                .frame(height: dragging == nil ? 5 : 9).frame(maxHeight: .infinity)
                .contentShape(Rectangle())
                .gesture(DragGesture(minimumDistance: 0)
                    .onChanged { drag in if !isLive, clock.length > 0 { dragging = length * min(1, max(0, drag.location.x / room.size.width)) } }
                    .onEnded { _ in if let dragging { seek(dragging) }; dragging = nil })
            }
            .frame(height: 22)
            .animation(.easeOut(duration: 0.15), value: dragging == nil)
            .accessibilityElement().accessibilityLabel("Position").accessibilityValue("\(clockText(shown)) of \(clockText(clock.length))").accessibilityIdentifier("position")
            .accessibilityAdjustableAction { seek(shown + ($0 == .increment ? 10 : -10)) }
            HStack {
                Text(isLive ? "LIVE" : clockText(shown)).frame(minWidth: 54, alignment: .leading)
                Spacer()
                if !format.isEmpty {
                    Label(format, systemImage: "waveform").labelStyle(.titleAndIcon).lineLimit(1)
                        .padding(.horizontal, 9).padding(.vertical, 4).background(.white.opacity(0.10), in: Capsule())
                        .accessibilityIdentifier("format")
                }
                Spacer()
                Text(isLive || clock.length <= 0 ? "" : "-" + clockText(max(0, clock.length - shown))).frame(minWidth: 54, alignment: .trailing)
            }
            .font(.caption2.monospacedDigit().weight(.medium)).foregroundStyle(.white.opacity(0.6))
        }
    }
}

/// The system's video player, with full screen and picture in picture.
private struct VideoStage: UIViewControllerRepresentable {
    let engine: AVPlayer
    func makeUIViewController(context: Context) -> AVPlayerViewController {
        let view = AVPlayerViewController()
        view.player = engine
        view.allowsPictureInPicturePlayback = true
        view.canStartPictureInPictureAutomaticallyFromInline = true
        view.updatesNowPlayingInfoCenter = false
        view.view.backgroundColor = .clear
        return view
    }
    func updateUIViewController(_ view: AVPlayerViewController, context: Context) { if view.player !== engine { view.player = engine } }
}

struct LyricsView: View {
    let tune: Tune
    @ObservedObject private var clock = Player.shared.clock
    @State private var lyrics: Lyrics?
    @State private var problem: Downloader.Problem?
    @State private var attempt = 0
    /// While the user reads ahead, the text stays where they put it.
    @State private var touched = Date.distantPast
    @MainActor private static var kept: [String: Lyrics] = [:]

    private var current: Int? {
        guard let lyrics, lyrics.timed else { return nil }
        return lyrics.lines.lastIndex { ($0.time ?? .infinity) <= clock.time + 0.25 }
    }

    var body: some View {
        Group {
            if let lyrics, !lyrics.lines.isEmpty { text(lyrics) } else if lyrics != nil {
                VStack(spacing: 10) { Image(systemName: "quote.bubble").font(.largeTitle); Text("No lyrics were found for this one.") }.foregroundStyle(.white.opacity(0.6))
            } else { Waiting(problem: problem) { attempt += 1 } }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .task(id: tune.id + "\(attempt)") {
            lyrics = Self.kept[tune.id]
            problem = nil
            guard lyrics == nil else { return }
            do {
                let found = try await Music.lyrics(tune)
                Self.kept[tune.id] = found
                lyrics = found
            } catch { if !Task.isCancelled { problem = error.problem } }
        }
    }

    private func text(_ lyrics: Lyrics) -> some View {
        let now = current
        return ScrollViewReader { reader in
            ScrollView(showsIndicators: false) {
                VStack(alignment: .leading, spacing: lyrics.timed ? 18 : 8) {
                    ForEach(Array(lyrics.lines.enumerated()), id: \.offset) { n, line in
                        Text(line.text.isEmpty ? "♪" : line.text)
                            .font(lyrics.timed ? .title2.weight(.bold) : .body.weight(.medium))
                            .foregroundStyle(.white.opacity(!lyrics.timed || n == now ? 1 : 0.35))
                            .scaleEffect(n == now ? 1 : lyrics.timed ? 0.97 : 1, anchor: .leading)
                            .frame(maxWidth: .infinity, alignment: .leading).contentShape(Rectangle())
                            .onTapGesture { if let time = line.time { Player.shared.seek(to: time); touched = .distantPast } }
                            .id(n)
                    }
                    if let from = lyrics.from { Text("Lyrics from \(from)").font(.caption).foregroundStyle(.white.opacity(0.4)).padding(.top, 12) }
                }
                .padding(.vertical, 60)
            }
            .simultaneousGesture(DragGesture().onChanged { _ in touched = Date() })
            .mask(LinearGradient(stops: [.init(color: .clear, location: 0), .init(color: .black, location: 0.1), .init(color: .black, location: 0.9), .init(color: .clear, location: 1)], startPoint: .top, endPoint: .bottom))
            .animation(.easeInOut(duration: 0.35), value: now)
            .onAppear { if let now { reader.scrollTo(now, anchor: .center) } }
            .onChange(of: now) { line in
                guard let line, Date().timeIntervalSince(touched) > 4 else { return }
                withAnimation(.easeInOut(duration: 0.45)) { reader.scrollTo(line, anchor: .center) }
            }
        }
        .accessibilityIdentifier("lyrics")
    }
}

struct QueueView: View {
    @EnvironmentObject private var library: Library
    @ObservedObject private var player = Player.shared
    @AppStorage("autoplay") private var autoplay = true
    @AppStorage("flow-mood") private var mood = Flow.Mood.balanced.rawValue

    var body: some View {
        let next = player.comingUp
        VStack(spacing: 8) {
            HStack {
                Text("Coming up").font(.headline)
                Spacer()
                if !next.isEmpty {
                    Button { library.filing = .init(tunes: player.queue.map(\.tune)) } label: { Image(systemName: "text.badge.plus").frame(width: 40, height: 40) }.accessibilityLabel("Save the queue as a playlist")
                    Button("Clear") { player.clearComingUp() }.font(.subheadline)
                }
            }
            List {
                ForEach(next) { entry in
                    HStack(spacing: 12) {
                        Button { player.jump(to: entry) } label: {
                            HStack(spacing: 12) {
                                CoverView(tune: entry.tune, size: 42, radius: 8)
                                VStack(alignment: .leading, spacing: 1) {
                                    Text(entry.tune.title).font(.subheadline.weight(.medium)).lineLimit(1)
                                    if let by = entry.tune.artist, !by.isEmpty { Text(by).font(.caption).foregroundStyle(.white.opacity(0.6)).lineLimit(1) }
                                    if let reason = entry.reason { Text(reason).font(.caption2).foregroundStyle(.white.opacity(0.42)).lineLimit(1) }
                                }
                                Spacer(minLength: 0)
                            }
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        if entry.automatic { Image(systemName: "infinity").font(.caption).foregroundStyle(.white.opacity(0.45)).accessibilityLabel("Added by autoplay") }
                        Image(systemName: "line.3.horizontal").foregroundStyle(.white.opacity(0.35)).accessibilityHidden(true)
                    }
                    .listRowBackground(Color.clear).listRowSeparator(.hidden).listRowInsets(EdgeInsets(top: 5, leading: 0, bottom: 5, trailing: 4))
                }
                .onMove { player.move($0, to: $1) }
                .onDelete { player.remove($0) }
            }
            .listStyle(.plain).scrollContentBackground(.hidden)
            .overlay { if next.isEmpty { Text("Nothing else is queued.").font(.subheadline).foregroundStyle(.white.opacity(0.55)) } }
            Toggle(isOn: $autoplay) { Label("Autoplay similar songs", systemImage: "infinity").font(.subheadline) }.tint(Color(white: 0.55))
            if autoplay || player.flow.isRadio {
                Picker("What to play next", selection: $mood) { ForEach(Flow.Mood.allCases) { Text($0.name).tag($0.rawValue) } }.pickerStyle(.segmented).padding(.bottom, 10).accessibilityIdentifier("flow-mood")
            }
        }
        .accessibilityIdentifier("queue")
        .onChange(of: mood) { _ in player.pickAgain() }
        .onChange(of: autoplay) { on in if on { player.plan() } else { player.dropPicks() } }
    }
}

/// Sheets and alerts that belong to the music, wherever the user is. Only one place may show them at a time.
struct PlayerSheets: ViewModifier {
    /// This is the place that's in front.
    let active: Bool
    @EnvironmentObject private var library: Library
    @ObservedObject private var player = Player.shared
    @State private var signingIn = false

    func body(content: Content) -> some View {
        content
            .sheet(item: Binding(get: { active ? library.filing : nil }, set: { library.filing = $0 })) { FilingView(tunes: $0.tunes) }
            .alert("This didn't play", isPresented: Binding(get: { active && player.problem != nil }, set: { if !$0 { player.problem = nil } })) {
                if player.problem?.browser == true { Button("Sign in to YouTube") { signingIn = true } }
                Button("Try again") { player.problem = nil; player.resume() }
                Button("OK", role: .cancel) {}
            } message: { Text(player.problem?.message ?? "") }
            .fullScreenCover(isPresented: $signingIn, onDismiss: { player.resume() }) { BrowserView(start: Music.signInPage) { _, _, _ in signingIn = false } }
    }
}

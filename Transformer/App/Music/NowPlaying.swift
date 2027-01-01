import AVKit
import SwiftUI

/// What plays, above the tab bar on every screen.
struct MiniPlayer: View {
    static let height: CGFloat = 58, radius: CGFloat = 20
    @ObservedObject private var player = Player.shared
    @ObservedObject private var card = CardState.shared

    var body: some View {
        VStack(spacing: 8) {
            if let notice = player.notice, !player.isOpen { NoticeText(text: notice, undo: player.remedy == nil ? nil : { player.takeBack() }) }
            if let tune = player.tune {
                MiniFace(tune: tune).dynamicTypeSize(...DynamicTypeSize.xxLarge)
                    .frame(height: Self.height)
                    .background { CardSpot() }
                    .frame(maxWidth: 560)
                    .glass(Self.radius, smoked: true)
                    .clipShape(RoundedRectangle(cornerRadius: Self.radius, style: .continuous))
                    .shadow(color: .black.opacity(0.4), radius: 16, y: 7)
                    .contextMenu {
                        TuneMenu(tune: tune)
                        Button(role: .destructive) { player.close() } label: { Label("Stop and clear", systemImage: "xmark") }
                    }
                    // While the big player is out, this place is empty.
                    .opacity(card.isHere ? 0 : 1)
                    .padding(.horizontal, 10)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .padding(.bottom, player.tune == nil ? 0 : 6)
        .animation(Motion.swap, value: player.notice)
        .animation(Motion.card, value: player.tune == nil)
    }
}

/// What the small player shows. A swipe to the side skips, a pull upwards opens the big one.
struct MiniFace: View {
    static let inset: CGFloat = 9, coverSize: CGFloat = 40, coverRadius: CGFloat = 8
    let tune: Tune
    var showsCover = true
    @ObservedObject private var player = Player.shared
    @State private var aside: CGFloat = 0
    @State private var isPulled = false
    @GestureState private var isTouched = false

    var body: some View {
        HStack(spacing: 0) {
            HStack(spacing: 11) {
                CatchingCover(tune: tune).frame(width: Self.coverSize, height: Self.coverSize).opacity(showsCover ? 1 : 0)
                VStack(alignment: .leading, spacing: 1) {
                    Marquee(text: tune.title, font: .subheadline.weight(.semibold)).modifier(Rising(song: tune.id, text: tune.title))
                    if let by = tune.artist ?? tune.detail, !by.isEmpty { Text(by).font(.caption).foregroundStyle(.white.opacity(0.62)).lineLimit(1).modifier(Rising(song: tune.id, text: by, wait: 0.07)) }
                }
                .id(tune.id)
                .transition(.opacity)
                .offset(x: aside).opacity(1 - Double(min(1, abs(aside) / 150)))
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading).contentShape(Rectangle())
            // Not a Button: that would also open the big player at the end of a swipe.
            .onTapGesture { player.isOpen = true }
            .accessibilityElement(children: .ignore).accessibilityAddTraits(.isButton)
            .accessibilityIdentifier("mini-player").accessibilityLabel("Now playing: \(tune.title)")
            .simultaneousGesture(DragGesture(minimumDistance: 12)
                .updating($isTouched) { _, on, _ in on = true }
                .onChanged { drag in
                    isPulled = true
                    if abs(drag.translation.width) > abs(drag.translation.height) { aside = drag.translation.width * 0.8 }
                }
                .onEnded { drag in
                    isPulled = false
                    let way = drag.translation
                    // A thumb that only slipped a little meant to tap.
                    if way.height < -24 && abs(way.height) > abs(way.width) || hypot(way.width, way.height) < 20 { player.isOpen = true; return withAnimation(Motion.touch) { aside = 0 } }
                    guard abs(aside) > 70 || abs(drag.predictedEndTranslation.width) > 240, abs(way.width) > abs(way.height) else { return withAnimation(Motion.touch) { aside = 0 } }
                    let left = way.width < 0
                    Feel.tap()
                    withAnimation(.easeIn(duration: 0.13)) { aside = left ? -170 : 170 }
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.13) {
                        if left { player.next() } else { player.stepBack() }
                        aside = left ? 120 : -120
                        withAnimation(Motion.swap) { aside = 0 }
                    }
                })
            // iOS took the finger away, for a call or an alert. Then the swipe never ends by itself.
            .onChange(of: isTouched) { if !$0, isPulled { isPulled = false; withAnimation(Motion.touch) { aside = 0 } } }
            Button { Feel.tap(); player.toggle() } label: {
                ZStack { if player.isBuffering { ProgressView() } else { PlayGlyph(isPlaying: player.isPlaying, size: 21) } }
            }
            .buttonStyle(GlowButton(size: 46)).accessibilityLabel(player.isPlaying ? "Pause" : "Play").accessibilityIdentifier("mini-toggle")
            SkipButton(size: 17, room: 46)
        }
        .foregroundStyle(.white)
        .padding(.leading, Self.inset).padding(.trailing, 6)
        .animation(Motion.fade, value: tune.id)
    }
}

/// The cover in the small player. When another one lands in it, it gives way and springs back.
private struct CatchingCover: View {
    let tune: Tune
    @ObservedObject private var landed = Catch.shared
    @State private var size: CGFloat = 1

    var body: some View {
        SongCover(tune: tune, radius: MiniFace.coverRadius)
            .scaleEffect(size)
            .onChange(of: landed.count) { _ in
                guard !UIAccessibility.isReduceMotionEnabled else { return }
                withAnimation(.easeOut(duration: 0.08)) { size = 1.22 }
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.08) { withAnimation(.spring(response: 0.42, dampingFraction: 0.42)) { size = 1 } }
            }
    }
}

struct NoticeText: View {
    let text: String
    /// Takes back what the text is about.
    var undo: (() -> Void)?
    var body: some View {
        HStack(spacing: 0) {
            Text(text).font(.footnote.weight(.medium)).multilineTextAlignment(.center)
                .padding(.leading, 16).padding(.trailing, undo == nil ? 16 : 4).padding(.vertical, 10)
            if let undo {
                Button { Feel.tap(); undo() } label: { Text("Undo").font(.footnote.weight(.bold)).padding(.horizontal, 14).frame(minHeight: 44).contentShape(Rectangle()) }
                    .buttonStyle(PressedCard()).accessibilityIdentifier("undo")
            }
        }
        .foregroundStyle(.white).glass(18, smoked: true).padding(.horizontal, 20)
        .transition(.scale(scale: 0.86).combined(with: .opacity))
    }
}

/// The name gives way while the cover flies past it, so that they never lie on top of each other.
private struct StepsAside: ViewModifier, Animatable {
    /// From the place under the cover (0) to the one beside it (1).
    var way: Double
    var animatableData: Double { get { way } set { way = newValue } }
    func body(content: Content) -> some View { content.opacity(min(1, max(0, 1 - way / 0.3, (way - 0.8) / 0.18))) }
}

/// What the big player shows. The cover isn't in here: that one flies above it.
struct NowPlayingFace: View {
    let plan: CardPlan
    let tune: Tune
    @Binding var quiet: Bool
    @Binding var equalizer: Bool
    @EnvironmentObject private var library: Library
    @ObservedObject private var player = Player.shared
    @ObservedObject private var store = MusicStore.shared
    @ObservedObject private var card = CardState.shared
    @AppStorage("vinyl") private var vinyl = false
    @ObservedObject private var haptics = MusicHaptics.shared
    /// Goes up with every touch, so that the controls stay a while.
    @State private var touches = 0

    private var isLyrics: Bool { card.side == .lyrics }
    /// While they fade away the buttons still count, at the place where they were.
    private var isAway: Bool { isLyrics && plan.quiet && plan.gone }

    var body: some View {
        ZStack(alignment: .topLeading) {
            Button { player.isOpen = false } label: { Capsule().fill(.white.opacity(0.36)).frame(width: 38, height: 5).frame(width: 120, height: 26).contentShape(Rectangle()) }
                .buttonStyle(.plain).accessibilityLabel("Close the player").accessibilityIdentifier("now-close")
                .frame(width: plan.size.width).offset(y: plan.insets.top - 4)
            stage
            // These have a fixed place, so the letters can't grow without end.
            names.dynamicTypeSize(...DynamicTypeSize.xxLarge).frame(width: plan.names.width, height: plan.names.height).offset(x: plan.names.minX, y: plan.names.minY)
            controls.dynamicTypeSize(...DynamicTypeSize.xxLarge).frame(width: plan.controls.width, height: plan.controls.height)
                // What can't be seen at all can't be touched either, so a trace stays until they're gone.
                .opacity(isAway ? 0 : quiet && isLyrics ? 0.02 : 1).allowsHitTesting(!isAway).accessibilityHidden(isAway)
                .offset(x: plan.controls.minX, y: plan.controls.minY)
            if isAway {
                // A touch where the controls were brings them back, and so does pulling there.
                let lies = plan.size.width > plan.size.height * 1.05
                let room = lies ? plan.controls : CGRect(x: 0, y: plan.size.height - 150, width: plan.size.width, height: 150)
                Color.clear.contentShape(Rectangle()).frame(width: room.width, height: room.height).offset(x: room.minX, y: room.minY)
                    .gesture(DragGesture(minimumDistance: 0).onEnded { _ in wake() }).accessibilityLabel("Show the controls").accessibilityAddTraits(.isButton).accessibilityIdentifier("now-wake")
            }
        }
        .overlay(alignment: .top) { if let notice = player.notice, player.isOpen { NoticeText(text: notice, undo: player.remedy == nil ? nil : { player.takeBack() }).padding(.top, plan.insets.top + 8) } }
        .animation(Motion.swap, value: player.notice)
        .task(id: "\(isLyrics) \(player.isPlaying) \(touches) \(tune.id)") {
            // Whoever sings along needs the words, not the buttons.
            guard isLyrics, player.isPlaying, !UIAccessibility.isVoiceOverRunning else { return }
            try? await Task.sleep(nanoseconds: 5_000_000_000)
            if !Task.isCancelled { withAnimation(Motion.swap) { quiet = true } }
        }
        .onChange(of: touches) { _ in if quiet { withAnimation(Motion.swap) { quiet = false } } }
        .onChange(of: isLyrics && player.isPlaying) { Awake.set("lyrics", $0) }
        .onDisappear { Awake.set("lyrics", false) }
        .onAppear { Awake.set("lyrics", isLyrics && player.isPlaying) }
    }

    private func wake() {
        touches += 1
        if quiet { withAnimation(Motion.swap) { quiet = false } }
    }

    // MARK: Upper part

    @ViewBuilder private var stage: some View {
        switch card.side {
        case .cover:
            if player.showsVideo {
                // Lying down, the right half belongs to the controls.
                let room = plan.size.width > plan.size.height * 1.05 ? plan.stage.width : plan.size.width - 24
                let width = min(room, plan.cover.height * 16 / 9), height = width * 9 / 16
                ZStack {
                    Color.black
                    VideoStage(engine: player.engine)
                    if player.isLoading { ProgressView().controlSize(.large) }
                }
                .frame(width: width, height: height).clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                // The shadow of a plain shape: that of a film would have to be made again for every picture of it.
                .background { RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color.black.shadow(.drop(color: .black.opacity(0.5), radius: 30, y: 16))) }
                .offset(x: plan.cover.midX - width / 2, y: plan.cover.midY - height / 2)
                .transition(.opacity)
            }
        case .lyrics:
            LyricsView(tune: tune, moved: { touches += 1; if quiet { withAnimation(Motion.swap) { quiet = false } } })
                .overlay(alignment: .bottomTrailing) {
                    if !player.isLive {
                        SingControl { touches += 1 }.padding(.trailing, 12).padding(.bottom, 14)
                            .opacity(isAway ? 0 : quiet ? 0.02 : 1).allowsHitTesting(!isAway).accessibilityHidden(isAway)
                    }
                }
                .frame(width: plan.stage.width + 24, height: max(1, plan.stage.height)).offset(x: plan.stage.minX - 12, y: plan.stage.minY)
                .transition(.asymmetric(insertion: .opacity.combined(with: .offset(y: 46)), removal: .opacity))
        case .queue:
            QueueView()
                .frame(width: plan.stage.width, height: max(1, plan.stage.height)).offset(x: plan.stage.minX, y: plan.stage.minY)
                .transition(.asymmetric(insertion: .opacity.combined(with: .offset(y: 46)), removal: .opacity))
        }
    }

    private var names: some View {
        HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Marquee(text: tune.title, font: .title3.weight(.semibold)).modifier(Rising(song: tune.id, text: tune.title)).accessibilityIdentifier("now-title")
                if let by = tune.artist ?? tune.detail, !by.isEmpty {
                    Button { if let artist = tune.artistPage { Go.open(artist, library) } } label: { Marquee(text: by, font: .title3).modifier(Rising(song: tune.id, text: by, wait: 0.07)) }
                        .buttonStyle(.plain).foregroundStyle(.white.opacity(0.6)).disabled(tune.artistId == nil).accessibilityLabel(by)
                }
            }
            .id(tune.id).transition(.opacity)
            .modifier(StepsAside(way: card.side == .cover ? 0 : 1))
            Button {
                store.toggleLike(tune)
                if store.likes(tune) { card.hearts += 1; Feel.land() } else { Feel.tap() }
            } label: { Image(systemName: store.likes(tune) ? "heart.fill" : "heart").font(.title3).bounces(card.hearts) }
                .buttonStyle(GlowButton(size: 40))
                .accessibilityLabel(store.likes(tune) ? "Remove from liked" : "Like").accessibilityIdentifier("like")
            Menu { more } label: { Image(systemName: "ellipsis").font(.body.weight(.bold)).frame(width: 32, height: 32).background(.white.opacity(0.14), in: Circle()).frame(width: 40, height: 44).contentShape(Rectangle()) }
                .accessibilityLabel("More").accessibilityIdentifier("now-more")
        }
        .animation(Motion.fade, value: tune.id)
    }

    // MARK: Lower part

    private var controls: some View {
        VStack(spacing: 0) {
            Scrubber(clock: player.clock, isLive: player.isLive, isMoving: player.isPlaying && !player.isBuffering, format: player.format, loop: player.loop, loopStart: player.loopStart) { touches += 1; player.seek(to: $0) }
                .frame(height: 52)
            HStack(spacing: 0) {
                Spacer(minLength: 0)
                SkipButton(back: true, size: 31) { touches += 1 }.accessibilityIdentifier("now-previous")
                Spacer(minLength: 0)
                Button { touches += 1; Feel.tap(); player.toggle() } label: {
                    ZStack { if player.isBuffering { ProgressView().controlSize(.large).tint(.white) } else { PlayGlyph(isPlaying: player.isPlaying, size: 45) } }
                }
                .buttonStyle(GlowButton(size: 88)).accessibilityLabel(player.isPlaying ? "Pause" : "Play").accessibilityIdentifier("now-toggle")
                Spacer(minLength: 0)
                SkipButton(size: 31) { touches += 1 }.accessibilityIdentifier("now-next")
                Spacer(minLength: 0)
            }
            .frame(height: 92)
            VolumeBar { touches += 1 }.frame(height: 40)
            HStack(spacing: 0) {
                side("quote.bubble", .lyrics, "Lyrics")
                Spacer()
                if ["youtube", "match"].contains(tune.source) || tune.kind == "video" {
                    round("play.rectangle", on: player.showsVideo, "Video") { withAnimation(Motion.swap) { card.side = .cover }; player.setVideo(!player.showsVideo) }
                    Spacer()
                }
                if MusicHaptics.isOffered {
                    round(haptics.isOn ? MusicHaptics.symbol : MusicHaptics.symbolOff, on: haptics.isOn, "Haptics") { feel() }
                        .background { Thump(isOn: haptics.isOn).frame(width: 40, height: 40) }
                        .accessibilityLabel("Music Haptics")
                    Spacer()
                }
                round("record.circle", on: vinyl, "Record") { withAnimation(Motion.swap) { quiet = false; card.side = .cover }; if player.showsVideo { player.setVideo(false) }; vinyl.toggle(); Feel.land() }
                    .accessibilityLabel(vinyl ? "Show the cover" : "Turn it into a record")
                Spacer()
                AirPlayButton().frame(width: 44, height: 44).accessibilityLabel("Speakers and headphones")
                Spacer()
                if player.sleep != nil {
                    Menu { SleepMenu() } label: { Image(systemName: "moon.zzz.fill").font(.title3).frame(width: 44, height: 44) }.accessibilityLabel("Sleep timer")
                    Spacer()
                }
                side("list.bullet", .queue, "Queue")
            }
            .frame(height: 52)
        }
    }

    private func feel() {
        touches += 1
        haptics.isOn.toggle()
        guard haptics.isOn else { return player.say("Music Haptics is off") }
        Feel.success()
        player.say(tune.isLive || player.showsVideo ? "Music Haptics is on. It works with songs, not with this." : "Music Haptics is on. Hold your iPhone and feel it.")
    }

    private func side(_ symbol: String, _ side: CardState.Side, _ name: String) -> some View {
        round(symbol, on: card.side == side, name) { withAnimation(Motion.swap) { quiet = false; card.side = card.side == side ? .cover : side } }
    }

    private func round(_ symbol: String, on: Bool, _ name: String, _ action: @escaping () -> Void) -> some View {
        Button { touches += 1; Feel.tap(); action() } label: {
            Image(systemName: symbol).redraws().font(.title3.weight(on ? .semibold : .regular)).foregroundStyle(on ? .black : .white.opacity(0.72))
                .frame(width: 40, height: 40)
                .background { Circle().fill(.white.opacity(0.9)).scaleEffect(on ? 1 : 0.5).opacity(on ? 1 : 0) }
                .animation(Motion.touch, value: on)
        }
        .buttonStyle(GlowButton(size: 46))
        .accessibilityLabel(name).accessibilityAddTraits(on ? .isSelected : []).accessibilityIdentifier("now-" + name.lowercased())
    }

    @ViewBuilder private var more: some View {
        TuneMenu(tune: tune)
        Divider()
        Button { withAnimation(Motion.swap) { quiet = false; card.side = .cover }; vinyl.toggle(); Feel.land() } label: { Label(vinyl ? "Show the cover" : "Turn it into a record", systemImage: vinyl ? "photo" : "record.circle") }
        if MusicHaptics.isOffered, haptics.isOn {
            Menu { Picker("Music Haptics", selection: $haptics.part) { ForEach(Feeling.Part.allCases) { Text($0.name).tag($0) } } } label: { Label("Music Haptics", systemImage: MusicHaptics.symbol) }
        }
        Menu { SleepMenu() } label: { Label("Sleep timer", systemImage: "moon.zzz") }
        Button { equalizer = true } label: { Label("Equalizer", systemImage: "slider.vertical.3") }
        Menu {
            Picker("Speed", selection: $player.speed) { ForEach([Float(0.5), 0.75, 0.9, 1, 1.1, 1.25, 1.5, 2], id: \.self) { Text($0 == 1 ? "Normal" : "\($0.formatted())×").tag($0) } }
        } label: { Label("Speed", systemImage: "gauge.with.needle") }
        if !player.isLive { Menu { LoopMenu() } label: { Label("Repeat a part", systemImage: "repeat") } }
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

private struct LoopMenu: View {
    @ObservedObject private var player = Player.shared
    var body: some View {
        Button { player.startLoop() } label: { Label("Begin here", systemImage: "a.circle") }
        if player.loopStart != nil { Button { player.endLoop() } label: { Label("End here", systemImage: "b.circle") } }
        if player.loopStart != nil || player.loop != nil { Button(role: .destructive) { player.forgetLoop() } label: { Label("Turn off", systemImage: "xmark") } }
    }
}

/// Under the position bar while a part is repeated: one tap sets its end, the next one turns it off.
private struct LoopPill: View {
    @ObservedObject private var player = Player.shared
    var body: some View {
        Button { Feel.tap(); if player.loop == nil { player.endLoop() } else { player.forgetLoop() } } label: {
            HStack(spacing: 5) {
                Image(systemName: player.loop == nil ? "b.circle" : "repeat")
                if let part = player.loop {
                    Text(clockText(part.lowerBound) + " – " + clockText(part.upperBound))
                    Image(systemName: "xmark").font(.caption2.weight(.bold)).opacity(0.6)
                } else { Text("End here") }
            }
            .lineLimit(1).foregroundStyle(.black)
            .padding(.horizontal, 10).padding(.vertical, 4).background(.white.opacity(0.9), in: Capsule())
            .contentShape(Rectangle().inset(by: -9))
        }
        .buttonStyle(PressedCard())
        .accessibilityLabel(player.loop == nil ? "The part ends here" : "Stop repeating the part").accessibilityIdentifier("loop")
    }
}

private struct Scrubber: View {
    @ObservedObject var clock: Player.Clock
    let isLive: Bool
    let isMoving: Bool
    let format: String
    let loop: ClosedRange<Double>?
    let loopStart: Double?
    let seek: (Double) -> Void
    @State private var held: Double?

    /// Where the repeated part is, as parts of the song. While its end isn't chosen, both ends are the same.
    private func marks(_ length: Double) -> ClosedRange<Double>? {
        guard let from = loop?.lowerBound ?? loopStart else { return nil }
        let start = min(1, max(0, from / length)), end = min(1, max(0, (loop?.upperBound ?? from) / length))
        return start...max(start, end)
    }

    var body: some View {
        let length = max(clock.length, 0.1), time = held.map { $0 * length } ?? clock.time
        VStack(spacing: 0) {
            StretchBar(value: isLive ? 1 : clock.time / length, isEnabled: !isLive && clock.length > 0, held: $held, glides: isMoving, wave: { isLive ? nil : Beat.shared.pulse?.wave(60) }, marks: marks(length), ended: { part in seek(part * length); Feel.land() })
                .accessibilityElement().accessibilityLabel("Position").accessibilityValue("\(clockText(time)) of \(clockText(clock.length))").accessibilityIdentifier("position")
                .accessibilityAdjustableAction { seek(time + ($0 == .increment ? 10 : -10)) }
            HStack {
                Text(isLive ? "LIVE" : clockText(time)).frame(minWidth: 54, alignment: .leading)
                Spacer()
                if loop != nil || loopStart != nil { LoopPill().transition(.opacity.combined(with: .scale(scale: 0.9))) } else if !format.isEmpty {
                    Label(format, systemImage: "waveform").labelStyle(.titleAndIcon).lineLimit(1)
                        .padding(.horizontal, 8).padding(.vertical, 3).background(.white.opacity(0.10), in: Capsule())
                        .opacity(held == nil ? 1 : 0)
                        .transition(.opacity.combined(with: .scale(scale: 0.9)))
                        .accessibilityIdentifier("format")
                }
                Spacer()
                Text(isLive || clock.length <= 0 ? "" : "-" + clockText(max(0, clock.length - time))).frame(minWidth: 54, alignment: .trailing)
            }
            .font(.caption.monospacedDigit().weight(.medium)).foregroundStyle(.white.opacity(held == nil ? 0.55 : 1))
            .offset(y: held == nil ? 0 : 5)
            .animation(Motion.touch, value: held == nil)
            .animation(Motion.fade, value: format)
            .animation(Motion.swap, value: loop)
            .animation(Motion.swap, value: loopStart)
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

struct QueueView: View {
    @EnvironmentObject private var library: Library
    @ObservedObject private var player = Player.shared
    @AppStorage("autoplay") private var autoplay = true
    @AppStorage("flow-mood") private var mood = Flow.Mood.balanced.rawValue
    /// When the queue was opened: then its songs come in one after the other.
    @State private var arrived = Date()
    @State private var naming = false
    @State private var name = ""

    var body: some View {
        let next = player.comingUp
        VStack(spacing: 10) {
            HStack(spacing: 10) {
                pill("shuffle", player.isShuffled, "Shuffle") { player.toggleShuffle() }
                pill(player.repeats == .one ? "repeat.1" : "repeat", player.repeats != .off, "Repeat") { player.nextRepeat() }
                pill("infinity", autoplay, "Autoplay similar songs") { autoplay.toggle() }
            }
            if autoplay || player.flow.isRadio {
                Picker("What to play next", selection: $mood) { ForEach(Flow.Mood.allCases) { Text($0.name).tag($0.rawValue) } }.pickerStyle(.segmented).accessibilityIdentifier("flow-mood")
                    .transition(.opacity.combined(with: .scale(scale: 0.96)))
            }
            HStack {
                Text("Coming up").font(.headline)
                Spacer()
                Menu {
                    Button { name = "Queue of " + Date().formatted(.dateTime.day().month(.wide)); naming = true } label: { Label("Save as a new playlist…", systemImage: "plus") }
                    Button { library.filing = .init(tunes: songs) } label: { Label("Add to a playlist…", systemImage: "music.note.list") }
                } label: { Label("Save", systemImage: "text.badge.plus").font(.subheadline).frame(minHeight: 34).contentShape(Rectangle()) }
                    .disabled(songs.isEmpty).accessibilityLabel("Save the queue as a playlist").accessibilityIdentifier("queue-save")
                if !next.isEmpty {
                    Button("Clear") { Dust.away(next.prefix(40).map(\.id)) { withAnimation(Motion.swap) { player.clearComingUp() } } }.font(.subheadline).padding(.leading, 8)
                }
            }
            .padding(.top, 4)
            List {
                ForEach(next) { entry in
                    HStack(spacing: 12) {
                        Button { Feel.tap(); player.jump(to: entry) } label: {
                            HStack(spacing: 12) {
                                CoverView(tune: entry.tune, size: 46, radius: 7)
                                VStack(alignment: .leading, spacing: 1) {
                                    Text(entry.tune.title).font(.subheadline.weight(.medium)).lineLimit(1)
                                    if let by = entry.tune.artist, !by.isEmpty { Text(by).font(.caption).foregroundStyle(.white.opacity(0.6)).lineLimit(1) }
                                    if let reason = entry.reason { Text(reason).font(.caption2).foregroundStyle(.white.opacity(0.42)).lineLimit(1) }
                                }
                                Spacer(minLength: 0)
                            }
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(PressedCard())
                        if entry.automatic { Image(systemName: "infinity").font(.caption).foregroundStyle(.white.opacity(0.45)).accessibilityLabel("Added by autoplay") }
                        Image(systemName: "line.3.horizontal").foregroundStyle(.white.opacity(0.35)).accessibilityHidden(true)
                    }
                    .cascades(next.prefix(13).firstIndex { $0.id == entry.id } ?? 99, arrived)
                    .canCrumble(entry.id)
                    .listRowBackground(Color.clear).listRowSeparator(.hidden).listRowInsets(EdgeInsets(top: 5, leading: 0, bottom: 5, trailing: 4))
                }
                .onMove { player.move($0, to: $1) }
                .onDelete { player.remove($0) }
            }
            .listStyle(.plain).scrollContentBackground(.hidden).scrollIndicators(.hidden)
            .environment(\.defaultMinListRowHeight, 40)
            .mask(LinearGradient(stops: [.init(color: .clear, location: 0), .init(color: .black, location: 0.035), .init(color: .black, location: 0.9), .init(color: .clear, location: 1)], startPoint: .top, endPoint: .bottom))
            .overlay { if next.isEmpty { Text("Nothing else is queued.").font(.subheadline).foregroundStyle(.white.opacity(0.55)) } }
        }
        .accessibilityIdentifier("queue")
        .animation(Motion.swap, value: next.map(\.id))
        .animation(Motion.swap, value: autoplay)
        .onChange(of: mood) { _ in player.pickAgain() }
        .onChange(of: autoplay) { on in if on { player.plan() } else { player.dropPicks() } }
        .alert("Save the queue", isPresented: $naming) {
            TextField("Name", text: $name)
            Button("Save") { let list = MusicStore.shared.makePlaylist(name, songs); player.say("Saved as “\(list.name)”") }
            Button("Cancel", role: .cancel) {}
        } message: { Text(summary(songs)) }
    }

    /// The whole queue, also what has played already. Radio stations aren't songs.
    private var songs: [Tune] {
        var seen = Set<String>()
        return player.queue.map(\.tune).filter { !$0.isLive && seen.insert($0.id).inserted }
    }

    private func pill(_ symbol: String, _ on: Bool, _ name: String, _ action: @escaping () -> Void) -> some View {
        Button { Feel.tick(); action() } label: {
            Image(systemName: symbol).font(.body.weight(.semibold)).foregroundStyle(on ? .black : .white.opacity(0.85))
                .frame(maxWidth: .infinity).frame(height: 38)
                .background { Capsule().fill(.white.opacity(on ? 0.9 : 0.12)) }
                .contentShape(Capsule())
                .animation(Motion.touch, value: on)
        }
        .buttonStyle(PressedCard()).accessibilityLabel(name).accessibilityAddTraits(on ? .isSelected : []).accessibilityIdentifier("now-" + (symbol == "infinity" ? "autoplay" : name.lowercased()))
    }
}

/// Sheets and alerts that belong to the music, wherever the user is. Only one place may show them at a time.
struct PlayerSheets: ViewModifier {
    /// This is the place that's in front.
    let active: Bool
    @EnvironmentObject private var library: Library
    @ObservedObject private var player = Player.shared
    @ObservedObject private var sheets = Sheets.shared
    @State private var signingIn = false
    private var isFree: Bool { active && sheets.open.isEmpty && library.filing == nil && library.details == nil }

    func body(content: Content) -> some View {
        content
            .sheet(item: Binding(get: { active ? library.filing : nil }, set: { library.filing = $0 })) { FilingView(tunes: $0.tunes).asSheet() }
            .sheet(item: Binding(get: { active ? library.details : nil }, set: { library.details = $0 })) { SongDetails(tune: $0).asSheet() }
            .alert("This didn't play", isPresented: Binding(get: { isFree && player.problem != nil }, set: { if !$0 { player.problem = nil } })) {
                if player.problem?.browser == true { Button("Sign in to YouTube") { signingIn = true } }
                Button("Try again") { player.problem = nil; player.resume() }
                Button("OK", role: .cancel) {}
            } message: { Text(player.problem?.message ?? "") }
            .fullScreenCover(isPresented: $signingIn, onDismiss: { player.resume() }) { BrowserView(start: Music.signInPage) { _, _, _ in signingIn = false } }
    }
}

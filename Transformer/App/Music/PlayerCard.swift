import SwiftUI

/// Where the big player is on its way between the small one and the whole screen.
@MainActor
final class CardState: ObservableObject {
    static let shared = CardState()
    enum Side { case cover, lyrics, queue }
    @Published var side = Side.cover
    /// It exists. Stays true until it has landed.
    @Published var isHere = false
    /// It covers the screen, or is getting there.
    @Published var isUp = false
    /// Nothing behind it can be seen, so nothing there has to be drawn.
    @Published var covers = false
    /// Counts likes, for the jump of the heart.
    @Published var hearts = 0
    private let spots = NSHashTable<UIView>.weakObjects()

    fileprivate func add(_ view: UIView) { spots.add(view) }
    /// Where the small player is on screen right now.
    var place: CGRect? {
        spots.allObjects.first { $0.window != nil && $0.bounds.width > 60 }.map { $0.convert($0.bounds, to: nil) }
    }
}

/// What's behind the open player isn't drawn while nobody can see it. On its own, so that nothing else is worked out again.
struct HiddenBehindPlayer: ViewModifier {
    @ObservedObject private var card = CardState.shared
    func body(content: Content) -> some View { content.opacity(card.covers ? 0 : 1) }
}

/// Marks the small player, so that the big one can grow out of it.
struct CardSpot: UIViewRepresentable {
    func makeUIView(context: Context) -> UIView {
        let view = UIView()
        view.isUserInteractionEnabled = false
        CardState.shared.add(view)
        return view
    }
    func updateUIView(_ view: UIView, context: Context) {}
}

/// Where everything is in the big player. All of it follows from the size of the screen, so everything can move at once.
struct CardPlan {
    var size: CGSize
    var insets: EdgeInsets
    var side: CardState.Side
    /// The controls have stepped aside for the lyrics.
    var quiet: Bool
    /// They're out of sight, and only now they move out of the way.
    var gone: Bool
    var names: CGRect
    var cover: CGRect
    var stage: CGRect
    var controls: CGRect
    static let controlsHeight: CGFloat = 236

    init(_ size: CGSize, _ insets: EdgeInsets, side: CardState.Side, quiet: Bool, gone: Bool, nameHeight: CGFloat) {
        (self.size, self.insets, self.side, self.quiet, self.gone) = (size, insets, side, quiet, gone)
        let top = insets.top + 12, bottom = max(insets.bottom, 14)
        if size.width > size.height * 1.05 {
            // Lying down: the cover on the left, the rest on the right.
            let left = insets.leading + 28, right = size.width - insets.trailing - 28, half = (right - left - 36) / 2
            let tall = nameHeight + 10 + Self.controlsHeight, y = max(top, (size.height - tall) / 2)
            let side1 = min(half, size.height - top - bottom - 16)
            stage = CGRect(x: left, y: top + 10, width: half, height: size.height - top - 10)
            if side == .cover {
                cover = CGRect(x: left + (half - side1) / 2, y: (size.height - side1) / 2, width: side1, height: side1)
                names = CGRect(x: right - half, y: y, width: half, height: nameHeight)
            } else {
                cover = CGRect(x: right - half, y: y, width: nameHeight, height: nameHeight)
                names = CGRect(x: right - half + nameHeight + 12, y: y, width: half - nameHeight - 12, height: nameHeight)
            }
            controls = CGRect(x: right - half, y: y + nameHeight + 10, width: half, height: Self.controlsHeight)
            return
        }
        let edge = max(size.width < 380 ? 22 : 28, (size.width - 560) / 2), wide = size.width - 2 * edge
        controls = CGRect(x: edge, y: size.height - bottom - Self.controlsHeight, width: wide, height: Self.controlsHeight)
        if side == .cover {
            names = CGRect(x: edge, y: controls.minY - nameHeight - 6, width: wide, height: nameHeight)
            let room = CGRect(x: edge, y: top + 22, width: wide, height: max(80, names.minY - top - 22 - 22)), length = min(room.width, room.height)
            cover = CGRect(x: room.midX - length / 2, y: room.midY - length / 2, width: length, height: length)
            stage = room
        } else {
            let small: CGFloat = 66
            cover = CGRect(x: edge, y: top + 18, width: small, height: small)
            names = CGRect(x: edge + small + 14, y: cover.midY - nameHeight / 2, width: wide - small - 14, height: nameHeight)
            let away = quiet && side == .lyrics
            stage = CGRect(x: edge, y: cover.maxY + 10, width: wide, height: (away ? size.height : controls.minY - 2) - cover.maxY - 10)
            if away, gone { controls.origin.y = size.height + 30 }
        }
    }
}

/// The big player: it grows out of the small one, follows the finger, and shrinks back into it.
struct PlayerCard: View {
    @ObservedObject private var player = Player.shared
    @ObservedObject private var card = CardState.shared
    @ScaledMetric(relativeTo: .title3) private var nameHeight: CGFloat = 54
    @State private var home = CGRect.zero
    @State private var last: Tune?
    @State private var quiet = false
    /// A little later than [quiet]: a finger that's on its way means the button it saw.
    @State private var gone = false
    @State private var equalizer = false
    /// Nothing moves: then the corners can be the screen's own.
    @State private var isResting = false
    @State private var round = 0
    /// Being built once out of sight, so that it doesn't stumble the first time it opens.
    @State private var isWarming = false
    @State private var wasWarmed = false
    // The finger
    private enum Pull { case none, down, sideways, ignored }
    @State private var pull = Pull.none
    @State private var down: CGFloat = 0
    @State private var aside: CGFloat = 0
    @GestureState private var isTouched = false
    /// The cover was thrown out by hand.
    @State private var isThrown = false
    @State private var thrown = 0
    @AppStorage("vinyl") private var vinyl = false
    @AppStorage("always-120") private var always = true

    var body: some View {
        GeometryReader { room in
            let insets = room.safeAreaInsets
            let size = CGSize(width: room.size.width + insets.leading + insets.trailing, height: room.size.height + insets.top + insets.bottom)
            ZStack(alignment: .topLeading) {
                if card.isHere || isWarming, let tune = player.tune ?? last {
                    layers(tune, size, insets).opacity(card.isHere ? 1 : 0).allowsHitTesting(card.isHere).accessibilityHidden(!card.isHere)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .ignoresSafeArea()
            .onChange(of: player.isOpen) { change($0, size) }
        }
        .ignoresSafeArea(.keyboard)
        .foregroundStyle(.white)
        .sheet(isPresented: $equalizer) { EqualizerView().asSheet() }
        .onChange(of: player.tune) { if let new = $0 { last = new } }
        .task(id: isResting && down <= 0) {
            guard isResting, down <= 0 else { return card.covers = false }
            // When it was pulled and let go, it's still on its way back up.
            try? await Task.sleep(nanoseconds: 600_000_000)
            if !Task.isCancelled { card.covers = true }
        }
        .onChange(of: card.isHere && always) { Frames.shared.hold("player", $0) }
        .task(id: player.tune?.id) { await prepare() }
        // The next cover is there before it's needed.
        // The covers of what comes next are there before anybody opens the queue.
        .task(id: player.nextUp(9).map(\.tune.id)) {
            try? await Task.sleep(nanoseconds: 1_200_000_000)
            for entry in player.nextUp(9) where !Task.isCancelled { _ = await Covers.load(entry.tune, 46) }
        }
        .task(id: quiet) {
            // The robot's touches arrive seconds late, so for it they fade longer.
            if quiet { try? await Task.sleep(nanoseconds: UInt64(max(0.45, UserDefaults.standard.double(forKey: "fade-seconds")) * 1_000_000_000)) }
            if !Task.isCancelled { gone = quiet }
        }
        .task(id: player.nextUp(1).first?.tune.id) { if card.isHere, let next = player.nextUp(1).first?.tune, let image = await Covers.load(next, 360) { await Liquid.prepare(image) } }
    }

    // MARK: Drawing

    private func layers(_ tune: Tune, _ size: CGSize, _ insets: EdgeInsets) -> some View {
        let up = card.isUp, still = UIAccessibility.isReduceMotionEnabled
        let part = min(1, max(0, down) / size.height)
        let whole = CGRect(origin: .zero, size: size), rect = up ? whole.offsetBy(dx: 0, dy: max(0, down)) : still ? whole : home
        let plan = CardPlan(size, insets, side: card.side, quiet: quiet, gone: quiet && gone, nameHeight: min(nameHeight, 80))
        let corner: CGFloat = !up ? min(MiniPlayer.radius, rect.height / 2) : isResting && down <= 0 ? 0 : insets.top > 24 || insets.leading > 24 ? 50 : 14
        return ZStack(alignment: .topLeading) {
            Color.black.opacity(up ? 0.55 * (1 - part) : 0).frame(width: size.width, height: size.height).allowsHitTesting(up)
            ZStack(alignment: .topLeading) {
                backdrop(tune, plan).frame(width: size.width, height: size.height)
                    .opacity(up ? 1 : 0).animation(up ? .easeOut(duration: 0.2) : .easeIn(duration: 0.34), value: up)
                if !card.covers {
                    MiniFace(tune: tune, showsCover: false).dynamicTypeSize(...DynamicTypeSize.xxLarge).frame(width: max(home.width, 1), height: max(home.height, 1))
                        .opacity(up ? 0 : 1).animation(up ? .easeOut(duration: 0.12) : .easeIn(duration: 0.2).delay(0.18), value: up)
                        .allowsHitTesting(false).accessibilityHidden(true)
                }
                NowPlayingFace(plan: plan, tune: tune, quiet: $quiet, equalizer: $equalizer)
                    .frame(width: size.width, height: size.height, alignment: .topLeading)
                    .offset(x: up || still ? 0 : (home.width - size.width) / 2)
                    .opacity(up ? 1 : 0).animation(up ? .easeOut(duration: 0.28).delay(0.08) : .easeOut(duration: 0.16), value: up)
                cover(tune, plan)
                HeartsLayer().frame(width: size.width, height: size.height).allowsHitTesting(false).accessibilityHidden(true)
            }
            .frame(width: max(rect.width, 1), height: max(rect.height, 1), alignment: .topLeading)
            // Glass while it's small. Behind the whole screen nobody would see it, but it would cost as much.
            .background { if !card.covers { RoundedRectangle(cornerRadius: corner, style: .continuous).fill(.black.opacity(0.74)).background(.ultraThinMaterial) } }
            .clipShape(RoundedRectangle(cornerRadius: corner, style: .continuous))
            .background { if !up { RoundedRectangle(cornerRadius: corner, style: .continuous).fill(.black.opacity(0.4)).shadow(color: .black.opacity(0.5), radius: 16, y: 7) } }
            .scaleEffect(up ? 1 - part * 0.12 : 1, anchor: .top)
            .offset(x: rect.minX, y: rect.minY)
            .opacity(up || !still ? 1 : 0)
            .gesture(drag(plan))
            .onChange(of: isTouched) { if !$0 { letGo() } }
            .accessibilityElement(children: .contain).accessibilityAddTraits(.isModal).accessibilityAction(.escape) { player.isOpen = false }
        }
    }

    private func backdrop(_ tune: Tune, _ plan: CardPlan) -> some View {
        // New colours spread from where the cover is.
        let source = UnitPoint(x: plan.cover.midX / max(1, plan.size.width), y: plan.cover.midY / max(1, plan.size.height))
        return ZStack {
            Theme.ink
            CoverGlow(tune: tune, source: source, dances: card.isUp)
            LinearGradient(colors: [.black.opacity(0.10), .black.opacity(0.52)], startPoint: .top, endPoint: .bottom)
        }
    }

    /// There's one cover. It flies from the small player to the middle of the screen, and to the corner when the lyrics come.
    private func cover(_ tune: Tune, _ plan: CardPlan) -> some View {
        let up = card.isUp, big = up && card.side == .cover, hides = up && player.showsVideo
        let small = MiniFace.coverSize, rect = up ? plan.cover : CGRect(x: MiniFace.inset, y: (home.height - small) / 2, width: small, height: small)
        return CoverStage(tune: tune, place: player.index, isBig: big && !hides, isPlaying: player.isPlaying, isRecord: vinyl && up, cuts: isThrown, twice: { like(tune, $0, $1, plan) }, held: { vinyl.toggle() })
            .frame(width: rect.width, height: rect.height)
            .scaleEffect(big && !player.isPlaying ? 0.78 : 1)
            .animation(Motion.cover, value: player.isPlaying)
            .rotationEffect(.degrees(Double(aside / 70)))
            .offset(x: rect.minX + (big ? aside : 0), y: rect.minY)
            .opacity(hides ? 0 : 1)
            .animation(Motion.fade, value: hides)
            .allowsHitTesting(false).accessibilityHidden(true)
    }

    /// Two taps on the cover: a heart springs up and flies to its place.
    private func like(_ tune: Tune, _ place: CGPoint, _ colors: [UIColor], _ plan: CardPlan) {
        let store = MusicStore.shared
        if !store.likes(tune) { store.toggleLike(tune) }
        Feel.success()
        let heart = CGPoint(x: plan.names.maxX - 70, y: plan.names.midY)
        Hearts.burst(at: place, to: heart, colors: colors) { card.hearts += 1; Feel.land() }
    }

    // MARK: Moving

    /// The colours of the song, and the first time everything else, before somebody opens the player.
    private func prepare() async {
        guard let tune = player.tune else { return }
        Liquid.start()
        await LivingCoverView.prepare(await Covers.load(tune, 48))
        guard !wasWarmed else { return }
        try? await Task.sleep(nanoseconds: 900_000_000)
        guard !Task.isCancelled, !card.isHere else { return }
        isWarming = true
        try? await Task.sleep(nanoseconds: 500_000_000)
        isWarming = false
        wasWarmed = true
    }

    private func change(_ open: Bool, _ size: CGSize) {
        round += 1
        let mine = round
        let spot = card.place ?? CGRect(x: 10, y: size.height - 150, width: size.width - 20, height: MiniPlayer.height)
        if open {
            guard !card.isUp else { return }
            // The keyboard would stay in front of it.
            UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
            home = spot
            last = player.tune
            quiet = false
            card.isHere = true
            // One moment to appear where the small player is; then it grows.
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.03) {
                guard mine == round else { return }
                withAnimation(Motion.card) { card.isUp = true }
            }
            Frames.shared.move(1.5)
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.75) { if mine == round { isResting = true } }
            // Nobody would find out by themselves.
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.6) {
                guard mine == round, !UserDefaults.standard.bool(forKey: "cover-hint") else { return }
                UserDefaults.standard.set(true, forKey: "cover-hint")
                player.say("Tap the cover twice to like it. Hold it, and it turns into a record.")
            }
        } else {
            guard card.isHere else { return }
            home = spot
            isResting = false
            card.covers = false
            Frames.shared.move(1.2)
            withAnimation(Motion.card) { card.isUp = false; down = 0; aside = 0 }
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.56) { if mine == round { card.isHere = false } }
        }
    }

    private func drag(_ plan: CardPlan) -> some Gesture {
        DragGesture(minimumDistance: 9, coordinateSpace: .global)
            .updating($isTouched) { _, on, _ in on = true }
            .onChanged { drag in
                let way = drag.translation, from = drag.startLocation
                if pull == .none {
                    // A finger on the record turns it.
                    if vinyl, card.side == .cover, !player.showsVideo, hypot(from.x - plan.cover.midX, from.y - plan.cover.midY) < plan.cover.width / 2 { return pull = .ignored }
                    if abs(way.height) > abs(way.width) {
                        // Lyrics and the queue scroll by themselves.
                        pull = way.height > 0 && (card.side == .cover || !plan.stage.contains(from)) ? .down : .ignored
                    } else { pull = card.side == .cover && !player.showsVideo && plan.cover.insetBy(dx: -20, dy: -10).contains(from) ? .sideways : .ignored }
                }
                switch pull {
                case .down: down = max(0, way.height - 9)
                case .sideways: aside = way.width
                default: break
                }
            }
            .onEnded { drag in
                let coming = drag.predictedEndTranslation
                switch pull {
                case .down where down > 150 || coming.height > 480 && down > 24:
                    pull = .none
                    player.isOpen = false
                case .sideways where aside < -90 || coming.width < -260: throwAway(-1, plan)
                case .sideways where aside > 90 || coming.width > 260: throwAway(1, plan)
                default: break
                }
            }
    }

    /// The finger is gone, or the system took it away.
    private func letGo() {
        let was = pull
        pull = .none
        guard was == .down || was == .sideways else { return }
        withAnimation(Motion.swap) { down = 0; if was == .sideways { aside = 0 } }
    }

    /// The cover flies off to one side, and the next one comes in from the other.
    private func throwAway(_ way: CGFloat, _ plan: CardPlan) {
        pull = .none
        Feel.tap()
        let far = plan.size.width
        thrown += 1
        let mine = thrown
        withAnimation(.easeIn(duration: 0.17)) { aside = way * far }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.17) {
            isThrown = true
            // Counted from the last one: fast fingers throw several in a row.
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { if mine == thrown { isThrown = false } }
            if way < 0 { player.next() } else { player.stepBack() }
            aside = -way * far
            withAnimation(Motion.swap) { aside = 0 }
        }
    }
}

/// The cover of what plays. A new one fades in over the old one.
struct SongCover: View {
    let tune: Tune
    var radius: CGFloat = 14
    @State private var image: UIImage?

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
        ZStack {
            Color(white: 0.13)
            if let image {
                Color.clear.overlay { Image(uiImage: image).resizable().scaledToFill() }.clipped().id(ObjectIdentifier(image)).transition(.opacity)
            } else {
                GeometryReader { box in
                    Image(systemName: tune.isLive ? "antenna.radiowaves.left.and.right" : "music.note").font(.system(size: box.size.width * 0.36, weight: .light)).foregroundStyle(Theme.silver)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
            }
        }
        .clipShape(shape)
        .overlay(shape.strokeBorder(.white.opacity(0.10), lineWidth: 0.5))
        .task(id: tune.art ?? tune.id) {
            if image == nil { image = Covers.ready(tune, 360) ?? Covers.rough(tune) }
            let found = await Covers.load(tune, 360)
            guard !Task.isCancelled else { return }
            withAnimation(.easeInOut(duration: 0.38)) { image = found }
            // The last song's cover is gone by now, so this one may take its time.
            guard found == nil, let late = await Covers.insist(tune, 360), !Task.isCancelled else { return }
            withAnimation(.easeInOut(duration: 0.38)) { image = late }
        }
    }
}

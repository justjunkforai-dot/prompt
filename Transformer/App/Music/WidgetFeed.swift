import Combine
import Network
import os
import SwiftUI
import WidgetKit

/// Tells the widgets what's going on, and does what their buttons say.
@MainActor
final class WidgetFeed: ObservableObject {
    static let shared = WidgetFeed()

    @Published private(set) var board = Board()
    private var watching: Set<AnyCancellable> = []
    private var waiting: Task<Void, Never>?
    private let desk = FrontDesk()
    private var turn = 0, resting = UIBackgroundTaskIdentifier.invalid
    nonisolated private static let writing = OSAllocatedUnfairLock(initialState: 0)
    private var hasSpoken = false, wasAway = false
    /// Mixes and new songs change rarely and take longer to put together than the song that's playing.
    private struct Shelves { var mixes: [(mix: Board.Mix, covers: [Tune])], fresh: [Tune], unseen: Int, ready: [String] }
    private var shelves: Shelves?
    private var sorting: Task<Void, Never>?
    private var pictures: [String: Picture] = [:], fetching: Set<String> = []
    /// Pictures from the last time the app ran, for when a button has just woken it.
    private var remembered: [String: Board.Song] = [:]
    static let file = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("board.plist")

    private struct Picture: Sendable { var data: Data; var tint: [Double] }

    func start() {
        guard #available(iOS 18.0, *), watching.isEmpty else { return }
        if let last = Board.unpack(try? Data(contentsOf: Self.file)) {
            board = last
            let small: [Board.Song] = last.next + last.fresh + last.mixes.flatMap(\.covers), large: [Board.Song] = last.now.map { [$0.song] } ?? []
            for song in small + large where song.cover != nil { remembered[Self.name(song.title, song.artist)] = song }
        }
        let player = Player.shared, store = MusicStore.shared
        let often: [AnyPublisher<Void, Never>] = [
            player.$queue.map { _ in }.eraseToAnyPublisher(), player.$index.map { _ in }.eraseToAnyPublisher(),
            player.$isPlaying.map { _ in }.eraseToAnyPublisher(), player.$isLoading.map { _ in }.eraseToAnyPublisher(),
            store.$all.map { _ in }.eraseToAnyPublisher(), MusicHaptics.shared.$isOn.map { _ in }.eraseToAnyPublisher(),
        ]
        let seldom: [AnyPublisher<Void, Never>] = [
            store.$all.map { _ in }.eraseToAnyPublisher(), ForYou.shared.$page.map { _ in }.eraseToAnyPublisher(),
            Fresh.shared.$memory.map { _ in }.eraseToAnyPublisher(), Offline.shared.$cached.map { _ in }.eraseToAnyPublisher(),
        ]
        Publishers.MergeMany(often).sink { [weak self] in self?.soon() }.store(in: &watching)
        Publishers.MergeMany(seldom).sink { [weak self] in self?.sortSoon() }.store(in: &watching)
        let center = NotificationCenter.default
        center.publisher(for: UIApplication.didEnterBackgroundNotification).sink { [weak self] _ in self?.wasAway = true }.store(in: &watching)
        center.publisher(for: UIApplication.willTerminateNotification).sink { [weak self] _ in self?.sayGoodbye() }.store(in: &watching)
    }

    #if DEBUG
    /// The other tests want to be alone.
    func stop() { watching = []; waiting?.cancel(); waiting = nil; sorting?.cancel(); sorting = nil; shelves = nil; hasSpoken = false; desk.close() }
    #endif

    /// Several things change at once when a song ends. The widgets hear of it once.
    func soon() {
        guard !watching.isEmpty, waiting == nil else { return }
        waiting = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 300_000_000)
            if !Task.isCancelled { await self?.publish() }
        }
    }

    /// Not while the next song is sliding in: that has to stay smooth.
    private func sortSoon() {
        guard sorting == nil else { return }
        sorting = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 2_500_000_000)
            self?.sorting = nil
            self?.sort()
            self?.soon()
        }
    }
    private func sort() {
        let mixes = ForYou.shared.cards.prefix(4).map { mix in
            (mix: Board.Mix(id: mix.id, title: mix.title, detail: mix.detail, symbol: MixCover.symbol(of: mix), covers: [], plays: !mix.isReleases), covers: MixCover.pictures(of: mix))
        }
        let ready = Quick.allCases.map(\.rawValue).filter { name in MusicChoice(rawValue: name).map { !$0.tunes.isEmpty } ?? false }
        shelves = Shelves(mixes: Array(mixes), fresh: Array((Fresh.shared.mix?.tunes ?? []).prefix(6)), unseen: Fresh.shared.memory.unseen, ready: ready)
    }

    func publish() async {
        guard #available(iOS 18.0, *) else { return }
        waiting?.cancel()
        waiting = nil
        let old = board, new = make(), isFirst = !hasSpoken
        guard isFirst || !new.says(theSameAs: old) else { return }
        board = new
        hasSpoken = true
        #if DEBUG
        Diary.note("the app says: \(new.now?.song.title ?? "nothing"), playing \(new.now?.isPlaying ?? false), moving \(new.now?.isMoving ?? false), cover \(new.now?.song.cover?.count ?? 0), folder \(Mailbox.folder != nil)")
        #endif
        turn += 1
        let mine = turn, file = Self.file
        // Writing takes a few thousandths of a second. At 120 pictures a second that's too long to do it here.
        let sealed = await Task.detached(priority: .userInitiated) { () -> Data? in
            guard let data = new.packed() else { return nil }
            Self.writing.withLock { last in
                guard mine > last else { return }
                last = mine
                Mailbox.write(data)
                try? data.write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            }
            return Mailbox.folder == nil ? Mailbox.seal(data) : nil
        }.value
        guard mine == turn else { return await publishAgain(since: old) }
        if let sealed {
            // While an app sleeps, iOS may take its doors away.
            let isUnsure = wasAway || UIApplication.shared.applicationState != .active
            wasAway = false
            await desk.offer(sealed, anew: isUnsure)
            stayUp()
        }
        tell(isFirst, old, new)
    }

    /// Something newer came in between. The widgets have to hear about what changed before that, too.
    private func publishAgain(since old: Board) async { hasSpoken = false; soon() }

    /// The widgets ask right after they were told. The app has to be awake to answer.
    private func stayUp() {
        guard UIApplication.shared.applicationState != .active, resting == .invalid else { return }
        resting = UIApplication.shared.beginBackgroundTask { [weak self] in Task { @MainActor in self?.sleepAgain() } }
        Task { [weak self] in try? await Task.sleep(nanoseconds: 8_000_000_000); self?.sleepAgain() }
    }
    private func sleepAgain() {
        if resting != .invalid { UIApplication.shared.endBackgroundTask(resting); resting = .invalid }
    }

    @available(iOS 18.0, *)
    private func tell(_ isFirst: Bool, _ old: Board, _ new: Board) {
        let center = WidgetCenter.shared, buttons = new.ready != old.ready
        if isFirst { center.reloadAllTimelines() } else {
            if new.now != old.now || new.next != old.next || buttons { center.reloadTimelines(ofKind: WidgetKind.now) }
            if new.now != old.now || new.inSteps != old.inSteps || buttons { center.reloadTimelines(ofKind: WidgetKind.vinyl) }
            if new.mixes != old.mixes { center.reloadTimelines(ofKind: WidgetKind.mixes) }
            if new.fresh != old.fresh || new.unseen != old.unseen { center.reloadTimelines(ofKind: WidgetKind.fresh) }
            if buttons { center.reloadTimelines(ofKind: WidgetKind.quick); center.reloadTimelines(ofKind: WidgetKind.quickLock) }
        }
        if isFirst || new.now?.isPlaying != old.now?.isPlaying { ControlCenter.shared.reloadControls(ofKind: WidgetKind.playControl) }
        if isFirst || new.haptics != old.haptics { ControlCenter.shared.reloadControls(ofKind: WidgetKind.feelControl) }
    }

    /// The app was swiped away: with it the music stops.
    private func sayGoodbye() {
        guard #available(iOS 18.0, *), board.now?.isPlaying == true else { return }
        board = board.asleep()
        board.now?.time = Player.shared.clock.time
        if let data = board.packed() { Mailbox.write(data) }
        for kind in [WidgetKind.now, WidgetKind.vinyl] { WidgetCenter.shared.reloadTimelines(ofKind: kind) }
        ControlCenter.shared.reloadControls(ofKind: WidgetKind.playControl)
    }

    // MARK: What's on the board

    static let stepsKey = "record-in-steps"

    private func make() -> Board {
        let player = Player.shared
        var new = board
        new.date = Date()
        new.now = player.tune.map { tune in
            let time = player.clock.time, isMoving = player.isPlaying && !player.isLoading, speed = Double(max(0.25, player.speed))
            let length = player.isLive ? 0 : player.clock.length > 0 ? player.clock.length : tune.duration ?? 0
            var now = Board.Now(song: song(tune, 110), isPlaying: player.isPlaying, isMoving: isMoving, isLiked: MusicStore.shared.likes(tune), time: time, length: length)
            if length > 0, isMoving {
                now.began = Date().addingTimeInterval(-time / speed)
                now.ends = Date().addingTimeInterval(max(0, length - time) / speed)
            }
            return now
        }
        new.next = player.comingUp.prefix(3).map { song($0.tune, 48, id: $0.id.uuidString) }
        new.haptics = MusicHaptics.shared.isOn
        new.inSteps = UserDefaults.standard.bool(forKey: Self.stepsKey) ? true : nil
        // Until they've been looked through, what was there the last time stays.
        guard let shelves else { return new }
        new.mixes = shelves.mixes.map { shelf in
            var mix = shelf.mix
            mix.covers = shelf.covers.map { song($0, 64) }
            return mix
        }
        new.fresh = shelves.fresh.map { song($0, 64) }
        (new.unseen, new.ready) = (shelves.unseen, shelves.ready)
        return new
    }

    private static func name(_ title: String, _ artist: String) -> String { title + "\n" + artist }

    /// With its cover when that's here already. If not, it's fetched and everything is said again.
    private func song(_ tune: Tune, _ side: Double, id: String? = nil) -> Board.Song {
        var song = Board.Song(id: id ?? tune.id, title: tune.title, artist: tune.artist ?? "")
        let key = "\(Covers.name(tune)) \(Int(side))"
        if let picture = pictures[key] { (song.cover, song.tint) = (picture.data, picture.tint) } else {
            if let last = remembered[Self.name(song.title, song.artist)] { (song.cover, song.tint) = (last.cover, last.tint) }
            fetch(tune, side, key)
        }
        return song
    }

    private func fetch(_ tune: Tune, _ side: Double, _ key: String) {
        guard fetching.insert(key).inserted else { return }
        Task {
            let image = await Covers.load(tune, side)
            #if DEBUG
            if side > 100 { Diary.note("the cover of \(tune.title): \(image.map { "\($0.size)" } ?? "none") from \(tune.art ?? "nowhere")") }
            #endif
            let picture = await Task.detached(priority: .utility) { image.flatMap { Self.small($0, side * 3) } }.value
            guard let picture else {
                // No picture, or no internet. Not asked for again right away.
                try? await Task.sleep(nanoseconds: 120_000_000_000)
                fetching.remove(key)
                return
            }
            if pictures.count > 80 { pictures.removeAll() }
            pictures[key] = picture
            fetching.remove(key)
            soon()
        }
    }

    /// Square, no larger than it's shown, and with the colour it has when you squint.
    nonisolated private static func small(_ image: UIImage, _ pixels: Double) -> Picture? {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let width = Double(image.size.width), height = Double(image.size.height)
        guard width > 0, height > 0 else { return nil }
        func square(_ side: Double) -> UIImage {
            let scale = side / min(width, height), size = CGSize(width: width * scale, height: height * scale)
            return UIGraphicsImageRenderer(size: CGSize(width: side, height: side), format: format).image { _ in
                image.draw(in: CGRect(x: (side - size.width) / 2, y: (side - size.height) / 2, width: size.width, height: size.height))
            }
        }
        let made = square(min(pixels, min(width, height) * Double(image.scale)))
        guard let data = made.jpegData(compressionQuality: 0.82) else { return nil }
        return Picture(data: data, tint: tint(of: made))
    }

    nonisolated static func tint(of image: UIImage) -> [Double] {
        var pixel = [UInt8](repeating: 0, count: 4)
        let space = CGColorSpaceCreateDeviceRGB()
        guard let picture = image.cgImage, let context = CGContext(data: &pixel, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 4, space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return [0.24, 0.26, 0.32] }
        context.interpolationQuality = .medium
        context.draw(picture, in: CGRect(x: 0, y: 0, width: 1, height: 1))
        let average = UIColor(red: CGFloat(pixel[0]) / 255, green: CGFloat(pixel[1]) / 255, blue: CGFloat(pixel[2]) / 255, alpha: 1)
        var hue: CGFloat = 0, depth: CGFloat = 0, light: CGFloat = 0
        average.getHue(&hue, saturation: &depth, brightness: &light, alpha: nil)
        // A little stronger than the average, which is always muddy, and dark enough for white letters.
        let chosen = UIColor(hue: hue, saturation: min(1, depth * 1.4), brightness: min(0.62, max(0.30, light)), alpha: 1)
        var red: CGFloat = 0, green: CGFloat = 0, blue: CGFloat = 0
        chosen.getRed(&red, green: &green, blue: &blue, alpha: nil)
        return [Double(red), Double(green), Double(blue)]
    }

    // MARK: Buttons

    /// "toggle", "next", "mix:daily-1"… Comes back when the widgets have been told, because iOS draws them again right after.
    func press(_ what: String) async {
        start()
        let player = Player.shared, word = what.prefix { $0 != ":" }, rest = String(what.dropFirst(word.count + 1))
        switch word {
        case "toggle", "play":
            if player.tune == nil { await play(MusicChoice.mix.tunes) } else if word == "toggle" { player.toggle() } else if !player.isPlaying { player.resume() }
        case "pause": player.pause()
        case "next": player.next()
        case "previous": player.previous()
        case "like": if let tune = player.tune { MusicStore.shared.toggleLike(tune); player.tellSystem() }
        case "jump": if let entry = player.queue.first(where: { $0.id.uuidString == rest }) { player.jump(to: entry) }
        case "mix": await play(ForYou.shared.mix(rest)?.tunes ?? [])
        case "fresh":
            let tunes = Fresh.shared.mix?.tunes ?? []
            await play(tunes, at: tunes.firstIndex { $0.id == rest } ?? 0)
        case "choice":
            guard let choice = MusicChoice(rawValue: rest) else { break }
            await play(choice.tunes, shuffled: choice != .mix && choice != .weekly)
        case "feel", "numb": MusicHaptics.shared.isOn = word == "feel"
        default: break
        }
        await publish()
    }

    private func play(_ tunes: [Tune], at start: Int = 0, shuffled: Bool = false) async {
        // Right after the start nobody has looked yet what's on the phone.
        await Offline.shared.lookNow()
        if !tunes.isEmpty { Player.shared.play(tunes, at: start, shuffled: shuffled) }
    }
}

/// Hands the board to widgets that can't open the app's folder. Only this phone can reach it, and only our widgets can read it.
final class FrontDesk: @unchecked Sendable {
    private let line = DispatchQueue(label: "front-desk")
    private var listener: NWListener?, packet = Data(), place = 0
    private var opened: (() -> Void)?

    /// Comes back when somebody can ask for it.
    func offer(_ data: Data, anew: Bool) async {
        await withCheckedContinuation { (done: CheckedContinuation<Void, Never>) in
            line.async {
                self.packet = data
                self.opened?()
                guard anew || self.listener == nil else { return done.resume() }
                self.opened = { self.opened = nil; done.resume() }
                self.line.asyncAfter(deadline: .now() + 1) { self.opened?() }
                self.place = 0
                guard let old = self.listener else { return self.open() }
                self.listener = nil
                old.stateUpdateHandler = { state in if case .cancelled = state { self.open() } }
                old.cancel()
            }
        }
    }

    func close() { line.async { self.listener?.cancel(); self.listener = nil } }

    private func open() {
        guard Mailbox.ports.indices.contains(place), let port = NWEndpoint.Port(rawValue: Mailbox.ports[place]) else { opened?(); return }
        let way = NWParameters.tcp
        way.requiredLocalEndpoint = .hostPort(host: "127.0.0.1", port: port)
        way.allowLocalEndpointReuse = true
        // Somebody else may have taken this one.
        func next() { place += 1; listener = nil; open() }
        guard let new = try? NWListener(using: way) else { return next() }
        new.newConnectionHandler = { [weak self] visitor in self?.serve(visitor) }
        new.stateUpdateHandler = { [weak self, weak new] state in
            guard let self, let new, self.listener === new else { return }
            if case .ready = state { self.opened?() }
            if case .failed = state { new.cancel(); self.place += 1; self.listener = nil; self.open() }
        }
        listener = new
        new.start(queue: line)
    }

    private func serve(_ visitor: NWConnection) {
        visitor.start(queue: line)
        visitor.send(content: packet, contentContext: .finalMessage, isComplete: true, completion: .contentProcessed { _ in })
        line.asyncAfter(deadline: .now() + 4) { visitor.cancel() }
    }
}

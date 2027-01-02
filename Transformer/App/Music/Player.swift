import AVFoundation
import Combine
import MediaPlayer
import SwiftUI

/// Plays the queue: in the app, on the lock screen, and in the background.
@MainActor
final class Player: NSObject, ObservableObject {
    static let shared = Player()

    struct Entry: Codable, Identifiable, Equatable {
        var id = UUID()
        var tune: Tune
        /// Picked by the app, not by the user.
        var automatic = false
        /// Why it was picked.
        var reason: String?
    }
    enum Repeat: String, Codable { case off, all, one }
    enum Sleep: Equatable { case at(Date), endOfSong }

    /// The moving parts, kept apart so that only the scrubber redraws twice a second.
    final class Clock: ObservableObject {
        @Published var time = 0.0
        @Published var length = 0.0
    }

    @Published private(set) var queue: [Entry] = []
    @Published private(set) var index = 0
    /// What the user wants; while loading nothing may be heard yet.
    @Published private(set) var isPlaying = false
    @Published private(set) var isLoading = false
    @Published private(set) var format = ""
    @Published private(set) var isLive = false
    @Published private(set) var isShuffled = false
    @Published private(set) var showsVideo = false
    @Published private(set) var sleep: Sleep?
    @Published var repeats = Repeat.off { didSet { queueChanged() } }
    @Published var speed: Float = 1 { didSet { if isPlaying, !isLoading { engine.rate = speed }; players.forEach { $0.defaultRate = speed }; Beat.shared.check(); tellSystem() } }
    /// The big player.
    @Published var isOpen = false
    /// Something to read in passing, like a song that was skipped.
    @Published private(set) var notice: String?
    /// Takes back what the notice is about, while it can be read.
    @Published private(set) var remedy: Undo?
    /// Something that needs an answer.
    @Published var problem: Downloader.Problem?
    let clock = Clock()
    /// The part of this song that's played again and again, in seconds.
    @Published private(set) var loop: ClosedRange<Double>?
    /// Where that part begins, while its end isn't chosen yet.
    @Published private(set) var loopStart: Double?
    private var loopSong: UUID?
    private var loopWatch: (player: AVQueuePlayer, token: Any)?
    /// How the current song got here, and in what form.
    private(set) var source: Music.Ready?
    /// What the engine plays, to look at its tracks.
    var playing: AVPlayerItem? { item }

    /// Two, so that songs can overlap. The one that isn't the engine holds the next song, or lets the last one fade out.
    private var players: [AVQueuePlayer]
    @Published private(set) var engine: AVQueuePlayer
    private var other: AVQueuePlayer { engine === players[0] ? players[1] : players[0] }
    private let store = MusicStore.shared
    private var item: AVPlayerItem?
    private var loading: Task<Void, Never>?
    private var ahead: (entry: UUID, task: Task<Music.Ready, Error>)?
    private var upcoming: Upcoming?
    /// Set while two songs overlap.
    private var fading: Task<Void, Never>?
    var isFading: Bool { fading != nil }
    private var planning: Task<Void, Never>?
    private var watching: Set<AnyCancellable> = []
    private var playerWatching: Set<AnyCancellable> = []
    private var ticking: [(player: AVQueuePlayer, token: Any)] = []
    private var itemWatching: Set<AnyCancellable> = []
    private var unshuffled: [UUID] = []
    private var fetchedWhole: Set<UUID> = []
    private var failures = 0
    private var resumeAfterCall = false
    /// When something outside the app paused the music last.
    private var pausedOutside = Date.distantPast
    /// When it was paused here.
    private var quietSince = Date.distantPast
    private var sleeping: Task<Void, Never>?
    private var noticing: Task<Void, Never>?
    private var saving: Task<Void, Never>?
    private var startTime = 0.0
    private var seeking = false
    private var seeks = 0
    /// A finger is on the record: nothing is heard until it lets go.
    private var isHeld = false
    private var artwork: (id: String, art: MPMediaItemArtwork)?
    /// The cover that's on its way to the lock screen.
    private var fetching: String?
    private var background = UIBackgroundTaskIdentifier.invalid
    private(set) var flow = Flow()
    /// Quieter than full, so that every song sounds as loud as the others.
    private var level: Float = 1 { didSet { setVolume() } }
    /// The sleep timer turns this down.
    private var dim: Float = 1 { didSet { setVolume() } }
    /// Goes up while the song before fades out.
    private var rise: Float = 1 { didSet { setVolume() } }
    /// Songs that were heard since the last time something was picked.
    private var lessons = 0
    /// Where the songs come from that go with others.
    var askWhatFits: ([Tune]) async throws -> [[Tune]] = { try await Music.follow($0) }
    /// How much of the current song was really heard.
    private var hearing: (entry: Entry, seconds: Double, last: Double)?
    /// Whether more than a moment of the current song came out of the speaker.
    private var hasSounded: Bool { heardOnce || soundsSince.map { abs(engine.currentTime().seconds - $0) > 0.7 } ?? false }
    /// It was heard before the user jumped somewhere else in it.
    private var heardOnce = false
    /// Where the current song was when it first really played.
    private var soundsSince: Double?
    private var began = Date.distantPast
    private var pushes = 0
    private var pushing: Task<Void, Never>?
    /// Why it stopped last, when it wasn't the user. For the tests.
    private(set) var stopped = ""

    var entry: Entry? { queue.indices.contains(index) ? queue[index] : nil }
    var tune: Tune? { entry?.tune }
    var comingUp: [Entry] { index + 1 < queue.count ? Array(queue[(index + 1)...]) : [] }
    /// Only the next few. A queue can be thousands of songs long, and copying it takes a while.
    func nextUp(_ count: Int) -> ArraySlice<Entry> { queue.dropFirst(index + 1).prefix(count) }
    var autoplays: Bool { UserDefaults.standard.object(forKey: "autoplay") as? Bool ?? true }

    // MARK: Setting up

    private override init() {
        let both = [AVQueuePlayer(), AVQueuePlayer()]
        players = both
        engine = both[0]
        super.init()
        watchPlayers()
        let center = NotificationCenter.default
        center.publisher(for: .AVPlayerItemDidPlayToEndTime).receive(on: DispatchQueue.main).sink { [weak self] note in self?.ended(note.object as? AVPlayerItem) }.store(in: &watching)
        center.publisher(for: .AVPlayerItemFailedToPlayToEndTime).receive(on: DispatchQueue.main).sink { [weak self] note in
            guard let self, let broken = note.object as? AVPlayerItem, broken === self.item else { return }
            self.broke(note.userInfo?[AVPlayerItemFailedToPlayToEndTimeErrorKey] as? Error)
        }.store(in: &watching)
        center.publisher(for: AVAudioSession.interruptionNotification).receive(on: DispatchQueue.main).sink { [weak self] note in self?.interrupted(note) }.store(in: &watching)
        center.publisher(for: AVAudioSession.routeChangeNotification).receive(on: DispatchQueue.main).sink { [weak self] note in
            // Headphones pulled out: nobody wants the speaker to go on.
            if note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue { self?.stopped = "headphones"; self?.stopForGood() }
        }.store(in: &watching)
        center.publisher(for: AVAudioSession.mediaServicesWereResetNotification).receive(on: DispatchQueue.main).sink { [weak self] _ in self?.startOver() }.store(in: &watching)
        center.publisher(for: UIApplication.didEnterBackgroundNotification).receive(on: DispatchQueue.main).sink { [weak self] _ in self?.save(); self?.store.save() }.store(in: &watching)
        store.likeChanged = { [weak self] tune, on in
            guard let self, self.flow.steps.contains(where: { Taste.song($0.tune) == Taste.song(tune) }) || self.tune?.id == tune.id else { return }
            self.flow.liked(tune, on)
            self.plan()
        }
        Equalizer.shared.changed = { [weak self] in self?.equalizerChanged() }
        Beat.shared.ask = { [weak self] in self?.heard }
        connectRemote()
        bringBack()
    }

    private func watchPlayers() {
        ticking.forEach { $0.player.removeTimeObserver($0.token) }
        ticking = []
        playerWatching = []
        for player in players {
            player.actionAtItemEnd = .pause
            // Videos go on as sound when the phone is locked.
            player.audiovisualBackgroundPlaybackPolicy = .continuesIfPossible
            let token = player.addPeriodicTimeObserver(forInterval: CMTime(seconds: 0.5, preferredTimescale: 600), queue: .main) { [weak self, weak player] time in
                Task { @MainActor in if let self, player === self.engine { self.tick(time.seconds) } }
            }
            ticking.append((player, token))
            player.publisher(for: \.timeControlStatus).receive(on: DispatchQueue.main).sink { [weak self, weak player] _ in if let self, player === self.engine { self.statusChanged() } }.store(in: &playerWatching)
            player.publisher(for: \.currentItem).receive(on: DispatchQueue.main).sink { [weak self] item in self?.arrived(at: item) }.store(in: &playerWatching)
        }
    }

    /// The part of iOS that makes the sound broke down and is back. Players from before stay silent, so there are new ones, and the song goes on where it was.
    private func startOver() {
        // The engine may have stopped a moment before the news gets here.
        let time = isLive ? 0 : clock.time, goesOn = isPlaying || Date().timeIntervalSince(pausedOutside) < 10
        forgetLoop()
        dropUpcoming()
        endFade()
        loading?.cancel()
        loading = nil
        players.forEach { $0.removeAllItems() }
        item = nil
        source = nil
        itemWatching = []
        // A jump that was on its way never arrives.
        seeking = false
        players = [AVQueuePlayer(), AVQueuePlayer()]
        engine = players[0]
        players.forEach { $0.defaultRate = speed }
        setVolume()
        watchPlayers()
        // What was paused is fetched when it's asked for.
        if goesOn { return load(index, at: time) }
        isLoading = false
        isHeld = false
        releaseBackground()
        tellSystem()
    }

    // MARK: Starting something

    func play(_ tunes: [Tune], at start: Int = 0, shuffled: Bool = false) {
        let offline = Offline.shared, playable = tunes.enumerated().filter { $0.element.plays && offline.canPlay($0.element) }
        guard !playable.isEmpty else { return offline.isOn && !tunes.isEmpty ? say("None of these are on this iPhone, and you're offline.") : () }
        var entries = playable.map { Entry(tune: $0.element) }
        var first = playable.firstIndex { $0.offset >= start } ?? 0
        leave(skipped: false)
        planning?.cancel()
        planning = nil
        flow.begin(entries.map(\.tune))
        unshuffled = entries.map(\.id)
        if shuffled { entries = Self.shuffled(entries); first = 0 }
        isShuffled = shuffled
        queue = entries
        failures = 0
        load(first)
    }

    func toggle() { isPlaying ? pause() : resume() }

    func resume() {
        guard entry != nil else { return }
        renewSleep()
        began = Date()
        pushes = 0
        // It has to be heard again before a pause counts as somebody's wish, or a call would end the music.
        soundsSince = nil
        heardOnce = false
        isPlaying = true
        isHeld = false
        if item == nil {
            if loading == nil || !isLoading { load(index, at: clock.time) }
        } else if !isLoading {
            activate()
            engine.playImmediately(atRate: speed)
        }
        tellSystem()
    }

    func pause() {
        guard isPlaying else { return }
        isPlaying = false
        quietSince = Date()
        endFade()
        engine.pause()
        Beat.shared.check()
        tellSystem()
        saveSoon()
    }

    /// Also not when a call that's going on is over.
    private func stopForGood() {
        resumeAfterCall = false
        pausedOutside = .distantPast
        pause()
    }

    func next() {
        failures = 0
        let skipped = leave(skipped: true)
        // Before the next one starts: what's coming shouldn't be more of the same.
        if skipped, flow.streak > 0 { replanNow() }
        if let place = place(after: index) { load(place) } else if repeats == .all, !queue.isEmpty { load(0) } else { seek(to: 0); pause(); listen() }
    }

    func previous() {
        failures = 0
        if clock.time > 3 || index == 0 {
            if let hearing, share(hearing) > 0.5 { leave(skipped: false); listen() }  // once more: that's a good sign
            seek(to: 0)
        } else { load(index - 1) }
    }

    /// Really the song before, wherever this one is.
    func stepBack() { failures = 0; if index > 0 { load(index - 1) } else { seek(to: 0) } }

    func jump(to entry: Entry) { if let i = queue.firstIndex(where: { $0.id == entry.id }) { failures = 0; load(i) } }

    func seek(to time: Double) {
        guard !isLive else { return }
        let target = max(0, clock.length > 0 ? min(time, clock.length - 0.2) : time)
        clock.time = target
        guard item != nil else { startTime = target; return }
        // A jump isn't something that was heard.
        if hasSounded { heardOnce = true } else { soundsSince = nil }
        seeking = true
        seeks += 1
        let mine = seeks
        engine.seek(to: CMTime(seconds: target, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero) { [weak self] _ in
            Task { @MainActor in
                // A newer jump ends this one early. Until that one is there too, the old time would show for a moment.
                guard let self, self.seeks == mine else { return }
                self.seeking = false
                Beat.shared.check()
                self.tellSystem()
            }
        }
    }

    /// Stops the sound under a finger without pausing, and lets it go on. Where to is up to `seek`, which comes first.
    func hold(_ on: Bool) {
        guard on != isHeld, item != nil || !on else { return }
        isHeld = on
        if on { endFade(); engine.pause() } else if isPlaying, !isLoading, item != nil { engine.playImmediately(atRate: speed) }
        Beat.shared.check()
    }

    /// Shows another time while the sound is held.
    func preview(_ time: Double) {
        guard isHeld, !isLive else { return }
        clock.time = max(0, clock.length > 0 ? min(time, clock.length - 0.2) : time)
    }

    // MARK: The queue

    func playNext(_ tunes: [Tune]) { insert(tunes, at: index + 1, word: "Plays next") }

    func addToQueue(_ tunes: [Tune]) {
        // What the user picks comes before what autoplay picked.
        insert(tunes, at: tail, word: "Added to the queue")
    }

    private func insert(_ tunes: [Tune], at place: Int, word: String) {
        let entries = tunes.filter(\.plays).map { Entry(tune: $0) }
        guard !entries.isEmpty else { return }
        if queue.isEmpty { return play(entries.map(\.tune)) }
        queue.insert(contentsOf: entries, at: min(place, queue.count))
        say(entries.count == 1 ? word : "\(word): \(entries.count) songs")
        queueChanged()
    }

    /// Places count from the first song after the current one.
    func move(_ from: IndexSet, to place: Int) {
        var rest = comingUp
        rest.move(fromOffsets: from, toOffset: place)
        // What the user moves stays where it's put.
        let moved = Set(from.compactMap { comingUp.indices.contains($0) ? comingUp[$0].id : nil })
        for i in rest.indices where moved.contains(rest[i].id) { rest[i].automatic = false }
        queue = Array(queue[...index]) + rest
        queueChanged()
    }
    func remove(_ places: IndexSet) {
        var rest = comingUp
        // Taking out something the app picked is a no to that song.
        for place in places where rest.indices.contains(place) && rest[place].automatic { flow.heard(rest[place].tune, worth: -0.5, chosen: false) }
        rest.remove(atOffsets: places)
        queue = Array(queue[...index]) + rest
        queueChanged()
    }
    func clearComingUp() {
        guard !queue.isEmpty else { return }
        queue = Array(queue[...index])
        queueChanged()
    }

    func toggleShuffle() {
        guard let entry else { return }
        if isShuffled {
            let places = Dictionary(uniqueKeysWithValues: unshuffled.enumerated().map { ($1, $0) })
            queue = queue.enumerated().sorted { (places[$0.element.id] ?? .max, $0.offset) < (places[$1.element.id] ?? .max, $1.offset) }.map(\.element)
            index = queue.firstIndex { $0.id == entry.id } ?? 0
        } else {
            unshuffled = queue.map(\.id)
            let mine = queue[..<tail].filter { $0.id != entry.id }
            queue = [entry] + Self.shuffled(Array(mine)) + queue[tail...].filter { $0.id != entry.id }
            index = 0
        }
        isShuffled.toggle()
        queueChanged()
    }

    /// Endless music in the style of one song.
    func startRadio(_ tune: Tune) {
        if self.tune?.id == tune.id, let entry {
            queue = [entry]
            index = 0
            dropUpcoming()
            if !isPlaying { resume() }
        } else { play([tune]) }
        isShuffled = false
        flow.begin([tune], radio: true)
        say("Finding similar songs…")
        plan(asked: true)
    }

    /// Plays a list in mixed order, with new songs in between that go with it.
    func playWithDiscoveries(_ tunes: [Tune]) {
        play(tunes, shuffled: true)
        let started = queue.first?.id
        say("Finding songs that go with these…")
        Task {
            guard let found = try? await ForYou.shared.fitting(tunes, round: Int.random(in: 0..<100_000), count: max(5, min(40, tunes.count / 3))), queue.first?.id == started, !found.isEmpty else { return }
            var place = index + 3
            for tune in found where place <= queue.count {
                queue.insert(Entry(tune: tune, automatic: true, reason: "Goes with this playlist"), at: place)
                place += 4
            }
            queueChanged()
        }
    }

    /// Stops and empties everything.
    func close() {
        leave(skipped: false)
        pause()
        loading?.cancel(); ahead?.task.cancel(); planning?.cancel()
        planning = nil
        ahead = nil; upcoming = nil
        endFade()
        players.forEach { $0.removeAllItems() }
        item = nil
        source = nil
        forgetLoop()
        Beat.shared.play(nil)
        isOpen = false; isLoading = false; showsVideo = false
        queue = []; index = 0
        clock.time = 0; clock.length = 0
        setSleep(nil)
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        saveSoon()
    }

    private func queueChanged() {
        saveSoon()
        lookAhead()
        planIfNeeded()
    }

    /// The song after this one, if it's already known.
    private var following: Entry? {
        if repeats == .one { return nil }
        if let place = place(after: index) { return queue[place] }
        return repeats == .all && queue.count > 1 ? queue.first { Offline.shared.canPlay($0.tune) } : nil
    }
    /// Without internet, songs that aren't here are passed over.
    private func place(after place: Int) -> Int? { queue.indices.first { $0 > place && Offline.shared.canPlay(queue[$0].tune) } }

    func connectionChanged() {
        guard !queue.isEmpty else { return }
        lookAhead()
        planIfNeeded()
    }

    // MARK: What the app picks

    /// Where the songs start that the app picked and may still change.
    private var tail: Int {
        var place = queue.count
        while place > index + 1, queue[place - 1].automatic { place -= 1 }
        return place
    }
    private var mayPick: Bool { (autoplays || flow.isRadio) && repeats == .off && !isLive && tune?.isLive == false }

    /// Mixed so that artists don't come in rows.
    private static func shuffled(_ entries: [Entry]) -> [Entry] { Flow.apart(entries, luck: .random(in: 0 ... .max)) { Taste.artists($0.tune).first ?? $0.tune.id } }

    private func planIfNeeded() {
        guard mayPick, tail - index <= 3 else { return }
        let picks = queue.count - tail
        // What the user can see coming up next stays; further back, the queue learns from what was heard.
        if picks < 8 { plan(keep: picks) } else if flow.streak > 0, lessons > 0 { plan(keep: 1) } else if lessons >= 3 { plan(keep: 3) }
    }

    /// Picks what follows, with what's known already and then with what the sites say about the newest songs.
    func plan(asked: Bool = false, keep: Int = 0) {
        guard mayPick, let entry else { return }
        planning?.cancel()
        lessons = 0
        if Offline.shared.isOn { return planOffline(asked: asked) }
        planning = Task {
            defer { if !Task.isCancelled { planning = nil } }
            let seeds = seeds(entry)
            let missing = seeds.map(\.tune).filter { !flow.knows($0) }
            do {
                if !missing.isEmpty {
                    let lists = try await askWhatFits(missing)
                    guard !Task.isCancelled else { return }
                    flow.learned(missing, lists)
                }
                if fill(seeds, keep: keep) == 0, asked { say("No similar songs were found.") }
            } catch is CancellationError {
            } catch {
                guard !Task.isCancelled, !queue.isEmpty else { return }
                // No internet: go on with what's on the phone.
                if comingUp.isEmpty { planOffline(asked: asked) }
            }
        }
    }

    private func planOffline(asked: Bool) {
        let mine = ForYou.shared, picks = Flow.offline(25, from: Offline.shared.songs, queue: queue[..<tail].map(\.tune), taste: mine.taste, profile: mine.profile, luck: .random(in: 0 ... .max))
        if !picks.isEmpty { replaceTail(picks, keeping: 0) }
        if asked { say(picks.isEmpty ? "No similar songs were found." : "You're offline, so these are from this iPhone.") }
    }

    /// After a skip there's no time to ask anyone.
    private func replanNow() {
        guard mayPick, let entry, queue.count > tail else { return }
        fill(seeds(entry), afterSkip: true)
    }

    private func seeds(_ entry: Entry) -> [(tune: Tune, weight: Double)] {
        let mine = ForYou.shared
        // Before the user's own songs run out, those at the end say where it goes.
        let from = tail > index + 1 ? queue[tail - 1] : entry
        let gone = flow.steps.last.map { $0.worth < 0 && Taste.song($0.tune) == Taste.song(from.tune) } ?? false
        return flow.seeds(now: gone ? nil : from.tune, chosen: !from.automatic, else: flow.streak >= 3 || !Flow.isKnownToOthers(from.tune) ? mine.taste.seeds(mine.profile, count: 3, luck: .random(in: 0 ... .max)).map(\.tune) : [])
    }

    @discardableResult private func fill(_ seeds: [(tune: Tune, weight: Double)], keep: Int = 0, afterSkip: Bool = false) -> Int {
        let mine = ForYou.shared, tail = tail
        // The next song is loaded already. It stays, unless it's by the artist who was just skipped or nothing hits the mark.
        var kept = min(keep, queue.count - tail)
        if kept == 0, queue.count > tail, tail == index + 1, upcoming?.entry == queue[tail].id || ahead?.entry == queue[tail].id {
            let skipped = afterSkip ? Taste.artists(flow.steps.last?.tune ?? queue[index].tune).first : nil
            if !afterSkip || flow.streak < 2 && Taste.artists(queue[tail].tune).first != skipped { kept = 1 }
        }
        let firm = queue[..<(tail + kept)].map(\.tune)
        let picks = flow.pick(25 - kept, after: seeds, queue: Array(firm.suffix(400)), taste: mine.taste, profile: mine.profile, mood: .chosen, luck: .random(in: 0 ... .max))
        if !picks.isEmpty { replaceTail(picks, keeping: kept) }
        return picks.count
    }

    private func replaceTail(_ picks: [Flow.Pick], keeping kept: Int) {
        queue = Array(queue[..<(tail + kept)]) + picks.map { Entry(tune: $0.tune, automatic: true, reason: $0.reason.isEmpty ? nil : $0.reason) }
        saveSoon()
        lookAhead()
    }

    // MARK: Learning from what happens

    private func share(_ heard: (entry: Entry, seconds: Double, last: Double)) -> Double {
        let length = clock.length > 0 ? clock.length : heard.entry.tune.duration ?? 0
        return length > 0 ? min(1, heard.seconds / length) : 0
    }
    private func listen() { hearing = entry.map { ($0, 0, clock.time) } }

    /// The current song is over, one way or another. Says whether that was a skip.
    @discardableResult private func leave(skipped: Bool) -> Bool {
        guard let heard = hearing else { return false }
        hearing = nil
        // Under two seconds is looking for a song, not listening to one.
        guard !heard.entry.tune.isLive, heard.seconds >= 2 || skipped else { return false }
        let part = share(heard), listen = Taste.Listen(tune: heard.entry.tune, date: Date(), share: part, skipped: skipped && part < 0.8, automatic: heard.entry.automatic)
        ForYou.shared.heard(listen)
        lessons += 1
        flow.heard(listen.tune, worth: store.likes(listen.tune) && !listen.skipped ? 1.6 : Taste.worth(listen), chosen: !listen.automatic)
        return listen.skipped
    }

    /// The user steers, or blocked something: pick again.
    func pickAgain() { if queue.count > tail || flow.isRadio { plan() } }
    func dropPicks() {
        guard queue.indices.contains(index), !flow.isRadio else { return }
        planning?.cancel()
        planning = nil
        queue = Array(queue[..<tail])
        queueChanged()
    }
    func dropBlocked() {
        let taste = ForYou.shared.taste, place = tail
        guard queue.indices.contains(index) else { return }
        queue = queue.enumerated().filter { $0.offset < place || !taste.isBlocked($0.element.tune) }.map(\.element)
        queueChanged()
    }

    // MARK: Loading

    private func load(_ place: Int, at time: Double = 0, whole: Bool = false) {
        guard queue.indices.contains(place) else { return }
        renewSleep()
        loading?.cancel()
        if queue[place].id != hearing?.entry.id { leave(skipped: false) }
        index = place
        let entry = queue[place], tune = entry.tune
        forgetLoop(unless: entry.id)
        // Straight from the prepared one when it's the next in line.
        if !whole, time == 0, !showsVideo, let next = upcoming, next.entry == entry.id {
            isPlaying = true
            if next.apart { return blend(next, over: 0) }
            engine.advanceToNextItem()
            return adopt(next)
        }
        dropUpcoming(except: entry.id)
        endFade()
        engine.pause()
        engine.removeAllItems()
        item = nil
        source = nil
        itemWatching = []
        isHeld = false
        Beat.shared.play(nil)
        isLoading = true
        isPlaying = true
        isLive = tune.isLive
        if !whole { format = "" }
        startTime = time
        clock.time = time
        clock.length = tune.duration ?? 0
        holdBackground()
        tellSystem()
        saveSoon()
        loading = Task {
            do {
                if showsVideo {
                    do { try await loadVideo(entry); return } catch is CancellationError { throw CancellationError() } catch {
                        showsVideo = false
                        say(error.localizedDescription)
                    }
                }
                var ready: Music.Ready
                if !whole, let ahead, ahead.entry == entry.id {
                    // Whoever changes what comes next may stop this. Then it's fetched anew, or it would be waited for forever.
                    do { ready = try await ahead.task.value } catch is CancellationError where !Task.isCancelled { ready = try await prepare(tune, ahead: false) }
                } else { ready = try await prepare(tune, ahead: false, whole: whole) }
                try Task.checkCancellation()
                install(makeItem(ready), ready, entry)
            } catch is CancellationError {
                // Another song took over; it looks after the rest.
            } catch {
                guard !Task.isCancelled else { return }
                gaveUp(error)
            }
        }
    }

    private func install(_ new: AVPlayerItem, _ ready: Music.Ready, _ entry: Entry) {
        engine.removeAllItems()
        engine.insert(new, after: nil)
        if startTime > 0 { engine.seek(to: CMTime(seconds: startTime, preferredTimescale: 600)) }
        startTime = 0
        begin(new, ready, entry)
        if isPlaying {
            activate()
            engine.playImmediately(atRate: speed)
        }
    }

    /// The next song, which was waiting in the engine already, has started.
    private func adopt(_ next: Upcoming) {
        guard let place = queue.firstIndex(where: { $0.id == next.entry }) else { return }
        upcoming = nil
        ahead = nil
        if next.entry != hearing?.entry.id { leave(skipped: false) }
        index = place
        forgetLoop(unless: next.entry)
        clock.time = 0
        isHeld = false
        begin(next.item, next.ready, queue[place])
        if isPlaying { engine.playImmediately(atRate: speed) }
    }

    private func begin(_ new: AVPlayerItem, _ ready: Music.Ready, _ entry: Entry) {
        item = new
        source = ready
        loading = nil
        isLoading = false
        isLive = ready.live == true
        format = ready.format ?? ""
        level = Self.level(ready.loudness)
        // What the site knows is better than what the list said; an imported name becomes the real song.
        if let i = queue.firstIndex(where: { $0.id == entry.id }), queue[i].tune != ready.item, entry.tune.source != "file" {
            store.found(ready.item, for: entry.tune)
            var better = ready.item
            better.number = better.number ?? entry.tune.number
            queue[i].tune = better
        }
        if hearing?.entry.id != entry.id { listen() }
        Beat.shared.play(showsVideo || isLive ? nil : ready.file ?? ownFile)
        Beat.shared.check()
        soundsSince = nil
        heardOnce = false
        began = Date()
        pushes = 0
        pushing?.cancel()
        pushing = nil
        let known = ready.length ?? 0
        clock.length = isLive ? 0 : known > 0 ? known : tune?.duration ?? 0
        itemWatching = []
        new.publisher(for: \.status).receive(on: DispatchQueue.main).sink { [weak self] status in
            guard let self, new === self.item else { return }
            if status == .failed { self.broke(new.error) }
            if status == .readyToPlay { self.settle(new, known) }
        }.store(in: &itemWatching)
        updateEnding()
        releaseBackground()
        if let tune, clock.time < 1 { store.played(tune) }  // not when it only came back after a hiccup
        tellSystem()
        saveSoon()
        planIfNeeded()
        MusicHaptics.shared.prepare()
        // The song that plays gets the connection to itself first.
        Task { try? await Task.sleep(nanoseconds: 2_500_000_000); if new === item { lookAhead() } }
    }

    /// Now the engine knows how long it is.
    private func settle(_ item: AVPlayerItem, _ known: Double) {
        failures = 0
        if isPlaying, !isHeld, engine.currentItem === item, engine.timeControlStatus == .paused { push(item) }
        let measured = item.duration.seconds
        guard measured.isFinite, measured > 0 else { return }
        if known > 1, measured > known * 1.5 {
            // Some files from YouTube claim to be twice as long, with silence at the end.
            item.forwardPlaybackEndTime = CMTime(seconds: known, preferredTimescale: 600)
        } else { clock.length = measured }
        tellSystem()
    }

    private func makeItem(_ ready: Music.Ready) -> AVPlayerItem {
        let item = AVPlayerItem(asset: Self.asset(ready.file.map { URL(fileURLWithPath: $0) } ?? URL(string: ready.url ?? "") ?? URL(fileURLWithPath: "/"), ready.headers))
        item.audioTimePitchAlgorithm = .timeDomain
        equalize(item)
        return item
    }

    private static func asset(_ url: URL, _ headers: [String: String]?) -> AVURLAsset {
        AVURLAsset(url: url, options: url.isFileURL || headers?.isEmpty != false ? nil : ["AVURLAssetHTTPHeaderFieldsKey": headers ?? [:]])
    }

    /// Loud songs are turned down to what streaming services play at. Quiet ones stay: more would distort them.
    private static func level(_ loudness: Double?) -> Float { UserDefaults.standard.bool(forKey: "even-loudness") ? loudness.map { $0 > -70 ? Float(min(1, pow(10, (-14 - $0) / 20))) : 1 } ?? 1 : 1 }

    private func prepare(_ tune: Tune, ahead: Bool, whole: Bool = false) async throws -> Music.Ready {
        var ready = try await fetch(tune, ahead: ahead, whole: whole)
        if UserDefaults.standard.bool(forKey: "even-loudness"), ready.loudness == nil, ready.live != true, let file = ready.file {
            ready.loudness = await Task.detached(priority: .userInitiated) { af_loudness(file) }.value
            if tune.source != "file", store.file(of: tune) == nil { SongCache.remember(ready, as: tune, SoundQuality.chosen) }
        }
        return ready
    }

    private func fetch(_ tune: Tune, ahead: Bool, whole: Bool) async throws -> Music.Ready {
        if let kept = store.file(of: tune) { return try await Self.own(kept.url, tune, kept.format) }
        if let file = tune.fileURL {
            guard FileManager.default.fileExists(atPath: file.path) else { throw AppError.message("“\(tune.title)” isn't on this iPhone any more.") }
            return try await Self.own(file, tune, nil)
        }
        if Offline.shared.isOn {
            guard let kept = SoundQuality.allCases.lazy.compactMap({ SongCache.find(tune, $0) }).first(where: { $0.file != nil }) else { throw AppError.message("“\(tune.title)” isn't on this iPhone, and you're offline.") }
            return kept
        }
        let quality = SoundQuality.chosen, tap = Equalizer.shared.isNeeded
        if let kept = SongCache.find(tune, quality), kept.file != nil || !whole && !(tap && kept.url?.contains(".m3u8") == true) { return kept }
        let ready = SongCache.claim(try await Music.prepare(tune, quality, into: SongCache.folder(tune, quality), ahead: ahead, whole: whole, tap: tap), from: tune, quality)
        SongCache.remember(ready, as: tune, quality)
        if ready.file != nil {
            let safe = [tune, self.tune].compactMap { $0 }.map { SongCache.folder($0, quality) }
            Task.detached(priority: .background) { SongCache.prune(keeping: safe) }
        }
        return ready
    }

    /// One of the user's own files. Kinds iPhones don't play get a wrapper they do.
    nonisolated private static func own(_ url: URL, _ tune: Tune, _ format: String?) async throws -> Music.Ready {
        let info = Media.probe(url)
        let codec = info.map { Media.string($0.audio_codec) } ?? ""
        let name = ["aac": "AAC", "opus": "Opus", "vorbis": "Vorbis"][codec] ?? (codec.hasPrefix("pcm") ? "WAV" : codec.uppercased())
        var ready = Music.Ready(item: tune, file: url.path, format: format ?? name, length: info?.duration)
        let plain = ["mp3", "m4a", "m4b", "aac", "mp4", "m4v", "mov", "wav", "aif", "aiff", "flac", "caf", "ac3", "eac3"].contains(url.pathExtension.lowercased())
        if plain, !["opus", "vorbis"].contains(codec) || url.pathExtension.lowercased() == "caf" { return ready }
        let date = (try? FileManager.default.attributesOfItem(atPath: url.path)[.modificationDate] as? Date)?.timeIntervalSince1970 ?? 0
        let folder = SongCache.folder("\(url.lastPathComponent) \(date)")
        if let made = try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil).first(where: { $0.lastPathComponent.hasPrefix("local.") }) { ready.file = made.path } else {
            ready.file = try await Music.local(url, codec: codec, into: folder).path
        }
        return ready
    }

    // MARK: The next song

    private func dropUpcoming(except entry: UUID? = nil) {
        if let old = upcoming { (old.apart ? other : engine).remove(old.item); upcoming = nil }
        if let ahead, ahead.entry != entry { ahead.task.cancel(); self.ahead = nil }
        updateEnding()
    }

    /// Gets the next song ready and hands it to the engine, so that it follows without a gap.
    private func lookAhead() {
        // The song that's loading may be the one that was being got ready. When it plays, this is asked again.
        guard !isLoading else { return }
        let next = following
        if let next, upcoming?.entry == next.id { return updateEnding() }
        dropUpcoming(except: next?.id)
        guard let next, ahead == nil, item != nil, !isLoading, !showsVideo, !isLive, !next.tune.isLive else { return }
        let task = Task { try await prepare(next.tune, ahead: true) }
        ahead = (next.id, task)
        Task {
            // When it doesn't work, it's tried again when its turn comes.
            guard let ready = try? await task.value else { if ahead?.entry == next.id { ahead = nil }; return }
            await fading?.value  // the second player is busy until then
            guard ahead?.entry == next.id, following?.id == next.id, upcoming == nil, let item, !isLoading, !showsVideo else { return }
            let new = makeItem(ready), apart = overlaps(next.tune)
            if apart { other.removeAllItems() }
            guard apart ? other.canInsert(new, after: nil) : engine.canInsert(new, after: item) else { return }
            if apart { other.insert(new, after: nil) } else { engine.insert(new, after: item) }
            upcoming = Upcoming(entry: next.id, item: new, ready: ready, apart: apart)
            if let file = ready.file { Beat.shared.prepare(file) }
            updateEnding()
        }
    }

    private func updateEnding() {
        engine.actionAtItemEnd = upcoming?.apart == false && repeats != .one && sleep != .endOfSong && loop == nil ? .advance : .pause
    }

    // MARK: Crossfade

    private struct Upcoming { var entry: UUID, item: AVPlayerItem, ready: Music.Ready, apart: Bool }

    static var crossfade: Double { UserDefaults.standard.double(forKey: "crossfade") }

    /// Albums that are played in order stay the way they were made.
    private func overlaps(_ next: Tune) -> Bool {
        guard Self.crossfade > 0, let tune else { return false }
        return isShuffled || next.album == nil || next.album != tune.album || next.artist != tune.artist
    }

    func crossfadeChanged() { dropUpcoming(); lookAhead() }

    /// The next song starts in the second player, while this one goes on for a moment and gets quieter.
    private func blend(_ next: Upcoming, over seconds: Double) {
        endFade()
        let old = engine, from = old.volume
        rise = seconds > 0 ? 0 : 1
        engine = other
        engine.volume = level * dim * rise
        adopt(next)
        guard seconds > 0 else { old.pause(); old.removeAllItems(); return }
        old.actionAtItemEnd = .pause
        fading = Task {
            let start = Date()
            while !Task.isCancelled {
                let part = min(1, Date().timeIntervalSince(start) / seconds)
                // Together they stay as loud as one song.
                rise = Float(sin(part * .pi / 2))
                old.volume = from * Float(cos(part * .pi / 2))
                if part >= 1 { break }
                try? await Task.sleep(nanoseconds: 40_000_000)
            }
            // When it was cut short, endFade has cleaned up already.
            if !Task.isCancelled { endFade() }
        }
    }

    private func endFade() {
        guard let running = fading else { return }
        fading = nil
        running.cancel()
        other.pause()
        other.removeAllItems()
        rise = 1
    }

    private func setVolume() { engine.volume = level * dim * rise }

    private func arrived(at new: AVPlayerItem?) {
        if let new, let next = upcoming, next.item === new, new === engine.currentItem { adopt(next) }
    }

    private func ended(_ old: AVPlayerItem?) {
        guard let old, old === item else { return }
        if let loop {
            // The part goes up to the end of the song, where the engine stops.
            seek(to: loop.lowerBound)
            if isPlaying { engine.playImmediately(atRate: speed) }
            return
        }
        leave(skipped: false)
        if sleep == .endOfSong {
            setSleep(nil)
            pause()
            if let next = following, let i = queue.firstIndex(where: { $0.id == next.id }) { rest(at: i) } else { seek(to: 0) }
            return
        }
        if repeats == .one {
            seek(to: 0)
            listen()
            engine.playImmediately(atRate: speed)
            if let tune { store.played(tune) }
            return
        }
        guard let next = following, let place = queue.firstIndex(where: { $0.id == next.id }) else {
            pause()
            seek(to: 0)
            return
        }
        if upcoming?.entry == next.id, upcoming?.apart == false {
            // The engine goes on by itself. Just in case it doesn't:
            Task { try? await Task.sleep(nanoseconds: 700_000_000); if old === item { load(place) } }
        } else { load(place) }
    }

    /// Waits at a song without playing it.
    private func rest(at place: Int) {
        dropUpcoming()
        engine.removeAllItems()
        item = nil
        source = nil
        Beat.shared.play(nil)
        index = place
        forgetLoop()
        clock.time = 0
        clock.length = tune?.duration ?? 0
        format = ""
        tellSystem()
        saveSoon()
    }

    // MARK: When it doesn't work

    /// Gets the current song anew. What was paused stays paused.
    private func reload(at time: Double, whole: Bool = false) {
        let wasPlaying = isPlaying
        load(index, at: time, whole: whole)
        if !wasPlaying { isPlaying = false; tellSystem() }
    }

    private func broke(_ error: Error?) {
        guard let entry, item != nil else { return }
        let time = clock.time
        if source?.file == nil, entry.tune.source != "file" { Music.stopped.insert(entry.tune.id) }
        SongCache.forget(entry.tune, SoundQuality.chosen)
        if showsVideo {
            showsVideo = false
            say("The video stopped working, so this is the sound.")
            return reload(at: time)
        }
        // Some sites cut streams off, and addresses run out. Fetching it whole gets around both.
        if !isLive, !fetchedWhole.contains(entry.id) {
            fetchedWhole.insert(entry.id)
            return reload(at: time, whole: true)
        }
        gaveUp(error ?? AppError.message("The sound stopped coming."))
    }

    private func gaveUp(_ error: Error) {
        isLoading = false
        loading = nil
        item = nil
        source = nil
        Beat.shared.play(nil)
        // The next song leaves the engine too, but what was fetched of it is still good.
        dropUpcoming(except: following?.id)
        engine.removeAllItems()
        releaseBackground()
        failures += 1
        let trouble = error as? Downloader.Problem ?? Downloader.Problem(message: error.localizedDescription)
        if isPlaying, !trouble.browser, failures < 3, let place = place(after: index) {
            say("“\(tune?.title ?? "This song")” couldn't be played, so it was skipped.")
            return load(place)
        }
        pause()
        problem = trouble
    }

    /// `undo`: puts back what the user just took away. Then there's more time to read, and a button.
    func say(_ text: String, undo: Undo? = nil) {
        remedy = undo
        notice = text
        noticing?.cancel()
        let seconds: Double = undo == nil ? 3.5 : 7
        noticing = Task { try? await Task.sleep(nanoseconds: UInt64(seconds * 1e9)); if !Task.isCancelled { hush() } }
    }
    func takeBack() {
        let undo = remedy
        noticing?.cancel()
        hush()
        undo?.act()
    }
    private func hush() { notice = nil; remedy = nil }

    // MARK: Repeating a part

    /// Two places in a song, in whatever order they were chosen. Less than a second isn't a part of a song.
    nonisolated static func part(_ one: Double, _ two: Double, of length: Double) -> ClosedRange<Double>? {
        let from = max(0, min(one, two)), to = length > 0 ? min(length, max(one, two)) : max(one, two)
        return to - from >= 1 ? from...to : nil
    }

    /// The part begins where the song is now.
    func startLoop() {
        guard let entry, !isLive else { return }
        forgetLoop()
        loopSong = entry.id
        loopStart = now
        say("The part begins at \(clockText(now)). Now choose where it ends.")
    }
    /// And here it ends.
    func endLoop() {
        guard let start = loopStart else { return }
        guard let part = Self.part(start, now, of: clock.length) else { return say("That's too short. Let the song play a little longer.") }
        repeatPart(part)
    }
    func repeatPart(_ part: ClosedRange<Double>) {
        guard let entry, !isLive else { return }
        forgetLoop()
        loopSong = entry.id
        loop = part
        endFade()
        updateEnding()
        // Twice a second, like the clock, would be too late by up to half a second.
        let end = NSValue(time: CMTime(seconds: part.upperBound, preferredTimescale: 600)), player = engine
        let token = player.addBoundaryTimeObserver(forTimes: [end], queue: .main) { [weak self] in Task { @MainActor in self?.loopAround() } }
        loopWatch = (player, token)
        if now >= part.upperBound { seek(to: part.lowerBound) }
    }
    func forgetLoop() { forgetLoop(unless: nil) }
    private func forgetLoop(unless song: UUID?) {
        guard loopSong != nil, song == nil || song != loopSong else { return }
        if let loopWatch { loopWatch.player.removeTimeObserver(loopWatch.token) }
        loopWatch = nil
        loopSong = nil
        loop = nil
        loopStart = nil
        updateEnding()
    }
    private func loopAround() { if let loop, isPlaying, !seeking, !isHeld, item != nil { seek(to: loop.lowerBound) } }

    // MARK: Video

    func setVideo(_ on: Bool) {
        guard on != showsVideo, tune != nil else { return }
        dropUpcoming()
        showsVideo = on
        reload(at: clock.time)
    }

    private func loadVideo(_ entry: Entry) async throws {
        let ready: Music.Ready
        if let file = entry.tune.fileURL { ready = Music.Ready(item: entry.tune, file: file.path) } else {
            ready = try await Music.watch(entry.tune, small: SoundQuality.chosen == .small)
        }
        try Task.checkCancellation()
        var new: AVPlayerItem
        if let sound = ready.sound.flatMap({ URL(string: $0) }), let picture = ready.url.flatMap({ URL(string: $0) }) {
            do { new = try await Self.joined(picture, sound, ready) } catch {
                try Task.checkCancellation()
                guard let spare = ready.spare.flatMap({ URL(string: $0) }) else { throw error }
                new = AVPlayerItem(asset: Self.asset(spare, ready.headers))
            }
        } else { new = makeItem(ready) }
        try Task.checkCancellation()
        // The song stays what it is; only the picture comes from the video.
        var shown = ready
        shown.item = entry.tune.source == "match" ? ready.item : entry.tune
        install(new, shown, entry)
    }

    /// Sites send sharp pictures and sound apart from each other.
    private static func joined(_ picture: URL, _ sound: URL, _ ready: Music.Ready) async throws -> AVPlayerItem {
        let a = asset(picture, ready.headers), b = asset(sound, ready.headers)
        async let videos = a.loadTracks(withMediaType: .video)
        async let sounds = b.loadTracks(withMediaType: .audio)
        guard let video = try await videos.first, let audio = try await sounds.first else { throw AppError.message("This video can't be played here.") }
        let known = ready.length ?? 0
        let length = known > 0 ? CMTime(seconds: known, preferredTimescale: 600) : try await a.load(.duration)
        let whole = AVMutableComposition()
        for (track, kind) in [(video, AVMediaType.video), (audio, .audio)] {
            let part = CMTimeRange(start: .zero, duration: min(length, try await track.load(.timeRange).duration))
            try whole.addMutableTrack(withMediaType: kind, preferredTrackID: kCMPersistentTrackID_Invalid)?.insertTimeRange(part, of: track, at: .zero)
        }
        return AVPlayerItem(asset: whole)
    }

    // MARK: Equalizer

    private func equalize(_ item: AVPlayerItem) {
        // Switched off, nothing at all sits between the file and the speaker.
        guard Equalizer.shared.isNeeded, item.audioMix == nil else { return }
        Task {
            guard let track = try? await item.asset.loadTracks(withMediaType: .audio).first, let tap = tf_equalizer_tap() else { return }
            let input = AVMutableAudioMixInputParameters(track: track)
            input.audioTapProcessor = tap
            let mix = AVMutableAudioMix()
            mix.inputParameters = [input]
            item.audioMix = mix
        }
    }

    private func equalizerChanged() {
        guard let item, !isLoading else { return }
        if !Equalizer.shared.isNeeded { item.audioMix = nil; upcoming?.item.audioMix = nil; return }
        if item.audioMix != nil { return }
        if (item.asset as? AVURLAsset)?.url.pathExtension == "m3u8", !isLive, !showsVideo { return reload(at: clock.time) }
        equalize(item)
        if let next = upcoming?.item { equalize(next) }
    }

    // MARK: Sleep timer

    func setSleep(_ new: Sleep?) {
        sleep = new
        sleeping?.cancel()
        dim = 1
        updateEnding()
        guard case .at(let date) = new else { return }
        sleeping = Task {
            try? await Task.sleep(nanoseconds: UInt64(max(0, date.timeIntervalSinceNow - 8) * 1e9))
            for step in 0..<40 {
                if Task.isCancelled { return }
                dim = 1 - Float(step) / 40
                try? await Task.sleep(nanoseconds: 200_000_000)
            }
            if Task.isCancelled { return }
            stopForGood()
            setSleep(nil)
        }
    }

    /// Music starts after a break. When the sleep timer's time came meanwhile, nobody means it any more. Otherwise it's counted anew: it stood still while the phone slept.
    private func renewSleep() {
        guard !isPlaying, case .at(let date) = sleep else { return }
        setSleep(date > Date() ? .at(date) : nil)
    }

    // MARK: What the engine reports

    private func tick(_ time: Double) {
        guard time.isFinite, !seeking, !isHeld, !isLoading, item != nil, engine.currentItem === item else { return }
        clock.time = clock.length > 0 ? min(time, clock.length) : time
        if engine.timeControlStatus == .playing, soundsSince == nil { soundsSince = time }
        // A song that came from an address may have been saved to the phone since it started.
        if Beat.shared.isDeaf, !isLive, !showsVideo, Int(time * 2) % 20 == 7, let file = ownFile { Beat.shared.play(file) }
        Beat.shared.check()
        // Only what's really played counts, not what's jumped over.
        if let heard = hearing {
            let step = time - heard.last
            hearing = (heard.entry, heard.seconds + (step > 0 && step < 3 ? step : 0), time)
        }
        if let loop {
            // Whoever jumps behind the part ends up at its beginning.
            if time > loop.upperBound + 0.1 { loopAround() }
            return
        }
        // Time for the next one, unless the song is so short that there'd be little left of it.
        if let next = upcoming, next.apart, isPlaying, fading == nil, sleep != .endOfSong, following?.id == next.entry, next.item.status == .readyToPlay {
            let left = (clock.length - time) / Double(max(speed, 0.1)), fade = min(Self.crossfade, clock.length / 4)
            if clock.length > 0, left > 0.2, left <= fade + 0.25 { blend(next, over: min(fade, left)) }
        }
    }

    private func statusChanged() {
        let status = engine.timeControlStatus  // the news may be old by the time it gets here
        if status == .paused, isPlaying, !isHeld, !isLoading, let item, item.status == .readyToPlay, engine.currentItem === item, clock.time < clock.length - 1.5 {
            // Paused from outside, like by the picture-in-picture window. But nobody pauses what they've hardly heard yet: then it only didn't start.
            if hasSounded || pushes >= 4 { isPlaying = false; stopped = "from outside"; pausedOutside = Date() } else { push(item) }
        }
        if status == .playing {
            if soundsSince == nil, !seeking { soundsSince = engine.currentTime().seconds }
            if !isPlaying {
                // Paused in the moment it began: the engine still reports that beginning. Nobody has asked for music since.
                if Date().timeIntervalSince(quietSince) < 1 { engine.pause() } else { renewSleep(); isPlaying = true }
            }
        }
        Beat.shared.check()
        objectWillChange.send()
        tellSystem()
    }

    /// The system can be too busy to start a song, for example right after a call. It's asked again before giving up.
    private func push(_ new: AVPlayerItem) {
        guard pushing == nil else { return }
        // The app may have slept since. Music that starts long after it was asked for only scares people.
        guard Date().timeIntervalSince(began) < 30 else { return giveIn() }
        pushes += 1
        pushing = Task {
            defer { if !Task.isCancelled { pushing = nil } }
            for wait in [0.15, 0.4, 0.9, 1.6] {
                try? await Task.sleep(nanoseconds: UInt64(wait * 1e9))
                guard isPlaying, !isHeld, !isLoading, new === item, engine.currentItem === new, engine.timeControlStatus == .paused else { return }
                guard Date().timeIntervalSince(began) < 30 else { return giveIn() }
                activate()
                engine.playImmediately(atRate: speed)
            }
            try? await Task.sleep(nanoseconds: 500_000_000)
            guard isPlaying, !isHeld, new === item, engine.timeControlStatus == .paused else { return }
            giveIn()
        }
    }
    private func giveIn() {
        isPlaying = false
        stopped = "it wouldn't start"
        tellSystem()
    }

    /// The current song as a file, if there is one apart from what the engine plays.
    private var ownFile: String? {
        guard let tune else { return nil }
        return store.file(of: tune)?.url.path ?? tune.fileURL?.path ?? SongCache.find(tune, SoundQuality.chosen)?.file
    }

    /// Which second comes out of the speaker, and how fast it goes on.
    private var heard: (time: Double, rate: Double)? {
        guard isPlaying, !isLoading, !isHeld, item != nil, engine.currentItem === item else { return (0, 0) }
        if seeking { return nil }
        guard engine.timeControlStatus == .playing else { return (0, 0) }
        let time = engine.currentTime().seconds
        return time.isFinite ? (time, Double(engine.rate)) : nil
    }

    /// To the split second, for lyrics.
    var now: Double {
        let time = engine.currentTime().seconds
        return item == nil || isLoading || seeking || !time.isFinite ? clock.time : time
    }
    /// Waiting for more data to arrive.
    var isBuffering: Bool { isLoading || isPlaying && engine.timeControlStatus == .waitingToPlayAtSpecifiedRate }

    private func activate() {
        let session = AVAudioSession.sharedInstance()
        if (try? session.setCategory(.playback, mode: .default, policy: .longFormAudio)) == nil { try? session.setCategory(.playback) }
        try? session.setActive(true)
    }

    private func interrupted(_ note: Notification) {
        guard let raw = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt, let type = AVAudioSession.InterruptionType(rawValue: raw) else { return }
        if type == .began {
            // The engine often stops a moment before the news gets here.
            resumeAfterCall = isPlaying || Date().timeIntervalSince(pausedOutside) < 1
            if isPlaying { stopped = "interrupted"; pause() }
        } else {
            // The sleep timer ran out during the call, so it stays quiet.
            if !isPlaying, case .at(let date) = sleep, date <= Date() { resumeAfterCall = false; setSleep(nil) }
            let options = AVAudioSession.InterruptionOptions(rawValue: note.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt ?? 0)
            if resumeAfterCall, options.contains(.shouldResume) { resume() }
            resumeAfterCall = false
        }
    }

    /// iOS puts silent apps to sleep, also between two songs.
    private func holdBackground() {
        guard background == .invalid else { return }
        background = UIApplication.shared.beginBackgroundTask { [weak self] in Task { @MainActor in self?.releaseBackground() } }
    }
    private func releaseBackground() {
        if background != .invalid { UIApplication.shared.endBackgroundTask(background); background = .invalid }
    }

    // MARK: Lock screen

    private func connectRemote() {
        let remote = MPRemoteCommandCenter.shared()
        func on(_ command: MPRemoteCommand, _ action: @escaping @MainActor (Player, MPRemoteCommandEvent) -> Void) {
            command.addTarget { event in
                Task { @MainActor in action(Player.shared, event) }
                return .success
            }
        }
        on(remote.playCommand) { me, _ in me.resume() }
        on(remote.pauseCommand) { me, _ in me.stopForGood() }
        on(remote.togglePlayPauseCommand) { me, _ in me.toggle() }
        on(remote.nextTrackCommand) { me, _ in me.next() }
        on(remote.previousTrackCommand) { me, _ in me.previous() }
        on(remote.changePlaybackPositionCommand) { me, event in if let event = event as? MPChangePlaybackPositionCommandEvent { me.seek(to: event.positionTime) } }
        on(remote.changeShuffleModeCommand) { me, _ in me.toggleShuffle() }
        on(remote.changeRepeatModeCommand) { me, _ in me.nextRepeat() }
        on(remote.likeCommand) { me, _ in if let tune = me.tune { me.store.toggleLike(tune); me.tellSystem() } }
        remote.likeCommand.localizedTitle = "Like"
    }

    func nextRepeat() { repeats = repeats == .off ? .all : repeats == .all ? .one : .off }

    func tellSystem() {
        WidgetFeed.shared.soon()
        guard let tune else { return }
        let center = MPNowPlayingInfoCenter.default()
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: tune.title,
            MPMediaItemPropertyArtist: tune.artist ?? "",
            MPMediaItemPropertyAlbumTitle: tune.album ?? "",
            MPNowPlayingInfoPropertyElapsedPlaybackTime: clock.time,
            MPNowPlayingInfoPropertyPlaybackRate: isPlaying && !isBuffering ? Double(speed) : 0,
            MPNowPlayingInfoPropertyDefaultPlaybackRate: 1.0,
            MPNowPlayingInfoPropertyIsLiveStream: isLive,
            MPNowPlayingInfoPropertyPlaybackQueueIndex: index,
            MPNowPlayingInfoPropertyPlaybackQueueCount: queue.count,
        ]
        if clock.length > 0 { info[MPMediaItemPropertyPlaybackDuration] = clock.length }
        if #available(iOS 18.0, *), let code = MusicHaptics.shared.code(of: tune) { info[MPNowPlayingInfoPropertyInternationalStandardRecordingCode] = code }
        if let artwork, artwork.id == tune.id { info[MPMediaItemPropertyArtwork] = artwork.art } else { fetchArtwork(tune) }
        center.nowPlayingInfo = info
        let remote = MPRemoteCommandCenter.shared()
        remote.changePlaybackPositionCommand.isEnabled = !isLive
        remote.likeCommand.isActive = store.likes(tune)
    }

    private func fetchArtwork(_ tune: Tune) {
        artwork = nil
        // While a song starts this is asked for several times. Once is enough, the song itself needs the internet too.
        // The name of the cover counts as well: a song that was only known by its title gets one while it's prepared.
        let wanted = tune.id + " " + Covers.name(tune)
        guard fetching != wanted else { return }
        fetching = wanted
        Task {
            let found = await Covers.load(tune, 360)
            if fetching == wanted { fetching = nil }
            guard let image = found, self.tune?.id == tune.id, artwork?.id != tune.id else { return }
            artwork = (tune.id, Self.lockScreenArt(image))
            tellSystem()
        }
    }
    /// The system asks for the picture on a thread of its own, so this can't belong to the main one.
    nonisolated private static func lockScreenArt(_ image: UIImage) -> MPMediaItemArtwork { MPMediaItemArtwork(boundsSize: image.size) { _ in image } }

    // MARK: Remembering

    private struct Memory: Codable { var queue: [Entry]; var index: Int; var time: Double; var repeats: Repeat; var isShuffled: Bool; var unshuffled: [UUID]; var flow: Flow? }
    private static let file = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("queue.json")

    private func saveSoon() {
        saving?.cancel()
        saving = Task { try? await Task.sleep(nanoseconds: 800_000_000); if !Task.isCancelled { Scribe.write(memory, to: Self.file) } }
    }
    private func save() { Scribe.writeNow(memory, to: Self.file) }

    private var memory: Memory {
        // A long queue is cut around where it plays.
        let start = max(0, index - 50), part = Array(queue.dropFirst(start).prefix(400))
        return Memory(queue: part, index: index - start, time: isLive ? 0 : clock.time, repeats: repeats, isShuffled: isShuffled, unshuffled: unshuffled, flow: flow)
    }

    private func bringBack() {
        guard let data = try? Data(contentsOf: Self.file), let memory = try? JSONDecoder().decode(Memory.self, from: data), memory.queue.indices.contains(memory.index) else { return }
        queue = memory.queue
        index = memory.index
        repeats = memory.repeats
        isShuffled = memory.isShuffled
        unshuffled = memory.unshuffled
        flow = memory.flow ?? Flow()
        clock.time = memory.time
        clock.length = tune?.duration ?? 0
        isLive = tune?.isLive ?? false
    }
}

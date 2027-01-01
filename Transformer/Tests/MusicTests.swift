import AVFoundation
import XCTest
@testable import Transformer

/// The music part, from the engine to the queue. Songs come from the little website the tests bring along.
@MainActor
final class MusicTests: XCTestCase {
    private let site = "http://127.0.0.1:8765/files/"

    private func tune(_ file: String, _ title: String = "Test Tone") -> Tune {
        Tune(kind: "song", source: "link", key: site + file, title: title, artist: "Transformer", album: "Tests", art: site + "cover.webp", duration: 4, url: site + file)
    }

    /// A few seconds of sound, made here.
    private func tone(_ name: String, seconds: Double = 2, pitch: Double = 440) throws -> URL {
        let url = try Paths.temporary().appendingPathComponent(name)
        try Samples.tone(seconds: seconds, pitch: pitch).write(to: url)
        return url
    }

    private func wait(_ what: String, _ seconds: Double = 25, until done: () -> Bool) async throws {
        let end = Date().addingTimeInterval(seconds)
        while !done() {
            if Date() > end { return XCTFail("waited too long: \(what). \(state)") }
            try await Task.sleep(nanoseconds: 100_000_000)
        }
    }
    private var state: String {
        let p = Player.shared
        return "index \(p.index) of \(p.queue.count), playing \(p.isPlaying), loading \(p.isLoading), time \(p.clock.time) of \(p.clock.length), format \(p.format), engine \(p.engine.timeControlStatus.rawValue), waiting for \(p.engine.reasonForWaitingToPlay?.rawValue ?? "nothing"), item \(p.engine.currentItem?.status.rawValue ?? -1) \(p.engine.currentItem?.error?.localizedDescription ?? ""), problem \(p.problem?.message ?? "none"), stopped \(p.stopped)"
    }

    override func setUp() async throws {
        Player.shared.close()
        SongCache.clear()
        UserDefaults.standard.set(false, forKey: "autoplay")
        UserDefaults.standard.set("original", forKey: "sound-quality")
        Equalizer.shared.isOn = false
    }

    func testOpusIsPlayedUntouched() async throws {
        let ready = try await Music.prepare(tune("song.webm"), .original, into: Paths.temporary(), ahead: false)
        let file = URL(fileURLWithPath: try XCTUnwrap(ready.file))
        XCTAssertEqual(file.pathExtension, "caf")
        XCTAssertEqual(Media.string(try XCTUnwrap(Media.probe(file)).audio_codec), "opus", "still the same sound, not a conversion")
        let playable = try await AVURLAsset(url: file).load(.isPlayable)
        XCTAssertTrue(playable)
        print("CHECKED music opus: \(ready.format ?? ""), \(Archive.fileSize(file)) bytes, playable \(playable)")
    }

    func testPlayingAStream() async throws {
        let player = Player.shared
        player.play([tune("song.m4a")])
        try await wait("the song should play") { player.clock.time > 1 }
        XCTAssertTrue(player.isPlaying)
        XCTAssertEqual(player.clock.length, 4, accuracy: 0.6)
        XCTAssertTrue(player.format.contains("AAC"), player.format)
        player.pause()
        let time = player.clock.time
        try await Task.sleep(nanoseconds: 900_000_000)
        XCTAssertEqual(player.clock.time, time, accuracy: 0.6)
        player.seek(to: 3)
        player.resume()
        try await wait("it should end and stop") { !player.isPlaying }
        XCTAssertNil(player.problem)
    }

    /// The system pauses a song before it's heard: it starts anyway. Later on, a pause from outside is a pause.
    func testASongThatDoesNotStartIsStartedAgain() async throws {
        let player = Player.shared
        player.play([Tune.file(try tone("start.wav", seconds: 8))])
        while player.engine.currentItem == nil { await Task.yield() }
        player.engine.pause()
        try await wait("it should start anyway") { player.engine.timeControlStatus == .playing }
        // Stopped again before anybody could have reacted to it.
        player.engine.pause()
        try await wait("it should go on anyway") { player.clock.time > 2.5 }
        XCTAssertTrue(player.isPlaying)
        player.engine.pause()
        try await wait("a pause from outside counts") { !player.isPlaying }
        try await Task.sleep(nanoseconds: 1_200_000_000)
        XCTAssertEqual(player.engine.timeControlStatus, .paused, "and stays one")
        player.close()
    }

    /// What was paused stays paused, whatever happens to the song in the meantime.
    func testPausedStaysPaused() async throws {
        let player = Player.shared, center = NotificationCenter.default
        func fail() { center.post(name: .AVPlayerItemFailedToPlayToEndTime, object: player.engine.currentItem) }
        player.play([Tune.file(try tone("first.wav", seconds: 30)), Tune.file(try tone("second.wav", seconds: 30))])
        try await wait("it should play") { player.clock.time > 1 && player.engine.items().count == 2 }
        player.pause()
        let time = player.clock.time, old = player.engine.currentItem
        // The connection was cut off: the song is fetched once more.
        fail()
        try await wait("it should be fetched again") { !player.isLoading && player.engine.currentItem !== old && player.engine.currentItem?.status == .readyToPlay }
        try await Task.sleep(nanoseconds: 1_500_000_000)
        XCTAssertFalse(player.isPlaying, "nobody asked for music")
        XCTAssertEqual(player.engine.timeControlStatus, .paused)
        XCTAssertEqual(player.clock.time, time, accuracy: 0.6)
        player.resume()
        try await wait("it should go on when asked") { player.engine.timeControlStatus == .playing }

        // It stops for good: the next one has been waiting, and starts.
        try await wait("the next one should be ready") { player.engine.items().count == 2 }
        fail()
        try await wait("the next one should play") { player.index == 1 && player.clock.time > 0.5 && player.isPlaying }
        XCTAssertNil(player.problem)
    }

    /// The engine says a moment later what it did. A pause in the very moment a song begins must not be taken back by that.
    func testPauseInTheMomentItBegins() async throws {
        let player = Player.shared
        let songs = try (1...3).map { Tune.file(try tone("moment \($0).wav", seconds: 30)) }
        for (round, wait) in [0, 1, 5, 15, 30, 60, 100, 200, 0, 10, 20, 40].enumerated() {
            player.play(songs, at: round % 3)
            try await self.wait("the song should be there") { !player.isLoading && player.engine.currentItem != nil }
            try await Task.sleep(nanoseconds: UInt64(wait) * 1_000_000)
            player.pause()
            XCTAssertFalse(player.isPlaying)
            try await Task.sleep(nanoseconds: 1_300_000_000)
            XCTAssertFalse(player.isPlaying, "paused \(wait) ms after it began, it should stay paused")
            XCTAssertEqual(player.engine.timeControlStatus, .paused, "paused \(wait) ms after it began")
            print("CHECKED paused \(wait) ms after it began: playing \(player.isPlaying), the engine is paused: \(player.engine.timeControlStatus == .paused), \(player.clock.time) s in")
        }
        // The news itself, as if the engine had been slow.
        player.resume()
        try await wait("it should go on when asked") { player.engine.timeControlStatus == .playing }
        player.pause()
        player.engine.play()
        try await wait("the engine should be told again") { player.engine.timeControlStatus == .paused }
        XCTAssertFalse(player.isPlaying)
        // Later it was somebody: the picture-in-picture window has a button of its own.
        try await Task.sleep(nanoseconds: 1_200_000_000)
        player.engine.play()
        try await wait("what's started from outside counts") { player.isPlaying }
    }

    /// Music goes on after a call, but not when something else has ended it meanwhile.
    func testCallsAndHeadphones() async throws {
        let player = Player.shared, center = NotificationCenter.default, session = AVAudioSession.sharedInstance()
        func call(_ on: Bool) {
            var info: [String: Any] = [AVAudioSessionInterruptionTypeKey: (on ? AVAudioSession.InterruptionType.began : .ended).rawValue]
            if !on { info[AVAudioSessionInterruptionOptionKey] = AVAudioSession.InterruptionOptions.shouldResume.rawValue }
            center.post(name: AVAudioSession.interruptionNotification, object: session, userInfo: info)
        }
        player.play([Tune.file(try tone("call.wav", seconds: 60))])
        try await wait("it should play") { player.clock.time > 1.5 }
        call(true)
        try await wait("a call should stop it") { !player.isPlaying }
        call(false)
        try await wait("it should go on after the call") { player.isPlaying && player.engine.timeControlStatus == .playing }
        // Often the engine stops before the app hears about the call.
        try await Task.sleep(nanoseconds: 1_200_000_000)
        player.engine.pause()
        call(true)
        try await wait("that stops it too") { !player.isPlaying }
        try await Task.sleep(nanoseconds: 300_000_000)
        call(false)
        try await wait("it should go on after this call as well") { player.isPlaying && player.engine.timeControlStatus == .playing }
        call(true)
        try await wait("the next call") { !player.isPlaying }
        center.post(name: AVAudioSession.routeChangeNotification, object: session, userInfo: [AVAudioSessionRouteChangeReasonKey: AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue])
        try await Task.sleep(nanoseconds: 300_000_000)
        call(false)
        try await Task.sleep(nanoseconds: 1_000_000_000)
        XCTAssertFalse(player.isPlaying, "the headphones are gone, so it stays quiet")
        // The sleep timer runs out while somebody is talking.
        player.resume()
        try await wait("it should play again") { player.isPlaying && player.engine.timeControlStatus == .playing }
        player.setSleep(.at(Date().addingTimeInterval(0.5)))
        call(true)
        try await wait("the last call") { !player.isPlaying }
        try await Task.sleep(nanoseconds: 700_000_000)
        call(false)
        try await Task.sleep(nanoseconds: 1_000_000_000)
        XCTAssertFalse(player.isPlaying, "it's time to sleep, so it stays quiet")
        XCTAssertNil(player.sleep)
    }

    /// A sleep timer that ran out while nothing played, like last night, doesn't turn off what's played today.
    func testAnOldSleepTimerIsOver() async throws {
        let player = Player.shared, song = Tune.file(try tone("sleep.wav", seconds: 60)), later = Date().addingTimeInterval(900), before = Date().addingTimeInterval(-3600)
        defer { player.close() }
        player.play([song])
        try await wait("it should play") { player.clock.time > 0.5 }
        player.setSleep(.at(later))
        player.pause()
        player.resume()
        XCTAssertEqual(player.sleep, .at(later), "its time is still to come")
        player.pause()
        player.setSleep(.at(before))
        player.resume()
        XCTAssertNil(player.sleep, "going on with the song")
        player.pause()
        player.setSleep(.at(before))
        player.play([song])
        XCTAssertNil(player.sleep, "starting another one")
        let time = player.clock.time
        try await wait("it should go on playing") { player.isPlaying && player.clock.time > time + 1 }
    }

    /// When the part of iOS that makes the sound breaks down, players from before stay silent.
    func testMusicGoesOnAfterTheSoundSystemBrokeDown() async throws {
        let player = Player.shared, center = NotificationCenter.default, reset = AVAudioSession.mediaServicesWereResetNotification
        defer { player.close() }
        player.play([Tune.file(try tone("reset.wav", seconds: 60))])
        try await wait("it should play") { player.clock.time > 0.5 }
        player.seek(to: 30)
        try await wait("it should go on from there") { player.clock.time > 30.5 }
        let first = player.engine
        center.post(name: reset, object: AVAudioSession.sharedInstance())
        try await wait("there should be a new player") { player.engine !== first }
        // From the beginning it would take longer than this waits.
        try await wait("it should go on where it was") { player.isPlaying && player.engine.timeControlStatus == .playing && player.clock.time > 31.5 }
        XCTAssertNil(first.currentItem)
        player.pause()
        let second = player.engine, time = player.clock.time
        center.post(name: reset, object: AVAudioSession.sharedInstance())
        try await wait("there should be another one") { player.engine !== second }
        try await Task.sleep(nanoseconds: 1_000_000_000)
        XCTAssertFalse(player.isPlaying, "nobody asked for music")
        XCTAssertEqual(player.clock.time, time, accuracy: 0.6)
        player.resume()
        try await wait("it should go on when asked") { player.engine.timeControlStatus == .playing && player.clock.time > time + 0.5 }
    }

    /// A radio for the song that's playing: what was waiting behind it is gone.
    func testRadioForgetsWhatWasNext() async throws {
        let player = Player.shared, ask = player.askWhatFits
        player.askWhatFits = { _ in throw AppError.message("nothing") }
        defer { player.close(); player.askWhatFits = ask }
        let files = try ["now.wav", "then.wav"].map { Tune.file(try tone($0, seconds: 30)) }
        player.play(files)
        try await wait("both should be ready") { player.engine.items().count == 2 }
        player.startRadio(files[0])
        XCTAssertEqual(player.queue.map(\.tune.title), ["now"])
        XCTAssertEqual(player.engine.items().count, 1)
        XCTAssertEqual(player.engine.actionAtItemEnd, .pause)
    }

    /// Skipping to a song that's still on its way, while the list behind it changes: it plays all the same.
    func testSkippingToASongThatIsStillComing() async throws {
        let player = Player.shared
        let first = Tune.file(try tone("first.wav", seconds: 40)), slow = tune("slow-song.webm", "Slow"), last = Tune.file(try tone("last.wav", seconds: 40))
        player.play([first, slow, last])
        try await wait("the first song should play") { player.clock.time > 0.3 }
        // By then the slow one is being got ready.
        try await Task.sleep(nanoseconds: 3_500_000_000)
        XCTAssertEqual(player.engine.items().count, 1, "the test needs it to be on its way still")
        player.next()
        XCTAssertTrue(player.isLoading)
        player.addToQueue([Tune.file(try tone("added.wav"))])
        try await Task.sleep(nanoseconds: 500_000_000)
        XCTAssertTrue(player.isLoading)
        player.crossfadeChanged()
        try await wait("the slow song should play", 60) { player.index == 1 && !player.isLoading && player.clock.time > 0.3 }
        XCTAssertEqual(player.queue.map(\.tune.title).last, "added")
        XCTAssertNil(player.problem)
    }

    /// Two questions wait for each other. When the second isn't wanted any more, the first still gets its answer.
    func testStoppingOneRequestLeavesTheOthersAlone() async throws {
        let first = Task { try await Music.prepare(tune("song.webm"), .original, into: Paths.temporary(), ahead: false) }
        try await Task.sleep(nanoseconds: 20_000_000)
        let second = Task { try await Music.prepare(tune("song.m4a"), .original, into: Paths.temporary(), ahead: false) }
        try await Task.sleep(nanoseconds: 20_000_000)
        second.cancel()
        let ready = try await first.value
        XCTAssertNotNil(ready.file)
        do { _ = try await second.value; XCTFail("it was stopped") } catch is CancellationError {}
    }

    /// Every song asks who is signed in where. A browser that never answers mustn't keep the music waiting.
    func testMusicDoesNotWaitForTheBrowser() async throws {
        let ask = Browser.ask, known = Browser.known
        defer { Browser.ask = ask; Browser.known = known }
        Browser.ask = { _ in }
        Browser.known = nil
        let player = Player.shared, started = Date()
        player.play([tune("song.webm", "Opus"), tune("song.m4a", "Next")])
        try await wait("the song should play all the same", 60) { player.index == 0 && player.clock.time > 0.3 }
        try await wait("and the one after it", 60) { player.index == 1 && player.clock.time > 0.3 }
        print("CHECKED without an answer from the browser: two songs after \(Date().timeIntervalSince(started)) s")
        XCTAssertNil(player.problem)
        // Signed in before, and asleep now: what's known is used.
        let cookie = try XCTUnwrap(HTTPCookie(properties: [.name: "who", .value: "me", .domain: "127.0.0.1", .path: "/"]))
        Browser.known = [cookie]
        let found = await Browser.cookies(fresh: false)
        XCTAssertEqual(found?.map(\.name), ["who"])
    }

    func testTheQueue() async throws {
        let player = Player.shared
        let files = try [("one.wav", 330.0), ("two.wav", 440), ("three.wav", 550)].map { Tune.file(try tone($0.0, pitch: $0.1)) }
        let started = Date()
        player.play(files + [tune("song.webm", "Opus")])
        try await wait("the second song should follow by itself") { player.index == 1 && player.clock.time > 0.2 }
        try await wait("and the third") { player.index == 2 }
        try await wait("and the one from the internet") { player.index == 3 && player.clock.time > 0.5 }
        print("CHECKED music queue: three 2-second songs and the start of a fourth took \(Date().timeIntervalSince(started)) s")
        XCTAssertTrue(player.format.contains("Opus"), player.format)

        player.previous()
        try await wait("back to the third") { player.index == 2 && !player.isLoading }
        player.repeats = .one
        player.seek(to: 1.6)
        try await wait("repeat should start it over") { player.clock.time < 1 }
        XCTAssertEqual(player.index, 2)
        player.repeats = .off

        let order = player.queue.map(\.id)
        player.toggleShuffle()
        XCTAssertEqual(player.index, 0)
        XCTAssertEqual(player.tune?.title, "three")
        player.toggleShuffle()
        XCTAssertEqual(player.queue.map(\.id), order)
        XCTAssertEqual(player.tune?.title, "three")

        player.jump(to: player.queue[0])
        player.playNext([files[2]])
        XCTAssertEqual(player.comingUp.map(\.tune.title), ["three", "two", "three", "Opus"])
        XCTAssertEqual(player.nextUp(2).map(\.tune.title), ["three", "two"])
        XCTAssertEqual(player.nextUp(9).map(\.id), player.comingUp.map(\.id))
        player.move(IndexSet(integer: 3), to: 0)
        player.remove(IndexSet(integer: 1))
        XCTAssertEqual(player.comingUp.map(\.tune.title), ["Opus", "two", "three"])
        player.setSleep(.endOfSong)
        try await wait("the sleep timer should stop after this song") { !player.isPlaying && player.index == 1 }
        player.close()
        XCTAssertNil(player.tune)
    }

    func testASongThatDoesNotWorkIsSkipped() async throws {
        let player = Player.shared
        player.play([tune("missing.mp3", "Missing"), Tune.file(try tone("fine.wav"))])
        // The first to ask the music engine, which takes long to start on an old Mac.
        try await wait("the broken song should be skipped", 90) { player.index == 1 && player.clock.time > 0.3 }
        XCTAssertNil(player.problem)
        player.play([tune("missing.mp3", "Missing")])
        try await wait("a single broken song should say so") { player.problem != nil }
        player.problem = nil
    }

    func testSavingSongs() async throws {
        for (format, codec) in [("original", "opus"), ("mp3", "mp3"), ("m4a", "aac")] {
            let made = try await Music.keep(tune("song.webm", "Tone / \(format)"), format: format, height: 0, numbered: false, into: Paths.temporary())
            let file = URL(fileURLWithPath: made.file)
            let info = try XCTUnwrap(Media.probe(file))
            XCTAssertEqual(Media.string(info.audio_codec), codec)
            XCTAssertEqual(info.duration, 4, accuracy: 0.3)
            if format != "original" {
                let known = try await AVURLAsset(url: file).load(.commonMetadata)
                let title = try await AVMetadataItem.metadataItems(from: known, filteredByIdentifier: .commonIdentifierTitle).first?.load(.stringValue)
                XCTAssertEqual(title, "Tone / \(format)")
                XCTAssertFalse(AVMetadataItem.metadataItems(from: known, filteredByIdentifier: .commonIdentifierArtwork).isEmpty, "\(format) should have its cover")
            }
            print("CHECKED music saving \(format): \(file.lastPathComponent), \(made.format ?? ""), \(Archive.fileSize(file)) bytes")
            // Saved files must play in the app too, also the kinds iPhones don't know.
            let tune = Tune.file(file)
            Player.shared.play([tune])
            try await wait("the saved \(format) should play") { Player.shared.clock.time > 0.5 }
            Player.shared.close()
        }
    }

    func testCrossfade() async throws {
        let player = Player.shared
        UserDefaults.standard.set(2.0, forKey: "crossfade")
        defer { UserDefaults.standard.set(0, forKey: "crossfade"); player.close() }
        let files = try [("first.wav", 330.0), ("second.wav", 440), ("third.wav", 550)].map { Tune.file(try tone($0.0, seconds: 9, pitch: $0.1)) }
        player.play(files)
        try await wait("it should play") { player.clock.time > 0.3 }
        XCTAssertEqual(player.engine.volume, 1)
        let first = player.engine
        try await wait("the second should start while the first still plays") { player.isFading }
        XCTAssertEqual(player.index, 1)
        XCTAssertFalse(player.engine === first)
        var together = false, lowest = 2.0
        while player.isFading {
            if first.timeControlStatus == .playing, player.engine.timeControlStatus == .playing { together = true }
            // Equal power: the squares add up to one all the way.
            lowest = min(lowest, pow(Double(first.volume), 2) + pow(Double(player.engine.volume), 2))
            try await Task.sleep(nanoseconds: 50_000_000)
        }
        XCTAssertTrue(together, "both should be heard for a moment")
        XCTAssertGreaterThan(lowest, 0.9)
        XCTAssertEqual(player.engine.volume, 1)
        XCTAssertNil(first.currentItem)
        XCTAssertEqual(player.index, 1)
        try await wait("the first player should wait with the third song") { first.currentItem != nil }
        player.next()
        XCTAssertEqual(player.index, 2)
        XCTAssertTrue(player.engine === first)
        try await wait("skipping should start the third at once", 5) { player.isPlaying && player.clock.time > 0.3 }
        player.previous()
        try await wait("and back") { player.index == 1 && player.clock.time > 0.3 }
        try await wait("fading again") { player.isFading }
        player.pause()
        XCTAssertFalse(player.isFading)
        XCTAssertNotEqual(first.timeControlStatus == .playing, true)
        XCTAssertEqual(player.engine.volume, 1)
        player.resume()
        try await wait("and on") { player.index == 2 && player.clock.time > 1 }
    }

    func testEvenLoudness() async throws {
        let loud = try tone("loud.wav", seconds: 3, pitch: 997)
        var wave = try Data(contentsOf: loud)
        // Ten times as loud as the tests' usual tone would clip; five times is close to what's in the charts.
        for i in stride(from: 44, to: wave.count - 1, by: 2) {
            let value = Int16(bitPattern: UInt16(wave[i]) | UInt16(wave[i + 1]) << 8), more = UInt16(bitPattern: value * 5)
            wave[i] = UInt8(more & 255); wave[i + 1] = UInt8(more >> 8)
        }
        let quiet = af_loudness(loud.path)
        try wave.write(to: loud)
        let measured = af_loudness(loud.path)
        XCTAssertEqual(measured - quiet, 20 * log10(5), accuracy: 0.2)
        XCTAssertEqual(measured, 20 * log10(30000 / 32768) - 3.01, accuracy: 0.3)
        XCTAssertLessThan(af_loudness("/nothing"), -90)
        UserDefaults.standard.set(true, forKey: "even-loudness")
        defer { UserDefaults.standard.set(false, forKey: "even-loudness"); Player.shared.close() }
        Player.shared.play([Tune.file(loud)])
        try await wait("it should play") { Player.shared.clock.time > 0.3 }
        XCTAssertEqual(Double(Player.shared.engine.volume), pow(10, (-14 - measured) / 20), accuracy: 0.02)
        let start = Date(), opus = try await Music.prepare(tune("song.webm"), .original, into: Paths.temporary(), ahead: false)
        print("CHECKED loudness: \(measured), of an Opus song \(af_loudness(opus.file ?? "")) in \(Date().timeIntervalSince(start)) s with fetching")
    }

    func testEqualizer() {
        func strength(_ pitch: Double, _ bands: [Float], _ on: Bool) -> Float {
            var wave = (0..<44100).map { Float(sin(Double($0) * 2 * .pi * pitch / 44100) * 0.25) }
            tf_equalizer_set(bands, on ? 1 : 0)
            tf_equalizer_try(&wave, 44100, 44100)
            return sqrt(wave[22050...].map { $0 * $0 }.reduce(0, +) / 22050)
        }
        let bass = Equalizer.presets[1].bands, flat = [Float](repeating: 0, count: 8), plain = Float(0.25 / 2.0.squareRoot())
        XCTAssertEqual(strength(60, bass, false), plain, accuracy: 0.0001, "off means untouched")
        XCTAssertEqual(strength(60, flat, true), plain, accuracy: 0.0001)
        let low = strength(60, bass, true), high = strength(5000, bass, true)
        XCTAssertEqual(20 * log10(low / high), 7, accuracy: 2.5)
        Equalizer.shared.isOn = false
    }

    func testPlayingThroughTheEqualizer() async throws {
        Equalizer.shared.bands = Equalizer.presets[2].bands
        Equalizer.shared.isOn = true
        Player.shared.play([Tune.file(try tone("eq.wav", seconds: 3))])
        try await wait("it should play") { Player.shared.clock.time > 1 }
        XCTAssertNotNil(Player.shared.engine.currentItem?.audioMix)
        Equalizer.shared.isOn = false
        XCTAssertNil(Player.shared.engine.currentItem?.audioMix)
        Player.shared.close()
    }

    /// The singer is in the middle of the mix, the guitar on the left, the bass below.
    func testSingingAlong() async throws {
        let rate = 44100.0, count = Int(rate) * 4
        func wave(_ pitch: Double, _ loud: Double) -> [Float] { (0..<count).map { Float(loud * sin(2 * .pi * pitch * Double($0) / rate)) } }
        let voice = wave(900, 0.3), guitar = wave(1500, 0.3), bass = wave(60, 0.3)
        /// How much of one wave is in the sound. The result comes 2048 samples late.
        func loudness(_ sound: [Float], _ of: [Float]) -> Double {
            var both = 0.0, own = 0.0
            for i in Int(rate) * 2..<count {
                let was = Double(of[i - 2048])
                both += Double(sound[i]) * was
                own += was * was
            }
            return both / own
        }
        var left = [Float](repeating: 0, count: count), right = left
        for i in 0..<count {
            right[i] = voice[i] + bass[i]
            left[i] = right[i] + guitar[i]
        }
        tf_sing_set(0)
        let sing = try XCTUnwrap(tf_sing_new(rate))
        for start in stride(from: 0, to: count, by: 1024) {
            left.withUnsafeMutableBufferPointer { l in right.withUnsafeMutableBufferPointer { r in tf_sing_run(sing, l.baseAddress! + start, r.baseAddress! + start, 1, Int32(min(1024, count - start))) } }
        }
        tf_sing_free(sing)
        tf_sing_set(1)
        XCTAssertLessThan(abs(loudness(left, voice)), 0.12)
        XCTAssertGreaterThan(loudness(left, guitar), 0.8)
        XCTAssertGreaterThan(loudness(right, bass), 0.95)

        let sound = Equalizer.shared
        sound.isOn = false
        Player.shared.play([Tune.file(try tone("sing.wav", seconds: 8))])
        try await wait("it should play") { Player.shared.clock.time > 0.5 }
        XCTAssertNil(Player.shared.engine.currentItem?.audioMix)
        sound.sings = true
        try await wait("the sound should come through the app") { Player.shared.engine.currentItem?.audioMix != nil }
        let time = Player.shared.clock.time
        try await wait("it should go on playing") { Player.shared.clock.time > time + 1 }
        sound.sings = false
        try await wait("the sound should be left alone again") { Player.shared.engine.currentItem?.audioMix == nil }
        Player.shared.close()
    }

    func testLibraryAndBackup() throws {
        let store = MusicStore.shared, song = tune("song.m4a", "Kept \(UUID().uuidString.prefix(4))")
        let list = store.makePlaylist("Mine", [song])
        XCTAssertEqual(store.add([song, tune("song.webm")], to: list.id), 1)
        if !store.likes(song) { store.toggleLike(song) }
        let backup = try store.backup()
        store.deletePlaylist(list.id)
        store.toggleLike(song)
        try store.restore(backup)
        XCTAssertTrue(store.likes(song))
        XCTAssertEqual(store.playlist(list.id)?.tunes.count, 2)
        let name = Tune(kind: "song", source: "match", key: "spotify:1", title: "Name only")
        store.change(list.id) { $0.tunes.append(name) }
        store.found(song, for: name)
        XCTAssertEqual(store.playlist(list.id)?.tunes.map(\.id), [song.id, tune("song.webm").id], "the name turned out to be a song that was there already")
        store.deletePlaylist(list.id)
        store.toggleLike(song)
        XCTAssertThrowsError(try store.restore(tone("not-a-backup.wav")))
    }

    /// A song that's twice in a list from somewhere else is in the playlist once, or taking out one would take out both.
    func testEverySongIsInAPlaylistOnce() throws {
        let store = MusicStore.shared, a = tune("song.m4a", "A"), b = tune("song.webm", "B")
        let name = Tune(kind: "song", source: "match", key: "twice:\(UUID().uuidString)", title: "Name only")
        let list = store.makePlaylist("Twice", [a, name, b, a])
        defer { store.deletePlaylist(list.id) }
        XCTAssertEqual(list.tunes.map(\.id), [a.id, name.id, b.id])
        store.found(b, for: name)
        XCTAssertEqual(store.playlist(list.id)?.tunes.map(\.id), [a.id, b.id])
        // Lists from before this was looked after.
        var old = MusicStore.Contents()
        old.playlists = [.init(name: "Old", tunes: [a, b, a])]
        let read = try JSONDecoder().decode(MusicStore.Contents.self, from: JSONEncoder().encode(old))
        XCTAssertEqual(read.playlists.first?.tunes.map(\.id), [a.id, b.id])
    }

    func testOfflineMode() async throws {
        let offline = Offline.shared, player = Player.shared, here = tune("song.webm", "Here"), away = tune("song.m4a", "Away")
        offline.isChosen = false
        defer { offline.isChosen = false; player.close() }
        player.play([here])
        try await wait("it should play once with internet") { player.clock.time > 0.5 }
        player.close()
        offline.isChosen = true
        await offline.lookNow()
        XCTAssertTrue(offline.canPlay(here), "what was played is still here")
        XCTAssertFalse(offline.canPlay(away))
        XCTAssertTrue(offline.songs.contains { $0.id == here.id })
        do { _ = try await Music.search("anything", "all"); XCTFail("no searching while offline") } catch { XCTAssertTrue(error.localizedDescription.contains("Offline mode"), error.localizedDescription) }
        player.play([away])
        XCTAssertNil(player.tune)
        XCTAssertNotNil(player.notice)
        player.play([away, here, away])
        XCTAssertEqual(player.queue.map(\.tune.title), ["Here"])
        try await wait("it should play without internet") { player.clock.time > 1 }
        XCTAssertNil(player.problem)
        XCTAssertTrue(player.format.contains("Opus"), player.format)
    }

    func testKeepingAPlaylistOnThePhone() async throws {
        let offline = Offline.shared, store = MusicStore.shared, library = Library(), song = tune("song.webm", "Kept \(UUID().uuidString.prefix(5))")
        let list = store.makePlaylist("Kept \(UUID().uuidString.prefix(5))", [song])
        let before = offline.library
        offline.library = library
        defer { offline.keep(list.id.uuidString, false); offline.library = before; store.deletePlaylist(list.id); try? store.removeDownload(song) }
        XCTAssertNil(store.file(of: song))
        offline.keep(list.id.uuidString, true)
        try await wait("the song should be downloaded by itself", 60) { store.file(of: song) != nil && library.jobs.isEmpty }
        XCTAssertNil(library.failure)
        XCTAssertNil(library.note)
        XCTAssertEqual(offline.lists.first { $0.key == list.id.uuidString }?.tunes.count, 1)
        print("CHECKED music kept offline: \(store.file(of: song)?.path ?? "")")

        // Its folder gets another name: the song is still known.
        let folder = try XCTUnwrap(store.file(of: song)?.url.deletingLastPathComponent())
        library.rename(folder, to: "Renamed \(UUID().uuidString.prefix(5))")
        XCTAssertFalse(FileManager.default.fileExists(atPath: folder.path))
        XCTAssertNotNil(store.file(of: song), "found under its new address")

        // Deleted by hand: it doesn't come back, until the user wants the list again.
        try store.removeDownload(song)
        XCTAssertTrue(store.removed.contains(song.id))
        try await Task.sleep(nanoseconds: 5_500_000_000)
        XCTAssertTrue(library.jobs.isEmpty)
        XCTAssertNil(store.file(of: song))
        offline.keep(list.id.uuidString, false)
        offline.keep(list.id.uuidString, true)
        try await wait("asked for again, it should be downloaded again", 60) { store.file(of: song) != nil && library.jobs.isEmpty }
        // Two names for one file are one download.
        let count = store.downloads.count, other = tune("other.webm", "Other name")
        store.downloaded(other, to: try XCTUnwrap(store.file(of: song)).url, format: nil, kind: .original)
        XCTAssertEqual(store.downloads.count, count)
        XCTAssertTrue(store.downloadNames.isSuperset(of: [song.id, other.id]))
        library.delete([try XCTUnwrap(store.file(of: song)).url])
        XCTAssertTrue(store.downloadNames.isDisjoint(with: [song.id, other.id]))
        store.wantAgain([song, other])
    }

    /// An imported name was played before anybody looked it up: the file belongs to the real song afterwards.
    func testAnImportedNameGivesItsFileToTheSong() throws {
        let name = Tune(kind: "song", source: "match", key: "test-name", title: "Name"), song = Tune(kind: "song", source: "youtube", key: "test-song", title: "Song")
        let folder = SongCache.folder(name, .original)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try Data("sound".utf8).write(to: folder.appendingPathComponent("song.caf"))
        let ready = SongCache.claim(Music.Ready(item: song, file: folder.appendingPathComponent("song.caf").path), from: name, .original)
        SongCache.remember(ready, as: name, .original)
        XCTAssertEqual(try String(contentsOfFile: XCTUnwrap(ready.file), encoding: .utf8), "sound")
        XCTAssertNotNil(SongCache.find(song, .original)?.file)
        XCTAssertEqual(SongCache.songs().map(\.id), [song.id])
    }

    /// What's written later also stays, however long something older takes.
    func testTheNewestIsWritten() throws {
        let file = try Paths.temporary().appendingPathComponent("new/list.json"), song = Tune(kind: "song", source: "youtube", key: "1", title: "T")
        func read() throws -> [Tune] { try JSONDecoder().decode([Tune].self, from: Data(contentsOf: file)) }
        for count in 1...20 { Scribe.write(Array(repeating: song, count: 2000 - count), to: file) }
        XCTAssertTrue(Scribe.writeNow([song], to: file))
        XCTAssertEqual(try read(), [song])
        Scribe.write([song, song], to: file)
        XCTAssertTrue(Scribe.writeNow([song], to: file.deletingLastPathComponent().appendingPathComponent("other.json")))
        XCTAssertEqual(try read().count, 2)
        XCTAssertFalse(Scribe.writeNow([Double.nan], to: file), "what can't be written says so")
        XCTAssertEqual(try read().count, 2, "and leaves what's there")
    }

    /// A file that can't be read is put aside instead of being written over.
    func testUnreadableFilesArePutAside() throws {
        let folder = try Paths.temporary(), file = folder.appendingPathComponent("taste.json")
        try Data("{broken".utf8).write(to: file)
        XCTAssertNil(MusicStore.read(Taste.self, file))
        XCTAssertFalse(FileManager.default.fileExists(atPath: file.path))
        let left = try FileManager.default.contentsOfDirectory(atPath: folder.path)
        XCTAssertEqual(left.count, 1)
        XCTAssertTrue(left[0].hasPrefix("taste-unreadable-"), left[0])
    }

    /// The same when iOS doesn't let the app at the file. What's in it comes back as soon as it can be read.
    func testWhatWasPutAsideComesBack() throws {
        let store = MusicStore.shared, manager = FileManager.default, folder = try Paths.temporary(), file = folder.appendingPathComponent("music.json")
        XCTAssertNil(MusicStore.read(MusicStore.Contents.self, file), "the first start")
        XCTAssertEqual(try manager.contentsOfDirectory(atPath: folder.path), [])
        let song = Tune(kind: "song", source: "youtube", key: UUID().uuidString, title: "Kept")
        var old = MusicStore.Contents()
        old.liked = [song]
        try JSONEncoder().encode(old).write(to: file)
        try manager.setAttributes([.posixPermissions: 0], ofItemAtPath: file.path)
        XCTAssertNil(MusicStore.read(MusicStore.Contents.self, file))
        XCTAssertFalse(manager.fileExists(atPath: file.path), "nothing may write over it")
        let aside = try XCTUnwrap(manager.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil).first)
        store.bringBack(file)
        XCTAssertFalse(store.likes(song))
        XCTAssertTrue(manager.fileExists(atPath: aside.path), "it still can't be read, so it stays")
        try manager.setAttributes([.posixPermissions: 0o644], ofItemAtPath: aside.path)
        let broken = folder.appendingPathComponent("music-unreadable-1.json")
        try Data("{broken".utf8).write(to: broken)
        store.bringBack(file)
        XCTAssertTrue(store.likes(song))
        XCTAssertFalse(manager.fileExists(atPath: aside.path))
        XCTAssertTrue(manager.fileExists(atPath: broken.path), "maybe somebody can still do something with it")
        store.toggleLike(song)
    }

    /// Needs the real services. YouTube turns these computers away, so it can't be asked for more than names here.
    func testRealMusic() async throws {
        var worked = 0
        func check(_ name: String, _ body: () async throws -> String) async {
            do { print("CHECKED music \(name): \(try await body())"); worked += 1 } catch { print("CHECKED music \(name): no, \(error.localizedDescription.prefix(200))") }
        }
        var song: Tune?
        await check("home") { try await Music.home().shelves.map { "\($0.title) \($0.items.count)" }.joined(separator: ", ") }
        await check("search") {
            let page = try await Music.search("daft punk get lucky", "all")
            song = page.shelves.flatMap(\.items).first { $0.plays }
            return "\(page.shelves.map(\.title)), first \(song?.title ?? "none")"
        }
        if let song {
            await check("lyrics") { let found = try await Music.lyrics(song); return "\(found.lines.count) lines, timed \(found.timed)" }
            await check("similar") { try await Music.next(song).prefix(3).map(\.title).joined(separator: ", ") }
            await check("youtube sound") { let ready = try await Music.prepare(song, .original, into: Paths.temporary(), ahead: false); return ready.format ?? "" }
        }
        await check("soundcloud") {
            let found = try await Music.search("lofi", "soundcloud").shelves.flatMap(\.items)
            let short = try XCTUnwrap(found.first { ($0.duration ?? 0) > 60 && ($0.duration ?? 0) < 400 } ?? found.first)
            Player.shared.play([short])
            try await self.wait("SoundCloud should play", 45) { Player.shared.clock.time > 2 || Player.shared.problem != nil }
            defer { Player.shared.close() }
            if let problem = Player.shared.problem { Player.shared.problem = nil; throw problem }
            return "\(short.title), \(Player.shared.format), \(Player.shared.clock.length) s"
        }
        await check("radio") {
            let found = try await Music.search("jazz", "stations").shelves.flatMap(\.items)
            let station = try XCTUnwrap(found.first)
            Player.shared.play([station])
            try await self.wait("the radio should play", 45) { Player.shared.clock.time > 1 || Player.shared.problem != nil }
            defer { Player.shared.close() }
            if let problem = Player.shared.problem { Player.shared.problem = nil; throw problem }
            return "\(station.title), live \(Player.shared.isLive)"
        }
        XCTAssertGreaterThanOrEqual(worked, 3)
    }
}

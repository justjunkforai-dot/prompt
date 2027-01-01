import SwiftUI

/// The words as they're put on screen: lines, and dots where only the music plays.
struct LyricLine: Identifiable, Equatable {
    let id: Int
    var text: String
    var start: Double
    /// Only for dots: when somebody sings again.
    var end: Double?
    var isDots: Bool { end != nil }

    static func from(_ lyrics: Lyrics) -> [LyricLine] {
        var made: [LyricLine] = []
        func add(_ text: String, _ start: Double, _ end: Double? = nil) { made.append(.init(id: made.count, text: text, start: start, end: end)) }
        guard lyrics.timed else {
            lyrics.lines.forEach { add($0.text, 0) }
            return made
        }
        let lines = lyrics.lines.filter { $0.time != nil }.sorted { $0.time! < $1.time! }
        if let first = lines.first(where: { !$0.text.isEmpty })?.time, first > 5 { add("", 0, first) }
        for (n, line) in lines.enumerated() {
            guard line.text.isEmpty || line.text == "♪" else { add(line.text, line.time!); continue }
            // An empty line means that nobody sings until the next one.
            guard !made.isEmpty, made.last?.isDots == false, let next = lines[(n + 1)...].first(where: { !$0.text.isEmpty && $0.text != "♪" })?.time, next - line.time! > 3.5 else { continue }
            add("", line.time!, next)
        }
        return made
    }

    /// The line that's sung at a time. It's lit a moment early: lighting up takes a moment too.
    static func current(_ lines: [LyricLine], at time: Double) -> Int? {
        var low = 0, high = lines.count
        while low < high {
            let middle = (low + high) / 2
            if lines[middle].start <= time + 0.22 { low = middle + 1 } else { high = middle }
        }
        return low == 0 ? nil : low - 1
    }

    /// Waits until text that was pulled away may follow the song again: a while after it was let go, and not before something plays. Whoever pauses may still be reading.
    /// False when it was pulled again in the meantime.
    @MainActor static func mayFollow(after seconds: Double = 3.8, isPlaying: () -> Bool) async -> Bool {
        try? await Task.sleep(nanoseconds: UInt64(seconds * 1e9))
        while !Task.isCancelled, !isPlaying() { try? await Task.sleep(nanoseconds: 300_000_000) }
        return !Task.isCancelled
    }
}

struct LyricsView: View {
    let tune: Tune
    /// The user touched the text.
    var moved: () -> Void = {}
    @State private var lyrics: Lyrics?
    @State private var lines: [LyricLine] = []
    /// Which song the lines belong to. Right after a change that's still the one before.
    @State private var owner = ""
    @State private var problem: Downloader.Problem?
    @State private var attempt = 0
    /// A line was held to share it.
    @State private var sharing: LyricsShare?
    @MainActor static var kept: [String: Lyrics] = [:]

    var body: some View {
        Group {
            if let lyrics, !lyrics.lines.isEmpty {
                if lyrics.timed { FlowingLyrics(lines: lines, from: lyrics.from, moved: moved, held: share).id(owner) } else { plain(lyrics) }
            } else if lyrics != nil {
                VStack(spacing: 10) { Image(systemName: "quote.bubble").font(.largeTitle); Text("No lyrics were found for this one.") }.foregroundStyle(.white.opacity(0.6))
            } else { Waiting(problem: problem) { attempt += 1 } }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .transition(.opacity)
        .accessibilityIdentifier("lyrics")
        .sheet(item: $sharing) { LyricsSharing($0).asSheet() }
        .task(id: tune.id + "\(attempt)") {
            problem = nil
            if let known = Self.kept[tune.id] { return show(known) }
            lyrics = nil
            do {
                let found = try await Music.lyrics(tune)
                Self.kept[tune.id] = found
                guard !Task.isCancelled else { return }  // meanwhile another song plays
                withAnimation(Motion.fade) { show(found) }
            } catch { if !Task.isCancelled { problem = error.problem } }
        }
    }

    private func share(_ line: LyricLine) {
        guard owner == tune.id, !line.isDots, !line.text.isEmpty else { return }
        Feel.land()
        sharing = LyricsShare(tune: tune, lines: lines, first: line.id)
    }

    private func show(_ found: Lyrics) {
        owner = tune.id
        lines = LyricLine.from(found)
        lyrics = found
    }

    private func plain(_ lyrics: Lyrics) -> some View {
        ScrollView(showsIndicators: false) {
            VStack(alignment: .leading, spacing: 9) {
                ForEach(lines) { line in
                    Text(line.text.isEmpty ? " " : line.text).font(.title3.weight(.semibold)).frame(maxWidth: .infinity, alignment: .leading).contentShape(Rectangle())
                        // Without a tap before it, holding would keep the text from being scrolled.
                        .onTapGesture {}
                        .onLongPressGesture(minimumDuration: 0.4) { share(line) }
                        .accessibilityAction(named: "Share lyrics") { share(line) }
                }
                LyricsSource(name: lyrics.from)
            }
            .padding(.vertical, 28).padding(.horizontal, 12)
        }
        .mask(LyricsMask())
    }
}

private struct LyricsSource: View {
    let name: String?
    var body: some View { if let name { Text("Lyrics from \(name)").font(.caption).foregroundStyle(.white.opacity(0.4)).padding(.top, 18) } }
}

private struct LyricsMask: View {
    var body: some View {
        LinearGradient(stops: [.init(color: .clear, location: 0), .init(color: .black, location: 0.07), .init(color: .black, location: 0.78), .init(color: .clear, location: 1)], startPoint: .top, endPoint: .bottom)
    }
}

/// Lines that follow the song. Every line has its own spring, and those further down start a little later: the text flows instead of jumping.
private struct FlowingLyrics: View {
    let lines: [LyricLine]
    let from: String?
    let moved: () -> Void
    /// A line was held.
    let held: (LyricLine) -> Void
    @State private var now: Int?
    /// Where every line is in the text.
    @State private var tops: [Int: CGFloat] = [:]
    @State private var height: CGFloat = 0
    /// Where the user pulled the text to. Nil while it follows the song.
    @State private var free: CGFloat?
    @State private var grabbed: CGFloat?
    @State private var returning: Task<Void, Never>?
    @State private var touched: Int?
    @GestureState private var isPulled = false
    @ScaledMetric(relativeTo: .title) private var letter: CGFloat = 31
    @Environment(\.accessibilityReduceMotion) private var still

    private struct Tops: PreferenceKey {
        static var defaultValue: [Int: CGFloat] { [:] }
        static func reduce(value: inout [Int: CGFloat], nextValue: () -> [Int: CGFloat]) { value.merge(nextValue()) { $1 } }
    }

    var body: some View {
        GeometryReader { room in
            // The line that's sung stays in the upper part, so there's more to read below.
            let anchor = room.size.height * 0.16, place = now ?? 0
            let shift = free ?? anchor - (tops[place] ?? 0)
            VStack(alignment: .leading, spacing: 0) {
                ForEach(lines) { line in
                    row(line, place, shift)
                        .offset(y: shift)
                        .animation(flow(line.id - place), value: now)
                        // Measured outside of the offset: where the line would be if nothing had moved.
                        .background { GeometryReader { box in Color.clear.preference(key: Tops.self, value: [line.id: box.frame(in: .named("text")).minY]) } }
                }
                LyricsSource(name: from).padding(.leading, 12).offset(y: shift).animation(flow(9), value: now)
            }
            .coordinateSpace(name: "text")
            .background { GeometryReader { box in Color.clear.onAppear { height = box.size.height }.onChange(of: box.size.height) { height = $0 } } }
            .onPreferenceChange(Tops.self) { tops = $0 }
            .frame(width: room.size.width, height: room.size.height, alignment: .topLeading)
            .contentShape(Rectangle())
            .gesture(pull(shift, room.size.height))
            .onChange(of: isPulled) { if !$0, grabbed != nil { grabbed = nil; comeBack() } }
        }
        .clipped()
        .mask(LyricsMask())
        .task {
            // The player's own clock ticks twice a second. That's too coarse to sing along.
            while !Task.isCancelled {
                // Behind the lock screen nobody reads along.
                if UIApplication.shared.applicationState == .background { try? await Task.sleep(nanoseconds: 500_000_000); continue }
                let new = LyricLine.current(lines, at: Player.shared.now)
                if new != now { Frames.shared.move(1.4); now = new }
                try? await Task.sleep(nanoseconds: 40_000_000)
            }
        }
        .onDisappear { returning?.cancel() }
    }

    /// Lines that nobody can see don't have to flow. In long songs that's most of them.
    private func flow(_ distance: Int) -> Animation? {
        if distance > 14 || distance < -4 { return nil }
        if still { return .easeInOut(duration: 0.3) }
        return .spring(response: 0.62, dampingFraction: 0.84).delay(distance <= 0 ? 0 : min(0.32, Double(distance) * 0.042))
    }

    @ViewBuilder private func row(_ line: LyricLine, _ place: Int, _ shift: CGFloat) -> some View {
        let isNow = line.id == now, distance = abs(line.id - place), reading = free != nil
        // Every soft line is a picture in memory. The last ones at the bottom are nearly gone anyway, so they do without.
        let near = distance < 7
        let light: Double = reading ? 0.55 : near ? 0.42 - Double(distance) * 0.03 : distance < 11 ? 0.1 : 0
        let soft: CGFloat = isNow || reading || still || !near ? 0 : min(5, 0.9 + CGFloat(distance) * 0.75)
        Group {
            if line.isDots { BreathingDots(line: line, isNow: isNow) } else {
                LitText(text: line.text, font: .system(size: letter, weight: .bold), isNow: isNow, light: light, soft: soft)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.vertical, 11).padding(.horizontal, 12)
        .background { RoundedRectangle(cornerRadius: 14, style: .continuous).fill(.white.opacity(touched == line.id ? 0.13 : 0)) }
        .foregroundStyle(.white)
        .scaleEffect(isNow ? 1 : 0.955, anchor: .leading)
        .contentShape(Rectangle())
        .onTapGesture {
            Feel.tap()
            Player.shared.seek(to: line.start + 0.01)
            if !Player.shared.isPlaying { Player.shared.resume() }
            withAnimation(.easeOut(duration: 0.1)) { touched = line.id }
            returning?.cancel()
            withAnimation(.easeOut(duration: 0.4).delay(0.12)) { touched = nil }
            withAnimation(.spring(response: 0.6, dampingFraction: 0.86)) { free = nil; now = line.id }
        }
        .onLongPressGesture(minimumDuration: 0.4) { held(line) }
        .accessibilityElement(children: .ignore).accessibilityLabel(line.isDots ? "Music" : line.text).accessibilityAddTraits(isNow ? [.isButton, .isSelected] : .isButton)
        .accessibilityAction(named: "Share lyrics") { held(line) }
    }

    // MARK: Scrolling

    private func pull(_ shift: CGFloat, _ room: CGFloat) -> some Gesture {
        DragGesture(minimumDistance: 8)
            .updating($isPulled) { _, on, _ in on = true }
            .onChanged { drag in
                if grabbed == nil { grabbed = shift; returning?.cancel(); moved() }
                let aim = (grabbed ?? shift) + drag.translation.height, kept = limited(aim, room)
                free = kept + (aim - kept) * 0.35  // rubber at both ends
            }
            .onEnded { drag in
                // It rolls on, like every list on an iPhone does.
                let aim = (free ?? shift) + (drag.predictedEndTranslation.height - drag.translation.height) * 1.5
                grabbed = nil
                withAnimation(.timingCurve(0.16, 0.84, 0.32, 1, duration: 1)) { free = limited(aim, room) }
                comeBack()
            }
    }

    private func limited(_ shift: CGFloat, _ room: CGFloat) -> CGFloat { min(room * 0.4, max(room * 0.45 - height, shift)) }

    /// After a while the text finds its way back to the song.
    private func comeBack() {
        returning?.cancel()
        returning = Task {
            guard await LyricLine.mayFollow(isPlaying: { Player.shared.isPlaying }) else { return }
            withAnimation(.spring(response: 0.7, dampingFraction: 0.88)) { free = nil }
        }
    }
}

/// A microphone. Tapped, it grows into a slider for how loud the singer is.
struct SingControl: View {
    var touched: () -> Void = {}
    @ObservedObject private var sound = Equalizer.shared
    @State private var start: Float?
    @GestureState private var isPulled = false
    private let width: CGFloat = 46, height: CGFloat = 168

    var body: some View {
        let on = sound.sings
        ZStack(alignment: .bottom) {
            Capsule().fill(.white.opacity(0.16))
            Rectangle().fill(.white.opacity(0.92)).frame(height: on ? width + (height - width) * CGFloat(sound.voice) : 0)
            Image(systemName: "music.mic").font(.body.weight(.semibold)).foregroundStyle(on ? .black : .white).frame(width: width, height: width)
                .contentTransition(.opacity)
        }
        .frame(width: width, height: on ? height : width)
        .clipShape(Capsule())
        .contentShape(Capsule())
        .scaleEffect(start == nil ? 1 : 1.05, anchor: .bottomTrailing)
        .gesture(DragGesture(minimumDistance: 4)
            .updating($isPulled) { _, on, _ in on = true }
            .onChanged { drag in
                guard sound.sings else { return }
                if start == nil { withAnimation(Motion.touch) { start = sound.voice } }
                let new = min(1, max(0, (start ?? sound.voice) - Float(drag.translation.height / (height - width))))
                if (new == 0 || new == 1), new != sound.voice { Feel.tick() }
                sound.voice = new
                touched()
            }
            .onEnded { _ in withAnimation(Motion.touch) { start = nil } })
        // iOS took the finger away, for a call or an alert.
        .onChange(of: isPulled) { if !$0, start != nil { withAnimation(Motion.touch) { start = nil } } }
        .simultaneousGesture(TapGesture().onEnded {
            Feel.land()
            touched()
            withAnimation(Motion.swap) { sound.sings.toggle() }
        })
        .accessibilityElement().accessibilityLabel("Sing").accessibilityValue(on ? "Voice \(Int(sound.voice * 100)) percent" : "Off").accessibilityHint("Turns the singer down")
        .accessibilityAddTraits(.isButton).accessibilityIdentifier("sing")
        .accessibilityAction { withAnimation(Motion.swap) { sound.sings.toggle() } }
        .accessibilityAdjustableAction { sound.voice = min(1, max(0, sound.voice + ($0 == .increment ? 0.1 : -0.1))) }
    }
}

/// Three dots that fill while the music plays, breathe, and bow out when the singing starts.
private struct BreathingDots: View {
    let line: LyricLine
    let isNow: Bool
    @ObservedObject private var player = Player.shared
    @Environment(\.accessibilityReduceMotion) private var still

    var body: some View {
        TimelineView(.animation(paused: !isNow || !player.isPlaying)) { tick in
            let time = player.now
            HStack(spacing: 9) {
                ForEach(0..<3, id: \.self) { n in Circle().frame(width: 13, height: 13).opacity(light(n, time)) }
            }
            .scaleEffect(isNow ? size(time, tick.date) : 0.6, anchor: .leading)
            .opacity(isNow ? 1 : 0)
        }
        .frame(height: 30)
    }

    /// One dot after the other lights up.
    private func light(_ n: Int, _ time: Double) -> Double {
        let length: Double = max(0.5, (line.end ?? 0) - line.start), part: Double = min(1, max(0, (time - line.start) / length))
        return 0.28 + 0.72 * min(1, max(0, part * 3.15 - Double(n)))
    }

    private func size(_ time: Double, _ date: Date) -> CGFloat {
        let left: Double = (line.end ?? 0) - time
        // One last deep breath, and gone.
        if left <= 0.35 { return CGFloat(max(0.01, 1.22 * left / 0.35)) }
        if left <= 0.9 { return CGFloat(1 + 0.4 * (0.9 - left)) }
        return still ? 1 : CGFloat(1 + 0.085 * sin(date.timeIntervalSinceReferenceDate * 1.85))
    }
}

import AVFoundation
import SwiftUI

/// Plays a recording and knows which part of it is wanted.
@MainActor
final class CutModel: ObservableObject {
    let url: URL
    let player = AVPlayer()
    @Published private(set) var cut = Cut(length: 0)
    @Published private(set) var time = 0.0
    @Published private(set) var isPlaying = false
    /// How loud it is from start to end, from 0 to 1.
    @Published private(set) var bars: [Float] = []
    @Published private(set) var frames: [UIImage] = []
    @Published private(set) var isVideo = false
    @Published private(set) var hasSound = false
    @Published private(set) var isReady = false
    @Published private(set) var problem: String?
    private var scratch: URL?
    private var watcher: Any?

    init(url: URL) { self.url = url }

    func load() async {
        guard !isReady, problem == nil else { return }
        let url = url
        do {
            let kind: (picture: Bool, sound: Bool, length: Double) = await Task.detached { () -> (picture: Bool, sound: Bool, length: Double) in
                guard let info = Media.probe(url) else { return (false, false, 0) }
                return (info.has_video != 0, info.has_audio != 0, info.duration)
            }.value
            guard kind.picture || kind.sound else { throw AppError.message("There's no sound or picture in this file.") }
            var playable = url
            if try await AVURLAsset(url: url).load(.isPlayable) == false {
                // Only to look at. What's cut is the file itself.
                let folder = try Paths.temporary(), copy = folder.appendingPathComponent(kind.picture ? "preview.mp4" : "preview.m4a")
                scratch = folder
                let work = Task.detached { try await Media.convert(url, to: copy, ext: copy.pathExtension, quality: .small, progress: { _ in }) }
                try await work.valueCancellingInner()
                playable = copy
            }
            let asset = AVURLAsset(url: playable)
            let measured = try await asset.load(.duration).seconds
            guard !Task.isCancelled else { return }
            cut = Cut(length: kind.length > 0 ? kind.length : measured)
            guard cut.length >= Cut.least * 2 else { throw AppError.message("This is too short to be cut.") }
            (isVideo, hasSound) = (kind.picture, kind.sound)
            Player.shared.pause()
            try? AVAudioSession.sharedInstance().setCategory(.playback)
            player.replaceCurrentItem(with: AVPlayerItem(asset: asset))
            watch()
            isReady = true
            if isVideo { await film(asset) } else { bars = await Task.detached { Pulse.read(url.path)?.wave(90) ?? [Float](repeating: 0.3, count: 90) }.value }
        } catch { if !Task.isCancelled { problem = error.localizedDescription } }
    }

    /// A few pictures from start to end.
    private func film(_ asset: AVURLAsset) async {
        let maker = AVAssetImageGenerator(asset: asset), count = 10
        maker.appliesPreferredTrackTransform = true
        maker.maximumSize = CGSize(width: 0, height: 200)
        for n in 0..<count {
            let place = CMTime(seconds: (Double(n) + 0.5) * cut.length / Double(count), preferredTimescale: 600)
            if let found = try? await maker.image(at: place) { frames.append(UIImage(cgImage: found.image)) }
            if Task.isCancelled { return }
        }
    }

    private func watch() {
        watcher = player.addPeriodicTimeObserver(forInterval: CMTime(value: 1, timescale: 30), queue: .main) { [weak self] now in
            MainActor.assumeIsolated { if let self { self.passed(now.seconds) } }
        }
    }
    private func passed(_ now: Double) {
        guard isPlaying, now.isFinite else { return }
        time = min(now, cut.end)
        // The part is over, or the file itself.
        if now >= cut.end - 0.02 || (player.timeControlStatus == .paused && now > cut.start + 0.1) { stop(); seek(to: cut.start) }
    }

    func toggle() {
        if isPlaying { return stop() }
        if time < cut.start || time > cut.end - 0.1 { seek(to: cut.start) }
        isPlaying = true
        player.play()
    }
    private func stop() {
        player.pause()
        isPlaying = false
    }
    func seek(to place: Double) {
        time = min(max(0, place), cut.length)
        let near = CMTime(value: 1, timescale: 60)
        player.seek(to: CMTime(seconds: time, preferredTimescale: 600), toleranceBefore: near, toleranceAfter: near)
    }

    /// The picture follows the end that's being moved.
    func setStart(_ place: Double) { stop(); cut.start(at: place); seek(to: cut.start) }
    func setEnd(_ place: Double) { stop(); cut.end(at: place); seek(to: max(cut.start, cut.end - 0.05)) }

    func close() {
        stop()
        if let watcher { player.removeTimeObserver(watcher) }
        watcher = nil
        player.replaceCurrentItem(with: nil)
        if let scratch { try? FileManager.default.removeItem(at: scratch) }
        scratch = nil
    }
}

/// Cuts a part out of a video or a sound.
struct CutView: View {
    @StateObject private var model: CutModel
    @EnvironmentObject private var library: Library
    @Environment(\.dismiss) private var dismiss
    @Environment(\.verticalSizeClass) private var tall
    @State private var isExact = false
    @State private var isSilent = false
    @State private var asksRingtone = false

    init(url: URL) { _model = StateObject(wrappedValue: CutModel(url: url)) }

    var body: some View {
        NavigationStack {
            Group {
                if let problem = model.problem {
                    Text(problem).multilineTextAlignment(.center).padding(32)
                } else if model.isReady {
                    if tall == .compact { HStack(spacing: 0) { stage; options } } else { VStack(spacing: 0) { stage; options } }
                } else {
                    VStack(spacing: 12) { ProgressView(); Text("Opening…").foregroundStyle(.secondary) }
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Backdrop())
            .navigationTitle(model.url.lastPathComponent).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
        }
        .task { await model.load() }
        .onDisappear { model.close() }
        .alert("Make a ringtone", isPresented: $asksRingtone) {
            Button("Make it") { library.ringtone(model.url, model.cut); dismiss() }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("A ringtone lasts 30 seconds at most, so it's made from the first 30 seconds of what you chose.\n\nOnly you can set it: share the finished file and choose “Use as Ringtone” (iOS 26 and newer), or drag it onto your iPhone in Finder or in the Apple Devices app on a computer. GarageBand on the iPhone can do it as well.")
        }
    }

    // MARK: Seeing and choosing

    private var stage: some View {
        VStack(spacing: 16) {
            if model.isVideo {
                PlainScreen(player: model.player).clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                    .onTapGesture { model.toggle() }.accessibilityHidden(true)
            } else { Spacer(minLength: 0) }
            CutStrip(model: model).frame(height: model.isVideo ? 58 : 120)
            HStack(spacing: 12) {
                stepper("Start", model.cut.start) { model.setStart($0) }
                Spacer(minLength: 0)
                Button { model.toggle() } label: {
                    Image(systemName: model.isPlaying ? "pause.fill" : "play.fill").font(.title2).frame(width: 60, height: 60).glass(30, interactive: true)
                }
                .buttonStyle(.plain).accessibilityLabel(model.isPlaying ? "Pause" : "Play").accessibilityIdentifier("cut-play")
                Spacer(minLength: 0)
                stepper("End", model.cut.end) { model.setEnd($0) }
            }
            Text("\(Cut.text(model.cut.duration)) chosen · now at \(Cut.text(model.time))").font(.footnote.monospacedDigit()).foregroundStyle(.secondary)
                .accessibilityIdentifier("cut-chosen")
            if !model.isVideo { Spacer(minLength: 0) }
        }
        .padding(16).frame(maxWidth: 700)
    }

    /// A tenth of a second at a time.
    private func stepper(_ name: String, _ value: Double, _ set: @escaping (Double) -> Void) -> some View {
        VStack(spacing: 2) {
            Text(name).font(.caption).foregroundStyle(.secondary)
            Text(Cut.text(value)).font(.body.monospacedDigit().weight(.semibold)).accessibilityIdentifier("cut-" + name)
            HStack(spacing: 6) {
                Button { set(value - 0.1) } label: { Image(systemName: "minus").frame(width: 44, height: 32).pane(10) }.accessibilityLabel("\(name) a little earlier")
                Button { set(value + 0.1) } label: { Image(systemName: "plus").frame(width: 44, height: 32).pane(10) }.accessibilityLabel("\(name) a little later")
            }
            .buttonStyle(.plain).font(.footnote.weight(.semibold))
        }
    }

    // MARK: What to do with it

    private var isUnchanged: Bool { model.cut.isWhole && !(isSilent && model.isVideo && model.hasSound) }

    private var options: some View {
        ScrollView {
            VStack(spacing: 12) {
                VStack(spacing: 0) {
                    Toggle(isOn: $isExact) {
                        VStack(alignment: .leading, spacing: 3) {
                            Text("Exact cut")
                            Text("Starts and ends exactly here, but takes longer. Otherwise it's cut as closely as possible without losing any quality.").font(.footnote).foregroundStyle(.secondary)
                        }
                    }
                    .padding(14).accessibilityIdentifier("cut-exact")
                    if model.isVideo, model.hasSound {
                        Divider().padding(.leading, 14)
                        Toggle("Remove the sound", isOn: $isSilent).padding(14).accessibilityIdentifier("cut-silent")
                    }
                }
                .pane(18)
                Button { library.cut(model.url, model.cut, exact: isExact, sound: !(isSilent && model.isVideo)); dismiss() } label: { Text("Save as a new file").frame(maxWidth: .infinity) }
                    .buttonStyle(SilverButton()).disabled(isUnchanged).accessibilityIdentifier("cut-save")
                if model.isVideo {
                    Button { library.still(model.url, at: model.time); dismiss() } label: { Text("Save this picture").frame(maxWidth: .infinity) }.buttonStyle(GlassButton())
                }
                if model.hasSound {
                    Button { asksRingtone = true } label: { Text("Make a ringtone").frame(maxWidth: .infinity) }.buttonStyle(GlassButton())
                }
            }
            .padding(16).frame(maxWidth: 700).frame(maxWidth: .infinity)
        }
    }
}

/// The whole recording from left to right, with a handle at each end of the chosen part.
private struct CutStrip: View {
    @ObservedObject var model: CutModel
    private static let grip: CGFloat = 18
    /// Where a handle would be if it could be anywhere, and how far the finger had come.
    @State private var held: (place: Double, way: CGFloat)?
    @GestureState private var isTouched = false

    var body: some View {
        GeometryReader { box in
            let room = max(1, box.size.width - Self.grip * 2), high = box.size.height
            let from = x(model.cut.start, room), to = x(model.cut.end, room)
            ZStack(alignment: .topLeading) {
                picture.frame(width: room, height: high).clipped().contentShape(Rectangle())
                    .gesture(DragGesture(minimumDistance: 0).onChanged { value in model.seek(to: Double(value.location.x / room) * model.cut.length) })
                    .offset(x: Self.grip)
                shade(from, high).offset(x: Self.grip)
                shade(room - to, high).offset(x: Self.grip + to)
                RoundedRectangle(cornerRadius: 8, style: .continuous).strokeBorder(.white, lineWidth: 3).frame(width: to - from + Self.grip * 2, height: high).offset(x: from).allowsHitTesting(false)
                Capsule().fill(.white).frame(width: 3, height: high).offset(x: Self.grip + x(model.time, room) - 1.5).allowsHitTesting(false).accessibilityHidden(true)
                handle("Start", "chevron.compact.left", high, room, model.cut.start) { model.setStart($0) }.offset(x: from - 13)
                handle("End", "chevron.compact.right", high, room, model.cut.end) { model.setEnd($0) }.offset(x: to + Self.grip - 13)
            }
            // Also when iOS took the finger away, for a call or an alert.
            .onChange(of: isTouched) { if !$0 { held = nil } }
        }
    }

    private func x(_ time: Double, _ room: CGFloat) -> CGFloat { model.cut.length > 0 ? CGFloat(time / model.cut.length) * room : 0 }

    @ViewBuilder private var picture: some View {
        if model.isVideo {
            HStack(spacing: 0) {
                ForEach(model.frames.indices, id: \.self) { n in
                    Color.clear.overlay { Image(uiImage: model.frames[n]).resizable().scaledToFill() }.clipped()
                }
            }
            .background(.white.opacity(0.08))
        } else {
            HStack(alignment: .center, spacing: 2) {
                ForEach(model.bars.indices, id: \.self) { n in
                    Capsule().fill(Theme.silver).frame(maxWidth: .infinity).scaleEffect(y: CGFloat(max(0.04, model.bars[n])))
                }
            }
            .padding(.vertical, 10).background(.white.opacity(0.08))
        }
    }

    private func shade(_ width: CGFloat, _ high: CGFloat) -> some View {
        Rectangle().fill(.black.opacity(0.62)).frame(width: max(0, width), height: high).allowsHitTesting(false)
    }

    private func handle(_ name: String, _ symbol: String, _ high: CGFloat, _ room: CGFloat, _ now: Double, _ set: @escaping (Double) -> Void) -> some View {
        RoundedRectangle(cornerRadius: 8, style: .continuous).fill(.white).frame(width: Self.grip, height: high)
            .overlay { Image(systemName: symbol).font(.body.weight(.bold)).foregroundStyle(.black) }
            // Wider for the finger than for the eye.
            .frame(width: 44, height: high).contentShape(Rectangle())
            .highPriorityGesture(DragGesture(minimumDistance: 0, coordinateSpace: .global).updating($isTouched) { _, on, _ in on = true }.onChanged { value in
                let last = held ?? (now, 0)
                // Further away from the strip it moves more slowly, to be more precise.
                let pace = Cut.pace(away: Double(value.location.y - value.startLocation.y))
                let next = last.place + Double((value.translation.width - last.way) / room) * model.cut.length * pace
                held = (next, value.translation.width)
                set(next)
            }.onEnded { _ in held = nil })
            .accessibilityElement().accessibilityLabel(name).accessibilityValue(Cut.text(now)).accessibilityIdentifier("cut-handle-" + name)
            .accessibilityAdjustableAction { way in set(now + (way == .increment ? 0.1 : -0.1)) }
    }
}

/// A video without anything on it.
private struct PlainScreen: UIViewRepresentable {
    let player: AVPlayer
    final class Box: UIView {
        override class var layerClass: AnyClass { AVPlayerLayer.self }
    }
    func makeUIView(context: Context) -> Box {
        let box = Box()
        (box.layer as? AVPlayerLayer)?.player = player
        return box
    }
    func updateUIView(_ box: Box, context: Context) {}
}

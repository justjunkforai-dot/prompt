import AVFoundation
import SwiftUI

/// What a song sounds like in numbers: read from the file, or from what plays.
struct SoundFacts: Equatable {
    var codec: String?
    /// Bits in a second.
    var bitrate: Double?
    /// Samples in a second.
    var rate: Double?
    var channels: Int?

    /// "Opus · 134 kbps · 48 kHz · Stereo"
    var text: String {
        var parts: [String] = []
        if let codec, !codec.isEmpty { parts.append(codec) }
        if let bitrate, bitrate > 0 { parts.append("\(Int((bitrate / 1000).rounded())) kbps") }
        if let rate, rate > 0 { parts.append((rate / 1000).formatted(.number.precision(.fractionLength(0...1))) + " kHz") }
        if let channels, channels > 0 { parts.append(channels == 1 ? "Mono" : channels == 2 ? "Stereo" : "\(channels) channels") }
        return parts.joined(separator: " · ")
    }

    static func of(_ file: URL) async -> SoundFacts {
        var facts = await of(AVURLAsset(url: file))
        // What iPhones can't read by themselves, FFmpeg knows.
        if let info = Media.probe(file) {
            let codec = Media.string(info.audio_codec)
            if !codec.isEmpty { facts.codec = name(codec) }
            let size = (try? file.resourceValues(forKeys: [.fileSizeKey]))?.fileSize ?? 0
            if facts.bitrate ?? 0 <= 0, info.duration > 0, size > 0, info.has_video == 0 { facts.bitrate = Double(size) * 8 / info.duration }
        }
        return facts
    }

    static func of(_ asset: AVAsset) async -> SoundFacts {
        var facts = SoundFacts()
        guard let track = try? await asset.loadTracks(withMediaType: .audio).first else { return facts }
        if let rate = try? await track.load(.estimatedDataRate), rate > 0 { facts.bitrate = Double(rate) }
        guard let formats = try? await track.load(.formatDescriptions), let format = formats.first, let basic = CMAudioFormatDescriptionGetStreamBasicDescription(format)?.pointee else { return facts }
        facts.codec = name(basic.mFormatID)
        if basic.mSampleRate > 0 { facts.rate = basic.mSampleRate }
        if basic.mChannelsPerFrame > 0 { facts.channels = Int(basic.mChannelsPerFrame) }
        return facts
    }

    private static func name(_ id: AudioFormatID) -> String? {
        switch id {
        case kAudioFormatMPEG4AAC: return "AAC"
        case kAudioFormatMPEG4AAC_HE, kAudioFormatMPEG4AAC_HE_V2: return "HE-AAC"
        case kAudioFormatMPEGLayer3: return "MP3"
        case kAudioFormatOpus: return "Opus"
        case kAudioFormatFLAC: return "FLAC"
        case kAudioFormatAppleLossless: return "ALAC"
        case kAudioFormatLinearPCM: return "WAV"
        case kAudioFormatAC3: return "AC-3"
        case kAudioFormatEnhancedAC3: return "E-AC-3"
        default: return nil
        }
    }

    /// FFmpeg's names, as people write them.
    static func name(_ codec: String) -> String {
        ["aac": "AAC", "opus": "Opus", "vorbis": "Vorbis", "alac": "ALAC", "flac": "FLAC", "mp3": "MP3", "eac3": "E-AC-3", "ac3": "AC-3"][codec] ?? (codec.hasPrefix("pcm") ? "WAV" : codec.uppercased())
    }
}

/// Everything there is to know about a song.
struct SongDetails: View {
    let tune: Tune
    @ObservedObject private var store = MusicStore.shared
    @ObservedObject private var player = Player.shared
    @Environment(\.dismiss) private var dismiss
    @State private var sound: SoundFacts?
    @State private var hasLooked = false
    @State private var loudness: Double?
    @State private var isMeasuring = false
    @State private var copied = false

    /// Where the sound comes from.
    private struct Place { var name: String; var file: URL? }
    private var isPlaying: Bool { player.tune?.id == tune.id && player.source != nil }
    private var place: Place? {
        if let kept = store.file(of: tune) { return Place(name: "Download", file: kept.url) }
        if let own = tune.fileURL { return Place(name: "File on this iPhone", file: own) }
        if isPlaying, let source = player.source { return source.file.map { Place(name: "Song cache", file: URL(fileURLWithPath: $0)) } ?? Place(name: "Internet") }
        if let cached = SongCache.find(tune, SoundQuality.chosen)?.file { return Place(name: "Song cache", file: URL(fileURLWithPath: cached)) }
        return nil
    }

    var body: some View {
        NavigationStack {
            List {
                Section { head }.listRowBackground(Color.clear)
                Section {
                    row("Title", tune.title)
                    row("Artist", tune.artist)
                    row("Album", tune.album)
                    row("Length", tune.duration.map(clockText))
                }
                Section(isPlaying ? "Playing now" : "Sound") {
                    if let place {
                        row("From", place.name)
                        row("Sound", sound.map(\.text) ?? (hasLooked ? nil : "Looking…"))
                        if place.file != nil { row("Loudness", loudnessText) }
                    } else { Text("It isn't on this iPhone. Play it to see how it sounds.").font(.footnote).foregroundStyle(.secondary) }
                }
                Section("You and this song") {
                    row("Played", played)
                    row("Last played", lastPlayed)
                    row("Added", added?.formatted(date: .long, time: .omitted))
                }
                if let page = tune.page {
                    Section {
                        Button { UIPasteboard.general.url = page; Feel.success(); withAnimation(Motion.fade) { copied = true } } label: { Label(copied ? "Copied" : "Copy the link", systemImage: copied ? "checkmark" : "link") }
                            .accessibilityIdentifier("copy-link")
                    }
                }
            }
            .scrollContentBackground(.hidden).background(Backdrop())
            .navigationTitle("Song details").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
        }
        .task(id: isPlaying) { await look() }
    }

    private var head: some View {
        CoverView(tune: tune, size: 150, radius: 14).shadow(color: .black.opacity(0.4), radius: 16, y: 8).frame(maxWidth: .infinity).padding(.vertical, 4)
    }

    @ViewBuilder private func row(_ name: String, _ value: String?) -> some View {
        if let value, !value.isEmpty {
            HStack(alignment: .firstTextBaseline, spacing: 16) {
                Text(name).foregroundStyle(.secondary)
                Spacer(minLength: 0)
                Text(value).multilineTextAlignment(.trailing).textSelection(.enabled)
            }
            .accessibilityElement(children: .combine).accessibilityIdentifier("detail-" + name)
        }
    }

    // MARK: What it says

    private var played: String {
        let times = store.all.plays[tune.id] ?? 0
        return times == 0 ? "Not yet" : times == 1 ? "Once" : "\(times) times"
    }
    private var lastPlayed: String? {
        let name = Taste.song(tune), last = ForYou.shared.taste.listens.last { Taste.song($0.tune) == name }
        return last?.date.formatted(date: .abbreviated, time: .shortened)
    }
    /// The user's own files came when they were put here.
    private var added: Date? { store.added(tune) ?? tune.fileURL.flatMap { (try? $0.resourceValues(forKeys: [.creationDateKey]))?.creationDate } }
    private var loudnessText: String? {
        if isMeasuring { return "Measuring…" }
        guard let loudness, loudness > -90 else { return nil }
        return loudness.formatted(.number.precision(.fractionLength(1))) + " LUFS"
    }

    private func look() async {
        guard let place else { return hasLooked = true }
        if let file = place.file {
            sound = await SoundFacts.of(file)
            hasLooked = true
            if let known = isPlaying ? player.source?.loudness : nil { loudness = known; return }
            isMeasuring = true
            // The whole song is read for this.
            let path = file.path
            loudness = await Task.detached(priority: .utility) { af_loudness(path) }.value
            isMeasuring = false
        } else if let item = player.playing {
            var facts = await SoundFacts.of(item.asset)
            // Streams in pieces say it in their diary only.
            if facts.bitrate == nil, let event = item.accessLog()?.events.last, event.indicatedBitrate > 0 { facts.bitrate = event.indicatedBitrate }
            // The site's own words, when the engine doesn't tell.
            sound = facts.text.isEmpty ? SoundFacts(codec: player.format) : facts
            hasLooked = true
        }
    }
}

import SwiftUI
import UniformTypeIdentifiers

struct MusicSettings: View {
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var library: Library
    @ObservedObject private var equalizer = Equalizer.shared
    @AppStorage("sound-quality") private var quality = SoundQuality.original.rawValue
    @AppStorage("autoplay") private var autoplay = true
    @AppStorage("even-loudness") private var even = false
    @AppStorage("crossfade") private var crossfade = 0.0
    @AppStorage("song-cache") private var room = 1000
    @State private var used: Int?
    @State private var backup: URL?
    @State private var restoring = false
    @State private var signingIn = false
    @State private var updating = false
    @State private var message: String?
    @State private var testing = false
    @AppStorage("patient-original") private var patient = false

    var body: some View {
        NavigationStack {
            List {
                Section {
                    ForEach(SoundQuality.allCases) { choice in
                        Button { quality = choice.rawValue } label: {
                            HStack {
                                VStack(alignment: .leading, spacing: 3) { Text(choice.name); Text(choice.about).font(.footnote).foregroundStyle(.secondary) }
                                Spacer(minLength: 8)
                                if quality == choice.rawValue { Image(systemName: "checkmark").fontWeight(.semibold) }
                            }
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain).accessibilityIdentifier("quality-" + choice.rawValue)
                    }
                    if quality == SoundQuality.original.rawValue {
                        Toggle(isOn: $patient) { VStack(alignment: .leading, spacing: 3) { Text("Wait for the original"); Text("Also songs you tap start only once the original is here. Takes a few seconds.").font(.footnote).foregroundStyle(.secondary) } }.accessibilityIdentifier("patient-original")
                    }
                } header: { Text("Sound quality") } footer: { Text("Nothing is ever compressed again on the way. The player shows the format you're hearing.") }
                OfflineSettings()
                Section("Playing") {
                    Toggle("Autoplay similar songs", isOn: $autoplay)
                    VStack(alignment: .leading, spacing: 6) {
                        HStack { Text("Crossfade"); Spacer(); Text(crossfade > 0 ? "\(Int(crossfade)) s" : "Off").foregroundStyle(.secondary).monospacedDigit() }
                        Slider(value: $crossfade, in: 0...12, step: 1) { Text("Crossfade") } onEditingChanged: { if !$0 { Player.shared.crossfadeChanged() } }
                            .tint(Color(white: 0.7)).accessibilityIdentifier("crossfade").accessibilityValue(crossfade > 0 ? "\(Int(crossfade)) seconds" : "Off")
                        Text("Songs flow into each other. Off, they follow without a gap. Albums in order always do.").font(.footnote).foregroundStyle(.secondary)
                    }
                    Toggle(isOn: $even) { VStack(alignment: .leading, spacing: 3) { Text("Even loudness"); Text("Turns loud songs down so that all sound alike. Works from the next song.").font(.footnote).foregroundStyle(.secondary) } }
                    Button { dismiss(); library.music.append(.taste) } label: { HStack { Text("Your taste"); Spacer(); Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary) }.contentShape(Rectangle()) }.buttonStyle(.plain)
                    NavigationLink { EqualizerView(isSheet: false) } label: { HStack { Text("Equalizer"); Spacer(); Text(equalizer.isOn ? equalizer.preset ?? "Custom" : "Off").foregroundStyle(.secondary) } }
                }
                HapticsSettings()
                Section { NavigationLink { WidgetsPage() } label: { Label("Widgets", systemImage: "square.grid.2x2.fill") }.accessibilityIdentifier("widgets") } footer: { Text("For the Home Screen, the Lock Screen and Control Center.") }
                FrameSettings()
                Section {
                    Picker("Keep played songs", selection: $room) { Text("200 MB").tag(200); Text("500 MB").tag(500); Text("1 GB").tag(1000); Text("2 GB").tag(2000); Text("5 GB").tag(5000) }
                    Button { SongCache.clear(); used = 0 } label: { HStack { Text("Clear them now"); Spacer(); if let used { Text(ByteCountFormatter.string(fromByteCount: Int64(used), countStyle: .file)).foregroundStyle(.secondary) } } }
                } header: { Text("Storage") } footer: { Text("Songs you've played start at once and use no data the next time. Downloads aren't affected.") }
                Section {
                    if let backup { ShareLink(item: backup) { Label("Save or send the backup", systemImage: "square.and.arrow.up") } } else {
                        Button { do { backup = try MusicStore.shared.backup() } catch { message = error.localizedDescription } } label: { Label("Make a backup", systemImage: "externaldrive") }
                    }
                    Button { restoring = true } label: { Label("Restore a backup", systemImage: "arrow.counterclockwise") }
                } header: { Text("Likes, playlists, history and taste") }
                Section {
                    Button { signingIn = true } label: { Label("Sign in to YouTube", systemImage: "person.crop.circle") }
                    Button { update() } label: { HStack { Label("Update the music engine", systemImage: "arrow.triangle.2.circlepath"); Spacer(); if updating { ProgressView() } } }.disabled(updating)
                    Button { test() } label: { HStack { Label("Test YouTube", systemImage: "speedometer"); Spacer(); if testing { ProgressView() } } }.disabled(testing).accessibilityIdentifier("test-youtube")
                } header: { Text("When songs stop playing") } footer: { Text("Sites change now and then. Update the engine first; it's the same one the downloader uses. Sign in only if YouTube asks whether you're human.") }
            }
            .scrollContentBackground(.hidden).background(Backdrop())
            .navigationTitle("Music settings").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
            .task { used = await Task.detached { SongCache.size }.value }
            .fileImporter(isPresented: $restoring, allowedContentTypes: [.json]) { result in
                do { try MusicStore.shared.restore(result.get()); message = "Your likes, playlists and history are back." } catch { message = error.localizedDescription }
            }
            .fullScreenCover(isPresented: $signingIn) { BrowserView(start: Music.signInPage) { _, _, _ in signingIn = false } }
            .alert("Music", isPresented: .init(get: { message != nil }, set: { if !$0 { message = nil } })) { Button("OK", role: .cancel) {} } message: { Text(message ?? "") }
        }
    }

    private func test() {
        testing = true
        Task {
            defer { testing = false }
            do { message = try await Music.checkup(Player.shared.tune).told } catch { message = error.localizedDescription }
        }
    }

    private func update() {
        updating = true
        Task {
            defer { updating = false }
            do { message = try await Downloader.update() } catch { message = error.localizedDescription }
        }
    }
}

struct EqualizerView: View {
    var isSheet = true
    @Environment(\.dismiss) private var dismiss
    @ObservedObject private var equalizer = Equalizer.shared

    var body: some View {
        if isSheet {
            NavigationStack { content.toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } } }.presentationDetents([.medium, .large])
        } else { content }
    }

    private var content: some View {
        ScrollView {
            VStack(spacing: 18) {
                Toggle(isOn: $equalizer.isOn) {
                    VStack(alignment: .leading, spacing: 3) { Text("Equalizer").font(.body.weight(.medium)); Text("Off plays the sound exactly as it is.").font(.footnote).foregroundStyle(.secondary) }
                }
                .tint(Color(white: 0.55)).padding(16).pane(18).accessibilityIdentifier("equalizer")
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(Equalizer.presets, id: \.name) { preset in
                            let on = equalizer.isOn && equalizer.preset == preset.name
                            Button { equalizer.bands = preset.bands; equalizer.isOn = true } label: {
                                Text(preset.name).font(.subheadline.weight(.medium)).padding(.horizontal, 14).frame(height: 36).foregroundStyle(on ? .black : .white)
                                    .background { if on { Capsule().fill(Theme.silver) } else { Capsule().fill(.white.opacity(0.08)) } }
                            }
                            .buttonStyle(.plain).accessibilityAddTraits(on ? .isSelected : [])
                        }
                    }
                    .padding(.horizontal, 20)
                }
                .padding(.horizontal, -20)
                HStack(spacing: 6) {
                    ForEach(Equalizer.names.indices, id: \.self) { n in BandSlider(name: Equalizer.names[n], value: $equalizer.bands[n]) }
                }
                .frame(height: 210).padding(16).pane(18)
            }
            .padding(20)
        }
        .background(Backdrop()).navigationTitle("Equalizer").navigationBarTitleDisplayMode(.inline)
    }
}

private struct BandSlider: View {
    let name: String
    @Binding var value: Float
    private let reach: Float = 12

    var body: some View {
        VStack(spacing: 8) {
            Text(value == 0 ? "0" : String(format: "%+.0f", value)).font(.caption2.monospacedDigit()).foregroundStyle(.secondary)
            GeometryReader { room in
                let middle = room.size.height / 2, y = middle - CGFloat(value / reach) * middle
                ZStack(alignment: .top) {
                    Capsule().fill(.white.opacity(0.12)).frame(width: 5).frame(maxWidth: .infinity)
                    Capsule().fill(.white.opacity(0.7)).frame(width: 5, height: abs(middle - y)).frame(maxWidth: .infinity).offset(y: min(y, middle))
                    Circle().fill(Theme.silver).frame(width: 20, height: 20).frame(maxWidth: .infinity).offset(y: y - 10)
                }
                .contentShape(Rectangle())
                .gesture(DragGesture(minimumDistance: 0).onChanged { drag in value = min(reach, max(-reach, Float((middle - drag.location.y) / middle) * reach)).rounded() })
            }
            Text(name).font(.caption2).foregroundStyle(.secondary).lineLimit(1).minimumScaleFactor(0.7)
        }
        .accessibilityElement().accessibilityLabel("\(name) hertz").accessibilityValue("\(Int(value)) decibels")
        .accessibilityAdjustableAction { value = min(reach, max(-reach, value + ($0 == .increment ? 1 : -1))) }
    }
}

import Foundation

@MainActor
final class Equalizer: ObservableObject {
    static let shared = Equalizer()
    static let names = ["60", "150", "400", "1k", "2.4k", "6k", "10k", "15k"]
    static let presets: [(name: String, bands: [Float])] = [
        ("Flat", [0, 0, 0, 0, 0, 0, 0, 0]),
        ("Bass boost", [7, 5, 2, 0, 0, 0, 0, 0]),
        ("Deep bass", [9, 6, 1, -1, -1, 0, 1, 1]),
        ("Treble boost", [0, 0, 0, 0, 1, 3, 5, 6]),
        ("Vocals", [-3, -2, 1, 4, 4, 2, 0, -1]),
        ("Rock", [5, 3, -1, -2, 0, 2, 4, 4]),
        ("Pop", [-1, 1, 3, 4, 2, 0, -1, -1]),
        ("Hip-hop", [6, 5, 1, -1, 0, 1, 2, 3]),
        ("Electronic", [5, 4, 0, -2, 1, 2, 4, 5]),
        ("Acoustic", [3, 3, 1, 1, 2, 2, 3, 2]),
        ("Classical", [4, 3, 1, 0, -1, 0, 2, 3]),
        ("Late night", [-4, -2, 1, 2, 2, 0, -2, -4]),
    ]

    @Published var isOn: Bool { didSet { apply(); if isOn != oldValue { changed?() } } }
    @Published var bands: [Float] { didSet { apply() } }
    /// Sing along: the singer steps back.
    @Published var sings = false {
        didSet {
            tf_sing_set(sings ? voice : 1)
            guard sings != oldValue else { return }
            if sings { changed?() } else {
                // The voice fades back in before the sound is left alone again.
                Task { try? await Task.sleep(nanoseconds: 700_000_000); if !sings { changed?() } }
            }
        }
    }
    /// How much is left of the singer then, from 0 to 1.
    @Published var voice: Float = 0.25 { didSet { tf_sing_set(sings ? voice : 1) } }
    /// The sound has to come through here at all.
    var isNeeded: Bool { isOn || sings }
    /// Called when it's switched on or off.
    var changed: (() -> Void)?

    var preset: String? { Self.presets.first { $0.bands == bands }?.name }

    private init() {
        isOn = UserDefaults.standard.bool(forKey: "equalizer")
        let kept = (UserDefaults.standard.array(forKey: "equalizer-bands") as? [Double])?.map(Float.init) ?? []
        bands = kept.count == Self.names.count ? kept : Self.presets[1].bands
        apply()
    }

    private func apply() {
        tf_equalizer_set(bands, isOn ? 1 : 0)
        UserDefaults.standard.set(isOn, forKey: "equalizer")
        UserDefaults.standard.set(bands.map(Double.init), forKey: "equalizer-bands")
    }
}

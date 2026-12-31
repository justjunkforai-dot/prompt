import SwiftUI

/// Lines that were picked out of a song. A few that belong together, not the whole text.
struct LyricsPick: Equatable {
    static let most = 5
    private(set) var ids: Set<Int>

    init(_ first: Int) { ids = [first] }

    /// False when there's no room for another one. The last one stays: a card without words is none.
    @discardableResult mutating func toggle(_ id: Int) -> Bool {
        if ids.contains(id) { if ids.count > 1 { ids.remove(id) }; return true }
        guard ids.count < Self.most else { return false }
        ids.insert(id)
        return true
    }
    /// In the order they're sung.
    func text(_ lines: [LyricLine]) -> [String] { lines.filter { ids.contains($0.id) }.map(\.text) }
}

/// A line that was held, with the song as it was then: the music goes on while somebody chooses.
struct LyricsShare: Identifiable {
    let id = UUID()
    let tune: Tune
    let lines: [LyricLine]
    let first: Int
}

/// Which lines, how it looks, and where it goes.
struct LyricsSharing: View {
    private let tune: Tune
    /// Those with words.
    private let lines: [LyricLine]
    private let first: Int
    @State private var pick: LyricsPick
    @State private var cover: UIImage?
    @State private var tints: [UIColor] = []
    @State private var image: UIImage?
    @State private var isReady = false
    @Environment(\.dismiss) private var dismiss

    init(_ share: LyricsShare) {
        tune = share.tune
        lines = share.lines.filter { !$0.isDots && !$0.text.isEmpty }
        first = share.first
        _pick = State(initialValue: LyricsPick(share.first))
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 14) {
                preview.frame(maxWidth: .infinity).frame(height: 270)
                Text("Choose up to \(LyricsPick.most) lines").font(.footnote).foregroundStyle(.secondary)
                words
                CardButtons(image: image, name: tune.title).frame(maxWidth: 420).padding(.horizontal, 20).padding(.bottom, 12)
            }
            .background(Backdrop())
            .navigationTitle("Share lyrics").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } } }
        }
        .task {
            cover = await Covers.load(tune, 360)
            tints = await LivingCoverView.glow(cover).tints
            isReady = true
            draw()
        }
        .onChange(of: pick) { _ in draw() }
    }

    private var preview: some View {
        ZStack {
            if let image {
                Image(uiImage: image).resizable().scaledToFit().clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                    .shadow(color: .black.opacity(0.45), radius: 16, y: 8).accessibilityLabel("The lines as a picture").accessibilityIdentifier("lyrics-picture")
            } else { ProgressView().controlSize(.large) }
        }
        .padding(.horizontal, 20).padding(.top, 8)
    }

    private var words: some View {
        ScrollViewReader { scroll in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 4) { ForEach(lines) { line in row(line).id(line.id) } }.padding(.horizontal, 14).padding(.vertical, 6)
            }
            .onAppear { scroll.scrollTo(first, anchor: .center) }
        }
    }

    private func row(_ line: LyricLine) -> some View {
        let isOn = pick.ids.contains(line.id)
        return Button { choose(line) } label: {
            HStack(alignment: .firstTextBaseline, spacing: 12) {
                Image(systemName: isOn ? "checkmark.circle.fill" : "circle").foregroundStyle(.white.opacity(isOn ? 1 : 0.35))
                Text(line.text).font(.body.weight(.semibold)).foregroundStyle(.white.opacity(isOn ? 1 : 0.6)).multilineTextAlignment(.leading)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 12).padding(.vertical, 10)
            .background { RoundedRectangle(cornerRadius: 12, style: .continuous).fill(.white.opacity(isOn ? 0.1 : 0)) }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain).accessibilityAddTraits(isOn ? .isSelected : []).accessibilityIdentifier("line-" + line.text)
    }

    private func choose(_ line: LyricLine) {
        var next = pick
        if next.toggle(line.id) { Feel.tick() } else { Feel.land() }
        withAnimation(Motion.fade) { pick = next }
    }

    private func draw() {
        guard isReady else { return }
        image = Pictures.draw(LyricsCard(tune: tune, lines: pick.text(lines), cover: cover, tints: tints))
    }
}

/// The picture: 360 points wide and as high as the words need.
struct LyricsCard: View {
    let tune: Tune
    let lines: [String]
    let cover: UIImage?
    let tints: [UIColor]

    var body: some View {
        VStack(alignment: .leading, spacing: 24) {
            HStack(spacing: 12) {
                picture.frame(width: 54, height: 54)
                VStack(alignment: .leading, spacing: 2) {
                    Text(tune.title).font(.system(size: 17, weight: .semibold)).lineLimit(1)
                    if let artist = tune.artist { Text(artist).font(.system(size: 15)).foregroundStyle(.white.opacity(0.75)).lineLimit(1) }
                }
                Spacer(minLength: 0)
            }
            VStack(alignment: .leading, spacing: 10) {
                ForEach(Array(lines.enumerated()), id: \.offset) { _, line in
                    Text(line).font(.system(size: 26, weight: .bold)).fixedSize(horizontal: false, vertical: true)
                }
            }
        }
        .foregroundStyle(.white).multilineTextAlignment(.leading)
        .padding(28)
        .frame(width: 360, alignment: .leading)
        .background { CardLight(tints: tints) }
    }

    @ViewBuilder private var picture: some View {
        let shape = RoundedRectangle(cornerRadius: 9, style: .continuous)
        if let cover { Color.clear.overlay { Image(uiImage: cover).resizable().scaledToFill() }.clipShape(shape) } else {
            shape.fill(.white.opacity(0.14)).overlay { Image(systemName: "music.note").font(.system(size: 22)) }
        }
    }
}

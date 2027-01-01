import SwiftUI

/// Picking several songs of a list. The rows, the buttons at the bottom and the page itself share one of these.
struct SongPicking: Equatable {
    private(set) var isOn = false
    private(set) var picked = Set<String>()

    mutating func start() { picked = []; isOn = true }
    mutating func stop() { picked = []; isOn = false }
    mutating func toggle(_ tune: Tune) { if picked.remove(tune.id) == nil { picked.insert(tune.id) } }
    func hasAll(_ tunes: [Tune]) -> Bool { !tunes.isEmpty && tunes.allSatisfy { picked.contains($0.id) } }
    mutating func toggleAll(_ tunes: [Tune]) { picked = hasAll(tunes) ? [] : Set(tunes.map(\.id)) }
    /// In the order of the list. What a search hides isn't touched.
    func chosen(_ tunes: [Tune]) -> [Tune] { tunes.filter { picked.contains($0.id) } }
}

/// What taking songs away means in a list.
struct SongRemover {
    var title = "Remove"
    var symbol = "minus.circle"
    /// Asked first, when it can't be undone.
    var question: ((Int) -> String)?
    let act: ([Tune]) -> Void
    @MainActor func takes(_ songs: [Tune], after wait: Double = 0) { Dust.away(songs.map(\.id), after: wait) { withAnimation { act(songs) } } }
}

/// A row that can be picked. While that goes on, a tap does nothing else.
private struct Pickable: ViewModifier {
    let tune: Tune
    @Binding var picking: SongPicking

    func body(content: Content) -> some View {
        let isOn = picking.isOn, isPicked = picking.picked.contains(tune.id)
        HStack(spacing: 0) {
            if isOn {
                Image(systemName: isPicked ? "checkmark.circle.fill" : "circle").font(.title2).foregroundStyle(.white.opacity(isPicked ? 1 : 0.4))
                    .frame(width: 26).padding(.trailing, 12).opacity(tune.plays ? 1 : 0)
                    .transition(.move(edge: .leading).combined(with: .opacity)).accessibilityHidden(true)
            }
            content.allowsHitTesting(!isOn).accessibilityHidden(isOn)
        }
        .opacity(isOn && !tune.plays ? 0.38 : 1)
        .canCrumble(tune.id)
        .overlay {
            if isOn, tune.plays {
                Button { Feel.tick(); picking.toggle(tune) } label: { Color.clear.contentShape(Rectangle()) }
                    .buttonStyle(.plain)
                    .accessibilityLabel(tune.artist.map { tune.title + ", " + $0 } ?? tune.title)
                    .accessibilityAddTraits(isPicked ? .isSelected : []).accessibilityIdentifier("pick-" + tune.title)
            }
        }
    }
}

/// The page around the rows: "Select all" at the top and the buttons at the bottom, where the tabs and the small player make room.
private struct PicksSongs: ViewModifier {
    @Binding var picking: SongPicking
    let songs: [Tune]
    let folder: String
    let remover: SongRemover?
    @EnvironmentObject private var library: Library

    func body(content: Content) -> some View {
        content
            .safeAreaInset(edge: .bottom, spacing: 0) {
                if picking.isOn { PickingBar(picking: $picking, songs: songs, folder: folder, remover: remover).transition(.move(edge: .bottom).combined(with: .opacity)) }
            }
            .animation(Motion.swap, value: picking.isOn)
            .navigationBarBackButtonHidden(picking.isOn)
            .toolbar {
                if picking.isOn {
                    ToolbarItem(placement: .navigationBarLeading) { Button(picking.hasAll(songs) ? "Select none" : "Select all") { picking.toggleAll(songs) } }
                }
            }
            .toolbar(picking.isOn ? .hidden : .automatic, for: .tabBar)
            .onChange(of: picking.isOn) { library.isSelecting = $0 }
            .onAppear { library.isSelecting = picking.isOn }
            .onDisappear { if picking.isOn { library.isSelecting = false } }
    }
}

extension View {
    func pickable(_ tune: Tune, _ picking: Binding<SongPicking>) -> some View { modifier(Pickable(tune: tune, picking: picking)) }
    /// `folder`: where downloads go, which is the name of the list.
    func picksSongs(_ picking: Binding<SongPicking>, among songs: [Tune], folder: String, remover: SongRemover? = nil) -> some View {
        modifier(PicksSongs(picking: picking, songs: songs, folder: folder, remover: remover))
    }
}

/// What can be done with the picked songs.
private struct PickingBar: View {
    @Binding var picking: SongPicking
    let songs: [Tune]
    let folder: String
    let remover: SongRemover?
    @EnvironmentObject private var library: Library
    @ObservedObject private var store = MusicStore.shared
    @State private var asking = false

    var body: some View {
        let chosen = picking.chosen(songs)
        VStack(spacing: 4) {
            Text(chosen.isEmpty ? "Tap the songs you want" : summary(chosen)).font(.footnote.weight(.medium)).foregroundStyle(.white.opacity(0.7)).lineLimit(1)
                .accessibilityIdentifier("picked")
            HStack(spacing: 0) { buttons(chosen) }.disabled(chosen.isEmpty).opacity(chosen.isEmpty ? 0.4 : 1)
        }
        .foregroundStyle(.white)
        // Six buttons in a row leave no room for very large letters.
        .dynamicTypeSize(...DynamicTypeSize.xLarge)
        .padding(.horizontal, 6).padding(.top, 10).padding(.bottom, 6)
        .frame(maxWidth: 560)
        .glass(24, smoked: true)
        .shadow(color: .black.opacity(0.45), radius: 18, y: 8)
        .padding(.horizontal, 10).padding(.bottom, 6)
        .confirmationDialog(remover?.question?(chosen.count) ?? "", isPresented: $asking, titleVisibility: .visible) {
            Button(remover?.title ?? "Remove", role: .destructive) { finish { remover?.takes(chosen, after: 0.2) } }
        }
    }

    @ViewBuilder private func buttons(_ chosen: [Tune]) -> some View {
        button("Next", "text.line.first.and.arrowtriangle.forward", "Play next") { finish { Put.next(chosen) } }
        button("Queue", "text.append", "Add to queue") { finish { Put.last(chosen) } }
        button("Playlist", "music.note.list", "Add to playlist") { finish { library.filing = .init(tunes: chosen) } }
        Menu { KeepButtons(tunes: chosen, folder: folder, done: { picking.stop() }) } label: { face("Download", "arrow.down.circle") }
            .accessibilityLabel("Download").accessibilityIdentifier("picked-download")
        likeButton(chosen)
        if let remover {
            button(remover.title, remover.symbol, remover.title) { if remover.question == nil { finish { remover.takes(chosen) } } else { asking = true } }
        }
    }

    private func likeButton(_ chosen: [Tune]) -> some View {
        let liked = Set(store.all.liked.map(\.id)), all = !chosen.isEmpty && chosen.allSatisfy { liked.contains($0.id) }
        return button(all ? "Unlike" : "Like", all ? "heart.slash" : "heart", all ? "Remove from liked" : "Like") {
            finish {
                let word = chosen.count == 1 ? "“\(chosen[0].title)”" : "\(chosen.count) songs"
                if all { Player.shared.say("Unliked " + word, undo: store.unlike(Set(chosen.map(\.id)))) } else { store.like(all: chosen); Player.shared.say("Liked " + word) }
            }
        }
    }

    /// The bars come back first, because that's where it's said what happened.
    private func finish(_ act: () -> Void) { picking.stop(); act() }

    private func button(_ word: String, _ symbol: String, _ name: String, _ action: @escaping () -> Void) -> some View {
        Button { Feel.tap(); action() } label: { face(word, symbol) }
            .buttonStyle(PressedCard()).accessibilityLabel(name).accessibilityIdentifier("picked-" + word.lowercased())
    }

    private func face(_ word: String, _ symbol: String) -> some View {
        VStack(spacing: 5) {
            Image(systemName: symbol).font(.system(size: 19, weight: .medium)).frame(height: 24)
            Text(word).font(.caption2.weight(.medium)).lineLimit(1).minimumScaleFactor(0.7)
        }
        .frame(maxWidth: .infinity, minHeight: 52).contentShape(Rectangle())
    }
}

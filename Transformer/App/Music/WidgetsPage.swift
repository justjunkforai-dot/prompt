import SwiftUI
import WidgetKit

/// Shows what there is for the Home Screen, with the user's own music in it, and how it gets there.
struct WidgetsPage: View {
    var body: some View {
        ScrollView {
            if #available(iOS 18.0, *) { WidgetGallery() } else {
                Text("The widgets need iOS 18 or newer.").foregroundStyle(.secondary).frame(maxWidth: .infinity).padding(.top, 80)
            }
        }
        .background(Backdrop()).navigationTitle("Widgets").navigationBarTitleDisplayMode(.inline)
    }
}

@available(iOS 18.0, *)
private struct WidgetGallery: View {
    @ObservedObject private var feed = WidgetFeed.shared
    @State private var inUse: Int?
    @AppStorage(WidgetFeed.stepsKey) private var inSteps = false

    private static let areHere: Bool = {
        guard let folder = Bundle.main.builtInPlugInsURL, let inside = try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil) else { return false }
        return inside.contains { $0.pathExtension == "appex" }
    }()

    /// The user's own music, and samples where there's none yet.
    private var board: Board {
        var board = feed.board
        let sample = Board.sample
        if board.now == nil { (board.now, board.next) = (sample.now, sample.next) }
        if board.next.isEmpty { board.next = sample.next }
        if board.mixes.isEmpty { board.mixes = sample.mixes }
        if board.fresh.isEmpty { (board.fresh, board.unseen) = (sample.fresh, sample.unseen) }
        board.ready = sample.ready
        return board
    }

    var body: some View {
        let board = board
        VStack(alignment: .leading, spacing: 28) {
            if !Self.areHere {
                Text("This copy of the app was installed without its widgets. Install it again with app extensions left in, then they appear on the Home Screen.")
                    .font(.subheadline).padding(16).frame(maxWidth: .infinity, alignment: .leading).pane(18).accessibilityIdentifier("no-widgets")
            }
            steps
            shelf("Record player", "Your song as a record. It turns while the music plays, and the needle follows the song.") {
                card(170, 170, board.now?.song) { VinylFace(board: board, size: .small, isInApp: true) }
                card(364, 170, board.now?.song) { VinylFace(board: board, size: .medium, isInApp: true) }
                card(364, 382, board.now?.song) { VinylFace(board: board, size: .large, isInApp: true) }
            }
            Toggle(isOn: $inSteps) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Turn it in small steps").font(.subheadline.weight(.semibold))
                    Text("If the record stands still on your Home Screen while music plays, switch this on. Not every iOS lets a widget turn smoothly.").font(.footnote).foregroundStyle(.secondary)
                }
            }
            .padding(16).pane(18).accessibilityIdentifier("record-in-steps").onChange(of: inSteps) { Feel.tap(); feed.soon() }
            shelf("Now playing", "Play, skip and like without opening the app. The bar moves with the song.") {
                card(170, 170, board.now?.song) { NowFace(board: board, size: .small) }
                card(364, 170, board.now?.song) { NowFace(board: board, size: .medium) }
                card(364, 382, board.now?.song) { NowFace(board: board, size: .large) }
            }
            shelf("Made for you", "A tap plays the mix, and the app stays closed.") {
                card(170, 170, nil) { MixesFace(board: board, size: .small) }
                card(364, 170, nil) { MixesFace(board: board, size: .medium) }
                card(364, 382, nil) { MixesFace(board: board, size: .large) }
            }
            shelf("Just Out", "New songs of artists you like, by themselves.") {
                card(170, 170, board.fresh.first) { FreshFace(board: board, size: .small) }
                card(364, 170, board.fresh.first) { FreshFace(board: board, size: .medium) }
                card(364, 382, board.fresh.first) { FreshFace(board: board, size: .large) }
            }
            shelf("Quick buttons", "Choose your own: hold the widget, then “Edit Widget”.") {
                card(170, 170, nil) { QuickFace(board: board, size: .small) }
                card(364, 170, nil) { QuickFace(board: board, size: .medium) }
            }
            state
        }
        .padding(.horizontal, 20).padding(.vertical, 16)
        .task { inUse = try? await WidgetCenter.shared.currentConfigurations().count }
    }

    private var steps: some View {
        VStack(alignment: .leading, spacing: 14) {
            step("iphone.gen3", "Home Screen", "Hold an empty spot, tap “Edit”, then “Add Widget”, and search for Transformer.")
            step("lock.fill", "Lock Screen", "Hold the Lock Screen, tap “Customize”, then the row under the clock.")
            step("switch.2", "Control Center", "Hold an empty spot, tap “Add a Control”, and search for Transformer. These also go on the Action button.")
        }
        .padding(16).frame(maxWidth: .infinity, alignment: .leading).pane(18)
    }
    private func step(_ symbol: String, _ title: String, _ text: String) -> some View {
        HStack(alignment: .top, spacing: 12) {
            Image(systemName: symbol).font(.body.weight(.semibold)).foregroundStyle(Theme.silver).frame(width: 26)
            VStack(alignment: .leading, spacing: 2) { Text(title).font(.subheadline.weight(.semibold)); Text(text).font(.footnote).foregroundStyle(.secondary) }
        }
        .accessibilityElement(children: .combine)
    }

    private func shelf(_ title: String, _ text: String, @ViewBuilder _ cards: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title).font(.title3.weight(.bold))
            Text(text).font(.footnote).foregroundStyle(.secondary)
            ScrollView(.horizontal, showsIndicators: false) { HStack(alignment: .top, spacing: 14) { cards() }.padding(.horizontal, 20).padding(.vertical, 10) }.padding(.horizontal, -20)
        }
    }

    /// As large as on the Home Screen. Only a picture: its buttons work there, not here.
    private func card(_ width: CGFloat, _ height: CGFloat, _ song: Board.Song?, @ViewBuilder _ face: () -> some View) -> some View {
        let shape = RoundedRectangle(cornerRadius: 26, style: .continuous)
        return face().frame(width: width, height: height).background { FaceBackground(song: song, isAlive: song != nil && song?.id == board.now?.song.id && board.now?.isMoving == true) }.clipShape(shape)
            .overlay { shape.strokeBorder(Theme.edge, lineWidth: 0.7) }.shadow(color: .black.opacity(0.35), radius: 12, y: 6)
            .allowsHitTesting(false).accessibilityHidden(true)
    }

    private var state: some View {
        let count = inUse ?? 0, way = Mailbox.folder == nil ? "The app hands them their pictures directly." : "They share a folder with the app."
        return Text((count == 0 ? "No widgets are in use yet. " : count == 1 ? "One widget is in use. " : "\(count) widgets are in use. ") + way)
            .font(.footnote).foregroundStyle(.secondary).accessibilityIdentifier("widgets-state")
    }
}

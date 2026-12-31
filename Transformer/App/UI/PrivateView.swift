import SwiftUI

/// What a place in the Files tab shows.
struct PlaceView: View {
    let url: URL

    var body: some View {
        if Vault.holds(url) { PrivateGate { inner } } else if url == Trash.shared.home { TrashView() } else { inner }
    }
    @ViewBuilder private var inner: some View {
        if FileKind.quick(url) == .folder { FolderView(folder: url) } else { PreviewView(url: url) }
    }
}

/// Only the owner of the phone gets past this.
private struct PrivateGate<Content: View>: View {
    @ViewBuilder let content: Content
    @ObservedObject private var vault = Vault.shared
    @State private var isAsking = false
    @State private var problem = ""

    var body: some View {
        if vault.isOpen { content.modifier(Covered(isPrivate: true)) } else { closed }
    }

    private var closed: some View {
        VStack(spacing: 14) {
            Image(systemName: "lock.fill").font(.system(size: 40, weight: .light)).foregroundStyle(Theme.silver)
                .frame(width: 112, height: 112).glass(32).padding(.bottom, 12)
            Text("Only for you").font(.title2.weight(.semibold))
            Text(problem.isEmpty ? "Files in here can't be seen by other apps, and it closes when you leave the app." : problem)
                .font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
            Button { ask() } label: { Text("Open").frame(maxWidth: 220) }
                .buttonStyle(SilverButton()).disabled(isAsking).padding(.top, 14).accessibilityIdentifier("open-private")
        }
        .padding(32).frame(maxWidth: 480).frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Backdrop())
        .navigationTitle("Private").navigationBarTitleDisplayMode(.inline)
        .task { ask() }
    }

    private func ask() {
        guard !isAsking, !vault.isOpen else { return }
        isAsking = true
        Task {
            problem = await vault.open() ?? ""
            isAsking = false
        }
    }
}

/// Lies over something private while the app isn't in front, because iOS takes a picture of it for its list of open apps.
struct Covered: ViewModifier {
    let isPrivate: Bool
    @ObservedObject private var vault = Vault.shared

    func body(content: Content) -> some View {
        content.overlay {
            if isPrivate, vault.isCovered {
                ZStack {
                    Backdrop()
                    Image(systemName: "lock.fill").font(.system(size: 40, weight: .light)).foregroundStyle(Theme.silver)
                }
            }
        }
    }
}

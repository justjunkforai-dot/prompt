import SwiftUI

/// Picks a folder to move files into.
struct MoveView: View {
    let urls: [URL]
    @EnvironmentObject private var library: Library
    @Environment(\.dismiss) private var dismiss
    @State private var folders: [(url: URL, depth: Int)] = []

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 8) {
                    ForEach(folders, id: \.url) { folder in
                        Button {
                            library.move(urls, to: folder.url)
                            dismiss()
                        } label: {
                            HStack(spacing: 12) {
                                Image(systemName: folder.depth > 0 ? "folder.fill" : folder.url == Vault.home ? "lock.fill" : "tray.full.fill").foregroundStyle(Theme.silver)
                                Text(folder.depth > 0 ? folder.url.lastPathComponent : folder.url == Vault.home ? "Private" : "Transformer (top level)")
                                Spacer(minLength: 0)
                            }
                            .padding(.leading, CGFloat(folder.depth) * 18).padding(.horizontal, 16).frame(minHeight: 54)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(TileButton())
                        .accessibilityIdentifier("to " + folder.url.lastPathComponent)
                    }
                    if !urls.contains(where: Vault.holds) {
                        Button {
                            library.move(urls, to: Vault.home)
                            dismiss()
                        } label: {
                            HStack(spacing: 12) {
                                Image(systemName: "lock.fill").foregroundStyle(Theme.silver)
                                Text("Private")
                                Spacer(minLength: 0)
                            }
                            .padding(.horizontal, 16).frame(minHeight: 54).contentShape(Rectangle())
                        }
                        .buttonStyle(TileButton()).padding(.top, 10).accessibilityIdentifier("to Private folder")
                    }
                    if folders.count == 1 {
                        Text("Make folders with ••• → New folder.").font(.footnote).foregroundStyle(.secondary).padding(.top, 12)
                    }
                }
                .padding(20)
            }
            .background(Backdrop())
            .navigationTitle(urls.count == 1 ? "Move “\(urls[0].lastPathComponent)”" : "Move \(urls.count) items")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
        }
        .onAppear {
            let own = Set(urls.map(\.standardizedFileURL.path))
            // From within Private it's also possible to stay there.
            folders = (urls.contains(where: Vault.holds) ? Self.list(below: Vault.home, excluding: own) : []) + Self.list(below: Paths.documents, excluding: own)
        }
    }

    /// Every folder, in tree order. A folder can't be moved into itself.
    private static func list(below folder: URL, depth: Int = 0, excluding: Set<String>) -> [(url: URL, depth: Int)] {
        if excluding.contains(folder.standardizedFileURL.path) { return [] }
        let children = FileItem.list(folder).filter { $0.kind == .folder }.map(\.url)
            .sorted { $0.lastPathComponent.localizedStandardCompare($1.lastPathComponent) == .orderedAscending }
        return [(folder, depth)] + children.flatMap { list(below: $0, depth: depth + 1, excluding: excluding) }
    }
}

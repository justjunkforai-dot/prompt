import SwiftUI

/// What was deleted in the last 30 days, to get it back or to let it go.
struct TrashView: View {
    @EnvironmentObject private var library: Library
    @State private var items: [Trash.Item] = []
    @State private var gone: [Trash.Item] = []

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 8) {
                Text("Everything here is deleted for good 30 days after you deleted it.").font(.footnote).foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity, alignment: .leading).padding(.bottom, 6)
                ForEach(items) { item in row(item) }
            }
            .padding(16).frame(maxWidth: 700).frame(maxWidth: .infinity)
        }
        .overlay {
            if items.isEmpty { Text("There's nothing in here.").foregroundStyle(.secondary) }
        }
        .background(Backdrop())
        .navigationTitle("Recently deleted").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .navigationBarTrailing) { Button("Empty") { gone = items }.disabled(items.isEmpty) }
        }
        .task(id: library.version) { reload() }
        .confirmationDialog(gone.count == 1 ? "Delete “\(gone[0].name)” for good?" : "Delete all \(gone.count) items for good?",
                            isPresented: .init(get: { !gone.isEmpty }, set: { if !$0 { gone = [] } }), titleVisibility: .visible) {
            Button("Delete for good", role: .destructive) { [gone] in Dust.away(gone.map(\.id), after: 0.2) { library.empty(gone) } }
        } message: { Text("This can't be undone.") }
    }

    private func row(_ item: Trash.Item) -> some View {
        HStack(spacing: 14) {
            Thumbnail(item: FileItem(Trash.shared.file(item))).frame(width: 46, height: 46)
            VStack(alignment: .leading, spacing: 3) {
                Text(item.name).lineLimit(2).truncationMode(.middle)
                Text(detail(item)).font(.footnote).foregroundStyle(.secondary)
            }
            Spacer(minLength: 0)
            Button { library.restore([item]) } label: { Text("Restore").font(.subheadline.weight(.semibold)).frame(minHeight: 44).contentShape(Rectangle()) }
                .buttonStyle(.plain).accessibilityIdentifier("restore " + item.name)
            Menu {
                Button { library.restore([item]) } label: { Label("Restore", systemImage: "arrow.uturn.backward") }
                Button(role: .destructive) { gone = [item] } label: { Label("Delete now", systemImage: "trash") }
            } label: { Image(systemName: "ellipsis").frame(width: 34, height: 44).contentShape(Rectangle()) }
                .accessibilityLabel("More for \(item.name)")
        }
        .padding(.horizontal, 14).padding(.vertical, 10).pane(18).canCrumble(item.id)
    }

    private func detail(_ item: Trash.Item) -> String {
        let days = Trash.left(item), place = item.folder.isEmpty ? "" : " · from “\(item.folder)”"
        return (days == 1 ? "1 day left" : days == 0 ? "Last day" : "\(days) days left") + place
    }

    private func reload() { items = Trash.shared.items() }
}

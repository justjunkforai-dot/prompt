import SwiftUI

/// Everything about one file. Every line can be copied.
struct InfoView: View {
    let url: URL
    @Environment(\.dismiss) private var dismiss
    @State private var facts: [FileFacts.Fact] = []
    @State private var copied: String?
    @State private var hash: String?
    @State private var isHashing = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 8) {
                    if facts.isEmpty { ProgressView().padding(.top, 60) }
                    ForEach(facts) { fact in line(fact) }
                    if !facts.isEmpty { fingerprint }
                    if !facts.isEmpty { Text("Tap a line to copy it.").font(.footnote).foregroundStyle(.secondary).padding(.top, 8) }
                }
                .padding(20).frame(maxWidth: 700).frame(maxWidth: .infinity)
            }
            .background(Backdrop())
            .navigationTitle("Info").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
        }
        .task { facts = await Task.detached { [url] in FileFacts.read(url) }.value }
        // Runs as long as this is open, and stops with it.
        .task(id: isHashing) {
            guard isHashing else { return }
            let work = Task.detached(priority: .userInitiated) { [url] in try FileFacts.sha256(url) }
            do { hash = try await work.valueCancellingInner() } catch { if !Task.isCancelled { hash = error.localizedDescription } }
            isHashing = false
        }
    }

    private func line(_ fact: FileFacts.Fact) -> some View {
        Button { copy(fact) } label: {
            HStack(alignment: .firstTextBaseline, spacing: 12) {
                Text(fact.name).font(.subheadline).foregroundStyle(.secondary)
                Spacer(minLength: 12)
                Text(copied == fact.name ? "Copied" : fact.value).font(fact.name == "SHA-256" ? Font.footnote.monospaced() : Font.subheadline).multilineTextAlignment(.trailing)
            }
            .padding(.horizontal, 16).padding(.vertical, 13).contentShape(Rectangle())
        }
        .buttonStyle(TileButton())
        .accessibilityIdentifier("info " + fact.name)
    }

    @ViewBuilder private var fingerprint: some View {
        if let hash { line(.init(name: "SHA-256", value: hash)) } else if FileKind.quick(url) != .folder {
            Button { isHashing = true } label: {
                HStack {
                    Text("Work out the SHA-256").font(.subheadline)
                    Spacer()
                    if isHashing { ProgressView() } else { Image(systemName: "number").foregroundStyle(.secondary) }
                }
                .padding(.horizontal, 16).frame(minHeight: 46).contentShape(Rectangle())
            }
            .buttonStyle(TileButton()).disabled(isHashing).accessibilityIdentifier("info-hash")
        }
    }

    private func copy(_ fact: FileFacts.Fact) {
        UIPasteboard.general.string = fact.value
        copied = fact.name
        Task {
            try? await Task.sleep(nanoseconds: 1_200_000_000)
            if copied == fact.name { copied = nil }
        }
    }
}

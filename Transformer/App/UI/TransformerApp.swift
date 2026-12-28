import SwiftUI

@main
struct TransformerApp: App {
    @StateObject private var library = Library()

    init() {
        Paths.cleanTemporary()
        #if DEBUG
        Samples.prepareIfAsked()
        #endif
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(library)
                .tint(.white)
                .preferredColorScheme(.dark)
                .onOpenURL { library.add([$0], thenOpen: true) }
        }
    }
}

struct RootView: View {
    @EnvironmentObject private var library: Library
    @State private var password = ""
    /// Alerts can't open on top of a sheet, so they wait for it to close.
    private var sheetOpen: Bool { library.converting != nil || library.moving != nil }

    var body: some View {
        NavigationStack(path: $library.path) {
            FolderView(folder: Paths.documents)
                .navigationDestination(for: URL.self) { url in
                    if FileKind.quick(url) == .folder { FolderView(folder: url) } else { PreviewView(url: url) }
                }
        }
        .safeAreaInset(edge: .bottom) { ActivityBar() }
        .sheet(item: $library.converting) { ConvertView(urls: $0.urls) }
        .sheet(item: $library.moving) { MoveView(urls: $0.urls) }
        .alert("Something went wrong", isPresented: .init(get: { library.failure != nil && !sheetOpen }, set: { if !$0 { library.failure = nil } })) {
            Button("OK", role: .cancel) {}
        } message: { Text(library.failure ?? "") }
        .alert("Partly rescued", isPresented: .init(get: { library.note != nil && !sheetOpen }, set: { if !$0 { library.note = nil } })) {
            Button("OK", role: .cancel) {}
        } message: { Text(library.note ?? "") }
        .alert("Password needed", isPresented: .init(get: { library.passwordRequest != nil && !sheetOpen }, set: { if !$0 { library.passwordAnswered() } })) {
            SecureField("Password", text: $password)
            Button("Open") { [request = library.passwordRequest] in request?.retry(password); password = "" }
            Button("Cancel", role: .cancel) { password = "" }
        } message: { Text(library.passwordRequest.map { ($0.wasWrong ? "That password didn't work. " : "") + "“\($0.name)” is locked." } ?? "") }
    }
}

/// Progress of the running job, then a pointer to what it produced.
struct ActivityBar: View {
    @EnvironmentObject private var library: Library

    var body: some View {
        Group {
            if let job = library.jobs.first {
                HStack(spacing: 12) {
                    VStack(alignment: .leading, spacing: 6) {
                        Text(job.title).font(.subheadline.weight(.medium)).foregroundStyle(.white).lineLimit(1)
                        if library.progress > 0 { ProgressView(value: library.progress) } else { ProgressView().progressViewStyle(.linear) }
                    }
                    if library.jobs.count > 1 { Text("+\(library.jobs.count - 1)").font(.footnote.monospacedDigit()).foregroundStyle(.secondary) }
                    Button("Cancel") { library.cancel() }.font(.subheadline)
                }
            } else if let result = library.result {
                HStack(spacing: 12) {
                    Image(systemName: "checkmark.circle.fill").foregroundStyle(Theme.silver)
                    Text(result.lastPathComponent).font(.subheadline.weight(.medium)).foregroundStyle(.white).lineLimit(1).truncationMode(.middle)
                    Spacer(minLength: 0)
                    ShareLink(item: result) { Image(systemName: "square.and.arrow.up") }.accessibilityLabel("Share")
                    Button("Open") { library.open(result) }.font(.subheadline.weight(.semibold))
                    Button { library.result = nil } label: { Image(systemName: "xmark") }.foregroundStyle(.secondary).accessibilityLabel("Dismiss")
                }
            }
        }
        .padding(.horizontal, 16).padding(.vertical, 12)
        .frame(maxWidth: 560)
        .glass(24, smoked: true)
        .shadow(color: .black.opacity(0.45), radius: 18, y: 8)
        .padding(.horizontal, 12).padding(.bottom, 6)
        .opacity(library.jobs.isEmpty && library.result == nil ? 0 : 1)
        .animation(.easeInOut(duration: 0.25), value: library.result)
        .animation(.easeInOut(duration: 0.25), value: library.jobs.count)
    }
}

import SwiftUI

@main
struct TransformerApp: App {
    @StateObject private var library = Library()
    @UIApplicationDelegateAdaptor(Porter.self) private var porter

    init() {
        Paths.cleanTemporary()
        #if DEBUG
        Samples.prepareIfAsked()
        // Unit tests live in this app, too, and count what it does.
        guard NSClassFromString("XCTestCase") == nil else { return }
        #endif
        WidgetFeed.shared.start()
        Task.detached(priority: .background) { Trash.shared.clean() }
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(library)
                .tint(.white)
                .toggleStyle(SilverSwitch())
                .preferredColorScheme(.dark)
                .onOpenURL { url in
                    // transformer:https://… lets a Shortcut or another app hand over a link
                    if url.scheme == "transformer" { Doors.shared.open(String(url.absoluteString.dropFirst("transformer:".count))) }
                    else {
                        // The big player would hide where it goes.
                        Player.shared.isOpen = false
                        if Transfer.isExport(url) { library.tab = .music; library.music = [.transfer]; Transfer.shared.read(files: [url]) }
                        // It's here already, picked in the Files app.
                        else if Paths.isOurs(url), !Paths.isInOurInbox(url) { library.open(url) }
                        else { library.add([url], thenOpen: true) }
                    }
                }
        }
        .backgroundTask(.appRefresh(Fresh.task)) { await Fresh.shared.wake() }
    }
}

struct RootView: View {
    @EnvironmentObject private var library: Library
    @ObservedObject private var player = Player.shared
    @ObservedObject private var sheets = Sheets.shared
    @Environment(\.verticalSizeClass) private var tall
    @State private var password = ""
    @State private var isTyping = false
    /// Alerts can't open on top of a sheet, so they wait for it to close.
    private var sheetOpen: Bool { !sheets.open.isEmpty || library.converting != nil || library.moving != nil || library.linking != nil || library.filing != nil || library.informing != nil || library.tool != nil || library.details != nil }
    var body: some View {
        ZStack {
            // Behind the big player nothing can be reached.
            tabs.accessibilityHidden(player.isOpen).modifier(HiddenBehindPlayer())
            PlayerCard()
            SkyLayer().ignoresSafeArea().allowsHitTesting(false).accessibilityHidden(true)
            OpeningLayer()
        }
        .onReceive(Doors.shared.$way) { way in if let way { DispatchQueue.main.async { Doors.shared.enter(way, library) } } }
        .background { FrameWatch() }
        .overlay(alignment: .top) { FrameMeter() }
        .onAppear { Offline.shared.library = library; Offline.shared.sync() }
        // New songs, and what was added in other apps since, come in by themselves.
        .task { try? await Task.sleep(nanoseconds: 6_000_000_000); await catchUp() }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.willEnterForegroundNotification)) { _ in Task { await catchUp() } }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.didEnterBackgroundNotification)) { _ in Fresh.plan(); library.leavePrivate() }
        .modifier(PlayerSheets(active: true))
        .sheet(item: $library.converting) { ConvertView(urls: $0.urls).asSheet().modifier(Covered(isPrivate: $0.isPrivate)) }
        .sheet(item: $library.moving) { MoveView(urls: $0.urls).asSheet().modifier(Covered(isPrivate: $0.isPrivate)) }
        .sheet(item: $library.informing) { InfoView(url: $0.urls[0]).asSheet().modifier(Covered(isPrivate: $0.isPrivate)) }
        .fullScreenCover(item: $library.tool) { ToolView(tool: $0) }
        .sheet(item: $library.linking) { LinkView(address: $0.address).asSheet() }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)) { _ in isTyping = sheets.open.isEmpty }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in isTyping = false }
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

    private func catchUp() async {
        await Transfer.shared.sync()
        await Fresh.shared.check()
    }

    private var tabs: some View {
        TabView(selection: $library.tab) {
            WithBars { MusicView() } bars: { if !library.isSelecting { bars } }
                .tabItem { Label("Music", systemImage: "music.note") }.tag(Library.Tab.music)
            WithBars {
                NavigationStack(path: $library.path) {
                    FolderView(folder: Paths.documents).endsAboveBars()
                        .navigationDestination(for: URL.self) { url in
                            PlaceView(url: url).endsAboveBars()
                        }
                }
            } bars: {
                // They don't know about the stack's own buttons at the bottom and would cover them.
                if !library.isSelecting { bars }
            }
            .tabItem { Label("Files", systemImage: "folder.fill") }.tag(Library.Tab.files)
        }
    }
}

private extension RootView {
    /// They'd ride on the keyboard, where the room is needed for what's found. Lying down there's no room at all.
    var bars: some View {
        VStack(spacing: 6) {
            if !isTyping { ActivityBar() }
            if !isTyping || tall != .compact { MiniPlayer() }
        }
    }
}

/// A tab, with the bars floating over its end. Every screen in it leaves room for them with `endsAboveBars`:
/// since iOS 27 a NavigationStack doesn't tell its screens about room that's taken outside of it.
private struct WithBars<Content: View, Bars: View>: View {
    @ViewBuilder let content: Content
    @ViewBuilder let bars: Bars
    @State private var height: CGFloat = 0

    var body: some View {
        ZStack(alignment: .bottom) {
            content.environment(\.barsHeight, height)
            VStack(spacing: 0) { bars }
                .background { GeometryReader { box in Color.clear.onAppear { height = box.size.height }.onChange(of: box.size.height) { height = $0 } } }
        }
    }
}

private struct BarsHeight: EnvironmentKey { static let defaultValue: CGFloat = 0 }
private extension EnvironmentValues { var barsHeight: CGFloat { get { self[BarsHeight.self] } set { self[BarsHeight.self] = newValue } } }

private struct EndsAboveBars: ViewModifier {
    @Environment(\.barsHeight) private var height
    func body(content: Content) -> some View {
        content.safeAreaInset(edge: .bottom, spacing: 0) { Color.clear.frame(height: height).allowsHitTesting(false).accessibilityHidden(true) }
    }
}

extension View {
    /// For every screen inside a tab: its last line comes out above the small player.
    func endsAboveBars() -> some View { modifier(EndsAboveBars()) }
}

/// Progress of what's running (a conversion and a download can run side by side), then a pointer to the result.
struct ActivityBar: View {
    @EnvironmentObject private var library: Library
    @ObservedObject private var vault = Vault.shared

    var body: some View {
        VStack(spacing: 8) {
            ForEach(library.active) { job in
                HStack(spacing: 12) {
                    VStack(alignment: .leading, spacing: 6) {
                        Text(job.isPrivate && !vault.isOpen ? "Working on a private file" : job.title).font(.subheadline.weight(.medium)).foregroundStyle(.white).lineLimit(1).truncationMode(.middle)
                        if job.progress > 0 { ProgressView(value: job.progress) } else { ProgressView().progressViewStyle(.linear) }
                        if !job.detail.isEmpty { Text(job.detail).font(.caption.monospacedDigit()).foregroundStyle(.white.opacity(0.65)).lineLimit(1) }
                    }
                    let waiting = library.jobs.filter { $0.lane == job.lane }.count - 1
                    if waiting > 0 { Text("+\(waiting)").font(.footnote.monospacedDigit()).foregroundStyle(.white.opacity(0.65)) }
                    Button("Cancel") { library.cancel(job) }.font(.subheadline)
                }
                .bar()
            }
            if library.active.isEmpty, let result = library.result {
                HStack(spacing: 12) {
                    Image(systemName: "checkmark.circle.fill").foregroundStyle(Theme.silver)
                    Text(result.lastPathComponent).font(.subheadline.weight(.medium)).foregroundStyle(.white).lineLimit(1).truncationMode(.middle)
                    Spacer(minLength: 0)
                    ShareLink(item: result) { Image(systemName: "square.and.arrow.up") }.accessibilityLabel("Share")
                    Button("Open") { library.open(result) }.font(.subheadline.weight(.semibold))
                    Button { library.result = nil } label: { Image(systemName: "xmark") }.foregroundStyle(.white.opacity(0.6)).accessibilityLabel("Dismiss")
                }
                .bar()
            }
        }
        .padding(.bottom, library.active.isEmpty && library.result == nil ? 0 : 6)
        .animation(.easeInOut(duration: 0.25), value: library.result)
        .animation(.easeInOut(duration: 0.25), value: library.jobs.count)
    }
}

private extension View {
    func bar() -> some View {
        padding(.horizontal, 16).padding(.vertical, 12)
            .frame(maxWidth: 560)
            .glass(24, smoked: true)
            .shadow(color: .black.opacity(0.45), radius: 18, y: 8)
            .padding(.horizontal, 12)
    }
}

import SwiftUI
import UniformTypeIdentifiers
import WebKit

/// Paste a link, see what's there, pick what to download.
struct LinkView: View {
    @State var address: String
    @EnvironmentObject private var library: Library
    @Environment(\.dismiss) private var dismiss
    @FocusState private var typing: Bool

    private enum Stage { case asking, looking, found(Downloader.Found), problem(Downloader.Problem) }
    @State private var stage = Stage.asking
    @State private var status = ""
    @State private var search: Task<Void, Never>?
    @State private var browsing: Page?
    @State private var parts: [Downloader.Choice] = []
    @State private var message: String?
    @State private var updating = false

    struct Page: Identifiable { let id = UUID(); let url: URL }

    var body: some View {
        NavigationStack(path: $parts) {
            ScrollView {
                VStack(alignment: .leading, spacing: 22) {
                    field
                    switch stage {
                    case .asking: help
                    case .looking: waiting
                    case .found(let found): FoundView(found: found, open: browse, done: { dismiss() })
                    case .problem(let problem): trouble(problem)
                    }
                }
                .padding(20).frame(maxWidth: 700).frame(maxWidth: .infinity)
            }
            .scrollDismissesKeyboard(.interactively)
            .background(Backdrop())
            .navigationTitle("Download").navigationBarTitleDisplayMode(.inline)
            .navigationDestination(for: Downloader.Choice.self) { part in
                if case .found(let found) = stage { PartView(found: found, part: part, done: { dismiss() }) }
            }
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } }
                ToolbarItemGroup(placement: .primaryAction) {
                    Button { browse(address) } label: { Image(systemName: "globe") }.accessibilityLabel("Open the browser")
                    Menu {
                        Button { update() } label: { Label("Update the downloader", systemImage: "arrow.triangle.2.circlepath") }
                        if Downloader.hasUpdates { Button { Downloader.forgetUpdates(); message = "Close Transformer completely and open it again to use the version it came with." } label: { Label("Undo updates", systemImage: "arrow.uturn.backward") } }
                        Button(role: .destructive) { Task { await Browser.signOutEverywhere(); message = "You're signed out of every site." } } label: { Label("Sign out of all sites", systemImage: "person.crop.circle.badge.xmark") }
                    } label: { Image(systemName: "ellipsis.circle") }.accessibilityLabel("More")
                }
            }
        }
        .onAppear { if address.isEmpty { typing = true } else { look() } }
        .onDisappear { search?.cancel() }
        .fullScreenCover(item: $browsing) { page in
            BrowserView(start: page.url) { url, media, title in
                browsing = nil
                address = url
                look(media: media, title: title)
            }
        }
        .alert("Downloader", isPresented: .init(get: { message != nil }, set: { if !$0 { message = nil } })) { Button("OK", role: .cancel) {} } message: { Text(message ?? "") }
        .overlay { if updating { ProgressView("Updating…").padding(28).glass(24, smoked: true) } }
    }

    private var field: some View {
        VStack(spacing: 12) {
            HStack(spacing: 10) {
                Image(systemName: "link").foregroundStyle(.secondary)
                TextField("Paste a link", text: $address)
                    .focused($typing).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                    .submitLabel(.go).onSubmit { look() }.accessibilityIdentifier("link")
                if !address.isEmpty { Button { address = ""; stage = .asking; search?.cancel(); typing = true } label: { Image(systemName: "xmark.circle.fill") }.foregroundStyle(.secondary).accessibilityLabel("Clear") }
            }
            .padding(.horizontal, 16).frame(minHeight: 54).glass(20)
            HStack(spacing: 12) {
                // Apple's own paste button: no "allow paste?" question.
                PasteButton(supportedContentTypes: [.url, .plainText]) { items in paste(items) }
                    .buttonBorderShape(.capsule).controlSize(.large).tint(Color(white: 0.25))
                Button { look() } label: { Text("Find").frame(maxWidth: .infinity) }.buttonStyle(SilverButton())
                    .disabled(address.trimmingCharacters(in: .whitespaces).isEmpty)
            }
        }
    }

    private var help: some View {
        VStack(alignment: .leading, spacing: 14) {
            row("play.rectangle", "Videos and music", "YouTube, TikTok, X, Vimeo, SoundCloud and over a thousand more sites")
            row("person.crop.square", "Profiles", "Instagram, TikTok, X and others: the profile picture, or every post")
            row("photo.on.rectangle.angled", "Pictures and albums", "All of them at once, in full size")
            row("doc", "Any file", "PDFs, zips, apps… anything with a link")
            row("globe", "Anything you can open", "Use the browser here to sign in, then tap Download")
        }
        .frame(maxWidth: .infinity, alignment: .leading).padding(18).pane(22)
    }

    private func row(_ symbol: String, _ title: String, _ detail: String) -> some View {
        HStack(alignment: .top, spacing: 14) {
            Image(systemName: symbol).font(.title3).foregroundStyle(Theme.silver).frame(width: 30)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.subheadline.weight(.semibold))
                Text(detail).font(.footnote).foregroundStyle(.secondary)
            }
        }
        .accessibilityElement(children: .combine)
    }

    private var waiting: some View {
        VStack(spacing: 14) {
            ProgressView()
            Text(status.isEmpty ? "Starting…" : status).font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
            Button("Stop") { search?.cancel(); stage = .asking }.font(.subheadline)
        }
        .frame(maxWidth: .infinity).padding(.vertical, 36)
    }

    private func trouble(_ problem: Downloader.Problem) -> some View {
        VStack(spacing: 16) {
            Image(systemName: "exclamationmark.triangle").font(.title).foregroundStyle(Theme.silver)
            Text(problem.message).font(.subheadline).multilineTextAlignment(.center)
            if problem.browser { Button { browse(address) } label: { Label("Open in the browser", systemImage: "globe").frame(maxWidth: .infinity) }.buttonStyle(SilverButton()) }
            Button { look() } label: { Text("Try again").frame(maxWidth: .infinity) }.buttonStyle(GlassButton())
        }
        .padding(20).frame(maxWidth: .infinity).pane(22)
    }

    private func paste(_ items: [NSItemProvider]) {
        guard let item = items.first else { return }
        let take: @Sendable (String?) -> Void = { text in Task { @MainActor in if let text { address = text; look() } } }
        if item.canLoadObject(ofClass: URL.self) { _ = item.loadObject(ofClass: URL.self) { url, _ in take(url?.absoluteString) } }
        else { _ = item.loadObject(ofClass: String.self) { text, _ in take(text) } }
    }

    private func look(media: [String] = [], title: String? = nil) {
        let link = address
        guard !link.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        typing = false
        parts = []
        status = ""
        stage = .looking
        Downloader.progress.set(0) { _, text in status = text }
        search?.cancel()
        search = Task {
            do {
                let found = try await Downloader.look(link, media: media, title: title)
                if !Task.isCancelled { address = found.url; stage = .found(found) }
            } catch is CancellationError {
            } catch { if !Task.isCancelled { stage = .problem(error as? Downloader.Problem ?? .init(message: error.localizedDescription)) } }
        }
    }

    private func browse(_ address: String) {
        let text = address.trimmingCharacters(in: .whitespacesAndNewlines)
        let link = text.isEmpty ? "https://duckduckgo.com" : text.contains("://") ? text : "https://" + text
        if let url = URL(string: link) { browsing = Page(url: url) }
    }

    private func update() {
        updating = true
        Task {
            defer { updating = false }
            do { message = try await Downloader.update() } catch { message = error.localizedDescription }
        }
    }
}

/// What a link led to.
struct FoundView: View {
    let found: Downloader.Found
    let open: (String) -> Void
    let done: () -> Void
    @EnvironmentObject private var library: Library
    @State private var picked = Set<String>()

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            header
            if let warning = found.warning { Text(warning).font(.footnote).foregroundStyle(.secondary) }
            switch found.mode {
            case "one": qualities
            case "profile": profile
            default: collection
            }
        }
        .onAppear { if found.mode == "many", found.everything == nil { picked = Set(found.choices.map(\.id)) } }
    }

    private var header: some View {
        HStack(spacing: 14) {
            if let thumbnail = found.thumbnail.flatMap(URL.init) {
                AsyncImage(url: thumbnail) { $0.resizable().scaledToFill() } placeholder: { Color.white.opacity(0.06) }
                    .frame(width: 104, height: 68).clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous)).accessibilityHidden(true)
            }
            VStack(alignment: .leading, spacing: 4) {
                Text(found.title).font(.headline).lineLimit(3)
                Text([found.site, found.detail ?? ""].filter { !$0.isEmpty }.joined(separator: " · ")).font(.footnote).foregroundStyle(.secondary).lineLimit(2)
            }
        }
    }

    private func start(_ ids: [String], _ name: String) { library.download(found, ids, named: name); done() }

    // One video: pick how good.
    private var qualities: some View {
        VStack(spacing: 8) {
            ForEach(found.choices) { choice in
                Button { start([choice.id], found.title) } label: {
                    HStack(spacing: 14) {
                        Image(systemName: Self.symbol(choice.kind)).foregroundStyle(Theme.silver).frame(width: 26)
                        VStack(alignment: .leading, spacing: 2) {
                            HStack(spacing: 8) {
                                Text(choice.label).font(.body.weight(.semibold)).lineLimit(1).truncationMode(.middle)
                                if choice.recommended == true, found.choices.count > 1 {
                                    Text("Best for iPhone").font(.caption2.weight(.semibold)).foregroundStyle(.black).padding(.horizontal, 8).padding(.vertical, 3).background(Theme.silver, in: Capsule())
                                }
                            }
                            if let detail = choice.detail, !detail.isEmpty { Text(detail).font(.footnote).foregroundStyle(.secondary) }
                        }
                        Spacer(minLength: 0)
                        if let size = choice.size, size > 0 { Text(ByteCountFormatter.string(fromByteCount: size, countStyle: .file)).font(.footnote.monospacedDigit()).foregroundStyle(.secondary) }
                        Image(systemName: "arrow.down.circle").foregroundStyle(.secondary).accessibilityHidden(true)
                    }
                    .padding(.horizontal, 16).frame(minHeight: 60).contentShape(Rectangle())
                }
                .buttonStyle(TileButton()).accessibilityIdentifier("choice-" + choice.id)
            }
        }
    }

    // Many things: pick any.
    private var collection: some View {
        VStack(alignment: .leading, spacing: 14) {
            Button { start(found.choices.map(\.id).filter(picked.contains), found.title) } label: {
                Text(picked.isEmpty ? "Pick something below" : picked.count == 1 ? "Download 1" : "Download \(picked.count)").frame(maxWidth: .infinity)
            }
            .buttonStyle(SilverButton()).disabled(picked.isEmpty)
            if let everything = found.everything {
                NavigationLink(value: Downloader.Choice(id: everything, label: found.title, kind: "profile")) {
                    Text("More than \(found.choices.count): download everything…").font(.subheadline.weight(.medium)).frame(maxWidth: .infinity, minHeight: 50).contentShape(Rectangle())
                }
                .buttonStyle(TileButton())
            }
            HStack {
                Text("\(found.choices.count) found").font(.footnote).foregroundStyle(.secondary)
                Spacer()
                Button(picked.count == found.choices.count ? "Select none" : "Select all") { picked = picked.count == found.choices.count ? [] : Set(found.choices.map(\.id)) }.font(.subheadline)
            }
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 100), spacing: 8)], spacing: 8) { ForEach(found.choices) { tile($0) } }
        }
    }

    private func tile(_ choice: Downloader.Choice) -> some View {
        let isPicked = picked.contains(choice.id)
        return Button { if isPicked { picked.remove(choice.id) } else { picked.insert(choice.id) } } label: {
            Color.white.opacity(0.05).aspectRatio(1, contentMode: .fit)
                .overlay {
                    if let thumbnail = choice.thumbnail.flatMap(URL.init) {
                        AsyncImage(url: thumbnail) { $0.resizable().scaledToFill() } placeholder: { Image(systemName: Self.symbol(choice.kind)).foregroundStyle(.secondary) }
                    } else {
                        VStack(spacing: 8) {
                            Image(systemName: Self.symbol(choice.kind)).font(.title2).foregroundStyle(Theme.silver)
                            Text(choice.label).font(.caption2).lineLimit(3).multilineTextAlignment(.center).foregroundStyle(.secondary)
                        }
                        .padding(8)
                    }
                }
                .overlay(alignment: .bottomLeading) { if choice.kind == "video", choice.thumbnail != nil { Image(systemName: "play.fill").font(.caption).padding(7).shadow(radius: 3) } }
                .overlay(alignment: .topTrailing) { Image(systemName: isPicked ? "checkmark.circle.fill" : "circle").font(.title3).foregroundStyle(isPicked ? .white : .white.opacity(0.6)).shadow(radius: 3).padding(7) }
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(.white.opacity(isPicked ? 0.8 : 0.12), lineWidth: isPicked ? 1.5 : 0.6))
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain).accessibilityLabel(choice.label).accessibilityAddTraits(isPicked ? .isSelected : [])
    }

    // Somebody's profile: pick a part.
    private var profile: some View {
        VStack(spacing: 8) {
            if found.signIn == true {
                VStack(alignment: .leading, spacing: 12) {
                    Text("\(found.site) shows most things only to people who are signed in. Sign in once in the browser here; it stays on this iPhone.").font(.footnote).foregroundStyle(.secondary)
                    Button { open("https://www.\(found.site)/") } label: { Label("Sign in", systemImage: "person.crop.circle").frame(maxWidth: .infinity) }.buttonStyle(SilverButton())
                }
                .padding(16).pane(20).padding(.bottom, 6)
            }
            ForEach(found.choices) { part in
                if part.single == true {
                    Button { start([part.id], "\(found.who ?? found.title) \(part.label.lowercased())") } label: { partRow(part, "arrow.down.circle") }
                        .buttonStyle(TileButton()).accessibilityIdentifier("choice-" + part.id)
                } else {
                    NavigationLink(value: part) { partRow(part, "chevron.right") }.buttonStyle(TileButton()).accessibilityIdentifier("choice-" + part.id)
                }
            }
        }
    }

    private func partRow(_ part: Downloader.Choice, _ symbol: String) -> some View {
        HStack(spacing: 14) {
            Image(systemName: Self.parts[part.id] ?? "square.grid.2x2").foregroundStyle(Theme.silver).frame(width: 26)
            Text(part.label).font(.body.weight(.medium))
            Spacer(minLength: 0)
            Image(systemName: symbol).foregroundStyle(.secondary).accessibilityHidden(true)
        }
        .padding(.horizontal, 16).frame(minHeight: 56).contentShape(Rectangle())
    }

    private static let parts = ["avatar": "person.crop.circle", "background": "rectangle", "reels": "play.square.stack", "videos": "play.square.stack", "video": "play.square.stack",
                                "shorts": "play.square.stack", "streams": "dot.radiowaves.left.and.right", "stories": "circle.dashed", "highlights": "star.circle", "highlights-covers": "star.circle",
                                "tagged": "person.crop.square", "reposts": "arrow.2.squarepath", "likes": "heart", "media": "photo.on.rectangle", "photos": "photo.on.rectangle"]

    static func symbol(_ kind: String) -> String {
        switch kind { case "video": return "film"; case "audio": return "waveform"; case "picture": return "photo"; default: return "doc" }
    }
}

/// How much of a profile or album to download.
struct PartView: View {
    let found: Downloader.Found
    let part: Downloader.Choice
    let done: () -> Void
    @EnvironmentObject private var library: Library
    @State private var extent = Downloader.Extent(count: 25)
    @State private var list: Downloader.Found?
    @State private var problem: String?
    @State private var listing = false

    private var name: String { found.mode == "profile" ? "\(found.who ?? found.title) \(part.label)" : found.title }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                if let list {
                    FoundView(found: list, open: { _ in }, done: done)
                } else {
                    VStack(alignment: .leading, spacing: 16) {
                        Text("How many?").font(.headline)
                        Picker("How many?", selection: $extent.count) { Text("Newest 25").tag(25); Text("Newest 100").tag(100); Text("Everything").tag(0) }.pickerStyle(.segmented)
                        Toggle("Skip what I already downloaded", isOn: $extent.onlyNew)
                        Toggle("Save the captions as text", isOn: $extent.captions)
                    }
                    .tint(Color(white: 0.55)).padding(18).glass(22)
                    Button { library.download(found, [part.id], named: name, extent: extent); done() } label: { Text("Download").frame(maxWidth: .infinity) }
                        .buttonStyle(SilverButton()).accessibilityIdentifier("download-part")
                    if part.url != nil {
                        Button { choose() } label: {
                            Group { if listing { ProgressView() } else { Text("Let me choose…") } }.frame(maxWidth: .infinity)
                        }
                        .buttonStyle(GlassButton()).disabled(listing)
                    }
                    if let problem { Text(problem).font(.footnote).foregroundStyle(.secondary) }
                    Text("Everything goes into the folder “\(name)”, one by one, so you can stop at any time and keep what's there. Keep Transformer open meanwhile.\n\nBig downloads take a while on purpose: sites like Instagram lock accounts that load too much too quickly. For whole profiles, a second account is safer than your main one.")
                        .font(.footnote).foregroundStyle(.secondary)
                }
            }
            .padding(20).frame(maxWidth: 700).frame(maxWidth: .infinity)
        }
        .background(Backdrop())
        .navigationTitle(part.label).navigationBarTitleDisplayMode(.inline)
    }

    private func choose() {
        guard let url = part.url else { return }
        listing = true
        problem = nil
        Task {
            defer { listing = false }
            do { list = try await Downloader.look(url) } catch { problem = error.localizedDescription }
        }
    }
}

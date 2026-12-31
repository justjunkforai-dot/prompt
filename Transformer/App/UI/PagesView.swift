import PDFKit
import PhotosUI
import SwiftUI
import UniformTypeIdentifiers

/// A PDF while its pages are being sorted.
@MainActor
final class PagesModel: ObservableObject {
    let url: URL
    let source = PageSource()
    @Published private(set) var stack = PageStack()
    @Published var selection = Set<UUID>()
    /// What it's locked with once it's saved. Nil: anybody can open it.
    @Published var password: String?
    @Published private(set) var isReady = false
    @Published private(set) var isAdding = false
    @Published var problem: String?
    /// Nil: no question. Otherwise whether the last answer was wrong.
    @Published var asksPassword: Bool?
    /// The page that's being dragged.
    var dragged: UUID?
    private var first = PageStack()
    private var firstPassword: String?
    private let pictures = NSCache<NSString, UIImage>()

    init(url: URL) { self.url = url }

    var isChanged: Bool { stack != first || password != firstPassword }
    var chosen: [PageStack.Page] { stack.pages.filter { selection.contains($0.id) } }

    func open(with password: String? = nil) async {
        guard !isReady else { return }
        do {
            let new = try await source.add(url, password: password)
            stack.add(new.count, from: new.source)
            (first, firstPassword, self.password) = (stack, password, password)
            isReady = true
        } catch AppError.needsPassword { asksPassword = false
        } catch AppError.wrongPassword {
            // The last question has to finish closing before the next one can open.
            try? await Task.sleep(nanoseconds: 600_000_000)
            asksPassword = true
        } catch { problem = error.localizedDescription }
    }

    /// Adds PDFs and pictures at the end.
    func add(_ urls: [URL]) {
        guard !urls.isEmpty, !isAdding else { return }
        isAdding = true
        Task {
            do {
                // The pages are read from it as long as they're needed. It goes at the next launch.
                let folder = try Paths.temporary(), joined = folder.appendingPathComponent("added.pdf")
                let work = Task.detached {
                    var copies: [URL] = []
                    for url in urls {
                        let scoped = url.startAccessingSecurityScopedResource()
                        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
                        let copy = Paths.unique(url.lastPathComponent, in: folder)
                        try FileManager.default.copyItem(at: url, to: copy)
                        copies.append(copy)
                    }
                    try await Converter.combine(copies, to: joined, progress: { _ in })
                }
                try await work.value
                let new = try await source.add(joined)
                stack.add(new.count, from: new.source)
            } catch AppError.needsPassword { problem = "That PDF is locked. Open it with “Pages…” and remove its password first."
            } catch { problem = error.localizedDescription }
            isAdding = false
        }
    }

    func add(photos: [PhotosPickerItem]) {
        Task {
            var files: [URL] = []
            for photo in photos { if let file = try? await photo.loadTransferable(type: PickedMedia.self) { files.append(file.url) } }
            if files.isEmpty { problem = "Nothing could be added from Photos." } else { add(files) }
        }
    }

    func picture(_ page: PageStack.Page) async -> UIImage? {
        let key = "\(page.source) \(page.number)" as NSString
        if let ready = pictures.object(forKey: key) { return ready }
        guard let new = await source.picture(page, side: 360) else { return nil }
        pictures.setObject(new, forKey: key)
        return new
    }

    func lock(with new: String) {
        guard !new.isEmpty else { return }
        if PageSource.isPossible(password: new) { password = new } else {
            Task { try? await Task.sleep(nanoseconds: 600_000_000); problem = PageSource.impossible }
        }
    }
    func toggle(_ id: UUID) { if selection.contains(id) { selection.remove(id) } else { selection.insert(id) } }
    func turn() { stack.turn(selection) }
    func remove() { stack.remove(selection); selection = [] }
    func move(_ id: UUID, by places: Int) { stack.move(id, by: places) }
    func moveDragged(to target: UUID) { if let dragged { stack.move(dragged, to: target) } }
}

/// The pages of a PDF side by side: drag to sort, tap to choose.
struct PagesView: View {
    @StateObject private var model: PagesModel
    @EnvironmentObject private var library: Library
    @Environment(\.dismiss) private var dismiss
    @State private var typed = ""
    @State private var isLocking = false
    @State private var isPicking = false
    @State private var isPickingPhotos = false
    @State private var photos: [PhotosPickerItem] = []
    @State private var said: String?

    init(url: URL) { _model = StateObject(wrappedValue: PagesModel(url: url)) }

    var body: some View {
        NavigationStack {
            Group { if model.isReady { grid } else if let problem = model.problem { Text(problem).multilineTextAlignment(.center).padding(32) } else { ProgressView() } }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(Backdrop())
                .navigationTitle(model.url.lastPathComponent).navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                    ToolbarItemGroup(placement: .navigationBarTrailing) { if model.isReady { more; saving } }
                }
                .safeAreaInset(edge: .bottom) { if model.isReady { bar } }
        }
        .task { await model.open() }
        .fileImporter(isPresented: $isPicking, allowedContentTypes: [.pdf, .image], allowsMultipleSelection: true) { result in
            switch result {
            case .success(let urls): model.add(urls)
            case .failure(let error): model.problem = error.localizedDescription
            }
        }
        .photosPicker(isPresented: $isPickingPhotos, selection: $photos, matching: .images, preferredItemEncoding: .current)
        .onChange(of: photos) { picked in if !picked.isEmpty { photos = []; model.add(photos: picked) } }
        .modifier(PagesQuestions(model: model, typed: $typed, isLocking: $isLocking, leave: { dismiss() }))
    }

    // MARK: Pages

    private var grid: some View {
        ScrollView {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 98, maximum: 200), spacing: 12)], spacing: 12) {
                ForEach(Array(model.stack.pages.enumerated()), id: \.element.id) { n, page in
                    PageTile(model: model, page: page, number: n + 1)
                }
            }
            .padding(16)
            .animation(.easeInOut(duration: 0.2), value: model.stack)
            if model.isAdding { ProgressView().padding() }
            if model.stack.pages.isEmpty { Text("There are no pages left.").foregroundStyle(.secondary).padding(.top, 60) }
            Text("Tap pages to choose them. Hold one and drag it to another place.").font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center).padding(.horizontal, 24)
        }
    }

    private var bar: some View {
        VStack(spacing: 8) {
            if let said { Text(said).font(.footnote).foregroundStyle(.secondary) }
            HStack(spacing: 0) {
                action("Rotate", "rotate.right") { model.turn() }
                action("Delete", "trash") { model.remove() }
                action("Take out", "square.and.arrow.up.on.square") {
                    library.savePages(model.url, model.source, model.chosen, password: model.password, over: false, name: Paths.stem(model.url.lastPathComponent) + " pages.pdf")
                    said = model.chosen.count == 1 ? "1 page is now a PDF of its own, too." : "\(model.chosen.count) pages are now a PDF of their own, too."
                    model.selection = []
                }
            }
        }
        .padding(10).frame(maxWidth: 520).glass(26, smoked: true).padding(.horizontal, 12).padding(.bottom, 4)
    }

    private func action(_ name: String, _ symbol: String, _ run: @escaping () -> Void) -> some View {
        Button(action: run) {
            VStack(spacing: 4) { Image(systemName: symbol).font(.body.weight(.medium)); Text(name).font(.caption) }
                .frame(maxWidth: .infinity, minHeight: 48).contentShape(Rectangle())
        }
        .buttonStyle(.plain).disabled(model.selection.isEmpty).opacity(model.selection.isEmpty ? 0.4 : 1)
        .accessibilityIdentifier("pages-" + name)
    }

    // MARK: Menus

    private var more: some View {
        Menu {
            Button { isPicking = true } label: { Label("Add a PDF or pictures", systemImage: "doc.badge.plus") }
            Button { isPickingPhotos = true } label: { Label("Add from Photos", systemImage: "photo.on.rectangle") }
            Divider()
            if model.selection.count < model.stack.pages.count {
                Button { model.selection = Set(model.stack.pages.map(\.id)) } label: { Label("Select all", systemImage: "checkmark.circle") }
            } else { Button { model.selection = [] } label: { Label("Select none", systemImage: "circle") } }
            Divider()
            if model.password == nil {
                Button { typed = ""; isLocking = true } label: { Label("Lock with a password…", systemImage: "lock") }
            } else { Button { model.password = nil; said = "Once it's saved, it opens without a password." } label: { Label("Remove the password", systemImage: "lock.open") } }
        } label: { Image(systemName: "ellipsis.circle") }.accessibilityLabel("More")
    }

    private var saving: some View {
        Menu("Save") {
            Button("Save as a copy") { save(over: false) }
            Button("Save over the original") { save(over: true) }
        }
        .fontWeight(.semibold).disabled(!model.isChanged || model.stack.pages.isEmpty || model.isAdding).accessibilityIdentifier("pages-save")
    }

    private func save(over: Bool) {
        library.savePages(model.url, model.source, model.stack.pages, password: model.password, over: over, name: model.url.lastPathComponent)
        dismiss()
    }
}

/// The password the PDF has, the one it's going to get, and what went wrong.
private struct PagesQuestions: ViewModifier {
    @ObservedObject var model: PagesModel
    @Binding var typed: String
    @Binding var isLocking: Bool
    let leave: () -> Void

    func body(content: Content) -> some View {
        content
            .alert("Password needed", isPresented: .init(get: { model.asksPassword != nil }, set: { if !$0 { model.asksPassword = nil } })) {
                SecureField("Password", text: $typed)
                Button("Open") { [typed] in Task { await model.open(with: typed) }; self.typed = "" }
                Button("Cancel", role: .cancel) { leave() }
            } message: { Text((model.asksPassword == true ? "That password didn't work. " : "") + "“\(model.url.lastPathComponent)” is locked.") }
            .alert("Lock with a password", isPresented: $isLocking) {
                SecureField("New password", text: $typed)
                Button("Lock") { model.lock(with: typed); typed = "" }
                Button("Cancel", role: .cancel) { typed = "" }
            } message: { Text("The PDF asks for it from the next time it's saved. Nobody can open it without the password, so don't lose it.") }
            .alert("Something went wrong", isPresented: .init(get: { model.isReady && model.problem != nil }, set: { if !$0 { model.problem = nil } })) {
                Button("OK", role: .cancel) {}
            } message: { Text(model.problem ?? "") }
    }
}

private struct PageTile: View {
    @ObservedObject var model: PagesModel
    let page: PageStack.Page
    let number: Int
    @State private var picture: UIImage?

    private var isChosen: Bool { model.selection.contains(page.id) }

    var body: some View {
        let traits: AccessibilityTraits = isChosen ? [.isButton, .isSelected] : [.isButton]
        // Not a button: that one keeps the finger to itself, and then nothing can be dragged.
        face
            .onTapGesture { model.toggle(page.id) }
            .onDrag { model.dragged = page.id; return NSItemProvider(object: page.id.uuidString as NSString) }
            .onDrop(of: [.text], delegate: PageDrop(target: page.id, model: model))
            .task { picture = await model.picture(page) }
            .accessibilityElement(children: .ignore).accessibilityLabel("Page \(number)").accessibilityIdentifier("page \(number)").accessibilityAddTraits(traits)
            .accessibilityAction { model.toggle(page.id) }
            .accessibilityAction(named: Text("Move earlier")) { model.move(page.id, by: -1) }
            .accessibilityAction(named: Text("Move later")) { model.move(page.id, by: 1) }
    }

    private var face: some View {
        VStack(spacing: 6) {
            ZStack {
                if let picture { Image(uiImage: picture).resizable().scaledToFit().rotationEffect(.degrees(Double(page.turns) * 90)) } else { ProgressView() }
            }
            .frame(maxWidth: .infinity).aspectRatio(1, contentMode: .fit)
            Text(verbatim: "\(number)").font(.caption.monospacedDigit()).foregroundStyle(isChosen ? Color.white : Color.secondary)
        }
        .padding(8).pane(14)
        .overlay(alignment: .topTrailing) { if isChosen { Image(systemName: "checkmark.circle.fill").font(.title3).foregroundStyle(.black, .white).padding(6) } }
        .overlay { if isChosen { RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(.white, lineWidth: 2) } }
        .contentShape(Rectangle())
    }
}

/// The pages make room while one of them is dragged over them.
@MainActor
private struct PageDrop: DropDelegate {
    let target: UUID
    let model: PagesModel

    func dropEntered(info: DropInfo) { model.moveDragged(to: target) }
    func dropUpdated(info: DropInfo) -> DropProposal? { DropProposal(operation: .move) }
    func performDrop(info: DropInfo) -> Bool {
        model.dragged = nil
        return true
    }
}

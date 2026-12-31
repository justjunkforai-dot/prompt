import PDFKit

/// The pages of a PDF while they're being sorted. Nothing is written before the user saves.
struct PageStack: Equatable {
    struct Page: Identifiable, Hashable {
        let id = UUID()
        /// Which PDF it comes from, and which page it is there.
        let source: Int
        let number: Int
        /// Quarter turns clockwise, on top of how it's turned already.
        var turns = 0
    }
    private(set) var pages: [Page] = []

    mutating func add(_ count: Int, from source: Int) { pages += (0..<count).map { Page(source: source, number: $0) } }
    /// Takes the place of another page. The ones in between move up.
    mutating func move(_ id: UUID, to other: UUID) {
        guard id != other, let from = pages.firstIndex(where: { $0.id == id }), let to = pages.firstIndex(where: { $0.id == other }) else { return }
        pages.insert(pages.remove(at: from), at: to)
    }
    mutating func move(_ id: UUID, by places: Int) {
        guard let from = pages.firstIndex(where: { $0.id == id }), pages.indices.contains(from + places) else { return }
        move(id, to: pages[from + places].id)
    }
    mutating func turn(_ ids: Set<UUID>) { for i in pages.indices where ids.contains(pages[i].id) { pages[i].turns += 1 } }
    mutating func remove(_ ids: Set<UUID>) { pages.removeAll { ids.contains($0.id) } }
}

/// The PDFs the pages come from. One question at a time: PDFKit doesn't like to be asked from two sides.
actor PageSource {
    private var documents: [PDFDocument] = []

    /// Returns which one it is, and how many pages it has.
    func add(_ url: URL, password: String? = nil) throws -> (source: Int, count: Int) {
        guard let document = PDFDocument(url: url) else { throw AppError.message("This PDF is damaged.") }
        if document.isLocked {
            guard let password else { throw AppError.needsPassword }
            guard document.unlock(withPassword: password) else { throw AppError.wrongPassword }
        }
        documents.append(document)
        return (documents.count - 1, document.pageCount)
    }

    private func page(_ page: PageStack.Page) -> PDFPage? { documents.indices.contains(page.source) ? documents[page.source].page(at: page.number) : nil }

    /// How a page looks before it's turned.
    func picture(_ wanted: PageStack.Page, side: CGFloat) -> UIImage? {
        page(wanted)?.thumbnail(of: CGSize(width: side, height: side), for: .cropBox)
    }

    /// What iOS can lock a PDF with.
    static func isPossible(password: String) -> Bool { password.allSatisfy(\.isASCII) && password.count <= 32 }
    static let impossible = "The password of a PDF can only have plain English letters, digits and symbols, and 32 of them at most."

    /// A new PDF with these pages in this order. Without a password anybody can open it.
    func write(_ pages: [PageStack.Page], to url: URL, password: String? = nil) throws {
        let out = PDFDocument()
        for wanted in pages {
            guard let copy = page(wanted)?.copy() as? PDFPage else { throw AppError.message("Page \(wanted.number + 1) couldn't be read.") }
            copy.rotation = (copy.rotation + wanted.turns * 90) % 360
            out.insert(copy, at: out.pageCount)
        }
        if let about = documents.first?.documentAttributes { out.documentAttributes = about }
        var options: [PDFDocumentWriteOption: Any] = [:]
        if let password, !password.isEmpty {
            guard Self.isPossible(password: password) else { throw AppError.message(Self.impossible) }
            options = [.userPasswordOption: password, .ownerPasswordOption: password]
        }
        guard out.pageCount > 0, out.write(to: url, withOptions: options) else { throw AppError.message("The PDF couldn't be saved.") }
    }
}

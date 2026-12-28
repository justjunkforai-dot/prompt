import UIKit
import WebKit

/// iOS's web engine also opens Word, Excel, PowerPoint, Pages, Numbers, Keynote and RTF,
/// which makes it the best printer available for them. Runs offline: network addresses are blocked.
@MainActor
final class WebRenderer: NSObject, WKNavigationDelegate {
    private let web: WKWebView
    private var loaded: CheckedContinuation<Void, Error>?

    private static var blocker: WKContentRuleList?

    private init(width: CGFloat) async {
        let configuration = WKWebViewConfiguration()
        configuration.defaultWebpagePreferences.allowsContentJavaScript = false
        if Self.blocker == nil {
            let rules = #"[{"trigger":{"url-filter":"^https?://"},"action":{"type":"block"}}]"#
            Self.blocker = try? await WKContentRuleListStore.default().compileContentRuleList(forIdentifier: "offline", encodedContentRuleList: rules)
        }
        if let blocker = Self.blocker { configuration.userContentController.add(blocker) }
        web = WKWebView(frame: CGRect(x: 0, y: 0, width: width, height: 1100), configuration: configuration)
        super.init()
        web.navigationDelegate = self
        web.isOpaque = false
        web.backgroundColor = .clear
    }

    private func load(_ start: (WKWebView) -> Void) async throws {
        let timeout = Task { try await Task.sleep(nanoseconds: 90_000_000_000); finish(.failure(AppError.message("Opening this document took too long."))) }
        defer { timeout.cancel() }
        try await withCheckedThrowingContinuation { (c: CheckedContinuation<Void, Error>) in
            loaded = c
            start(web)
        }
        try await Task.sleep(nanoseconds: 400_000_000)  // let layout and pictures settle
    }

    private func finish(_ result: Result<Void, Error>) {
        loaded?.resume(with: result)
        loaded = nil
    }

    nonisolated func webView(_ w: WKWebView, didFinish n: WKNavigation!) { MainActor.assumeIsolated { finish(.success(())) } }
    nonisolated func webView(_ w: WKWebView, didFail n: WKNavigation!, withError e: Error) { MainActor.assumeIsolated { finish(.failure(e)) } }
    nonisolated func webView(_ w: WKWebView, didFailProvisionalNavigation n: WKNavigation!, withError e: Error) { MainActor.assumeIsolated { finish(.failure(e)) } }
    nonisolated func webViewWebContentProcessDidTerminate(_ w: WKWebView) {
        MainActor.assumeIsolated { finish(.failure(AppError.message("This document is too large to open on this iPhone."))) }
    }

    private final class Printer: UIPrintPageRenderer {
        let page: CGRect, margin: CGFloat
        init(page: CGRect, margin: CGFloat) { self.page = page; self.margin = margin; super.init() }
        override var paperRect: CGRect { page }
        override var printableRect: CGRect { page.insetBy(dx: margin, dy: margin) }
    }

    private func print(landscape: Bool) throws -> Data {
        try print(on: landscape ? CGRect(x: 0, y: 0, width: 841.8, height: 595.2) : CGRect(x: 0, y: 0, width: 595.2, height: 841.8), margin: 28)
    }

    private func print(on page: CGRect, margin: CGFloat, limit: Int = .max) throws -> Data {
        let printer = Printer(page: page, margin: margin)
        printer.addPrintFormatter(web.viewPrintFormatter(), startingAtPageAt: 0)
        let data = NSMutableData()
        UIGraphicsBeginPDFContextToData(data, page, nil)
        let pages = min(limit, printer.numberOfPages)
        printer.prepare(forDrawingPages: NSRange(location: 0, length: pages))
        for i in 0..<pages {
            UIGraphicsBeginPDFPage()
            printer.drawPage(at: i, in: page)
        }
        // The file is only complete once the context is closed, so this must come before reading `data`.
        UIGraphicsEndPDFContext()
        guard pages > 0 else { throw AppError.message("This document couldn't be drawn.") }
        return Data(referencing: data)
    }

    static func pdf(file: URL, landscape: Bool = false) async throws -> Data {
        let r = await WebRenderer(width: landscape ? 1100 : 800)
        try await r.load { $0.loadFileURL(file, allowingReadAccessTo: file.deletingLastPathComponent()) }
        let data = try r.print(landscape: landscape)
        withExtendedLifetime(r) {}
        return try finished(data)
    }

    static func pdf(html: String) async throws -> Data {
        let r = await WebRenderer(width: 800)
        try await r.load { $0.loadHTMLString(html, baseURL: nil) }
        let data = try r.print(landscape: false)
        withExtendedLifetime(r) {}
        return try finished(data)
    }

    private static func finished(_ data: Data) throws -> Data {
        guard data.count > 500 else { throw AppError.message("This document couldn't be drawn.") }
        return data
    }

    /// The page's HTML after iOS has translated the document.
    static func html(file: URL) async throws -> String {
        let r = await WebRenderer(width: 800)
        try await r.load { $0.loadFileURL(file, allowingReadAccessTo: file.deletingLastPathComponent()) }
        let html = try await r.web.evaluateJavaScript("document.documentElement.outerHTML") as? String
        return html ?? ""
    }

    enum Drawing: String, CaseIterable { case snapshot, capture, print }

    static func svg(_ url: URL, by method: Drawing = .snapshot) async throws -> CGImage {
        let data = try Data(contentsOf: url)
        guard let root = XNode.parse(data), root.name == "svg" else { throw AppError.message("This SVG drawing is damaged.") }
        func number(_ s: String?) -> Double? { s.flatMap { $0.contains("%") ? nil : Double($0.prefix { $0.isNumber || $0 == "." }) } }
        let box = (root["viewBox"] ?? "").split { $0 == " " || $0 == "," }.compactMap { Double($0) }
        var w = number(root["width"]) ?? (box.count == 4 ? box[2] : 300), h = number(root["height"]) ?? (box.count == 4 ? box[3] : 300)
        guard w > 0, h > 0 else { throw AppError.message("This SVG drawing is empty.") }
        let scale = 700 / max(w, h)
        (w, h) = ((w * scale).rounded(.up), (h * scale).rounded(.up))
        let failure = AppError.message("This SVG drawing couldn't be drawn.")

        let r = await WebRenderer(width: w)
        r.web.frame.size.height = h
        r.web.scrollView.contentInsetAdjustmentBehavior = .never
        // Snapshots need the view to be in a window; it goes behind everything else.
        let window = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.windows.first }.first
        window?.insertSubview(r.web, at: 0)
        defer { r.web.removeFromSuperview() }
        let html = "<html><head><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"/><style>html,body{margin:0;background:transparent}img{display:block;width:\(w)px;height:\(h)px}</style></head><body><img src=\"data:image/svg+xml;base64,\(data.base64EncodedString())\"/></body></html>"
        try await r.load { $0.loadHTMLString(html, baseURL: nil) }

        let area = CGRect(x: 0, y: 0, width: w, height: h)
        switch method {
        case .snapshot:
            let configuration = WKSnapshotConfiguration()
            configuration.rect = area
            guard let image = try await r.web.takeSnapshot(configuration: configuration).cgImage else { throw failure }
            return image
        case .capture:
            let configuration = WKPDFConfiguration()
            configuration.rect = area
            guard let image = try Images.pages(of: try await r.web.pdf(configuration: configuration), pixels: 2048, opaque: false).first else { throw failure }
            return image
        case .print:
            guard let image = try Images.pages(of: try r.print(on: area, margin: 0, limit: 1), pixels: 2048, opaque: false).first else { throw failure }
            return image
        }
    }
}

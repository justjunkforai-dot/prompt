import SwiftUI
import WebKit

/// A small browser for signing in, and for pages whose video only shows up once it plays.
struct BrowserView: View {
    let start: URL
    /// (address, media the page loaded, page title)
    let download: (String, [String], String?) -> Void
    @Environment(\.dismiss) private var dismiss
    @StateObject private var model = BrowserModel()
    @State private var address = ""
    @FocusState private var typing: Bool

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 10) {
                Button { dismiss() } label: { Image(systemName: "xmark").frame(width: 40, height: 40) }.accessibilityLabel("Close the browser")
                TextField("Address or search", text: $address)
                    .focused($typing).keyboardType(.webSearch).textInputAutocapitalization(.never).autocorrectionDisabled().submitLabel(.go)
                    .onSubmit { model.go(address) }
                    // Tapping the address selects it, so that typing replaces it.
                    .onReceive(NotificationCenter.default.publisher(for: UITextField.textDidBeginEditingNotification)) { note in
                        guard let field = note.object as? UITextField else { return }
                        DispatchQueue.main.async { field.selectedTextRange = field.textRange(from: field.beginningOfDocument, to: field.endOfDocument) }
                    }
                    .padding(.horizontal, 14).frame(height: 40).pane(20)
                Button { if model.isLoading { model.web.stopLoading() } else { model.web.reload() } } label: { Image(systemName: model.isLoading ? "xmark.circle" : "arrow.clockwise").frame(width: 40, height: 40) }
                    .accessibilityLabel(model.isLoading ? "Stop" : "Reload")
            }
            .padding(.horizontal, 10).padding(.vertical, 6)
            if model.isLoading { ProgressView(value: model.progress).progressViewStyle(.linear) }
            WebPage(web: model.web)
                .overlay {
                    if let problem = model.problem {
                        VStack(spacing: 14) {
                            Image(systemName: "wifi.exclamationmark").font(.largeTitle).foregroundStyle(Theme.silver)
                            Text("This page didn't open").font(.headline)
                            Text(problem).font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center)
                            Button("Try again") { model.go(address) }.buttonStyle(GlassButton())
                        }
                        .padding(32).frame(maxWidth: .infinity, maxHeight: .infinity).background(Backdrop())
                    }
                }
        }
        .background(Theme.ink.ignoresSafeArea())
        .safeAreaInset(edge: .bottom) {
            HStack(spacing: 14) {
                Button { model.web.goBack() } label: { Image(systemName: "chevron.left").frame(width: 40, height: 44) }.disabled(!model.canGoBack).accessibilityLabel("Back")
                Button { model.web.goForward() } label: { Image(systemName: "chevron.right").frame(width: 40, height: 44) }.disabled(!model.canGoForward).accessibilityLabel("Forward")
                Button { Task { let page = await model.page(); download(page.url, page.media, page.title) } } label: {
                    Label(model.media.isEmpty ? "Download" : "Download (\(model.media.count) found)", systemImage: "arrow.down.circle.fill").frame(maxWidth: .infinity)
                }
                .buttonStyle(SilverButton())
            }
            .padding(10).glass(30, smoked: true).padding(.horizontal, 12).padding(.bottom, 4)
        }
        .preferredColorScheme(.dark).tint(.white)
        .onAppear { if model.web.url == nil { address = start.absoluteString; model.open(start) } }
        .task {
            // Google's page doesn't say that it's over, and nobody should have to guess.
            guard start == Music.signInPage, !(await Browser.isMember()) else { return }
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 1_000_000_000)
                guard await Browser.isMember() else { continue }
                try? await Task.sleep(nanoseconds: 1_500_000_000)  // the last of it is still arriving
                guard !Task.isCancelled else { return }
                _ = await Browser.cookies(fresh: true)
                Player.shared.say("You're signed in to YouTube.")
                return dismiss()
            }
        }
        .onChange(of: model.address) { new in if !typing, !new.isEmpty { address = new } }
    }
}

private struct WebPage: UIViewRepresentable {
    let web: WKWebView
    func makeUIView(context: Context) -> WKWebView { web }
    func updateUIView(_ view: WKWebView, context: Context) {}
}

@MainActor
final class BrowserModel: NSObject, ObservableObject, WKNavigationDelegate, WKUIDelegate, WKScriptMessageHandler {
    let web: WKWebView
    @Published var address = ""
    @Published var progress = 0.0
    @Published var isLoading = false
    @Published var canGoBack = false
    @Published var canGoForward = false
    @Published private(set) var media: [String] = []
    @Published private(set) var problem: String?
    /// The last address asked for, which is all there is when it didn't open.
    private var wanted = ""
    private var watching: [NSKeyValueObservation] = []

    /// Reports sound and video files as pages load them, in every frame.
    private static let watcher = """
    (() => {
      const kinds = /\\.(m3u8|mpd|mp4|m4v|webm|mov|mp3|m4a)(\\?|#|$)/i, sent = new Set();
      const tell = url => { if (url && /^https?:/.test(url) && !sent.has(url)) { sent.add(url); webkit.messageHandlers.media.postMessage(url); } };
      new PerformanceObserver(list => list.getEntries().forEach(e => { if (kinds.test(e.name)) tell(e.name); })).observe({ type: 'resource', buffered: true });
      const look = () => document.querySelectorAll('video, audio, source').forEach(v => tell(v.currentSrc || v.src));
      document.addEventListener('play', look, true);
      setInterval(look, 2000);
    })();
    """

    override init() {
        let configuration = WKWebViewConfiguration()
        configuration.applicationNameForUserAgent = Browser.agentSuffix
        configuration.allowsInlineMediaPlayback = true
        web = WKWebView(frame: .zero, configuration: configuration)
        super.init()
        web.customUserAgent = Browser.agent
        web.allowsBackForwardNavigationGestures = true
        web.navigationDelegate = self
        web.uiDelegate = self
        let scripts = configuration.userContentController
        scripts.addUserScript(WKUserScript(source: Self.watcher, injectionTime: .atDocumentStart, forMainFrameOnly: false))
        scripts.add(Weak(self), name: "media")
        watching = [
            web.observe(\.url) { [weak self] web, _ in MainActor.assumeIsolated { if let url = web.url, url.scheme != "about" { self?.address = url.absoluteString } } },
            web.observe(\.estimatedProgress) { [weak self] web, _ in MainActor.assumeIsolated { self?.progress = web.estimatedProgress } },
            web.observe(\.isLoading) { [weak self] web, _ in MainActor.assumeIsolated { self?.isLoading = web.isLoading } },
            web.observe(\.canGoBack) { [weak self] web, _ in MainActor.assumeIsolated { self?.canGoBack = web.canGoBack } },
            web.observe(\.canGoForward) { [weak self] web, _ in MainActor.assumeIsolated { self?.canGoForward = web.canGoForward } },
        ]
    }

    /// The content controller keeps its handlers alive; this keeps it from keeping us alive.
    private final class Weak: NSObject, WKScriptMessageHandler {
        weak var target: BrowserModel?
        init(_ target: BrowserModel) { self.target = target }
        func userContentController(_ c: WKUserContentController, didReceive message: WKScriptMessage) { target?.userContentController(c, didReceive: message) }
    }

    func userContentController(_ c: WKUserContentController, didReceive message: WKScriptMessage) {
        guard let url = message.body as? String, !media.contains(url), media.count < 200 else { return }
        // A stream's list matters more than its hundreds of little pieces.
        media.append(url)
    }

    func go(_ text: String) {
        let text = text.trimmingCharacters(in: .whitespaces)
        let looksLikeAddress = text.contains(".") && !text.contains(" ")
        let query = text.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? ""
        let link = text.contains("://") ? text : looksLikeAddress ? "https://" + text : "https://duckduckgo.com/?q=" + query
        if let url = URL(string: link) { open(url) } else { problem = "This isn't a complete address." }
    }

    func open(_ url: URL) {
        wanted = url.absoluteString
        problem = nil
        web.load(URLRequest(url: url))
    }

    func page() async -> (url: String, media: [String], title: String?) {
        if problem == nil, let url = web.url, url.scheme != "about" { return (url.absoluteString, media, web.title) }
        return (wanted, [], nil)
    }

    func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) { media = []; problem = nil }

    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        let error = error as NSError
        // Not failures: a newer page replaced this one, or the link turned into a download.
        if error.code == NSURLErrorCancelled || error.domain == "WebKitErrorDomain" && error.code == 102 { return }
        problem = error.localizedDescription
    }

    /// Some addresses are refused without an error: an empty page opens in their place.
    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        if webView.url == nil || webView.url?.scheme == "about" { problem = "There's nothing at this address, or it isn't allowed to open." }
    }

    /// Links that want a new window open here instead.
    func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration, for action: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
        // An empty window, which some pages fill in later, would only wipe out the page you're on.
        if action.targetFrame == nil, action.request.url?.scheme?.hasPrefix("http") == true { webView.load(action.request) }
        return nil
    }
}

import CoreImage.CIFilterBuiltins
import SwiftUI

/// Runs the web server for as long as its screen is open, and knows what goes on there.
@MainActor
final class DeskModel: ObservableObject {
    @Published private(set) var address: String? { didSet { draw() } }
    @Published private(set) var port: UInt16? { didSet { draw() } }
    /// The address for a camera.
    @Published private(set) var dots: UIImage?
    private var drawn: String?
    @Published private(set) var code = ""
    @Published private(set) var moves: [WebDesk.Move] = []
    @Published private(set) var arrived = 0
    @Published private(set) var isJoined = false
    /// How many wrong codes are still allowed, once there was one.
    @Published private(set) var left: Int?
    @Published private(set) var problem: String?
    var onArrival: () -> Void = {}
    private var desk: WebDesk?

    var link: String? { address.flatMap { host in port.map { "http://\(host):\($0)" } } }

    /// With a new code. Browsers that knew the old one have to ask again.
    func start() {
        desk?.close()
        (left, problem, port, moves, isJoined) = (nil, nil, nil, [], false)
        let new = WebDesk(root: Paths.documents) { [weak self] event in
            guard let self else { return }
            // Not with tasks: these have to stay in order.
            DispatchQueue.main.async { MainActor.assumeIsolated { self.heard(event) } }
        }
        desk = new
        code = new.code
        new.open()
        look()
    }
    func stop() {
        desk?.close()
        desk = nil
    }
    /// iOS takes the connection away from apps that aren't in front.
    func pause() { desk?.close() }
    func resume() { if left != 0 { desk?.open() } }
    func look() {
        let now = WebDesk.address()
        if now != address { address = now }
    }

    private func heard(_ event: WebDesk.Event) {
        switch event {
        case .ready(let port): (self.port, problem) = (port, nil)
        case .failed(let text): problem = text
        case .joined: (isJoined, left) = (true, nil)
        case .wrongCode(let left): self.left = left
        case .moving(let move): if let i = moves.firstIndex(where: { $0.id == move.id }) { moves[i] = move } else { moves.append(move) }
        case .moved(let id): moves.removeAll { $0.id == id }
        case .arrived:
            arrived += 1
            onArrival()
        }
    }

    private func draw() {
        guard link != drawn else { return }
        drawn = link
        dots = link.flatMap { Self.code(for: $0) }
    }
    /// Black dots on white, one for each pixel.
    private static func code(for text: String) -> UIImage? {
        let maker = CIFilter.qrCodeGenerator()
        maker.message = Data(text.utf8)
        maker.correctionLevel = "M"
        guard let image = maker.outputImage, let made = CIContext().createCGImage(image, from: image.extent) else { return nil }
        return UIImage(cgImage: made)
    }
}

/// Shows where a computer in the same Wi-Fi finds the files.
struct SendView: View {
    @EnvironmentObject private var library: Library
    @StateObject private var model = DeskModel()
    @Environment(\.dismiss) private var dismiss
    @State private var isCopied = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 18) {
                    if let problem = model.problem { notice("wifi.exclamationmark", problem, "Try again") { model.start() } }
                    else if model.left == 0 { notice("lock.fill", "Somebody entered too many wrong codes, so the connection was closed.", "Start again") { model.start() } }
                    else if let link = model.link { found(link) }
                    else if model.address == nil { notice("wifi.slash", "Connect this iPhone to the same Wi-Fi as your computer.", nil) {} }
                    else { ProgressView().padding(.top, 80) }
                    activity
                    Text("It works as long as this screen is open. The computer sees what's in the Files tab, but never what's in Private. What's sent isn't encrypted on its way, so only use it in a Wi-Fi you trust.")
                        .font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center)
                }
                .padding(20).frame(maxWidth: 560).frame(maxWidth: .infinity)
            }
            .background(Backdrop())
            .navigationTitle("Send to a computer").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
        }
        .onAppear {
            model.onArrival = { [weak library] in library?.version += 1 }
            model.start()
            Awake.set("desk", true)
        }
        .onDisappear {
            model.stop()
            Awake.set("desk", false)
        }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.didEnterBackgroundNotification)) { _ in model.pause() }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.willEnterForegroundNotification)) { _ in model.resume() }
        // The Wi-Fi can come and go.
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 2_000_000_000)
                model.look()
            }
        }
    }

    @ViewBuilder private func found(_ link: String) -> some View {
        VStack(spacing: 12) {
            Text("Open this address in the browser of your computer").font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
            Button {
                UIPasteboard.general.string = link
                isCopied = true
                Task { try? await Task.sleep(nanoseconds: 1_200_000_000); isCopied = false }
            } label: {
                Text(isCopied ? "Copied" : link).font(.title3.monospaced().weight(.semibold)).lineLimit(1).minimumScaleFactor(0.5).frame(maxWidth: .infinity, minHeight: 34).contentShape(Rectangle())
            }
            .buttonStyle(.plain).accessibilityIdentifier("desk-address")
            if let dots = model.dots {
                Image(uiImage: dots).interpolation(.none).resizable().scaledToFit().frame(width: 168, height: 168).padding(14)
                    .background(.white, in: RoundedRectangle(cornerRadius: 22, style: .continuous)).accessibilityLabel("QR code with the address")
            }
        }
        .padding(20).frame(maxWidth: .infinity).pane(24)
        VStack(spacing: 8) {
            Text("and enter this code there").font(.subheadline).foregroundStyle(.secondary)
            Text(verbatim: "\(model.code.prefix(3)) \(model.code.suffix(3))").font(.system(size: 44, weight: .semibold, design: .rounded).monospacedDigit())
                .accessibilityLabel(model.code.map(String.init).joined(separator: " ")).accessibilityIdentifier("desk-code")
            if let left = model.left { Text(left == 1 ? "That wasn't right. One more try is left." : "That wasn't right. \(left) more tries are left.").font(.footnote).foregroundStyle(.secondary) }
            if model.isJoined { Label("A computer is connected", systemImage: "checkmark.circle.fill").font(.subheadline.weight(.medium)) }
        }
        .padding(20).frame(maxWidth: .infinity).pane(24)
    }

    @ViewBuilder private var activity: some View {
        if !model.moves.isEmpty || model.arrived > 0 {
            VStack(alignment: .leading, spacing: 12) {
                ForEach(model.moves) { move in
                    VStack(alignment: .leading, spacing: 6) {
                        Label(move.name, systemImage: move.isComing ? "arrow.down" : "arrow.up").font(.subheadline).lineLimit(1).truncationMode(.middle)
                        ProgressView(value: min(1, max(0, move.part)))
                    }
                }
                if model.arrived > 0 { Text(model.arrived == 1 ? "1 file has arrived" : "\(model.arrived) files have arrived").font(.subheadline.weight(.medium)) }
            }
            .padding(16).frame(maxWidth: .infinity, alignment: .leading).pane(18)
        }
    }

    private func notice(_ symbol: String, _ text: String, _ button: String?, _ action: @escaping () -> Void) -> some View {
        VStack(spacing: 14) {
            Image(systemName: symbol).font(.system(size: 36, weight: .light)).foregroundStyle(Theme.silver).frame(width: 96, height: 96).glass(28)
            Text(text).multilineTextAlignment(.center)
            if let button { Button(button, action: action).buttonStyle(SilverButton()) }
        }
        .padding(.vertical, 40).frame(maxWidth: 420)
    }
}

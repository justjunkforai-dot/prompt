import ImageIO
import Photos
import SwiftUI

/// Things on their way to other apps.
struct Parcel: Identifiable {
    let id = UUID()
    let items: [Any]
}

/// The system's own share sheet, for what's only made when the button is pressed. A `ShareLink` wants to have it before.
struct SystemShare: UIViewControllerRepresentable {
    let items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController { UIActivityViewController(activityItems: items, applicationActivities: nil) }
    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}

enum Pictures {
    /// The middle of a picture, as a small JPEG.
    static func square(_ data: Data, side: Int = 600) async -> Data? {
        await Task.detached(priority: .userInitiated) { () -> Data? in
            guard let source = CGImageSourceCreateWithData(data as CFData, nil), let facts = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any],
                  let width = facts[kCGImagePropertyPixelWidth] as? Int, let height = facts[kCGImagePropertyPixelHeight] as? Int, width > 0, height > 0 else { return nil }
            // Photos have many millions of pixels. This reads no more of them than it takes, and turns them upright.
            let most = min(max(width, height), side * max(width, height) / min(width, height))
            let options: [CFString: Any] = [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true, kCGImageSourceThumbnailMaxPixelSize: most]
            guard let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return nil }
            let small = Images.draw(side, side, true) { context in
                let scale = CGFloat(side) / CGFloat(min(image.width, image.height))
                let w = CGFloat(image.width) * scale, h = CGFloat(image.height) * scale
                context.interpolationQuality = .high
                context.draw(image, in: CGRect(x: (CGFloat(side) - w) / 2, y: (CGFloat(side) - h) / 2, width: w, height: h))
            }
            return small.flatMap { UIImage(cgImage: $0).jpegData(compressionQuality: 0.85) }
        }.value
    }

    /// Puts a picture into the photo library. False when that isn't allowed or didn't work.
    static func save(_ data: Data) async -> Bool {
        let answer = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
        guard answer == .authorized || answer == .limited else { return false }
        do {
            try await PHPhotoLibrary.shared().performChanges {
                let request = PHAssetCreationRequest.forAsset()
                request.addResource(with: .photo, data: data, options: nil)
            }
            return true
        } catch { return false }
    }

    /// Draws a view with three pixels for every point. Nothing is loaded while it's drawn: covers have to be there before.
    @MainActor static func draw<Card: View>(_ card: Card) -> UIImage? {
        let renderer = ImageRenderer(content: card.environment(\.colorScheme, .dark))
        renderer.scale = 3
        renderer.isOpaque = true
        return renderer.uiImage
    }
}

/// What's behind a card: the lively colours of a cover, dark enough for white text.
struct CardLight: View {
    let tints: [UIColor]

    var body: some View {
        GeometryReader { room in
            let far: CGFloat = max(room.size.width, room.size.height) * 0.85
            ZStack {
                Theme.ink
                // Without a cover it's the same steel as everywhere else.
                pool(0, .topLeading, far)
                pool(1, .topTrailing, far)
                pool(2, .bottomTrailing, far)
                pool(3, .bottomLeading, far)
                LinearGradient(colors: [.black.opacity(0.18), .black.opacity(0.46)], startPoint: .top, endPoint: .bottom)
            }
        }
    }

    private func pool(_ n: Int, _ corner: UnitPoint, _ far: CGFloat) -> RadialGradient {
        let color: Color = tints.indices.contains(n) ? Color(uiColor: tints[n]) : Color(red: 0.55, green: 0.60, blue: 0.72)
        let light: Double = tints.isEmpty ? 0.16 : 0.62
        return RadialGradient(colors: [color.opacity(light), color.opacity(0)], center: corner, startRadius: 0, endRadius: far)
    }
}

/// The two things one does with a finished card.
struct CardButtons: View {
    let image: UIImage?
    /// What the picture is called when it's sent.
    let name: String
    @State private var parcel: Parcel?
    @State private var isSaved = false
    @State private var isRefused = false

    var body: some View {
        VStack(spacing: 8) {
            HStack(spacing: 12) {
                Button { share() } label: { Label("Share", systemImage: "square.and.arrow.up").frame(maxWidth: .infinity) }
                    .buttonStyle(SilverButton()).accessibilityIdentifier("card-share")
                Button { save() } label: { Label(isSaved ? "Saved" : "Save", systemImage: isSaved ? "checkmark" : "square.and.arrow.down").frame(maxWidth: .infinity) }
                    .buttonStyle(GlassButton()).disabled(isSaved).accessibilityIdentifier("card-save")
            }
            if isRefused { Text("It couldn't be saved. Transformer needs to be allowed to add pictures: Settings, Privacy, Photos.").font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center) }
        }
        .disabled(image == nil)
        .onChange(of: image) { _ in isSaved = false }
        .sheet(item: $parcel) { SystemShare(items: $0.items).asSheet() }
    }

    private func share() {
        guard let image else { return }
        let name = String(name.replacingOccurrences(of: "/", with: "-").prefix(80))
        Task {
            // As a file it keeps its name and every pixel.
            let file = await Task.detached(priority: .userInitiated) { () -> URL? in
                guard let data = image.pngData(), let folder = try? Paths.temporary() else { return nil }
                let url = folder.appendingPathComponent(name + ".png")
                return (try? data.write(to: url)) == nil ? nil : url
            }.value
            if let file { parcel = Parcel(items: [file]) }
        }
    }

    private func save() {
        guard let image else { return }
        Task {
            guard let data = await Task.detached(priority: .userInitiated, operation: { image.pngData() }).value else { return }
            let done = await Pictures.save(data)
            if done { Feel.success() }
            withAnimation(Motion.fade) { isSaved = done; isRefused = !done }
        }
    }
}

import AVFoundation
import SwiftUI

/// Cover pictures, kept in memory and on disk.
enum Covers {
    private static let memory: NSCache<NSString, UIImage> = { let c = NSCache<NSString, UIImage>(); c.totalCostLimit = 60 << 20; return c }()
    private static let session: URLSession = {
        let settings = URLSessionConfiguration.default
        settings.urlCache = URLCache(memoryCapacity: 8 << 20, diskCapacity: 200 << 20, directory: FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("covers"))
        settings.requestCachePolicy = .returnCacheDataElseLoad
        settings.timeoutIntervalForRequest = 20
        return URLSession(configuration: settings)
    }()

    static func ready(_ tune: Tune, _ size: Double) -> UIImage? { memory.object(forKey: key(tune, size)) }

    static func load(_ tune: Tune, _ size: Double) async -> UIImage? {
        if let image = ready(tune, size) { return image }
        var data: Data?
        if let art = tune.art { data = Beside.data("covers", art) }
        if data != nil {} else if let art = tune.art, art.hasPrefix("file:"), let url = URL(string: art) {
            data = try? Data(contentsOf: url)
        } else if let url = tune.cover(size) {
            let request = await URLRequest(url: url, cachePolicy: Offline.shared.isOn ? .returnCacheDataDontLoad : .returnCacheDataElseLoad)
            data = try? await session.data(for: request).0
            // Not every picture exists in every size.
            if data.flatMap(UIImage.init) == nil, let plain = tune.art.flatMap({ URL(string: $0) }), plain != url { data = try? await session.data(from: plain).0 }
        } else if let file = tune.fileURL {
            let known = try? await AVURLAsset(url: file).load(.commonMetadata)
            data = try? await AVMetadataItem.metadataItems(from: known ?? [], filteredByIdentifier: .commonIdentifierArtwork).first?.load(.dataValue)
        }
        guard let data, let image = UIImage(data: data) else { return nil }
        let pixels = min(size * 3, max(image.size.width, image.size.height) * image.scale)
        let scale = pixels / max(1, max(image.size.width, image.size.height))
        let small = await image.byPreparingThumbnail(ofSize: CGSize(width: image.size.width * scale, height: image.size.height * scale)) ?? image
        memory.setObject(small, forKey: key(tune, size), cost: Int(pixels * pixels * 4))
        return small
    }

    /// For songs that are kept: their cover stays with them.
    static func keep(_ tune: Tune) async {
        guard let art = tune.art, let url = tune.cover(400), Beside.data("covers", art) == nil, let data = try? await session.data(from: url).0, UIImage(data: data) != nil else { return }
        Beside.keep(data, "covers", art)
    }

    private static func key(_ tune: Tune, _ size: Double) -> NSString { "\(tune.art ?? tune.id) \(Int(size))" as NSString }
}

struct CoverView: View {
    let tune: Tune
    /// How wide it's shown, in points. Nil fills what it's given and loads a large picture.
    var size: CGFloat?
    var radius: CGFloat = 10
    @State private var image: UIImage?

    private var wanted: Double { Double(size ?? 360) }
    private var symbol: String {
        switch tune.kind {
        case "artist": return "music.mic"
        case "station": return "antenna.radiowaves.left.and.right"
        case "playlist": return "music.note.list"
        case "video": return "play.rectangle"
        default: return "music.note"
        }
    }

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: tune.kind == "artist" ? 999 : radius, style: .continuous)
        // The picture never decides the size: covers of videos are wide.
        shape.fill(.white.opacity(0.08))
            .overlay {
                if let picture = image ?? Covers.ready(tune, wanted) {
                    Image(uiImage: picture).resizable().scaledToFill().transition(.opacity)
                } else {
                    Image(systemName: symbol).font(.system(size: max(14, (size ?? 220) * 0.34), weight: .light)).foregroundStyle(Theme.silver)
                }
            }
            .aspectRatio(1, contentMode: .fit)
            .clipShape(shape)
            .overlay(shape.strokeBorder(.white.opacity(0.10), lineWidth: 0.5))
            .frame(width: size, height: size)
            .accessibilityHidden(true)
            .task(id: tune.art ?? tune.id) {
                image = Covers.ready(tune, wanted)
                guard image == nil, let found = await Covers.load(tune, wanted), !Task.isCancelled else { return }
                withAnimation(.easeOut(duration: 0.26)) { image = found }
            }
    }
}

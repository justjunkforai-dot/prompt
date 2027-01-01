import AVFoundation
import SwiftUI

/// Cover pictures, kept in memory and on disk.
enum Covers {
    private static let memory: NSCache<NSString, UIImage> = { let c = NSCache<NSString, UIImage>(); c.totalCostLimit = 60 << 20; return c }()
    /// The largest picture there is of every cover, whatever size it was loaded for.
    private static let largest: NSCache<NSString, UIImage> = { let c = NSCache<NSString, UIImage>(); c.totalCostLimit = 40 << 20; return c }()
    private static let session: URLSession = {
        let settings = URLSessionConfiguration.default
        settings.urlCache = URLCache(memoryCapacity: 8 << 20, diskCapacity: 200 << 20, directory: FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("covers"))
        settings.requestCachePolicy = .returnCacheDataElseLoad
        settings.timeoutIntervalForRequest = 20
        return URLSession(configuration: settings)
    }()

    static func ready(_ tune: Tune, _ size: Double) -> UIImage? { memory.object(forKey: key(tune, size)) }

    /// The cover in any size, for until the right one is there.
    static func rough(_ tune: Tune) -> UIImage? { largest.object(forKey: name(tune) as NSString) }

    static func load(_ tune: Tune, _ size: Double) async -> UIImage? {
        if let image = ready(tune, size) { return image }
        // A larger one is already here: no need to ask the internet for a small one.
        if let near = rough(tune), side(near) >= size * 3 { return await keep(near, tune, size) }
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
        if let image = data.flatMap(UIImage.init) { return await keep(image, tune, size) }
        for still in tune.stills(size) where !Task.isCancelled {
            let request = await URLRequest(url: still, cachePolicy: Offline.shared.isOn ? .returnCacheDataDontLoad : .returnCacheDataElseLoad)
            // What isn't there is answered with a grey picture, so the number counts too.
            if let (found, answer) = try? await session.data(for: request), (answer as? HTTPURLResponse)?.statusCode == 200, let image = UIImage(data: found) { return await keep(image, tune, size) }
        }
        return nil
    }

    /// For a place somebody looks at: a cover that didn't come is asked for again, with more and more time in between. Without internet it waits for it.
    static func insist(_ tune: Tune, _ size: Double, waits: [Double] = [3, 6, 15, 40], ask: (Tune, Double) async -> UIImage? = { await Covers.load($0, $1) }) async -> UIImage? {
        if let image = await ask(tune, size) { return image }
        // What's on this iPhone is either there or not.
        guard tune.cover(size)?.scheme?.hasPrefix("http") ?? !tune.stills(size).isEmpty else { return nil }
        var tries = 0
        while tries < waits.count {
            try? await Task.sleep(nanoseconds: UInt64(waits[tries] * 1e9))
            if Task.isCancelled { return nil }
            if await Offline.shared.isOn { tries = 0; continue }
            if let image = await ask(tune, size) { return image }
            tries += 1
        }
        return nil
    }

    private static func side(_ image: UIImage) -> Double { max(image.size.width, image.size.height) * image.scale }

    private static func keep(_ image: UIImage, _ tune: Tune, _ size: Double) async -> UIImage {
        let pixels = min(size * 3, side(image))
        let scale = pixels / max(1, max(image.size.width, image.size.height))
        let small = await image.byPreparingThumbnail(ofSize: CGSize(width: image.size.width * scale, height: image.size.height * scale)) ?? image
        memory.setObject(small, forKey: key(tune, size), cost: Int(pixels * pixels * 4))
        if rough(tune).map({ side($0) < pixels }) ?? true { largest.setObject(small, forKey: name(tune) as NSString, cost: Int(pixels * pixels * 4)) }
        return small
    }

    /// For songs that are kept: their cover stays with them.
    static func keep(_ tune: Tune) async {
        guard let art = tune.art, let url = tune.cover(400), Beside.data("covers", art) == nil, let data = try? await session.data(from: url).0, UIImage(data: data) != nil else { return }
        Beside.keep(data, "covers", art)
    }

    private static func key(_ tune: Tune, _ size: Double) -> NSString { "\(name(tune)) \(Int(size))" as NSString }

    /// The same picture has the same name, whatever size its address asks for.
    static func name(_ tune: Tune) -> String {
        guard let art = tune.art else { return tune.id }
        guard art.contains("googleusercontent.com/") || art.contains("ggpht.com/"), let size = art.range(of: "=w", options: .backwards) else { return art }
        return String(art[..<size.lowerBound])
    }
}

struct CoverView: View {
    let tune: Tune
    /// How wide it's shown, in points. Nil fills what it's given and loads a large picture.
    var size: CGFloat?
    var radius: CGFloat = 10
    /// What was touched to come here: its cover is shown until this one's is there.
    var before: Tune?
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
                if let picture = image ?? Covers.ready(tune, wanted) ?? Covers.rough(tune) ?? before.flatMap(Covers.rough) {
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
                guard image == nil, let found = await Covers.insist(tune, wanted), !Task.isCancelled else { return }
                withAnimation(.easeOut(duration: 0.26)) { image = found }
            }
    }
}

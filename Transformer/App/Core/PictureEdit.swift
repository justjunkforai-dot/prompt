import ImageIO
import UIKit

/// What's to be done to a picture. It's mirrored and turned first, then straightened, then cut out, then made smaller.
struct PictureEdit: Equatable {
    enum Frame: String, CaseIterable, Identifiable {
        case free = "Free", square = "Square", classic = "4:3", wide = "16:9"
        var id: String { rawValue }
    }
    enum Corner: CaseIterable {
        case topLeft, topRight, bottomLeft, bottomRight
        var isLeft: Bool { self == .topLeft || self == .bottomLeft }
        var isTop: Bool { self == .topLeft || self == .topRight }
    }

    private static let whole = CGRect(x: 0, y: 0, width: 1, height: 1)
    /// The frame can't get smaller than this part of the picture.
    static let least: CGFloat = 0.06

    /// Quarter turns clockwise. More than a full turn counts on, so that it can be seen turning in one direction.
    var turns = 0
    var isMirrored = false
    /// Degrees clockwise. The picture grows with it, so that no corner stays empty.
    var tilt = 0.0
    /// The part that stays, from 0 to 1 in both directions, seen from the top left of the turned picture.
    var crop = PictureEdit.whole
    /// In pixels. Nil: as many as there are.
    var width: Int?
    /// Without place, camera and date.
    var isClean = false

    var quarter: Int { ((turns % 4) + 4) % 4 }
    var changesPicture: Bool { quarter != 0 || isMirrored || tilt != 0 || crop != Self.whole || width != nil }

    // MARK: Changing it

    mutating func turn() {
        turns += 1
        crop = CGRect(x: 1 - crop.maxY, y: crop.minX, width: crop.height, height: crop.width)
    }
    /// Left and right change places on the screen, whichever way the picture is turned.
    mutating func mirror() {
        turns = -turns
        isMirrored.toggle()
        tilt = -tilt
        crop.origin.x = 1 - crop.maxX
    }

    /// Width by height, as parts of the picture. Upright pictures get upright frames.
    static func ratio(_ frame: Frame, in size: CGSize) -> CGFloat? {
        guard size.width > 0, size.height > 0 else { return nil }
        let wide: CGFloat
        switch frame {
        case .free: return nil
        case .square: wide = 1
        case .classic: wide = 4.0 / 3
        case .wide: wide = 16.0 / 9
        }
        return (size.width >= size.height ? wide : 1 / wide) * size.height / size.width
    }
    /// The largest frame there's room for, in the middle.
    mutating func fit(_ ratio: CGFloat?) {
        guard let ratio else { return }
        let size = ratio >= 1 ? CGSize(width: 1, height: 1 / ratio) : CGSize(width: ratio, height: 1)
        crop = CGRect(x: (1 - size.width) / 2, y: (1 - size.height) / 2, width: size.width, height: size.height)
    }
    /// The corner across stays where it is.
    mutating func drag(_ corner: Corner, to point: CGPoint, ratio: CGFloat?) {
        let fixed = CGPoint(x: corner.isLeft ? crop.maxX : crop.minX, y: corner.isTop ? crop.maxY : crop.minY)
        let room = CGSize(width: corner.isLeft ? fixed.x : 1 - fixed.x, height: corner.isTop ? fixed.y : 1 - fixed.y)
        var wide = min(room.width, max(Self.least, corner.isLeft ? fixed.x - point.x : point.x - fixed.x))
        var high = min(room.height, max(Self.least, corner.isTop ? fixed.y - point.y : point.y - fixed.y))
        if let ratio {
            wide = max(wide, high * ratio)
            high = wide / ratio
            let shrink = min(1, room.width / wide, room.height / high)
            wide *= shrink
            high *= shrink
        }
        crop = CGRect(x: corner.isLeft ? fixed.x - wide : fixed.x, y: corner.isTop ? fixed.y - high : fixed.y, width: wide, height: high)
    }
    /// Moves the frame as far as there's picture.
    mutating func slide(_ start: CGRect, by way: CGSize) {
        crop = CGRect(x: min(max(0, start.minX + way.width), 1 - start.width), y: min(max(0, start.minY + way.height), 1 - start.height), width: start.width, height: start.height)
    }

    // MARK: Sizes

    func turned(_ size: CGSize) -> CGSize { quarter % 2 == 0 ? size : CGSize(width: size.height, height: size.width) }
    /// How much a tilted picture has to grow to fill its old shape.
    func growth(_ size: CGSize) -> CGFloat {
        guard tilt != 0, size.width > 0, size.height > 0 else { return 1 }
        let angle = abs(CGFloat(tilt)) * .pi / 180
        return cos(angle) + sin(angle) * max(size.width / size.height, size.height / size.width)
    }
    /// The frame in whole pixels of the turned picture.
    func area(_ size: CGSize) -> CGRect {
        let full = turned(size)
        let x = (crop.minX * full.width).rounded(), y = (crop.minY * full.height).rounded()
        return CGRect(x: x, y: y, width: max(1, (crop.maxX * full.width).rounded() - x), height: max(1, (crop.maxY * full.height).rounded() - y))
    }
    /// Width and height of what comes out.
    func result(_ size: CGSize) -> CGSize {
        let cut = area(size).size
        guard let width, width > 0 else { return cut }
        // Making it larger ends where the memory of a phone does.
        let most = max(cut.width, (CGFloat(80_000_000) * cut.width / cut.height).squareRoot().rounded()), wide = min(CGFloat(width), most)
        return CGSize(width: wide, height: max(1, (cut.height * wide / cut.width).rounded()))
    }

    // MARK: Doing it

    func draw(_ image: CGImage) -> CGImage? {
        guard changesPicture else { return image }
        let size = CGSize(width: image.width, height: image.height), full = turned(size), cut = area(size), out = result(size)
        let alpha: CGImageAlphaInfo = Images.hasAlpha(image) ? .premultipliedLast : .noneSkipLast
        func canvas(_ space: CGColorSpace?) -> CGContext? {
            guard let space, space.model == .rgb, space.supportsOutput else { return nil }
            return CGContext(data: nil, width: Int(out.width), height: Int(out.height), bitsPerComponent: 8, bytesPerRow: 0, space: space, bitmapInfo: alpha.rawValue)
        }
        // In its own colours, where that's possible.
        guard let c = canvas(image.colorSpace) ?? canvas(CGColorSpace(name: CGColorSpace.sRGB)) else { return nil }
        c.interpolationQuality = .high
        // From here on it's counted from the top left, in pixels of the turned picture.
        c.translateBy(x: 0, y: out.height)
        c.scaleBy(x: out.width / cut.width, y: -out.height / cut.height)
        c.translateBy(x: full.width / 2 - cut.minX, y: full.height / 2 - cut.minY)
        c.rotate(by: CGFloat(tilt) * .pi / 180)
        let larger = growth(full)
        c.scaleBy(x: larger, y: larger)
        c.rotate(by: CGFloat(quarter) * .pi / 2)
        // Pictures are drawn from the bottom up.
        c.scaleBy(x: isMirrored ? -1 : 1, y: -1)
        c.draw(image, in: CGRect(x: -size.width / 2, y: -size.height / 2, width: size.width, height: size.height))
        return c.makeImage()
    }

    /// Writes the result into `folder`. The kind of file stays the same when the app can write it.
    func save(_ url: URL, into folder: URL) async throws -> URL {
        let own = url.pathExtension.lowercased(), format = ["jpeg": "jpg", "jpe": "jpg", "jfif": "jpg", "heif": "heic", "tif": "tiff"][own] ?? own
        let stays = Images.targets.contains(format) && !["svg", "ico", "icns"].contains(format)
        if isClean, !changesPicture, stays {
            let output = folder.appendingPathComponent(url.lastPathComponent)
            if Self.strip(url, to: output) { return output }
            try? FileManager.default.removeItem(at: output)
        }
        guard let image = draw(try await Images.load(url)[0]) else { throw AppError.message("This picture couldn't be drawn.") }
        let ext = stays ? format : Images.hasAlpha(image) ? "png" : "jpg"
        let output = folder.appendingPathComponent(stays ? url.lastPathComponent : Paths.stem(url.lastPathComponent) + "." + ext)
        try await Images.write(image, to: output, ext: ext, quality: .best, details: isClean ? [:] : Self.details(url))
        return output
    }

    // MARK: What else is in the file

    private static func properties(_ url: URL) -> [CFString: Any] {
        guard let source = CGImageSourceCreateWithURL(url as CFURL, nil) else { return [:] }
        return CGImageSourceCopyPropertiesAtIndex(source, CGImageSourceGetPrimaryImageIndex(source), nil) as? [CFString: Any] ?? [:]
    }

    /// Camera, date and place, ready to be written again. The picture is upright now, and may have another size.
    private static func details(_ url: URL) -> [CFString: Any] {
        let all = properties(url)
        var kept: [CFString: Any] = [kCGImagePropertyOrientation: 1]
        for key in [kCGImagePropertyGPSDictionary, kCGImagePropertyIPTCDictionary] { if let value = all[key] { kept[key] = value } }
        if var exif = all[kCGImagePropertyExifDictionary] as? [CFString: Any] {
            exif[kCGImagePropertyExifPixelXDimension] = nil
            exif[kCGImagePropertyExifPixelYDimension] = nil
            kept[kCGImagePropertyExifDictionary] = exif
        }
        if var tiff = all[kCGImagePropertyTIFFDictionary] as? [CFString: Any] {
            tiff[kCGImagePropertyTIFFOrientation] = 1
            kept[kCGImagePropertyTIFFDictionary] = tiff
        }
        return kept
    }

    /// Whether the file says where the picture was taken, and with what.
    static func tells(_ url: URL) -> (place: Bool, camera: String?) {
        let all = properties(url), tiff = all[kCGImagePropertyTIFFDictionary] as? [CFString: Any], exif = all[kCGImagePropertyExifDictionary] as? [CFString: Any]
        let place = (all[kCGImagePropertyGPSDictionary] as? [CFString: Any])?[kCGImagePropertyGPSLatitude] != nil
        let camera = tiff?[kCGImagePropertyTIFFModel] as? String ?? exif?[kCGImagePropertyExifLensModel] as? String
        return (place, camera)
    }

    /// Takes everything out but the picture, without compressing it again. Only some formats can do that.
    private static func strip(_ url: URL, to output: URL) -> Bool {
        guard let source = CGImageSourceCreateWithURL(url as CFURL, nil), let type = CGImageSourceGetType(source), CGImageSourceGetCount(source) == 1,
              let target = CGImageDestinationCreateWithURL(output as CFURL, type, 1, nil) else { return false }
        let empty = CGImageMetadataCreateMutable()
        // Which way is up has to stay, or the picture would lie on its side.
        if let way = properties(url)[kCGImagePropertyOrientation] as? Int, way != 1 {
            CGImageMetadataSetValueMatchingImageProperty(empty, kCGImagePropertyTIFFDictionary, kCGImagePropertyTIFFOrientation, NSNumber(value: way))
        }
        guard CGImageDestinationCopyImageSource(target, source, [kCGImageDestinationMetadata: empty] as CFDictionary, nil) else { return false }
        let left = tells(output)
        return !left.place && left.camera == nil && FileManager.default.fileExists(atPath: output.path)
    }
}

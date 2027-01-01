import UIKit

/// What records are made of. Drawn once, away from the main thread.
enum Pressing {
    /// How big the label is, in parts of the width.
    static let label = 0.2
    /// The arm's picture, in parts of the cover, and what it turns around in there.
    static let armSize = CGSize(width: 0.22, height: 0.74), armPivot = CGPoint(x: 0.5, y: 0.17)

    /// Vinyl with this label, seen from above, this many pixels wide. iOS turns away widgets whose pictures are larger than they need to be.
    static func disc(_ cover: CGImage?, pixels n: Int = 1020) -> CGImage? {
        let whole = CGRect(x: 0, y: 0, width: n, height: n), middle = CGPoint(x: n / 2, y: n / 2)
        guard let c = CGContext(data: nil, width: n, height: n, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return nil }
        if let vinyl { c.draw(vinyl, in: whole) }
        let radius = CGFloat(n) * CGFloat(label), circle = CGRect(x: middle.x - radius, y: middle.y - radius, width: radius * 2, height: radius * 2)
        c.saveGState()
        c.addEllipse(in: circle)
        c.clip()
        c.setFillColor(gray: 0.2, alpha: 1)
        c.fill(circle)
        if cover == nil { paper(c, circle) }
        if let cover {
            let w = CGFloat(cover.width), h = CGFloat(cover.height), scale = radius * 2 / max(1, min(w, h))
            c.interpolationQuality = .high
            c.draw(cover, in: CGRect(x: middle.x - w * scale / 2, y: middle.y - h * scale / 2, width: w * scale, height: h * scale))
        }
        c.restoreGState()
        // A pressed edge around the label, and the hole.
        c.setStrokeColor(gray: 0, alpha: 0.55)
        let unit = CGFloat(n) / 1020
        c.setLineWidth(5 * unit)
        c.strokeEllipse(in: circle)
        c.setStrokeColor(gray: 1, alpha: 0.16)
        c.setLineWidth(1.5 * unit)
        c.strokeEllipse(in: circle.insetBy(dx: 5 * unit, dy: 5 * unit))
        for (size, gray) in [(17 * unit, 0.75), (13.5 * unit, 0.03)] as [(CGFloat, CGFloat)] {
            c.setFillColor(gray: gray, alpha: 1)
            c.fillEllipse(in: CGRect(x: middle.x - size, y: middle.y - size, width: size * 2, height: size * 2))
        }
        return c.makeImage()
    }

    /// The label of a record without a cover. It has a top and a bottom, so that one can see it turn.
    private static func paper(_ c: CGContext, _ circle: CGRect) {
        let side = circle.width, tints: [(CGFloat, CGFloat, CGFloat)] = [(0.21, 0.52, 0.95), (0.47, 0.30, 0.90), (0.86, 0.33, 0.56)]
        let colours = tints.map { CGColor(red: $0.0 * 0.72, green: $0.1 * 0.72, blue: $0.2 * 0.72, alpha: 1) }
        if let fade = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: colours as CFArray, locations: nil) {
            c.drawLinearGradient(fade, start: CGPoint(x: circle.minX, y: circle.maxY), end: CGPoint(x: circle.maxX, y: circle.minY), options: [])
        }
        c.saveGState()
        // Letters and signs are drawn from the top.
        c.translateBy(x: circle.minX, y: circle.maxY)
        c.scaleBy(x: 1, y: -1)
        UIGraphicsPushContext(c)
        let white = UIColor(white: 1, alpha: 0.88)
        if let note = UIImage(systemName: "music.note", withConfiguration: UIImage.SymbolConfiguration(pointSize: side * 0.20, weight: .semibold))?.withTintColor(white, renderingMode: .alwaysOriginal) {
            let high = side * 0.24, wide = high * note.size.width / max(1, note.size.height)
            note.draw(in: CGRect(x: (side - wide) / 2, y: side * 0.13, width: wide, height: high))
        }
        let words = NSAttributedString(string: "TRANSFORMER", attributes: [.font: UIFont.systemFont(ofSize: side * 0.072, weight: .bold), .foregroundColor: white, .kern: side * 0.008])
        let size = words.size()
        words.draw(at: CGPoint(x: (side - size.width) / 2, y: side * 0.66))
        UIColor(white: 1, alpha: 0.4).setFill()
        c.fill(CGRect(x: side * 0.32, y: side * 0.78, width: side * 0.36, height: max(1, side * 0.006)))
        UIGraphicsPopContext()
        c.restoreGState()
    }

    /// Only the middle of a record, and small: many of them lie on top of each other when it turns in steps.
    static func middle(of disc: CGImage, pixels n: Int = 160) -> CGImage? {
        guard let c = CGContext(data: nil, width: n, height: n, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return nil }
        let whole = CGFloat(n) / CGFloat(label * 2), away = (CGFloat(n) - whole) / 2
        c.addEllipse(in: CGRect(x: 0, y: 0, width: n, height: n))
        c.clip()
        c.interpolationQuality = .high
        c.draw(disc, in: CGRect(x: away, y: away, width: whole, height: whole))
        return c.makeImage()
    }

    /// The last few, for widgets: a song shows its record again for each step of the needle, and iOS doesn't give them much memory.
    private static let kept: NSCache<NSString, CGImage> = { let kept = NSCache<NSString, CGImage>(); kept.countLimit = 2; return kept }()
    static func disc(from data: Data?, named name: String, pixels: Int) -> CGImage? {
        let key = "\(name) \(data?.count ?? 0) \(data?.suffix(64).hashValue ?? 0) \(pixels)" as NSString
        if let known = kept.object(forKey: key) { return known }
        guard let new = autoreleasepool(invoking: { disc(data.flatMap { UIImage(data: $0)?.cgImage }, pixels: pixels) }) else { return nil }
        kept.setObject(new, forKey: key)
        return new
    }

    /// The grooves, with the gaps between the songs.
    private static let vinyl: CGImage? = {
        let n = 1020, middle = CGFloat(n) / 2, edge = middle - 3
        guard let c = CGContext(data: nil, width: n, height: n, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return nil }
        func ring(_ r: CGFloat, _ gray: CGFloat, _ alpha: CGFloat, _ width: CGFloat) {
            c.setStrokeColor(gray: gray, alpha: alpha)
            c.setLineWidth(width)
            c.strokeEllipse(in: CGRect(x: middle - r, y: middle - r, width: r * 2, height: r * 2))
        }
        c.setFillColor(gray: 0.045, alpha: 1)
        c.fillEllipse(in: CGRect(x: middle - edge, y: middle - edge, width: edge * 2, height: edge * 2))
        var luck: UInt32 = 7
        var r = CGFloat(n) * 0.232
        while r < edge - 16 {
            luck = luck &* 1_103_515_245 &+ 12345
            let loud = CGFloat((luck >> 16) & 255) / 255
            ring(r, 1, 0.022 + 0.06 * loud, 1)
            r += 2.6
        }
        for gap in [0.292, 0.351, 0.402, 0.449] as [CGFloat] { ring(CGFloat(n) * gap, 0.02, 1, 5); ring(CGFloat(n) * gap + 3, 1, 0.09, 1) }
        ring(edge - 7, 0.09, 1, 9)
        ring(edge - 1.5, 1, 0.20, 2)
        return c.makeImage()
    }()

    /// Two fans of light that stay where the lamp is while the record turns under them.
    static let gloss: CGImage? = {
        let n = 512, half = Double(n) / 2
        var bytes = [UInt8](repeating: 0, count: n * n * 4)
        for y in 0..<n { for x in 0..<n {
            let dx = Double(x) + 0.5 - half, dy = Double(y) + 0.5 - half, r = (dx * dx + dy * dy).squareRoot() / Double(n)
            guard r > label + 0.004, r < 0.493 else { continue }
            let turn = atan2(dy, dx) + 0.72
            let narrow = pow(abs(cos(turn)), 26.0), wide = pow(abs(cos(turn + 0.12)), 6.0), cross = pow(abs(sin(turn)), 40.0)
            let edge = min(1, (0.493 - r) / 0.012, (r - label - 0.004) / 0.012)
            let light = (narrow * 0.27 + wide * 0.085 + cross * 0.05) * edge * (0.75 + r * 0.6)
            let value = UInt8(max(0, min(255, light * 255)))
            for c in 0..<4 { bytes[(y * n + x) * 4 + c] = value }
        } }
        return bytes.withUnsafeMutableBytes { CGContext(data: $0.baseAddress, width: n, height: n, bitsPerComponent: 8, bytesPerRow: n * 4, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)?.makeImage() }
    }()

    /// The arm, pointing straight down.
    static let arm: CGImage? = {
        let size = CGSize(width: armSize.width * 1020, height: armSize.height * 1020), look = UIGraphicsImageRendererFormat()
        look.scale = 1
        return UIGraphicsImageRenderer(size: size, format: look).image { drawing in
            let c = drawing.cgContext, x = size.width * armPivot.x, y = size.height * armPivot.y, needle = y + 0.56 * 1020
            func metal(_ path: CGPath, _ width: CGFloat) {
                // Dark edges and a bright line along the middle make it round.
                for (part, gray) in [(1.0, 0.24), (0.78, 0.52), (0.5, 0.80), (0.2, 0.97)] as [(CGFloat, CGFloat)] {
                    c.setStrokeColor(gray: gray, alpha: 1)
                    c.setLineWidth(width * part)
                    c.addPath(path)
                    c.strokePath()
                }
            }
            c.setLineCap(.round)
            c.setLineJoin(.round)
            c.setShadow(offset: CGSize(width: -9, height: 14), blur: 16, color: UIColor.black.withAlphaComponent(0.6).cgColor)
            c.beginTransparencyLayer(auxiliaryInfo: nil)
            let tube = CGMutablePath()
            tube.move(to: CGPoint(x: x, y: y - 62))
            tube.addLine(to: CGPoint(x: x, y: y + 330))
            tube.addQuadCurve(to: CGPoint(x: x - 7, y: needle - 74), control: CGPoint(x: x + 6, y: y + 440))
            metal(tube, 13)
            // The weight at its end
            let weight = CGRect(x: x - 23, y: y - 112, width: 46, height: 62)
            for (inset, gray) in [(0.0, 0.16), (4, 0.30), (12, 0.44), (19, 0.58)] as [(CGFloat, CGFloat)] {
                c.setFillColor(gray: gray, alpha: 1)
                c.addPath(CGPath(roundedRect: weight.insetBy(dx: inset, dy: min(3, inset)), cornerWidth: 5, cornerHeight: 5, transform: nil))
                c.fillPath()
            }
            // The head with the needle
            c.saveGState()
            c.translateBy(x: x - 8, y: needle - 40)
            c.rotate(by: 0.16)
            c.setFillColor(gray: 0.10, alpha: 1)
            c.addPath(CGPath(roundedRect: CGRect(x: -17, y: -38, width: 34, height: 78), cornerWidth: 7, cornerHeight: 7, transform: nil))
            c.fillPath()
            c.setFillColor(gray: 0.86, alpha: 1)
            c.addPath(CGPath(roundedRect: CGRect(x: -17, y: -38, width: 34, height: 9), cornerWidth: 3, cornerHeight: 3, transform: nil))
            c.fillPath()
            c.setFillColor(gray: 0.32, alpha: 1)
            c.fill(CGRect(x: -10, y: -20, width: 20, height: 2.5))
            c.fill(CGRect(x: -10, y: -12, width: 20, height: 2.5))
            c.restoreGState()
            // What it turns on
            for (r, gray) in [(40.0, 0.20), (36, 0.34), (24, 0.13), (17, 0.72), (12, 0.90)] as [(CGFloat, CGFloat)] {
                c.setFillColor(gray: gray, alpha: 1)
                c.fillEllipse(in: CGRect(x: x - r, y: y - r, width: r * 2, height: r * 2))
            }
            c.endTransparencyLayer()
        }.cgImage
    }()
}

import ImageIO
import PDFKit
import UIKit
import UniformTypeIdentifiers
import Vision

enum Images {
    /// Formats Apple's encoders write. Which ones exist depends on the iOS version, so ask.
    private static let system: [String: String] = {
        let all = ["jpg": "public.jpeg", "png": "public.png", "heic": "public.heic", "tiff": "public.tiff", "gif": "com.compuserve.gif",
                   "bmp": "com.microsoft.bmp", "avif": "public.avif", "psd": "com.adobe.photoshop-image"]
        let available = Set(CGImageDestinationCopyTypeIdentifiers() as? [String] ?? [])
        return all.filter { available.contains($0.value) }
    }()
    private static let ffmpeg = ["webp", "jp2", "tga", "ppm", "pgm", "pbm", "pam", "pcx", "sgi", "ras", "xbm", "xwd", "qoi", "exr", "hdr",
                                 "wbmp", "fits", "dpx", "jls", "pfm", "phm", "apng"]
    static let targets = ["jpg", "png", "heic", "webp", "gif", "tiff", "bmp", "avif", "ico", "icns", "svg", "psd"].filter {
        system[$0] != nil || ["webp", "ico", "icns", "svg"].contains($0)
    } + ffmpeg.dropFirst()

    // MARK: Reading

    /// Every page of a picture file (several for multi-page TIFFs), upright.
    static func load(_ url: URL) async throws -> [CGImage] {
        if url.pathExtension.lowercased() == "svg" {
            return [try await WebRenderer.svg(url)]
        }
        if let images = decode(url), !images.isEmpty { return images }
        // Not something iOS knows: let FFmpeg try.
        let png = try Paths.temporary().appendingPathComponent("image.png")
        // FFmpeg labels DPX as linear light, which would make ordinary pictures look washed out.
        let colour = url.pathExtension.lowercased() == "dpx" ? ["-vf", "setparams=color_trc=iec61966-2-1"] : []
        do { try await Media.ffmpeg(["-i", url.path] + colour + ["-frames:v", "1", "-update", "1", png.path]) }
        catch is CancellationError { throw CancellationError() }
        catch { throw AppError.message("This picture couldn't be read. It may be damaged.") }
        guard let images = decode(png), !images.isEmpty else { throw AppError.message("This picture couldn't be read. It may be damaged.") }
        return images
    }

    private static func decode(_ url: URL) -> [CGImage]? {
        guard let source = CGImageSourceCreateWithURL(url as CFURL, nil), let type = CGImageSourceGetType(source) as String? else { return nil }
        let count = type == "public.tiff" ? CGImageSourceGetCount(source) : 1
        return (0..<count).compactMap { i in
            let index = count == 1 ? CGImageSourceGetPrimaryImageIndex(source) : i
            guard let p = CGImageSourceCopyPropertiesAtIndex(source, index, nil) as? [CFString: Any],
                  let w = p[kCGImagePropertyPixelWidth] as? Int, let h = p[kCGImagePropertyPixelHeight] as? Int, w > 0, h > 0 else { return nil }
            // Going through the thumbnail API at full size is what applies the camera's rotation flag.
            return CGImageSourceCreateThumbnailAtIndex(source, index, [
                kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true,
                kCGImageSourceThumbnailMaxPixelSize: min(16384, max(w, h)),
            ] as CFDictionary)
        }
    }

    /// One picture that iOS opens by itself.
    static func isSingle(_ url: URL) -> Bool {
        guard url.pathExtension.lowercased() != "svg", let source = CGImageSourceCreateWithURL(url as CFURL, nil), let type = CGImageSourceGetType(source) as String? else { return false }
        guard type != "public.tiff" || CGImageSourceGetCount(source) == 1 else { return false }
        let info = CGImageSourceCopyPropertiesAtIndex(source, CGImageSourceGetPrimaryImageIndex(source), nil) as? [CFString: Any]
        return info?[kCGImagePropertyPixelWidth] is Int
    }
    static func first(_ url: URL) -> CGImage? { decode(url)?.first }

    static func isAnimated(_ url: URL) -> Bool {
        guard url.pathExtension.lowercased() == "gif", let s = CGImageSourceCreateWithURL(url as CFURL, nil) else { return false }
        return CGImageSourceGetCount(s) > 1
    }

    // MARK: Drawing

    static func resized(_ image: CGImage, width: Int, height: Int, opaque: Bool = false) -> CGImage? {
        draw(width, height, opaque) { c in
            let scale = min(CGFloat(width) / CGFloat(image.width), CGFloat(height) / CGFloat(image.height))
            let w = CGFloat(image.width) * scale, h = CGFloat(image.height) * scale
            c.interpolationQuality = .high
            c.draw(image, in: CGRect(x: (CGFloat(width) - w) / 2, y: (CGFloat(height) - h) / 2, width: w, height: h))
        }
    }

    static func draw(_ width: Int, _ height: Int, _ opaque: Bool, _ body: (CGContext) -> Void) -> CGImage? {
        guard let c = CGContext(data: nil, width: max(1, width), height: max(1, height), bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpace(name: CGColorSpace.sRGB)!,
                                bitmapInfo: opaque ? CGImageAlphaInfo.noneSkipLast.rawValue : CGImageAlphaInfo.premultipliedLast.rawValue) else { return nil }
        if opaque { c.setFillColor(CGColor(red: 1, green: 1, blue: 1, alpha: 1)); c.fill(CGRect(x: 0, y: 0, width: width, height: height)) }
        body(c)
        return c.makeImage()
    }

    static func hasAlpha(_ image: CGImage) -> Bool { ![.none, .noneSkipFirst, .noneSkipLast].contains(image.alphaInfo) }

    static func pages(of pdf: Data, pixels: CGFloat, opaque: Bool) throws -> [CGImage] {
        guard let doc = PDFDocument(data: pdf) else { throw AppError.message("The page couldn't be drawn.") }
        return (0..<doc.pageCount).compactMap { i in doc.page(at: i).flatMap { render($0, pixels: pixels, opaque: opaque) } }
    }

    static func render(_ page: PDFPage, pixels: CGFloat, opaque: Bool = true) -> CGImage? {
        let box = page.bounds(for: .cropBox)
        let turned = page.rotation % 180 != 0
        let size = turned ? CGSize(width: box.height, height: box.width) : box.size
        guard size.width > 0, size.height > 0 else { return nil }
        let scale = pixels / max(size.width, size.height)
        return draw(Int(size.width * scale), Int(size.height * scale), opaque) { c in
            c.scaleBy(x: scale, y: scale)
            page.draw(with: .cropBox, to: c)
        }
    }

    // MARK: Writing

    /// `details` are what else is written in the file, like the camera and the place, for the formats of the system.
    static func write(_ image: CGImage, to url: URL, ext: String, quality: Quality, details: [CFString: Any] = [:]) async throws {
        let failure = AppError.message("This picture couldn't be saved as .\(ext).")
        if let type = system[ext] {
            var image = image
            // These can't be see-through: put the picture on white instead of black.
            if ["jpg", "bmp"].contains(ext), hasAlpha(image), let flat = resized(image, width: image.width, height: image.height, opaque: true) { image = flat }
            guard let out = CGImageDestinationCreateWithURL(url as CFURL, type as CFString, 1, nil) else { throw failure }
            let level = quality == .small ? 0.5 : quality == .balanced ? 0.8 : 0.95
            CGImageDestinationAddImage(out, image, details.merging([kCGImageDestinationLossyCompressionQuality: level]) { _, new in new } as CFDictionary)
            guard CGImageDestinationFinalize(out) else { throw failure }
            return
        }
        switch ext {
        case "svg":
            guard let png = pngData(image) else { throw failure }
            let svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" width=\"\(image.width)\" height=\"\(image.height)\" viewBox=\"0 0 \(image.width) \(image.height)\"><image width=\"\(image.width)\" height=\"\(image.height)\" xlink:href=\"data:image/png;base64,\(png.base64EncodedString())\"/></svg>"
            try Data(svg.utf8).write(to: url)
        case "ico":
            let icons = [16, 32, 48, 256].compactMap { s in resized(image, width: s, height: s).flatMap(pngData).map { (s, $0) } }
            var file = LittleEndian()
            file.add16(0, 1, icons.count)
            var offset = 6 + 16 * icons.count
            for (size, png) in icons {
                file.add8(size, size, 0, 0)  // 256 is written as 0
                file.add16(1, 32)
                file.add32(png.count, offset)
                offset += png.count
            }
            for (_, png) in icons { file.data.append(png) }
            try file.data.write(to: url)
        case "icns":
            func be32(_ n: Int) -> Data { withUnsafeBytes(of: UInt32(n).bigEndian) { Data($0) } }
            var body = Data()
            for (code, size) in [("ic07", 128), ("ic08", 256), ("ic09", 512), ("ic10", 1024)] {
                guard let png = resized(image, width: size, height: size).flatMap(pngData) else { continue }
                body.append(Data(code.utf8))
                body.append(be32(png.count + 8))
                body.append(png)
            }
            var file = Data("icns".utf8)
            file.append(be32(body.count + 8))
            file.append(body)
            try file.write(to: url)
        default:
            guard ffmpeg.contains(ext), let png = pngData(image) else { throw AppError.message("Pictures can't become .\(ext).") }
            let temp = try Paths.temporary().appendingPathComponent("in.png")
            try png.write(to: temp)
            var args = ["-i", temp.path, "-frames:v", "1", "-update", "1"]
            if ext == "webp" { args += ["-c:v", "libwebp", "-q:v", quality == .small ? "50" : quality == .balanced ? "80" : "95"] }
            if ext == "jp2" { args += ["-q:v", quality == .small ? "12" : quality == .balanced ? "5" : "1"] }
            if ext == "apng" { args = Array(args.dropLast(2)) + ["-plays", "0"] }
            try await Media.ffmpeg(args + [url.path])
        }
    }

    static func pngData(_ image: CGImage) -> Data? { UIImage(cgImage: image).pngData() }

    /// One page per picture, each page the size of its picture.
    /// Pages are asked for one at a time: a hundred of them at once wouldn't fit in memory.
    static func pdf(count: Int, to url: URL, image: (Int) -> CGImage?) throws {
        var box = CGRect.zero
        guard let c = CGContext(url as CFURL, mediaBox: &box, nil) else { throw AppError.message("The PDF couldn't be created.") }
        for i in 0..<count {
            try Task.checkCancellation()
            try autoreleasepool {
                guard let picture = image(i) else { throw AppError.message("Page \(i + 1) couldn't be drawn.") }
                // Fit into an A4-ish size so pages print sensibly.
                let scale = min(1, 842 / CGFloat(max(picture.width, picture.height)))
                var page = CGRect(x: 0, y: 0, width: CGFloat(picture.width) * scale, height: CGFloat(picture.height) * scale)
                c.beginPage(mediaBox: &page)
                c.draw(picture, in: page)
                c.endPage()
            }
        }
        c.closePDF()
    }

    // MARK: Text recognition

    static func recognizeText(_ image: CGImage) throws -> String {
        let request = VNRecognizeTextRequest()
        request.recognitionLevel = .accurate
        request.usesLanguageCorrection = true
        if #available(iOS 16.0, *) { request.automaticallyDetectsLanguage = true }
        try VNImageRequestHandler(cgImage: image).perform([request])
        var lines: [String] = [], last: CGRect?
        for o in request.results ?? [] {
            guard let text = o.topCandidates(1).first?.string else { continue }
            // A clear vertical gap means a new paragraph.
            if let last, last.minY - o.boundingBox.maxY > o.boundingBox.height * 0.9 { lines.append("") }
            lines.append(text)
            last = o.boundingBox
        }
        return lines.joined(separator: "\n")
    }
}

/// PowerPoint files with one full-slide picture per slide.
enum Slides {
    static func write(count pageCount: Int, to url: URL, image picture: (Int) -> CGImage?) throws {
        guard pageCount > 0, let first = picture(0) else { throw AppError.message("There was nothing to put on the slides.") }
        let head = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
        let ns = "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\""
        let rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships", pkg = "http://schemas.openxmlformats.org/package/2006"
        let ct = "application/vnd.openxmlformats-officedocument"
        let longest = 12_192_000.0
        let scale = longest / Double(max(first.width, first.height))
        let width = max(914_400, Int(Double(first.width) * scale)), height = max(914_400, Int(Double(first.height) * scale))
        let empty = "<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>"
        func rels(_ list: [(String, String, String)]) -> String {
            "<Relationships xmlns=\"\(pkg)/relationships\">" + list.map { "<Relationship Id=\"\($0.0)\" Type=\"\(rel)/\($0.1)\" Target=\"\($0.2)\"/>" }.joined() + "</Relationships>"
        }
        var parts: [(String, String)] = [], media: [(String, Data, Bool)] = []
        for i in 0..<pageCount {
            try Task.checkCancellation()
            // Only the compressed page is kept, or long documents wouldn't fit in memory.
            let page = autoreleasepool { () -> (width: Int, height: Int, jpg: Data)? in
                guard let image = picture(i), let flat = Images.hasAlpha(image) ? Images.resized(image, width: image.width, height: image.height, opaque: true) : image,
                      let jpg = UIImage(cgImage: flat).jpegData(compressionQuality: 0.88) else { return nil }
                return (image.width, image.height, jpg)
            }
            guard let image = page else { throw AppError.message("Page \(i + 1) couldn't be drawn.") }
            let fit = min(Double(width) / Double(image.width), Double(height) / Double(image.height))
            let w = Int(Double(image.width) * fit), h = Int(Double(image.height) * fit), n = media.count + 1
            media.append(("ppt/media/image\(n).jpg", image.jpg, true))
            parts.append(("ppt/slides/slide\(n).xml", "<p:sld \(ns)><p:cSld><p:spTree>\(empty)<p:pic><p:nvPicPr><p:cNvPr id=\"2\" name=\"Page \(n)\"/><p:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></p:cNvPicPr><p:nvPr/></p:nvPicPr><p:blipFill><a:blip r:embed=\"rId2\"/><a:stretch><a:fillRect/></a:stretch></p:blipFill><p:spPr><a:xfrm><a:off x=\"\((width - w) / 2)\" y=\"\((height - h) / 2)\"/><a:ext cx=\"\(w)\" cy=\"\(h)\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr></p:pic></p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>"))
            parts.append(("ppt/slides/_rels/slide\(n).xml.rels", rels([("rId1", "slideLayout", "../slideLayouts/slideLayout1.xml"), ("rId2", "image", "../media/image\(n).jpg")])))
        }
        let count = media.count
        func color(_ name: String, _ hex: String) -> String { "<a:\(name)><a:srgbClr val=\"\(hex)\"/></a:\(name)>" }
        let palette: [(String, String)] = [("dk1", "000000"), ("lt1", "FFFFFF"), ("dk2", "44546A"), ("lt2", "E7E6E6"), ("accent1", "4472C4"), ("accent2", "ED7D31"),
                                           ("accent3", "A5A5A5"), ("accent4", "FFC000"), ("accent5", "5B9BD5"), ("accent6", "70AD47"), ("hlink", "0563C1"), ("folHlink", "954F72")]
        let colors = palette.map { color($0.0, $0.1) }.joined()
        let fonts = ["majorFont", "minorFont"].map { "<a:\($0)><a:latin typeface=\"Calibri\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:\($0)>" }.joined()
        let fill = "<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>"
        let fills = fill + fill + fill
        let lines = String(repeating: "<a:ln w=\"6350\">\(fill)</a:ln>", count: 3)
        let effects = String(repeating: "<a:effectStyle><a:effectLst/></a:effectStyle>", count: 3)
        let theme = "<a:theme xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" name=\"Plain\"><a:themeElements><a:clrScheme name=\"Plain\">\(colors)</a:clrScheme><a:fontScheme name=\"Plain\">\(fonts)</a:fontScheme><a:fmtScheme name=\"Plain\"><a:fillStyleLst>\(fills)</a:fillStyleLst><a:lnStyleLst>\(lines)</a:lnStyleLst><a:effectStyleLst>\(effects)</a:effectStyleLst><a:bgFillStyleLst>\(fills)</a:bgFillStyleLst></a:fmtScheme></a:themeElements></a:theme>"
        var overrides: [(String, String)] = [("presentation", "presentationml.presentation.main"), ("slideMasters/slideMaster1", "presentationml.slideMaster"),
                                             ("slideLayouts/slideLayout1", "presentationml.slideLayout"), ("theme/theme1", "theme")]
        var slideIds = "", links: [(String, String, String)] = [("rId1", "slideMaster", "slideMasters/slideMaster1.xml")]
        for i in 0..<count {
            overrides.append(("slides/slide\(i + 1)", "presentationml.slide"))
            slideIds += "<p:sldId id=\"\(256 + i)\" r:id=\"rId\(i + 2)\"/>"
            links.append(("rId\(i + 2)", "slide", "slides/slide\(i + 1).xml"))
        }
        links.append(("rId\(count + 2)", "theme", "theme/theme1.xml"))
        let types = overrides.map { "<Override PartName=\"/ppt/\($0.0).xml\" ContentType=\"\(ct).\($0.1)+xml\"/>" }.joined()
        let clrMap = (["bg1=\"lt1\"", "tx1=\"dk1\"", "bg2=\"lt2\"", "tx2=\"dk2\"", "hlink=\"hlink\"", "folHlink=\"folHlink\""] + (1...6).map { "accent\($0)=\"accent\($0)\"" }).joined(separator: " ")
        let fixed: [(String, String)] = [
            ("[Content_Types].xml", "<Types xmlns=\"\(pkg)/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Default Extension=\"jpg\" ContentType=\"image/jpeg\"/>\(types)</Types>"),
            ("_rels/.rels", rels([("rId1", "officeDocument", "ppt/presentation.xml")])),
            ("ppt/presentation.xml", "<p:presentation \(ns)><p:sldMasterIdLst><p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/></p:sldMasterIdLst><p:sldIdLst>\(slideIds)</p:sldIdLst><p:sldSz cx=\"\(width)\" cy=\"\(height)\"/><p:notesSz cx=\"6858000\" cy=\"9144000\"/></p:presentation>"),
            ("ppt/_rels/presentation.xml.rels", rels(links)),
            ("ppt/slideMasters/slideMaster1.xml", "<p:sldMaster \(ns)><p:cSld><p:bg><p:bgPr><a:solidFill><a:srgbClr val=\"FFFFFF\"/></a:solidFill><a:effectLst/></p:bgPr></p:bg><p:spTree>\(empty)</p:spTree></p:cSld><p:clrMap \(clrMap)/><p:sldLayoutIdLst><p:sldLayoutId id=\"2147483649\" r:id=\"rId1\"/></p:sldLayoutIdLst></p:sldMaster>"),
            ("ppt/slideMasters/_rels/slideMaster1.xml.rels", rels([("rId1", "slideLayout", "../slideLayouts/slideLayout1.xml"), ("rId2", "theme", "../theme/theme1.xml")])),
            ("ppt/slideLayouts/slideLayout1.xml", "<p:sldLayout \(ns) type=\"blank\"><p:cSld name=\"Blank\"><p:spTree>\(empty)</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>"),
            ("ppt/slideLayouts/_rels/slideLayout1.xml.rels", rels([("rId1", "slideMaster", "../slideMasters/slideMaster1.xml")])),
            ("ppt/theme/theme1.xml", theme),
        ]
        parts = fixed + parts
        try Archive.zip(url, entries: parts.map { ($0.0, Data((head + $0.1).utf8), false) } + media)
    }
}

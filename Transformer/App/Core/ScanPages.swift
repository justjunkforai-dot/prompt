import UIKit

/// Photos of paper on their way into a PDF.
enum ScanPages {
    /// "Scan 2026-12-31 14.05.pdf": sorts by time, and has nothing in it that a file name can't have.
    static func name(_ date: Date = Date()) -> String {
        let format = DateFormatter()
        format.locale = Locale(identifier: "en_US_POSIX")
        format.dateFormat = "yyyy-MM-dd HH.mm"
        return "Scan \(format.string(from: date)).pdf"
    }

    /// Upright, and as sharp as print needs it: a page straight from the camera takes 5 to 10 MB.
    static func write(_ picture: UIImage, to url: URL) throws {
        let long = max(picture.size.width, picture.size.height) * picture.scale
        guard long > 0 else { throw AppError.message("A page couldn't be read.") }
        let scale = min(1, 2600 / long) * picture.scale, size = CGSize(width: max(1, (picture.size.width * scale).rounded()), height: max(1, (picture.size.height * scale).rounded()))
        let format = UIGraphicsImageRendererFormat()
        (format.scale, format.opaque) = (1, true)
        let data = UIGraphicsImageRenderer(size: size, format: format).jpegData(withCompressionQuality: 0.75) { _ in picture.draw(in: CGRect(origin: .zero, size: size)) }
        try data.write(to: url)
    }

    static func join(_ pages: [URL], to url: URL) throws {
        try Images.pdf(count: pages.count, to: url) { n in
            // Made from the JPEG itself, a page goes into the PDF as it is.
            CGDataProvider(url: pages[n] as CFURL).flatMap { CGImage(jpegDataProviderSource: $0, decode: nil, shouldInterpolate: true, intent: .defaultIntent) }
        }
    }
}

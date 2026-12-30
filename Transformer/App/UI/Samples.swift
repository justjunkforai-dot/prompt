#if DEBUG
import UIKit

/// Fills the app with a few files for the screen tests. Not part of the installable app.
enum Samples {
    /// A plain note as a WAV file.
    static func tone(seconds: Double, pitch: Double) -> Data {
        let rate = 22050, count = Int(seconds * Double(rate))
        var data = Data("RIFF".utf8)
        func add<T: FixedWidthInteger>(_ value: T) { withUnsafeBytes(of: value.littleEndian) { data.append(contentsOf: $0) } }
        add(UInt32(36 + count * 2)); data += Data("WAVEfmt ".utf8)
        add(UInt32(16)); add(UInt16(1)); add(UInt16(1)); add(UInt32(rate)); add(UInt32(rate * 2)); add(UInt16(2)); add(UInt16(16))
        data += Data("data".utf8); add(UInt32(count * 2))
        for n in 0..<count { add(Int16(sin(Double(n) * 2 * .pi * pitch / Double(rate)) * 6000)) }
        return data
    }

    static func prepareIfAsked() {
        let arguments = ProcessInfo.processInfo.arguments
        guard arguments.contains("-samples") || arguments.contains("-empty") else { return }
        let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        for name in ["music.json", "queue.json", "taste.json", "for-you.json"] { try? FileManager.default.removeItem(at: support.appendingPathComponent(name)) }
        for name in ["music-part", "autoplay", "flow-mood", "even-loudness", "crossfade", "kept-lists", "offline-mode", "smart-downloads", "sound-quality", "equalizer"] { UserDefaults.standard.removeObject(forKey: name) }
        let fm = FileManager.default, home = Paths.documents
        for url in (try? fm.contentsOfDirectory(at: home, includingPropertiesForKeys: nil)) ?? [] { try? fm.removeItem(at: url) }
        guard arguments.contains("-samples") else { return }
        let photo = UIGraphicsImageRenderer(size: CGSize(width: 900, height: 600)).image { c in
            let colors = [UIColor(red: 0.13, green: 0.17, blue: 0.27, alpha: 1), UIColor(red: 0.93, green: 0.62, blue: 0.42, alpha: 1)].map(\.cgColor) as CFArray
            c.cgContext.drawLinearGradient(CGGradient(colorsSpace: nil, colors: colors, locations: nil)!, start: .zero, end: CGPoint(x: 0, y: 600), options: [])
            UIColor(red: 1, green: 0.9, blue: 0.75, alpha: 1).setFill()
            c.cgContext.fillEllipse(in: CGRect(x: 560, y: 260, width: 130, height: 130))
        }
        try? photo.jpegData(compressionQuality: 0.9)?.write(to: home.appendingPathComponent("Photo.jpg"))
        let doc = RichDoc.markdown("# Quarterly report\n\nSales grew in **every region**, led by the north.\n\n- Tea: up 12%\n- Coffee: up 30%\n\n| Region | Total |\n|---|---|\n| North | 4,200 |\n| South | 3,100 |\n")
        try? doc.write(to: home.appendingPathComponent("Report.docx"), ext: "docx")
        try? Data("Name,Amount\nTea,12\nCoffee,30\n".utf8).write(to: home.appendingPathComponent("Budget.csv"))
        try? Data("Shopping\n\nMilk, bread, lemons\n".utf8).write(to: home.appendingPathComponent("Notes.txt"))
        try? fm.createDirectory(at: home.appendingPathComponent("Songs"), withIntermediateDirectories: true)
        for (name, pitch) in [("Morning Light", 262.0), ("Harbour", 330), ("Night Train", 392)] {
            try? tone(seconds: 40, pitch: pitch).write(to: home.appendingPathComponent("Songs/\(name).wav"))
        }
        try? fm.createDirectory(at: home.appendingPathComponent("Projects"), withIntermediateDirectories: true)
        let jpg = photo.jpegData(compressionQuality: 0.7) ?? Data()
        try? Archive.zip(home.appendingPathComponent("Holiday.zip"), entries: (1...6).map { ("Holiday/Day \($0)/IMG_\(1000 + $0 * 7).jpg", jpg, true) } + [("Holiday/itinerary.txt", Data("Day 1".utf8), false)])
    }
}
#endif

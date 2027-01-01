#if DEBUG
import SwiftUI
import WidgetKit

/// For the tests: what the app and its widgets did and when, where the script that runs the tests finds it.
enum Diary {
    private static let start: DateFormatter = { let words = DateFormatter(); words.dateFormat = "HH:mm:ss.SSS"; return words }()
    static func note(_ text: String) {
        let line = Data("\(start.string(from: Date())) \(text)\n".utf8), place = URL(fileURLWithPath: "/tmp/results/feed.txt")
        guard let pen = try? FileHandle(forWritingTo: place) else { try? line.write(to: place); return }
        defer { try? pen.close() }
        _ = try? pen.seekToEnd()
        try? pen.write(contentsOf: line)
    }
}

/// For the tests: several ways to turn something in a widget, side by side. Which of them really do depends on the iOS.
@available(iOS 18.0, *)
struct SpinLab: View {
    let now: Board.Now?

    private static var door: URL? { Mailbox.folder?.appendingPathComponent("lab") }
    static var isOpen: Bool { door.map { FileManager.default.fileExists(atPath: $0.path) } ?? false }
    static func open(_ on: Bool) { if let door { if on { try? Data().write(to: door) } else { try? FileManager.default.removeItem(at: door) } } }

    static let names = ["hand 1.8", "hand 60", "ideal 1.8", "ideal 60", "shape 1.8", "table", "timer", "blink", "hand 10"]
    private static let side: CGFloat = 96
    private static let picture: CGImage? = UIGraphicsImageRenderer(size: CGSize(width: side, height: side)).image { page in
        UIColor.darkGray.setFill()
        page.cgContext.fillEllipse(in: CGRect(x: 0, y: 0, width: side, height: side))
        UIColor.orange.setFill()
        page.fill(CGRect(x: side * 0.44, y: 4, width: side * 0.12, height: side * 0.42))
    }.cgImage

    var body: some View {
        LazyVGrid(columns: Array(repeating: GridItem(.fixed(Self.side), spacing: 12), count: 3), spacing: 12) {
            ForEach(Self.names.indices, id: \.self) { n in cell(n).frame(width: Self.side, height: Self.side) }
        }
    }

    @ViewBuilder private func cell(_ n: Int) -> some View {
        switch n {
        case 0: plain.turns(try? Spin.hand(every: 1.8))
        case 1: plain.turns(try? Spin.hand(every: 60))
        case 2: plain.turns(try? Spin.hand(every: 1.8, ideal: true))
        case 3: plain.turns(try? Spin.hand(every: 60, ideal: true))
        case 4: ZStack(alignment: .top) { Circle().fill(.gray); Rectangle().fill(.yellow).frame(width: 12, height: 40) }.turns(try? Spin.hand(every: 1.8))
        case 5: if let now { Turntable(now: now, side: Self.side, pixels: 300) }
        case 6: Text(Date(), style: .timer).font(.system(size: 30, weight: .bold)).multilineTextAlignment(.center)
        case 7: StepTurn(side: Self.side, steps: 10, date: Date()) { plain }
        default: plain.turns(try? Spin.hand(every: 10))
        }
    }
    @ViewBuilder private var plain: some View { if let picture = Self.picture { Image(decorative: picture, scale: 1).resizable().frame(width: Self.side, height: Self.side) } }
}
#endif

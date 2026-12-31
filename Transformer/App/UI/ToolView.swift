import SwiftUI

/// The bigger tools. They cover the whole screen, because sheets would move away under a finger that drags something.
struct ToolView: View {
    let tool: Library.Tool

    var body: some View {
        content
            .preferredColorScheme(.dark).tint(.white).toggleStyle(SilverSwitch())
            .modifier(Covered(isPrivate: tool.file.map(Vault.holds) ?? false))
            .asSheet()
    }

    @ViewBuilder private var content: some View {
        switch tool {
        case .cut(let url): CutView(url: url)
        case .edit(let url): EditView(url: url)
        case .pages(let url): PagesView(url: url)
        case .send: SendView()
        case .scan: ScanView()
        }
    }
}

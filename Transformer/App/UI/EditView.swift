import SwiftUI

/// Crops, turns, straightens and resizes a picture. What it does is in `PictureEdit`; this shows it.
struct EditView: View {
    let url: URL
    @EnvironmentObject private var library: Library
    @Environment(\.dismiss) private var dismiss
    @Environment(\.verticalSizeClass) private var tall
    @State private var edit = PictureEdit()
    @State private var shape = PictureEdit.Frame.free
    /// Small enough to be moved around smoothly, and how large the real one is.
    @State private var picture: UIImage?
    @State private var size = CGSize.zero
    @State private var problem: String?
    @State private var width = ""
    @State private var details = ""
    @State private var hasMore = false
    @FocusState private var isTyping: Bool

    private var ratio: CGFloat? { PictureEdit.ratio(shape, in: edit.turned(size)) }
    private var isUnchanged: Bool { !edit.changesPicture && !edit.isClean }

    var body: some View {
        NavigationStack {
            Group {
                if let picture {
                    let stage = CropStage(picture: picture, size: size, ratio: ratio, edit: $edit)
                    if tall == .compact { HStack(spacing: 0) { stage; options } } else { VStack(spacing: 0) { stage; options } }
                } else if let problem {
                    Text(problem).multilineTextAlignment(.center).padding(32)
                } else { ProgressView() }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Backdrop())
            .navigationTitle(url.lastPathComponent).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .navigationBarTrailing) { Button("Reset") { reset() }.disabled(isUnchanged) }
                ToolbarItemGroup(placement: .keyboard) { Spacer(); Button("Done") { isTyping = false } }
            }
        }
        .task { await load() }
        .onChange(of: width) { text in edit.width = Int(text) }
    }

    private func load() async {
        guard picture == nil else { return }
        do {
            let work = Task.detached { [url] () -> (CGImage, CGSize, Bool) in
                let image = try await Images.load(url)[0], long = CGFloat(max(image.width, image.height)), part = min(1, 1600 / long)
                let small = part < 1 ? Images.resized(image, width: max(1, Int(CGFloat(image.width) * part)), height: max(1, Int(CGFloat(image.height) * part))) : nil
                return (small ?? image, CGSize(width: image.width, height: image.height), Images.isAnimated(url))
            }
            let (small, full, isAnimated) = try await work.valueCancellingInner()
            let tells = PictureEdit.tells(url)
            details = [tells.place ? "where it was taken" : nil, tells.camera].compactMap { $0 }.joined(separator: " and ")
            (size, hasMore, picture) = (full, isAnimated, UIImage(cgImage: small))
        } catch { if !Task.isCancelled { problem = error.localizedDescription } }
    }

    private func reset() {
        edit = PictureEdit()
        shape = .free
        width = ""
    }

    // MARK: Controls

    private var options: some View {
        ScrollView {
            VStack(spacing: 14) {
                Picker("Frame", selection: $shape) { ForEach(PictureEdit.Frame.allCases) { Text($0.rawValue).tag($0) } }
                    .pickerStyle(.segmented)
                    .onChange(of: shape) { _ in withAnimation(.easeOut(duration: 0.2)) { edit.fit(ratio) } }
                HStack(spacing: 10) {
                    SmallTool(name: "Rotate", symbol: "rotate.right") { withAnimation(.easeInOut(duration: 0.25)) { edit.turn() } }
                    SmallTool(name: "Mirror", symbol: "arrow.left.and.right.righttriangle.left.righttriangle.right") { edit.mirror() }
                }
                straighten
                resize
                cleaning
                if hasMore { Text("This file has more than one picture in it. Only the first one is saved.").font(.footnote).foregroundStyle(.secondary) }
                Button { save(over: false) } label: { Text("Save as a copy").frame(maxWidth: .infinity) }
                    .buttonStyle(SilverButton()).disabled(isUnchanged).accessibilityIdentifier("edit-save")
                Button { save(over: true) } label: { Text("Save over the original").frame(maxWidth: .infinity) }
                    .buttonStyle(GlassButton()).disabled(isUnchanged)
                Text(Vault.holds(url) ? "Saving over the original can't be undone." : "The original then goes to Recently deleted.").font(.footnote).foregroundStyle(.secondary)
            }
            .padding(16).frame(maxWidth: 700).frame(maxWidth: .infinity)
        }
    }

    private var straighten: some View {
        VStack(spacing: 4) {
            HStack {
                Text("Straighten")
                Spacer()
                Text(String(format: "%.1f°", edit.tilt)).monospacedDigit().foregroundStyle(.secondary)
                if edit.tilt != 0 { Button { edit.tilt = 0 } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(.secondary) }.buttonStyle(.plain).accessibilityLabel("Not tilted") }
            }
            .font(.subheadline)
            Slider(value: $edit.tilt, in: -45...45, step: 0.5).accessibilityLabel("Straighten")
        }
        .padding(14).pane(18)
    }

    private var resize: some View {
        let out = edit.result(size)
        return HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text("Width in pixels").font(.subheadline)
                Text(verbatim: "Becomes \(Int(out.width)) × \(Int(out.height))").font(.footnote.monospacedDigit()).foregroundStyle(.secondary).accessibilityIdentifier("edit-size")
            }
            Spacer(minLength: 0)
            TextField(String(Int(edit.area(size).width)), text: $width).keyboardType(.numberPad).focused($isTyping).multilineTextAlignment(.trailing)
                .frame(width: 96).padding(.horizontal, 12).frame(minHeight: 40).pane(12).accessibilityLabel("Width in pixels").accessibilityIdentifier("edit-width")
        }
        .padding(14).pane(18)
    }

    private var cleaning: some View {
        Toggle(isOn: $edit.isClean) {
            VStack(alignment: .leading, spacing: 3) {
                Text("Remove location and camera details").font(.subheadline)
                Text(details.isEmpty ? "This file doesn't say where or with what it was taken." : "This file says: \(details).").font(.footnote).foregroundStyle(.secondary)
            }
        }
        .padding(14).pane(18).accessibilityIdentifier("edit-clean")
    }

    private func save(over: Bool) {
        library.edit(url, edit, over: over)
        dismiss()
    }
}

private struct SmallTool: View {
    let name: String, symbol: String
    let action: () -> Void
    var body: some View {
        Button(action: action) { Label(name, systemImage: symbol).font(.subheadline.weight(.medium)).frame(maxWidth: .infinity, minHeight: 46).contentShape(Rectangle()) }
            .buttonStyle(TileButton())
    }
}

/// The picture as it will be, with the frame over it.
private struct CropStage: View {
    let picture: UIImage
    /// Of the real picture, in pixels.
    let size: CGSize
    let ratio: CGFloat?
    @Binding var edit: PictureEdit
    /// The frame when the finger came down.
    @State private var held: CGRect?
    @GestureState private var isTouched = false

    var body: some View {
        GeometryReader { box in
            let full = edit.turned(size), scale = min(box.size.width / max(full.width, 1), box.size.height / max(full.height, 1))
            let shown = CGSize(width: full.width * scale, height: full.height * scale)
            ZStack {
                Image(uiImage: picture).resizable()
                    .frame(width: size.width * scale, height: size.height * scale)
                    .scaleEffect(x: edit.isMirrored ? -1 : 1, y: 1)
                    .rotationEffect(.degrees(Double(edit.turns) * 90))
                    .scaleEffect(edit.growth(full))
                    .rotationEffect(.degrees(edit.tilt))
                    .frame(width: shown.width, height: shown.height).clipped()
                    .accessibilityLabel("The picture")
                cropFrame(shown)
            }
            .frame(width: shown.width, height: shown.height)
            .position(x: box.size.width / 2, y: box.size.height / 2)
        }
        .padding(22)
        // Also when iOS took the finger away, for a call or an alert.
        .onChange(of: isTouched) { if !$0 { held = nil } }
    }

    private func cropFrame(_ shown: CGSize) -> some View {
        let r = CGRect(x: edit.crop.minX * shown.width, y: edit.crop.minY * shown.height, width: edit.crop.width * shown.width, height: edit.crop.height * shown.height)
        return ZStack(alignment: .topLeading) {
            Around(hole: r).fill(.black.opacity(0.6), style: FillStyle(eoFill: true)).allowsHitTesting(false)
            Thirds().stroke(.white.opacity(0.35), lineWidth: 0.7).frame(width: r.width, height: r.height).offset(x: r.minX, y: r.minY).allowsHitTesting(false)
            Rectangle().strokeBorder(.white, lineWidth: 1.5).frame(width: r.width, height: r.height).contentShape(Rectangle())
                .gesture(DragGesture(minimumDistance: 2, coordinateSpace: .global).updating($isTouched) { _, on, _ in on = true }.onChanged { value in
                    let start = held ?? edit.crop
                    held = start
                    edit.slide(start, by: CGSize(width: value.translation.width / shown.width, height: value.translation.height / shown.height))
                }.onEnded { _ in held = nil })
                .offset(x: r.minX, y: r.minY)
            ForEach(PictureEdit.Corner.allCases, id: \.self) { corner in
                handle(corner, shown).offset(x: (corner.isLeft ? r.minX : r.maxX) - 22, y: (corner.isTop ? r.minY : r.maxY) - 22)
            }
        }
    }

    private func handle(_ corner: PictureEdit.Corner, _ shown: CGSize) -> some View {
        Circle().fill(.white).frame(width: 16, height: 16).shadow(color: .black.opacity(0.5), radius: 3)
            .frame(width: 44, height: 44).contentShape(Rectangle())
            .highPriorityGesture(DragGesture(minimumDistance: 0, coordinateSpace: .global).updating($isTouched) { _, on, _ in on = true }.onChanged { value in
                let start = held ?? edit.crop
                held = start
                let x = (corner.isLeft ? start.minX : start.maxX) + value.translation.width / shown.width
                let y = (corner.isTop ? start.minY : start.maxY) + value.translation.height / shown.height
                edit.drag(corner, to: CGPoint(x: x, y: y), ratio: ratio)
            }.onEnded { _ in held = nil })
            .accessibilityHidden(true)
    }
}

/// Everything but the frame.
private struct Around: Shape {
    var hole: CGRect
    func path(in rect: CGRect) -> Path {
        var path = Path(rect)
        path.addRect(hole)
        return path
    }
}

private struct Thirds: Shape {
    func path(in rect: CGRect) -> Path {
        var path = Path()
        for part in [CGFloat(1) / 3, CGFloat(2) / 3] {
            path.move(to: CGPoint(x: rect.width * part, y: 0))
            path.addLine(to: CGPoint(x: rect.width * part, y: rect.height))
            path.move(to: CGPoint(x: 0, y: rect.height * part))
            path.addLine(to: CGPoint(x: rect.width, y: rect.height * part))
        }
        return path
    }
}

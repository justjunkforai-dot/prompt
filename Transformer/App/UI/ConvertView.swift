import SwiftUI

struct ConvertView: View {
    let urls: [URL]
    @EnvironmentObject private var library: Library
    @Environment(\.dismiss) private var dismiss
    @State private var groups: [TargetGroup]?
    @State private var kinds: [FileKind] = []
    @State private var search = ""
    @State private var quality = Quality.balanced
    @State private var password = ""

    private var shown: [TargetGroup] {
        let q = search.lowercased().trimmingCharacters(in: CharacterSet(charactersIn: ". "))
        guard !q.isEmpty else { return groups ?? [] }
        return (groups ?? []).map { TargetGroup(title: $0.title, formats: $0.formats.filter { $0.lowercased().contains(q) }) }.filter { !$0.formats.isEmpty }
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                if groups == nil { ProgressView().padding(.top, 80).frame(maxWidth: .infinity) } else { content }
            }
            .background(Backdrop())
            .navigationTitle(urls.count == 1 ? urls[0].lastPathComponent : "\(urls.count) files")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
            .searchable(text: $search, placement: .navigationBarDrawer(displayMode: .always), prompt: "Find a format, like png or mp3")
            .textInputAutocapitalization(.never).autocorrectionDisabled()
        }
        .task {
            let urls = urls
            let found = await Task.detached { urls.map(FileKind.detect) }.value
            kinds = found
            groups = Self.shared(zip(urls, found).map { Converter.groups(for: $1, url: $0) })
        }
    }

    /// With several files, offer only what works for all of them.
    static func shared(_ all: [[TargetGroup]]) -> [TargetGroup] {
        guard let first = all.first else { return [] }
        return first.compactMap { g in
            var formats = g.formats
            for other in all.dropFirst() {
                let match = other.first { $0.title == g.title }?.formats ?? []
                formats = formats.filter(match.contains)
            }
            return formats.isEmpty ? nil : TargetGroup(title: g.title, formats: formats)
        }
    }

    private var lossy: Bool { kinds.contains { [.image, .video, .audio, .pdf].contains($0) } }

    private var content: some View {
        VStack(alignment: .leading, spacing: 24) {
            if search.isEmpty {
                if urls.count > 1, kinds.allSatisfy({ ![.video, .audio, .archive, .folder, .model, .other].contains($0) }) {
                    Button { library.combine(urls); dismiss() } label: {
                        Label("Combine into one PDF", systemImage: "doc.on.doc").frame(maxWidth: .infinity)
                    }
                    .buttonStyle(SilverButton())
                }
                if lossy {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Quality").font(.headline)
                        Picker("Quality", selection: $quality) { ForEach(Quality.allCases) { Text($0.rawValue).tag($0) } }.pickerStyle(.segmented)
                        Text(quality == .small ? "Smallest file, visibly simpler." : quality == .balanced ? "Good quality at a sensible size." : "Closest to the original, larger file.")
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                    .padding(16).glass(22)
                }
            }
            ForEach(shown) { group in
                VStack(alignment: .leading, spacing: 10) {
                    Text(group.title).font(.title3.weight(.semibold))
                    if group.title == "Archives", search.isEmpty {
                        SecureField("Password for zip or 7z (optional)", text: $password).padding(.horizontal, 14).frame(minHeight: 46).pane(14)
                    }
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 76), spacing: 8)], spacing: 8) {
                        ForEach(group.formats, id: \.self) { format in
                            Button { start(format, group.title) } label: {
                                Text(format).font(.system(.callout, design: .rounded).weight(.semibold)).lineLimit(1).minimumScaleFactor(0.7)
                                    .frame(maxWidth: .infinity, minHeight: 50).padding(.horizontal, 4)
                                    .contentShape(Rectangle())
                            }
                            .buttonStyle(TileButton())
                        }
                    }
                }
            }
            if shown.isEmpty {
                Text(search.isEmpty ? "These files have no format in common. Convert them one at a time." : "This kind of file can't become “\(search)”.")
                    .foregroundStyle(.secondary).frame(maxWidth: .infinity).padding(.top, 40)
            }
        }
        .padding(20).frame(maxWidth: 700).frame(maxWidth: .infinity)
    }

    private func start(_ format: String, _ group: String) {
        var options = ConvertOptions(quality: quality)
        if group == "Archives", Archive.encryptable.contains(format), !password.isEmpty { options.newPassword = password }
        // Several files into an archive means one archive, unless the format holds a single file or they're already archives.
        if group == "Archives", urls.count > 1 || kinds.first == .folder, !Archive.singleFile.contains(format), !kinds.contains(.archive) || urls.count > 1 {
            library.compress(urls, format: format, options: options)
        } else {
            library.convert(urls, to: format, group: group, options: options)
        }
        dismiss()
    }
}

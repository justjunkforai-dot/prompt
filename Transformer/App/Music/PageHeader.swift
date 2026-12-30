import SwiftUI

/// The background of an album, artist or playlist: its own colours, darker towards the songs.
struct PageGlow: View {
    let tune: Tune?
    var body: some View {
        ZStack {
            Theme.ink
            CoverGlow(tune: tune, strength: 0.92)
            LinearGradient(stops: [.init(color: .black.opacity(0.12), location: 0), .init(color: .black.opacity(0.58), location: 0.5), .init(color: .black.opacity(0.78), location: 1)], startPoint: .top, endPoint: .bottom)
        }
        .ignoresSafeArea().accessibilityHidden(true)
    }
}

/// A cover that grows when the page is pulled down, and steps back when it's scrolled away.
struct LivelyCover<Cover: View>: View {
    let side: CGFloat
    /// How far below the top it rests. Nil in lists, where nobody knows: there it stays as it is.
    var rest: CGFloat? = 8
    @ViewBuilder let cover: () -> Cover

    var body: some View {
        GeometryReader { box in
            // How far the page is from where it rests.
            let away = rest.map { box.frame(in: .named("page")).minY - $0 } ?? 0, pulled = max(0, away), gone = min(1, max(0, -away) / side)
            cover()
                .frame(width: side, height: side)
                .shadow(color: .black.opacity(0.5 * (1 - gone)), radius: 28, y: 16)
                .scaleEffect(1 + pulled / side * 0.55 - gone * 0.18, anchor: .bottom)
                .opacity(1 - Double(max(0, gone - 0.45)) * 1.6)
                .frame(maxWidth: .infinity)
        }
        .frame(height: side)
    }
}

/// An artist's picture from edge to edge, with the name on it. It stretches when it's pulled.
struct ArtistHero: View {
    let artist: Tune
    let detail: String?
    let songs: [Tune]
    let height: CGFloat

    var body: some View {
        ZStack(alignment: .bottomLeading) {
            GeometryReader { box in
                let away = box.frame(in: .named("page")).minY, pulled = max(0, away)
                SongCover(tune: artist, radius: 0)
                    .frame(width: box.size.width, height: height + pulled)
                    .mask(LinearGradient(stops: [.init(color: .black, location: 0), .init(color: .black, location: 0.55), .init(color: .clear, location: 1)], startPoint: .top, endPoint: .bottom))
                    // Scrolled away, the picture lags behind a little.
                    .offset(y: away > 0 ? -pulled : -away * 0.35)
            }
            LinearGradient(stops: [.init(color: .clear, location: 0.45), .init(color: .black.opacity(0.36), location: 0.82), .init(color: .clear, location: 1)], startPoint: .top, endPoint: .bottom).allowsHitTesting(false)
            HStack(alignment: .bottom, spacing: 14) {
                VStack(alignment: .leading, spacing: 3) {
                    Text(artist.title).font(.system(size: 38, weight: .bold)).lineLimit(2).minimumScaleFactor(0.6).shadow(color: .black.opacity(0.4), radius: 8)
                    if let detail { Text(detail).font(.footnote.weight(.medium)).foregroundStyle(.white.opacity(0.72)) }
                }
                Spacer(minLength: 0)
                Button { Feel.tap(); Player.shared.play(songs, shuffled: true) } label: { Image(systemName: "shuffle").font(.body.weight(.semibold)).frame(width: 48, height: 48).glass(24, interactive: true) }
                    .buttonStyle(PressedCard()).accessibilityLabel("Shuffle").accessibilityIdentifier("shuffle-all")
                Button { Feel.tap(); Player.shared.play(songs) } label: { Image(systemName: "play.fill").font(.title2).foregroundStyle(.black).frame(width: 56, height: 56).background(Theme.silver, in: Circle()) }
                    .buttonStyle(PressedCard()).accessibilityLabel("Play").accessibilityIdentifier("play-all")
            }
            .disabled(songs.isEmpty)
            .padding(.horizontal, 20).padding(.bottom, 14)
        }
        .frame(height: height)
    }
}

/// Newer versions of iOS have no bar behind the buttons in the first place.
private struct ClearBar: ViewModifier {
    let isClear: Bool
    func body(content: Content) -> some View {
        if #available(iOS 26.0, *) { content } else { content.toolbarBackground(isClear ? .hidden : .automatic, for: .navigationBar) }
    }
}

/// Only iOS 16 and 17 need it.
private struct Scrolled: PreferenceKey {
    static var defaultValue: CGFloat { 0 }
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) { value = max(value, nextValue()) }
}

/// Knows when a page was scrolled further than `distance`. What it finds out must never be written while the page
/// is being laid out: the bar and the page then push each other back and forth without end.
private struct ScrollWatch: ViewModifier {
    let distance: CGFloat
    @Binding var isPast: Bool

    func body(content: Content) -> some View {
        if #available(iOS 18.0, *) {
            content.onScrollGeometryChange(for: Bool.self) { $0.contentOffset.y + $0.contentInsets.top > distance } action: { _, past in tell(past) }
        } else {
            content.onPreferenceChange(Scrolled.self) { far in
                let past = far > (isPast ? distance - 24 : distance)
                if past != isPast { DispatchQueue.main.async { tell(past) } }
            }
        }
    }
    private func tell(_ past: Bool) { if past != isPast { withAnimation(.easeOut(duration: 0.22)) { isPast = past } } }
}

extension View {
    /// Put on the first part of a page.
    @ViewBuilder func measuresScrolling() -> some View {
        if #available(iOS 18.0, *) { self } else { background { GeometryReader { box in Color.clear.preference(key: Scrolled.self, value: max(0, -box.frame(in: .named("page")).minY)) } } }
    }

    /// Put on the scroll view: once the name has left the screen, which is after `distance`, it's shown in the bar.
    func namedPage(_ name: String, _ isGone: Binding<Bool>, after distance: CGFloat) -> some View {
        coordinateSpace(name: "page")
            .modifier(ScrollWatch(distance: distance, isPast: isGone))
            .toolbar {
                ToolbarItem(placement: .principal) {
                    Text(name).font(.headline).lineLimit(1).opacity(isGone.wrappedValue ? 1 : 0).offset(y: isGone.wrappedValue ? 0 : 9).accessibilityHidden(!isGone.wrappedValue)
                }
            }
            .modifier(ClearBar(isClear: !isGone.wrappedValue))
    }
}

/// Pictures of a mix, fanned out over their own colours.
struct MixCover: View {
    let mix: Mix
    private var symbol: String { Self.symbol(of: mix) }
    private static let turns: [Double] = [-5, 7, 16]
    private static let places = [CGPoint(x: -0.07, y: 0.02), CGPoint(x: 0.10, y: -0.03), CGPoint(x: 0.24, y: 0)]

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 18, style: .continuous), front = Self.pictures(of: mix)
        GeometryReader { box in
            let side = box.size.width, small = side * 0.46
            ZStack(alignment: .bottomLeading) {
                CoverGlow(tune: front.first ?? mix.tunes.first, strength: 1.5)
                ZStack {
                    ForEach(Array(front.enumerated().reversed()), id: \.element.id) { n, tune in
                        CoverView(tune: tune, size: small, radius: side * 0.045)
                            .shadow(color: .black.opacity(0.4), radius: 7, y: 4)
                            .rotationEffect(.degrees(Self.turns[n])).offset(x: side * Self.places[n].x, y: side * Self.places[n].y)
                    }
                }
                .frame(width: side, height: side * 0.68).frame(maxHeight: .infinity, alignment: .top)
                LinearGradient(colors: [.clear, .black.opacity(0.62)], startPoint: .center, endPoint: .bottom)
                HStack(alignment: .lastTextBaseline, spacing: 6) {
                    Text(mix.title).font(.system(size: side * 0.115, weight: .bold)).foregroundStyle(.white).lineLimit(2).minimumScaleFactor(0.7)
                    Spacer(minLength: 0)
                    Image(systemName: symbol).font(.system(size: side * 0.08, weight: .semibold)).foregroundStyle(.white.opacity(0.85))
                }
                .padding(side * 0.075)
            }
        }
        .aspectRatio(1, contentMode: .fit).background(Color(white: 0.12)).clipShape(shape).overlay(shape.strokeBorder(Theme.edge, lineWidth: 0.7))
    }

    /// Every mix starts somewhere else, so that two mixes with the same songs don't look the same.
    static func pictures(of mix: Mix) -> [Tune] {
        var seen = Set<String>()
        let all = mix.tunes.prefix(24).filter { $0.art != nil && seen.insert($0.art ?? "").inserted }
        guard all.count > 3 else { return Array(all.prefix(3)) }
        let start = mix.id.unicodeScalars.reduce(0) { $0 &* 31 &+ Int($1.value) } & 0xffff
        return (0..<3).map { all[(start + $0) % all.count] }
    }
    static func symbol(of mix: Mix) -> String { mix.id == "weekly" ? "sparkles" : mix.id == "releases" ? "burst" : mix.id == "fresh" ? "bolt.fill" : mix.id == "repeat" ? "repeat" : mix.id == "rediscover" ? "clock.arrow.circlepath" : "square.stack.3d.up" }
}

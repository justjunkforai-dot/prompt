import SwiftUI
import WidgetKit

/// A record player on the Home Screen: the cover is the label, the record turns while the music plays, and the needle is where the song is.
@available(iOS 18.0, *)
struct VinylFace: View {
    let board: Board?
    let size: FaceSize
    /// The needle shows where the song is at this moment.
    var date = Date()
    /// On the page in the app nobody turns it for us.
    var isInApp = false

    var body: some View {
        if let now = board?.now {
            switch size {
            case .small: small(now)
            case .medium: medium(now)
            case .large: large(now)
            }
        } else { NothingVinyl(board: board, size: size) }
    }

    private func player(_ now: Board.Now, _ side: CGFloat) -> some View { Turntable(now: now, side: side, pixels: size == .large ? 720 : 480, date: date, isInApp: isInApp, inSteps: board?.inSteps == true) }

    private func names(_ song: Board.Song, _ title: CGFloat, _ artist: CGFloat) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(song.title).font(.system(size: title, weight: .semibold)).foregroundStyle(.white).lineLimit(1)
            Text(song.artist).font(.system(size: artist)).foregroundStyle(.white.opacity(0.66)).lineLimit(1)
        }
        .id(song.id).transition(.push(from: .bottom))
    }

    /// The record is larger than the widget, as if it were seen through a window.
    private func small(_ now: Board.Now) -> some View {
        GeometryReader { box in
            let side = box.size.width * 0.96
            ZStack(alignment: .topLeading) {
                player(now, side).position(x: box.size.width * 0.47, y: box.size.height * 0.47)
                LinearGradient(colors: [.black.opacity(0), .black.opacity(0.82)], startPoint: UnitPoint(x: 0.5, y: 0.52), endPoint: .bottom).allowsHitTesting(false)
                HStack(alignment: .bottom, spacing: 6) {
                    names(now.song, 14, 12)
                    Spacer(minLength: 0)
                    PlayToggle(isPlaying: now.isPlaying, side: 36)
                }
                .padding(.horizontal, 14).padding(.bottom, 13).frame(width: box.size.width, height: box.size.height, alignment: .bottom)
            }
        }
    }

    private func medium(_ now: Board.Now) -> some View {
        GeometryReader { box in
            let high = box.size.height, side = high * 0.86
            HStack(spacing: 0) {
                player(now, side).frame(width: side, height: side).padding(.leading, high * 0.07).padding(.trailing, high * 0.11)
                VStack(alignment: .leading, spacing: 0) {
                    HStack(alignment: .top, spacing: 4) {
                        names(now.song, 17, 14)
                        Spacer(minLength: 0)
                        LikeToggle(isLiked: now.isLiked).padding(.top, -4).padding(.trailing, -6)
                    }
                    Spacer(minLength: 4)
                    FaceProgress(now: now)
                    Spacer(minLength: 6)
                    keys(now, 46)
                }
                .padding(.vertical, 16).padding(.trailing, 16)
            }
            .frame(width: box.size.width, height: high)
        }
    }

    private func large(_ now: Board.Now) -> some View {
        GeometryReader { box in
            let side = min(box.size.width * 0.72, box.size.height - 128)
            VStack(spacing: 0) {
                player(now, side).frame(width: side, height: side).padding(.top, 14)
                Spacer(minLength: 6)
                HStack(spacing: 8) {
                    names(now.song, 18, 14)
                    Spacer(minLength: 0)
                    SkipKey(back: true, side: 36)
                    PlayToggle(isPlaying: now.isPlaying, side: 46)
                    SkipKey(side: 36)
                    LikeToggle(isLiked: now.isLiked, side: 36)
                }
                FaceProgress(now: now).padding(.top, 10).padding(.bottom, 18)
            }
            .padding(.horizontal, 18).frame(width: box.size.width, height: box.size.height)
        }
    }

    private func keys(_ now: Board.Now, _ side: CGFloat) -> some View {
        HStack {
            SkipKey(back: true, side: 36)
            Spacer(minLength: 0)
            PlayToggle(isPlaying: now.isPlaying, side: side)
            Spacer(minLength: 0)
            SkipKey(side: 36)
        }
        .padding(.horizontal, 4)
    }
}

/// The record, the light on it and the arm.
@available(iOS 18.0, *)
struct Turntable: View {
    let now: Board.Now
    let side: CGFloat
    var pixels = 540
    var date = Date()
    var isInApp = false
    var inSteps = false
    @Environment(\.accessibilityReduceMotion) private var isCalm
    @Environment(\.widgetRenderingMode) private var mode

    /// Where the needle is, from 0 to 1.
    private var part: Double {
        if now.isMoving, let began = now.began, let ends = now.ends, began < ends { return min(1, max(0, date.timeIntervalSince(began) / ends.timeIntervalSince(began))) }
        return now.length > 0 ? min(1, max(0, now.time / now.length)) : 0.3
    }
    /// Beside the record when it's paused, and from its edge to the label as the song goes on.
    private var arm: Double { now.isPlaying ? 1 + 23 * part : -11 }

    var body: some View {
        ZStack {
            // What it lies on, with the cover's light around it.
            Circle().fill(RadialGradient(colors: [Face.color(now.song.tint).opacity(mode == .fullColor ? 0.75 : 0), .clear], center: .center, startRadius: side * 0.40, endRadius: side * 0.62)).frame(width: side * 1.24, height: side * 1.24)
            Circle().fill(.black.opacity(0.35)).overlay { Circle().strokeBorder(Face.edge, lineWidth: 1) }.frame(width: side * 1.035, height: side * 1.035)
            disc.id(now.song.id).transition(.asymmetric(insertion: .scale(scale: 0.55).combined(with: .opacity), removal: .move(edge: .leading).combined(with: .opacity)))
            if let gloss = Pressing.gloss { picture(gloss) }
            if let arm = Pressing.arm { needle(arm) }
        }
        .frame(width: side, height: side).accessibilityHidden(true)
    }

    /// Pictures of things keep their colours when iOS paints everything else in one.
    private func picture(_ image: CGImage) -> some View { Image(decorative: image, scale: 1).resizable().widgetAccentedRenderingMode(.fullColor).frame(width: side, height: side) }

    @ViewBuilder private var disc: some View {
        if let image = Pressing.disc(from: now.song.cover, named: now.song.id, pixels: pixels) {
            let isTurning = now.isMoving && !isCalm
            if isInApp {
                TimelineView(.animation(paused: !isTurning)) { frame in
                    picture(image).rotationEffect(.degrees((frame.date.timeIntervalSinceReferenceDate / 1.8).truncatingRemainder(dividingBy: 1) * 360))
                }
            } else if inSteps {
                // The vinyl looks the same from everywhere, and the light on it stays where the lamp is. So it's enough when the middle goes around.
                let width = side * Pressing.label * 2
                ZStack {
                    picture(image)
                    if isTurning, let middle = Pressing.middle(of: image) {
                        StepTurn(side: width, date: date) { Image(decorative: middle, scale: 1).resizable().widgetAccentedRenderingMode(.fullColor).frame(width: width, height: width) }.transition(.opacity)
                    }
                }
            } else {
                ZStack { if isTurning { picture(image).turns(Spin.record).transition(.opacity) } else { picture(image).transition(.opacity) } }
                    // What turns by itself starts and stops at once. This goes the other way for a second, so that it gets going and comes to rest like something heavy.
                    .rotationEffect(.degrees(isTurning ? 0 : 100))
                    .animation(.timingCurve(0.33, 0.67, 0.67, 1, duration: 1), value: isTurning)
            }
        }
    }

    private func needle(_ image: CGImage) -> some View {
        let width = side * Pressing.armSize.width, height = side * Pressing.armSize.height, pivot = Pressing.armPivot
        return Image(decorative: image, scale: 1).resizable().widgetAccentedRenderingMode(.fullColor).frame(width: width, height: height)
            .rotationEffect(.degrees(arm), anchor: UnitPoint(x: pivot.x, y: pivot.y))
            .position(x: side * 0.94, y: side * 0.08 + height * (0.5 - pivot.y))
            .animation(.smooth(duration: 0.9), value: arm)
    }
}

/// The record player waits for a record.
@available(iOS 18.0, *)
private struct NothingVinyl: View {
    let board: Board?
    let size: FaceSize

    var body: some View {
        ZStack(alignment: .topTrailing) {
            GeometryReader { box in
                let side = box.size.height * (size == .large ? 0.8 : 1.05)
                if let disc = Pressing.disc(from: nil, named: "", pixels: 400) {
                    Image(decorative: disc, scale: 1).resizable().widgetAccentedRenderingMode(.fullColor).frame(width: side, height: side).opacity(0.5)
                        .position(x: box.size.width - side * 0.12, y: side * 0.28)
                }
            }
            NothingFace(board: board, size: size)
        }
    }
}

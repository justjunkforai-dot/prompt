import AVFoundation

/// The part of a recording that's wanted, in seconds. Where it begins and ends is told to the tenth.
struct Cut: Equatable {
    /// Shorter than this there's nothing to see or hear.
    static let least = 0.5
    let length: Double
    private(set) var start = 0.0
    private(set) var end: Double

    init(length: Double) {
        self.length = length.isFinite ? max(0, length) : 0
        end = self.length
    }

    var duration: Double { end - start }
    var isWhole: Bool { start == 0 && end == length }

    mutating func start(at time: Double) { start = max(0, min(Self.tenth(time), Self.tenth(end - Self.least))) }
    mutating func end(at time: Double) {
        // The last tenth isn't always a whole one.
        end = time > length - 0.05 ? length : min(length, max(Self.tenth(time), Self.tenth(start + Self.least)))
    }
    /// The same beginning, but not longer than this.
    func atMost(_ seconds: Double) -> Cut { var short = self; if duration > seconds { short.end(at: start + seconds) }; return short }

    /// For FFmpeg, in front of the file that's read.
    var arguments: [String] { (start > 0 ? ["-ss", String(format: "%.2f", start)] : []) + (end < length ? ["-to", String(format: "%.2f", end)] : []) }

    /// How fast the end of the part follows a finger that's this far away from it.
    static func pace(away: Double) -> Double { abs(away) < 50 ? 1 : abs(away) < 130 ? 0.2 : 0.04 }

    static func tenth(_ time: Double) -> Double { (time * 10).rounded() / 10 }
    /// "1:02.5"
    static func text(_ time: Double) -> String {
        let tenths = time.isFinite ? max(0, Int((time * 10).rounded())) : 0
        let seconds = tenths / 10, rest = String(format: "%02d.%d", seconds % 60, tenths % 10)
        return seconds >= 3600 ? String(format: "%d:%02d:", seconds / 3600, seconds / 60 % 60) + rest : "\(seconds / 60):" + rest
    }
}

extension Media {
    /// In these a cut can only be told exactly by encoding it again: what's written at their beginning would no longer be true, or nobody finds places in them.
    private static let uncopied: Set<String> = ["flac", "wv", "tta", "ape", "tak", "ofr", "shn", "mpc", "dsf", "dff", "ts", "mts", "m2ts", "mpg", "mpeg", "vob", "m2v", "dv", "mxf", "rm", "rmvb", "swf", "amv", "y4m", "mjpeg"]
    /// Other names for the same thing.
    private static let other = ["qt": "mov", "divx": "avi", "aif": "aiff", "wave": "wav", "snd": "au"]
    private static let transport: Set<String> = ["ts", "mts", "m2ts", "mpg", "mpeg", "vob", "m2v"]

    /// Writes a part of a recording into `folder`. As long as that's exact enough, sound and picture are taken over as they are.
    static func cut(_ input: URL, _ part: Cut, exact: Bool, sound: Bool = true, into folder: URL, progress: @escaping (Double) -> Void) async throws -> URL {
        guard let info = probe(input) else { throw AppError.message("No playable audio or video was found in this file.") }
        let isVideo = info.has_video != 0, own = input.pathExtension.lowercased(), video = string(info.video_codec)
        let name = Paths.stem(input.lastPathComponent) + (part.isWhole ? sound ? " copy" : " without sound" : " cut")
        let targets = isVideo ? videoTargets : audioTargets
        if !exact, !uncopied.contains(own) {
            let ext = targets.contains(own) ? own : other[own] ?? (isVideo ? "mkv" : "m4a"), output = folder.appendingPathComponent("\(name).\(ext)")
            do {
                try await copy(input, part, video: isVideo ? video : nil, sound: sound, to: output)
                if let made = probe(output), isExact(made.duration, part.duration) { return output }
            } catch is CancellationError { throw CancellationError() } catch {}
            try? FileManager.default.removeItem(at: output)
        }
        let ext = targets.contains(own) && !transport.contains(own) ? own : isVideo ? "mp4" : "m4a", output = folder.appendingPathComponent("\(name).\(ext)")
        // Encoded again, a small video shouldn't come out much larger than it was.
        let rate = info.duration > 0 ? Double(Archive.fileSize(input)) * 8 / info.duration : 0, usual = Double(info.width) * Double(info.height) * 3
        try await convert(input, to: output, ext: ext, quality: isVideo && rate < usual ? .balanced : .best, part: part, sound: sound, progress: progress)
        return output
    }

    /// Copies can only begin at a picture that's complete in itself. When that's too far away, the part has to be encoded.
    static func isExact(_ made: Double, _ wanted: Double) -> Bool { made > 0 && abs(made - wanted) < 1 }

    private static func copy(_ input: URL, _ part: Cut, video: String?, sound: Bool, to output: URL) async throws {
        let ext = output.pathExtension
        var arguments = part.arguments + ["-i", input.path]
        if let video {
            arguments += ["-map", "0:v:0"] + (sound ? ["-map", "0:a:0?"] : ["-an"]) + ["-c", "copy"]
            if ["mp4", "mov", "m4v"].contains(ext) { arguments += ["-movflags", "+faststart"] + (video == "hevc" ? ["-tag:v", "hvc1"] : []) }
        } else {
            // Its cover comes along where the format has a place for it.
            arguments += ["-map", "0:a:0"] + (["mp3", "m4a"].contains(ext) ? ["-map", "0:v?"] : []) + ["-c", "copy"]
            if ["m4b", "m4r"].contains(ext) { arguments += ["-f", "ipod"] }
        }
        try await ffmpeg(arguments + [output.path])
    }

    /// One picture of a video, as a JPEG.
    static func still(_ input: URL, at time: Double, to output: URL) async throws {
        let maker = AVAssetImageGenerator(asset: AVURLAsset(url: input))
        maker.appliesPreferredTrackTransform = true
        maker.requestedTimeToleranceBefore = .zero
        maker.requestedTimeToleranceAfter = .zero
        if let found = try? await maker.image(at: CMTime(seconds: time, preferredTimescale: 600)) { return try await Images.write(found.image, to: output, ext: "jpg", quality: .best) }
        // Kinds of video that iOS doesn't know, and the very end, where there's no next picture any more.
        let png = try Paths.temporary().appendingPathComponent("still.png"), length = probe(input)?.duration ?? 0
        try await ffmpeg(["-ss", String(format: "%.2f", max(0, length > 0 ? min(time, length - 0.2) : time)), "-i", input.path, "-map", "0:v:0", "-frames:v", "1", "-update", "1", png.path])
        try await Images.write(try await Images.load(png)[0], to: output, ext: "jpg", quality: .best)
    }
}

import Foundation

enum Quality: String, CaseIterable, Identifiable {
    case small = "Small", balanced = "Balanced", best = "Best"
    var id: String { rawValue }
}

/// Audio and video, through FFmpeg.
enum Media {
    static let videoTargets = ["mp4", "mov", "mkv", "webm", "avi", "wmv", "flv", "mpg", "ts", "m4v", "3gp", "3g2", "asf", "f4v", "vob",
                               "m2ts", "mxf", "dv", "rm", "swf", "amv", "nut", "y4m", "mjpeg"]
    static let animationTargets = ["gif", "webp", "apng"]
    static let audioTargets = ["mp3", "m4a", "wav", "flac", "ogg", "opus", "aac", "aiff", "wma", "ac3", "caf", "m4r", "alac", "m4b", "mp2",
                               "eac3", "dts", "oga", "weba", "mka", "au", "aifc", "wv", "tta", "voc", "w64", "rf64", "sbc", "g722"]

    static func probe(_ url: URL) -> AFMediaInfo? {
        var info = AFMediaInfo()
        return af_media_probe(url.path, &info) == 0 ? info : nil
    }

    static func string<T>(_ tuple: T) -> String {
        withUnsafeBytes(of: tuple) { String(decoding: $0.prefix { $0 != 0 }, as: UTF8.self) }
    }

    static func ffmpeg(_ arguments: [String], duration: Double = 0, progress: @escaping (Double) -> Void = { _ in }) async throws {
        let all = ["ffmpeg", "-nostdin", "-hide_banner", "-y", "-stats_period", "0.2"] + arguments
        let status = try await Engine.run(all, start: af_ffmpeg_run, cancel: af_ffmpeg_cancel) {
            if duration > 0 { progress(min(1, af_ffmpeg_position() / duration)) }
        }
        guard status != 0 else { return }
        var text = [CChar](repeating: 0, count: 1024)
        af_ffmpeg_last_error(&text, 1024)
        let reason = String(cString: text).split(separator: "\n").last.map(String.init) ?? "unknown error"
        throw AppError.message("This file couldn't be converted (\(reason)).")
    }

    /// With a `part`, only that is converted.
    static func convert(_ input: URL, to output: URL, ext: String, quality: Quality, part: Cut? = nil, sound: Bool = true, progress: @escaping (Double) -> Void) async throws {
        guard let info = probe(input) else { throw AppError.message("No playable audio or video was found in this file.") }
        let hasVideo = info.has_video != 0, hasAudio = info.has_audio != 0 && sound, length = part?.duration ?? info.duration
        let run = { (args: [String]) in try await ffmpeg(args + [output.path], duration: length, progress: progress) }
        let source = (part?.arguments ?? []) + ["-i", input.path]

        if audioTargets.contains(ext) {
            guard hasAudio else { throw AppError.message("This video has no sound, so it can't become an audio file.") }
            return try await run(source + ["-vn", "-sn", "-dn", "-map", "0:a:0"] + audioCodec(ext, quality))
        }
        if animationTargets.contains(ext) {
            guard hasVideo else { throw AppError.message("Sound can't become an animation.") }
            let width = quality == .small ? 320 : quality == .balanced ? 480 : 720
            let shrink = "fps=12,scale='min(\(width),iw)':-2:flags=lanczos"
            if ext == "webp" {
                return try await run(source + ["-an", "-vf", shrink, "-c:v", "libwebp_anim", "-loop", "0", "-q:v", quality == .best ? "90" : "70"])
            }
            if ext == "apng" { return try await run(source + ["-an", "-vf", shrink, "-plays", "0"]) }
            // Two passes. In one, FFmpeg would hold every frame in memory while it works out the colours.
            let palette = try Paths.temporary().appendingPathComponent("palette.png")
            try await ffmpeg(source + ["-an", "-vf", shrink + ",palettegen", "-frames:v", "1", "-update", "1", palette.path], duration: length) { progress($0 / 2) }
            return try await ffmpeg(source + ["-i", palette.path, "-an", "-filter_complex", "[0:v:0]\(shrink)[v];[v][1:v]paletteuse", output.path],
                                    duration: length) { progress(0.5 + $0 / 2) }
        }
        // Everything below makes a video.
        var even = "scale=trunc(iw/2)*2:trunc(ih/2)*2,format=yuv420p"
        var width = Int(info.width), height = Int(info.height)
        if quality == .small, max(width, height) > 1280 {
            let shrink = 1280 / Double(max(width, height))
            (width, height) = (Int(Double(width) * shrink), Int(Double(height) * shrink))
            even = "scale=1280:1280:force_original_aspect_ratio=decrease,\(even)"
        }
        var inputs = source
        var filter: [String]
        if hasVideo {
            filter = ["-map", "0:v:0"] + (sound ? ["-map", "0:a:0?"] : []) + ["-vf", even]
        } else {
            // Audio only: draw its waveform so there is something to watch.
            (width, height) = (1280, 720)
            filter = ["-filter_complex", "[0:a:0]showwaves=s=1280x720:mode=cline:rate=25:colors=0xE8E8EC,format=yuv420p[v]", "-map", "[v]", "-map", "0:a:0"]
        }
        // Some old formats only allow certain picture sizes.
        func resize(_ size: String) { filter = filter.map { $0.replacingOccurrences(of: even, with: size).replacingOccurrences(of: ",format=yuv420p[v]", with: "," + size + "[v]") } }
        switch ext {
        case "3gp", "3g2": resize("scale='min(640,iw)':-2,scale=trunc(iw/2)*2:trunc(ih/2)*2,format=yuv420p")
        case "rm":  // RealMedia can't hold a frame over 64 kB
            resize("scale=640:480:force_original_aspect_ratio=decrease,scale=trunc(iw/16)*16:trunc(ih/16)*16,format=yuv420p")
        case "dv": resize("scale=720:576:force_original_aspect_ratio=decrease,pad=720:576:-1:-1,format=yuv420p")
        case "amv": resize("scale=160:128:force_original_aspect_ratio=decrease,pad=160:128:-1:-1,format=yuvj420p")
        case "y4m", "mjpeg":  // picture only
            guard hasVideo else { throw AppError.message(".\(ext) holds pictures only, so sound can't become one.") }
            filter = ["-map", "0:v:0", "-vf", even]
        default: break
        }
        if ext == "amv", !hasAudio {  // AMV players insist on a sound track
            filter = ["-filter_complex", "[0:v:0]\(filter.last ?? even)[v];anullsrc=r=22050:cl=mono[a]", "-map", "[v]", "-map", "[a]", "-shortest"]
        }
        inputs += filter

        let factor = quality == .small ? 0.04 : quality == .balanced ? 0.1 : 0.2
        let wanted = Double(width * height * 30) * factor
        let bitrate = Int(min(60_000_000, max(300_000, wanted)))
        let video = string(info.video_codec), audio = string(info.audio_codec)
        let mpeg4Family = ["mp4", "mov", "m4v", "mkv"].contains(ext)

        // Same codecs, different container: repackage without losing quality. Instant.
        if hasVideo, mpeg4Family, quality != .small, part == nil, ["h264", "hevc"].contains(video) {
            let tag = video == "hevc" && ext != "mkv" ? ["-tag:v", "hvc1"] : []
            let keepAudio = ["aac", "alac", "mp3"].contains(audio) && !(ext == "mov" && audio == "mp3")
            var args = source + ["-map", "0:v:0", "-map", "0:a:0?", "-c:v", "copy"]
            args += tag
            args += keepAudio ? ["-c:a", "copy"] : ["-c:a", "aac", "-b:a", "192k"]
            if ext != "mkv" { args += ["-movflags", "+faststart"] }
            do { return try await run(args) } catch is CancellationError { throw CancellationError() } catch {}
        }
        let q = quality == .small ? "9" : quality == .balanced ? "5" : "2"
        let mp3 = ["-c:a", "libmp3lame", "-ar", "44100", "-ac", "2", "-b:a", "192k"]
        switch ext {
        case "mp4", "mov", "m4v", "mkv":
            let tail = ["-c:a", "aac", "-b:a", "192k", "-ac", "2"] + (ext == "mkv" ? [] : ["-movflags", "+faststart"])
            do {
                try await run(inputs + ["-c:v", "h264_videotoolbox", "-allow_sw", "1", "-b:v", "\(bitrate)"] + tail)
            } catch is CancellationError {
                throw CancellationError()
            } catch {  // No H.264 encoder for this size, or none available.
                try await run(inputs + ["-c:v", "mpeg4", "-q:v", q] + tail)
            }
        case "webm":
            try await run(inputs + ["-c:v", "libvpx", "-deadline", "realtime", "-cpu-used", quality == .best ? "4" : "8", "-threads", "4",
                                    "-b:v", "\(bitrate)", "-c:a", "libopus", "-b:a", "128k", "-ac", "2"])
        case "avi": try await run(inputs + ["-c:v", "mpeg4", "-vtag", "xvid", "-q:v", q] + mp3)
        case "wmv": try await run(inputs + ["-c:v", "wmv2", "-q:v", q, "-c:a", "wmav2", "-ar", "44100", "-ac", "2", "-b:a", "192k"])
        case "flv": try await run(inputs + ["-c:v", "flv", "-q:v", q] + mp3)
        case "mpg", "ts", "vob", "m2ts": try await run(inputs + ["-c:v", "mpeg2video", "-r", "30", "-q:v", q, "-c:a", "mp2", "-ar", "48000", "-ac", "2", "-b:a", "192k"])
        case "mxf": try await run(inputs + ["-c:v", "mpeg2video", "-r", "25", "-q:v", q, "-c:a", "pcm_s16le", "-ar", "48000", "-ac", "2"])
        case "asf": try await run(inputs + ["-c:v", "wmv2", "-q:v", q, "-c:a", "wmav2", "-ar", "44100", "-ac", "2", "-b:a", "192k"])
        case "f4v": try await run(inputs + ["-c:v", "mpeg4", "-q:v", q, "-c:a", "aac", "-f", "mp4"])
        case "swf": try await run(inputs + ["-c:v", "flv", "-q:v", q] + mp3)
        case "nut": try await run(inputs + ["-c:v", "mpeg4", "-q:v", q] + mp3)
        case "rm":
            try await run(inputs + ["-c:v", "rv20", "-q:v", "7", "-c:a", "ac3", "-ar", "44100", "-ac", "2", "-b:a", "128k"])
        case "dv":
            // DV rejects a file whose sound ends a moment before its picture, so pad it.
            try await run(inputs + ["-r", "25", "-c:a", "pcm_s16le", "-ar", "48000", "-ac", "2", "-af", "apad=pad_dur=0.5"])
        case "amv":
            try await run(inputs + ["-r", "30", "-c:v", "amv", "-c:a", "adpcm_ima_amv", "-ar", "22050", "-ac", "1", "-block_size", "735", "-strict", "-1"])
        case "y4m": try await run(inputs)
        case "mjpeg": try await run(inputs + ["-q:v", "3", "-pix_fmt", "yuvj420p"])
        case "3gp", "3g2": try await run(inputs + ["-c:v", "mpeg4", "-q:v", q, "-c:a", "aac", "-ar", "44100", "-ac", "2", "-b:a", "96k"])
        default: throw AppError.message("Video can't become .\(ext).")
        }
    }

    private static func audioCodec(_ ext: String, _ quality: Quality) -> [String] {
        let rate = quality == .small ? "96k" : quality == .balanced ? "192k" : "320k"
        switch ext {
        case "mp3": return ["-c:a", "libmp3lame", "-b:a", rate]
        case "m4a": return ["-c:a", "aac", "-b:a", rate, "-movflags", "+faststart"]
        case "m4r": return ["-c:a", "aac", "-b:a", rate, "-t", "30", "-f", "ipod"]  // ringtones: 30 seconds at most
        case "aac": return ["-c:a", "aac", "-b:a", rate]
        case "ogg", "opus": return ["-c:a", "libopus", "-b:a", quality == .small ? "64k" : quality == .balanced ? "128k" : "256k", "-ac", "2"]
        case "wma": return ["-c:a", "wmav2", "-ar", "44100", "-ac", "2", "-b:a", quality == .small ? "96k" : "192k"]
        case "ac3": return ["-c:a", "ac3", "-ar", "48000", "-ac", "2", "-b:a", rate]
        case "caf": return ["-c:a", "pcm_s16le"]
        case "alac": return ["-c:a", "alac", "-f", "ipod"]
        case "m4b": return ["-c:a", "aac", "-b:a", rate, "-f", "ipod"]
        case "mp2": return ["-c:a", "mp2", "-ar", "48000", "-ac", "2", "-b:a", quality == .small ? "96k" : "192k"]
        case "eac3": return ["-c:a", "eac3", "-ar", "48000", "-ac", "2", "-b:a", rate]
        case "dts": return ["-c:a", "dca", "-strict", "-2", "-ar", "48000", "-ac", "2", "-b:a", "768k"]
        case "oga", "mka": return ["-c:a", "flac"]
        case "weba": return ["-c:a", "libopus", "-b:a", "128k", "-ac", "2", "-f", "webm"]
        case "aifc": return ["-f", "aiff"]
        case "rf64": return ["-f", "wav", "-rf64", "always"]
        case "sbc": return ["-c:a", "sbc", "-ar", "44100", "-ac", "2"]
        case "g722": return ["-c:a", "g722", "-ar", "16000", "-ac", "1"]
        default: return []  // wav, aiff, flac: FFmpeg's lossless defaults
        }
    }

    /// One picture that represents the file: a video frame, or a drawing of the sound wave.
    static func poster(_ input: URL, to png: URL) async throws {
        guard let info = probe(input) else { throw AppError.message("No playable audio or video was found in this file.") }
        if info.has_video != 0 {
            try await ffmpeg(["-ss", String(format: "%.2f", min(info.duration / 4, 3)), "-i", input.path, "-an", "-frames:v", "1", "-update", "1", png.path])
        } else {
            try await ffmpeg(["-i", input.path, "-filter_complex", "[0:a:0]showwavespic=s=1600x500:colors=0xE8E8EC", "-frames:v", "1", "-update", "1", png.path])
        }
    }

    /// Turns a picture (or animated GIF) into a video.
    static func imageToVideo(_ input: URL, animated: Bool, to output: URL, ext: String, quality: Quality,
                             progress: @escaping (Double) -> Void) async throws {
        if animated { return try await convert(input, to: output, ext: ext, quality: quality, progress: progress) }
        let still = output.deletingLastPathComponent().appendingPathComponent("still.mkv")
        try await ffmpeg(["-loop", "1", "-framerate", "25", "-t", "5", "-i", input.path,
                          "-vf", "scale='min(1920,iw)':-2,scale=trunc(iw/2)*2:trunc(ih/2)*2,format=yuv420p", "-c:v", "mpeg4", "-q:v", "1", still.path])
        defer { try? FileManager.default.removeItem(at: still) }
        try await convert(still, to: output, ext: ext, quality: quality, progress: progress)
    }
}

#ifndef TRANSFORMER_ENGINES_H
#define TRANSFORMER_ENGINES_H
#include <stdint.h>

/// What a media file contains, as FFmpeg sees it.
typedef struct {
    int has_video;      ///< a moving (or single-frame) picture stream; cover art doesn't count
    int has_audio;
    int width, height;
    double duration;    ///< seconds, 0 when unknown
    char format[64];
    char video_codec[32];
    char audio_codec[32];
} AFMediaInfo;

/// Returns 0 on success.
int af_media_probe(const char *path, AFMediaInfo *info);
/// Runs an ffmpeg command line. Not re-entrant: callers must serialise.
int af_ffmpeg_run(int argc, char **argv);
void af_ffmpeg_cancel(void);
/// Seconds of output produced by the current run.
double af_ffmpeg_position(void);
/// Last lines logged by FFmpeg, for error messages. Copies into `out`.
void af_ffmpeg_last_error(char *out, int size);

/// Runs a 7-Zip command line, sending everything it prints to `log_path`. Not re-entrant.
int af_7z_run(int argc, char **argv, const char *log_path);
void af_7z_cancel(void);
#endif

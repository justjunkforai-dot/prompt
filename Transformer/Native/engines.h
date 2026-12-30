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
/// Puts the sound of one file into another container, bit for bit. Doesn't wait for ffmpeg to be free. Returns 0 on success.
int af_copy_sound(const char *input, const char *output);
/// How loud a song is to people, in LUFS (ITU-R BS.1770). -100 when that can't be told.
double af_loudness(const char *path);
/// Pulses in a second, see below.
#define AF_PULSE_RATE 50
/// What people would dance to: five bytes for every pulse, which are bass, low middle, high middle, treble, and how loud it is.
/// Writes at most `room` pulses and returns how many there are; 0 when the file can't be heard.
int af_pulse(const char *path, unsigned char *out, int room);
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

// The link downloader. See Downloader/grab.py for what can be called.
typedef void (*tf_progress_callback)(int slot, double fraction, const char *text);
typedef int (*tf_ffmpeg_callback)(int argc, char **argv);
/// Starts Python, once per app launch. Returns NULL, or what went wrong (free it).
/// `executable` is the app itself: Python finds its frameworks relative to it.
char *tf_python_start(const char *executable, const char *home, const char *bytecode, const char *const *paths, int count,
                      tf_progress_callback progress, tf_ffmpeg_callback ffmpeg);
/// Calls grab.call(name, argument). Returns JSON, or an error text when `failed` is set (free either).
char *tf_python_call(const char *name, const char *argument, int *failed);
/// Slot 0 is looking up a link, slot 1 downloading; 2 to 10 are for music (see Downloader/music.py).
void tf_python_cancel(int slot, int on);
#endif

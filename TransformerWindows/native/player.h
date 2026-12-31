// Plays sound and films: one loudspeaker for the whole app, any number of voices that are mixed into it, and pictures that go by what's heard.
//
//   Feed     reads a file (or whatever Kotlin hands it, piece by piece) and keeps what was read ahead, still packed
//   Voice    unpacks the sound of one feed after the other into a ring, joined without a gap; the loudspeaker takes it from there
//   Picture  unpacks the film of a feed and hands out the frame that goes with what's heard
//
// Feeds, voices and pictures each have a thread of their own. Kotlin makes those (see Speaker.kt), so that Java can be called from them. The thread of the
// loudspeaker never waits for anybody, and never gets near Java.
#ifndef TRANSFORMER_PLAYER_H
#define TRANSFORMER_PLAYER_H
#include <jni.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdint.h>
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>

// MARK: Waiting

/// Wakes one thread that waits, or the next one that's about to. The thread of the loudspeaker may ring it.
typedef struct {
#ifdef _WIN32
    void *event;
#else
    pthread_mutex_t lock;
    pthread_cond_t cond;
    int rung;
#endif
} Bell;
void bell_new(Bell *b);
void bell_free(Bell *b);
void bell_ring(Bell *b);
void bell_wait(Bell *b, int milliseconds);
/// Seconds since some moment, never back.
double moment(void);

// MARK: The loudspeaker

typedef struct Voice Voice;
/// What a voice is asked for: `frames` more, `channels` side by side, added to what's in `out` already. `at` counts every frame that ever went out.
void voice_mix(Voice *v, float *out, int frames, int64_t at);
/// Whether it needs the loudspeaker right now.
int voice_sounds(Voice *v);

/// 0 while the loudspeaker isn't known yet; another number whenever its kind changes.
int speaker_kind(int *rate, int *channels);
/// Which frame is being heard right now, and after how many that ends.
int64_t speaker_heard(int64_t *sent);
int speaker_is_on(void);
void speaker_add(Voice *v);
/// Afterwards the voice isn't used any more.
void speaker_remove(Voice *v);
/// Comes back when the loudspeaker isn't in the middle of something.
void speaker_pass(void);
/// Somebody wants to be heard, or doesn't any more.
void speaker_look(void);

// MARK: Feeds

typedef struct { AVPacket **list; int head, count, room; int64_t bytes; double from, to; } Queue;
typedef struct { int stream; double from, to; char *text; } Cue;

typedef struct Feed {
    atomic_int refs, stop;
    pthread_mutex_t lock;
    Bell bell;
    // Where it comes from: a file, or somebody in Java.
    char *path;
    JavaVM *java;
    JNIEnv *env;
    jobject tap;
    jbyteArray room;
    int64_t place, size;
    /// It comes in parts that are asked for by the clock (HLS).
    int timed;
    /// It never ends.
    int live;
    /// Behind its end there may be another part, with a clock of its own. `shift` puts that behind this one, in the units that the first one had.
    int parts, begun;
    double shift;
    AVRational units[2];
    /// Keep much of it ready.
    int far;
    AVFormatContext *in;
    int shows;
    // Under the lock from here on.
    /// 0: not open yet. 1: open. Below that: what went wrong.
    int state, error, over;
    int sound, picture;
    int serial, asked, fresh, rough;
    double want;
    /// What the file calls its beginning, and how long it is. 0 when that isn't known.
    double zero, length;
    Queue sounds, pictures;
    Bell *hears, *sees;
    /// The first picture after a jump is there, or there won't be one.
    int seen;
    Cue *cues;
    int cue_count, cue_room;
    AVCodecContext **texts;
    /// What the sound and the picture are, for whoever unpacks them, and everything else about the file as text.
    AVCodecParameters *kinds[2];
    char *about;
    /// How many samples of a song are really music, when the file knows.
    int64_t samples;
    /// Its packets say to the sample how long they are.
    int exact;
} Feed;

Feed *feed_keep(Feed *f);
void feed_drop(Feed *f);
/// Goes on somewhere else. Returns the number that the packets from there carry.
int feed_seek(Feed *f, double seconds, int rough);
enum { FEED_PACKET, FEED_WAIT, FEED_END, FEED_STALE, FEED_BROKEN };
/// The next packet of the sound or the picture. Free it.
int feed_take(Feed *f, int picture, int serial, AVPacket **out);
/// What it is. NULL when there's none. Free it.
AVCodecParameters *feed_kind(Feed *f, int picture);
/// Whether there's a film in it.
int feed_shows(Feed *f);
/// Seconds that are ready but not taken yet.
double feed_ahead(Feed *f);

// MARK: What voices tell

Voice *voice_keep(Voice *v);
void voice_drop(Voice *v);
/// Where the sound of this item is right now, in seconds. Below 0 when nothing of it was heard since the last jump.
double voice_place(Voice *v, int item);
/// For tests: whether it could give that many frames now, or has nothing more to give.
int voice_has(Voice *v, int frames);

// MARK: JNI

#define SPEAKER(type, name, ...) JNIEXPORT type JNICALL Java_com_transformer_anyformat_music_Speaker_##name(JNIEnv *env, jobject self, ##__VA_ARGS__)
#define FROM(type, name) type *name = (type *)(intptr_t)name##_
char *jni_text(JNIEnv *env, jbyteArray bytes);
jbyteArray jni_bytes(JNIEnv *env, const void *data, int64_t size);
/// Everything there is to say about a file, see player_facts.c. Free it with av_free.
char *describe(AVFormatContext *in);
#endif

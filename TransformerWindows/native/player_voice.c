// One player: takes the sound out of its feeds, one after the other, and puts it into a ring that the loudspeaker empties. Songs lie in there side by side,
// so there's nothing between them that could be heard.
//
// Places in the ring are counted from the beginning of time and never go back. `marks` tell which second of which song lies where, `runs` which frames of the
// loudspeaker came from where. Together they turn "this frame is heard now" into "this second of this song".
#include "player.h"
#include <math.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <libavutil/channel_layout.h>
#include <libavutil/opt.h>
#include <libswresample/swresample.h>
#include "../../Transformer/Native/equalizer.h"

#define MARKS 64
#define RUNS 64
#define ITEMS 8
#define BLOCK 1024
#define WIDEST 8

typedef struct { int64_t from; int item, fresh; double at; } Mark;
typedef struct { int64_t out, end; double from, rate; } Run;
typedef struct { int id, begun; Feed *feed, *look; double start, cut; } Item;
enum { TELL_READY, TELL_WAITING, TELL_ARRIVED, TELL_ENDED, TELL_BROKE, TELL_LENGTH };

struct Voice {
    atomic_int refs, stop;
    Bell bell;
    JavaVM *java;
    jobject ear;
    // The ring. Whoever changes more than its end takes `busy`. The loudspeaker doesn't wait for it: it's silent for one turn instead.
    atomic_int busy, kind;
    float *ring;
    int room, rate, channels;
    /// Where writing goes on, what's played next, what isn't needed any more, and where it goes on after a jump.
    atomic_llong w, r, low, skip;
    Mark marks[MARKS];
    atomic_int mark_count;
    Run runs[RUNS];
    atomic_uint run_count, run_turn;
    // What's wanted.
    atomic_int wants, primed, advances, pass, whole, wide;
    _Atomic float volume, speed;
    // What the loudspeaker noticed.
    atomic_int starved, held;
    /// After which frame it was over. -1 while it isn't.
    atomic_llong done;
    // Only for the loudspeaker.
    float gain, level, smooth;
    int mark, stretches;
    double x;
    float rate_now;
    int64_t from;
    int step, length, overlap, search;
    float *tail, *mono, *tail_mono, *block, *pair;
    Sound *sound, *sounds;
    // Under the lock.
    pthread_mutex_t lock;
    Item items[ITEMS];
    int count, turn, epoch;
    /// The item that's unpacked, and the one that's heard, by their place in `items`.
    int now, hears;
    double want;
    /// What's in the ring already stays. Only what comes after it is unpacked anew.
    int resume;
};

static void nap(void) { struct timespec t = {0, 50000}; nanosleep(&t, NULL); }
static void hold(Voice *v) { while (atomic_exchange(&v->busy, 1)) nap(); }
static void let(Voice *v) { atomic_store(&v->busy, 0); }

// MARK: What the loudspeaker does

/// Takes sound out of the ring without moving on. There's silence where nothing lies.
static void peek(Voice *v, int64_t from, int frames, float *out, int64_t limit) {
    int c = v->channels;
    int64_t have = limit - from;
    int n = have <= 0 ? 0 : have < frames ? (int)have : frames;
    for (int done = 0; done < n;) {
        int place = (int)((from + done) & (v->room - 1)), part = v->room - place < n - done ? v->room - place : n - done;
        memcpy(out + done * c, v->ring + (size_t)place * c, sizeof(float) * part * c);
        done += part;
    }
    if (n < frames) memset(out + n * c, 0, sizeof(float) * (frames - n) * c);
}
static void flat(Voice *v, int64_t from, int frames, float *out, int64_t limit) {
    int c = v->channels, two = c > 1;
    for (int i = 0; i < frames; i++) {
        int64_t at = from + i;
        const float *f = v->ring + (size_t)(at & (v->room - 1)) * c;
        out[i] = at >= limit || at < 0 ? 0 : two ? f[0] + f[1] : f[0];
    }
}

/// Looks near `x` for the place that goes on most like what was heard last.
static int64_t nearest(Voice *v, double x, int64_t limit) {
    int o = v->overlap, s = v->search;
    int64_t first = (int64_t)x - s / 2;
    flat(v, first, s + o, v->mono, limit);
    float *a = v->tail_mono, *b = v->mono;
    double best = -1e30;
    int found = s / 2, coarse = v->rate > 60000 ? 8 : 4;
    for (int d = 0; d <= s; d += coarse) {
        double sum = 0, power = 1e-9;
        for (int i = 0; i < o; i += coarse) { sum += a[i] * b[d + i]; power += b[d + i] * b[d + i]; }
        sum /= sqrt(power);
        if (sum > best) { best = sum; found = d; }
    }
    int around = found;
    best = -1e30;
    for (int d = around - coarse + 1; d < around + coarse; d++) {
        if (d < 0 || d > s) continue;
        double sum = 0, power = 1e-9;
        for (int i = 0; i < o; i++) { sum += a[i] * b[d + i]; power += b[d + i] * b[d + i]; }
        sum /= sqrt(power);
        if (sum > best) { best = sum; found = d; }
    }
    return first + found;
}

static void set_pace(Voice *v, float speed) {
    double slow = speed < 0.5 ? 0 : speed > 2 ? 1 : (speed - 0.5) / 1.5;
    v->overlap = v->rate / 100;
    v->search = v->rate / 50;
    v->length = (int)(v->rate * (0.09 - 0.05 * slow));
}

/// Remembers where the next frames of the loudspeaker come from.
static void note(Voice *v, int64_t out, int frames, double from, double rate) {
    unsigned n = atomic_load_explicit(&v->run_count, memory_order_relaxed);
    Run *last = n ? &v->runs[(n - 1) % RUNS] : NULL;
    atomic_fetch_add(&v->run_turn, 1);
    if (last && last->end == out && last->rate == rate && fabs(last->from + (out - last->out) * rate - from) < 0.5) last->end = out + frames;
    else { v->runs[n % RUNS] = (Run){out, out + frames, from, rate}; atomic_store(&v->run_count, n + 1); }
    atomic_fetch_add(&v->run_turn, 1);
}

/// Up to where may be played now. Goes over to the next song when it's reached and that's allowed.
static int64_t border(Voice *v, int64_t r) {
    int count = atomic_load(&v->mark_count);
    if (v->mark < count - MARKS) v->mark = count - MARKS;
    while (v->mark + 1 < count) {
        Mark *next = &v->marks[(v->mark + 1) % MARKS];
        int stops = next->fresh && !atomic_load(&v->advances) && atomic_load(&v->pass) != v->mark + 1;
        if (r < next->from) return stops ? next->from : INT64_MAX;
        if (stops) return next->from;
        v->mark++;
    }
    return INT64_MAX;
}

/// Puts the next frames into `out`. Fewer than asked for when there aren't more.
static int render(Voice *v, float *out, int frames, int64_t at) {
    int c = v->channels, made = 0;
    while (made < frames) {
        int64_t r = atomic_load_explicit(&v->r, memory_order_relaxed), w = atomic_load(&v->w), edge = border(v, r);
        int stops = edge <= w, ends = stops || atomic_load(&v->whole);
        int64_t limit = stops ? edge : w;
        float speed = atomic_load_explicit(&v->speed, memory_order_relaxed);
        if (r >= limit) {
            if (stops) atomic_store(&v->held, 1);
            if (ends) { if (atomic_load(&v->done) < 0) atomic_store(&v->done, at + made); } else atomic_store(&v->starved, 1);
            v->stretches = 0;
            break;
        }
        atomic_store(&v->held, 0);
        atomic_store(&v->done, -1);
        if (speed == 1 && !v->stretches) {
            int n = limit - r < frames - made ? (int)(limit - r) : frames - made;
            peek(v, r, n, out + made * c, limit);
            note(v, at + made, n, (double)r, 1);
            atomic_store(&v->low, r + n);
            atomic_store(&v->r, r + n);
            made += n;
            continue;
        }
        if (!v->stretches) {
            set_pace(v, speed);
            if (!ends && r + v->length + v->overlap > w) { atomic_store(&v->starved, 1); break; }
            v->stretches = 1;
            v->rate_now = speed;
            v->step = v->overlap;
            v->from = r - v->step; v->x = r - v->step * (double)speed;
        }
        if (speed != v->rate_now) { v->x += v->step * ((double)v->rate_now - speed); v->rate_now = speed; }
        // Back to how it was made: from here on it just goes on.
        if (speed == 1 && v->step >= v->overlap) { v->stretches = 0; int64_t to = v->from + v->step; atomic_store(&v->r, to < limit ? to : limit); continue; }
        int o = v->overlap, whole = v->length - o;
        if (v->step >= whole) {
            double x = v->x + whole * (double)speed;
            if (!ends && x + v->search + v->length + o > w) { atomic_store(&v->starved, 1); break; }
            peek(v, v->from + whole, o, v->tail, limit);
            flat(v, v->from + whole, o, v->tail_mono, limit);
            v->x = x;
            set_pace(v, speed);
            v->from = nearest(v, x, limit);
            v->step = 0;
            continue;
        }
        int n = whole - v->step < frames - made ? whole - v->step : frames - made;
        double here = v->x + v->step * (double)speed;
        if (ends) { double left = ceil((limit - here) / speed); if (left < n) n = left < 1 ? 1 : (int)left; }
        float *to = out + made * c;
        peek(v, v->from + v->step, n, to, limit);
        for (int i = 0; i < n && v->step + i < o; i++) {
            float in = (v->step + i + 0.5f) / o;
            in = in * in * (3 - 2 * in);
            for (int k = 0; k < c; k++) to[i * c + k] = to[i * c + k] * in + v->tail[(v->step + i) * c + k] * (1 - in);
        }
        note(v, at + made, n, here, speed);
        v->step += n;
        made += n;
        here += n * (double)speed;
        int64_t next = (int64_t)here;
        if (next > limit) next = limit;
        if (ends && next + 1 >= limit && here >= limit - 0.5) next = limit;
        if (next < r) next = r;
        int64_t low = v->from + v->step, before = (int64_t)here - v->search;
        if (before < low) low = before;
        if (low > next) low = next;
        if (low > atomic_load(&v->low)) atomic_store(&v->low, low);
        atomic_store(&v->r, next);
    }
    return made;
}

static void jump(Voice *v) {
    int64_t to = atomic_load(&v->skip);
    if (atomic_load(&v->r) >= to) return;
    v->stretches = 0;
    atomic_store(&v->starved, 0);
    atomic_store(&v->held, 0);
    atomic_store(&v->done, -1);
    // Last: whoever sees that it's there may believe the rest.
    atomic_store(&v->low, to);
    atomic_store(&v->r, to);
    int count = atomic_load(&v->mark_count);
    while (v->mark + 1 < count && v->marks[(v->mark + 1) % MARKS].from <= to) v->mark++;
}

/// Whether the song begins right here: then it doesn't have to come up softly.
static int is_beginning(Voice *v) {
    int64_t r = atomic_load(&v->r);
    if (v->mark < 0 || v->mark >= atomic_load(&v->mark_count)) return 0;
    Mark *m = &v->marks[v->mark % MARKS];
    return m->at + (double)(r - m->from) / v->rate < 0.05;
}

void voice_mix(Voice *v, float *out, int frames, int64_t at) {
    int rate, channels;
    if (atomic_exchange(&v->busy, 1)) return;
    if (!v->ring || atomic_load(&v->kind) != speaker_kind(&rate, &channels)) { let(v); return; }
    int c = v->channels;
    while (frames > 0) {
        int n = frames < BLOCK ? frames : BLOCK, leaves = atomic_load(&v->r) < atomic_load(&v->skip);
        if (leaves && v->level <= 0) { jump(v); leaves = 0; }
        int on = !leaves && atomic_load(&v->wants) && atomic_load(&v->primed);
        if (!on && v->level <= 0) break;
        float volume = atomic_load_explicit(&v->volume, memory_order_relaxed);
        if (on && v->level <= 0) { v->gain = volume; border(v, atomic_load(&v->r)); if (is_beginning(v)) v->level = 1; }
        // Nothing starts or stops from one sample to the next, because that would be a click.
        float step = on ? 1 / (0.008f * v->rate) : -1 / ((leaves ? 0.004f : 0.012f) * v->rate);
        if (!on) { int need = (int)ceilf(v->level / -step); if (need < n) n = need < 1 ? 1 : need; }
        int got = render(v, v->block, n, at);
        if (got < n && !atomic_load(&v->held) && atomic_load(&v->done) < 0) {
            // It ran dry. What's left goes out softly.
            int soft = got < v->rate / 250 ? got : v->rate / 250;
            for (int i = 0; i < soft; i++) for (int k = 0; k < c; k++) v->block[(got - soft + i) * c + k] *= 1 - (i + 1.0f) / soft;
        }
        if (got > 0) {
            if (atomic_load(&v->wide) && v->sounds) { if (tf_sound_active(v->sounds)) tf_sound_run(v->sounds, v->block, got); }
            else if (v->sound && c > 1 && tf_sound_active(v->sound)) {
                if (c == 2) tf_sound_run(v->sound, v->block, got);
                else {
                    for (int i = 0; i < got; i++) { v->pair[i * 2] = v->block[i * c]; v->pair[i * 2 + 1] = v->block[i * c + 1]; }
                    tf_sound_run(v->sound, v->pair, got);
                    for (int i = 0; i < got; i++) { v->block[i * c] = v->pair[i * 2]; v->block[i * c + 1] = v->pair[i * 2 + 1]; }
                }
            } else if (c == 1 && v->sounds && tf_sound_active(v->sounds)) tf_sound_run(v->sounds, v->block, got);
            float gain = v->gain, level = v->level;
            for (int i = 0; i < got; i++) {
                if (gain != volume) { gain += (volume - gain) * v->smooth; if (fabsf(volume - gain) < 1e-4f) gain = volume; }
                if (level != 1 || !on) { level += step; if (level > 1) level = 1; if (level < 0) level = 0; }
                float all = gain * level;
                for (int k = 0; k < c; k++) out[i * c + k] += v->block[i * c + k] * all;
            }
            v->gain = gain;
            v->level = level;
        }
        if (got < n) { v->level = 0; if (leaves) { jump(v); continue; } break; }
        out += got * c;
        at += got;
        frames -= got;
    }
    let(v);
}

int voice_sounds(Voice *v) { return atomic_load(&v->wants) && atomic_load(&v->primed) && atomic_load(&v->done) < 0; }

int voice_has(Voice *v, int frames) {
    if (!atomic_load(&v->wants)) return 1;
    pthread_mutex_lock(&v->lock);
    int idle = v->count == 0;
    pthread_mutex_unlock(&v->lock);
    if (idle || atomic_load(&v->held) || atomic_load(&v->done) >= 0) return 1;
    if (!atomic_load(&v->primed)) return 0;
    int64_t r = atomic_load(&v->r), skip = atomic_load(&v->skip);
    if (r < skip) r = skip;
    return atomic_load(&v->whole) || atomic_load(&v->w) - r >= (int64_t)(frames * fmaxf(1, atomic_load(&v->speed))) + v->rate / 4;
}

// MARK: Where it is

/// The place in the ring that's heard. -1 when that's before the last jump.
static double heard(Voice *v) {
    int64_t out = speaker_heard(NULL);
    double x = -1;
    for (int tries = 0; tries < 100; tries++) {
        unsigned turn = atomic_load(&v->run_turn), count = atomic_load(&v->run_count);
        if (turn & 1) continue;
        x = -1;
        for (unsigned i = 0; i < count && i < RUNS - 2; i++) {
            Run run = v->runs[(count - 1 - i) % RUNS];
            if (run.out > out) { x = run.from; continue; }
            int64_t n = (out < run.end ? out : run.end) - run.out;
            x = run.from + n * run.rate;
            break;
        }
        atomic_thread_fence(memory_order_acquire);
        if (turn == atomic_load(&v->run_turn)) break;
    }
    return x < atomic_load(&v->skip) ? -1 : x;
}
/// The mark that a place belongs to. -1 when there's none.
static int mark_of(Voice *v, double x, Mark *found) {
    int count = atomic_load(&v->mark_count);
    int64_t skip = atomic_load(&v->skip);
    for (int i = count - 1; i >= 0 && i > count - MARKS + 2; i--) {
        Mark m = v->marks[i % MARKS];
        if (m.from < skip) return -1;
        // The end of a song is the same place as the beginning of the next one. It has only begun when some of it was heard.
        if (m.fresh ? x > m.from : x >= m.from) { *found = m; return i; }
    }
    return -1;
}
double voice_place(Voice *v, int item) {
    Mark m, next;
    double x = heard(v);
    int n = x < 0 || !v->rate ? -1 : mark_of(v, x, &m);
    if (n < 0) return -1;
    if (m.item == item) return m.at + (x - m.from) / v->rate;
    // Another one is heard already. Then this one is at its end, or it hasn't begun.
    for (int i = n; i > 0 && i > n - 8; i--) {
        next = v->marks[i % MARKS];
        m = v->marks[(i - 1) % MARKS];
        if (m.from < atomic_load(&v->skip)) break;
        if (m.item == item && next.item != item) return m.at + (double)(next.from - m.from) / v->rate;
    }
    return -1;
}

// MARK: Unpacking

typedef struct {
    int turn, item, serial, draining, mark_due, fresh, first, bad, broken, over;
    Feed *feed, *look, *rings;
    AVCodecContext *codec;
    AVFrame *frame;
    SwrContext *swr;
    int in_rate, in_format;
    AVChannelLayout in_layout;
    /// Seconds of the sound that was unpacked first since the last jump, and samples since then. `base` is NAN while nothing was.
    double base, want, zero, cut;
    int64_t count;
    AVRational unit;
    float *out;
    int out_room, out_channels, out_count, out_from;
    int has_mark, mark_offset;
    double mark_at;
    double since;
} Unpack;

static void close_codec(Unpack *u) {
    avcodec_free_context(&u->codec);
    feed_drop(u->feed); feed_drop(u->look);
    u->feed = u->look = NULL;
}
static void close_swr(Unpack *u) { swr_free(&u->swr); av_channel_layout_uninit(&u->in_layout); u->in_rate = 0; }

static int room_for(Unpack *u, int frames, int channels) {
    if (frames <= u->out_room && channels == u->out_channels) return 1;
    float *more = realloc(u->out, sizeof(float) * frames * channels);
    if (!more) return 0;
    u->out = more;
    u->out_room = frames;
    u->out_channels = channels;
    return 1;
}
/// This feed tells when something new is there.
static void listen_to(Voice *v, Unpack *u, Feed *f) {
    if (u->rings == f) return;
    if (u->rings) { pthread_mutex_lock(&u->rings->lock); if (u->rings->hears == &v->bell) u->rings->hears = NULL; pthread_mutex_unlock(&u->rings->lock); feed_drop(u->rings); }
    u->rings = feed_keep(f);
    if (f) { pthread_mutex_lock(&f->lock); f->hears = &v->bell; pthread_mutex_unlock(&f->lock); }
}

static int open_swr(Voice *v, Unpack *u, AVFrame *f) {
    AVChannelLayout from = {0}, to = {0};
    if (f->ch_layout.order == AV_CHANNEL_ORDER_UNSPEC || !av_channel_layout_check(&f->ch_layout)) av_channel_layout_default(&from, f->ch_layout.nb_channels);
    else av_channel_layout_copy(&from, &f->ch_layout);
    if (v->channels == 4) av_channel_layout_from_mask(&to, AV_CH_LAYOUT_QUAD); else av_channel_layout_default(&to, v->channels);
    int r = swr_alloc_set_opts2(&u->swr, &to, AV_SAMPLE_FMT_FLT, v->rate, &from, f->format, f->sample_rate, 0, NULL);
    if (r >= 0) {
        av_opt_set_double(u->swr, "rematrix_maxval", 1.0, 0);
        av_opt_set_int(u->swr, "filter_size", 64, 0);
        av_opt_set_double(u->swr, "cutoff", 0.97, 0);
        if (from.nb_channels == 1 && v->channels > 1) {  // the same on both sides, and as loud as it is
            double sides[WIDEST] = {1, 1};
            swr_set_matrix(u->swr, sides, 1);
        }
        r = swr_init(u->swr);
    }
    if (r >= 0) { u->in_rate = f->sample_rate; u->in_format = f->format; av_channel_layout_copy(&u->in_layout, &f->ch_layout); atomic_store(&v->wide, from.nb_channels > 2 && v->channels > 2); }
    av_channel_layout_uninit(&from);
    av_channel_layout_uninit(&to);
    return r;
}
/// What the resampler still has in it.
static void drain_swr(Voice *v, Unpack *u) {
    if (!u->swr) return;
    int most = swr_get_out_samples(u->swr, 0);
    if (most > 0 && u->in_rate != v->rate && room_for(u, u->out_count + most + 32, v->channels)) {
        uint8_t *to = (uint8_t *)(u->out + (size_t)u->out_count * v->channels);
        int n = swr_convert(u->swr, &to, most, NULL, 0);
        if (n > 0) u->out_count += n;
    }
    close_swr(u);
}

/// Goes on with this item: finds its decoder. 1 when that worked, 0 when it has to wait, below that when it can't be played.
static int open_item(Voice *v, Unpack *u, Item *item, double want, int serial) {
    Feed *f = item->feed;
    pthread_mutex_lock(&f->lock);
    int state = f->state, sound = f->sound;
    double zero = f->zero;
    pthread_mutex_unlock(&f->lock);
    if (state == 0) return 0;
    if (state < 0) return state;
    close_codec(u);
    u->feed = feed_keep(f);
    u->look = feed_keep(item->look);
    u->item = item->id;
    u->serial = serial;
    u->draining = u->bad = u->broken = u->over = 0;
    u->base = NAN;
    u->count = 0;
    u->want = want;
    u->first = 1;
    u->zero = zero;
    u->cut = item->cut;
    if (sound < 0) return 1;  // only a picture: silence
    AVCodecParameters *kind = feed_kind(f, 0);
    const AVCodec *codec = kind ? avcodec_find_decoder(kind->codec_id) : NULL;
    int r = AVERROR_DECODER_NOT_FOUND;
    if (codec && (u->codec = avcodec_alloc_context3(codec))) {
        r = avcodec_parameters_to_context(u->codec, kind);
        u->codec->thread_count = 1;
        u->codec->request_sample_fmt = AV_SAMPLE_FMT_FLT;
    }
    avcodec_parameters_free(&kind);
    if (r < 0) { avcodec_free_context(&u->codec); return r; }
    u->codec->pkt_timebase = (AVRational){0, 1};
    return 1;
}

/// Seconds after which this item is over, whatever its file says.
static double last_second(Unpack *u, int rate) {
    double end = u->cut > 0 ? u->cut : INFINITY;
    pthread_mutex_lock(&u->feed->lock);
    if (u->feed->samples > 0 && u->feed->kinds[0] && u->feed->kinds[0]->sample_rate == rate) {
        double music = (double)u->feed->samples / rate;
        if (fabs(music - u->feed->length) < 0.3 && music < end) end = music;
    }
    pthread_mutex_unlock(&u->feed->lock);
    return end;
}

/// Turns one frame into what the loudspeaker takes. 1 when the item is over with it.
static int convert(Voice *v, Unpack *u, AVFrame *f) {
    int rate = f->sample_rate, count = f->nb_samples, from = 0, ends = 0;
    int64_t stamp = f->best_effort_timestamp != AV_NOPTS_VALUE ? f->best_effort_timestamp : f->pts;
    double t = stamp == AV_NOPTS_VALUE || !u->unit.num ? NAN : stamp * av_q2d(u->unit) - u->zero;
    if (rate <= 0 || count <= 0) return 0;
    if (u->feed->live) t = NAN;
    double here = isnan(u->base) ? NAN : u->base + (double)u->count / rate;
    if (isnan(u->base) || (!isnan(t) && fabs(t - here) > 0.2)) {
        u->base = isnan(t) ? isnan(here) ? u->want : here : t;
        u->count = 0;
        u->mark_due = 1;
        here = u->base;
    }
    if (here < u->want) {
        double early = rint((u->want - here) * rate);
        if (early >= count) { u->count += count; return 0; }
        from = (int)early;
    }
    // The last packet of a song is only filled up: it says itself how much of it is music.
    if (u->feed->exact && f->duration > 0 && f->duration * av_q2d(u->unit) * rate < count - 0.5) count = FFMAX(1, (int)lrint(f->duration * av_q2d(u->unit) * rate));
    if (from >= count) { u->count += count; return 0; }
    double end = last_second(u, rate);
    if (end < INFINITY) {
        double left = rint((end - here) * rate);
        if (left <= from) return 1;
        if (left <= count) { count = (int)left; ends = 1; }
    }
    // The next song only gets another resampler when it's of another kind.
    if (u->swr && (u->in_rate != rate || u->in_format != f->format || av_channel_layout_compare(&u->in_layout, &f->ch_layout))) drain_swr(v, u);
    if (!u->swr && open_swr(v, u, f) < 0) return AVERROR_INVALIDDATA;
    int64_t late = FFMAX(0, swr_get_delay(u->swr, v->rate));
    if (u->mark_due) { u->has_mark = 1; u->mark_offset = u->out_count + (int)(u->in_rate == v->rate ? 0 : late); u->mark_at = here + (double)from / rate; u->mark_due = 0; }
    double gap = u->look && u->first && here > u->want + 0.02 ? here - u->want : 0;  // the picture begins before the sound
    u->first = 0;
    if (gap > 0 && gap < 600) {
        int silent = (int)(gap * v->rate);
        if (room_for(u, u->out_count + silent + 32, v->channels)) { memset(u->out + (size_t)u->out_count * v->channels, 0, sizeof(float) * silent * v->channels); u->out_count += silent; u->mark_at = u->want; }
    }
    int planar = av_sample_fmt_is_planar(f->format), size = av_get_bytes_per_sample(f->format), planes = planar ? f->ch_layout.nb_channels : 1;
    const uint8_t *in[64];
    if (planes > 64) return AVERROR_INVALIDDATA;
    for (int i = 0; i < planes; i++) in[i] = f->extended_data[i] + (size_t)from * size * (planar ? 1 : f->ch_layout.nb_channels);
    int most = swr_get_out_samples(u->swr, count - from);
    if (most < 0 || !room_for(u, u->out_count + most + 32, v->channels)) return AVERROR(ENOMEM);
    uint8_t *to = (uint8_t *)(u->out + (size_t)u->out_count * v->channels);
    int n = swr_convert(u->swr, &to, most, in, count - from);
    if (n > 0) u->out_count += n;
    u->count += count;
    return ends;
}

/// A bit of silence, for films without sound and for the rest of those whose sound ends early. 1 when that's over as well.
static int be_silent(Voice *v, Unpack *u) {
    Feed *look = u->look ? u->look : u->feed;
    pthread_mutex_lock(&look->lock);
    int has = look->picture >= 0, over = look->over || look->error, waits = has && !over && !look->pictures.count && look->far;
    double end = fmax(look->length, over ? look->pictures.to : 0);
    pthread_mutex_unlock(&look->lock);
    if (isnan(u->base)) { u->base = u->want; u->count = 0; u->mark_due = 1; }
    if (u->cut > 0 && u->cut < end) end = u->cut;
    int rate = u->in_rate ? u->in_rate : v->rate;
    double here = u->base + (double)u->count / rate;
    if (!has || (here >= end && (over || end > 0))) return 1;
    if (waits) return 0;
    if (u->swr) { drain_swr(v, u); u->in_rate = 0; u->base = here; u->count = 0; rate = v->rate; }
    int n = v->rate / 50;
    if (end > here && (end - here) * v->rate < n) n = (int)ceil((end - here) * v->rate);
    if (!room_for(u, u->out_count + n, v->channels)) return 1;
    if (u->mark_due) { u->has_mark = 1; u->mark_offset = u->out_count; u->mark_at = here; u->mark_due = 0; }
    memset(u->out + (size_t)u->out_count * v->channels, 0, sizeof(float) * n * v->channels);
    u->out_count += n;
    u->count += n;
    return 0;
}

/// Puts what's ready into the ring. 1 when all of it went in.
static int put(Voice *v, Unpack *u) {
    int done = 0, c = v->channels;
    pthread_mutex_lock(&v->lock);
    if (u->turn != v->turn) { pthread_mutex_unlock(&v->lock); return 0; }
    // The loudspeaker sleeps, so nobody jumps for us.
    if (atomic_load(&v->low) < atomic_load(&v->skip) && !speaker_is_on()) { hold(v); jump(v); v->level = 0; let(v); }
    int64_t w = atomic_load(&v->w), space = v->room - (w - atomic_load(&v->low));
    if (u->has_mark) {
        int n = atomic_load(&v->mark_count);
        v->marks[n % MARKS] = (Mark){w - u->out_from + u->mark_offset, u->item, u->fresh, u->mark_at};
        atomic_store(&v->mark_count, n + 1);
        u->has_mark = u->fresh = 0;
    }
    int n = u->out_count - u->out_from;
    if (n > space) n = (int)space;
    for (int i = 0; i < n;) {
        int place = (int)((w + i) & (v->room - 1)), part = v->room - place < n - i ? v->room - place : n - i;
        memcpy(v->ring + (size_t)place * c, u->out + (size_t)(u->out_from + i) * c, sizeof(float) * part * c);
        i += part;
    }
    if (n > 0) { atomic_store(&v->whole, 0); atomic_store(&v->w, w + n); u->out_from += n; }
    if (u->out_from == u->out_count) { u->out_from = u->out_count = 0; done = 1; }
    pthread_mutex_unlock(&v->lock);
    return done;
}

/// One step of unpacking. 1 when it should go on right away, 0 when there's nothing to do right now.
static int unpack(Voice *v, Unpack *u) {
    if (u->out_count) return put(v, u);
    if (u->broken) return 0;
    int r;
    if (!u->feed || u->over) {
        // The next item in line, if it's there already.
        pthread_mutex_lock(&v->lock);
        if (u->turn != v->turn) { pthread_mutex_unlock(&v->lock); return 1; }
        if (u->over) {
            if (v->now + 1 >= v->count) {
                if (!atomic_load(&v->whole)) {
                    pthread_mutex_unlock(&v->lock);
                    drain_swr(v, u);
                    if (u->out_count) return 1;
                    pthread_mutex_lock(&v->lock);
                    if (u->turn == v->turn && v->now + 1 >= v->count) atomic_store(&v->whole, 1);
                }
                pthread_mutex_unlock(&v->lock);
                return 0;
            }
            v->now++;
            v->want = v->items[v->now].start;
            u->fresh = 1;
            u->over = 0;
            close_codec(u);
        }
        if (v->now >= v->count) { pthread_mutex_unlock(&v->lock); return 0; }
        Item item = v->items[v->now];
        double want = v->want;
        v->items[v->now].begun = 1;
        feed_keep(item.feed); feed_keep(item.look);
        pthread_mutex_unlock(&v->lock);
        listen_to(v, u, item.feed);
        pthread_mutex_lock(&item.feed->lock);
        int serial = item.feed->serial;
        pthread_mutex_unlock(&item.feed->lock);
        r = open_item(v, u, &item, want, serial);
        if (r < 0) { u->broken = r; u->item = item.id; }
        feed_drop(item.feed); feed_drop(item.look);
        return r > 0;
    }
    if (!u->codec) { if (be_silent(v, u)) u->over = 1; return u->out_count || u->over; }
    r = avcodec_is_open(u->codec) ? avcodec_receive_frame(u->codec, u->frame) : AVERROR(EAGAIN);
    if (r >= 0) {
        r = convert(v, u, u->frame);
        av_frame_unref(u->frame);
        if (r == 1) u->over = 1; else if (r < 0) { if (++u->bad > 50) u->broken = r; } else u->bad = 0;
        return 1;
    }
    if (r == AVERROR_EOF) {
        // The film may go on without its sound.
        avcodec_free_context(&u->codec);
        if (!u->look && !feed_shows(u->feed)) u->over = 1;
        return 1;
    }
    AVPacket *p = NULL;
    switch (feed_take(u->feed, 0, u->serial, &p)) {
    case FEED_PACKET:
        if (!avcodec_is_open(u->codec)) {
            u->unit = u->codec->pkt_timebase = p->time_base;
            r = avcodec_open2(u->codec, NULL, NULL);
            if (r < 0) { av_packet_free(&p); u->broken = r; return 1; }
        }
        r = avcodec_send_packet(u->codec, p);
        av_packet_free(&p);
        if (r < 0 && r != AVERROR(EAGAIN) && ++u->bad > 200) u->broken = r;
        return 1;
    case FEED_END:
        if (u->draining || !avcodec_is_open(u->codec)) { avcodec_free_context(&u->codec); if (!u->look && !feed_shows(u->feed)) u->over = 1; return 1; }
        u->draining = 1;
        avcodec_send_packet(u->codec, NULL);
        return 1;
    case FEED_BROKEN:
        pthread_mutex_lock(&u->feed->lock);
        u->broken = u->feed->error ? u->feed->error : u->feed->state;
        pthread_mutex_unlock(&u->feed->lock);
        return 1;
    case FEED_STALE: return 0;
    default: return 0;
    }
}

/// The loudspeaker is another one now, or it's known for the first time.
static void refit(Voice *v) {
    int rate, channels, kind = speaker_kind(&rate, &channels);
    if (!kind || kind == atomic_load(&v->kind)) return;
    pthread_mutex_lock(&v->lock);
    int had = v->ring != NULL && v->count > 0;
    int item = v->hears < v->count ? v->hears : 0;
    double at = had ? voice_place(v, v->items[item].id) : 0;
    hold(v);
    int room = 1;
    while (room < rate) room *= 2;
    free(v->ring); free(v->tail); free(v->mono); free(v->tail_mono); free(v->block); free(v->pair);
    tf_sound_free(v->sound); tf_sound_free(v->sounds);
    v->ring = calloc((size_t)room * channels, sizeof(float));
    v->tail = calloc((size_t)(rate / 50 + 16) * channels, sizeof(float));
    v->mono = calloc(rate / 10 + 64, sizeof(float));
    v->tail_mono = calloc(rate / 50 + 16, sizeof(float));
    v->block = calloc((size_t)BLOCK * channels, sizeof(float));
    v->pair = calloc(BLOCK * 2, sizeof(float));
    v->sound = channels > 1 ? tf_sound_new(rate, 2) : NULL;
    v->sounds = channels != 2 ? tf_sound_new(rate, channels) : NULL;
    v->room = room; v->rate = rate; v->channels = channels;
    v->smooth = 1 - expf(-1 / (0.010f * rate));
    v->level = 0;
    atomic_store(&v->skip, atomic_load(&v->w));
    jump(v);
    atomic_store(&v->kind, kind);
    let(v);
    if (had) {
        for (int i = item; i < v->count; i++) {
            Item *it = &v->items[i];
            double to = i == item ? at >= 0 ? at : v->want : it->start;
            if (i == item) v->want = to;
            if (!it->begun || it->feed->live) continue;
            if (i != item) it->begun = 0;
            feed_seek(it->feed, to, 0);
            if (it->look && it->look != it->feed) feed_seek(it->look, to, 0);
        }
        v->now = item;
        v->resume = 0;
        v->turn++;
    }
    atomic_store(&v->primed, 0);
    atomic_store(&v->whole, 0);
    pthread_mutex_unlock(&v->lock);
}

static jmethodID ear_tell;

/// The whole life of a voice, on a thread that Kotlin made for it.
SPEAKER(void, voiceRun, jlong v_) {
    FROM(Voice, v);
    jclass type = (*env)->GetObjectClass(env, v->ear);
    ear_tell = (*env)->GetMethodID(env, type, "tell", "(IIID)V");
    Unpack u = {.turn = -1, .item = -1, .base = NAN, .frame = av_frame_alloc()};
    int told_ready = 0, told_epoch = -1, told_broken = 0, told_ended = 0;
    double told_length = -1, waited = 0;
#define TELL(what, item, value) do { (*env)->CallVoidMethod(env, v->ear, ear_tell, (jint)(what), (jint)(item), (jint)epoch, (jdouble)(value)); if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env); } while (0)
    while (!atomic_load(&v->stop)) {
        refit(v);
        if (!v->ring) { speaker_look(); bell_wait(&v->bell, 5); continue; }
        pthread_mutex_lock(&v->lock);
        if (u.turn != v->turn) {
            u.turn = v->turn;
            close_codec(&u);
            close_swr(&u);
            u.out_count = u.out_from = u.has_mark = u.mark_due = 0;
            u.broken = u.over = u.fresh = 0;
            told_broken = 0;
            if (v->resume) u.over = 1;
            else {
                u.since = moment();
                waited = told_ended = 0;
                atomic_store(&v->primed, 0);
                atomic_store(&v->starved, 0);
            }
            v->resume = 0;
        }
        int epoch = v->epoch, count = v->count, hears = v->hears;
        if (epoch != told_epoch) { told_epoch = epoch; told_ready = 0; told_length = -1; }
        Item ids[ITEMS];
        memcpy(ids, v->items, sizeof ids);
        for (int i = 0; i < count; i++) if (ids[i].id == u.item) u.cut = ids[i].cut;
        for (int i = 0; i < count; i++) { feed_keep(ids[i].feed); feed_keep(ids[i].look); }
        pthread_mutex_unlock(&v->lock);
        int busy = 0;
        for (int i = 0; i < 16 && (busy = unpack(v, &u)); i++) {}

        // How it's going.
        int64_t r = atomic_load(&v->r), w = atomic_load(&v->w), skip = atomic_load(&v->skip);
        double ready = (double)(w - (r > skip ? r : skip)) / v->rate, least = atomic_load(&v->speed) == 1 ? 0.1 : 0.3;
        int whole = atomic_load(&v->whole), primed = atomic_load(&v->primed);
        if (primed && atomic_exchange(&v->starved, 0) && !whole && ready < least) {
            atomic_store(&v->primed, primed = 0);
            waited = 1;
            u.since = moment();
            if (!u.broken && told_ready) { told_ready = 0; if (hears < count) TELL(TELL_WAITING, ids[hears].id, 0); }
        }
        if (!primed && count && (ready > 0 || whole)) {
            Feed *f = u.feed, *look = hears < count ? ids[hears].look : NULL;
            int far = f && f->far, enough = whole || u.broken || (ready >= least && (!far || ready + feed_ahead(f) >= (waited ? 1.5 : 0.8)));
            if (enough && look && !u.broken && moment() - u.since < 5) {
                pthread_mutex_lock(&look->lock);
                if (look->sees && !look->error && (look->state == 0 || (look->state > 0 && look->picture >= 0 && !look->seen))) enough = 0;
                pthread_mutex_unlock(&look->lock);
            }
            pthread_mutex_lock(&v->lock);
            if (enough && u.turn == v->turn) { atomic_store(&v->starved, 0); atomic_store(&v->primed, primed = 1); }
            pthread_mutex_unlock(&v->lock);
            if (primed) speaker_look();
        }
        if (primed && !told_ready && hears < count) { told_ready = 1; TELL(TELL_READY, ids[hears].id, 0); }
        if (told_ready && hears < count) {
            // The length may only be found out on the way.
            double length = 0;
            Feed *both[2] = {ids[hears].feed, ids[hears].look};
            for (int i = 0; i < 2; i++) if (both[i]) { pthread_mutex_lock(&both[i]->lock); length = fmax(length, both[i]->length); pthread_mutex_unlock(&both[i]->lock); }
            if (told_length >= 0 && fabs(length - told_length) > 0.01) TELL(TELL_LENGTH, ids[hears].id, length);
            told_length = length;
        }
        // Which one is heard.
        double x = heard(v);
        Mark m;
        if (x >= 0 && mark_of(v, x, &m) >= 0) {
            int place = -1;
            for (int i = 0; i < count; i++) if (ids[i].id == m.item) place = i;
            while (hears < place) {
                pthread_mutex_lock(&v->lock);
                int same = epoch == v->epoch && v->hears == hears;
                if (same) v->hears = hears + 1;
                pthread_mutex_unlock(&v->lock);
                if (!same) break;
                hears++;
                told_ended = 0;
                told_length = -1;
                TELL(TELL_ARRIVED, ids[hears].id, 0);
            }
        }
        // Before a jump has happened, the end is still the one of what came before.
        int64_t done = atomic_load(&v->r) < atomic_load(&v->skip) ? -1 : atomic_load(&v->done);
        if (done < 0) told_ended = 0;
        else if (!told_ended && !u.broken && hears < count && speaker_heard(NULL) >= done) {
            int held = atomic_load(&v->held);
            told_ended = 1;
            TELL(TELL_ENDED, ids[hears].id, held);
        }
        // What went wrong only matters when it's needed.
        if (u.broken && !told_broken && !u.out_count && (ready <= 0 || !primed)) {
            int last = hears < count && u.item == ids[hears].id;
            if (last || ready <= 0) { told_broken = 1; atomic_store(&v->primed, 0); TELL(TELL_BROKE, u.item, u.broken); }
        }
        for (int i = 0; i < count; i++) { feed_drop(ids[i].feed); feed_drop(ids[i].look); }
        if (!busy) {
            // A change that somebody waits for is noticed at once, everything else in good time.
            int soon = done >= 0 || (primed && atomic_load(&v->wants) && (whole || atomic_load(&v->mark_count) > v->mark + 1 || ready < 0.3));
            bell_wait(&v->bell, soon ? 4 : primed ? 100 : 20);
        }
    }
    speaker_remove(v);
    listen_to(v, &u, NULL);
    close_codec(&u);
    close_swr(&u);
    av_frame_free(&u.frame);
    free(u.out);
    pthread_mutex_lock(&v->lock);
    for (int i = 0; i < v->count; i++) { feed_drop(v->items[i].feed); feed_drop(v->items[i].look); }
    v->count = 0;
    pthread_mutex_unlock(&v->lock);
    (*env)->DeleteGlobalRef(env, v->ear);
    voice_drop(v);
}

Voice *voice_keep(Voice *v) { atomic_fetch_add(&v->refs, 1); return v; }
void voice_drop(Voice *v) {
    if (!v || atomic_fetch_sub(&v->refs, 1) > 1) return;
    free(v->ring); free(v->tail); free(v->mono); free(v->tail_mono); free(v->block); free(v->pair);
    tf_sound_free(v->sound); tf_sound_free(v->sounds);
    pthread_mutex_destroy(&v->lock);
    bell_free(&v->bell);
    free(v);
}

// MARK: Commands. All of them come from one thread, and none of them waits.

SPEAKER(jlong, voiceNew, jobject ear) {
    Voice *v = calloc(1, sizeof *v);
    if (!v) return 0;
    atomic_store(&v->refs, 2);  // one for the thread, one for Kotlin
    atomic_store(&v->volume, 1); atomic_store(&v->speed, 1);
    atomic_store(&v->done, -1); atomic_store(&v->pass, -1);
    v->mark = -1;
    v->gain = 1;
    pthread_mutex_init(&v->lock, NULL);
    bell_new(&v->bell);
    v->ear = (*env)->NewGlobalRef(env, ear);
    speaker_add(v);
    return (jlong)(intptr_t)v;
}
SPEAKER(void, voiceEnd, jlong v_) { FROM(Voice, v); atomic_store(&v->stop, 1); atomic_store(&v->wants, 0); bell_ring(&v->bell); voice_drop(v); }

static void begin_again(Voice *v) {
    // The loudspeaker mustn't be in the middle of noticing the end of what was there.
    hold(v);
    atomic_store(&v->primed, 0);
    atomic_store(&v->whole, 0);
    atomic_store(&v->pass, -1);
    atomic_store(&v->held, 0);
    atomic_store(&v->done, -1);
    atomic_store(&v->skip, atomic_load(&v->w));
    let(v);
    v->resume = 0;
    v->turn++;
}
/// Everything after this one has to be read again from its beginning, if it was read already.
static void rewind_after(Voice *v, int place) {
    for (int i = place; i < v->count; i++) {
        Item *it = &v->items[i];
        if (it->begun) { feed_seek(it->feed, it->start, 0); if (it->look && it->look != it->feed) feed_seek(it->look, it->start, 0); }
        it->begun = 0;
    }
}
static void remove_item(Voice *v, int place) {
    Item it = v->items[place];
    memmove(&v->items[place], &v->items[place + 1], sizeof(Item) * (v->count - place - 1));
    v->count--;
    feed_drop(it.feed); feed_drop(it.look);
}

/// Everything off, and this on. Without a feed there's only silence. Returns the number that whatever is told from now on carries.
SPEAKER(jint, voicePut, jlong v_, jint id, jlong feed_, jlong look_, jdouble at) {
    FROM(Voice, v); FROM(Feed, feed); FROM(Feed, look);
    pthread_mutex_lock(&v->lock);
    while (v->count) remove_item(v, v->count - 1);
    if (feed) v->items[v->count++] = (Item){.id = id, .feed = feed_keep(feed), .look = feed_keep(look), .start = 0};
    v->now = v->hears = 0;
    v->want = at > 0 ? at : 0;
    begin_again(v);
    int epoch = ++v->epoch;
    pthread_mutex_unlock(&v->lock);
    bell_ring(&v->bell);
    return epoch;
}
SPEAKER(jboolean, voiceLine, jlong v_, jint id, jlong feed_, jlong look_) {
    FROM(Voice, v); FROM(Feed, feed); FROM(Feed, look);
    pthread_mutex_lock(&v->lock);
    int fits = v->count < ITEMS;
    if (fits) v->items[v->count++] = (Item){.id = id, .feed = feed_keep(feed), .look = feed_keep(look)};
    pthread_mutex_unlock(&v->lock);
    bell_ring(&v->bell);
    return fits != 0;
}
/// Takes one off. When it's the one that's heard, the next one begins.
SPEAKER(jint, voiceDrop, jlong v_, jint id) {
    FROM(Voice, v);
    pthread_mutex_lock(&v->lock);
    int place = -1;
    for (int i = 0; i < v->count; i++) if (v->items[i].id == id) place = i;
    if (place >= 0 && place < v->hears) { remove_item(v, place); v->hears--; v->now--; }
    else if (place == v->hears && place >= 0) {
        // The next one may be in the ring already. Then it's only a jump away.
        int64_t from = -1;
        int mark = 0;
        if (place + 1 < v->count) {
            int count = atomic_load(&v->mark_count);
            for (int i = count - 1; i >= 0 && i > count - MARKS; i--) { Mark *m = &v->marks[i % MARKS]; if (m->item == v->items[place + 1].id && m->fresh && m->from >= atomic_load(&v->skip)) { from = m->from; mark = i; break; } }
        }
        int here = from >= 0 && from <= atomic_load(&v->w);
        remove_item(v, place);
        if (here) {
            v->now--;
            atomic_store(&v->pass, mark);
            atomic_store(&v->done, -1);
            speaker_look();
            if (from > atomic_load(&v->skip)) atomic_store(&v->skip, from);
        } else {
            v->now = v->hears;
            v->want = v->now < v->count ? v->items[v->now].start : 0;
            rewind_after(v, v->now);
            begin_again(v);
        }
        v->epoch++;
    } else if (place > 0) {
        if (v->now >= place) {
            // It was unpacked already: the ring is taken back to where it begins.
            int count = atomic_load(&v->mark_count), first = -1;
            for (int i = count - 1; i >= 0 && i > count - MARKS; i--) if (v->marks[i % MARKS].item == id && v->marks[i % MARKS].from >= atomic_load(&v->skip)) first = i;
            hold(v);
            int played = first >= 0 && atomic_load(&v->r) >= v->marks[first % MARKS].from;
            if (first >= 0 && !played) { int64_t from = v->marks[first % MARKS].from; atomic_store(&v->mark_count, first); if (from < atomic_load(&v->w)) atomic_store(&v->w, from); }
            let(v);
            if (played) atomic_store(&v->skip, atomic_load(&v->w));
            atomic_store(&v->whole, 0);
            remove_item(v, place);
            rewind_after(v, place);
            v->now = place - 1;
            v->resume = 1;
            v->turn++;
        } else remove_item(v, place);
    }
    int epoch = v->epoch;
    pthread_mutex_unlock(&v->lock);
    bell_ring(&v->bell);
    return epoch;
}
/// Another place in this item. `rough` when it only has to be about there, and quickly.
SPEAKER(jint, voiceSeek, jlong v_, jint id, jdouble to, jboolean rough) {
    FROM(Voice, v);
    pthread_mutex_lock(&v->lock);
    int place = -1;
    for (int i = 0; i < v->count; i++) if (v->items[i].id == id) place = i;
    if (place >= 0) {
        Item *it = &v->items[place];
        v->hears = v->now = place;
        v->want = to > 0 ? to : 0;
        begin_again(v);
        if (!it->feed->live) feed_seek(it->feed, v->want, rough);
        if (it->look && it->look != it->feed) feed_seek(it->look, v->want, rough);
        it->begun = 1;
        rewind_after(v, place + 1);
        v->epoch++;
    }
    int epoch = v->epoch;
    pthread_mutex_unlock(&v->lock);
    bell_ring(&v->bell);
    return epoch;
}
SPEAKER(void, voicePlay, jlong v_, jboolean on) {
    FROM(Voice, v);
    // Somebody wants to go on after the end of a song, where it had stopped.
    if (on && atomic_load(&v->held)) { atomic_store(&v->pass, v->mark + 1); atomic_store(&v->done, -1); }
    atomic_store(&v->wants, on);
    bell_ring(&v->bell);
    speaker_look();
}
SPEAKER(void, voiceAdvances, jlong v_, jboolean on) { FROM(Voice, v); atomic_store(&v->advances, on); if (on && atomic_load(&v->held)) { atomic_store(&v->done, -1); speaker_look(); } }
SPEAKER(void, voiceVolume, jlong v_, jfloat volume) { FROM(Voice, v); atomic_store(&v->volume, volume); }
SPEAKER(void, voiceSpeed, jlong v_, jfloat speed) { FROM(Voice, v); atomic_store(&v->speed, speed < 0.25f ? 0.25f : speed > 4 ? 4 : speed); }
SPEAKER(void, voiceCut, jlong v_, jint id, jdouble end) {
    FROM(Voice, v);
    pthread_mutex_lock(&v->lock);
    for (int i = 0; i < v->count; i++) if (v->items[i].id == id) v->items[i].cut = end;
    pthread_mutex_unlock(&v->lock);
}
SPEAKER(jdouble, voicePlace, jlong v_, jint id) { FROM(Voice, v); return voice_place(v, id); }

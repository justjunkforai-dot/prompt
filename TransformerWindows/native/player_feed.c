// Reads files, and what Kotlin gets from the internet, on a thread per file. What was read stays packed until somebody wants it.
#include "player.h"
#include <math.h>
#include <stdlib.h>
#include <string.h>
#include <libavutil/avstring.h>
#include <libavutil/bprint.h>

// MARK: JNI and text

char *jni_text(JNIEnv *env, jbyteArray bytes) {
    if (!bytes) return NULL;
    jsize size = (*env)->GetArrayLength(env, bytes);
    char *out = malloc(size + 1);
    if (!out) return NULL;
    (*env)->GetByteArrayRegion(env, bytes, 0, size, (jbyte *)out);
    out[size] = 0;
    return out;
}
jbyteArray jni_bytes(JNIEnv *env, const void *data, int64_t size) {
    if (!data || size > INT32_MAX) return NULL;
    jbyteArray out = (*env)->NewByteArray(env, (jsize)size);
    if (out) (*env)->SetByteArrayRegion(env, out, 0, (jsize)size, data);
    return out;
}

// MARK: Packets that wait

static void queue_clear(Queue *q) {
    for (; q->count; q->count--) { av_packet_free(&q->list[q->head]); q->head = (q->head + 1) % q->room; }
    q->head = 0;
    q->bytes = 0;
    q->from = q->to = 0;
}
static int queue_add(Queue *q, AVPacket *p, double time, double length) {
    if (q->count == q->room) {
        int room = q->room ? q->room * 2 : 256;
        AVPacket **list = malloc(room * sizeof *list);
        if (!list) return 0;
        for (int i = 0; i < q->count; i++) list[i] = q->list[(q->head + i) % q->room];
        free(q->list);
        q->list = list; q->head = 0; q->room = room;
    }
    AVPacket *mine = av_packet_alloc();
    if (!mine) return 0;
    av_packet_move_ref(mine, p);
    q->list[(q->head + q->count++) % q->room] = mine;
    q->bytes += mine->size + 200;
    if (!isnan(time)) { if (q->count == 1) q->from = time; if (time + length > q->to || time + length < q->to - 10) q->to = time + length; }
    return 1;
}

// MARK: The feed

Feed *feed_keep(Feed *f) { if (f) atomic_fetch_add(&f->refs, 1); return f; }
void feed_drop(Feed *f) {
    if (!f || atomic_fetch_sub(&f->refs, 1) > 1) return;
    queue_clear(&f->sounds); queue_clear(&f->pictures);
    free(f->sounds.list); free(f->pictures.list);
    for (int i = 0; i < f->cue_count; i++) free(f->cues[i].text);
    free(f->cues);
    pthread_mutex_destroy(&f->lock);
    bell_free(&f->bell);
    avcodec_parameters_free(&f->kinds[0]); avcodec_parameters_free(&f->kinds[1]);
    av_free(f->about);
    free(f->path);
    free(f);
}

/// Whoever waits for something from here has a look.
static void feed_tell(Feed *f) { if (f->hears) bell_ring(f->hears); if (f->sees) bell_ring(f->sees); }

int feed_seek(Feed *f, double seconds, int rough) {
    pthread_mutex_lock(&f->lock);
    // What hasn't been touched yet begins at the beginning anyway.
    if (!(f->fresh && seconds <= 0 && f->want <= 0)) {
        f->want = seconds;
        f->asked = 1;
        f->over = 0;
        f->rough = rough;
        f->seen = 0;
        f->serial++;
        queue_clear(&f->sounds); queue_clear(&f->pictures);
        f->error = 0;
    }
    int serial = f->serial;
    pthread_mutex_unlock(&f->lock);
    bell_ring(&f->bell);
    return serial;
}

int feed_take(Feed *f, int picture, int serial, AVPacket **out) {
    Queue *q = picture ? &f->pictures : &f->sounds;
    int result;
    pthread_mutex_lock(&f->lock);
    if (serial != f->serial) result = FEED_STALE;
    else if (q->count) {
        *out = q->list[q->head];
        q->head = (q->head + 1) % q->room;
        q->count--;
        q->bytes -= (*out)->size + 200;
        if ((*out)->pts != AV_NOPTS_VALUE) q->from = (*out)->pts * av_q2d((*out)->time_base) - f->zero;
        f->fresh = 0;
        result = FEED_PACKET;
    } else result = f->state < 0 || f->error ? FEED_BROKEN : f->over ? FEED_END : FEED_WAIT;
    pthread_mutex_unlock(&f->lock);
    if (result == FEED_PACKET) bell_ring(&f->bell);
    return result;
}

AVCodecParameters *feed_kind(Feed *f, int picture) {
    AVCodecParameters *out = NULL;
    pthread_mutex_lock(&f->lock);
    if (f->kinds[picture] && (out = avcodec_parameters_alloc())) avcodec_parameters_copy(out, f->kinds[picture]);
    pthread_mutex_unlock(&f->lock);
    return out;
}

int feed_shows(Feed *f) { pthread_mutex_lock(&f->lock); int shows = f->picture >= 0; pthread_mutex_unlock(&f->lock); return shows; }

double feed_ahead(Feed *f) {
    pthread_mutex_lock(&f->lock);
    Queue *q = f->sound >= 0 ? &f->sounds : &f->pictures;
    double ahead = f->over ? 1e9 : q->count ? fmax(0, q->to - q->from) : 0;
    pthread_mutex_unlock(&f->lock);
    return ahead;
}

// MARK: Reading

static int stopped(void *who) { return atomic_load(&((Feed *)who)->stop); }

static struct { jmethodID kind, read, size, seek, length; } tap;

static int tap_read(void *who, uint8_t *buffer, int size) {
    Feed *f = who;
    JNIEnv *env = f->env;
    if (atomic_load(&f->stop)) return AVERROR_EXIT;
    if (size > 65536) size = 65536;
    int got = (*env)->CallIntMethod(env, f->tap, tap.read, (jlong)f->place, f->room, (jint)size);
    if ((*env)->ExceptionCheck(env)) { (*env)->ExceptionClear(env); return AVERROR(EIO); }
    if (got == -1) return AVERROR_EOF;
    if (got <= 0) return atomic_load(&f->stop) ? AVERROR_EXIT : AVERROR(EIO);
    (*env)->GetByteArrayRegion(env, f->room, 0, got, (jbyte *)buffer);
    f->place += got;
    return got;
}
static int64_t tap_seek(void *who, int64_t to, int how) {
    Feed *f = who;
    JNIEnv *env = f->env;
    if (how & AVSEEK_SIZE || (how & ~AVSEEK_FORCE) == SEEK_END) {
        f->size = (*env)->CallLongMethod(env, f->tap, tap.size);
        if ((*env)->ExceptionCheck(env)) { (*env)->ExceptionClear(env); f->size = -1; }
        if (f->size < 0) return AVERROR(ENOSYS);
        if (how & AVSEEK_SIZE) return f->size;
        to += f->size;
    } else if ((how & ~AVSEEK_FORCE) == SEEK_CUR) to += f->place;
    if (to < 0) return AVERROR(EINVAL);
    return f->place = to;
}

static void feed_close(Feed *f) {
    if (!f->in) return;
    AVIOContext *io = f->tap ? f->in->pb : NULL;
    if (f->texts) for (unsigned i = 0; i < f->in->nb_streams; i++) avcodec_free_context(&f->texts[i]);
    av_freep(&f->texts);
    avformat_close_input(&f->in);
    if (io) { av_freep(&io->buffer); avio_context_free(&io); }
}

static void open_texts(Feed *f) {
    for (unsigned i = 0; f->texts && i < f->in->nb_streams; i++) {
        AVStream *s = f->in->streams[i];
        const AVCodecDescriptor *d = avcodec_descriptor_get(s->codecpar->codec_id);
        if (s->codecpar->codec_type != AVMEDIA_TYPE_SUBTITLE || !d || !(d->props & AV_CODEC_PROP_TEXT_SUB)) continue;
        const AVCodec *codec = avcodec_find_decoder(s->codecpar->codec_id);
        AVCodecContext *c = codec ? avcodec_alloc_context3(codec) : NULL;
        if (c && avcodec_parameters_to_context(c, s->codecpar) >= 0) { c->pkt_timebase = s->time_base; if (avcodec_open2(c, codec, NULL) >= 0) f->texts[i] = c; }
        if (!f->texts[i]) avcodec_free_context(&c);
    }
}

/// Which of the sounds it is. Under the lock.
static void choose(Feed *f, int sound) {
    if (f->sound >= 0 && f->sound != sound && f->sound < (int)f->in->nb_streams) f->in->streams[f->sound]->discard = AVDISCARD_ALL;
    f->sound = sound;
    f->samples = 0;
    avcodec_parameters_free(&f->kinds[0]);
    if (sound < 0) return;
    AVStream *s = f->in->streams[sound];
    s->discard = AVDISCARD_DEFAULT;
    f->exact = av_match_name("mp4", f->in->iformat->name) && s->time_base.num == 1 && s->time_base.den == s->codecpar->sample_rate;
    if ((f->kinds[0] = avcodec_parameters_alloc())) avcodec_parameters_copy(f->kinds[0], s->codecpar);
    // What iTunes writes about the silence at both ends. FFmpeg only looks at the one in front.
    AVDictionaryEntry *e = av_dict_get(f->in->metadata, "iTunSMPB", NULL, 0);
    if (!e) e = av_dict_get(s->metadata, "iTunSMPB", NULL, 0);
    unsigned before, after;
    unsigned long long count;
    if (e && f->picture < 0 && sscanf(e->value, "%*x %x %x %llx", &before, &after, &count) == 3 && before < 16384 && count > 0) f->samples = (int64_t)count;
}

/// Finds out what's in it, and which second it begins with. 0, or what went wrong.
static int feed_open(Feed *f, double *zero) {
    AVFormatContext *in = avformat_alloc_context();
    AVDictionary *options = NULL;
    int r;
    if (!in) return AVERROR(ENOMEM);
    in->interrupt_callback = (AVIOInterruptCB){stopped, f};
    in->flags |= AVFMT_FLAG_GENPTS;
    if (f->tap) {
        uint8_t *buffer = av_malloc(65536);
        in->pb = avio_alloc_context(buffer, 65536, 0, f, tap_read, NULL, tap_seek);
        f->size = (*f->env)->CallLongMethod(f->env, f->tap, tap.size);
        if ((*f->env)->ExceptionCheck(f->env)) { (*f->env)->ExceptionClear(f->env); f->size = -1; }
        in->pb->seekable = f->timed || f->live ? 0 : AVIO_SEEKABLE_NORMAL;
        // Reading a whole song only to find a second in it takes too long from far away.
        in->flags |= AVFMT_FLAG_CUSTOM_IO | AVFMT_FLAG_FAST_SEEK;
        in->max_analyze_duration = f->live ? AV_TIME_BASE : 3 * AV_TIME_BASE;
        // The sound of a sharp film may only begin behind its first picture, which is big.
        if (f->live || f->timed) in->probesize = f->live && !f->parts ? 1 << 18 : 1 << 22;
    }
    AVIOContext *io = in->pb;
    r = avformat_open_input(&in, f->tap ? NULL : f->path, NULL, &options);
    av_dict_free(&options);
    if (r < 0) { if (io) { av_freep(&io->buffer); avio_context_free(&io); } return r; }
    f->in = in;
    // Containers that tell everything in their first lines don't need to be read further.
    if ((r = avformat_find_stream_info(in, NULL)) < 0) return r;
    f->texts = av_calloc(in->nb_streams, sizeof *f->texts);
    if (f->shows) open_texts(f);
    int picture = f->shows ? av_find_best_stream(in, AVMEDIA_TYPE_VIDEO, -1, -1, NULL, 0) : -1;
    if (picture >= 0 && in->streams[picture]->disposition & AV_DISPOSITION_ATTACHED_PIC) picture = -1;
    int sound = av_find_best_stream(in, AVMEDIA_TYPE_AUDIO, f->sound >= 0 && f->sound < (int)in->nb_streams ? f->sound : -1, picture, NULL, 0);
    if (sound < 0) sound = av_find_best_stream(in, AVMEDIA_TYPE_AUDIO, -1, -1, NULL, 0);
    for (unsigned i = 0; i < in->nb_streams; i++) {
        AVStream *s = in->streams[i];
        int reads = (int)i == picture || (int)i == sound;
        s->discard = reads || (f->texts && f->texts[i]) ? AVDISCARD_DEFAULT : AVDISCARD_ALL;
    }
    char *about = describe(in);
    pthread_mutex_lock(&f->lock);
    av_free(f->about);
    f->about = about;
    f->picture = picture;
    choose(f, sound);
    avcodec_parameters_free(&f->kinds[1]);
    if (picture >= 0 && (f->kinds[1] = avcodec_parameters_alloc())) { avcodec_parameters_copy(f->kinds[1], in->streams[picture]->codecpar); f->kinds[1]->sample_aspect_ratio = av_guess_sample_aspect_ratio(in, in->streams[picture], NULL); }
    // Sound that begins before its own beginning is only there to warm the decoder up.
    *zero = in->start_time == AV_NOPTS_VALUE || in->start_time < 0 ? 0 : in->start_time / (double)AV_TIME_BASE;
    if (!f->timed) f->length = in->duration > 0 && !f->live ? in->duration / (double)AV_TIME_BASE : 0;
    pthread_mutex_unlock(&f->lock);
    return picture < 0 && sound < 0 ? AVERROR_STREAM_NOT_FOUND : 0;
}

/// Every line of a subtitle as plain text.
static char *plain(const AVSubtitle *s) {
    size_t used = 0, room = 1;
    for (unsigned i = 0; i < s->num_rects; i++) room += (s->rects[i]->ass ? strlen(s->rects[i]->ass) : 0) + (s->rects[i]->text ? strlen(s->rects[i]->text) : 0) + 1;
    char *out = calloc(1, room);
    for (unsigned i = 0; out && i < s->num_rects; i++) {
        const char *t = s->rects[i]->ass;
        if (t) for (int commas = 0; *t && commas < 8; t++) commas += *t == ',';  // order, layer, style, name, three margins, effect
        else t = s->rects[i]->text;
        if (!t) continue;
        if (used) out[used++] = '\n';
        for (int drawing = 0; *t; t++) {
            if (*t == '{' && t[1] == '\\') {  // {\i1}
                const char *end = strchr(t, '}');
                if (end) { for (const char *p = t; p < end; p++) if (p[0] == '\\' && p[1] == 'p' && p[2] >= '0' && p[2] <= '9') drawing = p[2] != '0'; t = end; continue; }
            }
            if (drawing) continue;
            if (*t == '\\' && (t[1] == 'N' || t[1] == 'n')) { out[used++] = '\n'; t++; }
            else if (*t == '\\' && t[1] == 'h') { out[used++] = ' '; t++; }
            else if (*t != '\r') out[used++] = *t;
        }
    }
    while (out && used && (out[used - 1] == '\n' || out[used - 1] == ' ')) out[--used] = 0;
    if (out && !used) { free(out); out = NULL; }
    return out;
}

static void add_cue(Feed *f, int stream, double from, double to, char *text) {
    pthread_mutex_lock(&f->lock);
    int known = 0;
    for (int i = f->cue_count - 1; i >= 0 && !known; i--) known = f->cues[i].stream == stream && fabs(f->cues[i].from - from) < 0.002 && !strcmp(f->cues[i].text, text);
    if (!known && f->cue_count == f->cue_room) {
        int room = f->cue_room ? f->cue_room * 2 : 64;
        Cue *more = realloc(f->cues, room * sizeof *more);
        if (more) { f->cues = more; f->cue_room = room; } else known = 1;
    }
    if (!known) f->cues[f->cue_count++] = (Cue){stream, from, to, text}; else free(text);
    pthread_mutex_unlock(&f->lock);
}

static void read_text(Feed *f, AVPacket *p) {
    AVSubtitle s = {0};
    int got = 0;
    double base = av_q2d(f->in->streams[p->stream_index]->time_base);
    if (p->pts == AV_NOPTS_VALUE || avcodec_decode_subtitle2(f->texts[p->stream_index], &s, &got, p) < 0 || !got) return;
    char *text = plain(&s);
    double from = p->pts * base - f->zero + f->shift + s.start_display_time / 1000.0;
    double length = p->duration > 0 ? p->duration * base : s.end_display_time && s.end_display_time != UINT32_MAX ? (s.end_display_time - s.start_display_time) / 1000.0 : 4;
    if (text) add_cue(f, p->stream_index, from, from + length, text);
    avsubtitle_free(&s);
}

/// Enough is ready. Called under the lock.
static int is_full(Feed *f) {
    int64_t bytes = f->sounds.bytes + f->pictures.bytes, most = f->picture >= 0 ? 160 << 20 : 64 << 20;
    double seconds = f->far == 0 ? 8 : f->far == 1 ? 120 : 1800;
    if (bytes > 4 * most) return 1;
    // One of the two has nothing left, because they lie far apart in the file: that has to end first.
    if (f->sound >= 0 && !f->sounds.count) return 0;
    if (f->picture >= 0 && !f->pictures.count) return 0;
    if (bytes > most) return 1;
    return (f->sound < 0 || f->sounds.to - f->sounds.from > seconds) && (f->picture < 0 || f->pictures.to - f->pictures.from > seconds);
}

/// Opens it, maybe once more, at this place of a feed that comes in parts.
static int begin(Feed *f, double begins) {
    double zero = 0;
    f->place = 0;
    int r = feed_open(f, &zero);
    pthread_mutex_lock(&f->lock);
    // Whoever unpacks it was told once what the file calls its beginning, and that stays so.
    if (!f->begun) { f->zero = zero - begins; f->shift = 0; f->begun = r >= 0; }
    // Parts are cut where a picture allows it, not to the sample. The clock inside of them is the better one, as long as it's still the same.
    else if (fabs(f->zero - f->shift - (zero - begins)) > 0.1) f->shift = f->zero - (zero - begins);
    if (r < 0) f->error = r;
    pthread_mutex_unlock(&f->lock);
    return r;
}

/// Goes to another place in the file.
static void jump(Feed *f, double seconds) {
    if (f->timed) {
        // The part that this second is in. What comes from there is a file of its own.
        double begins = (*f->env)->CallDoubleMethod(f->env, f->tap, tap.seek, seconds);
        if ((*f->env)->ExceptionCheck(f->env)) { (*f->env)->ExceptionClear(f->env); begins = 0; }
        feed_close(f);
        begin(f, begins);
        double length = (*f->env)->CallDoubleMethod(f->env, f->tap, tap.length);
        if ((*f->env)->ExceptionCheck(f->env)) { (*f->env)->ExceptionClear(f->env); length = 0; }
        pthread_mutex_lock(&f->lock);
        f->length = length;
        pthread_mutex_unlock(&f->lock);
        return;
    }
    if (f->live || (!f->in && begin(f, 0) < 0)) return;
    AVFormatContext *in = f->in;
    double early = seconds;
    // Decoders need a moment before what they say is right. That's thrown away again.
    if (f->picture < 0 && seconds > 0) early = fmax(0, seconds - 0.25);
    int64_t to = llrint((early + f->zero) * AV_TIME_BASE);
    if (early <= 0 && in->start_time != AV_NOPTS_VALUE) to = FFMIN(to, in->start_time);
    if (in->pb) { in->pb->eof_reached = 0; in->pb->error = 0; }
    int r = avformat_seek_file(in, -1, INT64_MIN, to, to, 0);
    if (r < 0) r = av_seek_frame(in, -1, to, AVSEEK_FLAG_BACKWARD);
    // Some kinds can't be searched. Then it's read again from the beginning.
    if (r < 0 && !atomic_load(&f->stop)) { feed_close(f); begin(f, 0); }
}

/// Behind the end of a part there may be another one. 1 when it goes on.
static int go_on(Feed *f) {
    double begins = (*f->env)->CallDoubleMethod(f->env, f->tap, tap.seek, -1.0), zero = 0;
    if ((*f->env)->ExceptionCheck(f->env)) { (*f->env)->ExceptionClear(f->env); return 0; }
    if (begins == -1) return 0;
    feed_close(f);
    f->place = 0;
    int r = feed_open(f, &zero);
    pthread_mutex_lock(&f->lock);
    if (r < 0) f->error = r;
    f->shift = f->zero - zero + (begins >= 0 ? begins : fmax(f->sounds.to, f->pictures.to));
    pthread_mutex_unlock(&f->lock);
    return r >= 0;
}

static void feed_work(Feed *f) {
    int r = 0;
    if (f->timed) { jump(f, f->want); r = f->error; } else r = begin(f, 0);
    pthread_mutex_lock(&f->lock);
    // Somebody may want another place before this one was found. Then it's tried again from there.
    int goes = r >= 0 || f->asked;
    if (r >= 0 || !goes) f->state = r < 0 ? r : 1;
    feed_tell(f);
    pthread_mutex_unlock(&f->lock);
    AVPacket *p = av_packet_alloc();
    int serial = 0, bad = 0;
    while (goes && p && !atomic_load(&f->stop)) {
        pthread_mutex_lock(&f->lock);
        int asked = f->asked, rests = !asked && (!f->in || f->over || f->error || is_full(f));
        double want = f->want;
        serial = f->serial;
        f->asked = 0;
        if (asked) f->error = f->over = 0;  // whatever was broken off for it
        pthread_mutex_unlock(&f->lock);
        if (asked) {
            jump(f, want);
            bad = 0;
            pthread_mutex_lock(&f->lock);
            if (!f->state && (f->in || !f->asked)) f->state = f->in ? 1 : f->error;
            feed_tell(f);
            pthread_mutex_unlock(&f->lock);
            continue;
        }
        if (rests) { bell_wait(&f->bell, 1000); continue; }
        int got = av_read_frame(f->in, p);
        // Some readers take a broken connection for the end of the file.
        if (got == AVERROR_EOF && f->tap && f->in->pb->error < 0 && f->in->pb->error != AVERROR_EOF) got = f->in->pb->error;
        if (got == AVERROR_EOF && f->parts && !atomic_load(&f->stop) && go_on(f)) continue;
        if (got >= 0 && f->texts && f->texts[p->stream_index]) { read_text(f, p); av_packet_unref(p); continue; }
        pthread_mutex_lock(&f->lock);
        if (serial != f->serial) {}  // somebody wants something else by now
        else if (got >= 0) {
            Queue *q = p->stream_index == f->sound ? &f->sounds : p->stream_index == f->picture ? &f->pictures : NULL;
            if (q) {
                AVRational base = f->in->streams[p->stream_index]->time_base, *unit = &f->units[q == &f->pictures];
                if (f->shift != 0) { int64_t by = llrint(f->shift / av_q2d(base)); if (p->pts != AV_NOPTS_VALUE) p->pts += by; if (p->dts != AV_NOPTS_VALUE) p->dts += by; }
                // The decoders were told once which units it is.
                if (!unit->num) *unit = base; else if (av_cmp_q(*unit, base)) { av_packet_rescale_ts(p, base, *unit); base = *unit; }
                int64_t stamp = p->pts != AV_NOPTS_VALUE ? p->pts : p->dts;
                p->time_base = base;
                queue_add(q, p, stamp == AV_NOPTS_VALUE ? NAN : stamp * av_q2d(base) - f->zero, p->duration * av_q2d(base));
                bad = 0;
            }
            feed_tell(f);
        } else if (got == AVERROR(EAGAIN)) {
        } else if (got == AVERROR_EOF || (!f->tap && f->in->pb && avio_feof(f->in->pb))) {
            f->over = 1;
            if (f->length <= 0 && !f->live) f->length = fmax(f->sounds.to, f->pictures.to);
            feed_tell(f);
        } else if (got != AVERROR(EIO) && got != AVERROR_EXIT && ++bad < 50) {  // a scratch: it may go on behind it
        } else { f->error = got; feed_tell(f); }
        pthread_mutex_unlock(&f->lock);
        av_packet_unref(p);
    }
    av_packet_free(&p);
}

// MARK: JNI

SPEAKER(jlong, feedNew, jbyteArray path, jobject from, jboolean shows, jint far, jdouble at) {
    Feed *f = calloc(1, sizeof *f);
    if (!f) return 0;
    atomic_store(&f->refs, 2);  // one for the thread, one for Kotlin
    pthread_mutex_init(&f->lock, NULL);
    bell_new(&f->bell);
    f->path = jni_text(env, path);
    f->shows = shows; f->far = far;
    f->sound = f->picture = -1;
    f->fresh = 1;
    f->want = at > 0 ? at : 0;
    if (from) f->tap = (*env)->NewGlobalRef(env, from);
    return (jlong)(intptr_t)f;
}
/// The whole life of a feed, on a thread that Kotlin made for it.
SPEAKER(void, feedRun, jlong f_) {
    FROM(Feed, f);
    f->env = env;
    int kind = 0;
    if (f->tap) {
        jclass type = (*env)->FindClass(env, "com/transformer/anyformat/music/Source");
        tap.kind = (*env)->GetMethodID(env, type, "kind", "()I");
        tap.read = (*env)->GetMethodID(env, type, "read", "(J[BI)I");
        tap.size = (*env)->GetMethodID(env, type, "size", "()J");
        tap.seek = (*env)->GetMethodID(env, type, "part", "(D)D");
        tap.length = (*env)->GetMethodID(env, type, "length", "()D");
        f->room = (*env)->NewByteArray(env, 65536);
        // 0: a file. 1: parts by the clock. 2: no end. 3: parts without an end.
        kind = (*env)->CallIntMethod(env, f->tap, tap.kind);
        if ((*env)->ExceptionCheck(env)) { (*env)->ExceptionClear(env); kind = -1; }
    }
    pthread_mutex_lock(&f->lock);
    f->timed = kind == 1; f->live = kind >= 2; f->parts = kind & 1 && kind > 0;
    if (kind == 0 && f->want > 0) f->asked = 1;
    if (kind < 0) { f->state = f->error = AVERROR(EIO); feed_tell(f); }
    pthread_mutex_unlock(&f->lock);
    if (kind >= 0) feed_work(f);
    while (!atomic_load(&f->stop)) bell_wait(&f->bell, 1000);
    feed_close(f);
    if (f->tap) (*env)->DeleteGlobalRef(env, f->tap);
    feed_drop(f);
}
/// It isn't needed any more. Whoever still has it lets it go by itself.
SPEAKER(void, feedEnd, jlong f_) { FROM(Feed, f); atomic_store(&f->stop, 1); bell_ring(&f->bell); feed_drop(f); }
SPEAKER(jdouble, feedAhead, jlong f_) { FROM(Feed, f); return feed_ahead(f); }
/// 0: not open yet. 1: open. Below that: what went wrong.
SPEAKER(jint, feedState, jlong f_) { FROM(Feed, f); pthread_mutex_lock(&f->lock); int state = f->state < 0 ? f->state : f->error ? f->error : f->state; pthread_mutex_unlock(&f->lock); return state; }
SPEAKER(jdouble, feedLength, jlong f_) { FROM(Feed, f); pthread_mutex_lock(&f->lock); double length = f->length; pthread_mutex_unlock(&f->lock); return length; }
SPEAKER(jint, feedSound, jlong f_) { FROM(Feed, f); pthread_mutex_lock(&f->lock); int sound = f->sound; pthread_mutex_unlock(&f->lock); return sound; }
SPEAKER(jbyteArray, feedAbout, jlong f_) {
    FROM(Feed, f);
    pthread_mutex_lock(&f->lock);
    jbyteArray out = f->about ? jni_bytes(env, f->about, strlen(f->about)) : NULL;
    pthread_mutex_unlock(&f->lock);
    return out;
}
/// Another language, for example. It's heard after the next jump.
SPEAKER(void, feedChoose, jlong f_, jint sound) {
    FROM(Feed, f);
    pthread_mutex_lock(&f->lock);
    if (f->in && !f->timed && sound >= 0 && sound < (int)f->in->nb_streams && f->in->streams[sound]->codecpar->codec_type == AVMEDIA_TYPE_AUDIO) choose(f, sound);
    pthread_mutex_unlock(&f->lock);
}
/// The words that belong to this moment, one line each, or nothing.
SPEAKER(jbyteArray, feedWords, jlong f_, jint stream, jdouble at) {
    FROM(Feed, f);
    char *all = NULL;
    pthread_mutex_lock(&f->lock);
    for (int i = 0; i < f->cue_count; i++) {
        Cue *c = &f->cues[i];
        if (c->stream != stream || at < c->from || at >= c->to) continue;
        char *both = av_asprintf("%s%s%s", all ? all : "", all ? "\n" : "", c->text);
        av_free(all);
        all = both;
    }
    pthread_mutex_unlock(&f->lock);
    jbyteArray out = all ? jni_bytes(env, all, strlen(all)) : NULL;
    av_free(all);
    return out;
}
/// All the words of a file with subtitles: from, to and text, each on a line of its own, with the breaks inside of the text as 0x1F.
SPEAKER(jbyteArray, words, jbyteArray path) {
    Feed f = {.shows = 1, .sound = -1, .picture = -1};
    pthread_mutex_init(&f.lock, NULL);
    f.path = jni_text(env, path);
    jbyteArray out = NULL;
    AVPacket *p = av_packet_alloc();
    if (avformat_open_input(&f.in, f.path, NULL, NULL) >= 0 && avformat_find_stream_info(f.in, NULL) >= 0 && (f.texts = av_calloc(f.in->nb_streams, sizeof *f.texts))) {
        open_texts(&f);
        while (av_read_frame(f.in, p) >= 0) { if (f.texts[p->stream_index]) read_text(&f, p); av_packet_unref(p); }
        AVBPrint all;
        av_bprint_init(&all, 0, AV_BPRINT_SIZE_UNLIMITED);
        for (int i = 0; i < f.cue_count; i++) {
            for (char *t = f.cues[i].text; *t; t++) if (*t == '\n') *t = 0x1F;
            av_bprintf(&all, "%.3f\n%.3f\n%s\n", f.cues[i].from, f.cues[i].to, f.cues[i].text);
        }
        if (av_bprint_is_complete(&all)) out = jni_bytes(env, all.str, all.len);
        av_bprint_finalize(&all, NULL);
    }
    av_packet_free(&p);
    feed_close(&f);
    for (int i = 0; i < f.cue_count; i++) free(f.cues[i].text);
    free(f.cues);
    pthread_mutex_destroy(&f.lock);
    free(f.path);
    return out;
}

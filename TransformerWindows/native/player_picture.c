// Films: unpacks pictures ahead of time on the graphics card where that works, and gives out the one that goes with the sound. Colours are left as they came;
// what draws them (see Movie.kt) turns them into red, green and blue on the graphics card, so that nothing big has to be copied or calculated in here.
#include "player.h"
#include <math.h>
#include <stdlib.h>
#include <string.h>
#include <libavutil/buffer.h>
#include <libavutil/cpu.h>
#include <libavutil/display.h>
#include <libavutil/hwcontext.h>
#include <libavutil/imgutils.h>
#include <libavutil/mastering_display_metadata.h>
#include <libavutil/pixdesc.h>
#include <libswscale/swscale.h>

/// How many pictures lie ready. Sharp films need 12 to 25 MB for each.
#define FRAMES 5
#define EARLY 96

typedef struct { AVFrame *frame; double at, until; } Shot;

typedef struct {
    atomic_int refs, stop;
    Bell bell;
    Feed *feed;
    pthread_mutex_t lock;
    // Under the lock.
    Shot shots[FRAMES];
    int head, count, shown, turn;
    /// What's heard. Whoever is behind that hurries.
    _Atomic double clock;
    atomic_int hard, late, failed;
    // Only for the thread that unpacks.
    AVCodecContext *codec;
    AVCodecParameters *kind;
    enum AVPixelFormat hardware;
    AVPacket *early[EARLY];
    int early_count, came, soft;
    AVRational unit;
    AVBufferPool *pool;
    int pool_size;
    struct SwsContext *scale;
} Picture;

// MARK: The graphics card

static enum AVPixelFormat pick(AVCodecContext *c, const enum AVPixelFormat *offered) {
    Picture *p = c->opaque;
    for (int i = 0; offered[i] != AV_PIX_FMT_NONE; i++) if (p->hardware != AV_PIX_FMT_NONE && offered[i] == p->hardware) return offered[i];
    for (int i = 0; offered[i] != AV_PIX_FMT_NONE; i++) { const AVPixFmtDescriptor *d = av_pix_fmt_desc_get(offered[i]); if (d && !(d->flags & AV_PIX_FMT_FLAG_HWACCEL)) return offered[i]; }
    return AV_PIX_FMT_NONE;
}

/// Opening one takes a moment, so it's kept.
static AVBufferRef *card(enum AVHWDeviceType type) {
    static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
    static AVBufferRef *known[32];
    static int tried[32];
    if (type >= 32) return NULL;
    pthread_mutex_lock(&lock);
    if (!known[type] && tried[type] < 2) { tried[type]++; if (av_hwdevice_ctx_create(&known[type], type, NULL, NULL, 0) < 0) known[type] = NULL; }
    AVBufferRef *out = known[type] ? av_buffer_ref(known[type]) : NULL;
    pthread_mutex_unlock(&lock);
    return out;
}

static int open_picture(Picture *p) {
    static const enum AVHWDeviceType types[] = {
#ifdef _WIN32
        AV_HWDEVICE_TYPE_D3D11VA, AV_HWDEVICE_TYPE_CUDA,
#endif
        AV_HWDEVICE_TYPE_NONE};
    // For AV1 the first one is a decoder that only works with a graphics card. Which one is right is found out by asking all of them.
    const AVCodec *codec = NULL, *plain = NULL;
    void *turn = NULL;
    avcodec_free_context(&p->codec);
    p->hardware = AV_PIX_FMT_NONE;
    AVBufferRef *device = NULL;
    for (const AVCodec *c; (c = av_codec_iterate(&turn));) {
        if (!av_codec_is_decoder(c) || c->id != p->kind->codec_id) continue;
        if (!plain && !(c->capabilities & (AV_CODEC_CAP_HARDWARE | AV_CODEC_CAP_EXPERIMENTAL)) && !(c->id == AV_CODEC_ID_AV1 && !strcmp(c->name, "av1"))) plain = c;
        for (int t = 0; !p->soft && !device && types[t] != AV_HWDEVICE_TYPE_NONE; t++)
            for (int i = 0; !device; i++) {
                const AVCodecHWConfig *way = avcodec_get_hw_config(c, i);
                if (!way) break;
                if (way->device_type != types[t] || !(way->methods & AV_CODEC_HW_CONFIG_METHOD_HW_DEVICE_CTX)) continue;
                if ((device = card(types[t]))) { codec = c; p->hardware = way->pix_fmt; }
            }
    }
    if (!codec) codec = plain;
    if (!codec) { av_buffer_unref(&device); return AVERROR_DECODER_NOT_FOUND; }
    AVCodecContext *c = p->codec = avcodec_alloc_context3(codec);
    if (!c) { av_buffer_unref(&device); return AVERROR(ENOMEM); }
    int r = avcodec_parameters_to_context(c, p->kind);
    c->opaque = p;
    c->get_format = pick;
    c->pkt_timebase = p->unit;
    c->hw_device_ctx = device;
    int cores = av_cpu_count();
    c->thread_count = device ? 1 : cores > 16 ? 16 : cores;
    c->thread_type = FF_THREAD_FRAME | FF_THREAD_SLICE;
    if (r >= 0) r = avcodec_open2(c, codec, NULL);
    if (r < 0) { avcodec_free_context(&p->codec); if (!p->soft) { p->soft = 1; return open_picture(p); } }
    atomic_store(&p->hard, p->hardware != AV_PIX_FMT_NONE);
    return r;
}

// MARK: What can be drawn as it is

static int draws(enum AVPixelFormat format) {
    const AVPixFmtDescriptor *d = av_pix_fmt_desc_get(format);
    if (format == AV_PIX_FMT_NV12 || format == AV_PIX_FMT_P010LE || format == AV_PIX_FMT_P016LE) return 1;
    return d && !(d->flags & (AV_PIX_FMT_FLAG_RGB | AV_PIX_FMT_FLAG_HWACCEL | AV_PIX_FMT_FLAG_BE | AV_PIX_FMT_FLAG_ALPHA | AV_PIX_FMT_FLAG_FLOAT | AV_PIX_FMT_FLAG_PAL | AV_PIX_FMT_FLAG_BITSTREAM)) && d->flags & AV_PIX_FMT_FLAG_PLANAR
        && d->nb_components == 3 && d->comp[1].plane == 1 && d->comp[2].plane == 2;
}

/// A picture with room from the last ones: fresh memory for every picture costs more time than what's done with it.
static AVFrame *fresh(Picture *p, enum AVPixelFormat format, int width, int height) {
    AVFrame *f = av_frame_alloc();
    if (!f) return NULL;
    f->format = format; f->width = width; f->height = height;
    av_image_fill_linesizes(f->linesize, format, FFALIGN(width, 64));
    for (int i = 0; i < 4; i++) f->linesize[i] = FFALIGN(f->linesize[i], 64);
    ptrdiff_t lines[4] = {f->linesize[0], f->linesize[1], f->linesize[2], f->linesize[3]};
    size_t sizes[4], all = 0;
    if (av_image_fill_plane_sizes(sizes, format, height + 16, lines) < 0) { av_frame_free(&f); return NULL; }
    for (int i = 0; i < 4; i++) all += sizes[i];
    if (p->pool_size != (int)all) { av_buffer_pool_uninit(&p->pool); p->pool = av_buffer_pool_init(all + 64, NULL); p->pool_size = (int)all; }
    f->buf[0] = p->pool ? av_buffer_pool_get(p->pool) : NULL;
    if (!f->buf[0]) { av_frame_free(&f); return NULL; }
    uint8_t *at = f->buf[0]->data;
    for (int i = 0; i < 4 && sizes[i]; i++) { f->data[i] = at; at += sizes[i]; }
    f->extended_data = f->data;
    return f;
}

static int colours(const AVFrame *f) { return f->colorspace == AVCOL_SPC_UNSPECIFIED ? f->height >= 720 || f->width >= 1280 ? AVCOL_SPC_BT709 : AVCOL_SPC_SMPTE170M : f->colorspace; }
static int is_wide(const AVFrame *f) { return f->color_range == AVCOL_RANGE_JPEG || f->format == AV_PIX_FMT_YUVJ420P || f->format == AV_PIX_FMT_YUVJ422P || f->format == AV_PIX_FMT_YUVJ444P || f->format == AV_PIX_FMT_YUVJ440P; }

/// The same picture in another size and format.
static AVFrame *remade(Picture *p, AVFrame *f, enum AVPixelFormat format, int width, int height, int how) {
    AVFrame *out = fresh(p, format, width, height);
    if (!out) return NULL;
    p->scale = sws_getCachedContext(p->scale, f->width, f->height, f->format, width, height, format, how, NULL, NULL, NULL);
    if (!p->scale) { av_frame_free(&out); return NULL; }
    const AVPixFmtDescriptor *d = av_pix_fmt_desc_get(format);
    int rgb = d->flags & AV_PIX_FMT_FLAG_RGB;
    const int *table = sws_getCoefficients(colours(f) == AVCOL_SPC_BT2020_NCL ? SWS_CS_BT2020 : colours(f) == AVCOL_SPC_BT709 ? SWS_CS_ITU709 : SWS_CS_ITU601);
    sws_setColorspaceDetails(p->scale, table, is_wide(f), table, rgb ? 1 : is_wide(f), 0, 1 << 16, 1 << 16);
    int r = sws_scale(p->scale, (const uint8_t *const *)f->data, f->linesize, 0, f->height, out->data, out->linesize);
    av_frame_copy_props(out, f);
    if (rgb) out->colorspace = AVCOL_SPC_RGB;
    if (r <= 0) av_frame_free(&out);
    return out;
}

/// For tests: every picture comes in the form that graphics cards give them.
static atomic_int like_card;

/// Down from the graphics card, and into a format that can be drawn. Takes `f`.
static AVFrame *usable(Picture *p, AVFrame *f) {
    if (atomic_load(&like_card)) {
        const AVPixFmtDescriptor *d = av_pix_fmt_desc_get(f->format);
        AVFrame *same = remade(p, f, d && d->comp[0].depth > 8 ? AV_PIX_FMT_P010LE : AV_PIX_FMT_NV12, f->width, f->height, SWS_POINT);
        av_frame_free(&f);
        return same;
    }
    if (f->hw_frames_ctx) {
        AVHWFramesContext *way = (AVHWFramesContext *)f->hw_frames_ctx->data;
        AVFrame *down = fresh(p, way->sw_format, f->width, f->height);
        if (down && av_hwframe_transfer_data(down, f, 0) < 0) av_frame_free(&down);
        if (down) av_frame_copy_props(down, f);
        av_frame_free(&f);
        if (!(f = down)) return NULL;
    }
    if (draws(f->format) && f->linesize[0] > 0 && f->linesize[1] > 0) return f;
    AVFrame *out = remade(p, f, AV_PIX_FMT_BGR0, f->width, f->height, SWS_BILINEAR | SWS_ACCURATE_RND);
    av_frame_free(&f);
    return out;
}

/// Everything that whoever draws it wants to know:
/// 0…2 where the planes are, 3…5 how long their lines are, 6 7 size, 8 9 size of the colours, 10 kind (0 red green blue, 1 colours side by side, 2 colours apart),
/// 11 two bytes each, 12 what the numbers have to be multiplied with, 13…15 what's taken off, 16…24 the way to red, green and blue, 25 light (0 plain, 1 PQ, 2 HLG),
/// 26 wide colours, 27 size of a pixel, 28 how far it's turned, 29 second, 30 its brightest light
static void tell_shot(const AVFrame *f, const AVCodecParameters *kind, double at, double *o) {
    memset(o, 0, sizeof(double) * 32);
    const AVPixFmtDescriptor *d = av_pix_fmt_desc_get(f->format);
    for (int i = 0; i < 3; i++) { o[i] = (double)(intptr_t)f->data[i]; o[3 + i] = f->linesize[i]; }
    o[6] = f->width; o[7] = f->height;
    o[8] = AV_CEIL_RSHIFT(f->width, d->log2_chroma_w); o[9] = AV_CEIL_RSHIFT(f->height, d->log2_chroma_h);
    int deep = d->comp[0].depth > 8, bits = d->comp[0].depth;
    o[10] = d->flags & AV_PIX_FMT_FLAG_RGB ? 0 : f->data[2] ? 2 : 1;
    o[11] = deep;
    double top = deep ? 65535.0 / (((1 << bits) - 1) << d->comp[0].shift) : 1, most = (1 << bits) - 1, unit = 1 << (bits - 8);
    o[12] = top;
    int space = colours(f), wide = is_wide(f);
    double kr = 0.299, kb = 0.114;
    if (space == AVCOL_SPC_BT709) { kr = 0.2126; kb = 0.0722; }
    if (space == AVCOL_SPC_BT2020_NCL || space == AVCOL_SPC_BT2020_CL) { kr = 0.2627; kb = 0.0593; }
    if (space == AVCOL_SPC_SMPTE240M) { kr = 0.212; kb = 0.087; }
    double kg = 1 - kr - kb, y = wide ? 1 : most / (219 * unit), c = wide ? 1 : most / (224 * unit);
    o[13] = wide ? 0 : 16 * unit / most; o[14] = o[15] = 128 * unit / most;
    double way[9] = {y, 0, 2 * (1 - kr) * c, y, -2 * kb * (1 - kb) / kg * c, -2 * kr * (1 - kr) / kg * c, y, 2 * (1 - kb) * c, 0};
    memcpy(o + 16, way, sizeof way);
    o[25] = f->color_trc == AVCOL_TRC_SMPTE2084 ? 1 : f->color_trc == AVCOL_TRC_ARIB_STD_B67 ? 2 : 0;
    o[26] = f->color_primaries == AVCOL_PRI_BT2020;
    // The container knows better than what's packed into it.
    AVRational pixel = kind->sample_aspect_ratio.num > 0 ? kind->sample_aspect_ratio : f->sample_aspect_ratio;
    o[27] = pixel.num > 0 && pixel.den > 0 ? av_q2d(pixel) : 1;
    const AVPacketSideData *turn = av_packet_side_data_get(kind->coded_side_data, kind->nb_coded_side_data, AV_PKT_DATA_DISPLAYMATRIX);
    if (turn && turn->size >= 36) { double angle = -av_display_rotation_get((const int32_t *)turn->data); if (!isnan(angle)) o[28] = fmod(rint(angle / 90) * 90 + 720, 360); }
    o[29] = at;
    AVFrameSideData *light = av_frame_get_side_data(f, AV_FRAME_DATA_CONTENT_LIGHT_LEVEL), *master = av_frame_get_side_data(f, AV_FRAME_DATA_MASTERING_DISPLAY_METADATA);
    if (light && ((AVContentLightMetadata *)light->data)->MaxCLL) o[30] = ((AVContentLightMetadata *)light->data)->MaxCLL;
    else if (master && ((AVMasteringDisplayMetadata *)master->data)->has_luminance) o[30] = av_q2d(((AVMasteringDisplayMetadata *)master->data)->max_luminance);
}

// MARK: The thread

static void clear_shots(Picture *p) {
    for (; p->count; p->count--) { av_frame_free(&p->shots[p->head].frame); p->head = (p->head + 1) % FRAMES; }
    p->head = 0;
}
static void forget_early(Picture *p) { while (p->early_count) av_packet_free(&p->early[--p->early_count]); }

/// The sound may begin now.
static void say_seen(Picture *p, int serial) {
    pthread_mutex_lock(&p->feed->lock);
    if (p->feed->serial == serial && !p->feed->seen) { p->feed->seen = 1; if (p->feed->hears) bell_ring(p->feed->hears); }
    pthread_mutex_unlock(&p->feed->lock);
}

/// Waits for room. Takes the picture. 0 when nobody wants it any more.
static int offer(Picture *p, int turn, AVFrame *f, double at, double until) {
    for (;;) {
        pthread_mutex_lock(&p->lock);
        int stale = p->turn != turn || atomic_load(&p->stop), fits = p->count < FRAMES;
        if (!stale && fits) p->shots[(p->head + p->count++) % FRAMES] = (Shot){f, at, until};
        pthread_mutex_unlock(&p->lock);
        if (stale) { av_frame_free(&f); return 0; }
        if (fits) return 1;
        bell_wait(&p->bell, 50);
        pthread_mutex_lock(&p->feed->lock);
        int moved = p->feed->serial != turn;
        pthread_mutex_unlock(&p->feed->lock);
        if (moved) { av_frame_free(&f); return 0; }
    }
}

/// Reads everything up to the next jump.
static void film(Picture *p, int serial, double want, int rough, double zero) {
    int came = 0, over = 0, bad = 0;
    AVFrame *f = av_frame_alloc(), *spare = NULL;
    double spare_at = 0, spare_until = 0;
    while (f && !atomic_load(&p->stop) && !over) {
        AVPacket *packet = NULL;
        int got = feed_take(p->feed, 1, serial, &packet), r;
        if (got == FEED_STALE) break;
        if (got == FEED_WAIT) { bell_wait(&p->bell, 100); continue; }
        if (got == FEED_PACKET) {
            if (!p->codec) {
                p->unit = packet->time_base;
                if (open_picture(p) < 0) { av_packet_free(&packet); atomic_store(&p->failed, 1); over = 1; break; }
            }
            // Far away from where it goes on, only what others build on is needed.
            double t = packet->pts == AV_NOPTS_VALUE ? want : packet->pts * av_q2d(packet->time_base) - zero, clock = atomic_load(&p->clock);
            int hurry = (!rough && t < want - 0.4) || (came > 0 && t < clock - 0.25);
            p->codec->skip_frame = hurry ? AVDISCARD_NONREF : AVDISCARD_DEFAULT;
            if (p->hardware != AV_PIX_FMT_NONE && !p->came && p->early_count < EARLY) p->early[p->early_count++] = av_packet_clone(packet);
            r = avcodec_send_packet(p->codec, packet);
            av_packet_free(&packet);
        } else { if (!p->codec) break; r = avcodec_send_packet(p->codec, NULL); over = 1; }
        for (;;) {
            // The graphics card can't do this one after all: once more without it.
            if (r < 0 && r != AVERROR(EAGAIN) && r != AVERROR_EOF && p->hardware != AV_PIX_FMT_NONE && !p->came) {
                p->soft = 1;
                if (open_picture(p) < 0) { over = 1; break; }
                r = 0;
                for (int i = 0; i < p->early_count && r >= 0; i++) {
                    r = avcodec_send_packet(p->codec, p->early[i]);
                    if (r == AVERROR(EAGAIN)) { r = 0; break; }
                }
                forget_early(p);
            } else if (r < 0 && r != AVERROR(EAGAIN) && r != AVERROR_EOF && ++bad > 300) { over = 1; break; }
            r = avcodec_receive_frame(p->codec, f);
            if (r == AVERROR(EAGAIN) || r == AVERROR_EOF) break;
            if (r < 0) { if (p->hardware != AV_PIX_FMT_NONE && !p->came) continue; if (++bad > 300) over = 1; break; }
            p->came = 1;
            forget_early(p);
            int64_t stamp = f->best_effort_timestamp;
            double at = stamp == AV_NOPTS_VALUE ? spare_until > 0 ? spare_until : want : stamp * av_q2d(p->unit) - zero;
            double length = f->duration > 0 ? f->duration * av_q2d(p->unit) : 0.04, until = at + length;
            int early = until <= want + 0.001 && !(rough && !came), late = came > 1 && until < atomic_load(&p->clock) - 0.1;
            if (late) atomic_fetch_add(&p->late, 1);
            if (early || late) {
                // Kept in case nothing comes after it.
                av_frame_free(&spare);
                spare = f; spare_at = at; spare_until = until;
                f = av_frame_alloc();
                if (!f) { over = 1; break; }
                r = 0;
                if (late && came % 8 == 0) {} else { came += late; continue; }
                av_frame_free(&f);
                f = spare; spare = NULL;
            }
            AVFrame *ready = usable(p, f);
            f = av_frame_alloc();
            if (ready && !offer(p, serial, ready, at, until)) { over = 2; break; }
            if (ready && !came++) say_seen(p, serial);
            if (!f) { over = 1; break; }
            r = 0;
        }
    }
    if (over == 1 && !came && spare) { AVFrame *ready = usable(p, spare); spare = NULL; if (ready) offer(p, serial, ready, spare_at, spare_until); }
    say_seen(p, serial);
    av_frame_free(&spare);
    av_frame_free(&f);
    if (over == 1) {  // nothing more to do until somebody jumps
        for (int same = 1; same && !atomic_load(&p->stop);) {
            pthread_mutex_lock(&p->feed->lock);
            same = p->feed->serial == serial;
            pthread_mutex_unlock(&p->feed->lock);
            if (same) bell_wait(&p->bell, 200);
        }
    }
}

static void picture_drop(Picture *p) {
    if (!p || atomic_fetch_sub(&p->refs, 1) > 1) return;
    clear_shots(p);
    feed_drop(p->feed);
    pthread_mutex_destroy(&p->lock);
    bell_free(&p->bell);
    free(p);
}

// MARK: JNI

SPEAKER(jlong, pictureNew, jlong feed_) {
    FROM(Feed, feed);
    Picture *p = calloc(1, sizeof *p);
    if (!p) return 0;
    atomic_store(&p->refs, 2);
    pthread_mutex_init(&p->lock, NULL);
    bell_new(&p->bell);
    p->feed = feed_keep(feed);
    p->turn = -1;
    p->hardware = AV_PIX_FMT_NONE;
    pthread_mutex_lock(&feed->lock);
    feed->sees = &p->bell;
    pthread_mutex_unlock(&feed->lock);
    return (jlong)(intptr_t)p;
}
/// The whole life of a picture, on a thread that Kotlin made for it.
SPEAKER(void, pictureRun, jlong p_) {
    FROM(Picture, p);
    Feed *f = p->feed;
    while (!atomic_load(&p->stop)) {
        pthread_mutex_lock(&f->lock);
        int state = f->state, serial = f->serial, picture = f->picture, rough = f->rough;
        double want = f->want, zero = f->zero;
        pthread_mutex_unlock(&f->lock);
        if (state == 0) { bell_wait(&p->bell, 100); continue; }
        if (state < 0 || picture < 0) { bell_wait(&p->bell, 1000); continue; }
        if (!p->kind && !(p->kind = feed_kind(f, 1))) break;
        pthread_mutex_lock(&p->lock);
        p->turn = serial;
        p->shown = 0;
        clear_shots(p);
        pthread_mutex_unlock(&p->lock);
        atomic_store(&p->clock, want);
        if (p->codec) avcodec_flush_buffers(p->codec);
        film(p, serial, want, rough, zero);
    }
    pthread_mutex_lock(&f->lock);
    if (f->sees == &p->bell) f->sees = NULL;
    f->seen = 1;
    pthread_mutex_unlock(&f->lock);
    forget_early(p);
    avcodec_free_context(&p->codec);
    avcodec_parameters_free(&p->kind);
    av_buffer_pool_uninit(&p->pool);
    sws_freeContext(p->scale);
    picture_drop(p);
}
SPEAKER(void, pictureEnd, jlong p_) { FROM(Picture, p); atomic_store(&p->stop, 1); bell_ring(&p->bell); picture_drop(p); }

/// The picture that goes with this second, or 0 when the last one still does. It belongs to whoever took it, until pictureFree.
SPEAKER(jlong, pictureTake, jlong p_, jdouble at, jdoubleArray out) {
    FROM(Picture, p);
    Shot shot = {0};
    pthread_mutex_lock(&p->lock);
    int taken = 0;
    // The first one after a jump is shown at once, whatever the time.
    while (p->count && (p->shots[p->head].at <= at + 0.003 || (!p->shown && !taken))) {
        if (taken) atomic_fetch_add(&p->late, 1);
        av_frame_free(&shot.frame);
        shot = p->shots[p->head];
        p->head = (p->head + 1) % FRAMES;
        p->count--;
        taken = 1;
    }
    if (taken) p->shown = 1;
    pthread_mutex_unlock(&p->lock);
    if (at > atomic_load(&p->clock)) atomic_store(&p->clock, at);
    if (!taken) return 0;
    bell_ring(&p->bell);
    double all[32];
    pthread_mutex_lock(&p->feed->lock);
    AVCodecParameters *kind = p->feed->kinds[1];
    if (kind) tell_shot(shot.frame, kind, shot.at, all);
    pthread_mutex_unlock(&p->feed->lock);
    if (!kind) { av_frame_free(&shot.frame); return 0; }
    (*env)->SetDoubleArrayRegion(env, out, 0, 32, all);
    return (jlong)(intptr_t)shot.frame;
}
SPEAKER(void, pictureFree, jlong frame_) { FROM(AVFrame, frame); av_frame_free(&frame); }
SPEAKER(void, likeCard, jboolean on) { atomic_store(&like_card, on); }
/// Whether the graphics card does it, how many pictures came too late, and whether there's no way to read them.
SPEAKER(void, pictureHow, jlong p_, jintArray out) { FROM(Picture, p); jint all[3] = {atomic_load(&p->hard), atomic_load(&p->late), atomic_load(&p->failed)}; (*env)->SetIntArrayRegion(env, out, 0, 3, all); }

/// One picture of a film near this second, no larger than width × height as it's seen. Ends with 0 when there's none.
SPEAKER(jlong, still, jbyteArray path_, jdouble seconds, jint width, jint height, jboolean exact, jdoubleArray out) {
    char *path = jni_text(env, path_);
    AVFormatContext *in = NULL;
    Picture p = {.hardware = AV_PIX_FMT_NONE, .soft = 1};
    AVPacket *packet = av_packet_alloc();
    AVFrame *f = av_frame_alloc(), *best = NULL;
    double all[32], best_at = 0;
    jlong result = 0;
    if (avformat_open_input(&in, path, NULL, NULL) >= 0 && avformat_find_stream_info(in, NULL) >= 0) {
        int n = av_find_best_stream(in, AVMEDIA_TYPE_VIDEO, -1, -1, NULL, 0);
        if (n >= 0) {
            AVStream *s = in->streams[n];
            double zero = in->start_time == AV_NOPTS_VALUE || in->start_time < 0 ? 0 : in->start_time / (double)AV_TIME_BASE;
            for (unsigned i = 0; i < in->nb_streams; i++) in->streams[i]->discard = (int)i == n ? AVDISCARD_DEFAULT : AVDISCARD_ALL;
            p.kind = s->codecpar;
            p.kind->sample_aspect_ratio = av_guess_sample_aspect_ratio(in, s, NULL);
            p.unit = s->time_base;
            if (seconds > 0) { int64_t to = llrint((seconds + zero) * AV_TIME_BASE); if (avformat_seek_file(in, -1, INT64_MIN, to, to, 0) < 0) av_seek_frame(in, -1, to, AVSEEK_FLAG_BACKWARD); }
            if (open_picture(&p) >= 0) {
                if (!exact) p.codec->skip_frame = AVDISCARD_NONKEY;
                int over = 0, tries = 0;
                while (!over && tries < (exact ? 2000 : 400)) {
                    int r = av_read_frame(in, packet);
                    if (r < 0) { avcodec_send_packet(p.codec, NULL); over = 1; }
                    else {
                        if (packet->stream_index == n) { tries++; avcodec_send_packet(p.codec, packet); }
                        av_packet_unref(packet);
                    }
                    while (avcodec_receive_frame(p.codec, f) >= 0) {
                        double at = f->best_effort_timestamp == AV_NOPTS_VALUE ? 0 : f->best_effort_timestamp * av_q2d(s->time_base) - zero;
                        av_frame_free(&best);
                        best = f; best_at = at;
                        f = av_frame_alloc();
                        if (!f || !exact || at + (best->duration > 0 ? best->duration * av_q2d(s->time_base) : 0.04) > seconds + 0.001) { over = 1; break; }
                    }
                    if (!f) break;
                }
            }
            if (best) {
                tell_shot(best, s->codecpar, best_at, all);
                int turned = all[28] == 90 || all[28] == 270;
                double w = best->width * all[27], h = best->height, most_w = turned ? height : width, most_h = turned ? width : height, by = fmin(1, fmin(most_w / w, most_h / h));
                int to_w = FFMAX(2, (int)lrint(w * by)), to_h = FFMAX(2, (int)lrint(h * by));
                // Bright films keep their colours: they're darkened when they are drawn.
                AVFrame *small = remade(&p, best, all[25] != 0 || all[26] != 0 ? AV_PIX_FMT_YUV444P10LE : AV_PIX_FMT_BGR0, to_w, to_h, SWS_AREA | SWS_ACCURATE_RND | SWS_FULL_CHR_H_INP);
                if (small) {
                    if (small->format != AV_PIX_FMT_BGR0) { small->color_range = best->color_range; small->colorspace = colours(best); }
                    tell_shot(small, s->codecpar, best_at, all);
                    all[27] = 1;
                    (*env)->SetDoubleArrayRegion(env, out, 0, 32, all);
                    result = (jlong)(intptr_t)small;
                }
            }
            avcodec_free_context(&p.codec);
        }
    }
    av_frame_free(&best);
    av_frame_free(&f);
    av_packet_free(&packet);
    avformat_close_input(&in);
    av_buffer_pool_uninit(&p.pool);
    sws_freeContext(p.scale);
    free(path);
    return result;
}

// What a file says about itself.
#include "player.h"
#include <math.h>
#include <stdlib.h>
#include <string.h>
#include <libavutil/avstring.h>
#include <libavutil/bprint.h>
#include <libavutil/display.h>
#include <libavutil/pixdesc.h>

static void word(AVBPrint *to, const char *text) {
    av_bprint_chars(to, '\t', 1);
    for (; text && *text; text++) av_bprint_chars(to, *text == '\t' || *text == '\n' || *text == '\r' ? ' ' : *text, 1);
}
static void tags(AVBPrint *to, const AVDictionary *from) {
    const AVDictionaryEntry *e = NULL;
    while ((e = av_dict_iterate(from, e))) {
        if (!e->value[0]) continue;
        char *key = av_strdup(e->key);
        for (char *k = key; k && *k; k++) *k = av_tolower(*k);
        av_bprintf(to, "tag"); word(to, key); word(to, e->value); av_bprint_chars(to, '\n', 1);
        av_free(key);
    }
}

/// Lines of words with tabs between them: one "file" (format, seconds, bits per second), a "tag" for each tag, and one for each stream: its kind, number, codec,
/// profile, language, title, bits per second, whether it's meant to be shown at first, and for sound rate and channels, for pictures width, height, how far it's
/// turned, pictures per second and whether it's only a cover.
char *describe(AVFormatContext *in) {
    AVBPrint b;
    av_bprint_init(&b, 0, AV_BPRINT_SIZE_UNLIMITED);
    av_bprintf(&b, "file\t%s\t%.6f\t%lld\n", in->iformat ? in->iformat->name : "", in->duration > 0 ? in->duration / (double)AV_TIME_BASE : 0.0, (long long)(in->bit_rate > 0 ? in->bit_rate : 0));
    int sound = av_find_best_stream(in, AVMEDIA_TYPE_AUDIO, -1, -1, NULL, 0);
    if (sound >= 0) tags(&b, in->streams[sound]->metadata);
    tags(&b, in->metadata);  // these win
    for (unsigned i = 0; i < in->nb_streams; i++) {
        AVStream *s = in->streams[i];
        AVCodecParameters *c = s->codecpar;
        const char *kind = c->codec_type == AVMEDIA_TYPE_AUDIO ? "audio" : c->codec_type == AVMEDIA_TYPE_VIDEO ? "video" : c->codec_type == AVMEDIA_TYPE_SUBTITLE ? "text" : NULL;
        if (!kind) continue;
        const AVCodecDescriptor *d = avcodec_descriptor_get(c->codec_id);
        const AVDictionaryEntry *language = av_dict_get(s->metadata, "language", NULL, 0), *title = av_dict_get(s->metadata, "title", NULL, 0);
        if (c->codec_type == AVMEDIA_TYPE_SUBTITLE && !(d && d->props & AV_CODEC_PROP_TEXT_SUB)) kind = "pictures";
        av_bprintf(&b, "%s\t%u", kind, i);
        word(&b, avcodec_get_name(c->codec_id));
        word(&b, avcodec_profile_name(c->codec_id, c->profile));
        word(&b, language ? language->value : "");
        word(&b, title ? title->value : "");
        av_bprintf(&b, "\t%lld\t%d", (long long)(c->bit_rate > 0 ? c->bit_rate : 0), (s->disposition & AV_DISPOSITION_DEFAULT) != 0);
        if (c->codec_type == AVMEDIA_TYPE_AUDIO) av_bprintf(&b, "\t%d\t%d", c->sample_rate, c->ch_layout.nb_channels);
        if (c->codec_type == AVMEDIA_TYPE_VIDEO) {
            const AVPacketSideData *turn = av_packet_side_data_get(c->coded_side_data, c->nb_coded_side_data, AV_PKT_DATA_DISPLAYMATRIX);
            double angle = turn && turn->size >= 36 ? -av_display_rotation_get((const int32_t *)turn->data) : 0;
            AVRational pace = s->avg_frame_rate.num > 0 && s->avg_frame_rate.den > 0 ? s->avg_frame_rate : s->r_frame_rate;
            AVRational dot = av_guess_sample_aspect_ratio(in, s, NULL);
            double pixel = dot.num > 0 && dot.den > 0 ? av_q2d(dot) : 1;
            av_bprintf(&b, "\t%d\t%d\t%d\t%.3f\t%d", (int)lrint(c->width * pixel), c->height, isnan(angle) ? 0 : (int)fmod(rint(angle / 90) * 90 + 720, 360), pace.den > 0 ? av_q2d(pace) : 0, (s->disposition & AV_DISPOSITION_ATTACHED_PIC) != 0);
        }
        av_bprint_chars(&b, '\n', 1);
    }
    char *out = NULL;
    if (av_bprint_is_complete(&b)) av_bprint_finalize(&b, &out); else av_bprint_finalize(&b, NULL);
    return out;
}

static AVFormatContext *look_into(JNIEnv *env, jbyteArray path) {
    AVFormatContext *in = NULL;
    char *name = jni_text(env, path);
    int r = name ? avformat_open_input(&in, name, NULL, NULL) : -1;
    if (r >= 0 && avformat_find_stream_info(in, NULL) < 0) avformat_close_input(&in);
    free(name);
    return in;
}
SPEAKER(jbyteArray, about, jbyteArray path) {
    AVFormatContext *in = look_into(env, path);
    if (!in) return NULL;
    char *text = describe(in);
    jbyteArray out = text ? jni_bytes(env, text, strlen(text)) : NULL;
    av_free(text);
    avformat_close_input(&in);
    return out;
}
SPEAKER(jbyteArray, cover, jbyteArray path) {
    AVFormatContext *in = look_into(env, path);
    if (!in) return NULL;
    jbyteArray out = NULL;
    for (unsigned i = 0; !out && i < in->nb_streams; i++) if (in->streams[i]->disposition & AV_DISPOSITION_ATTACHED_PIC && in->streams[i]->attached_pic.size > 0) out = jni_bytes(env, in->streams[i]->attached_pic.data, in->streams[i]->attached_pic.size);
    avformat_close_input(&in);
    return out;
}

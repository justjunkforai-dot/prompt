#include "engines.h"
#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <string.h>
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavutil/log.h>

extern atomic_int transformer_cancel;
extern _Atomic int64_t transformer_position;
int transformer_ffmpeg_main(int argc, char **argv);

static pthread_mutex_t log_lock = PTHREAD_MUTEX_INITIALIZER;
static char last_error[1024];

static void log_callback(void *ctx, int level, const char *fmt, va_list args) {
    if (level > AV_LOG_ERROR) return;
    char line[512];
    int prefix = 1;
    av_log_format_line2(ctx, level, fmt, args, line, sizeof line, &prefix);
    pthread_mutex_lock(&log_lock);
    size_t used = strlen(last_error), add = strlen(line);
    if (used + add >= sizeof last_error) { last_error[0] = 0; used = 0; }
    if (add < sizeof last_error - used) memcpy(last_error + used, line, add + 1);
    pthread_mutex_unlock(&log_lock);
}

int af_media_probe(const char *path, AFMediaInfo *info) {
    memset(info, 0, sizeof *info);
    av_log_set_callback(log_callback);
    AVFormatContext *ctx = NULL;
    if (avformat_open_input(&ctx, path, NULL, NULL) < 0) return -1;
    if (avformat_find_stream_info(ctx, NULL) < 0) { avformat_close_input(&ctx); return -1; }
    for (unsigned i = 0; i < ctx->nb_streams; i++) {
        AVStream *s = ctx->streams[i];
        AVCodecParameters *p = s->codecpar;
        if (p->codec_type == AVMEDIA_TYPE_VIDEO && !(s->disposition & AV_DISPOSITION_ATTACHED_PIC)
            && p->width > 0 && !info->has_video) {
            info->has_video = 1;
            info->width = p->width;
            info->height = p->height;
            snprintf(info->video_codec, sizeof info->video_codec, "%s", avcodec_get_name(p->codec_id));
        } else if (p->codec_type == AVMEDIA_TYPE_AUDIO && p->sample_rate > 0 && !info->has_audio) {
            info->has_audio = 1;
            snprintf(info->audio_codec, sizeof info->audio_codec, "%s", avcodec_get_name(p->codec_id));
        }
    }
    if (ctx->duration > 0) info->duration = (double)ctx->duration / AV_TIME_BASE;
    snprintf(info->format, sizeof info->format, "%s", ctx->iformat->name);
    avformat_close_input(&ctx);
    return info->has_video || info->has_audio ? 0 : -1;
}

int af_ffmpeg_run(int argc, char **argv) {
    pthread_mutex_lock(&log_lock);
    last_error[0] = 0;
    pthread_mutex_unlock(&log_lock);
    av_log_set_callback(log_callback);
    return transformer_ffmpeg_main(argc, argv);
}

void af_ffmpeg_cancel(void) { atomic_store(&transformer_cancel, 1); }
double af_ffmpeg_position(void) {
    int64_t p = atomic_load(&transformer_position);
    return p > 0 ? (double)p / AV_TIME_BASE : 0;
}
void af_ffmpeg_last_error(char *out, int size) {
    pthread_mutex_lock(&log_lock);
    snprintf(out, size, "%s", last_error);
    pthread_mutex_unlock(&log_lock);
}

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

// Opus in Apple's container. FFmpeg can write this too, but for the files YouTube sends it puts a senseless packet
// length into the header, and iPhones then refuse the file.

static int opus_length(const uint8_t *data, int size) {  // in samples, RFC 6716
    static const int silk[] = {480, 960, 1920, 2880}, celt[] = {120, 240, 480, 960};
    if (size < 1) return 0;
    int config = data[0] >> 3, code = data[0] & 3;
    int one = config < 12 ? silk[config & 3] : config < 16 ? silk[config & 1] : celt[config & 3];
    return one * (code == 0 ? 1 : code < 3 ? 2 : size > 1 ? data[1] & 63 : 0);
}

static void put(FILE *file, uint64_t value, int bytes) { while (bytes--) fputc((int)(value >> (8 * bytes) & 255), file); }
static void put_double(FILE *file, double value) { uint64_t bits; memcpy(&bits, &value, 8); put(file, bits, 8); }

static int copy_opus(AVFormatContext *in, int index, const char *output) {
    AVCodecParameters *p = in->streams[index]->codecpar;
    int channels = p->ch_layout.nb_channels, length = 0, r = 0;
    if (channels < 1 || channels > 2) return AVERROR(ENOSYS);
    // Samples at the start that only warm the decoder up.
    int64_t early = p->extradata_size >= 12 && !memcmp(p->extradata, "OpusHead", 8) ? p->extradata[10] | p->extradata[11] << 8 : 312;
    int64_t bytes = 0, count = 0, room = 0, late = 0;
    int *sizes = NULL;
    FILE *file = fopen(output, "wb");
    AVPacket *packet = av_packet_alloc();
    if (!file || !packet) { r = AVERROR(EIO); goto done; }
    fwrite("caff\0\1\0\0", 1, 8, file);
    fwrite("desc", 1, 4, file); put(file, 32, 8);
    put_double(file, 48000); fwrite("opus", 1, 4, file); put(file, 0, 4); put(file, 0, 4);
    long length_at = ftell(file);
    put(file, 0, 4); put(file, channels, 4); put(file, 0, 4);
    fwrite("chan", 1, 4, file); put(file, 12, 8); put(file, channels == 1 ? 100 << 16 | 1 : 101 << 16 | 2, 4); put(file, 0, 8);
    fwrite("data", 1, 4, file);
    long size_at = ftell(file);
    put(file, 0, 8); put(file, 0, 4);
    while ((r = av_read_frame(in, packet)) >= 0) {
        if (packet->stream_index == index && packet->size > 0) {
            int samples = opus_length(packet->data, packet->size);
            if (!length) length = samples;
            // The format wants one length for all.
            if (!samples || samples != length) { r = AVERROR(ENOSYS); goto done; }
            if (count == room) {
                int *more = av_realloc_array(sizes, room = room ? room * 2 : 8192, sizeof *sizes);
                if (!more) { r = AVERROR(ENOMEM); goto done; }
                sizes = more;
            }
            size_t side_size = 0;
            const uint8_t *side = av_packet_get_side_data(packet, AV_PKT_DATA_SKIP_SAMPLES, &side_size);
            late = side && side_size >= 8 ? side[4] | side[5] << 8 | side[6] << 16 | (int64_t)side[7] << 24 : 0;
            if (fwrite(packet->data, 1, packet->size, file) != (size_t)packet->size) { r = AVERROR(ENOSPC); goto done; }
            sizes[count++] = packet->size;
            bytes += packet->size;
        }
        av_packet_unref(packet);
    }
    if (r != AVERROR_EOF) goto done;
    r = 0;
    if (!count) { r = AVERROR_INVALIDDATA; goto done; }
    if (late < 0 || late >= length) late = 0;
    int64_t table = 0, all = count * length;
    for (int64_t i = 0; i < count; i++) table += sizes[i] < 128 ? 1 : sizes[i] < 16384 ? 2 : 3;
    fwrite("pakt", 1, 4, file); put(file, 24 + table, 8);
    put(file, count, 8); put(file, all > early + late ? all - early - late : all, 8);
    put(file, all > early + late ? early : 0, 4); put(file, all > early + late ? late : 0, 4);
    for (int64_t i = 0; i < count; i++) {
        if (sizes[i] >= 16384) fputc(sizes[i] >> 14 | 128, file);
        if (sizes[i] >= 128) fputc((sizes[i] >> 7 & 127) | 128, file);
        fputc(sizes[i] & 127, file);
    }
    fseek(file, length_at, SEEK_SET); put(file, length, 4);
    fseek(file, size_at, SEEK_SET); put(file, bytes + 4, 8);
    if (ferror(file)) r = AVERROR(EIO);
done:
    if (file && fclose(file) && r >= 0) r = AVERROR(ENOSPC);
    if (r < 0) remove(output);
    av_packet_free(&packet);
    av_free(sizes);
    return r;
}

int af_copy_sound(const char *input, const char *output) {
    AVFormatContext *in = NULL, *out = NULL;
    AVDictionary *options = NULL;
    AVPacket *packet = av_packet_alloc();
    int r, index;
    if (!packet) return AVERROR(ENOMEM);
    if ((r = avformat_open_input(&in, input, NULL, NULL)) < 0) goto done;
    if ((r = avformat_find_stream_info(in, NULL)) < 0) goto done;
    if ((r = index = av_find_best_stream(in, AVMEDIA_TYPE_AUDIO, -1, -1, NULL, 0)) < 0) goto done;
    size_t end = strlen(output);
    if (in->streams[index]->codecpar->codec_id == AV_CODEC_ID_OPUS && end > 4 && !strcmp(output + end - 4, ".caf")) { r = copy_opus(in, index, output); goto done; }
    if ((r = avformat_alloc_output_context2(&out, NULL, NULL, output)) < 0) goto done;
    AVStream *from = in->streams[index], *to = avformat_new_stream(out, NULL);
    if (!to) { r = AVERROR(ENOMEM); goto done; }
    if ((r = avcodec_parameters_copy(to->codecpar, from->codecpar)) < 0) goto done;
    to->codecpar->codec_tag = 0;  // the new container has its own names
    to->time_base = from->time_base;
    if ((r = avio_open(&out->pb, output, AVIO_FLAG_WRITE)) < 0) goto done;
    av_dict_set(&options, "movflags", "+faststart", 0);  // only the MP4 family knows this one
    if ((r = avformat_write_header(out, &options)) < 0) goto done;
    while ((r = av_read_frame(in, packet)) >= 0) {
        if (packet->stream_index == index) {
            av_packet_rescale_ts(packet, from->time_base, to->time_base);
            packet->stream_index = 0;
            packet->pos = -1;
            if ((r = av_interleaved_write_frame(out, packet)) < 0) goto done;
        } else av_packet_unref(packet);
    }
    r = r == AVERROR_EOF ? av_write_trailer(out) : r;
done:
    av_dict_free(&options);
    av_packet_free(&packet);
    if (out) { if (out->pb) avio_closep(&out->pb); avformat_free_context(out); }
    avformat_close_input(&in);
    return r < 0 ? r : 0;
}

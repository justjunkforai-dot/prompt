#ifndef TRANSFORMER_LISTEN_H
#define TRANSFORMER_LISTEN_H
#include <stdint.h>
#include <libavutil/frame.h>

/// Gets every piece of decoded sound. Returns 0 to go on, anything else to stop.
typedef int (*Listener)(void *who, const AVFrame *frame);
/// Decodes the sound of a file from start to end. Safe on several threads at once. Returns 0 when there was sound to decode.
int tf_listen(const char *path, Listener tell, void *who);
/// One sample of a decoded frame, from -1 to 1.
static inline double tf_sample(const AVFrame *f, int channel, int n) {
    int count = f->ch_layout.nb_channels;
    switch (f->format) {
        case AV_SAMPLE_FMT_FLTP: return ((const float *)f->extended_data[channel])[n];
        case AV_SAMPLE_FMT_FLT: return ((const float *)f->data[0])[n * count + channel];
        case AV_SAMPLE_FMT_S16P: return ((const int16_t *)f->extended_data[channel])[n] / 32768.0;
        case AV_SAMPLE_FMT_S16: return ((const int16_t *)f->data[0])[n * count + channel] / 32768.0;
        case AV_SAMPLE_FMT_S32P: return ((const int32_t *)f->extended_data[channel])[n] / 2147483648.0;
        case AV_SAMPLE_FMT_S32: return ((const int32_t *)f->data[0])[n * count + channel] / 2147483648.0;
        case AV_SAMPLE_FMT_U8: return (((const uint8_t *)f->data[0])[n * count + channel] - 128) / 128.0;
        default: return 0;
    }
}
#endif

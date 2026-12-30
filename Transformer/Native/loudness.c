#include "engines.h"
#include "listen.h"
#include <math.h>
#include <stdlib.h>
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>

// How loud a song is to people, the way broadcasters measure it (ITU-R BS.1770: weighted, and quiet parts left out).

typedef struct { double b0, b1, b2, a1, a2; } Filter;

static void weigh(double rate, Filter f[2]) {
    // The head: more treble.
    double k = tan(M_PI * 1681.974450955533 / rate), q = 0.7071752369554196, vh = pow(10, 3.999843853973347 / 20), vb = pow(vh, 0.4996667741545416), a0 = 1 + k / q + k * k;
    f[0] = (Filter){(vh + vb * k / q + k * k) / a0, 2 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0};
    // The ear: less deep bass.
    k = tan(M_PI * 38.13547087602444 / rate); q = 0.5003270373238773; a0 = 1 + k / q + k * k;
    f[1] = (Filter){1, -2, 1, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0};
}

int tf_listen(const char *path, Listener tell, void *who) {
    AVFormatContext *in = NULL;
    AVCodecContext *codec = NULL;
    AVPacket *packet = av_packet_alloc();
    AVFrame *frame = av_frame_alloc();
    const AVCodec *decoder = NULL;
    int index, heard = 0;
    if (!packet || !frame || avformat_open_input(&in, path, NULL, NULL) < 0 || avformat_find_stream_info(in, NULL) < 0) goto done;
    index = av_find_best_stream(in, AVMEDIA_TYPE_AUDIO, -1, -1, &decoder, 0);
    if (index < 0 || !decoder || !(codec = avcodec_alloc_context3(decoder))) goto done;
    if (avcodec_parameters_to_context(codec, in->streams[index]->codecpar) < 0 || avcodec_open2(codec, decoder, NULL) < 0) goto done;
    for (int ended = 0; !ended;) {
        ended = av_read_frame(in, packet) < 0;
        if (!ended && packet->stream_index != index) { av_packet_unref(packet); continue; }
        avcodec_send_packet(codec, ended ? NULL : packet);
        if (!ended) av_packet_unref(packet);
        while (avcodec_receive_frame(codec, frame) >= 0) {
            heard = 1;
            if (frame->ch_layout.nb_channels < 1 || tell(who, frame)) goto done;
            av_frame_unref(frame);
        }
    }
done:
    av_frame_free(&frame);
    av_packet_free(&packet);
    avcodec_free_context(&codec);
    avformat_close_input(&in);
    return heard ? 0 : -1;
}

typedef struct {
    double *parts, sum, state[2][2][2];
    int64_t count, room;
    int filled, step;
    Filter filters[2];
} Meter;

static int measure(void *who, const AVFrame *frame) {
    Meter *m = who;
    if (!m->step) { m->step = frame->sample_rate / 10; weigh(frame->sample_rate, m->filters); }
    if (m->step <= 0) return -1;
    int channels = frame->ch_layout.nb_channels > 1 ? 2 : 1;
    for (int n = 0; n < frame->nb_samples; n++) {
        for (int c = 0; c < channels; c++) {
            double x = tf_sample(frame, c, n);
            for (int i = 0; i < 2; i++) {
                Filter *f = &m->filters[i];
                double *z = m->state[c][i], y = f->b0 * x + z[0];
                z[0] = f->b1 * x - f->a1 * y + z[1];
                z[1] = f->b2 * x - f->a2 * y;
                x = y;
            }
            m->sum += x * x;
        }
        if (++m->filled < m->step) continue;
        // Energy of a tenth of a second.
        if (m->count == m->room) {
            int64_t room = m->room ? m->room * 2 : 4096;
            double *more = realloc(m->parts, room * sizeof *more);
            if (!more) return -1;
            m->parts = more;
            m->room = room;
        }
        m->parts[m->count++] = m->sum / m->step;
        m->sum = 0;
        m->filled = 0;
    }
    return 0;
}

double af_loudness(const char *path) {
    Meter m = {0};
    double result = -100;
    tf_listen(path, measure, &m);
    // Blocks of 0.4 seconds. First all that aren't silence, then those not far below the average.
    double limit = pow(10, (-70 + 0.691) / 10);
    for (int round = 0; round < 2; round++) {
        double all = 0;
        int64_t used = 0;
        for (int64_t i = 0; i + 4 <= m.count; i++) {
            double block = (m.parts[i] + m.parts[i + 1] + m.parts[i + 2] + m.parts[i + 3]) / 4;
            if (block > limit) { all += block; used++; }
        }
        if (!used) break;
        if (round) result = -0.691 + 10 * log10(all / used); else limit = fmax(limit, all / used / 10);
    }
    free(m.parts);
    return result;
}

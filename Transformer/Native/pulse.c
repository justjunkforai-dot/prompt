#include "engines.h"
#include "listen.h"
#include <math.h>
#include <stdlib.h>
#include <string.h>

// What moves with the music: how much bass, middle and treble there is, fifty times a second.

#define BANDS 4
typedef float Lanes __attribute__((vector_size(16)));  // all bands at once
typedef struct { Lanes b0, b1, b2, a1, a2, z1, z2; } Stage;

typedef struct {
    float *rows;  // for every pulse: four bands and the whole
    int count, room, rate, due, filled;
    Lanes sums;
    double whole;
    Stage stages[2];
} Ear;

typedef enum { LOW, HIGH } Kind;

static void set(Stage *s, int lane, Kind kind, double frequency, double rate) {
    double w = 2 * M_PI * fmin(frequency, rate * 0.45) / rate, c = cos(w), alpha = sin(w) / 2 / 0.7071, a0 = 1 + alpha, b = kind == LOW ? (1 - c) / 2 : (1 + c) / 2;
    s->b0[lane] = b / a0;
    s->b1[lane] = (kind == LOW ? 2 * b : -2 * b) / a0;
    s->b2[lane] = b / a0;
    s->a1[lane] = -2 * c / a0;
    s->a2[lane] = (1 - alpha) / a0;
}

static void tune(Ear *e, int rate) {
    static const double edges[BANDS + 1] = {0, 140, 800, 4500, 0};
    memset(e->stages, 0, sizeof e->stages);
    for (int b = 0; b < BANDS; b++) {
        // Between two edges. The outer bands have only one, so they get it twice.
        set(&e->stages[0], b, b ? HIGH : LOW, b ? edges[b] : edges[1], rate);
        set(&e->stages[1], b, b < BANDS - 1 ? LOW : HIGH, b < BANDS - 1 ? edges[b + 1] : edges[b], rate);
    }
    e->rate = rate;
    e->due = 0;
}

static int hear(void *who, const AVFrame *frame) {
    Ear *e = who;
    if (frame->sample_rate < AF_PULSE_RATE) return -1;
    if (e->rate != frame->sample_rate) tune(e, frame->sample_rate);
    int channels = frame->ch_layout.nb_channels, others = channels - 1;
    // Not in equal parts: what's in both ears with opposite signs would be gone.
    float first = others ? 0.6f : 1, rest = others ? 0.4f / others : 0;
    Stage a = e->stages[0], b = e->stages[1];
    for (int n = 0; n < frame->nb_samples; n++) {
        float v = (float)tf_sample(frame, 0, n) * first;
        for (int c = 1; c < channels; c++) v += (float)tf_sample(frame, c, n) * rest;
        Lanes x = {v, v, v, v}, y = a.b0 * x + a.z1;
        a.z1 = a.b1 * x - a.a1 * y + a.z2;
        a.z2 = a.b2 * x - a.a2 * y;
        x = b.b0 * y + b.z1;
        b.z1 = b.b1 * y - b.a1 * x + b.z2;
        b.z2 = b.b2 * y - b.a2 * x;
        e->sums += x * x;
        e->whole += v * v;
        e->filled++;
        // Counted in whole numbers, so that even hours later nothing has drifted.
        if ((e->due += AF_PULSE_RATE) < e->rate) continue;
        e->due -= e->rate;
        float *row = e->rows + e->count * (BANDS + 1);
        for (int i = 0; i < BANDS; i++) {
            row[i] = sqrtf(e->sums[i] / e->filled);
            if (!isfinite(row[i])) { row[i] = 0; memset(&a.z1, 0, sizeof a.z1 * 2); memset(&b.z1, 0, sizeof b.z1 * 2); }
            // In silence the filters would go on with numbers so small that computers get slow.
            if (fabsf(a.z1[i]) + fabsf(a.z2[i]) < 1e-15f) a.z1[i] = a.z2[i] = 0;
            if (fabsf(b.z1[i]) + fabsf(b.z2[i]) < 1e-15f) b.z1[i] = b.z2[i] = 0;
        }
        row[BANDS] = isfinite(e->whole) ? (float)sqrt(e->whole / e->filled) : 0;
        e->sums = (Lanes){0};
        e->whole = 0;
        e->filled = 0;
        if (++e->count == e->room) return 1;
    }
    e->stages[0] = a;
    e->stages[1] = b;
    return 0;
}

/// The highest value within `reach` steps on both sides. `line` has room for all steps.
static void highest(const float *in, float *out, int count, int reach, int *line) {
    int head = 0, tail = 0, next = 0;
    for (int n = 0; n < count; n++) {
        for (; next < count && next <= n + reach; next++) {
            while (tail > head && in[line[tail - 1]] <= in[next]) tail--;
            line[tail++] = next;
        }
        while (line[head] < n - reach) head++;
        out[n] = in[line[head]];
    }
}

/// The average within `reach` steps on both sides.
static void average(const float *in, float *out, int count, int reach) {
    double sum = 0;
    int from = 0, to = 0;
    for (int n = 0; n < count; n++) {
        for (; to < count && to <= n + reach; to++) sum += in[to];
        for (; from < n - reach; from++) sum -= in[from];
        out[n] = (float)(fmax(0, sum) / (to - from));
    }
}

int af_pulse(const char *path, unsigned char *out, int room) {
    Ear ear;
    memset(&ear, 0, sizeof ear);
    if (room <= 0) return 0;
    ear.room = room;
    ear.rows = malloc((size_t)room * (BANDS + 1) * sizeof *ear.rows);
    float *work = malloc((size_t)room * 5 * sizeof *work);
    int *line = malloc((size_t)room * sizeof *line), count = 0;
    if (!ear.rows || !work || !line) goto done;
    tf_listen(path, hear, &ear);
    count = ear.count;
    if (!count) goto done;

    float *raw = work, *mean = work + room, *jump = work + room * 2, *top = work + room * 3, *peak = work + room * 4;
    float loudest = 0;
    for (int n = 0; n < count; n++) loudest = fmaxf(loudest, ear.rows[n * (BANDS + 1) + BANDS]);
    for (int b = 0; b < BANDS; b++) {
        float most = 0;
        for (int n = 0; n < count; n++) { raw[n] = ear.rows[n * (BANDS + 1) + b]; most = fmaxf(most, raw[n]); }
        // What stands out from its surroundings: a drum does, a bass that hums along doesn't.
        average(raw, mean, count, AF_PULSE_RATE * 2 / 5);
        for (int n = 0; n < count; n++) jump[n] = fmaxf(0, raw[n] - 0.75f * mean[n]);
        // Measured against the seconds around it, so that quiet parts move too. Not against nothing at all, or noise would dance.
        highest(raw, peak, count, AF_PULSE_RATE * 4, line);
        highest(jump, top, count, AF_PULSE_RATE * 4, line);
        float floor = fmaxf(fmaxf(most * 0.03f, loudest * 0.004f), 1e-4f);
        for (int n = 0; n < count; n++) top[n] = fmaxf(fmaxf(top[n], peak[n] * 0.7f), floor);
        average(top, mean, count, AF_PULSE_RATE);
        // Up at once, down slowly.
        float now = 0, fall = expf(-1.0f / AF_PULSE_RATE / (float[]){0.24f, 0.20f, 0.17f, 0.14f}[b]);
        for (int n = 0; n < count; n++) {
            // A drum is heard when it's hit, but its bass only swells after that.
            int at = b ? n : n + 1 < count ? n + 1 : n;
            float x = fminf(1, jump[at] / mean[at]);
            now = fmaxf(powf(x, 1.25f), now * fall);
            out[n * (BANDS + 1) + b] = (unsigned char)lrintf(now * 255);
        }
    }
    for (int n = 0; n < count; n++) out[n * (BANDS + 1) + BANDS] = loudest > 1e-5f ? (unsigned char)lrintf(fminf(1, ear.rows[n * (BANDS + 1) + BANDS] / loudest) * 255) : 0;
done:
    free(ear.rows);
    free(work);
    free(line);
    return count;
}

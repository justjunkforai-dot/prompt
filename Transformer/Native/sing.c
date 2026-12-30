// Turns the singer down. In nearly every mix the voice sits in the middle: the same on the left and on the right. This takes
// the sound apart into frequencies, finds what both sides have in common, and takes that away. Bass and drums sit there too,
// so everything deep is left alone.
#include "sing.h"
#include <math.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>

static _Atomic float wanted = 1;  // how loud the voice should be

struct Sing {
    int size, hop, place, fill, warm, bits;
    float amount, wet, wide;  // what's taken away now, how much of the result is heard, and how much stereo there is
    float *window, *cosine, *sine, *weight, *in[2], *out[2], *re, *im, *both, *same, *part;
    int *order;
};

void tf_sing_set(float voice) { atomic_store(&wanted, fminf(1, fmaxf(0, voice))); }
int tf_sing_active(const Sing *s) { return atomic_load(&wanted) < 0.999f || (s && s->wet > 0); }

void tf_sing_free(Sing *s) {
    if (!s) return;
    float *all[] = {s->window, s->cosine, s->sine, s->weight, s->in[0], s->in[1], s->out[0], s->out[1], s->re, s->im, s->both, s->same, s->part};
    for (size_t i = 0; i < sizeof all / sizeof *all; i++) free(all[i]);
    free(s->order);
    free(s);
}

Sing *tf_sing_new(double rate) {
    Sing *s = calloc(1, sizeof *s);
    if (!s) return NULL;
    s->bits = rate > 60000 ? 12 : 11;
    int n = s->size = 1 << s->bits;
    s->hop = n / 4;
    s->wide = 1;
    float **all[] = {&s->window, &s->cosine, &s->sine, &s->weight, &s->in[0], &s->in[1], &s->out[0], &s->out[1], &s->re, &s->im, &s->both, &s->same, &s->part};
    int ok = 1;
    for (size_t i = 0; i < sizeof all / sizeof *all; i++) ok &= (*all[i] = calloc(n, sizeof(float))) != NULL;
    ok &= (s->order = calloc(n, sizeof(int))) != NULL;
    if (!ok) { tf_sing_free(s); return NULL; }
    for (int i = 0; i < n; i++) {
        s->window[i] = sqrtf(0.5f - 0.5f * cosf(2 * (float)M_PI * i / n));
        s->cosine[i] = (float)cos(2 * M_PI * i / n);
        s->sine[i] = (float)sin(2 * M_PI * i / n);
        for (int b = 0; b < s->bits; b++) s->order[i] |= (i >> b & 1) << (s->bits - 1 - b);
        // Nobody sings below 110 Hz, and what's above 9 kHz is mostly air and cymbals.
        double f = i * rate / n, low = fmin(1, fmax(0, (f - 110) / 90)), high = 1 - 0.45 * fmin(1, fmax(0, (f - 8000) / 4000));
        s->weight[i] = (float)(low * low * (3 - 2 * low) * high);
    }
    return s;
}

/// The usual fast Fourier transform. Backwards is the same with the two parts swapped.
static void transform(const Sing *s, float *re, float *im) {
    int n = s->size;
    for (int i = 0; i < n; i++) {
        int j = s->order[i];
        if (j > i) { float a = re[i], b = im[i]; re[i] = re[j]; im[i] = im[j]; re[j] = a; im[j] = b; }
    }
    for (int half = 1; half < n; half *= 2) {
        int step = n / (2 * half);
        for (int start = 0; start < n; start += 2 * half) {
            for (int k = 0; k < half; k++) {
                float c = s->cosine[k * step], d = -s->sine[k * step];
                int a = start + k, b = a + half;
                float x = re[b] * c - im[b] * d, y = re[b] * d + im[b] * c;
                re[b] = re[a] - x; im[b] = im[a] - y;
                re[a] += x; im[a] += y;
            }
        }
    }
}

static float smooth(float from, float to, float x) {
    float t = fminf(1, fmaxf(0, (x - from) / (to - from)));
    return t * t * (3 - 2 * t);
}

/// One piece of sound. Both sides go through a single transform, as the real and the imaginary part.
static void piece(Sing *s, float target) {
    int n = s->size, half = n / 2;
    for (int i = 0; i < n; i++) {
        int from = (s->place + i) & (n - 1);
        s->re[i] = s->in[0][from] * s->window[i];
        s->im[i] = s->in[1][from] * s->window[i];
    }
    transform(s, s->re, s->im);
    double middle = 0, sides = 0;
    for (int k = 1; k < half; k++) {
        int m = n - k;
        float lr = (s->re[k] + s->re[m]) / 2, li = (s->im[k] - s->im[m]) / 2, rr = (s->im[k] + s->im[m]) / 2, ri = (s->re[m] - s->re[k]) / 2;
        s->both[k] += 0.45f * (lr * lr + li * li + rr * rr + ri * ri - s->both[k]);
        s->same[k] += 0.45f * (2 * (lr * rr + li * ri) - s->same[k]);
        if (s->weight[k] > 0) {
            middle += (lr + rr) * (lr + rr) + (li + ri) * (li + ri);
            sides += (lr - rr) * (lr - rr) + (li - ri) * (li - ri);
        }
        s->part[k] = s->both[k] > 1e-12f ? smooth(0.35f, 0.92f, s->same[k] / s->both[k]) : 0;
    }
    // An old recording with one channel is all middle: nothing would be left of it, so it stays as it is.
    if (middle + sides > 1e-3) s->wide += 0.02f * ((sides > middle * 0.0004 ? 1.0f : 0.0f) - s->wide);
    s->amount += 0.18f * (target * smooth(0.2f, 0.6f, s->wide) - s->amount);
    for (int k = 1; k < half; k++) {
        int m = n - k;
        // Neighbours decide together, or it starts to twitter.
        float part = (s->part[k - 1] + 2 * s->part[k] + (k + 1 < half ? s->part[k + 1] : 0)) / 4, take = s->amount * s->weight[k] * part;
        float lr = (s->re[k] + s->re[m]) / 2, li = (s->im[k] - s->im[m]) / 2, rr = (s->im[k] + s->im[m]) / 2, ri = (s->re[m] - s->re[k]) / 2;
        float cr = take * (lr + rr) / 2, ci = take * (li + ri) / 2;
        lr -= cr; rr -= cr; li -= ci; ri -= ci;
        s->re[k] = lr - ri; s->im[k] = li + rr;
        s->re[m] = lr + ri; s->im[m] = rr - li;
    }
    transform(s, s->im, s->re);
    // The four pieces that overlap add up to twice the sound.
    for (int i = 0; i < n; i++) {
        int to = (s->place + i) & (n - 1);
        s->out[0][to] += s->re[i] * s->window[i] / n / 2;
        s->out[1][to] += s->im[i] * s->window[i] / n / 2;
    }
}

void tf_sing_run(Sing *s, float *left, float *right, int stride, int frames) {
    if (!s) return;
    float target = 1 - atomic_load(&wanted);
    if (target < 0.001f && s->wet <= 0 ) {
        if (s->warm || s->fill) {
            // Done. The next time starts clean.
            for (int c = 0; c < 2; c++) { memset(s->in[c], 0, s->size * sizeof(float)); memset(s->out[c], 0, s->size * sizeof(float)); }
            memset(s->both, 0, s->size * sizeof(float));
            memset(s->same, 0, s->size * sizeof(float));
            s->place = s->fill = s->warm = 0;
            s->amount = 0;
        }
        return;
    }
    int mask = s->size - 1;
    for (int i = 0; i < frames; i++) {
        float *l = left + i * stride, *r = right + i * stride;
        // What comes out here went in one piece ago.
        float a = s->out[0][s->place], b = s->out[1][s->place];
        s->out[0][s->place] = s->out[1][s->place] = 0;
        s->in[0][s->place] = *l;
        s->in[1][s->place] = *r;
        s->place = (s->place + 1) & mask;
        if (++s->fill >= s->hop) { s->fill = 0; piece(s, target); }
        // Faded in and out, because the result is a moment late.
        if (s->warm < 2 * s->size) s->warm++;
        else if (target >= 0.001f || s->amount > 0.004f) s->wet = fminf(1, s->wet + 1.0f / 1200);
        else s->wet = fmaxf(0, s->wet - 1.0f / 1200);
        *l += s->wet * (a - *l);
        *r += s->wet * (b - *r);
    }
}

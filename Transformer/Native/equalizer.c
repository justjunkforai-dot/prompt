// An eight-band equalizer that sits between the player and the speaker. Switched off, it leaves every sample as it was.
#include "equalizer.h"
#include "sing.h"
#include <math.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>

#define CHANNELS 8
static const double frequencies[TF_BANDS] = {60, 150, 400, 1000, 2400, 6000, 10000, 15000};
static _Atomic float wanted[TF_BANDS];  // decibels
static atomic_int active, version;

typedef struct { double b0, b1, b2, a1, a2; } Filter;
typedef struct Equalizer {
    double rate, preamp;
    int version, floats, interleaved, channels;
    Filter filters[TF_BANDS];
    double z[CHANNELS][TF_BANDS][2];
    Sing *sing;
} Equalizer;

/// Low shelf, six peaks, high shelf (from Robert Bristow-Johnson's cookbook).
static Filter design(int band, double decibels, double rate) {
    double a = pow(10, decibels / 40), w = 2 * M_PI * fmin(frequencies[band], rate * 0.45) / rate, c = cos(w), alpha = sin(w) / 2 / 0.9;
    double b0, b1, b2, a0, a1, a2, r = 2 * sqrt(a) * alpha;
    if (band == 0) {
        b0 = a * ((a + 1) - (a - 1) * c + r); b1 = 2 * a * ((a - 1) - (a + 1) * c); b2 = a * ((a + 1) - (a - 1) * c - r);
        a0 = (a + 1) + (a - 1) * c + r; a1 = -2 * ((a - 1) + (a + 1) * c); a2 = (a + 1) + (a - 1) * c - r;
    } else if (band == TF_BANDS - 1) {
        b0 = a * ((a + 1) + (a - 1) * c + r); b1 = -2 * a * ((a - 1) + (a + 1) * c); b2 = a * ((a + 1) + (a - 1) * c - r);
        a0 = (a + 1) - (a - 1) * c + r; a1 = 2 * ((a - 1) - (a + 1) * c); a2 = (a + 1) - (a - 1) * c - r;
    } else {
        b0 = 1 + alpha * a; b1 = -2 * c; b2 = 1 - alpha * a;
        a0 = 1 + alpha / a; a1 = -2 * c; a2 = 1 - alpha / a;
    }
    return (Filter){b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0};
}

static void refresh(Equalizer *e) {
    int now = atomic_load(&version);
    if (e->version == now) return;
    double loudest = 0;
    for (int i = 0; i < TF_BANDS; i++) {
        double gain = atomic_load(&wanted[i]);
        loudest = fmax(loudest, gain);
        e->filters[i] = design(i, gain, e->rate);
    }
    e->preamp = pow(10, -loudest * 0.6 / 20);  // room for what gets louder
    e->version = now;
}

static void run(Equalizer *e, float *samples, int frames, int stride, int channel) {
    for (int n = 0; n < frames; n++) {
        double x = samples[n * stride] * e->preamp;
        for (int i = 0; i < TF_BANDS; i++) {
            Filter *f = &e->filters[i];
            double *z = e->z[channel][i], y = f->b0 * x + z[0];
            z[0] = f->b1 * x - f->a1 * y + z[1];
            z[1] = f->b2 * x - f->a2 * y;
            x = y;
        }
        samples[n * stride] = (float)fmax(-1, fmin(1, x));
    }
}

void tf_equalizer_set(const float *decibels, int on) {
    int flat = 1;
    for (int i = 0; i < TF_BANDS; i++) { atomic_store(&wanted[i], decibels[i]); flat &= decibels[i] == 0; }
    atomic_store(&active, on && !flat);
    atomic_fetch_add(&version, 1);
}

void tf_equalizer_try(float *samples, int frames, double rate) {
    if (!atomic_load(&active)) return;
    Equalizer *e = calloc(1, sizeof *e);
    if (!e) return;
    e->rate = rate;
    e->version = -1;
    refresh(e);
    run(e, samples, frames, 1, 0);
    free(e);
}

// MARK: For players that hand the sound over themselves

Sound *tf_sound_new(double rate, int channels) {
    Equalizer *e = calloc(1, sizeof *e);
    if (!e) return NULL;
    e->rate = rate;
    e->version = -1;
    e->channels = channels;
    e->sing = channels == 2 ? tf_sing_new(rate) : NULL;
    return e;
}

int tf_sound_active(const Sound *e) { return e && (atomic_load(&active) || (e->sing && tf_sing_active(e->sing))); }

void tf_sound_run(Sound *e, float *samples, int frames) {
    if (!e) return;
    if (e->sing && tf_sing_active(e->sing)) tf_sing_run(e->sing, samples, samples + 1, 2, frames);
    if (!atomic_load(&active)) return;
    refresh(e);
    for (int c = 0; c < e->channels && c < CHANNELS; c++) run(e, samples + c, frames, e->channels, c);
}

void tf_sound_free(Sound *e) {
    if (!e) return;
    if (e->sing) tf_sing_free(e->sing);
    free(e);
}

#ifdef __APPLE__
// MARK: The tap

static void tap_init(MTAudioProcessingTapRef tap, void *client, void **storage) { *storage = calloc(1, sizeof(Equalizer)); }
static void tap_finalize(MTAudioProcessingTapRef tap) {
    Equalizer *e = MTAudioProcessingTapGetStorage(tap);
    if (e) tf_sing_free(e->sing);
    free(e);
}

static void tap_prepare(MTAudioProcessingTapRef tap, CMItemCount frames, const AudioStreamBasicDescription *format) {
    Equalizer *e = MTAudioProcessingTapGetStorage(tap);
    if (!e) return;
    tf_sing_free(e->sing);
    memset(e, 0, sizeof *e);
    e->sing = format->mChannelsPerFrame == 2 ? tf_sing_new(format->mSampleRate) : NULL;
    e->rate = format->mSampleRate;
    e->version = -1;
    e->floats = format->mFormatID == kAudioFormatLinearPCM && format->mFormatFlags & kAudioFormatFlagIsFloat && format->mBitsPerChannel == 32;
    e->interleaved = !(format->mFormatFlags & kAudioFormatFlagIsNonInterleaved);
    e->channels = (int)format->mChannelsPerFrame;
}

static void tap_unprepare(MTAudioProcessingTapRef tap) {}

static void tap_process(MTAudioProcessingTapRef tap, CMItemCount frames, MTAudioProcessingTapFlags flags, AudioBufferList *buffers,
                        CMItemCount *framesOut, MTAudioProcessingTapFlags *flagsOut) {
    if (MTAudioProcessingTapGetSourceAudio(tap, frames, buffers, flagsOut, NULL, framesOut) != noErr) return;
    Equalizer *e = MTAudioProcessingTapGetStorage(tap);
    if (!e || !e->floats) return;
    if (tf_sing_active(e->sing) && e->channels == 2) {
        if (e->interleaved) tf_sing_run(e->sing, buffers->mBuffers[0].mData, (float *)buffers->mBuffers[0].mData + 1, 2, (int)*framesOut);
        else if (buffers->mNumberBuffers == 2) tf_sing_run(e->sing, buffers->mBuffers[0].mData, buffers->mBuffers[1].mData, 1, (int)*framesOut);
    }
    if (!atomic_load(&active)) return;
    refresh(e);
    if (e->interleaved) {
        for (int c = 0; c < e->channels && c < CHANNELS; c++) run(e, (float *)buffers->mBuffers[0].mData + c, (int)*framesOut, e->channels, c);
    } else {
        for (int c = 0; c < (int)buffers->mNumberBuffers && c < CHANNELS; c++) run(e, buffers->mBuffers[c].mData, (int)*framesOut, 1, c);
    }
}

MTAudioProcessingTapRef tf_equalizer_tap(void) {
    // Filled in step by step: Apple packs this struct so tightly that the linker refuses it as a constant.
    MTAudioProcessingTapCallbacks callbacks;
    memset(&callbacks, 0, sizeof callbacks);
    callbacks.version = kMTAudioProcessingTapCallbacksVersion_0;
    callbacks.init = tap_init;
    callbacks.finalize = tap_finalize;
    callbacks.prepare = tap_prepare;
    callbacks.unprepare = tap_unprepare;
    callbacks.process = tap_process;
    MTAudioProcessingTapRef tap = NULL;
    return MTAudioProcessingTapCreate(kCFAllocatorDefault, &callbacks, kMTAudioProcessingTapCreationFlag_PostEffects, &tap) == noErr ? tap : NULL;
}
#endif

// The loudspeaker: the one Windows is set to, in its own rate, so that nobody in between changes the sound again. It sleeps when nothing plays, and it comes
// back by itself when headphones are plugged in or the device goes away.
#include "player.h"
#ifdef _WIN32
#define COBJMACROS
#include <initguid.h>
#include <windows.h>
#include <audioclient.h>
#include <mmdeviceapi.h>
#endif
#include <math.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#define MA_NO_ENCODING
#define MA_NO_DECODING
#define MA_NO_GENERATION
#define MA_NO_RESOURCE_MANAGER
#define MA_NO_NODE_GRAPH
#define MA_NO_ENGINE
#define MA_NO_JACK
#define MA_NO_DSOUND
#define MA_NO_WINMM
#define MA_API static
#define MINIAUDIO_IMPLEMENTATION
#pragma GCC diagnostic push
#pragma GCC diagnostic ignored "-Wunused-function"
#include "miniaudio.h"
#pragma GCC diagnostic pop

#define VOICES 32
#define CHANNELS 8
/// After so many seconds of silence the device may rest.
#define PATIENCE 3.0

// MARK: Waiting

#ifdef _WIN32
void bell_new(Bell *b) { b->event = CreateEventW(NULL, FALSE, FALSE, NULL); }
void bell_free(Bell *b) { CloseHandle(b->event); }
void bell_ring(Bell *b) { SetEvent(b->event); }
void bell_wait(Bell *b, int ms) { WaitForSingleObject(b->event, ms); }
double moment(void) {
    static double tick;
    LARGE_INTEGER n;
    if (tick == 0) { QueryPerformanceFrequency(&n); tick = 1.0 / n.QuadPart; }
    QueryPerformanceCounter(&n);
    return n.QuadPart * tick;
}
#else
void bell_new(Bell *b) {
    pthread_condattr_t a;
    pthread_condattr_init(&a);
    pthread_condattr_setclock(&a, CLOCK_MONOTONIC);
    pthread_mutex_init(&b->lock, NULL);
    pthread_cond_init(&b->cond, &a);
    pthread_condattr_destroy(&a);
    b->rung = 0;
}
void bell_free(Bell *b) { pthread_mutex_destroy(&b->lock); pthread_cond_destroy(&b->cond); }
void bell_ring(Bell *b) { pthread_mutex_lock(&b->lock); b->rung = 1; pthread_cond_signal(&b->cond); pthread_mutex_unlock(&b->lock); }
void bell_wait(Bell *b, int ms) {
    struct timespec until;
    clock_gettime(CLOCK_MONOTONIC, &until);
    until.tv_sec += ms / 1000;
    until.tv_nsec += ms % 1000 * 1000000L;
    if (until.tv_nsec >= 1000000000L) { until.tv_sec++; until.tv_nsec -= 1000000000L; }
    pthread_mutex_lock(&b->lock);
    while (!b->rung && !pthread_cond_timedwait(&b->cond, &b->lock, &until)) {}
    b->rung = 0;
    pthread_mutex_unlock(&b->lock);
}
double moment(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec + t.tv_nsec / 1e9; }
#endif

// MARK: What's shared

static struct {
    pthread_once_t once;
    Bell bell;
    _Atomic(Voice *) voices[VOICES];
    /// The device is asking for sound right now.
    atomic_int inside, looking;
    atomic_int rate, channels, kind;
    /// Frames that went out so far.
    atomic_llong sent;
    /// How many had gone out before the device was started the last time.
    atomic_llong begun;
    /// When frame 0 was heard, as if the device had run without a break since. NAN while that isn't known.
    _Atomic double zero;
    atomic_int on, manual;
    _Atomic float volume;
    // Set by Windows, on some thread of its own.
    atomic_int lost, moved;
    /// Set while it's stopped on purpose.
    atomic_int resting;
    // Only for the thread that looks after the device.
    ma_context context;
    ma_device device;
    int has_context, has_device, is_null;
    // Only for the thread of the device.
    int fresh, measured;
    float gain;
#ifdef _WIN32
    void *client;
    IAudioClock *clock;
    UINT64 ticks;
#endif
} S = {.once = PTHREAD_ONCE_INIT, .zero = NAN, .volume = 1, .gain = 1};

// MARK: The thread of the device

/// Measures when the first of the next frames will be heard. Windows knows that to the sample.
static void tell_time(ma_device *d) {
    int rate = (int)d->playback.internalSampleRate;
    int64_t sent = atomic_load(&S.sent);
    double now = moment(), zero = NAN;
    if (S.fresh) { atomic_store(&S.begun, sent); atomic_store(&S.zero, NAN); S.measured = 0; }
#ifdef _WIN32
    if (!S.is_null) {
        IAudioClient *client = (IAudioClient *)d->wasapi.pAudioClientPlayback;
        if (client != S.client) {
            if (S.clock) IAudioClock_Release(S.clock);
            S.clock = NULL;
            S.client = client;
            if (client && SUCCEEDED(IAudioClient_GetService(client, &IID_IAudioClock, (void **)&S.clock)) && FAILED(IAudioClock_GetFrequency(S.clock, &S.ticks))) S.ticks = 0;
        }
        UINT64 place, when;
        if (S.clock && S.ticks && IAudioClock_GetPosition(S.clock, &place, &when) == S_OK && place > 0) {
            double at = when / 1e7;  // the same clock as ours, only in other units
            if (fabs(at - now) > 0.5) at = now;
            zero = at - ((double)atomic_load(&S.begun) + (double)place / S.ticks * rate) / rate;
        }
    }
#endif
    // Otherwise: what's in the device's own store comes first.
    if (isnan(zero)) zero = now + (double)d->playback.internalPeriodSizeInFrames * d->playback.internalPeriods / rate - (double)sent / rate;
    double old = atomic_load(&S.zero);
    // Single measurements jitter by a fraction of a millisecond. What moves by the sound should be calmer than that.
    S.measured++;
    atomic_store(&S.zero, isnan(old) || fabs(zero - old) > 0.03 ? zero : old + (zero - old) * fmax(0.05, 1.0 / S.measured));
    S.fresh = 0;
}

static void mix(float *out, int frames) {
    int64_t at = atomic_load(&S.sent);
    for (int i = 0; i < VOICES; i++) { Voice *v = atomic_load(&S.voices[i]); if (v) voice_mix(v, out, frames, at); }
    float to = atomic_load(&S.volume), gain = S.gain;
    if (to != 1 || gain != 1) {
        int c = atomic_load(&S.channels);
        float by = 100.0f / atomic_load(&S.rate);  // a hundredth of a second
        for (int i = 0; i < frames; i++) {
            if (gain != to) { gain += (to - gain) * by; if (fabsf(to - gain) < 1e-4f) gain = to; }
            for (int k = 0; k < c; k++) out[i * c + k] *= gain;
        }
        S.gain = gain;
    }
    atomic_store(&S.sent, at + frames);
}

static void give(ma_device *d, void *out, const void *in, ma_uint32 frames) {
    (void)in;
    atomic_store(&S.inside, 1);
    tell_time(d);
    mix(out, (int)frames);
    atomic_store(&S.inside, 0);
}

static void noticed(const ma_device_notification *n) {
    if (n->type == ma_device_notification_type_stopped && !atomic_load(&S.resting)) { atomic_store(&S.lost, 1); bell_ring(&S.bell); }
}

#ifdef _WIN32
// Windows tells when it's set to another device.
static HRESULT STDMETHODCALLTYPE ears_ask(IMMNotificationClient *me, REFIID id, void **out) {
    if (IsEqualIID(id, &IID_IUnknown) || IsEqualIID(id, &IID_IMMNotificationClient)) { *out = me; return S_OK; }
    *out = NULL;
    return E_NOINTERFACE;
}
static ULONG STDMETHODCALLTYPE ears_count(IMMNotificationClient *me) { (void)me; return 1; }
static HRESULT STDMETHODCALLTYPE ears_state(IMMNotificationClient *me, LPCWSTR id, DWORD state) { (void)me; (void)id; (void)state; return S_OK; }
static HRESULT STDMETHODCALLTYPE ears_came(IMMNotificationClient *me, LPCWSTR id) { (void)me; (void)id; return S_OK; }
static HRESULT STDMETHODCALLTYPE ears_default(IMMNotificationClient *me, EDataFlow flow, ERole role, LPCWSTR id) {
    (void)me; (void)id;
    if (flow == eRender && role == eConsole) { atomic_store(&S.moved, 1); bell_ring(&S.bell); }
    return S_OK;
}
static HRESULT STDMETHODCALLTYPE ears_value(IMMNotificationClient *me, LPCWSTR id, const PROPERTYKEY key) { (void)me; (void)id; (void)key; return S_OK; }
static IMMNotificationClientVtbl ears_table = {ears_ask, ears_count, ears_count, ears_state, ears_came, ears_came, ears_default, ears_value};
static IMMNotificationClient ears = {&ears_table};
#endif

// MARK: Looking after the device

static void shut(void) {
    if (S.has_device) {
        atomic_store(&S.resting, 1);
        ma_device_uninit(&S.device);
        atomic_store(&S.on, 0);
        S.has_device = 0;
#ifdef _WIN32
        if (S.clock) IAudioClock_Release(S.clock);
        S.clock = NULL;
        S.client = NULL;
#endif
    }
    if (S.has_context) { ma_context_uninit(&S.context); S.has_context = 0; }
}

static int start_device(int null) {
    ma_backend quiet = ma_backend_null;
    if (ma_context_init(null ? &quiet : NULL, null ? 1 : 0, NULL, &S.context) != MA_SUCCESS) return 0;
    S.has_context = 1;
    ma_device_config c = ma_device_config_init(ma_device_type_playback);
    c.playback.format = ma_format_f32;
    c.playback.channels = null ? 2 : 0;  // as many as it has
    c.sampleRate = null ? 48000 : 0;
    c.periodSizeInMilliseconds = 10;
    c.periods = 3;
    c.performanceProfile = ma_performance_profile_low_latency;
    c.noFixedSizedCallback = MA_TRUE;
    c.noClip = MA_TRUE;  // Windows looks after that, more gently
    c.dataCallback = give;
    c.notificationCallback = noticed;
    c.wasapi.usage = ma_wasapi_usage_pro_audio;
    c.wasapi.noAutoConvertSRC = MA_TRUE;
    c.wasapi.noAutoStreamRouting = MA_TRUE;  // done in here, because the new device may have another rate
    c.pulse.pStreamNamePlayback = "Transformer";
    int ok = ma_device_init(&S.context, &c, &S.device) == MA_SUCCESS;
    if (ok && S.device.playback.channels > CHANNELS) {
        ma_device_uninit(&S.device);
        c.playback.channels = 2;
        ok = ma_device_init(&S.context, &c, &S.device) == MA_SUCCESS;
    }
    if (!ok) { ma_context_uninit(&S.context); S.has_context = 0; return 0; }
    S.has_device = 1;
    S.is_null = S.context.backend == ma_backend_null;
    int rate = (int)S.device.sampleRate, channels = (int)S.device.playback.channels;
    if (rate != atomic_load(&S.rate) || channels != atomic_load(&S.channels) || !atomic_load(&S.kind)) {
        atomic_store(&S.rate, rate);
        atomic_store(&S.channels, channels);
        atomic_fetch_add(&S.kind, 1);
    }
    return 1;
}

static void *look_after(void *nothing) {
    double silent = 0, tried = 0;
#ifdef _WIN32
    CoInitializeEx(NULL, COINIT_MULTITHREADED);
    IMMDeviceEnumerator *devices = NULL;
    if (SUCCEEDED(CoCreateInstance(&CLSID_MMDeviceEnumerator, NULL, CLSCTX_ALL, &IID_IMMDeviceEnumerator, (void **)&devices)))
        IMMDeviceEnumerator_RegisterEndpointNotificationCallback(devices, &ears);
#endif
    for (;;) {
        int wanted = 0;
        atomic_store(&S.looking, 1);
        for (int i = 0; i < VOICES; i++) { Voice *v = atomic_load(&S.voices[i]); if (v && voice_sounds(v)) wanted = 1; }
        atomic_store(&S.looking, 0);
        double now = moment();
        if (atomic_exchange(&S.lost, 0) | atomic_exchange(&S.moved, 0)) { shut(); tried = 0; }
        if (atomic_load(&S.manual)) { shut(); bell_wait(&S.bell, 1000); continue; }
        // Without any device the time still goes on, and now and then it's looked whether there's one again.
        if (S.has_device && S.is_null && wanted && now - tried > 3) {
            tried = now;
#ifdef _WIN32
            IMMDevice *found = NULL;
            if (devices && SUCCEEDED(IMMDeviceEnumerator_GetDefaultAudioEndpoint(devices, eRender, eConsole, &found))) { IMMDevice_Release(found); shut(); }
#endif
        }
        if (!S.has_device && !start_device(0)) start_device(1);
        int on = S.has_device && ma_device_get_state(&S.device) == ma_device_state_started;
        if (wanted) silent = now;
        if (wanted && S.has_device && !on) {
            S.fresh = 1;
            atomic_store(&S.begun, atomic_load(&S.sent));
            atomic_store(&S.zero, NAN);
            atomic_store(&S.resting, 0);
            if (ma_device_start(&S.device) == MA_SUCCESS) atomic_store(&S.on, 1); else { shut(); bell_wait(&S.bell, 200); continue; }
        } else if (on && now - silent > PATIENCE) {
            atomic_store(&S.resting, 1);
            ma_device_stop(&S.device);
            atomic_store(&S.on, 0);
        }
        bell_wait(&S.bell, atomic_load(&S.on) ? 500 : 5000);
    }
    return nothing;
}

static void begin(void) {
    bell_new(&S.bell);
    pthread_t thread;
    if (!pthread_create(&thread, NULL, look_after, NULL)) pthread_detach(thread);
}

// MARK: For the others

int speaker_kind(int *rate, int *channels) { *rate = atomic_load(&S.rate); *channels = atomic_load(&S.channels); return atomic_load(&S.kind); }

int64_t speaker_heard(int64_t *sent) {
    int64_t all = atomic_load(&S.sent);
    if (sent) *sent = all;
    double zero = atomic_load(&S.zero);
    if (!atomic_load(&S.on)) return all;
    if (isnan(zero)) return atomic_load(&S.begun);
    int64_t heard = (int64_t)((moment() - zero) * atomic_load(&S.rate));
    return heard < 0 ? 0 : heard > all ? all : heard;
}
int speaker_is_on(void) { return atomic_load(&S.on); }
void speaker_look(void) { bell_ring(&S.bell); }
void speaker_pass(void) { while (atomic_load(&S.inside)) { struct timespec t = {0, 100000}; nanosleep(&t, NULL); } }

void speaker_add(Voice *v) {
    pthread_once(&S.once, begin);
    for (int i = 0; i < VOICES; i++) { Voice *none = NULL; if (atomic_compare_exchange_strong(&S.voices[i], &none, v)) break; }
    bell_ring(&S.bell);
}

// MARK: JNI

/// How loud the whole app is, 0…1.
SPEAKER(void, master, jfloat volume) { atomic_store(&S.volume, volume < 0 ? 0 : volume > 1 ? 1 : volume); }
/// For tests: no device. Whoever calls `mix` is the loudspeaker. With a rate of 0 the device is back.
SPEAKER(void, manual, jint rate, jint channels) {
    pthread_once(&S.once, begin);
    atomic_store(&S.manual, rate > 0);
    atomic_store(&S.moved, 1);
    bell_ring(&S.bell);
    while (atomic_load(&S.on)) { struct timespec t = {0, 100000}; nanosleep(&t, NULL); }
    if (rate <= 0) return;
    atomic_store(&S.rate, rate);
    atomic_store(&S.channels, channels);
    atomic_fetch_add(&S.kind, 1);
}
SPEAKER(void, mix, jfloatArray out, jint frames) {
    float *samples = calloc((size_t)frames * atomic_load(&S.channels), sizeof *samples);
    if (!samples) return;
    atomic_store(&S.inside, 1);
    mix(samples, frames);
    atomic_store(&S.inside, 0);
    (*env)->SetFloatArrayRegion(env, out, 0, frames * atomic_load(&S.channels), samples);
    free(samples);
}
SPEAKER(jboolean, hasAll, jint frames) {
    for (int i = 0; i < VOICES; i++) { Voice *v = atomic_load(&S.voices[i]); if (v && !voice_has(v, frames)) return 0; }
    return 1;
}
/// Rate, channels, whether it runs, whether there's a real one, and how many thousandths of a second it's behind.
SPEAKER(void, device, jintArray out) {
    int64_t sent, heard = speaker_heard(&sent);
    int rate = atomic_load(&S.rate);
    jint all[5] = {rate, atomic_load(&S.channels), atomic_load(&S.on), S.has_device && !S.is_null, rate ? (jint)((sent - heard) * 1000 / rate) : 0};
    (*env)->SetIntArrayRegion(env, out, 0, 5, all);
}

/// A voice may only go when nobody is in the middle of it: neither the device nor the thread that looks after it.
void speaker_remove(Voice *v) {
    for (int i = 0; i < VOICES; i++) { Voice *me = v; if (atomic_compare_exchange_strong(&S.voices[i], &me, NULL)) break; }
    while (atomic_load(&S.looking)) { struct timespec t = {0, 100000}; nanosleep(&t, NULL); }
    speaker_pass();
}

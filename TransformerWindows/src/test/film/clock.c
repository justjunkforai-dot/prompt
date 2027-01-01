// Holds the time still for the whole app, and lets it go on picture by picture: for films of the app that a slow computer makes, see Film.kt.
// gcc -O2 -shared -fPIC -I$JAVA_HOME/include -I$JAVA_HOME/include/linux clock.c -o libfilmclock.so -ldl    LD_PRELOAD=./libfilmclock.so java …
#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <jni.h>
#include <poll.h>
#include <pthread.h>
#include <stdatomic.h>
#include <sys/epoll.h>
#include <sys/time.h>
#include <time.h>
#include <unistd.h>

typedef long long ns;
#define SECOND 1000000000LL
static atomic_int held;
static _Atomic ns gone;            // how much time has passed since it was held
static ns startMono, startReal;
static int (*gettime)(clockid_t, struct timespec *);
static int (*timedwait)(pthread_cond_t *, pthread_mutex_t *, const struct timespec *);
static int (*clockwait)(pthread_cond_t *, pthread_mutex_t *, clockid_t, const struct timespec *);
static int (*sleepNano)(const struct timespec *, struct timespec *);
static int (*sleepClock)(clockid_t, int, const struct timespec *, struct timespec *);
static int (*polls)(struct pollfd *, nfds_t, int);
static int (*epolls)(int, struct epoll_event *, int, int);

__attribute__((constructor)) static void begin(void) {
    gettime = dlsym(RTLD_NEXT, "clock_gettime");
    timedwait = dlvsym(RTLD_NEXT, "pthread_cond_timedwait", "GLIBC_2.3.2");
    clockwait = dlsym(RTLD_NEXT, "pthread_cond_clockwait");
    sleepNano = dlsym(RTLD_NEXT, "nanosleep");
    sleepClock = dlsym(RTLD_NEXT, "clock_nanosleep");
    polls = dlsym(RTLD_NEXT, "poll");
    epolls = dlsym(RTLD_NEXT, "epoll_wait");
}
static ns of(const struct timespec *t) { return t->tv_sec * SECOND + t->tv_nsec; }
static struct timespec to(ns t) { return (struct timespec){ t / SECOND, t % SECOND }; }
static ns truly(clockid_t c) { struct timespec t; gettime(c, &t); return of(&t); }
static int isWall(clockid_t c) { return c == CLOCK_REALTIME || c == CLOCK_REALTIME_COARSE; }
static int isOurs(clockid_t c) { return isWall(c) || c == CLOCK_MONOTONIC || c == CLOCK_MONOTONIC_COARSE || c == CLOCK_MONOTONIC_RAW || c == CLOCK_BOOTTIME; }
static ns now(int wall) { return (wall ? startReal : startMono) + gone; }
static void nap(void) { struct timespec t = to(1000000); sleepNano(&t, 0); }

int clock_gettime(clockid_t c, struct timespec *t) {
    if (!gettime) begin();
    if (!held || !isOurs(c)) return gettime(c, t);
    *t = to(now(isWall(c))); return 0;
}
int gettimeofday(struct timeval *t, void *zone) { struct timespec s; clock_gettime(CLOCK_REALTIME, &s); t->tv_sec = s.tv_sec; t->tv_usec = s.tv_nsec / 1000; return 0; }
time_t time(time_t *t) { struct timespec s; clock_gettime(CLOCK_REALTIME, &s); if (t) *t = s.tv_sec; return s.tv_sec; }

// Somebody waits until a certain time. They look every millisecond whether it has come, and are told of a false alarm otherwise: everybody has to live with those.
static int waits(pthread_cond_t *c, pthread_mutex_t *m, clockid_t clock, const struct timespec *until, int named) {
    int wall = isWall(clock), over = of(until) <= now(wall);
    struct timespec t = to(truly(wall ? CLOCK_REALTIME : CLOCK_MONOTONIC) + (over ? 0 : 1000000));
    int r = named ? clockwait(c, m, clock, &t) : timedwait(c, m, &t);
    return r == ETIMEDOUT && of(until) > now(wall) ? 0 : r;
}
int pthread_cond_timedwait(pthread_cond_t *c, pthread_mutex_t *m, const struct timespec *until) {
    return held ? waits(c, m, until->tv_sec > 1000000000 ? CLOCK_REALTIME : CLOCK_MONOTONIC, until, 0) : timedwait(c, m, until);
}
int pthread_cond_clockwait(pthread_cond_t *c, pthread_mutex_t *m, clockid_t clock, const struct timespec *until) { return held ? waits(c, m, clock, until, 1) : clockwait(c, m, clock, until); }
int nanosleep(const struct timespec *t, struct timespec *rest) {
    // Short ones wait for another thread, not for the time.
    if (!held || of(t) < 2000000) return sleepNano(t, rest);
    ns end = gone + of(t); while (gone < end) nap();
    if (rest) *rest = to(0);
    return 0;
}
int usleep(useconds_t t) { struct timespec s = to(t * 1000LL); return nanosleep(&s, 0); }
int clock_nanosleep(clockid_t c, int how, const struct timespec *t, struct timespec *rest) {
    if (!held || !isOurs(c)) return sleepClock(c, how, t, rest);
    if (how != TIMER_ABSTIME) return nanosleep(t, rest);
    while (now(isWall(c)) < of(t)) nap();
    return 0;
}
int poll(struct pollfd *f, nfds_t n, int timeout) {
    if (!held || timeout <= 0) return polls(f, n, timeout);
    for (ns end = gone + timeout * 1000000LL;;) { int r = polls(f, n, 1); if (r || gone >= end) return r; }
}
int epoll_wait(int e, struct epoll_event *v, int n, int timeout) {
    if (!held || timeout <= 0) return epolls(e, v, n, timeout);
    for (ns end = gone + timeout * 1000000LL;;) { int r = epolls(e, v, n, 1); if (r || gone >= end) return r; }
}

#define NAME(x) Java_com_transformer_anyformat_film_Clock_##x
JNIEXPORT void JNICALL NAME(hold)(JNIEnv *e, jclass k) { startMono = truly(CLOCK_MONOTONIC); startReal = truly(CLOCK_REALTIME); gone = 0; held = 1; }
JNIEXPORT void JNICALL NAME(release)(JNIEnv *e, jclass k) { held = 0; }
JNIEXPORT void JNICALL NAME(at)(JNIEnv *e, jclass k, jlong t) { gone = t; }
JNIEXPORT jlong JNICALL NAME(truly)(JNIEnv *e, jclass k) { return truly(CLOCK_MONOTONIC); }
JNIEXPORT void JNICALL NAME(nap)(JNIEnv *e, jclass k, jint micros) { struct timespec t = to(micros * 1000LL); sleepNano(&t, 0); }

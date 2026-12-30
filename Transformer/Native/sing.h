#ifndef TRANSFORMER_SING_H
#define TRANSFORMER_SING_H

typedef struct Sing Sing;
/// How loud the singer is: 1 leaves the song alone, 0 is karaoke. Takes effect on what's playing.
void tf_sing_set(float voice);
/// Whether there's something to do, or something to finish.
int tf_sing_active(const Sing *s);
Sing *tf_sing_new(double rate);
/// Works on both sides in place. Never waits and never allocates.
void tf_sing_run(Sing *s, float *left, float *right, int stride, int frames);
void tf_sing_free(Sing *s);
#endif

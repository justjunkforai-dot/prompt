#ifndef TRANSFORMER_EQUALIZER_H
#define TRANSFORMER_EQUALIZER_H
#ifdef __APPLE__
#include <CoreFoundation/CoreFoundation.h>
#include <MediaToolbox/MediaToolbox.h>
#endif

/// 60, 150, 400 Hz, 1, 2.4, 6, 10 and 15 kHz.
#define TF_BANDS 8

/// Gains in decibels, one per band. Takes effect on what's playing. Off, or all zero, passes sound through untouched.
void tf_equalizer_set(const float *decibels, int on);
#ifdef __APPLE__
/// For an AVMutableAudioMixInputParameters. NULL when it couldn't be made.
CF_RETURNS_RETAINED MTAudioProcessingTapRef tf_equalizer_tap(void);
#endif
/// Everything that's done to the sound of one song, for players that hand it over themselves (Android).
typedef struct Equalizer Sound;
Sound *tf_sound_new(double rate, int channels);
int tf_sound_active(const Sound *s);
/// Works in place on frames of floats, one channel after the other.
void tf_sound_run(Sound *s, float *samples, int frames);
void tf_sound_free(Sound *s);
/// Runs one channel of samples through the current settings, for the tests.
void tf_equalizer_try(float *samples, int frames, double rate);
#endif

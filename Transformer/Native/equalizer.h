#ifndef TRANSFORMER_EQUALIZER_H
#define TRANSFORMER_EQUALIZER_H
#include <CoreFoundation/CoreFoundation.h>
#include <MediaToolbox/MediaToolbox.h>

/// 60, 150, 400 Hz, 1, 2.4, 6, 10 and 15 kHz.
#define TF_BANDS 8

/// Gains in decibels, one per band. Takes effect on what's playing. Off, or all zero, passes sound through untouched.
void tf_equalizer_set(const float *decibels, int on);
/// For an AVMutableAudioMixInputParameters. NULL when it couldn't be made.
CF_RETURNS_RETAINED MTAudioProcessingTapRef tf_equalizer_tap(void);
/// Runs one channel of samples through the current settings, for the tests.
void tf_equalizer_try(float *samples, int frames, double rate);
#endif

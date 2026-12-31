package com.transformer.anyformat.music

import com.transformer.anyformat.pc.Tags
import java.io.File

internal fun newDeck(): Deck = PcDeck()
/** What the engine says about the sound in a file: FFmpeg is asked anyway, see [SoundFacts]. */
internal fun heard(file: File): SoundFacts? = soundIn(file)

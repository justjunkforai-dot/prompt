package com.transformer.anyformat.music

import com.transformer.anyformat.pc.Tags
import java.io.File

internal fun newDeck(): Deck = PcDeck()
/** What FFmpeg says about the sound in a file: it's asked anyway, see [SoundFacts]. */
internal fun heard(file: File): SoundFacts? = null

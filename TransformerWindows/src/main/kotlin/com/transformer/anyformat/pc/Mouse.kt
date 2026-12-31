package com.transformer.anyformat.pc

/** Where the mouse is in the window: -1…1 from left to right and from top to bottom, 0 when it isn't there. The window tells. */
object Mouse {
    @Volatile var place: Pair<Float, Float> = 0f to 0f
}

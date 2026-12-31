package com.transformer.anyformat.pc

/** A game controller, for music to feel. Without the part that knows Windows there is none. */
object Controller {
    /** Set by the part that talks to Windows: whether one is plugged in, and how to shake it. */
    var there: () -> Boolean = { false }
    var motors: (Float, Float) -> Unit = { _, _ -> }
    val isThere: Boolean get() = there()
    fun shake(low: Float, high: Float) = motors(low, high)
}

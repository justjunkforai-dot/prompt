package com.transformer.anyformat.pc

/** A game controller, for music to feel. Without Windows there is none. */
object Controller {
    /** Whether one is plugged in, and how to shake it. Tests put something else here. */
    var there: () -> Boolean = { Shell.isThere && ShellSound.hasController }
    var motors: (Float, Float) -> Unit = { low, high -> if (Shell.isThere) ShellSound.rumble(low, high) }
    val isThere: Boolean get() = there()
    fun shake(low: Float, high: Float) = motors(low, high)
}

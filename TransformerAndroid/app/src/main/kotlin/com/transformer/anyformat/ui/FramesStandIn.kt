package com.transformer.anyformat.ui

import com.transformer.anyformat.core.Prefs

/** STAND-IN for ui/Frames.kt (helper F). Delete this file as soon as the real one is here: it has the same names. */
object Frames {
    var always by Prefs.flag("always-120", true)
    var isCounting by Prefs.flag("frame-meter")
    val still = false
    val saves = false
    val most = 120
}

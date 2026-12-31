package com.transformer.anyformat.ui

import com.transformer.anyformat.pc.Desk
import java.awt.GraphicsEnvironment

/** What the PC says about its screen. */
internal object Screen {
    /** Pictures a second, at best: of the fastest screen, because windows move around. */
    val most: Int get() = runCatching { GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.maxOf { it.displayMode.refreshRate } }.getOrDefault(60).let { if (it < 30) 60 else it }
    /** Tells whether animations are turned off in Windows. There's no battery to be saved. */
    fun watch(tell: (Boolean, Boolean) -> Unit) = tell(Desk.isStill, false)
}

@file:Suppress("unused", "UNUSED_PARAMETER")
package android.view

/** Whoever asks a phone about its screen gets the answers of a plain one. */
class View { val rootWindowInsets: WindowInsets? get() = null; val display: Any? get() = null }
class WindowInsets { fun getRoundedCorner(which: Int): RoundedCorner? = null }
class RoundedCorner { val radius = 0; companion object { const val POSITION_TOP_LEFT = 0 } }

@file:Suppress("unused", "UnusedReceiverParameter")
package androidx.compose.foundation.layout
/** There's no keyboard on the screen. */
val WindowInsets.Companion.imeAnimationTarget: WindowInsets get() = WindowInsets(0, 0, 0, 0)

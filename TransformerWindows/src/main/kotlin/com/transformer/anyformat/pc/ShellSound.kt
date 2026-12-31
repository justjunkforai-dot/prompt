package com.transformer.anyformat.pc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The volume of the PC, what it plays through, and the motors of game controllers. Main thread, but [rumble], which works from everywhere. */
object ShellSound {
    data class Volume(/** 0 to 1, as Windows' slider shows it. */ val level: Float, val isMuted: Boolean)
    /** That of the whole PC. Nothing when there's nothing to hear with. Follows Windows by itself once somebody has asked. */
    val volume: Volume? get() { if (!isAsked) { isAsked = true; now = look() }; return now }
    private var now by mutableStateOf<Volume?>(null)
    private var isAsked = false
    private fun look() = read(ShellNative.ask(-1.0) { volume() })
    /** Something was plugged in or pulled out, or Windows plays through something else now. */
    var onDevices: (() -> Unit)? = null
    fun set(level: Float) = ShellNative.ask(Unit) { setVolume(level.toDouble()) }
    fun mute(on: Boolean) = ShellNative.ask(Unit) { mute(on) }

    class Output(val id: String, val name: String, val kind: Kind, val isUsed: Boolean) { enum class Kind { Speakers, Headphones, Television, Digital, Other } }
    /** For the output that the app itself plays through, the player takes the id. Changing it for the whole PC isn't something Windows lets apps do; [settings] opens the page for it. */
    fun outputs(): List<Output> = ShellNative.ask(emptyList()) { outputs().rows().filter { it.size >= 4 }.map { (id, name, kind, used) -> Output(id, name, when (kind.toInt()) { 1 -> Output.Kind.Speakers; 3, 5 -> Output.Kind.Headphones; 9 -> Output.Kind.Television; 2, 7, 8 -> Output.Kind.Digital; else -> Output.Kind.Other }, used == "1") } }
    fun settings() = ShellFiles.browse("ms-settings:sound")

    /**
     * Both from 0 to 1: the heavy motor and the light one of every Xbox and PlayStation controller. They stop by themselves when nobody has called for almost half a second.
     * Returns how many controllers there were a moment ago; looking for new ones takes its time in the background, every three seconds at most.
     */
    fun rumble(low: Float, high: Float): Int = ShellNative.ask(0) { rumble(low.toDouble(), high.toDouble()) }.also { pads = it }
    @Volatile private var pads = 0
    /** Whether a controller is there that can shake. Asking looks for new ones. */
    val hasController: Boolean get() { val now = System.nanoTime(); if (pads == 0 && now - asked > 1_000_000_000) { asked = now; rumble(0f, 0f) }; return pads > 0 }
    private var asked = 0L

    private fun read(v: Double): Volume? = if (v < 0) null else Volume((if (v >= 2) v - 2 else v).toFloat().coerceIn(0f, 1f), v >= 2)
    init {
        ShellNative.listen { e ->
            when (e.kind) {
                ShellNative.VOLUME -> now = Volume(e.a / 10000f, e.b != 0L)
                ShellNative.DEVICES -> { if (isAsked) now = look(); onDevices?.invoke() }
            }
        }
    }
}

package com.transformer.anyformat.music

/** Who may be heard. The player asks here before it plays. Tests have one where they decide. */
interface Stage {
    interface Listener {
        /** A call, an alarm or a voice message. It will be over at some time. */
        fun interrupted()
        fun interruptionEnded()
        /** Another app plays from now on, or the headphones were pulled out. */
        fun lost(why: String)
    }
    var listener: Listener?
    /** False when somebody else can't be interrupted, like a call. */
    fun take(): Boolean
    /** It was refused for now, and [Listener.interruptionEnded] will come. */
    val isWaiting: Boolean
    fun leave()
    /** Android puts silent apps to sleep, also between two songs. */
    fun stayAwake(on: Boolean)
}

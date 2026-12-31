package com.transformer.anyformat.music

/** On a PC everybody may be heard at the same time. Who plays is only interrupted by its own user, or when its speaker goes away, which the speaker itself notices. */
object Focus : Stage {
    override var listener: Stage.Listener? = null
    override val isWaiting get() = false
    override fun take() = true
    override fun leave() {}
    override fun stayAwake(on: Boolean) {}
}

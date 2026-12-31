package com.transformer.anyformat.music
class PcDeck : Deck {
    override var listener: Deck.Listener? = null
    override val status = Deck.Status.paused
    override var disc: Disc? = null
    override val time = 0.0
    override var volume = 1f
    override var speed = 1f
    override var advances = false
    override val kind: SoundKind? = null
    override val screen: androidx.media3.common.Player? = null
    override fun put(new: Disc, at: Double) { disc = new }
    override fun line(next: Disc) {}
    override fun drop(old: Disc) {}
    override fun clear() { disc = null }
    override fun step() {}
    override fun play() {}
    override fun pause() {}
    override fun seek(to: Double) {}
    override fun release() {}
}
object Speaker { var volume = 1f }

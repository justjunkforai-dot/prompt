package com.transformer.anyformat.music

/** One song, ready to be put on a [Deck]. */
class Disc(val ready: Music.Ready, val tune: Tune, val stream: Stream? = null, /** With a picture. */ val shows: Boolean = false) {
    /** The deck knows by now what's on it. */
    var isReady = false
    /** In seconds, once it was measured. */
    var length: Double? = null
    /** Where it has to end, when it claims to be longer than it is. */
    var cut: Double? = null
    /** In LUFS, when it was only measured later. */
    var loudness: Double? = null
}

/** What was found in a sound, for those who want to know. */
data class SoundKind(val codec: String, val rate: Int, val channels: Int, /** In kbit/s, 0 when it isn't known. */ val bitrate: Int)

/** Something that plays sound: a disc, and maybe the one that comes after it. The player has two. Tests have one without sound. */
interface Deck {
    enum class Status { paused, waiting, playing }
    interface Listener {
        fun changed(deck: Deck)
        fun ready(deck: Deck, disc: Disc)
        fun ended(deck: Deck, disc: Disc)
        /** The next disc started by itself. */
        fun arrived(deck: Deck, disc: Disc)
        fun broke(deck: Deck, disc: Disc, error: Throwable)
        fun sought(deck: Deck)
    }

    var listener: Listener?
    val status: Status
    val disc: Disc?
    /** In seconds. */
    val time: Double
    var volume: Float
    var speed: Float
    /** Goes on with the next disc by itself. */
    var advances: Boolean
    val kind: SoundKind?
    /** For the picture. */
    val screen: androidx.media3.common.Player?

    /** Takes everything off and puts this on. */
    fun put(new: Disc, at: Double = 0.0)
    fun line(next: Disc)
    fun drop(old: Disc)
    fun clear()
    /** To the next one, now. */
    fun step()
    fun play()
    fun pause()
    fun seek(to: Double)
    fun release()
}

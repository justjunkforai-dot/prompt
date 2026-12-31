package com.transformer.anyformat.pc

import kotlin.math.abs

/** What Windows shows about the music, and the buttons that come with it: keyboard, headphones, the window over the volume, the lock screen. Main thread only. */
object ShellMedia {
    sealed interface Wish {
        data object Play : Wish; data object Pause : Wish; data object Stop : Wish; data object Next : Wish; data object Previous : Wish
        /** A step within the song. */ data object Forward : Wish; data object Back : Wish
        /** In seconds. */ data class Seek(val to: Double) : Wish
        data class Shuffle(val on: Boolean) : Wish; data class Again(val how: Repeat) : Wish; data class Speed(val to: Double) : Wish
    }
    enum class Repeat { No, Song, All }
    /** Somebody has pressed one. */
    var onWish: ((Wish) -> Unit)? = null
    /** Whether Windows takes it at all. */
    val isPossible: Boolean get() = ShellNative.ask(false) { hasMedia() }

    init {
        ShellNative.listen { e ->
            val wish = when (e.kind) {
                ShellNative.MEDIA_BUTTON -> when (e.a.toInt()) { 0 -> Wish.Play; 1 -> Wish.Pause; 2 -> Wish.Stop; 4 -> Wish.Forward; 5 -> Wish.Back; 6 -> Wish.Next; 7 -> Wish.Previous; else -> null }
                ShellNative.MEDIA_SEEK -> Wish.Seek(e.a / 1000.0)
                ShellNative.MEDIA_SHUFFLE -> Wish.Shuffle(e.a != 0L)
                ShellNative.MEDIA_REPEAT -> Repeat.entries.getOrNull(e.a.toInt())?.let(Wish::Again)
                ShellNative.MEDIA_SPEED -> Wish.Speed(e.a / 1000.0)
                else -> null
            }
            if (wish != null) onWish?.invoke(wish)
        }
    }

    /** [cover] is a whole JPEG or PNG; about 600 dots wide is plenty. */
    fun song(title: String, artist: String, album: String = "", cover: ByteArray? = null, hasPrevious: Boolean = true, hasNext: Boolean = true) {
        told = null; ShellNative.ask(Unit) { mediaSong(title.raw, artist.raw, album.raw, cover, hasPrevious, hasNext) }
    }

    private class Told(val playing: Boolean, val position: Double, val duration: Double, val speed: Double, val shuffle: Boolean, val repeat: Repeat, val at: Long)
    private var told: Told? = null
    /** Call it as often as you like, in seconds: Windows counts on by itself and is only told when something changes, or every five seconds, as Microsoft asks for. */
    fun state(isPlaying: Boolean, position: Double, duration: Double, speed: Double = 1.0, shuffle: Boolean = false, repeat: Repeat = Repeat.No) {
        val now = System.nanoTime(); val last = told
        if (last != null && last.playing == isPlaying && last.duration == duration && last.speed == speed && last.shuffle == shuffle && last.repeat == repeat) {
            val gone = (now - last.at) / 1e9
            if (abs(last.position + (if (isPlaying) gone * speed else 0.0) - position) < 1 && (!isPlaying || gone < 5)) return
        }
        told = Told(isPlaying, position, duration, speed, shuffle, repeat, now)
        ShellNative.ask(Unit) { mediaState(if (isPlaying) 3 else 4, (position * 1000).toLong(), (duration * 1000).toLong(), speed, shuffle, repeat.ordinal) }
    }
    /** Nothing plays any more. */
    fun gone() { told = null; ShellNative.ask(Unit) { mediaGone() } }
}

package com.transformer.anyformat.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import com.transformer.anyformat.core.AppError
import com.transformer.anyformat.pc.Show
import java.awt.EventQueue
import java.io.File
import java.io.IOException
import kotlin.math.max

/** The real one, with an engine of its own, see [Speaker]. Everything happens on the main thread. */
class PcDeck : Deck {
    private class Side(val disc: Disc, val number: Int, val supply: Supply, val show: Show?) { fun end() { show?.end(); supply.end() } }
    private val sides = ArrayList<Side>()
    private val voice = Voice(::told)
    private var count = 0
    private var wants = false
    /** Enough is here to play. */
    private var isReady = false
    /** Played to its end, and nothing came after it. */
    private var isOver = false
    /** Something went wrong. It begins anew with the next [play]. */
    private var isBroken = false
    /** Where it was the last time somebody looked. It only goes forward, except when it's told to jump. */
    private var place = 0.0
    /** The engine says in two ways that a song is over, sometimes both. */
    private var over: Disc? = null
    private var isGone = false

    override var listener: Deck.Listener? = null
    override val disc get() = sides.firstOrNull()?.disc
    override val time: Double get() {
        val side = sides.firstOrNull() ?: return 0.0
        if (!isBroken) voice.place(side.number).let { if (it > place) place = it }
        return place
    }
    override val status get() = if (!wants || isOver || isBroken || sides.isEmpty()) Deck.Status.paused else if (isReady) Deck.Status.playing else Deck.Status.waiting
    override var volume = 1f; set(value) { field = value; if (!isGone) voice.volume(value) }
    override var speed = 1f; set(value) { if (value != field) { field = value; if (!isGone) voice.speed(value) } }
    override var advances = false; set(value) { if (value != field) { field = value; if (!isGone) voice.advances(value) } }
    override val kind get() = sides.firstOrNull()?.supply?.sound?.let { it.about()?.sound(it.sound) }
    override val screen: Player get() = eye
    private val eye = Eye()

    /** What a deck shows of itself: what a station says, and the picture. It can be watched. */
    class Eye internal constructor() : Player {
        override var mediaMetadata by mutableStateOf(MediaMetadata.EMPTY); internal set
        /** Null while there's nothing to see. See [com.transformer.anyformat.pc.ShowView]. */
        var show by mutableStateOf<Show?>(null); internal set
    }

    // MARK: What it's told

    private fun load(disc: Disc, at: Double): Side {
        val ready = disc.ready
        val number = ++count
        val supply = ready.file?.let { Supply.file(File(it), disc.shows, at) } ?: Supply.net(ready.url ?: throw AppError("This song has no address."), ready.sound, ready.headers.orEmpty(), disc.stream, ready.live == true, disc.shows, at) { title ->
            EventQueue.invokeLater { if (sides.firstOrNull()?.number == number) { eye.mediaMetadata = MediaMetadata(title.ifEmpty { null }); listener?.changed(this) } }
        }
        return Side(disc, number, supply, supply.look?.let { look -> Show(look) { if (sides.firstOrNull()?.number == number) time else 0.0 } })
    }
    private fun show() { eye.show = sides.firstOrNull()?.show }
    private fun empty() { for (side in sides) side.end(); sides.clear(); place = 0.0; over = null; isReady = false; isOver = false; isBroken = false; eye.mediaMetadata = MediaMetadata.EMPTY }

    override fun put(new: Disc, at: Double) {
        if (isGone) return
        val side = load(new, max(at, 0.0))
        empty()
        sides += side
        place = max(at, 0.0)
        show()
        voice.put(side.number, side.supply.sound, side.supply.look, at)
        listener?.changed(this)
    }
    override fun line(next: Disc) {
        if (isGone) return
        if (sides.isEmpty()) { put(next, 0.0); return }
        val side = load(next, 0.0)
        sides += side
        voice.line(side.number, side.supply.sound, side.supply.look)
    }
    override fun drop(old: Disc) {
        val n = sides.indexOfFirst { it.disc === old }
        if (n < 0 || isGone) return
        val side = sides.removeAt(n)
        voice.drop(side.number)
        side.end()
        if (n == 0) { place = 0.0; isReady = false; isOver = false; show() }
    }
    override fun clear() {
        if (isGone) return
        empty()
        show()
        voice.put(0, null, null, 0.0)
        wants = false
        voice.play(false)
        listener?.changed(this)
    }
    override fun step() {
        if (sides.size < 2 || isGone) return
        dropFirst()
        listener?.sought(this)
        listener?.changed(this)
    }
    /** The next one takes its place, wherever the voice is. */
    private fun dropFirst() {
        val old = sides.removeAt(0)
        voice.drop(old.number)
        old.end()
        place = 0.0; isReady = false; isOver = false; isBroken = false
        eye.mediaMetadata = MediaMetadata.EMPTY
        show()
    }
    override fun play() {
        if (isGone) return
        over = null
        if (isBroken) again()
        if (wants) return
        wants = true
        voice.play(true)
        listener?.changed(this)
    }
    /** From where it broke off, with new connections. */
    private fun again() {
        val at = time
        val discs = sides.map { it.disc }
        for (side in sides) side.end()
        sides.clear()
        isBroken = false; isReady = false; isOver = false
        discs.forEachIndexed { n, disc ->
            val side = load(disc, if (n == 0) at else 0.0)
            sides += side
            if (n == 0) voice.put(side.number, side.supply.sound, side.supply.look, at) else voice.line(side.number, side.supply.sound, side.supply.look)
            disc.cut?.let { voice.cut(side.number, it) }
        }
        place = at
        show()
    }
    override fun pause() { if (wants && !isGone) { wants = false; voice.play(false); listener?.changed(this) } }
    override fun seek(to: Double) {
        val side = sides.firstOrNull() ?: return
        if (isGone) return
        over = null
        if (side.disc.ready.live != true) {
            place = max(to, 0.0)
            isOver = false
            // When it's broken, it goes there as soon as it begins anew.
            if (!isBroken) { isReady = false; voice.seek(side.number, place); side.supply.moved() }
        }
        listener?.sought(this)
        listener?.changed(this)
    }
    override fun release() {
        if (isGone) return
        isGone = true
        wants = false
        voice.end()
        empty()
        show()
    }

    // MARK: What it reports

    private fun told(what: Int, item: Int, value: Double) {
        val now = sides.firstOrNull() ?: return
        val disc = now.disc
        when (what) {
            Voice.READY -> if (item == now.number) { isReady = true; look(now); listener?.changed(this) }
            Voice.WAITING -> if (item == now.number) { isReady = false; listener?.changed(this) }
            Voice.LENGTH -> if (item == now.number && disc.isReady && disc.length != value) { disc.isReady = false; look(now) }
            Voice.ARRIVED -> {
                if (sides.none { it.number == item } || item == now.number) return
                listener?.ended(this, disc)
                // Whoever listens may have done something else in the meantime.
                if (sides.firstOrNull() !== now) return
                while (sides.first().number != item) { val old = sides.removeAt(0); voice.drop(old.number); old.end() }
                place = 0.0; isReady = true; isOver = false
                eye.mediaMetadata = MediaMetadata.EMPTY
                show()
                val after = sides.first()
                look(after)
                if (sides.firstOrNull() === after) listener?.arrived(this, after.disc)
                listener?.changed(this)
            }
            Voice.ENDED -> if (item == now.number) {
                time
                if (value != 0.0 || !advances) { wants = false; voice.play(false) }
                isOver = value == 0.0
                end(disc)
                listener?.changed(this)
            }
            Voice.BROKE -> {
                val side = sides.firstOrNull { it.number == item } ?: return
                time
                // When only the next one can't be played, this one still plays to its end, and somebody decides what comes instead.
                if (side === now) { isBroken = true; isReady = false }
                val cause = side.supply.problem
                listener?.broke(this, side.disc, IOException(problem(value.toInt(), cause), cause))
                listener?.changed(this)
            }
        }
    }
    private fun end(disc: Disc) { if (over !== disc) { over = disc; listener?.ended(this, disc) } }
    private fun look(side: Side) {
        val disc = side.disc
        if (disc.isReady) return
        disc.isReady = true
        disc.length = side.supply.length.takeIf { it > 0 }
        listener?.ready(this, disc)
        disc.cut?.let { if (sides.any { one -> one === side }) voice.cut(side.number, it) }
    }
}

/** What the engine says about the sound in a file. */
internal fun soundIn(file: File): SoundFacts? = About.of(file.path)?.let { about -> about.sound()?.let { SoundFacts.of(it).copy(bitrate = (it.bitrate * 1000.0).takeIf { bits -> bits > 0 }) } }

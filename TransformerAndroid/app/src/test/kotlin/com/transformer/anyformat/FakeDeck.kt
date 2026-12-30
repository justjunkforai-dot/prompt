package com.transformer.anyformat

import com.transformer.anyformat.music.Deck
import com.transformer.anyformat.music.Disc
import com.transformer.anyformat.music.SoundKind
import com.transformer.anyformat.music.Stage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestCoroutineScheduler

/** Plays without a sound, by the clock of the test. */
class FakeDeck(private val name: String, private val clock: TestCoroutineScheduler, private val scope: CoroutineScope) : Deck {
    override var listener: Deck.Listener? = null
    val discs = ArrayList<Disc>()
    /** What happened, in order. */
    val log = ArrayList<String>()
    /** Songs whose sound stops after so many seconds, by title. */
    val broken = HashMap<String, Double>()
    /** Real lengths, when they aren't what was announced. */
    val lengths = HashMap<String, Double>()
    /** Doesn't start when it's told to, so many times. */
    var refusals = 0
    /** How long a song takes to come. */
    var latency = 100L
    private var base = 0.0
    private var since = 0L
    private var isOn = false
    private var isWaiting = false
    private var due: Job? = null

    override val disc get() = discs.firstOrNull()
    override val status get() = if (!isOn || disc == null) Deck.Status.paused else if (isWaiting) Deck.Status.waiting else Deck.Status.playing
    override val time get() = if (status == Deck.Status.playing) base + (clock.currentTime - since) / 1000.0 * speed else base
    override var volume = 1f
    override var speed = 1f; set(value) { settle(); field = value; arm() }
    override var advances = false
    override val kind get() = SoundKind("Opus", 48000, 2, 0)
    override val screen get() = null

    private fun settle() { base = time; since = clock.currentTime }
    private fun length(disc: Disc) = lengths[disc.tune.title] ?: disc.tune.duration ?: 200.0
    private fun arm() {
        due?.cancel()
        val disc = disc ?: return
        if (status != Deck.Status.playing) return
        val end = disc.cut ?: length(disc)
        val stop = broken[disc.tune.title]?.takeIf { it < end }
        due = scope.launch {
            delay((((stop ?: end) - time) / speed * 1000).toLong().coerceAtLeast(0))
            settle()
            if (stop != null) { isOn = false; listener?.broke(this@FakeDeck, disc, java.io.IOException("The sound stopped coming.")) } else finish(disc)
        }
    }
    private fun finish(old: Disc) {
        due = null
        if (advances && discs.size > 1) {
            discs.removeAt(0)
            base = 0.0
            since = clock.currentTime
            log += "on to ${disc!!.tune.title}"
            listener?.ended(this, old)
            disc?.let { ready(it); listener?.arrived(this, it) }
            arm()
        } else { isOn = false; listener?.ended(this, old); listener?.changed(this) }
    }
    private fun ready(disc: Disc) { if (disc.isReady) return; disc.isReady = true; disc.length = length(disc); listener?.ready(this, disc) }

    override fun put(new: Disc, at: Double) {
        log += "put ${new.tune.title}" + if (at > 0) " at ${at.toInt()}" else ""
        discs.clear(); discs += new
        base = at; since = clock.currentTime; isWaiting = true
        due?.cancel()
        scope.launch {
            delay(latency)
            if (disc !== new) return@launch
            since = clock.currentTime; isWaiting = false
            ready(new); listener?.changed(this@FakeDeck); arm()
        }
    }
    override fun line(next: Disc) { log += "line ${next.tune.title}"; discs += next }
    override fun drop(old: Disc) { log += "drop ${old.tune.title}"; discs.remove(old) }
    override fun clear() { due?.cancel(); discs.clear(); isOn = false; base = 0.0; listener?.changed(this) }
    override fun step() { log += "step"; if (discs.size > 1) { discs.removeAt(0); base = 0.0; since = clock.currentTime; ready(disc!!); arm() } }
    override fun play() {
        if (isOn) return
        if (refusals > 0) { refusals--; listener?.changed(this); return }
        settle(); isOn = true; listener?.changed(this); arm()
    }
    override fun pause() { if (!isOn) return; settle(); isOn = false; due?.cancel(); listener?.changed(this) }
    override fun seek(to: Double) { log += "seek ${to.toInt()}"; base = to; since = clock.currentTime; listener?.sought(this); arm() }
    override fun release() = clear()
    /** Like a picture-in-picture window that's paused. */
    fun pauseFromOutside() = pause()
    override fun toString() = name
}

class FakeStage : Stage {
    override var listener: Stage.Listener? = null
    override var isWaiting = false
    var allows = true
    var isAwake = false
    override fun take() = allows
    override fun leave() {}
    override fun stayAwake(on: Boolean) { isAwake = on }
}

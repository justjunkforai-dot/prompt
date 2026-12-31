package com.transformer.anyformat.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Native
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What moves with a song, fifty times a second: four parts of its sound, and how loud it is. */
class Pulse(
    /** Bass, low middle, high middle and treble. A drum is a peak in here that fades quickly. */
    val bands: List<FloatArray>, val level: FloatArray,
    /** Nobody draws the shape of a mix that goes on for hours, so only its start was looked at. */
    val isWhole: Boolean = true,
) {
    /** The whole song in a few bars, from 0 to 1. */
    fun wave(count: Int): FloatArray {
        if (count <= 0) return FloatArray(0)
        if (!isWhole || level.isEmpty()) return FloatArray(count) { 0.3f }
        val step = level.size / count.toDouble()
        val bars = FloatArray(count) { bar ->
            val from = min(level.size - 1, (bar * step).toInt())
            val to = min(level.size, max(from + 1, ((bar + 1) * step).toInt()))
            var peak = 0f
            var sum = 0f
            for (n in from until to) { val value = level[n]; peak = max(peak, value); sum += value * value }
            sqrt(sum / (to - from)) * 0.65f + peak * 0.35f
        }
        // Today's songs are loud from start to end. What makes them different is stretched a little.
        val most = max(bars.max(), 0.01f)
        for (n in bars.indices) { val part = bars[n] / most; bars[n] = max(0.06f, part * (0.45f + 0.55f * part)) }
        return bars
    }

    companion object {
        const val RATE = 50.0
        /** Listens through a file, which takes a moment: not on the main thread. Null when there's nothing to hear in it. */
        fun read(path: String): Pulse? {
            val room = RATE.toInt() * 60 * 20
            val bytes = Native.pulse(path, room) ?: return null
            val count = bytes.size / 5
            if (count < 2) return null
            fun line(part: Int) = FloatArray(count) { (bytes[it * 5 + part].toInt() and 255) / 255f }
            return Pulse(List(4, ::line), line(4), isWhole = count < room)
        }
    }
}

/** The beat of what plays, for everything that moves with it. The sound itself is never touched: the file is listened to on the side. Main thread only. */
object Beat {
    data class Pace(val time: Double, val rate: Double)
    /** Of the song that plays. Null when it isn't known, like for songs that come straight from an address. */
    var pulse by mutableStateOf<Pulse?>(null); private set
    /** Goes up whenever something changes that can't be seen coming: another song, a jump, a pause, a new speed, or the end of what's known. */
    var turn by mutableIntStateOf(0); private set
    /** What the player says: which second is heard, and how fast it goes on (0: silence). Null while it doesn't know. */
    var ask: () -> Pace? = { Pace(0.0, 0.0) }
    var file: String? = null; private set

    /** At this moment of the clock, this second of the song was heard. */
    private var isAnchored = false
    private var moment = 0.0
    private var time = 0.0
    private var rate = 0.0
    /** The second at which it last turned. */
    private var made = 0.0
    private val known = ArrayDeque<Pair<String, Pulse?>>()
    private val studies = HashMap<String, Deferred<Pulse?>>()
    private var again: Job? = null
    private var isAway = false
    /** One song at a time, behind everything else. */
    private val ear by lazy { Executors.newSingleThreadExecutor { Thread(it, "ear").apply { priority = Thread.MIN_PRIORITY; isDaemon = true } }.asCoroutineDispatcher() }

    init {
        if (App.hasPhone) ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { if (isAway) comeBack() }
            override fun onStop(owner: LifecycleOwner) { isAway = true }
        })
    }

    private fun clock() = System.nanoTime() / 1e9
    private fun expected() = time + (clock() - moment) * rate

    /** Sound comes out right now, and it's known what's in it. */
    val isLive: Boolean get() = !position().isNaN()
    /** It never got a file to listen to. */
    val isDeaf: Boolean get() = file == null

    /** Which second is heard now. Not a number when nothing is, or nothing is known about it. */
    private fun position(): Double {
        val pulse = pulse
        if (!isAnchored || pulse == null) return Double.NaN
        val now = expected()
        return if (now < (pulse.level.size - 1) / Pulse.RATE) max(0.0, now) else Double.NaN
    }
    /** The same, and how fast it goes on, for what keeps time by itself. */
    val pace: Pace? get() = position().let { if (it.isNaN()) null else Pace(it, rate) }

    /** How strong a part of the sound is at this moment, from 0 to 1: band 0 is the bass, 3 the treble. Makes nothing new, so it can be asked in every frame while drawing. */
    fun strength(band: Int): Float {
        val now = position()
        val line = if (now.isNaN()) return 0f else pulse!!.bands.getOrNull(band) ?: return 0f
        val place = now * Pulse.RATE
        val n = min(line.size - 2, place.toInt())
        val part = (place - n).toFloat()
        return line[n] * (1 - part) + line[n + 1] * part
    }

    // MARK: What the player tells

    /** Another song starts, or the same one from elsewhere. Without a file nothing is known about it. */
    fun play(new: String?) {
        if (new == file && (new == null || pulse != null)) return
        // Where the song before was says nothing about this one.
        if (new != file) isAnchored = false
        file = new
        for (path in studies.keys.filter { it != new }) studies.remove(path)?.cancel()
        if (new == null) { if (pulse != null) { pulse = null; begin() }; return }
        val ready = known.firstOrNull { it.first == new }
        if (ready != null) { if (ready.second != null || pulse != null) { pulse = ready.second; begin() }; return }
        if (pulse != null) { pulse = null; begin() }
        if (isAway) return  // nobody would see it
        val study = study(new)
        App.scope.launch {
            val found = study.await()
            if (file != new || found == null || pulse != null) return@launch
            pulse = found
            begin()
            check()
        }
    }

    /** The next song, so that it's known when it starts. */
    fun prepare(next: String) { if (!isAway && known.none { it.first == next }) study(next) }

    private fun study(path: String): Deferred<Pulse?> {
        studies[path]?.let { if (!it.isCancelled) return it }
        return App.scope.async {
            // Whoever leafs through songs doesn't need all of them listened to.
            delay(200)
            // Once it has begun, what it finds is remembered in any case.
            val found = withContext(ear) { withContext(NonCancellable) { Pulse.read(path).also { withContext(Dispatchers.Main) { learn(path, it) } } } }
            studies.remove(path)
            found
        }.also { studies[path] = it }
    }
    private fun learn(path: String, found: Pulse?) {
        known.removeAll { it.first == path }
        known += path to found
        if (known.size > 8) known.removeFirst()
    }

    /** Looks where the song is, and tells when it isn't where it was expected. The player calls it now and then, and whenever something changes. */
    fun check() = check(0.06)

    private fun check(limit: Double) {
        val now = ask() ?: return
        if (now.rate <= 0) {
            again?.cancel()
            if (isAnchored) { isAnchored = false; begin() }
            return
        }
        if (isAnchored && rate == now.rate && abs(expected() - now.time) < limit) {
            // When nothing more is known about the sound, what moves with it lies down.
            val end = (pulse?.level?.size ?: 0) / Pulse.RATE
            if (made < end && now.time >= end) begin()
            return
        }
        isAnchored = true
        moment = clock()
        time = now.time
        rate = now.rate
        begin()
        // Right after a start the player doesn't know it exactly yet.
        if (limit <= 0.03) return
        again?.cancel()
        again = App.scope.launch { for (wait in longArrayOf(150, 350)) { delay(wait); check(0.025) } }
    }

    private fun begin() {
        if (isAnchored) made = expected()
        if (!isAway) turn++
    }

    private fun comeBack() {
        isAway = false
        file?.let { if (pulse == null) play(it) }
        check()
        turn++
    }
}

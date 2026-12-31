package com.transformer.anyformat.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.pc.Controller
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Music to feel. A PC doesn't move, but a game controller in the hands does: its heavy motor gets the drums, its light one the voice. Main thread only. */
object MusicHaptics {
    @Suppress("EnumEntryName") enum class Part(val title: String) { whole("Whole song"), beat("Drums and bass"), voice("Voice and melody") }

    private var works by mutableStateOf(Prefs.bool("haptics"))
    var isOn: Boolean
        get() = works
        set(value) { if (value == works) return; works = value; Prefs.set("haptics", value); refresh(anew = true) }
    private var kind by mutableStateOf(Part.entries.firstOrNull { it.name == Prefs.text("haptics-part") } ?: Part.whole)
    var part: Part
        get() = kind
        set(value) { kind = value; Prefs.set("haptics-part", value.name) }
    private var power by mutableDoubleStateOf(Prefs.double("haptics-strength", 0.85))
    var strength: Double
        get() = power
        set(value) { power = value; Prefs.set("haptics-strength", value) }
    private var late by mutableDoubleStateOf(Prefs.double("haptics-shift"))
    /** For those who feel it before they hear it, or after. In seconds. */
    var shift: Double
        get() = late
        set(value) { late = value; Prefs.set("haptics-shift", value) }
    /** Something is felt right now. */
    var isFelt by mutableStateOf(false); private set
    /** Whether there's a controller that can shake. */
    val isPossible: Boolean get() = Controller.isThere

    private var loop: Job? = null
    fun clock() = System.nanoTime() / 1e9
    fun touched() {}

    fun refresh(anew: Boolean = false) {
        val runs = works && isPossible && (Beat.pace ?: Beat.ask())?.let { it.rate > 0 } == true
        if (!runs) { loop?.cancel(); loop = null; if (isFelt) Controller.shake(0f, 0f); isFelt = false; return }
        if (loop?.isActive == true && !anew) return
        loop?.cancel()
        loop = App.scope.launch(Dispatchers.Main) { try { run() } finally { Controller.shake(0f, 0f); isFelt = false } }
    }

    /** Sixty times a second the motors get what's heard in that moment. */
    private suspend fun run() {
        var feeling: Feeling? = null
        var of: Pair<Pulse, Part>? = null
        while (true) {
            val pulse = Beat.pulse ?: own()
            val pace = Beat.pace ?: Beat.ask()
            if (pulse == null || pace == null || pace.rate <= 0) { if (isFelt) Controller.shake(0f, 0f); isFelt = false; delay(300); continue }
            if (of?.first !== pulse || of?.second != part) { of = pulse to part; feeling = Feeling(pulse, pulse.level.indices, part) }
            val time = pace.time + shift + LEAD
            val (low, high) = feeling!!.motors(time)
            Controller.shake((low * power).toFloat().coerceIn(0f, 1f), (high * power).toFloat().coerceIn(0f, 1f))
            isFelt = true
            delay(16)
        }
    }
    /** While nobody looks at the app the beat isn't followed, so it's read here. */
    private var read: Pair<String, Pulse?>? = null
    private suspend fun own(): Pulse? {
        val file = Beat.file ?: return null
        read?.let { if (it.first == file) return it.second }
        return kotlinx.coroutines.withContext(Dispatchers.Default) { Pulse.read(file) }.also { read = file to it }
    }

    /** Four seconds without music. */
    fun demonstrate() {
        if (isFelt || !isPossible) return
        App.scope.launch {
            val demo = Feeling(Feeling.demo, Feeling.demo.level.indices, part)
            val begin = clock()
            while (clock() - begin < 4) { val (low, high) = demo.motors(clock() - begin); Controller.shake((low * power).toFloat(), (high * power).toFloat()); delay(16) }
            Controller.shake(0f, 0f)
        }
    }
    /** Motors need a moment to get going. */
    private const val LEAD = 0.03
}

/** How strongly the two motors turn at a moment: hits die away quickly, dull ones on the heavy motor and sharp ones on the light one, and the hum lies under both. */
private fun Feeling.motors(time: Double): Pair<Double, Double> {
    var low = hum(time) * 0.55; var high = hum(time) * 0.35
    // The first hit that can still be felt.
    var from = hits.binarySearchBy(time - 0.16) { it.time }.let { if (it < 0) -it - 1 else it }
    while (from < hits.size && hits[from].time <= time) {
        val hit = hits[from++]
        val left = 1 - (time - hit.time) / (0.05 + 0.1 * (1 - hit.sharpness))
        if (left > 0) { low = maxOf(low, sqrt(left) * hit.strength * (1 - hit.sharpness * 0.8)); high = maxOf(high, sqrt(left) * hit.strength * (0.25 + 0.75 * hit.sharpness)) }
    }
    return low to high
}

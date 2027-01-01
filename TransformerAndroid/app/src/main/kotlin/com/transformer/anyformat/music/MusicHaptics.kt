package com.transformer.anyformat.music

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Prefs
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Music to feel. Every song whose file is on the phone can be felt, because its own sound says where the taps belong. Main thread only. */
object MusicHaptics {
    @Suppress("EnumEntryName") enum class Part(val title: String) { whole("Whole song"), beat("Drums and bass"), voice("Voice and melody") }
    /** A stretch of a song to be felt from a certain moment on, in seconds of [clock]. */
    class Order(val wave: Int, val pulse: Pulse, val range: IntRange, val part: Part, val strength: Float, val rate: Double, val moment: Double)

    private var works by mutableStateOf(Prefs.bool("haptics"))
    var isOn: Boolean
        get() = works
        set(value) { if (value == works) return; works = value; Prefs.set("haptics", value); if (value) skill = null; refresh(anew = true); WidgetFeed.soon() }
    private var kind by mutableStateOf(Part.entries.firstOrNull { it.name == Prefs.text("haptics-part") } ?: Part.whole)
    var part: Part
        get() = kind
        set(value) { kind = value; Prefs.set("haptics-part", value.name); refresh(anew = true) }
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

    /** For the tests, which have no motor: gets everything that would be felt. */
    internal var listener: ((Order) -> Unit)? = null

    private val vibrator: Vibrator? get() = when {
        !App.hasPhone -> null
        Build.VERSION.SDK_INT >= 31 -> App.context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else -> @Suppress("DEPRECATION") App.context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }
    /** Whether this phone has a motor. */
    val isPossible: Boolean get() = vibrator?.hasVibrator() == true

    private var loop: Job? = null
    private var wave = 0
    /** What the running stretch goes by. */
    private class Base(val moment: Double, val time: Double, val rate: Double, val file: String?)
    private var base: Base? = null
    /** Until when the motor has something to do. */
    private var busy = 0.0
    private var isWatching = false

    fun clock() = System.nanoTime() / 1e9

    // MARK: Taps in time

    /** Which second is heard. In the background nobody draws the beat, but it can still be felt. */
    private fun pace(): Beat.Pace? = (Beat.pace ?: Beat.ask())?.takeIf { it.rate > 0 }

    /** Starts again when what's felt isn't what's heard any more. The player calls it whenever something changes. */
    fun refresh(anew: Boolean = false) {
        val pace = if (works && (isPossible || listener != null)) pace() else null
        if (pace == null) return stop()
        val now = clock()
        val base = base
        if (!anew && loop?.isActive == true && base != null && base.rate == pace.rate && base.file == Beat.file && abs(base.time + (now - base.moment) * base.rate - pace.time) < 0.05) return
        watch()
        this.base = Base(now, pace.time, pace.rate, Beat.file)
        quiet()
        loop?.cancel()
        val mine = ++wave
        loop = App.scope.launch(Dispatchers.Main) { run(mine) }
    }
    private fun stop() {
        if (loop == null) return
        loop?.cancel()
        loop = null
        base = null
        wave++
        isFelt = false
        quiet()
    }
    private fun quiet() { if (busy > clock()) vibrator?.cancel(); busy = 0.0 }

    /** Another tap of this phone, like the one of a button, cuts off what's felt. This picks it up again. */
    fun touched() { if (isFelt && busy > clock()) { base = null; App.scope.launch { delay(60); if (isFelt) refresh(anew = true) } } }

    /** Hands over a few seconds at a time, a little ahead of the sound. */
    private suspend fun run(mine: Int) {
        var next = -1
        // Right after a start the player doesn't know exactly yet where it is, so the first stretch is short.
        var reach = 1100
        while (true) {
            val pulse = pulse()
            val now = pace() ?: return stop()
            val size = pulse?.level?.size ?: 0
            if (pulse == null || now.time * Pulse.RATE >= size - 2 || !isAllowed()) { isFelt = false; next = -1; delay(400); continue }
            isFelt = true
            val soon = ceil((now.time + LEAD * now.rate) * Pulse.RATE).toInt()
            // Behind or far ahead: something kept this from running, or the song jumped.
            if (next < soon || next > soon + 6 * Pulse.RATE * now.rate) next = soon
            if (next >= size - 2) { delay(200); continue }
            val part = part; val strength = strength.toFloat(); val rate = now.rate
            val range = next until min(size, next + (6 * Pulse.RATE * rate).toInt())
            val plan = Plan(Feeling(pulse, range, part), strength, rate, skill(), reach)
            reach = 3600
            /** When the first pulse of this stretch is heard. */
            fun start(): Double? = pace()?.let { clock() + (range.first / Pulse.RATE - it.time) / it.rate }
            var wait = (start() ?: return stop()) - clock() - 0.1 + min(shift, 0.0)
            if (wait > 0) delay((wait * 1000).toLong())
            val moment = (start() ?: return stop()) + shift
            val length = plan.length * rate / 1000 * Pulse.RATE
            val order = Order(mine, pulse, range.first until min(size, range.first + length.roundToInt()), part, strength, rate, moment)
            listener?.invoke(order)
            busy = moment + plan.length / 1000.0
            plan.effect((moment - LAG - clock()) * 1000)?.let(::shake)
            next = order.range.last + 1
            // The next one may only be handed over when this one is done, because it ends whatever still moves.
            wait = moment + plan.end / 1000.0 - clock()
            if (wait > 0) delay((wait * 1000).toLong() + 4)
        }
    }

    /** What the motor gets for one stretch. */
    private class Plan(feeling: Feeling, strength: Float, rate: Double, private val skill: Skill, reach: Int) {
        private val whole = (feeling.length / rate * 1000).toInt()
        private val taps = if (skill.isRich) Taps.crisp(feeling, strength, rate, skill) else if (skill.hasStrengths) emptyList() else Taps.pushes(feeling, strength, rate)
        private val line = if (!skill.isRich && skill.hasStrengths) Taps.waves(feeling, strength, rate) else null
        /** How far it goes, in milliseconds. */
        val length: Int = min(whole, if (line != null) calm(line, reach / 3 / Taps.BEAT, reach / Taps.BEAT) * Taps.BEAT else Taps.cut(taps, reach / 3, min(reach, whole)))
        private val mine = taps.filter { it.at < length }
        /** When the motor is done. */
        val end: Int = if (line != null) length else mine.lastOrNull()?.let { it.at + it.length } ?: max(0, length - 150)

        private fun calm(line: FloatArray, least: Int, most: Int): Int = if (line.size <= most) line.size else (least..most).minBy { line[it - 1] + line[it] - it * 0.0001f }

        /** [ahead] is how many milliseconds there are until the stretch starts. What should have been felt already is left out. */
        fun effect(ahead: Double): VibrationEffect? {
            if (line != null) {
                val late = max(0, -(ahead / Taps.BEAT).roundToInt())
                if (late >= length / Taps.BEAT) return null
                val (times, strengths) = Taps.packed(line, late, length / Taps.BEAT)
                if (strengths.all { it == 0 }) return null
                return if (ahead >= 1) VibrationEffect.createWaveform(longArrayOf(ahead.toLong()) + times, intArrayOf(0) + strengths, -1) else VibrationEffect.createWaveform(times, strengths, -1)
            }
            var at = -ahead
            val left = mine.filter { it.at >= at - 8 }
            if (left.isEmpty()) return null
            if (!skill.isRich || Build.VERSION.SDK_INT < 30) return VibrationEffect.createWaveform(LongArray(left.size * 2).also { all -> for ((n, tap) in left.withIndex()) { all[n * 2] = max(0.0, tap.at - at).toLong(); all[n * 2 + 1] = tap.length.toLong(); at = (tap.at + tap.length).toDouble() } }, -1)
            val composition = VibrationEffect.startComposition()
            for (tap in left) { val pause = max(0, (tap.at - at).roundToInt()); composition.addPrimitive(tap.primitive, tap.scale, pause); at += pause + tap.length }
            return composition.compose()
        }
    }

    private fun shake(effect: VibrationEffect) {
        val vibrator = vibrator ?: return
        if (Build.VERSION.SDK_INT >= 33) vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA))
        else @Suppress("DEPRECATION") vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
    }

    /** Plays a few bars without music. */
    fun demonstrate() {
        if (isFelt || !isPossible && listener == null) return
        val moment = clock() + 0.1
        listener?.invoke(Order(++wave, Feeling.demo, Feeling.demo.level.indices, part, strength.toFloat(), 1.0, moment))
        if (!isPossible) return
        busy = moment + 4
        Plan(Feeling(Feeling.demo, Feeling.demo.level.indices, part), strength.toFloat(), 1.0, skill(), Int.MAX_VALUE / 4).effect(100.0)?.let(::shake)
    }

    // MARK: What there is to feel it with

    private var skill: Skill? = null
    private fun skill(): Skill = skill ?: run {
        val vibrator = vibrator
        val kinds = intArrayOf(VibrationEffect.Composition.PRIMITIVE_CLICK, VibrationEffect.Composition.PRIMITIVE_TICK, VibrationEffect.Composition.PRIMITIVE_THUD, VibrationEffect.Composition.PRIMITIVE_LOW_TICK).let { if (Build.VERSION.SDK_INT >= 31) it else it.copyOf(2) }
        val lengths = HashMap<Int, Int>()
        if (vibrator != null && Build.VERSION.SDK_INT >= 30) {
            val long = if (Build.VERSION.SDK_INT >= 31) vibrator.getPrimitiveDurations(*kinds) else IntArray(kinds.size)
            for ((n, one) in kinds.withIndex()) if (vibrator.areAllPrimitivesSupported(one)) lengths[one] = long[n].takeIf { it > 0 } ?: 20
        }
        Skill(lengths, vibrator?.hasAmplitudeControl() == true)
    }.also { skill = it }

    /** Android doesn't let music shake the phone while it saves battery, and what plays on a television isn't felt in the hand. */
    private fun isAllowed(): Boolean {
        if (listener != null) return true
        if (App.context.getSystemService(PowerManager::class.java).isPowerSaveMode) return false
        val audio = App.context.getSystemService(AudioManager::class.java)
        val far = if (Build.VERSION.SDK_INT >= 33) audio.getAudioDevicesForAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()) else audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        return far.none { it.type in FAR }
    }
    private val FAR = setOf(AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_HDMI_EARC, AudioDeviceInfo.TYPE_REMOTE_SUBMIX, AudioDeviceInfo.TYPE_BUS)

    private fun watch() {
        if (isWatching || !App.hasPhone) return
        isWatching = true
        ContextCompat.registerReceiver(App.context, object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = refresh(anew = true) }, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** Of the song that plays. While the app isn't on the screen nobody else listens to it, so it's done here. */
    private var own: Pair<String, Pulse?>? = null
    private suspend fun pulse(): Pulse? {
        Beat.pulse?.let { own = null; return it }
        val file = Beat.file ?: return null
        own?.let { if (it.first == file) return it.second }
        if (!App.hasPhone || ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return null
        return withContext(Dispatchers.Default) { Pulse.read(file) }.also { own = file to it }
    }

    /** It takes this long to hand something over, in seconds. */
    private const val LEAD = 0.12
    /** The motor needs a moment to get going. */
    private const val LAG = 0.015
}

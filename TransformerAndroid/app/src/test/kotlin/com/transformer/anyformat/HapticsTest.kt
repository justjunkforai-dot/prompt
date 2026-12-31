package com.transformer.anyformat

import android.content.Context
import android.os.PowerManager
import android.os.VibrationEffect.Composition.PRIMITIVE_CLICK
import android.os.VibrationEffect.Composition.PRIMITIVE_LOW_TICK
import android.os.VibrationEffect.Composition.PRIMITIVE_THUD
import android.os.VibrationEffect.Composition.PRIMITIVE_TICK
import android.os.VibratorManager
import androidx.test.core.app.ApplicationProvider
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.Beat
import com.transformer.anyformat.music.Feeling
import com.transformer.anyformat.music.MusicHaptics
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Pulse
import com.transformer.anyformat.music.Skill
import com.transformer.anyformat.music.Tap
import com.transformer.anyformat.music.Taps
import com.transformer.anyformat.music.Tune
import java.io.File
import kotlin.math.abs
import kotlin.random.Random
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** That the right things are felt at the right time. How they feel, only a hand can tell. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = QuietApp::class)
class HapticsTest {
    private val rich = Skill(mapOf(PRIMITIVE_CLICK to 16, PRIMITIVE_TICK to 9, PRIMITIVE_THUD to 200, PRIMITIVE_LOW_TICK to 12), true)
    private val vibrator get() = ApplicationProvider.getApplicationContext<Context>().getSystemService(VibratorManager::class.java).defaultVibrator

    @After fun end() { MusicHaptics.listener = null; MusicHaptics.isOn = false; MusicHaptics.part = MusicHaptics.Part.whole; MusicHaptics.shift = 0.0; Player.speed = 1f; Player.reset(); idle(100) }

    @Test fun theDrumsAreFelt() {
        val (file, kicks) = drums(40.0, 14.0..18.0)
        val pulse = Pulse.read(file.path)!!
        val all = pulse.level.size
        for (part in MusicHaptics.Part.entries) {
            val thuds = ArrayList<Double>()
            var hits = 0
            // In pieces, like while it plays: nothing may be lost or doubled in between.
            for (start in 0 until all step 173) {
                val feeling = Feeling(pulse, start until minOf(all, start + 173), part)
                if (feeling.length <= 0) continue
                hits += feeling.hits.size
                feeling.hits.filter { it.sharpness < 0.3f && it.strength > 0.4f }.mapTo(thuds) { start / Pulse.RATE + it.time }
                assertTrue(feeling.hits.all { it.strength > 0 && it.strength <= 1 && it.sharpness in 0f..1f && it.time >= 0 && it.time < feeling.length })
                assertTrue(feeling.hum.all { it in 0f..1f })
                assertTrue(feeling.hum.size * Feeling.STEP > feeling.length - Feeling.STEP)
            }
            assertTrue("$part: $hits", hits > 20)
            if (part != MusicHaptics.Part.beat) continue
            val found = kicks.count { kick -> thuds.any { abs(it - kick) < 0.045 } }
            assertTrue("drums that can be felt: $found of ${kicks.size}", found >= kicks.size - 3)
            assertTrue("and nothing where there's no drum: ${thuds.size}", thuds.size <= kicks.size + 3)
            println("CHECKED music haptics: $found of ${kicks.size} drums felt, ${thuds.size} thuds, $hits taps")
        }
        val silence = Feeling(pulse, (14.4 * Pulse.RATE).toInt() until (17.8 * Pulse.RATE).toInt(), MusicHaptics.Part.whole)
        assertTrue(silence.hits.isEmpty() && silence.hum.max() < 0.02f)
        for (part in MusicHaptics.Part.entries) assertTrue(Feeling(Feeling.demo, Feeling.demo.level.indices, part).hits.size > 3)
        assertEquals(0.0, Feeling(pulse, all until all + 50, MusicHaptics.Part.whole).length, 0.0)
        assertTrue(Feeling(Pulse(emptyList(), FloatArray(0)), 0 until 50, MusicHaptics.Part.whole).hits.isEmpty())
    }

    @Test fun everyMotorGetsWhatItCanDo() {
        val pulse = Pulse.read(drums(20.0).first.path)!!
        for (part in MusicHaptics.Part.entries) for (rate in listOf(0.5, 1.0, 2.0)) {
            val feeling = Feeling(pulse, 50 until 350, part)
            for (skill in listOf(rich, Skill(mapOf(PRIMITIVE_CLICK to 60, PRIMITIVE_TICK to 40), true))) {
                val taps = Taps.crisp(feeling, 0.85f, rate, skill)
                assertTrue("one after the other", taps.zipWithNext().all { (a, b) -> a.at + a.length <= b.at })
                assertTrue(taps.all { it.scale > 0 && it.scale <= 1 && it.primitive in skill.lengths && it.at <= 6000 / rate })
                assertTrue("$part ${taps.size}", taps.size > 5)
            }
            val line = Taps.waves(feeling, 0.85f, rate)
            assertEquals(6000 / rate / Taps.BEAT, line.size.toDouble(), 1.5)
            assertTrue(line.all { it in 0f..1f })
            val (times, strengths) = Taps.packed(line)
            assertEquals(line.size * Taps.BEAT.toLong(), times.sum())
            assertTrue(strengths.all { it in 0..255 })
            val pushes = Taps.pushes(feeling, 0.85f, rate)
            assertTrue(pushes.all { it.length in 12..50 } && pushes.zipWithNext().all { (a, b) -> b.at - a.at - a.length >= 70 })
        }
        val beat = Taps.crisp(Feeling(pulse, 50 until 350, MusicHaptics.Part.beat), 1f, 1.0, rich)
        assertTrue("a thud where there's room for it", beat.count { it.primitive == PRIMITIVE_THUD } >= 8)
        val fast = Taps.crisp(Feeling(pulse, 50 until 350, MusicHaptics.Part.beat), 1f, 2.0, rich)
        assertTrue("a click where there isn't", fast.none { it.primitive == PRIMITIVE_THUD } && fast.count { it.primitive == PRIMITIVE_CLICK } >= 8)
        val weak = Taps.crisp(Feeling(pulse, 50 until 350, MusicHaptics.Part.whole), 0.3f, 1.0, rich)
        assertTrue(weak.maxOf { it.scale } <= 0.31f)
    }

    @Test fun cutInTheRightPlaces() {
        val random = Random(4)
        repeat(500) {
            val taps = ArrayList<Tap>()
            var at = random.nextInt(300)
            while (at < 6000) { val length = 8 + random.nextInt(30); taps += Tap(at, length, 1f, 1); at += length + random.nextInt(if (random.nextInt(12) == 0) 1500 else 260) }
            val cut = Taps.cut(taps, 1200, 3600)
            assertTrue("$cut", cut in 1..3600)
            assertTrue("never through a tap", taps.none { it.at < cut && it.at + it.length > cut })
            val mine = taps.filter { it.at < cut }
            assertTrue("no pause that's too long for the motor", mine.zipWithNext().all { (a, b) -> b.at - a.at - a.length <= Taps.PAUSE })
        }
        assertEquals(3600, Taps.cut(emptyList(), 1200, 3600))
    }

    @Test fun feltWhenItsHeard() {
        val orders = ArrayList<MusicHaptics.Order>()
        MusicHaptics.listener = { orders += it }
        Prefs.set("autoplay", false); Prefs.set("crossfade", null)
        MusicStore.replace(MusicStore.Contents())
        Player.reset()
        val deck = Player.makeDeck
        Player.makeDeck = { FakeDeck("", { System.nanoTime() / 1_000_000 }, App.scope) }
        Player.start()
        MusicHaptics.isOn = true; MusicHaptics.part = MusicHaptics.Part.beat
        val (made, kicks) = drums(60.0)
        val file = File(done { Paths.temporary() }, "follow.wav").apply { writeBytes(made.readBytes()) }
        assertFalse(MusicHaptics.isFelt)
        Player.play(listOf(Tune.file(file)))
        wait("it should be felt") { MusicHaptics.isFelt && orders.size > 1 }

        /** How far taps are from the drums that are heard at that moment. */
        fun error(): Double {
            val order = orders.last()
            val pace = Beat.ask() ?: return 9.0
            val taps = Feeling(order.pulse, order.range, order.part).hits.filter { it.sharpness < 0.3f && it.strength > 0.4f }
            if (taps.isEmpty() || pace.rate != order.rate) return 9.0
            return taps.map { tap -> val heard = pace.time + (order.moment + tap.time / order.rate - MusicHaptics.clock()) * pace.rate; kicks.minOf { abs(it - heard) } }.average()
        }
        fun inTime(what: String): Double { var best = 9.0; wait(what) { best = minOf(best, error()); best < 0.04 }; return best }
        val first = inTime("felt when it's heard")
        val wave = orders.last().wave
        wait("more should follow") { orders.count { it.wave == wave } > 3 }
        orders.filter { it.wave == wave }.zipWithNext { a, b -> assertEquals("one stretch follows the other", a.range.last + 1, b.range.first) }
        orders.clear()
        Player.seek(31.3)
        wait("a jump starts anew") { orders.isNotEmpty() && Player.now > 31.3 }
        val jump = inTime("also after a jump")
        assertTrue(orders.last().range.first > 31 * Pulse.RATE)
        orders.clear()
        Player.speed = 1.5f
        wait("faster") { orders.lastOrNull()?.rate == 1.5 }
        val fast = inTime("also when it's faster")
        Player.pause()
        wait("nothing is felt when nothing is heard") { !MusicHaptics.isFelt }
        val count = orders.size
        idle(2000)
        assertEquals(count, orders.size)
        Player.resume()
        wait("on it goes") { MusicHaptics.isFelt && orders.size > count }
        MusicHaptics.isOn = false
        assertFalse(MusicHaptics.isFelt)
        println("CHECKED music haptics with the player: ${(first * 1000).toInt()} ms off, ${(jump * 1000).toInt()} after a jump, ${(fast * 1000).toInt()} at one and a half times the speed")
        file.delete()
        Player.reset(); Player.makeDeck = deck
    }

    @Test fun theMotorMoves() {
        val motor = shadowOf(vibrator)
        motor.setHasVibrator(true)
        motor.setSupportedPrimitives(listOf(PRIMITIVE_CLICK, PRIMITIVE_TICK, PRIMITIVE_THUD, PRIMITIVE_LOW_TICK))
        Prefs.set("autoplay", false)
        Player.reset(); Player.start()
        MusicHaptics.isOn = true
        MusicHaptics.demonstrate()
        val taps = motor.primitiveSegmentsInPrimitiveEffects.orEmpty().ifEmpty { motor.primitiveEffects.orEmpty() }
        println("CHECKED what the motor got: ${taps.size} taps")
        assertTrue("${taps.size}", taps.size > 15)
        // Motors that can only do less get something else.
        MusicHaptics.isOn = false; motor.setSupportedPrimitives(emptyList()); idle(5000)
        MusicHaptics.isOn = true
        MusicHaptics.demonstrate()
        assertTrue("short pushes: ${motor.pattern?.size}", motor.pattern!!.size > 8 && motor.pattern!!.sum() in 2000..4200)
        MusicHaptics.isOn = false; motor.setHasAmplitudeControl(true); idle(5000)
        MusicHaptics.isOn = true
        MusicHaptics.demonstrate()
        assertTrue("waves: ${motor.pattern?.size}", motor.pattern!!.size > 40 && motor.pattern!!.sum() in 3900..4200)
        idle(5000)
        // Android doesn't allow it while the battery is saved.
        shadowOf(ApplicationProvider.getApplicationContext<Context>().getSystemService(PowerManager::class.java)).setIsPowerSaveMode(true)
        val file = File(done { Paths.temporary() }, "quiet.wav").apply { writeBytes(drums(30.0).first.readBytes()) }
        // Over and over: time goes by quickly in here, and on a busy computer the song would end before its beat is known.
        Player.repeats = Player.Repeat.one
        Player.play(listOf(Tune.file(file)))
        wait("it plays") { Beat.isLive && Player.now > 1 }
        idle(1000)
        assertFalse(MusicHaptics.isFelt)
        shadowOf(ApplicationProvider.getApplicationContext<Context>().getSystemService(PowerManager::class.java)).setIsPowerSaveMode(false)
        wait("then it's felt") { MusicHaptics.isFelt }
        file.delete()
    }

    @Test fun settingsAreKept() {
        MusicHaptics.isOn = true; MusicHaptics.part = MusicHaptics.Part.voice; MusicHaptics.strength = 0.6; MusicHaptics.shift = 0.12
        assertTrue(Prefs.bool("haptics"))
        assertEquals("voice", Prefs.text("haptics-part"))
        assertEquals(0.6, Prefs.double("haptics-strength"), 0.0); assertEquals(0.12, Prefs.double("haptics-shift"), 0.0)
        MusicHaptics.strength = 0.85
    }
}

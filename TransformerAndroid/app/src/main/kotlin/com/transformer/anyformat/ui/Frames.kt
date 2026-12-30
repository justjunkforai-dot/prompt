package com.transformer.anyformat.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Display
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.Player
import kotlin.math.roundToInt
import kotlinx.coroutines.withContext

/** The clock everything that moves goes by, and how fast the screen should go. Whoever moves something calls [Ticks] for as long as it does, and reads [time] where it draws: then only that place is drawn again, once for every picture. */
object Frames {
    /** The moment of the picture that's being made, in nanoseconds. */
    var time by mutableLongStateOf(0L); private set
    /** The same for what drifts by itself. When the battery matters more, it takes only some of the steps. */
    var slow by mutableLongStateOf(0L); private set
    /** Also while nobody touches anything. Otherwise slow movements take it slowly, which is easier on the battery. */
    var always by Prefs.flag("always-120", true)
    /** Shows the number on top of everything. */
    var isCounting by Prefs.flag("frame-meter")
    /** Pictures in the last second, while they're counted. */
    var rate by mutableIntStateOf(0); internal set
    /** The user has turned animations off: nothing big moves, things only fade. */
    var still by mutableStateOf(false)
    /** The battery saver is on: the light and the sensors rest. */
    var saves by mutableStateOf(false)

    /** The most this screen can show. */
    val most: Int get() = runCatching { (App.context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).supportedModes.maxOf { it.refreshRate }).roundToInt() }.getOrDefault(60)

    init { if (App.hasPhone) runCatching { watch(App.context) } }

    private fun watch(context: Context) {
        fun look() {
            still = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
            saves = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        }
        look()
        context.contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, object : ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(self: Boolean) = look() })
        ContextCompat.registerReceiver(context, object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = look() }, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    internal fun tick(now: Long) {
        time = now
        // A little less than two pictures of a 60 Hz screen, so that it never waits for a third.
        if (always && !saves && Player.isPlaying || now < slow || now - slow >= 31_000_000) slow = now
    }
}

/** Keeps the clock going while something moves. Any number of these cost no more than one, and all of them rest while the screen is off. */
@Composable fun Ticks(runs: Boolean) { if (runs) LaunchedEffect(Unit) { while (true) withFrameNanos(Frames::tick) } }

/** Asks for the screen's highest speed whenever this place is drawn again. */
fun Modifier.smooth(): Modifier = preferredFrameRate(FrameRateCategory.High)

/** For soft changes of light, which are fine for people who turned animations off. Compose would skip them. */
internal suspend fun <T> evenIfStill(block: suspend () -> T): T = withContext(Real) { block() }
private object Real : MotionDurationScale { override val scaleFactor = 1f }

/** How many pictures a second the screen really shows, for whoever wants to see it with their own eyes. */
@Composable fun FrameMeter(modifier: Modifier = Modifier) {
    if (!Frames.isCounting) return
    LaunchedEffect(Unit) {
        while (true) {
            val start = withFrameNanos { it }
            var count = 0
            var now = start
            while (now - start < 500_000_000) { now = withFrameNanos { it }; count++ }
            Frames.rate = minOf(Frames.most, (count * 1e9 / (now - start)).roundToInt())
        }
    }
    Text("${Frames.rate} FPS", modifier.testTag("frame-meter").background(Color.Black.copy(0.78f), CircleShape).padding(horizontal = 10.dp, vertical = 5.dp), style = Type.caption.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"), color = if (Frames.rate >= Frames.most - 6) Color.White else Color.Yellow)
}

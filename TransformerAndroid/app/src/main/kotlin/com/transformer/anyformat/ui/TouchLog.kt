package com.transformer.anyformat.ui

import android.os.Build
import android.util.Log
import androidx.compose.ui.geometry.Offset
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Wished
import com.transformer.anyformat.music.Player
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * What became of the last touches. When a button doesn't answer on somebody's phone, this tells why. It's only kept in memory, holds places and
 * times but nothing that's written on the screen, and leaves the phone only when its owner sends it.
 */
internal object TouchLog {
    /** With a mouse nobody asks. */
    val isUseful get() = true
    private class Touch(val start: Long, val at: Offset, val page: String) { var long = 0L; var far = 0f; var what = "" }
    private const val MOST = 120
    private val all = ArrayDeque<Touch>()
    private var now: Touch? = null
    private var isTaken = false
    /** The robots that walk through the app read there whether a button got what they sent. */
    private val tells = Wished.all.isNotEmpty()
    private fun tell(touch: Touch) { if (tells) Log.i("TransformerTouch", "${touch.what} at ${touch.at.x.roundToInt()},${touch.at.y.roundToInt()} on ${touch.page}, ${touch.long} ms, ${touch.far.roundToInt()} px") }

    fun down(time: Long, at: Offset, page: String) { now = Touch(time, at, page).also { if (all.size >= MOST) all.removeFirst(); all.addLast(it) }; isTaken = false }
    /** [taken]: something goes along with the finger, like a list. */
    fun move(at: Offset, taken: Boolean) { val touch = now ?: return; touch.far = max(touch.far, (at - touch.at).getDistance()); if (taken) isTaken = true }
    fun up(time: Long, taken: Boolean) { val touch = now ?: return; now = null; touch.long = time - touch.start; touch.what = if (isTaken) "moved something" else if (taken) "tap" else "nothing"; tell(touch) }
    /** The button had given up on it, and still got it. */
    fun saved() { val touch = now ?: all.lastOrNull() ?: return; touch.what = "tap, saved"; tell(touch) }
    fun lost() { now?.let { it.what = "taken away by Android"; tell(it) }; now = null }

    fun report(): String = buildString {
        val density = App.context.resources.displayMetrics.density
        fun dp(value: Float) = (value / density).roundToInt()
        val metrics = App.context.resources.displayMetrics
        appendLine("Transformer ${runCatching { App.context.packageManager.getPackageInfo(App.context.packageName, 0).versionName }.getOrNull()}, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
        appendLine("Screen ${dp(metrics.widthPixels.toFloat())} x ${dp(metrics.heightPixels.toFloat())} dp, ${Frames.most} Hz${if (Frames.saves) ", battery saver" else ""}${if (Frames.still) ", no animations" else ""}")
        appendLine("${all.size} touches: " + all.groupingBy { it.what }.eachCount().entries.sortedByDescending { it.value }.joinToString { "${it.value} ${it.key.ifEmpty { "unfinished" }}" })
        val last = all.lastOrNull()?.start ?: 0
        for (touch in all.reversed()) appendLine("-${"%.1f".format((last - touch.start) / 1000.0)} s  ${dp(touch.at.x)},${dp(touch.at.y)}  ${touch.long} ms, ${dp(touch.far)} dp  ${touch.page}  ${touch.what}")
    }
    /** Which screen it was, without saying what's on it. */
    fun page(): String = if (Player.isOpen) "player/${CardState.side}" else if (Library.tool != null) "tool" else if (Library.tab == Library.Tab.music) Library.music.lastOrNull()?.let { "music/" + it.javaClass.simpleName } ?: "music" else "files/${Library.path.size}"
}

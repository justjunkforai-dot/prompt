package com.transformer.anyformat.ui

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.transformer.anyformat.core.App
import com.transformer.anyformat.music.Player
import kotlin.math.roundToInt

/** How loud the phone plays. */
internal object Loud {
    private val audio: AudioManager? get() = App.context.getSystemService(AudioManager::class.java)
    var level by mutableFloatStateOf(0f); private set

    private fun look() {
        val audio = audio ?: return
        val most = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val now = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        // The phone knows only a few steps. While it's on the right one, the bar stays exactly where the finger left it.
        if ((level * most).roundToInt() != now) level = now / most.toFloat()
    }
    fun set(new: Float) {
        level = new.coerceIn(0f, 1f)
        val audio = audio ?: return
        val step = (level * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).roundToInt()
        // "Do not disturb" may forbid it.
        if (step != audio.getStreamVolume(AudioManager.STREAM_MUSIC)) runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0) }
    }
    /** Follows the keys on the side of the phone, for as long as somebody shows it. */
    @Composable fun Listens() {
        val context = LocalContext.current
        DisposableEffect(Unit) {
            look()
            val ear = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = look() }
            ContextCompat.registerReceiver(context, ear, IntentFilter("android.media.VOLUME_CHANGED_ACTION"), ContextCompat.RECEIVER_NOT_EXPORTED)
            onDispose { context.unregisterReceiver(ear) }
        }
    }
}

/** The system's own window for choosing where the music comes out. */
internal object Speakers {
    @SuppressLint("NewApi") fun open(context: Context) {
        val ways = listOf(
            { Build.VERSION.SDK_INT >= 34 && MediaRouter2.getInstance(context).showSystemOutputSwitcher() },
            { Build.VERSION.SDK_INT in 31..33 && true.also { context.sendBroadcast(Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG").setPackage("com.android.systemui").putExtra("package_name", context.packageName)) } },
            { Build.VERSION.SDK_INT in 29..30 && true.also { context.startActivity(Intent("com.android.settings.panel.action.MEDIA_OUTPUT").putExtra("com.android.settings.panel.extra.PACKAGE_NAME", context.packageName)) } },
            { true.also { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) } },
        )
        if (ways.none { way -> runCatching(way).getOrDefault(false) }) Player.say("This phone doesn't let apps choose a speaker.")
    }
}

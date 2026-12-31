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
import androidx.core.content.ContextCompat
import com.transformer.anyformat.core.App
import kotlin.math.roundToInt

/** What the phone says about its screen. */
internal object Screen {
    /** Pictures a second, at best. */
    val most: Int get() = runCatching { (App.context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).supportedModes.maxOf { it.refreshRate }).roundToInt() }.getOrDefault(60)

    /** Tells now and whenever it changes whether animations are turned off, and whether the battery is being saved. */
    fun watch(tell: (Boolean, Boolean) -> Unit) {
        val context = App.context
        fun look() {
            tell(Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f, context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true)
        }
        look()
        context.contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, object : ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(self: Boolean) = look() })
        ContextCompat.registerReceiver(context, object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = look() }, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
    }
}

package com.transformer.anyformat.ui

import android.view.HapticFeedbackConstants
import android.view.View
import java.lang.ref.WeakReference

/** Small taps under the finger. */
object Feel {
    private var view = WeakReference<View>(null)
    /** Set by the activity. */
    fun use(view: View) { this.view = WeakReference(view) }
    private fun give(what: Int) {
        view.get()?.performHapticFeedback(what)
        com.transformer.anyformat.music.MusicHaptics.touched()
    }
    fun tap() = give(HapticFeedbackConstants.CONTEXT_CLICK)
    fun land() = give(if (android.os.Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.GESTURE_END else HapticFeedbackConstants.CONTEXT_CLICK)
    fun tick() = give(if (android.os.Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.CLOCK_TICK)
    fun hold() = give(HapticFeedbackConstants.LONG_PRESS)
    fun success() = give(if (android.os.Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CONTEXT_CLICK)
    fun failure() = give(if (android.os.Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS)
}

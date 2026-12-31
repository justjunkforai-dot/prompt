package com.transformer.anyformat.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.setValue
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.Speaker
import com.transformer.anyformat.pc.Desk

/** How loud the app plays. It's its own volume: that of the PC belongs to all programs. */
internal object Loud {
    private var own by mutableDoubleStateOf(Prefs.double("volume", 1.0))
    /** What it was before it was silenced. */
    private var before = 0.7
    val level: Float get() = own.toFloat()
    val isSilent: Boolean get() = own <= 0.0
    init { hand() }
    fun set(new: Float) { own = new.coerceIn(0f, 1f).toDouble(); Prefs.set("volume", own); hand() }
    fun silence() { if (isSilent) set(before.toFloat()) else { before = own; set(0f) } }
    /** Ears hear in ratios: half of the bar should sound half as loud. */
    private fun hand() { Speaker.volume = (own * own).toFloat() }
    @Composable fun Listens() {}
}

/** Windows' own list of speakers and headphones. */
internal object Speakers { fun open(context: Context) = Desk.settings("sound") }

package com.transformer.anyformat.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.transformer.anyformat.core.Native
import com.transformer.anyformat.core.Prefs

/** What's set here takes effect at once on everything that plays, see [Sound]. */
object Equalizer {
    data class Preset(val name: String, val bands: List<Float>)
    val names = listOf("60", "150", "400", "1k", "2.4k", "6k", "10k", "15k")
    val presets: List<Preset> = listOf(
        preset("Flat", 0, 0, 0, 0, 0, 0, 0, 0),
        preset("Bass boost", 7, 5, 2, 0, 0, 0, 0, 0),
        preset("Deep bass", 9, 6, 1, -1, -1, 0, 1, 1),
        preset("Treble boost", 0, 0, 0, 0, 1, 3, 5, 6),
        preset("Vocals", -3, -2, 1, 4, 4, 2, 0, -1),
        preset("Rock", 5, 3, -1, -2, 0, 2, 4, 4),
        preset("Pop", -1, 1, 3, 4, 2, 0, -1, -1),
        preset("Hip-hop", 6, 5, 1, -1, 0, 1, 2, 3),
        preset("Electronic", 5, 4, 0, -2, 1, 2, 4, 5),
        preset("Acoustic", 3, 3, 1, 1, 2, 2, 3, 2),
        preset("Classical", 4, 3, 1, 0, -1, 0, 2, 3),
        preset("Late night", -4, -2, 1, 2, 2, 0, -2, -4),
    )
    private fun preset(name: String, vararg bands: Int) = Preset(name, bands.map { it.toFloat() })

    private var works by mutableStateOf(Prefs.bool("equalizer"))
    var isOn: Boolean
        get() = works
        set(value) { works = value; Prefs.set("equalizer", value); apply() }
    private var gains by mutableStateOf(Prefs.texts("equalizer-bands").mapNotNull { it.toFloatOrNull() }.takeIf { it.size == names.size } ?: presets[1].bands)
    /** In decibels. */
    var bands: List<Float>
        get() = gains
        set(value) { gains = value; Prefs.set("equalizer-bands", value.map { it.toDouble() }); apply() }

    private var singing by mutableStateOf(false)
    /** Karaoke: the singer steps back. Switched off, the voice fades back in by itself. */
    var sings: Boolean
        get() = singing
        set(value) { singing = value; Native.sing(if (value) voice else 1f) }
    private var rest by mutableStateOf(0.25f)
    /** How much is left of the singer then, from 0 to 1. */
    var voice: Float
        get() = rest
        set(value) { rest = value; if (singing) Native.sing(value) }

    val isNeeded: Boolean get() = isOn || sings
    val preset: String? get() = presets.firstOrNull { it.bands == bands }?.name

    init { apply() }
    /** Called when the app starts, so that the first song sounds as it should. */
    fun start() {}
    private fun apply() = Native.equalizer(gains.toFloatArray(), works)
}

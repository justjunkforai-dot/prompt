package com.transformer.anyformat.music

import kotlinx.serialization.Serializable

/** STUB (helper C), from Flow.swift. A value: every change makes a new one, or the class guards itself; the player keeps it. */
@Serializable class Flow {
    enum class Mood(val title: String) { balanced("Balanced"), familiar("Familiar"), new("New"), calm("Calm") }
    @Serializable data class Step(val tune: Tune, val worth: Double, val chosen: Boolean)
    data class Pick(val tune: Tune, val reason: String)
}

package com.transformer.anyformat.pc

/** What "back" does right now. */
object Back {
    class Step(val go: () -> Unit) { var isOn = true }
    val steps = ArrayList<Step>()
    /** False when there's nowhere to go back to. */
    fun go(): Boolean { steps.lastOrNull { it.isOn }?.let { it.go(); return true }; return false }
}

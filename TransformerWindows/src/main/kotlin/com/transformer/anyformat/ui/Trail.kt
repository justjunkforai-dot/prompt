package com.transformer.anyformat.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/** Where one has been, as in a browser: back and forward work between all pages, whichever list or link led there. */
object Trail {
    data class Spot(val tab: Library.Tab, val music: List<MusicRoute>, val path: List<File>)
    class Step(val id: Int, val spot: Spot)
    private val steps = ArrayList<Step>()
    private var at = -1
    private var count = 0
    var hasLess by mutableStateOf(false); private set
    var hasMore by mutableStateOf(false); private set

    val here get() = Spot(Library.tab, Library.music, Library.path)
    /** Which way the last change went. */
    var wasBack = false; private set
    /** Pages that can't be reached any more. */
    val gone = ArrayList<Int>()

    /** The step the app is at. Whoever draws the pages asks for it. */
    fun step(): Step {
        val spot = here
        steps.getOrNull(at)?.let { if (it.spot == spot) return it }
        if (steps.getOrNull(at - 1)?.spot == spot) { at--; wasBack = true }
        else if (steps.getOrNull(at + 1)?.spot == spot) { at++; wasBack = false }
        else {
            while (steps.size > at + 1) gone += steps.removeLast().id
            steps += Step(count++, spot); at = steps.lastIndex; wasBack = false
            if (steps.size > 60) { gone += steps.removeFirst().id; at-- }
        }
        return steps[at]
    }
    /** After the page was drawn: the buttons learn about it. */
    fun tell() { hasLess = at > 0; hasMore = at < steps.lastIndex }

    private fun go(step: Step) { Zoom.source = null; Library.tool = null; Library.tab = step.spot.tab; Library.music = step.spot.music; Library.path = step.spot.path }
    fun back() { if (Library.tool != null) Library.tool = null else steps.getOrNull(at - 1)?.let(::go) }
    fun forward() { steps.getOrNull(at + 1)?.let(::go) }
}

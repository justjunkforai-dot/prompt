package com.transformer.anyformat

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import java.lang.reflect.Method

/**
 * Asks Compose who would hear of a touch, for many places on everything that can be tapped, without touching anything. Something that nobody can see may lie on
 * top of a button and take what's meant for it: a robot that taps in the middle never notices, a person does.
 */
object Sweep {
    private fun Any.call(start: String, vararg with: Any?): Any? = method(start, with.size).invoke(this, *with)
    private val known = HashMap<Pair<Class<*>, String>, Method>()
    private fun Any.method(start: String, count: Int): Method = known.getOrPut(javaClass to "$start $count") {
        generateSequence<Class<*>>(javaClass) { it.superclass }.flatMap { (it.declaredMethods.toList() + it.interfaces.flatMap { all -> all.declaredMethods.toList() }).asSequence() }
            .filter { (it.name == start || it.name.startsWith("$start\$") || it.name.startsWith("$start-")) && it.parameterCount == count && !java.lang.reflect.Modifier.isStatic(it.modifiers) }.first().apply { isAccessible = true }
    }
    private val results = Class.forName("androidx.compose.ui.node.HitTestResult").getDeclaredConstructor().apply { isAccessible = true }

    private fun name(node: SemanticsNode): String = listOfNotNull(
        node.config.getOrNull(SemanticsProperties.TestTag), node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(), node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text },
    ).firstOrNull { it.isNotBlank() }?.take(50) ?: node.parent?.let { "in " + name(it) } ?: "?"

    class Lost(val button: String, val by: String, val place: Rect, val points: Int, val of: Int) { override fun toString() = "“$button” at ${place.left.toInt()},${place.top.toInt()} ${place.width.toInt()}x${place.height.toInt()}: $points of $of places go to $by" }

    /** Everything that can be tapped but doesn't hear of touches somewhere, in dp. */
    fun of(rule: ComposeTestRule): List<Lost> {
        val all = rule.onAllNodes(SemanticsMatcher("can be tapped") { SemanticsActions.OnClick in it.config && SemanticsProperties.Disabled !in it.config }).fetchSemanticsNodes(false)
        val density = rule.density.density
        return all.mapNotNull { node ->
            val place = node.boundsInRoot
            if (place.width < 12 * density || place.height < 12 * density) return@mapNotNull null
            val mine = node.layoutInfo
            val owner = generateSequence(node) { it.parent }.last().layoutInfo
            var bad = 0; val by = HashMap<String, Int>()
            val columns = 9; val rows = 5; val edge = 3 * density
            for (n in 0 until columns) for (m in 0 until rows) {
                val x = place.left + edge + (place.width - 2 * edge) * n / (columns - 1); val y = place.top + edge + (place.height - 2 * edge) * m / (rows - 1)
                val hits = results.newInstance()
                owner.call("hitTest", (x.toRawBits().toLong() shl 32) or (y.toRawBits().toLong() and 0xffffffffL), hits, 1, true)
                val who = (hits as List<*>).filterIsInstance<Modifier.Node>().mapNotNull { one -> runCatching { one.call("getNode")!!.call("getCoordinator")!!.call("getLayoutNode") }.getOrNull() }
                if (mine in who) continue
                bad++
                val top = who.lastOrNull()
                val over = top?.let { t -> all.firstOrNull { it.layoutInfo === t }?.let { "“${name(it)}”" } ?: describe(t, all, rule) } ?: "nobody"
                by[over] = (by[over] ?: 0) + 1
            }
            if (bad == 0) null else Lost(name(node), by.entries.sortedByDescending { it.value }.joinToString { "${it.key} (${it.value})" }, Rect(place.left / density, place.top / density, place.right / density, place.bottom / density), bad, columns * rows)
        }
    }
    /** Something without a name: what's listening there, and how big it is. */
    private fun describe(what: Any, all: List<SemanticsNode>, rule: ComposeTestRule): String {
        val kinds = runCatching { (what.call("getModifierInfo") as List<*>).map { it!!.call("getModifier")!!.javaClass.name.substringAfterLast('.') }.filter { "ointer" in it || "lick" in it || "hield" in it || "crollable" in it || "raggable" in it || "uter" in it || "ombined" in it } }.getOrDefault(emptyList())
        val u = rule.density.density
        val size = runCatching { "${((what.call("getWidth") as Int) / u).toInt()}x${((what.call("getHeight") as Int) / u).toInt()}" }.getOrDefault("?")
        return "something $size with $kinds"
    }
    var isOn = System.getProperty("sweep") != null
    val found = LinkedHashMap<String, Lost>()
    fun look(rule: ComposeTestRule, screen: String) {
        if (!isOn) return
        for (lost in runCatching { of(rule) }.getOrElse { println("SWEEP $screen didn't work: $it"); it.printStackTrace(); return }) if (found.put("${lost.button} ${lost.by.substringBefore(" (")}", lost) == null) println("SWEEP $screen: $lost")
        println("SWEEP $screen done")
    }
}

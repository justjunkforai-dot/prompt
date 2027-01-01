package com.transformer.anyformat.pc

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import java.lang.reflect.Method

/**
 * For the robot: asks Compose who'd hear of a click, for many places on everything that can be clicked. Something invisible may lie on top of a button and take
 * what's meant for it, and a robot that only clicks in the middle never notices.
 */
internal object Reach {
    private val known = HashMap<Pair<Class<*>, String>, Method>()
    private fun Any.call(start: String, vararg with: Any?): Any? = known.getOrPut(javaClass to "$start ${with.size}") {
        generateSequence<Class<*>>(javaClass) { it.superclass }.flatMap { (it.declaredMethods.toList() + it.interfaces.flatMap { all -> all.declaredMethods.toList() }).asSequence() }
            .first { (it.name == start || it.name.startsWith("$start\$") || it.name.startsWith("$start-")) && it.parameterCount == with.size && !java.lang.reflect.Modifier.isStatic(it.modifiers) }.apply { isAccessible = true }
    }.invoke(this, *with)
    private val results by lazy { Class.forName("androidx.compose.ui.node.HitTestResult").getDeclaredConstructor().apply { isAccessible = true } }

    private fun name(node: SemanticsNode): String = listOfNotNull(
        node.config.getOrNull(SemanticsProperties.TestTag), node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(), node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text },
    ).firstOrNull { it.isNotBlank() }?.take(50) ?: node.parent?.let { "in " + name(it) } ?: "?"

    fun lost(all: List<SemanticsNode>, u: Float): List<String> = all.filter { SemanticsActions.OnClick in it.config && SemanticsProperties.Disabled !in it.config }.mapNotNull { node ->
        val place = node.boundsInRoot
        if (place.width < 12 * u || place.height < 12 * u) return@mapNotNull null
        val owner = generateSequence(node) { it.parent }.last().layoutInfo
        var bad = 0; val by = HashMap<String, Int>(); val edge = 3 * u
        for (n in 0 until 9) for (m in 0 until 5) {
            val x = place.left + edge + (place.width - 2 * edge) * n / 8; val y = place.top + edge + (place.height - 2 * edge) * m / 4
            val hits = results.newInstance()
            // 2: a mouse
            owner.call("hitTest", (x.toRawBits().toLong() shl 32) or (y.toRawBits().toLong() and 0xffffffffL), hits, 2, true)
            val who = (hits as List<*>).filterIsInstance<Modifier.Node>().mapNotNull { one -> runCatching { one.call("getNode")!!.call("getCoordinator")!!.call("getLayoutNode") }.getOrNull() }
            if (node.layoutInfo in who) continue
            bad++
            val top = who.lastOrNull()
            val over = if (top == null) "nobody" else all.firstOrNull { it.layoutInfo === top }?.let { "“${name(it)}”" } ?: runCatching { "something ${((top.call("getWidth") as Int) / u).toInt()}x${((top.call("getHeight") as Int) / u).toInt()}" }.getOrDefault("something")
            by[over] = (by[over] ?: 0) + 1
        }
        if (bad < 5) null else "“${name(node)}” at ${(place.left / u).toInt()},${(place.top / u).toInt()} ${(place.width / u).toInt()}x${(place.height / u).toInt()}: $bad of 45 places go to ${by.entries.sortedByDescending { it.value }.joinToString { "${it.key} (${it.value})" }}"
    }
}

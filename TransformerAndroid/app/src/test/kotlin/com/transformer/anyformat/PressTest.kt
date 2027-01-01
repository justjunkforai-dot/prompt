package com.transformer.anyformat

import com.transformer.anyformat.ui.Zoom
import com.transformer.anyformat.ui.Stack
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.ui.GlassIcon
import com.transformer.anyformat.ui.Held
import com.transformer.anyformat.ui.IconTap
import com.transformer.anyformat.ui.Page
import com.transformer.anyformat.ui.TransformerTheme
import com.transformer.anyformat.ui.tap
import com.transformer.anyformat.ui.tapOrHold
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Buttons and real fingers. Robots come down in the middle and stay perfectly still, which is why they never found any of this. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [36], qualifiers = "w400dp-h800dp-420dpi")
class PressTest {
    @get:Rule val rule = createComposeRule()
    private val taps = HashMap<String, Int>()
    private fun hit(what: String) { taps[what] = (taps[what] ?: 0) + 1 }
    private fun got(what: String) = taps[what] ?: 0

    /** Comes down at [at] (in dp, on the whole screen), trembles, rolls by [roll] and lifts off. */
    private fun finger(at: Offset, roll: Offset = Offset.Zero, long: Int = 90) {
        rule.onRoot().performTouchInput {
            val u = density
            down(at * u)
            val steps = long / 9
            for (n in 1..steps) moveTo((at + roll * (n / steps.toFloat())) * u + Offset(sin(n * 1.7f), cos(n * 2.3f)) * 0.4f * u, 9)
            up()
        }
        rule.waitForIdle()
    }
    private fun show(content: @Composable () -> Unit) = rule.setContent { TransformerTheme(content) }
    /** 121 places on a square, so many dp wide, around a point. */
    private fun around(middle: Offset, side: Float, then: (Offset) -> Unit) { for (x in -5..5) for (y in -5..5) then(middle + Offset(x * side / 10, y * side / 10)) }

    /** What the buttons were made of before. */
    private fun Modifier.formerTap(onTap: () -> Unit) = composed {
        val source = remember { MutableInteractionSource() }
        val pressed by source.collectIsPressedAsState()
        graphicsLayer { scaleX = if (pressed) 0.86f else 1f; scaleY = scaleX }.clickable(source, null, onClick = onTap)
    }

    /** The reason for all of it: a button that shrinks away from under the finger forgets the tap. */
    @Test fun formerButtonsForgot() {
        rule.setContent { Box(Modifier.fillMaxSize()) { Box(Modifier.padding(100.dp).size(44.dp).formerTap { hit("a") }) } }
        around(Offset(122f, 122f), 42f) { finger(it) }
        println("CHECKED former buttons answered ${got("a")} of 121")
        assertTrue("${got("a")}", got("a") < 100)
    }
    @Test fun buttonsAnswerEverywhere() {
        show { Box(Modifier.fillMaxSize()) { IconTap(Icons.Rounded.Tune, "a", Modifier.padding(100.dp)) { hit("a") } } }
        around(Offset(122f, 122f), 42f) { finger(it) }
        assertEquals(121, got("a"))
        // And a little around it.
        around(Offset(122f, 122f), 52f) { finger(it) }
        assertEquals(242, got("a"))
        finger(Offset(122f, 160f)); assertEquals(242, got("a"))
    }

    /** The finger lifts off beside it. */
    @Test fun fingersRoll() {
        show { Box(Modifier.fillMaxSize()) { Box(Modifier.padding(100.dp).size(200.dp, 60.dp).tap { hit("a") }) } }
        for (way in listOf(Offset(0f, 14f), Offset(0f, 9f), Offset(5f, 12f))) finger(Offset(200f, 157f), way)
        finger(Offset(103f, 130f), Offset(-12f, 0f)); finger(Offset(200f, 102f), Offset(0f, -13f))
        assertEquals(5, got("a"))
        // That far away it's meant: whoever changes their mind slides off.
        finger(Offset(200f, 157f), Offset(0f, 40f)); assertEquals(5, got("a"))
    }

    @Test fun rowsInLists() {
        show {
            LazyColumn(Modifier.fillMaxSize()) {
                items(40) { n ->
                    Row(Modifier.testTag("row-$n").tap { hit("row") }.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("$n", Modifier.weight(1f))
                        IconTap(Icons.Rounded.MoreHoriz, "More $n") { hit("more") }
                    }
                }
            }
        }
        // Everywhere on the third row.
        for (y in 0..6) finger(Offset(120f, 122f + y * 56f / 6)); assertEquals(7, got("row"))
        for (y in 0..4) finger(Offset(380f, 136f + y * 7)); assertEquals(5, got("more")); assertEquals(7, got("row"))
        // Off the small button and onto the row: that's neither.
        finger(Offset(362f, 150f), Offset(-60f, 0f)); assertEquals(5, got("more")); assertEquals(7, got("row"))
        // The list goes along with the finger: that's no tap.
        finger(Offset(120f, 400f), Offset(0f, -40f), 180); rule.mainClock.advanceTimeBy(2000)
        assertEquals(7, got("row"))
        // A running list only stops.
        rule.mainClock.autoAdvance = false
        rule.onRoot().performTouchInput { down(Offset(300f, 1500f)); repeat(6) { moveBy(Offset(0f, -90f), 8) }; up() }
        rule.mainClock.advanceTimeBy(120)
        rule.onRoot().performTouchInput { down(Offset(300f, 700f)); repeat(5) { moveBy(Offset(0.3f, 0f), 9) }; up() }
        rule.mainClock.autoAdvance = true; rule.waitForIdle()
        assertEquals(7, got("row"))
        finger(Offset(120f, 300f)); assertEquals(8, got("row"))
    }

    /** Beside a button in the header lies the list, which used to take the touch. */
    @Test fun headersComeFirst() {
        val list = LazyListState()
        show { Page("Music", back = false, list = list, end = { GlassIcon(Icons.Rounded.Search, "Search") { hit("search") }; GlassIcon(Icons.Rounded.Tune, "Settings") { hit("settings") } }) {
            LazyColumn(Modifier.fillMaxSize(), list) { items(40) { Spacer(Modifier.tap { hit("row") }.fillMaxWidth().height(60.dp)) } }
        } }
        // 42 wide each, 10 between them, 14 from the edge.
        val settings = Offset(400f - 14 - 21, 28f); val search = settings - Offset(52f, 0f)
        around(settings, 50f) { finger(it) }; around(search, 50f) { finger(it) }
        assertEquals(mapOf("settings" to 121, "search" to 121), taps)
        finger(Offset(100f, 200f)); assertEquals(1, got("row"))
        // Nothing behind the upper half of the header can be tapped, but the list can be pushed from everywhere in it, from a button too.
        finger(Offset(100f, 18f)); assertEquals(1, got("row"))
        for (from in listOf(Offset(100f, 18f), Offset(100f, 46f), search)) {
            val before = list.firstVisibleItemIndex
            rule.onRoot().performTouchInput { down(from + Offset(0f, 300f)); repeat(20) { moveBy(Offset(0f, -14f)) }; advanceEventTime(300); up() }; rule.waitForIdle()
            val far = list.firstVisibleItemIndex; assertTrue("up from the page", far > before)
            rule.onRoot().performTouchInput { down(from); repeat(20) { moveBy(Offset(0f, 14f)) }; advanceEventTime(300); up() }; rule.waitForIdle()
            assertTrue("down from the header at $from", list.firstVisibleItemIndex < far)
        }
        assertEquals(mapOf("settings" to 121, "search" to 121, "row" to 1), taps)
    }

    /** Somebody has pushed the page up a little: half of the search field still looks out from under the header, and has to answer wherever it can be seen. */
    @Test fun halfHiddenButtonsAnswer() {
        val list = LazyListState()
        show { Page("Music", back = false, list = list, end = { GlassIcon(Icons.Rounded.Tune, "Settings") { hit("settings") } }) { pad ->
            LazyColumn(Modifier.fillMaxSize(), list, pad) { item { Box(Modifier.padding(horizontal = 20.dp).padding(bottom = 16.dp).tap { hit("field") }.fillMaxWidth().height(48.dp)) }; items(40) { Spacer(Modifier.fillMaxWidth().height(60.dp)) } }
        } }
        var sent = 0
        for (pushed in 0..56 step 4) {
            rule.runOnIdle { list.requestScrollToItem(0, (pushed * 2.625f).toInt()) }; rule.waitForIdle()
            val top = 60f - pushed
            for (y in 30..106 step 4) if (y > top + 1 && y < top + 47) for (x in listOf(30f, 90f, 200f, 320f)) { finger(Offset(x, y.toFloat())); sent++; assertEquals("pushed up by $pushed, at $x, $y", sent, got("field")) }
        }
        assertTrue("$sent", sent > 400); assertEquals(0, got("settings"))
        finger(Offset(365f, 40f)); assertEquals(1, got("settings")); assertEquals(sent, got("field"))
    }

    @Test fun holding() {
        val held = Held()
        show { Box(Modifier.fillMaxSize()) { Box(Modifier.padding(100.dp).size(120.dp).tapOrHold(held) { hit("a") }) } }
        finger(Offset(160f, 160f), long = 900); assertTrue(held.isOpen); assertEquals(0, got("a"))
        held.close(); finger(Offset(160f, 160f)); assertEquals(1, got("a"))
        // Held, and then away.
        finger(Offset(160f, 217f), Offset(0f, 10f), 900); assertEquals(1, got("a"))
    }
    @Test fun offIsOff() {
        show { Box(Modifier.fillMaxSize()) { Box(Modifier.padding(100.dp).size(60.dp).tap(false) { hit("a") }) } }
        finger(Offset(130f, 130f)); finger(Offset(130f, 158f), Offset(0f, 8f)); assertEquals(0, got("a"))
    }

    /** Back, and at once a tap on something below: it's meant for the page that comes, also where the other one still covers it. */
    @Test fun aTapRightAfterGoingBack() {
        val path = mutableStateOf(listOf("search"))
        rule.mainClock.autoAdvance = false
        rule.setContent { TransformerTheme {
            Stack(path.value, pop = { path.value = emptyList() }, root = { Box(Modifier.fillMaxSize()) { Box(Modifier.padding(top = 100.dp).fillMaxWidth().height(60.dp).tap { hit("below") }) } }) {
                Box(Modifier.fillMaxSize().background(Color.DarkGray)) { Box(Modifier.padding(top = 100.dp).fillMaxWidth().height(60.dp).tap { hit("leaving") }) }
            }
        } }
        rule.mainClock.advanceTimeBy(1000)
        val lost = ArrayList<String>()
        for (source in listOf(null, "cover")) for (x in listOf(40f, 200f, 360f)) for (wait in listOf(20L, 60L, 120L, 200L, 300L, 500L)) {
            Zoom.source = source
            rule.runOnUiThread { path.value = listOf("search") }; rule.mainClock.advanceTimeBy(1200)
            taps.clear()
            finger(Offset(x, 130f)); if (got("leaving") != 1) lost += "the page itself, $x"
            rule.runOnUiThread { path.value = emptyList() }; rule.mainClock.advanceTimeBy(wait)
            taps.clear()
            finger(Offset(x, 130f)); rule.mainClock.advanceTimeBy(900)
            if (got("leaving") > 0) lost += "the page that's going got it: $x dp, after $wait ms, $source"
            if (got("below") != 1) lost += "$x dp, after $wait ms, ${source ?: "slides"}"
        }
        Zoom.source = null
        assertEquals("", lost.joinToString(" | "))
    }
}

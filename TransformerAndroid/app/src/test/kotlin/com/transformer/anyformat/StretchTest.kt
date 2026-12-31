package com.transformer.anyformat

import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.ui.TransformerTheme
import com.transformer.anyformat.ui.tap
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A list whose stretch never settles, which happens on real phones: its buttons have to answer all the same. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [36])
class StretchTest {
    @get:Rule val rule = createComposeRule()

    private object Stuck : OverscrollFactory {
        override fun createOverscrollEffect() = object : OverscrollEffect {
            override fun applyToScroll(delta: Offset, source: NestedScrollSource, performScroll: (Offset) -> Offset) = performScroll(delta)
            override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) { performFling(velocity) }
            override val isInProgress get() = true
        }
        override fun equals(other: Any?) = other === this
        override fun hashCode() = 1
    }

    private fun taps(around: @Composable (@Composable () -> Unit) -> Unit): Int {
        var count = 0
        rule.setContent { CompositionLocalProvider(LocalOverscrollFactory provides Stuck) { around {
            LazyColumn { items(40) { n -> Text("$n", Modifier.testTag("row-$n").tap { count++ }.fillMaxWidth().height(60.dp)) } }
        } } }
        repeat(3) { rule.onNodeWithTag("row-2").performTouchInput { click() }; rule.waitForIdle() }
        return count
    }

    /** What Compose does by itself. When this changes, LightStretch isn't needed any more. */
    @Test fun composeSwallowsThem() = assertEquals(0, taps { it() })
    @Test fun oursAnswer() = assertEquals(3, taps { TransformerTheme(it) })
}

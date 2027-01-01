package com.transformer.anyformat.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class KeysTest {
    private val held = Repeats()
    private var now = 5_000_000_000L
    private fun down(key: Key, after: Int = 30): Boolean { now += after * 1_000_000L; return held.again(key, KeyEventType.KeyDown, now) }
    private fun up(key: Key) { now += 1_000_000; assertFalse(held.again(key, KeyEventType.KeyUp, now)) }

    @Test fun `a key that's held down counts once`() {
        assertFalse(down(Key.Spacebar)); assertTrue(down(Key.Spacebar, 500)); repeat(100) { assertTrue(down(Key.Spacebar)) }
        up(Key.Spacebar); assertFalse(down(Key.Spacebar), "pressed anew")
    }
    @Test fun `fast fingers aren't a held key`() {
        repeat(5) { assertFalse(down(Key.Spacebar, 40)); up(Key.Spacebar) }
        assertFalse(down(Key.S)); assertFalse(down(Key.M), "another key, while the first is still down"); up(Key.S); assertTrue(down(Key.M))
    }
    @Test fun `a key that was let go over another window works again`() { assertFalse(down(Key.Spacebar)); assertFalse(down(Key.Spacebar, 1500)) }
}

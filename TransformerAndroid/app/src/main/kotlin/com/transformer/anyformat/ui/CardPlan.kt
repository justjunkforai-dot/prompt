package com.transformer.anyformat.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.max
import kotlin.math.min

/** Where everything is in the big player, in dp. All of it follows from the size of the screen, so everything can move at once. [insets] are what belongs to the system: left, top, right, bottom. */
internal class CardPlan(val size: Size, val insets: Rect, val side: CardState.Side, /** The controls have stepped aside for the lyrics. */ val quiet: Boolean, nameHeight: Float) {
    val names: Rect
    val cover: Rect
    val stage: Rect
    val controls: Rect
    val lies = size.width > size.height * 1.05f

    init {
        val top = insets.top + 12
        val bottom = max(insets.bottom, 14f)
        val isCover = side == CardState.Side.cover
        if (lies) {
            // Lying down: the cover on the left, the rest on the right.
            val left = insets.left + 28
            val right = size.width - insets.right - 28
            // Wide screens don't need wide controls.
            val half = min((right - left - 36) / 2, 560f)
            val from = right - half - max(0f, (right - left - 36) / 2 - half) / 2
            val tall = nameHeight + 10 + CONTROLS
            val y = max(top - 6, (size.height - tall) / 2)
            val room = from - 36 - left
            val length = min(room, size.height - top - bottom - 16)
            stage = box(left, top + 10, room, size.height - top - 10)
            cover = if (isCover) box(left + (room - length) / 2, (size.height - length) / 2, length, length) else box(from, y, nameHeight, nameHeight)
            names = if (isCover) box(from, y, half, nameHeight) else box(from + nameHeight + 12, y, half - nameHeight - 12, nameHeight)
            controls = box(from, y + nameHeight + 10, half, CONTROLS)
        } else {
            val edge = max(if (size.width < 380) 22f else 28f, (size.width - 560) / 2)
            val wide = size.width - 2 * edge
            val low = size.height - bottom - CONTROLS
            if (isCover) {
                controls = box(edge, low, wide, CONTROLS)
                names = box(edge, low - nameHeight - 6, wide, nameHeight)
                stage = box(edge, top + 22, wide, max(80f, names.top - top - 22 - 22))
                val length = min(stage.width, stage.height)
                cover = box(stage.center.x - length / 2, stage.center.y - length / 2, length, length)
            } else {
                cover = box(edge, top + 18, SMALL, SMALL)
                names = box(edge + SMALL + 14, cover.center.y - nameHeight / 2, wide - SMALL - 14, nameHeight)
                val away = quiet && side == CardState.Side.lyrics
                stage = box(edge, cover.bottom + 10, wide, (if (away) size.height else low - 2) - cover.bottom - 10)
                controls = box(edge, if (away) size.height + 30 else low, wide, CONTROLS)
            }
        }
    }
    // The row with the big buttons: every space between them is the same.
    private val gap = (controls.width - TOGGLE - 2 * SKIP) / 4
    private val row = controls.top + 52 + 46
    val previous = Offset(controls.left + gap + SKIP / 2, row)
    val toggle = Offset(controls.center.x, row)
    val next = Offset(controls.right - gap - SKIP / 2, row)

    companion object {
        const val CONTROLS = 236f
        const val TOGGLE = 88f
        const val SKIP = 76f
        const val SMALL = 66f
        private fun box(x: Float, y: Float, wide: Float, high: Float) = Rect(x, y, x + wide, y + high)
    }
}

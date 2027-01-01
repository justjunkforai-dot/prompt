package com.transformer.anyformat.ui

import android.graphics.Paint
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope

private val pen = Paint().apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
private val filled = Path()

/** Draws along a path with a pen that's this [wide]. What it covers is worked out first and then filled like any other shape: not every graphics card can draw along curves by itself, and the one of an emulator even breaks down. */
internal fun DrawScope.along(path: Path, brush: Brush, light: Float, wide: Float, cap: StrokeCap = StrokeCap.Butt) {
    pen.strokeWidth = wide
    pen.strokeCap = if (cap == StrokeCap.Round) Paint.Cap.ROUND else Paint.Cap.BUTT
    filled.rewind()
    if (pen.getFillPath(path.asAndroidPath(), filled.asAndroidPath())) drawPath(filled, brush, light)
}

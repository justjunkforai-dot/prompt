package com.transformer.anyformat.ui

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke

/** Draws along a path with a pen that's this [wide]. */
internal fun DrawScope.along(path: Path, brush: Brush, light: Float, wide: Float, cap: StrokeCap = StrokeCap.Butt) = drawPath(path, brush, light, Stroke(wide, cap = cap, join = StrokeJoin.Round))

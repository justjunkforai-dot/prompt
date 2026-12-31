package com.transformer.anyformat.ui

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.nativeCanvas

/** The system's own canvas under the one of Compose. The app for Windows has another one here. */
internal val Canvas.plain: android.graphics.Canvas get() = nativeCanvas
/** A picture as a colour, at a certain place. */
internal fun printed(image: ImageBitmap, place: android.graphics.Matrix): Shader = ImageShader(image).also { it.setLocalMatrix(place) }

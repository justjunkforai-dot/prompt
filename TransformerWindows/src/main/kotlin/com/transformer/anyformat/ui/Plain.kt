package com.transformer.anyformat.ui

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.forCompose
import androidx.compose.ui.graphics.nativeCanvas

/** Skia's canvas under the one of Compose, in the clothes that the rest of the app knows. */
internal val Canvas.plain: android.graphics.Canvas get() = android.graphics.Canvas(nativeCanvas)
/** A picture as a colour, at a certain place. */
internal fun printed(image: ImageBitmap, place: android.graphics.Matrix): Shader =
    android.graphics.BitmapShader(image.asAndroidBitmap(), android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP).apply { setLocalMatrix(place) }.forCompose

@file:Suppress("unused")
package androidx.compose.ui.graphics

import android.graphics.Bitmap
import org.jetbrains.skia.Matrix33

/** Shares the pixels. It mustn't be copied for every frame, which is what happens as long as Skia thinks that they may change. */
fun Bitmap.asImageBitmap(): ImageBitmap = skia.apply { setImmutable() }.asComposeImageBitmap()
fun ImageBitmap.asAndroidBitmap(): Bitmap = Bitmap(asSkiaBitmap())
fun android.graphics.RenderEffect.asComposeRenderEffect(): RenderEffect = skia.asComposeRenderEffect()
fun ShaderBrush(shader: android.graphics.Shader): ShaderBrush = object : ShaderBrush() { override fun createShader(size: androidx.compose.ui.geometry.Size): Shader = shader.forCompose }
val android.graphics.Shader.forCompose: Shader get() = skia.asComposeShader()

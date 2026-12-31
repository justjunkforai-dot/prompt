package androidx.core.graphics

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path

fun createBitmap(width: Int, height: Int, config: Bitmap.Config = Bitmap.Config.ARGB_8888): Bitmap = Bitmap.createBitmap(width, height, config)
inline fun Canvas.withRotation(degrees: Float = 0f, pivotX: Float = 0f, pivotY: Float = 0f, block: Canvas.() -> Unit) { val n = save(); rotate(degrees, pivotX, pivotY); try { block() } finally { restoreToCount(n) } }
inline fun Canvas.withClip(path: Path, block: Canvas.() -> Unit) { val n = save(); clipPath(path); try { block() } finally { restoreToCount(n) } }
object PathParser { fun createPathFromPathData(data: String): Path = Path().apply { made.addPath(org.jetbrains.skia.Path.makeFromSVGString(data), org.jetbrains.skia.PathAddMode.APPEND) } }

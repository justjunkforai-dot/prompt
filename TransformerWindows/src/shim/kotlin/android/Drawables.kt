@file:Suppress("unused", "UNUSED_PARAMETER")
package android.graphics.drawable

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import org.jetbrains.skia.Codec

abstract class Drawable {
    interface Callback { fun invalidateDrawable(who: Drawable); fun scheduleDrawable(who: Drawable, what: Runnable, time: Long); fun unscheduleDrawable(who: Drawable, what: Runnable) }
    var callback: Callback? = null
    protected val box = RectF()
    fun setBounds(l: Int, t: Int, r: Int, b: Int) = box.set(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat())
    abstract val intrinsicWidth: Int
    abstract val intrinsicHeight: Int
    abstract fun draw(canvas: Canvas)
}

class BitmapDrawable(val bitmap: Bitmap) : Drawable() {
    override val intrinsicWidth get() = bitmap.width
    override val intrinsicHeight get() = bitmap.height
    override fun draw(canvas: Canvas) = canvas.drawBitmap(bitmap, null, box, Paint(Paint.FILTER_BITMAP_FLAG))
}

/** A GIF or another picture that moves. Every frame is drawn on top of the one before, as the format wants it. */
class AnimatedImageDrawable internal constructor(private val codec: Codec, private val size: ImageDecoder.Size) : Drawable() {
    override val intrinsicWidth get() = size.width
    override val intrinsicHeight get() = size.height
    private val about = codec.framesInfo
    private var n = 0
    private var now = ImageDecoder.frame(codec, 0)
    private var turns = 0
    private var due = 0L
    private val clock = javax.swing.Timer(10) { step() }.apply { isRepeats = false }
    fun start() { clock.initialDelay = wait(0); due = System.nanoTime() + wait(0) * 1_000_000L; clock.start() }
    fun stop() = clock.stop()
    /** Browsers don't believe in less than 20 ms either. */
    private fun wait(n: Int) = about[n].duration.let { if (it < 20) 100 else it }
    private fun step() {
        val next = (n + 1) % about.size
        if (next == 0) { turns++; if (codec.repetitionCount in 0 until turns) return }
        runCatching {
            val old = now
            // Skia works out what has to be there before; starting anew is the only case where nothing is.
            now = (if (next == n + 1) ImageDecoder.frameAfter(codec, next, about[next], about[n], old) else null) ?: ImageDecoder.frame(codec, next)
            // Java doesn't see how large they are. Thirty of them a second would fill the memory long before it cleans up.
            old.recycle()
        }
        n = next
        callback?.invalidateDrawable(this)
        due += wait(n) * 1_000_000L
        clock.initialDelay = ((due - System.nanoTime()) / 1_000_000).toInt().coerceAtLeast(1)
        clock.restart()
    }
    override fun draw(canvas: Canvas) = canvas.drawBitmap(now, null, box, Paint(Paint.FILTER_BITMAP_FLAG))
}

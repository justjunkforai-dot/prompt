@file:Suppress("unused")
package android.media

import android.graphics.Bitmap
import com.transformer.anyformat.pc.Tags
import java.io.IOException

/** What's written in a media file, and a picture out of it. FFmpeg answers. */
class MediaMetadataRetriever {
    private var path = ""
    fun setDataSource(path: String) { if (!java.io.File(path).isFile) throw IllegalArgumentException(path); this.path = path }
    val embeddedPicture: ByteArray? get() = Tags.cover(path)
    /** [time] is in millionths of a second. */
    fun getScaledFrameAtTime(time: Long, way: Int, width: Int, height: Int): Bitmap? = Tags.frame(path, time / 1e6, width, height)
    fun release() {}
    companion object { const val OPTION_CLOSEST_SYNC = 2 }
}

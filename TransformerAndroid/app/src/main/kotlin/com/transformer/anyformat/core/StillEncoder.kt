package com.transformer.anyformat.core

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import java.io.File
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

/** HEIC and AVIF, with the video encoder of the phone. A picture is cut into tiles of 512 × 512, which the encoder takes for a film in which every frame stands alone. */
internal object StillEncoder {
    private const val TILE = 512
    private fun mime(ext: String) = if (ext == "avif") "video/av01" else "video/hevc"
    private fun format(ext: String, quality: Int) = MediaFormat.createVideoFormat(mime(ext), TILE, TILE).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        setInteger(MediaFormat.KEY_FRAME_RATE, 30)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 0)
        setInteger(MediaFormat.KEY_BIT_RATE, TILE * TILE * 12 * 30 / 8 * quality / 100)
        setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_FULL)
        setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT601_PAL)
        setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
    }

    /** Whether this phone writes such pictures and can open them again. */
    fun can(ext: String): Boolean = App.hasPhone && Build.VERSION.SDK_INT >= (if (ext == "avif") 34 else 28) && runCatching { encoder(ext) != null }.getOrDefault(false)
    private fun encoder(ext: String): String? = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { info ->
        info.isEncoder && info.supportedTypes.any { it.equals(mime(ext), true) } && info.getCapabilitiesForType(mime(ext)).let { it.videoCapabilities?.isSizeSupported(TILE, TILE) == true && MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible in it.colorFormats }
    }?.name

    suspend fun write(bitmap: Bitmap, target: File, ext: String, quality: Int) {
        val failure = AppError("This phone couldn't save this picture as .$ext.")
        val codec = try { MediaCodec.createByCodecName(encoder(ext) ?: throw failure) } catch (e: java.io.IOException) { throw failure }
        val muxer = MediaMuxer(target.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_HEIF)
        try {
            codec.configure(format(ext, quality), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val columns = (bitmap.width + TILE - 1) / TILE
            val rows = (bitmap.height + TILE - 1) / TILE
            val count = columns * rows
            val pixels = IntArray(TILE * TILE)
            val info = MediaCodec.BufferInfo()
            var sent = 0
            var written = 0
            var track = -1
            val deadline = System.nanoTime() + 20_000_000_000 + count * 500_000_000L
            while (written < count) {
                coroutineContext.ensureActive()
                if (System.nanoTime() > deadline) throw failure
                if (sent <= count) {
                    val n = codec.dequeueInputBuffer(0)
                    if (n >= 0 && sent == count) { codec.queueInputBuffer(n, 0, 0, sent * 33333L, MediaCodec.BUFFER_FLAG_END_OF_STREAM); sent++ }
                    else if (n >= 0) {
                        read(bitmap, sent % columns * TILE, sent / columns * TILE, pixels)
                        fill(codec.getInputImage(n) ?: throw failure, pixels)
                        codec.queueInputBuffer(n, 0, TILE * TILE * 3 / 2, sent * 33333L, 0)
                        sent++
                    }
                }
                val n = codec.dequeueOutputBuffer(info, 10_000)
                if (n == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.outputFormat.apply {
                        setString(MediaFormat.KEY_MIME, if (ext == "avif") "image/avif" else MediaFormat.MIMETYPE_IMAGE_ANDROID_HEIC)
                        setInteger(MediaFormat.KEY_WIDTH, bitmap.width); setInteger(MediaFormat.KEY_HEIGHT, bitmap.height)
                        setInteger(MediaFormat.KEY_TILE_WIDTH, TILE); setInteger(MediaFormat.KEY_TILE_HEIGHT, TILE)
                        setInteger(MediaFormat.KEY_GRID_ROWS, rows); setInteger(MediaFormat.KEY_GRID_COLUMNS, columns)
                        setInteger(MediaFormat.KEY_IS_DEFAULT, 1)
                    })
                    muxer.start()
                } else if (n >= 0) {
                    val data: ByteBuffer = codec.getOutputBuffer(n) ?: throw failure
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                        if (track < 0) throw failure
                        info.set(info.offset, info.size, written * 33333L, info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv())
                        muxer.writeSampleData(track, data, info)
                        written++
                    }
                    codec.releaseOutputBuffer(n, false)
                }
            }
            muxer.stop()
        } catch (_: IllegalStateException) { throw failure } catch (_: IllegalArgumentException) { throw failure } finally { runCatching { codec.release() }; runCatching { muxer.release() } }
        // Encoders promise a lot, so better look.
        if (Images.decode(target)?.let { it.width == bitmap.width && it.height == bitmap.height } != true) { target.delete(); throw failure }
    }

    /** Beyond the edge the last pixels go on, which leaves no dark line there. */
    private fun read(bitmap: Bitmap, x: Int, y: Int, out: IntArray) {
        val w = minOf(TILE, bitmap.width - x)
        val h = minOf(TILE, bitmap.height - y)
        bitmap.getPixels(out, 0, TILE, x, y, w, h)
        if (w < TILE) for (r in 0 until h) out.fill(out[r * TILE + w - 1], r * TILE + w, (r + 1) * TILE)
        for (r in h until TILE) out.copyInto(out, r * TILE, (h - 1) * TILE, h * TILE)
    }

    private fun fill(image: android.media.Image, pixels: IntArray) {
        val (y, u, v) = image.planes
        for (r in 0 until TILE) for (c in 0 until TILE) { val p = pixels[r * TILE + c]; y.buffer.put(r * y.rowStride + c * y.pixelStride, ((77 * (p shr 16 and 255) + 150 * (p shr 8 and 255) + 29 * (p and 255) + 128) shr 8).toByte()) }
        for (r in 0 until TILE / 2) for (c in 0 until TILE / 2) {
            var red = 0; var green = 0; var blue = 0
            for (i in 0..3) { val p = pixels[(r * 2 + (i shr 1)) * TILE + c * 2 + (i and 1)]; red += p shr 16 and 255; green += p shr 8 and 255; blue += p and 255 }
            u.buffer.put(r * u.rowStride + c * u.pixelStride, ((-43 * red - 85 * green + 128 * blue + 512) / 1024 + 128).coerceIn(0, 255).toByte())
            v.buffer.put(r * v.rowStride + c * v.pixelStride, ((128 * red - 107 * green - 21 * blue + 512) / 1024 + 128).coerceIn(0, 255).toByte())
        }
    }
}

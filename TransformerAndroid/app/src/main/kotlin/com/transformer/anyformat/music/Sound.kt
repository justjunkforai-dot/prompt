package com.transformer.anyformat.music

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import com.transformer.anyformat.core.Native
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** The equalizer and the singer who steps back, see native/equalizer.c and sing.c. While both are off, every byte goes through as it is. */
@UnstableApi class Sound : BaseAudioProcessor() {
    private var sound = 0L
    private var made: AudioFormat? = null
    /** Whole numbers are worked on as floats in here. */
    private var room: ByteBuffer = AudioProcessor.EMPTY_BUFFER

    override fun onConfigure(input: AudioFormat): AudioFormat {
        if (input.encoding != C.ENCODING_PCM_16BIT && input.encoding != C.ENCODING_PCM_FLOAT || input.channelCount > 8) throw AudioProcessor.UnhandledAudioFormatException(input)
        return input
    }
    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        val format = inputAudioFormat
        // The next song goes on with the same one when it's of the same kind, so there's nothing to hear in between.
        if (made?.let { it.sampleRate == format.sampleRate && it.channelCount == format.channelCount } == true) return
        free()
        sound = Native.soundNew(format.sampleRate, format.channelCount)
        made = format
    }
    override fun onReset() { free(); room = AudioProcessor.EMPTY_BUFFER }
    private fun free() { if (sound != 0L) Native.soundFree(sound); sound = 0; made = null }

    /** Whether it has anything to do right now. It can change between any two buffers. */
    val isWanted: Boolean get() = sound != 0L && Native.soundActive(sound)

    override fun queueInput(input: ByteBuffer) {
        val size = input.remaining()
        if (size == 0) return
        val output = replaceOutputBuffer(size)
        if (!isWanted) { output.put(input); output.flip(); return }
        val channels = inputAudioFormat.channelCount
        if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) {
            output.put(input)
            output.flip()
            Native.soundRun(sound, output, 0, size / 4 / channels)
        } else {
            val count = size / 2
            if (room.capacity() < count * 4) room = ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder())
            val start = input.position()
            for (n in 0 until count) room.putFloat(n * 4, input.getShort(start + n * 2) / 32768f)
            Native.soundRun(sound, room, 0, count / channels)
            for (n in 0 until count) output.putShort((room.getFloat(n * 4) * 32768f).roundToInt().coerceIn(-32768, 32767).toShort())
            input.position(input.limit())
            output.flip()
        }
    }
}

/**
 * Puts [Sound] in front of the speaker. Media3's own place for this only takes whole numbers of sixteen bits; here it also works on the finer sound that good
 * decoders hand out. Switching it on takes effect with the next buffer, without a gap.
 */
@UnstableApi class SoundSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    private val sound = Sound()
    private var isOurs = false
    /** What's on its way: a buffer from the decoder and what became of it. The speaker wants to see the same one until it has taken all of it. */
    private var taken: ByteBuffer? = null
    private var made: ByteBuffer? = null

    override fun configure(config: AudioSink.AudioSinkConfig) {
        super.configure(config)
        val format = config.format
        forget()
        isOurs = format.sampleMimeType == MimeTypes.AUDIO_RAW && (format.pcmEncoding == C.ENCODING_PCM_16BIT || format.pcmEncoding == C.ENCODING_PCM_FLOAT) && format.channelCount in 1..8
        if (isOurs) { sound.configure(AudioFormat(format)); sound.flush(AudioProcessor.StreamMetadata.DEFAULT) }
    }
    override fun handleBuffer(buffer: ByteBuffer, time: Long, units: Int): Boolean {
        if (buffer !== taken) {
            taken = buffer
            made = if (isOurs && sound.isWanted) { sound.queueInput(buffer.duplicate().order(buffer.order())); sound.output } else null
        }
        val done = super.handleBuffer(made ?: buffer, time, units)
        if (done) { if (made != null) buffer.position(buffer.limit()); forget() }
        return done
    }
    private fun forget() { taken = null; made = null }
    override fun flush() { super.flush(); forget() }
    override fun reset() { super.reset(); forget(); sound.reset(); isOurs = false }
    override fun release() { super.release(); forget(); sound.reset(); isOurs = false }
}

/** Decoders and a speaker for the player: floats all the way where the phone can, with [Sound] in between. */
@UnstableApi class Renderers(context: Context) : DefaultRenderersFactory(context) {
    init {
        setEnableAudioFloatOutput(true)
        // With floats, the speed is up to the speaker's side.
        setEnableAudioOutputPlaybackParameters(true)
        setEnableDecoderFallback(true)
    }
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParameters: Boolean): AudioSink? =
        super.buildAudioSink(context, enableFloatOutput, enableAudioOutputPlaybackParameters)?.let(::SoundSink)
}

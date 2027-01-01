package com.transformer.anyformat.music

import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.PlayerMessage
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.AppError
import java.io.File
import java.io.IOException

/** The real one. */
class ExoDeck : Deck, androidx.media3.common.Player.Listener {
    private val exo = ExoPlayer.Builder(App.context, Renderers(App.context)).setLooper(Looper.getMainLooper()).setLoadControl(Room()).setWakeMode(C.WAKE_MODE_NETWORK).setSeekParameters(SeekParameters.EXACT)
        // Two of these can play at the same time, so who may be heard is settled in Focus and not in here.
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), false).build()
    private val discs = ArrayList<Disc>()
    private var cutting: PlayerMessage? = null
    /** The engine says in two ways that a song is over, sometimes both, one right after the other. Who listens may go back to the start in between,
     *  so a song counts as over until there's sound again. */
    private var over: Disc? = null

    override var listener: Deck.Listener? = null
    override val screen get() = exo
    override val disc get() = discs.getOrNull(exo.currentMediaItemIndex)
    override val time get() = exo.currentPosition / 1000.0
    override val status get() = when {
        !exo.playWhenReady || exo.playbackState == androidx.media3.common.Player.STATE_ENDED || exo.playbackState == androidx.media3.common.Player.STATE_IDLE || exo.playbackSuppressionReason != 0 -> Deck.Status.paused
        exo.playbackState == androidx.media3.common.Player.STATE_BUFFERING -> Deck.Status.waiting
        else -> Deck.Status.playing
    }
    override var volume get() = exo.volume; set(value) { exo.volume = value }
    override var speed get() = exo.playbackParameters.speed; set(value) { if (value != speed) exo.playbackParameters = PlaybackParameters(value) }
    override var advances get() = !exo.pauseAtEndOfMediaItems; set(value) { exo.pauseAtEndOfMediaItems = !value }
    override val kind get() = exo.audioFormat?.let { SoundKind(name(it.sampleMimeType, it.codecs), it.sampleRate, it.channelCount, maxOf(it.bitrate, 0) / 1000) }

    init { exo.addListener(this); exo.pauseAtEndOfMediaItems = true }

    override fun put(new: Disc, at: Double) {
        discs.clear()
        discs += new
        cutting?.cancel(); cutting = null
        over = null
        // Pictures only cost time and battery when nobody looks at them.
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !new.shows).build()
        exo.setMediaSource(source(new), if (at > 0) (at * 1000).toLong() else C.TIME_UNSET)
        exo.prepare()
    }
    override fun line(next: Disc) { discs += next; exo.addMediaSource(source(next)) }
    override fun drop(old: Disc) { val place = discs.indexOf(old); if (place >= 0) { discs.removeAt(place); exo.removeMediaItem(place) } }
    override fun clear() { discs.clear(); cutting?.cancel(); cutting = null; over = null; exo.playWhenReady = false; exo.clearMediaItems(); exo.stop() }
    override fun step() { if (exo.hasNextMediaItem()) { exo.seekToNextMediaItem(); dropOld() } }
    override fun play() {
        if (exo.playbackState == androidx.media3.common.Player.STATE_IDLE && discs.isNotEmpty()) exo.prepare()
        exo.playWhenReady = true
    }
    override fun pause() { exo.playWhenReady = false }
    override fun seek(to: Double) { exo.seekTo((to * 1000).toLong()) }
    override fun release() { exo.release(); discs.clear() }

    private fun dropOld() { while (exo.currentMediaItemIndex > 0) { discs.removeAt(0); exo.removeMediaItem(0) } }

    // MARK: What it reports

    override fun onPlaybackStateChanged(state: Int) {
        val disc = disc ?: return
        if (state == androidx.media3.common.Player.STATE_READY) { over = null; look(disc) }
        if (state == androidx.media3.common.Player.STATE_ENDED) end(disc)
        listener?.changed(this)
    }
    private fun end(disc: Disc) { if (over !== disc) { over = disc; listener?.ended(this, disc) } }
    private fun look(disc: Disc) {
        if (disc.isReady) return
        disc.isReady = true
        disc.length = exo.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.div(1000.0)
        listener?.ready(this, disc)
        disc.cut?.let { end -> cutting = exo.createMessage { _, _ -> if (this.disc === disc) cut(disc) }.setPosition((end * 1000).toLong()).setLooper(Looper.getMainLooper()).setDeleteAfterDelivery(false).send() }
    }
    /** The rest of this file is only silence, each time it gets there. */
    private fun cut(disc: Disc) {
        if (advances && exo.hasNextMediaItem()) { listener?.ended(this, disc); step(); this.disc?.let { look(it); listener?.arrived(this, it) } } else { exo.playWhenReady = false; end(disc) }
    }
    override fun onPlayWhenReadyChanged(on: Boolean, reason: Int) {
        if (reason == androidx.media3.common.Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) disc?.let(::end)
        listener?.changed(this)
    }
    override fun onPlaybackSuppressionReasonChanged(reason: Int) { listener?.changed(this) }
    override fun onPositionDiscontinuity(old: androidx.media3.common.Player.PositionInfo, new: androidx.media3.common.Player.PositionInfo, reason: Int) {
        if (reason == androidx.media3.common.Player.DISCONTINUITY_REASON_SEEK) listener?.sought(this)
        if (reason != androidx.media3.common.Player.DISCONTINUITY_REASON_AUTO_TRANSITION || old.mediaItemIndex == new.mediaItemIndex) return
        val before = discs.getOrNull(old.mediaItemIndex) ?: return
        val after = discs.getOrNull(new.mediaItemIndex) ?: return
        listener?.ended(this, before)
        dropOld()
        if (disc === after) { look(after); listener?.arrived(this, after) }
    }
    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        // The length may only become known after the sound.
        disc?.let { if (it.isReady && it.length == null && exo.duration > 0) { it.isReady = false; look(it) } }
    }
    override fun onTracksChanged(tracks: Tracks) { listener?.changed(this) }
    override fun onMediaMetadataChanged(metadata: MediaMetadata) { if (disc?.ready?.live == true) listener?.changed(this) }
    override fun onPlayerError(error: PlaybackException) { disc?.let { listener?.broke(this, it, IOException(words(error), error)) } }

    private fun words(error: PlaybackException) = when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "The internet connection was lost."
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "The file isn't there any more."
        in 3000..4999 -> "This phone can't play this kind of sound."
        else -> (generateSequence<Throwable>(error) { it.cause }.last() as? Refused)?.message ?: "The sound stopped coming."
    }

    // MARK: Where the sound comes from

    private fun source(disc: Disc): MediaSource {
        val ready = disc.ready
        ready.file?.let { return plain(DefaultDataSource.Factory(App.context), Uri.fromFile(File(it))) }
        val picture = ready.url ?: throw AppError("This song has no address.")
        val sound = ready.sound ?: return net(picture, disc)
        // Sites send sharp pictures and sound apart from each other.
        return MergingMediaSource(true, true, net(picture, disc), net(sound, disc))
    }
    private fun net(address: String, disc: Disc): MediaSource {
        val item = MediaItem.fromUri(address)
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setDefaultRequestProperties(disc.ready.headers.orEmpty()).setConnectTimeoutMs(10_000).setReadTimeoutMs(12_000)
        val path = address.substringBefore('?').lowercase()
        return when {
            ".m3u8" in path || "/hls_" in path || "/manifest/hls" in path -> HlsMediaSource.Factory(http).setLoadErrorHandlingPolicy(Patience).createMediaSource(item)
            path.endsWith(".mpd") || "/manifest/dash" in path -> DashMediaSource.Factory(http).setLoadErrorHandlingPolicy(Patience).createMediaSource(item)
            disc.ready.live == true -> plain(http, item.localConfiguration!!.uri)
            else -> plain((disc.stream ?: Stream.of(address, disc.ready.headers)).factory(), item.localConfiguration!!.uri)
        }
    }
    private fun plain(from: DataSource.Factory, address: Uri): MediaSource =
        ProgressiveMediaSource.Factory(from, DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)).setLoadErrorHandlingPolicy(Patience).createMediaSource(MediaItem.fromUri(address))

    /** The whole song as soon as it can be had: then the phone's radio may sleep, and a tunnel doesn't matter. On the mobile network only two minutes, in case the song is skipped; but what's to be felt has to be known. */
    private class Room : DefaultLoadControl(DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE), 90_000, 50_000, 30 * 60_000, 30 * 60_000, 800, 500, 1500, 800, C.LENGTH_UNSET, false, false, 0, false) {
        override fun shouldContinueLoading(parameters: LoadControl.Parameters) = super.shouldContinueLoading(parameters) && !(SoundQuality.isMobile && !MusicHaptics.isOn && parameters.bufferedDurationUs > 120_000_000)
    }

    /** While there's something left to play, it goes on trying. */
    private object Patience : DefaultLoadErrorHandlingPolicy(5) {
        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
            if (generateSequence<Throwable>(info.exception) { it.cause }.any { it is Refused || it is Changed }) C.TIME_UNSET else super.getRetryDelayMsFor(info)
    }

    companion object {
        fun name(type: String?, codecs: String?) = when (type) {
            "audio/mp4a-latm" -> if (codecs?.endsWith(".5") == true || codecs?.endsWith(".29") == true) "HE-AAC" else "AAC"
            "audio/opus" -> "Opus"; "audio/vorbis" -> "Vorbis"; "audio/mpeg", "audio/mpeg-L2" -> "MP3"; "audio/flac" -> "FLAC"; "audio/alac" -> "ALAC"; "audio/raw" -> "PCM"
            "audio/ac3" -> "Dolby Digital"; "audio/eac3", "audio/eac3-joc" -> "Dolby Digital Plus"; "audio/ac4" -> "Dolby AC-4"
            else -> type?.substringAfter('/')?.uppercase() ?: ""
        }
    }
}

internal fun newDeck(): Deck = ExoDeck()

/** What Android itself says about the sound in a file. */
internal fun heard(file: File): SoundFacts? {
    var facts: SoundFacts? = null
    val reader = MediaExtractor()
    try {
        reader.setDataSource(file.path)
        (0 until reader.trackCount).map(reader::getTrackFormat).firstOrNull { it.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") }?.let { sound ->
            fun number(key: String) = if (sound.containsKey(key)) runCatching { sound.getInteger(key) }.getOrNull()?.takeIf { it > 0 } else null
            facts = SoundFacts.of(SoundKind(ExoDeck.name(sound.getString(MediaFormat.KEY_MIME), null), number(MediaFormat.KEY_SAMPLE_RATE) ?: 0, number(MediaFormat.KEY_CHANNEL_COUNT) ?: 0, 0)).copy(bitrate = number(MediaFormat.KEY_BIT_RATE)?.toDouble())
        }
    } catch (_: Exception) {} finally { reader.release() }
    return facts
}

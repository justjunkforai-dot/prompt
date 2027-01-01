package com.transformer.anyformat.ui

import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.util.Rational
import android.view.TextureView
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toAndroidRectF
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/** Plays one file. Everything the screens need to know about it can be watched here. */
@OptIn(UnstableApi::class) @Stable class Reel(context: Context, val file: File, subtitles: List<File>, begins: Boolean = true) : Player.Listener {
    val player: ExoPlayer = ExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true))
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .setHandleAudioBecomingNoisy(true).setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build()
    /** For the buttons in the small window, on headphones and on the lock screen. */
    private val session = runCatching { MediaSession.Builder(context, player).setId("preview").build() }.getOrNull()
    var isPlaying by mutableStateOf(false); private set
    var isWaiting by mutableStateOf(true); private set
    var hasEnded by mutableStateOf(false); private set
    var hasPicture by mutableStateOf(false); private set
    /** This phone can't play it as it is. */
    var hasFailed by mutableStateOf(false); private set
    var size by mutableStateOf(IntSize.Zero); private set
    var long by mutableLongStateOf(0L); private set
    var speed by mutableFloatStateOf(1f); private set
    internal var cues by mutableStateOf<List<Caption>>(emptyList()); private set
    var tracks by mutableStateOf(Tracks.EMPTY); private set
    var title by mutableStateOf<String?>(null); private set
    var artist by mutableStateOf<String?>(null); private set
    /** Milliseconds. Only read it while drawing. */
    var at by mutableLongStateOf(0L); private set

    init {
        player.addListener(this)
        val texts = subtitles.map { text ->
            val type = when (text.extension.lowercase()) { "vtt" -> MimeTypes.TEXT_VTT; "ass", "ssa" -> MimeTypes.TEXT_SSA; else -> MimeTypes.APPLICATION_SUBRIP }
            val name = text.nameWithoutExtension.removePrefix(file.nameWithoutExtension).trim('.', ' ', '-', '_')
            MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(text)).setMimeType(type).setLabel(name.ifEmpty { "Subtitles" }).setSelectionFlags(if (text == subtitles[0]) C.SELECTION_FLAG_DEFAULT else 0).build()
        }
        player.setMediaItem(MediaItem.Builder().setUri(Uri.fromFile(file)).setSubtitleConfigurations(texts).build())
        player.prepare()
        player.playWhenReady = begins
    }
    override fun onIsPlayingChanged(isPlaying: Boolean) { this.isPlaying = isPlaying; look() }
    override fun onPlaybackStateChanged(state: Int) { isWaiting = state == Player.STATE_BUFFERING; hasEnded = state == Player.STATE_ENDED; long = player.duration.coerceAtLeast(0); look() }
    override fun onVideoSizeChanged(videoSize: VideoSize) { if (videoSize.width > 0) size = IntSize((videoSize.width * videoSize.pixelWidthHeightRatio).roundToInt(), videoSize.height) }
    override fun onRenderedFirstFrame() { hasPicture = true }
    override fun onCues(cueGroup: CueGroup) { cues = cueGroup.cues.map { cue -> Caption(cue.text?.toString(), cue.bitmap?.asImageBitmap(), cue.size.takeIf { it > 0 }?.coerceAtMost(1f) ?: 0.7f) } }
    override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) { title = mediaMetadata.title?.toString()?.ifBlank { null }; artist = mediaMetadata.artist?.toString()?.ifBlank { null } }
    override fun onPlayerError(error: PlaybackException) { hasFailed = true }
    override fun onTracksChanged(tracks: Tracks) {
        this.tracks = tracks
        // Without this a film whose picture can't be read would only be heard.
        if (tracks.groups.isNotEmpty() && tracks.groups.any { it.type == C.TRACK_TYPE_VIDEO && !it.isSupported } && tracks.groups.none { it.type == C.TRACK_TYPE_VIDEO && it.isSupported } ||
            tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO } && tracks.groups.none { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }) { hasFailed = true; player.stop() }
    }

    fun look() { at = player.currentPosition }
    fun toggle() { if (hasEnded) { player.seekTo(0); player.play() } else if (player.playWhenReady) player.pause() else player.play() }
    fun seek(to: Long) { player.seekTo(to.coerceIn(0, max(0, long))); at = to.coerceIn(0, max(0, long)) }
    fun play() = player.play()
    fun pause() = player.pause()
    /** Seconds, right now. */
    val now: Double get() = player.currentPosition / 1000.0
    fun skip(by: Long) = seek(player.currentPosition + by)
    fun run(at: Float) { speed = at; player.setPlaybackSpeed(at) }
    /** Subtitles, by their name, and whether they're shown. */
    val texts: List<Words> get() = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.isSupported }.mapIndexed { n, group ->
        val format = group.getTrackFormat(0)
        (format.label ?: format.language?.let { java.util.Locale.forLanguageTag(it).displayLanguage }?.takeIf { it.isNotEmpty() } ?: "Subtitles ${n + 1}").let { Words(it, group.isSelected, group) }
    }
    class Words(val name: String, val isOn: Boolean, internal val group: Tracks.Group)
    fun show(words: Words?) {
        val text = words?.group
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, text == null)
            .apply { if (text != null) addOverride(TrackSelectionOverride(text.mediaTrackGroup, 0)) }.build()
    }
    fun release() { session?.release(); player.release() }
}

/** What can be seen of it. */
@Composable internal fun ReelPicture(reel: Reel, modifier: Modifier) = AndroidView({ TextureView(it) }, modifier, onRelease = { reel.player.clearVideoTextureView(it) }) { reel.player.setVideoTextureView(it) }

/** What surrounds a film: the whole screen, a small window over other apps. */
@Stable internal class FilmStage(small: Boolean) {
    var isSmall by mutableStateOf(small)
    /** The phone lies on its side: there's no room for anything but the film. */
    var lies by mutableStateOf(false)
    /** Where the picture is in the window. */
    var bounds by mutableStateOf(androidx.compose.ui.geometry.Rect.Zero)
    var turn: (Boolean) -> Unit = {}
    /** Nothing where there's no small window. */
    var shrink: (() -> Unit)? = null
}

/** Only a mouse moves without touching anything. */
internal const val filmHasMouse = false
@Suppress("UNUSED_PARAMETER") internal fun Modifier.filmMouse(hides: Boolean, stirred: () -> Unit) = this

@Composable internal fun filmStage(reel: Reel, full: Boolean, setFull: (Boolean) -> Unit): FilmStage {
    val activity = LocalActivity.current as? ComponentActivity
    val lies = LocalConfiguration.current.let { it.orientation == Configuration.ORIENTATION_LANDSCAPE && it.screenHeightDp < 500 }
    val stage = remember { FilmStage(activity?.isInPictureInPictureMode == true) }
    val isWide = reel.size.width >= reel.size.height
    // A phone that's lying down has no room for anything else.
    LaunchedEffect(lies) { if (lies) setFull(true) else if (activity?.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) setFull(false) }
    val aspect = reel.size.takeIf { it.width > 0 }
    fun window(auto: Boolean) = PictureInPictureParams.Builder().apply {
        // Android doesn't take anything narrower or wider than this.
        if (aspect != null) setAspectRatio(Rational((aspect.width.toFloat() / aspect.height).coerceIn(0.42f, 2.38f).times(1000).roundToInt(), 1000))
        if (!stage.bounds.isEmpty) setSourceRectHint(android.graphics.Rect().also { stage.bounds.toAndroidRectF().roundOut(it) })
        if (Build.VERSION.SDK_INT >= 31) setAutoEnterEnabled(auto).setSeamlessResizeEnabled(true)
    }.build()
    if (activity != null) {
        DisposableEffect(activity, reel) {
            val change = androidx.core.util.Consumer<androidx.core.app.PictureInPictureModeChangedInfo> { stage.isSmall = it.isInPictureInPictureMode }
            // Newer phones do this by themselves.
            val leaving = Runnable { if (Build.VERSION.SDK_INT < 31 && reel.isPlaying) runCatching { activity.enterPictureInPictureMode(window(false)) } }
            activity.addOnPictureInPictureModeChangedListener(change)
            activity.addOnUserLeaveHintListener(leaving)
            onDispose {
                activity.removeOnPictureInPictureModeChangedListener(change)
                activity.removeOnUserLeaveHintListener(leaving)
                if (Build.VERSION.SDK_INT >= 31) runCatching { activity.setPictureInPictureParams(PictureInPictureParams.Builder().setAutoEnterEnabled(false).build()) }
            }
        }
        LaunchedEffect(reel.isPlaying, aspect, stage.bounds) { if (Build.VERSION.SDK_INT >= 31) runCatching { activity.setPictureInPictureParams(window(reel.isPlaying)) } }
        DisposableEffect(full) {
            val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            if (full) { bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; bars.hide(WindowInsetsCompat.Type.systemBars()) }
            onDispose { if (full) bars.show(WindowInsetsCompat.Type.systemBars()) }
        }
        DisposableEffect(Unit) { onDispose { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED } }
    }
    stage.lies = lies
    stage.turn = { on ->
        activity?.requestedOrientation = if (on && isWide) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        setFull(on)
    }
    val canShrink = remember { activity?.packageManager?.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE) == true }
    stage.shrink = if (canShrink) { { activity?.let { runCatching { it.enterPictureInPictureMode(window(true)) } } } } else null
    return stage
}

package com.transformer.anyformat.ui

import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Rational
import android.view.TextureView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toAndroidRectF
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.transformer.anyformat.core.Native
import com.transformer.anyformat.core.decodeText
import com.transformer.anyformat.music.Player as Music
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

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
    var cues by mutableStateOf<CueGroup?>(null); private set
    var tracks by mutableStateOf(Tracks.EMPTY); private set
    var about by mutableStateOf(MediaMetadata.EMPTY); private set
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
    override fun onCues(cueGroup: CueGroup) { cues = cueGroup.takeIf { it.cues.isNotEmpty() } }
    override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) { about = mediaMetadata }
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
    fun skip(by: Long) = seek(player.currentPosition + by)
    fun run(at: Float) { speed = at; player.setPlaybackSpeed(at) }
    val texts: List<Pair<String, Tracks.Group>> get() = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.isSupported }.mapIndexed { n, group ->
        val format = group.getTrackFormat(0)
        (format.label ?: format.language?.let { java.util.Locale.forLanguageTag(it).displayLanguage }?.takeIf { it.isNotEmpty() } ?: "Subtitles ${n + 1}") to group
    }
    fun show(text: Tracks.Group?) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, text == null)
            .apply { if (text != null) addOverride(TrackSelectionOverride(text.mediaTrackGroup, 0)) }.build()
    }
    fun release() { session?.release(); player.release() }

    companion object {
        val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        fun name(speed: Float) = if (speed == speed.toInt().toFloat()) "${speed.toInt()}×" else "$speed×"
        /** "Film.srt" or "Film.en.srt" next to "Film.mkv", in an encoding the player understands. Not on the main thread. */
        fun subtitles(file: File, scratch: File): List<File> {
            val stem = file.nameWithoutExtension
            return file.parentFile?.listFiles { f -> f.extension.lowercase() in setOf("srt", "vtt", "ass", "ssa") && f.name.startsWith(stem) && f.length() < 8 shl 20 }.orEmpty().sortedBy { it.name.length }.map { text ->
                File(scratch, text.name).apply { writeText(decodeText(text.readBytes())) }
            }
        }
    }
}

/** A film or a sound. When the phone can't play it, [copy] makes something it can. */
@Composable fun MediaPreview(file: File, isVideo: Boolean, scratch: File, full: Boolean, setFull: (Boolean) -> Unit, bare: (Boolean) -> Unit, room: PaddingValues, inBackground: (() -> Unit)?, copy: suspend () -> File?, fail: (String) -> Unit) {
    val context = LocalContext.current
    var source by remember(file) { mutableStateOf(file) }
    val subtitles by produceState<List<File>?>(null, file) { value = withContext(Dispatchers.IO) { runCatching { if (isVideo) Reel.subtitles(file, scratch) else emptyList() }.getOrDefault(emptyList()) } }
    val found = subtitles ?: return Busy("Opening…")
    val reel = remember(source, found) { Reel(context, source, found) }
    DisposableEffect(reel) { Music.pause(); onDispose { reel.release() } }
    if (reel.hasFailed) {
        LaunchedEffect(reel) {
            if (source != file) return@LaunchedEffect fail("This file couldn't be played.")
            val made = copy()
            if (made == null) fail("This file couldn't be played.") else source = made
        }
        return Busy("Your phone doesn't know this format.\nMaking a small copy to look at…")
    }
    LaunchedEffect(reel, reel.isPlaying) {
        // Smooth while it's moving, and once more when it stops.
        while (reel.isPlaying) withFrameMillis { reel.look() }
        reel.look()
    }
    if (isVideo) FilmView(reel, file, full, setFull, bare, room) else SoundView(reel, file, room, inBackground)
}

// MARK: Films

@Composable private fun FilmView(reel: Reel, file: File, full: Boolean, setFull: (Boolean) -> Unit, bare: (Boolean) -> Unit, room: PaddingValues) {
    val activity = LocalActivity.current as? ComponentActivity
    val lies = LocalConfiguration.current.let { it.orientation == Configuration.ORIENTATION_LANDSCAPE && it.screenHeightDp < 500 }
    var isSmall by remember { mutableStateOf(activity?.isInPictureInPictureMode == true) }
    var controls by remember { mutableStateOf(true) }
    var busy by remember { mutableIntStateOf(0) }
    var fills by remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    val isWide = reel.size.width >= reel.size.height
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }

    // A phone that's lying down has no room for anything else.
    LaunchedEffect(lies) { if (lies) setFull(true) else if (activity?.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) setFull(false) }
    LaunchedEffect(controls, reel.isPlaying, busy) { if (controls && reel.isPlaying) { delay(3200); controls = false } }
    LaunchedEffect(reel.isPlaying) { if (!reel.isPlaying) controls = true }
    LaunchedEffect(full, controls, isSmall) { bare(isSmall || full && !controls) }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    DisposableEffect(reel.isPlaying) { Awake.set("video", reel.isPlaying); onDispose { Awake.set("video", false) } }

    val aspect = reel.size.takeIf { it.width > 0 }
    fun window(auto: Boolean) = PictureInPictureParams.Builder().apply {
        // Android doesn't take anything narrower or wider than this.
        if (aspect != null) setAspectRatio(Rational((aspect.width.toFloat() / aspect.height).coerceIn(0.42f, 2.38f).times(1000).roundToInt(), 1000))
        if (!bounds.isEmpty) setSourceRectHint(android.graphics.Rect().also { bounds.toAndroidRectF().roundOut(it) })
        if (Build.VERSION.SDK_INT >= 31) setAutoEnterEnabled(auto).setSeamlessResizeEnabled(true)
    }.build()
    if (activity != null) {
        DisposableEffect(activity, reel) {
            val change = androidx.core.util.Consumer<androidx.core.app.PictureInPictureModeChangedInfo> { isSmall = it.isInPictureInPictureMode }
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
        LaunchedEffect(reel.isPlaying, aspect, bounds) { if (Build.VERSION.SDK_INT >= 31) runCatching { activity.setPictureInPictureParams(window(reel.isPlaying)) } }
        DisposableEffect(full) {
            val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            if (full) { bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; bars.hide(WindowInsetsCompat.Type.systemBars()) }
            onDispose { if (full) bars.show(WindowInsetsCompat.Type.systemBars()) }
        }
        DisposableEffect(Unit) { onDispose { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED } }
    }
    fun turn(on: Boolean) {
        activity?.requestedOrientation = if (on && isWide) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        setFull(on)
    }
    BackHandler(full && !isSmall && !lies) { turn(false) }

    Box(Modifier.fillMaxSize().background(Color.Black).focusRequester(focus).focusable().onKeyEvent {
        if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
        when (it.key) { Key.Spacebar, Key.K, Key.MediaPlayPause -> reel.toggle(); Key.DirectionLeft, Key.J -> reel.skip(-10_000); Key.DirectionRight, Key.L -> reel.skip(10_000); Key.F -> turn(!full); else -> return@onKeyEvent false }
        controls = true
        busy++
        true
    }, Alignment.Center) {
        val poster by produceState<ImageBitmap?>(null, file) { value = withContext(Dispatchers.IO) { runCatching { Thumbs.bitmap(file, 720)?.asImageBitmap() }.getOrNull() } }
        val ratio = aspect?.let { it.width.toFloat() / it.height } ?: poster?.let { it.width.toFloat() / it.height } ?: (16f / 9)
        BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
            val space = maxWidth / maxHeight
            val zoom by animateFloatAsState(if (fills && !isSmall) if (space > ratio) space / ratio else ratio / space else 1f, Motion.snappy(), label = "zoom")
            Box(Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = space > ratio).graphicsLayer { scaleX = zoom; scaleY = zoom }.onGloballyPositioned { bounds = it.boundsInWindow() }) {
                AndroidView({ TextureView(it) }, Modifier.fillMaxSize(), onRelease = { reel.player.clearVideoTextureView(it) }) { reel.player.setVideoTextureView(it) }
                val fade by animateFloatAsState(if (reel.hasPicture) 0f else 1f, tween(180), label = "poster")
                poster?.let { Image(it, null, Modifier.fillMaxSize().graphicsLayer { alpha = fade }, contentScale = ContentScale.Crop) }
            }
        }
        if (!isSmall) FilmTouches(reel, { controls = !controls }, { fills = it })
        Cues(reel, if (controls && !isSmall) room.calculateBottomPadding() + 104.dp else if (full || isSmall) 24.dp else room.calculateBottomPadding() + 12.dp, isSmall)
        AnimatedVisibility(controls && !isSmall, Modifier.fillMaxSize(), enter = fadeIn(tween(160)), exit = fadeOut(tween(260))) { FilmControls(reel, full, room, { busy++ }, { turn(!full) }) { activity?.let { runCatching { it.enterPictureInPictureMode(window(true)) } } } }
        if (reel.isWaiting && !isSmall) CircularProgressIndicator(Modifier.size(76.dp), Color.White, 3.dp, Color.Transparent)
    }
}

/** Once shows and hides the buttons, twice at the side jumps, two fingers fill the screen. */
@Composable private fun FilmTouches(reel: Reel, tapped: () -> Unit, fill: (Boolean) -> Unit) {
    val tap by rememberUpdatedState(tapped)
    var way by remember { mutableIntStateOf(0) }
    val flash = remember { Animatable(0f) }
    LaunchedEffect(way) { if (way != 0) { flash.snapTo(1f); flash.animateTo(0f, tween(520)) } }
    Box(Modifier.fillMaxSize().semantics { contentDescription = "Film"; stateDescription = if (reel.isPlaying) "Playing" else "Paused" }
        .pointerInput(reel) {
            detectTapGestures(onTap = { tap() }, onDoubleTap = { at ->
                val side = at.x / size.width
                if (side < 0.36f) { reel.skip(-10_000); way = -abs(way) - 1 } else if (side > 0.64f) { reel.skip(10_000); way = abs(way) + 1 } else reel.toggle()
                Feel.tick()
            })
        }
        .pointerInput(Unit) { detectTransformGestures { _, _, zoom, _ -> if (zoom > 1.01f) fill(true) else if (zoom < 0.99f) fill(false) } }) {
        Column(Modifier.align(if (way < 0) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 44.dp).graphicsLayer { alpha = flash.value }, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(if (way < 0) Icons.Rounded.Replay10 else Icons.Rounded.Forward10, null, Modifier.size(46.dp), Color.White)
        }
    }
}

@Composable private fun Cues(reel: Reel, bottom: androidx.compose.ui.unit.Dp, isSmall: Boolean) {
    val group = reel.cues ?: return
    Column(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, bottom = bottom), Arrangement.Bottom, Alignment.CenterHorizontally) {
        for (cue in group.cues) {
            cue.bitmap?.let { picture -> Image(remember(picture) { picture.asImageBitmap() }, null, Modifier.fillMaxWidth(cue.size.takeIf { it > 0 }?.coerceAtMost(1f) ?: 0.7f), contentScale = ContentScale.FillWidth) }
            cue.text?.let { Text(it.toString(), style = Type.headline.copy(fontSize = if (isSmall) 9.sp else 18.sp, lineHeight = if (isSmall) 11.sp else 24.sp, shadow = Shadow(Color.Black, Offset(0f, 2f), 8f)), textAlign = TextAlign.Center) }
        }
    }
}

@Composable private fun FilmControls(reel: Reel, full: Boolean, room: PaddingValues, touched: () -> Unit, turn: () -> Unit, shrink: () -> Unit) = Box(Modifier.fillMaxSize()) {
    Spacer(Modifier.fillMaxSize().background(Color.Black.copy(0.28f)))
    Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(room.calculateBottomPadding() + 170.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(0.7f)))))
    Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(34.dp), Alignment.CenterVertically) {
        IconTap(Icons.Rounded.Replay10, "Back 10 seconds", size = 34.dp, room = 56.dp) { reel.skip(-10_000); touched() }
        PlayButton(reel, 72, touched)
        IconTap(Icons.Rounded.Forward10, "Forward 10 seconds", size = 34.dp, room = 56.dp) { reel.skip(10_000); touched() }
    }
    val below = if (full) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(bottom = 6.dp) else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(bottom = room.calculateBottomPadding() - 8.dp)
    Column(Modifier.align(Alignment.BottomCenter).then(below).fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Clock({ reel.at }, Modifier.weight(1f).padding(start = 4.dp))
            SpeedMenu(reel, touched)
            Subtitles(reel, touched)
            val context = LocalContext.current
            if (remember { context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE) }) IconTap(Icons.Rounded.PictureInPictureAlt, "Picture in picture", size = 22.dp, onTap = shrink)
            IconTap(if (full) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, if (full) "Leave full screen" else "Full screen", size = 26.dp, onTap = turn)
        }
        Scrub(reel, null, 36, touched)
        Spacer(Modifier.height(4.dp))
    }
}

@Composable private fun Clock(at: () -> Long, modifier: Modifier = Modifier, from: () -> String = { "" }) {
    // The text only changes once a second, although the place changes all the time.
    val text by remember { androidx.compose.runtime.derivedStateOf { from() + clockText(at() / 1000.0) } }
    Text(text, modifier, style = Type.footnote.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"), color = Color.White.copy(0.9f), maxLines = 1)
}
@Composable private fun PlayButton(reel: Reel, size: Int, touched: () -> Unit) {
    val icon = if (reel.hasEnded) Icons.Rounded.Replay else if (reel.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
    Box(Modifier.size(size.dp).tap(scale = 0.88f) { Feel.tap(); reel.toggle(); touched() }.glass((size / 2).dp, tint = Color.White.copy(0.16f)).semantics { contentDescription = if (reel.isPlaying) "Pause" else "Play" }, Alignment.Center) { Icon(icon, null, Modifier.size((size * 0.56f).dp), Color.White) }
}
@Composable private fun SpeedMenu(reel: Reel, touched: () -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    if (reel.speed == 1f) IconTap(Icons.Rounded.Speed, "Speed", size = 22.dp) { open = true; touched() }
    else Box(Modifier.size(52.dp, 44.dp).tap { open = true; touched() }.semantics { contentDescription = "Speed" }, Alignment.Center) { Text(Reel.name(reel.speed), style = Type.subheadline.copy(fontWeight = FontWeight.SemiBold)) }
    GlassMenu(open, { open = false }) { for (speed in Reel.speeds) MenuItem(Reel.name(speed), chosen = speed == reel.speed) { reel.run(speed); open = false; touched() } }
}
@Composable private fun Subtitles(reel: Reel, touched: () -> Unit) = Box {
    val texts = reel.texts
    if (texts.isEmpty()) return@Box
    var open by remember { mutableStateOf(false) }
    IconTap(Icons.Rounded.ClosedCaption, "Subtitles", size = 23.dp) { open = true; touched() }
    GlassMenu(open, { open = false }) {
        MenuItem("Off", chosen = texts.none { it.second.isSelected }) { reel.show(null); open = false; touched() }
        for ((name, group) in texts) MenuItem(name, chosen = group.isSelected) { reel.show(group); open = false; touched() }
    }
}

/** Where it is, and a way to somewhere else. With [wave] (0 to 1) it shows how loud it is on the way. */
@Composable private fun Scrub(reel: Reel, wave: FloatArray?, height: Int, touched: () -> Unit) {
    var held by remember { mutableFloatStateOf(-1f) }
    val thick by animateFloatAsState(if (held >= 0) 1f else 0f, Motion.snappy(), label = "held")
    val grown by animateFloatAsState(if (wave == null) 0f else 1f, Motion.card(), label = "wave")
    val radius = with(LocalDensity.current) { 2.dp.toPx() }
    fun part() = if (held >= 0) held else if (reel.long > 0) (reel.at.toFloat() / reel.long).coerceIn(0f, 1f) else 0f
    Spacer(Modifier.fillMaxWidth().height(height.dp)
        .semantics {
            contentDescription = "Position"
            stateDescription = clockText(reel.at / 1000.0)
            progressBarRangeInfo = ProgressBarRangeInfo(part(), 0f..1f)
            setProgress { reel.seek((it * reel.long).toLong()); true }
        }
        .pointerInput(reel) {
            awaitEachGesture {
                val down = awaitFirstDown()
                if (reel.long <= 0) return@awaitEachGesture
                fun place(x: Float) = (x / size.width).coerceIn(0f, 1f)
                down.consume()
                held = place(down.position.x)
                touched()
                var seen = held
                horizontalDrag(down.id) { change ->
                    held = place(change.position.x)
                    change.consume()
                    // Every few steps, so that the picture follows without falling behind.
                    if (abs(held - seen) > 0.012f) { seen = held; reel.seek((held * reel.long).toLong()); Feel.tick() }
                }
                reel.seek((held * reel.long).toLong())
                held = -1f
                touched()
            }
        }
        .drawBehind {
            val part = part()
            if (wave == null) {
                val high = (4 + 3 * thick).dp.toPx()
                val top = (size.height - high) / 2
                drawRoundRect(Color.White.copy(0.26f), Offset(0f, top), Size(size.width, high), CornerRadius(high))
                drawRoundRect(Color.White, Offset(0f, top), Size(size.width * part, high), CornerRadius(high))
                drawCircle(Color.White, (6 + 3 * thick).dp.toPx(), Offset(size.width * part, size.height / 2))
            } else {
                val step = size.width / wave.size
                for (n in wave.indices) {
                    val high = max(radius * 1.6f, wave[n] * size.height * grown)
                    val reached = ((part * wave.size) - n).coerceIn(0f, 1f)
                    drawRoundRect(Color.White.copy(0.26f + 0.74f * reached), Offset(n * step + step * 0.18f, (size.height - high) / 2), Size(step * 0.64f, high), CornerRadius(radius))
                }
            }
        })
}

// MARK: Sounds

object Waves {
    private val known = LruCache<String, FloatArray>(30)
    const val BARS = 72
    /** How loud a sound is along the way. Long ones would take too long. Not on the main thread. */
    fun of(file: File): FloatArray? {
        val key = "${file.path}|${file.lastModified()}"
        known[key]?.let { return it }
        if ((Native.probe(file.path)?.duration ?: 0.0) !in 0.5..1500.0) return null
        val pulse = Native.pulse(file.path) ?: return null
        val count = pulse.size / 5
        if (count < BARS) return null
        val bars = FloatArray(BARS) { n -> val from = n * count / BARS; val to = max(from + 1, (n + 1) * count / BARS); var sum = 0f; for (i in from until to) sum += pulse[i * 5 + 4].toInt() and 255; sum / (to - from) }
        val low = bars.min()
        val high = max(bars.max(), low + 1)
        return FloatArray(BARS) { 0.1f + 0.9f * ((bars[it] - low * 0.6f) / (high - low * 0.6f)) }.also { known.put(key, it) }
    }
}

@Composable private fun SoundView(reel: Reel, file: File, room: PaddingValues, inBackground: (() -> Unit)?) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val wave by produceState<FloatArray?>(null, file) { value = withContext(Dispatchers.IO) { runCatching { Waves.of(file) }.getOrNull() } }
    val cover by produceState<ImageBitmap?>(null, file) { value = withContext(Dispatchers.IO) { runCatching { Thumbs.bitmap(file, 640)?.asImageBitmap() }.getOrNull() } }
    val tall = maxHeight.value
    val lies = maxWidth > maxHeight && maxHeight < 560.dp
    @Composable fun Cover(modifier: Modifier) = Box(modifier.aspectRatio(1f).clip(RoundedCornerShape(26.dp)).pane(26.dp), Alignment.Center) {
        cover?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: SilverIcon(Icons.Rounded.MusicNote, 72.dp)
    }
    @Composable fun Controls(modifier: Modifier) = Column(modifier, Arrangement.spacedBy(if (lies) 6.dp else 10.dp), Alignment.CenterHorizontally) {
        Text(reel.about.title?.toString()?.ifBlank { null } ?: file.nameWithoutExtension, style = Type.title3, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        reel.about.artist?.toString()?.takeIf { it.isNotBlank() }?.let { Text(it, style = Type.subheadline, color = Theme.second, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (!lies) Spacer(Modifier.height(2.dp))
        Scrub(reel, wave, if (lies) 48 else 58) {}
        Row(Modifier.fillMaxWidth()) { Clock({ reel.at }, Modifier.weight(1f)); Clock({ (reel.long - reel.at).coerceAtLeast(0) }) { "−" } }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
            Box(Modifier.size(52.dp, 44.dp), Alignment.Center) { SpeedMenu(reel) {} }
            IconTap(Icons.Rounded.Replay10, "Back 10 seconds", size = 30.dp, room = 52.dp) { reel.skip(-10_000) }
            PlayButton(reel, 68) {}
            IconTap(Icons.Rounded.Forward10, "Forward 10 seconds", size = 30.dp, room = 52.dp) { reel.skip(10_000) }
            if (lies && inBackground != null) IconTap(Icons.Rounded.Audiotrack, "Play in the background", room = 52.dp) { inBackground() } else Spacer(Modifier.size(52.dp, 44.dp))
        }
        if (!lies && inBackground != null) GlassButton("Play in the background", Modifier.padding(top = 10.dp), Icons.Rounded.Audiotrack) { inBackground() }
    }
    if (lies) Row(Modifier.fillMaxSize().padding(room.with(32.dp)), Arrangement.spacedBy(36.dp), Alignment.CenterVertically) {
        Cover(Modifier.size(min(300f, tall - room.calculateTopPadding().value - room.calculateBottomPadding().value - 8).coerceAtLeast(80f).dp))
        Controls(Modifier.weight(1f).verticalScroll(rememberScrollState()))
    } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(room.with(30.dp, top = 12.dp)), Arrangement.spacedBy(28.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Cover(Modifier.widthIn(max = min(300f, tall * 0.4f).dp))
        Controls(Modifier.widthIn(max = 480.dp).fillMaxWidth())
    }
}

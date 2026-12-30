package com.transformer.anyformat.ui

import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Rational
import android.view.TextureView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.VideoSize
import com.transformer.anyformat.music.Player
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** The music video: in the place of the cover, over the whole screen, or in a small window over other apps. It's the same picture all the time and only changes its size. */
@Composable internal fun Film(face: Shown) {
    val shows = Player.showsVideo && CardState.side == CardState.Side.cover
    val activity = LocalActivity.current as? ComponentActivity
    var isFull by remember { mutableStateOf(false) }
    var isTiny by remember { mutableStateOf(false) }
    if (!shows && isFull) isFull = false
    DisposableEffect(activity) {
        val told = Consumer<androidx.core.app.PictureInPictureModeChangedInfo> { isTiny = it.isInPictureInPictureMode }
        activity?.addOnPictureInPictureModeChangedListener(told)
        onDispose { activity?.removeOnPictureInPictureModeChangedListener(told) }
    }
    val light by animateFloatAsState(if (shows) 1f else 0f, fade(), label = "film")
    val isSeen by remember { derivedStateOf { light > 0f } }
    if (!isSeen) return

    val engine = Player.engine
    var ratio by remember { mutableFloatStateOf(16 / 9f) }
    DisposableEffect(engine) {
        fun look(size: VideoSize) { if (size.width > 0 && size.height > 0) ratio = (size.width * size.pixelWidthHeightRatio / size.height).coerceIn(0.3f, 4f) }
        val told = object : androidx.media3.common.Player.Listener { override fun onVideoSizeChanged(size: VideoSize) = look(size) }
        engine?.addListener(told); engine?.let { look(it.videoSize) }
        onDispose { engine?.removeListener(told) }
    }
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val small = activity?.packageManager?.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) == true
    // Leaving the app takes the film along.
    val leaves = shows && Player.isPlaying && Player.isOpen && small
    fun window(auto: Boolean) = PictureInPictureParams.Builder().setAspectRatio(Rational((ratio.coerceIn(0.45f, 2.3f) * 1000).roundToInt(), 1000)).apply {
        place[0]?.takeIf { it.isAttached }?.boundsInWindow()?.let { setSourceRectHint(android.graphics.Rect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt())) }
        if (Build.VERSION.SDK_INT >= 31) { setAutoEnterEnabled(auto); setSeamlessResizeEnabled(true) }
    }.build()
    if (small) DisposableEffect(leaves, ratio, isFull) {
        runCatching { activity.setPictureInPictureParams(window(leaves)) }
        val goes = Runnable { if (leaves && Build.VERSION.SDK_INT < 31) runCatching { activity.enterPictureInPictureMode(window(false)) } }
        activity.addOnUserLeaveHintListener(goes)
        onDispose { activity.removeOnUserLeaveHintListener(goes); if (Build.VERSION.SDK_INT >= 31) runCatching { activity.setPictureInPictureParams(window(false)) } }
    }
    val wide = isFull || isTiny
    WholeScreen(activity, isFull && !isTiny, ratio > 1.05f)
    BackHandler(isFull) { isFull = false }
    DisposableEffect(Player.isPlaying) { Awake.set("film", Player.isPlaying); onDispose { Awake.set("film", false) } }

    val full = animateFloatAsState(if (wide) 1f else 0f, Springs.swap, label = "full")
    val u = face.u
    val plan = face.plans.cover
    // Lying down, the right half belongs to the controls.
    val room = min(if (plan.lies) plan.stage.width else plan.size.width - 24, plan.cover.height * 16 / 9)
    val home = Rect(plan.cover.center.x - room / 2, plan.cover.center.y - room * 9 / 32, plan.cover.center.x + room / 2, plan.cover.center.y + room * 9 / 32)
    var shown by remember { mutableIntStateOf(0) }
    var hasControls by remember { mutableStateOf(false) }
    LaunchedEffect(shown, Player.isPlaying) { if (hasControls && Player.isPlaying) { delay(3200); hasControls = false } }
    Box(Modifier.layout { what, limits ->
        val part = if (isTiny) 1f else full.value.coerceIn(0f, 1f)
        val left = mix(home.left * u, 0f, part); val top = mix(home.top * u, 0f, part)
        val made = what.measure(Constraints.fixed(mix(home.width * u, limits.maxWidth.toFloat(), part).roundToInt(), mix(home.height * u, limits.maxHeight.toFloat(), part).roundToInt()))
        layout(limits.maxWidth, limits.maxHeight) { made.place(left.roundToInt(), top.roundToInt()) }
    }.graphicsLayer {
        // Pulled down, it goes with the card.
        val part = face.part
        translationY = face.gone * 0.9f
        scaleX = mix(0.3f, 1f, part); scaleY = scaleX
        alpha = light * ramp(part, 0.1f, 0.6f)
        shape = androidx.compose.foundation.shape.RoundedCornerShape((14 * (1 - full.value).coerceIn(0f, 1f)).dp)
        clip = true
    }.background(Color.Black).onPlaced { place[0] = it }.testTag("film").clickable(null, null, onClickLabel = "Show the controls") { hasControls = !hasControls; shown++ }.semantics { contentDescription = "Video" }, Alignment.Center) {
        Picture(engine, Modifier.layout { what, limits ->
            val high = min(limits.maxHeight.toFloat(), limits.maxWidth / ratio)
            val made = what.measure(Constraints.fixed((high * ratio).roundToInt(), high.roundToInt()))
            layout(made.width, made.height) { made.place(0, 0) }
        })
        if (Player.isBuffering) CircularProgressIndicator(Modifier.size(38.dp), Color.White, 3.5.dp, Color.White.copy(0.15f))
        AnimatedVisibility((hasControls || !Player.isPlaying && isFull) && !isTiny, Modifier.fillMaxSize(), enter = fadeIn(fade(180)), exit = fadeOut(fade(240))) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(if (isFull) 0.42f else 0.25f))) {
                if (isFull) {
                    Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(34.dp), Alignment.CenterVertically) {
                        SkipButton(back = true, size = 30.dp)
                        GlowButton(if (Player.isPlaying) "Pause" else "Play", { shown++; Feel.tap(); Player.toggle() }, size = 88.dp) { if (!Player.isBuffering) PlayGlyph(Player.isPlaying, size = 46.dp) }
                        SkipButton(size = 30.dp)
                    }
                    FilmBar(Modifier.align(Alignment.BottomCenter)) { shown++ }
                }
                Row(Modifier.align(Alignment.TopEnd).padding(if (isFull) 18.dp else 4.dp)) {
                    if (small) IconTap(Icons.Rounded.PictureInPictureAlt, "Small window", size = 22.dp) { hasControls = false; runCatching { activity.enterPictureInPictureMode(window(false)) } }
                    IconTap(if (isFull) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, if (isFull) "Leave the whole screen" else "Whole screen", Modifier.testTag("film-full"), 27.dp) { Feel.tap(); isFull = !isFull; hasControls = false }
                }
            }
        }
    }
}

@Composable private fun Picture(engine: androidx.media3.common.Player?, modifier: Modifier) {
    val context = LocalContext.current
    val view = remember { TextureView(context).apply { isOpaque = false } }
    DisposableEffect(engine) { engine?.setVideoTextureView(view); onDispose { engine?.clearVideoTextureView(view) } }
    AndroidView({ view }, modifier)
}

@Composable private fun FilmBar(modifier: Modifier, touched: () -> Unit) {
    val clock = Player.clock
    var held by remember { mutableStateOf<Float?>(null) }
    val style = Type.caption.copy(fontFeatureSettings = "tnum")
    Column(modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 34.dp, vertical = 22.dp)) {
        val time = held?.let { it * clock.length } ?: clock.time
        StretchBar({ if (clock.length > 0) (clock.time / clock.length).toFloat() else 0f }, held, { held = it; touched() }, enabled = clock.length > 0) { Player.seek(it * clock.length) }
        Row { Text(clockText(time), Modifier.weight(1f), style = style); Text("-" + clockText((clock.length - time).coerceAtLeast(0.0)), style = style) }
    }
}

/** Takes the system's bars away, and lays the picture down when it's a wide one. */
@SuppressLint("SourceLockedOrientationActivity") @Composable private fun WholeScreen(activity: ComponentActivity?, on: Boolean, isWide: Boolean) = DisposableEffect(on, isWide) {
    val window = activity?.window
    if (on && window != null) {
        WindowCompat.getInsetsController(window, window.decorView).apply { systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; hide(WindowInsetsCompat.Type.systemBars()) }
        if (isWide) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }
    onDispose { if (on && window != null) { WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars()); activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED } }
}

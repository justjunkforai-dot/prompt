package com.transformer.anyformat.ui

import android.util.LruCache
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.gestures.waitForUpOrCancellation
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.transformer.anyformat.core.Native
import com.transformer.anyformat.core.decodeText
import com.transformer.anyformat.music.Player as Music
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** A line of subtitles, or a picture of one. */
internal class Caption(val text: String?, val picture: ImageBitmap?, val wide: Float)

/** What films need besides somebody who plays them. */
internal object Films {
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

/** A film or a sound. When the phone can't play it, [copy] makes something it can. */
@Composable fun MediaPreview(file: File, isVideo: Boolean, scratch: File, full: Boolean, setFull: (Boolean) -> Unit, bare: (Boolean) -> Unit, room: PaddingValues, inBackground: (() -> Unit)?, copy: suspend () -> File?, fail: (String) -> Unit) {
    val context = LocalContext.current
    var source by remember(file) { mutableStateOf(file) }
    val subtitles by produceState<List<File>?>(null, file) { value = withContext(Dispatchers.IO) { runCatching { if (isVideo) Films.subtitles(file, scratch) else emptyList() }.getOrDefault(emptyList()) } }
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
    val stage = filmStage(reel, full, setFull)
    val isSmall = stage.isSmall
    var controls by remember { mutableStateOf(true) }
    var busy by remember { mutableIntStateOf(0) }
    var fills by remember { mutableStateOf(false) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }

    LaunchedEffect(controls, reel.isPlaying, busy) { if (controls && reel.isPlaying) { delay(3200); controls = false } }
    LaunchedEffect(reel.isPlaying) { if (!reel.isPlaying) controls = true }
    LaunchedEffect(full, controls, isSmall) { bare(isSmall || full && !controls) }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    // Keys that belong to the whole window turn it, too.
    if (filmHasMouse) LaunchedEffect(full) { controls = true; busy++ }
    DisposableEffect(reel.isPlaying) { Awake.set("video", reel.isPlaying); onDispose { Awake.set("video", false) } }

    val aspect = reel.size.takeIf { it.width > 0 }
    BackHandler(full && !isSmall && !stage.lies) { stage.turn(false) }

    Box(Modifier.fillMaxSize().background(Color.Black).focusRequester(focus).focusable().onKeyEvent {
        if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
        when (it.key) { Key.Spacebar, Key.K, Key.MediaPlayPause -> reel.toggle(); Key.DirectionLeft, Key.J -> reel.skip(-10_000); Key.DirectionRight, Key.L -> reel.skip(10_000); Key.F -> stage.turn(!full); else -> return@onKeyEvent false }
        controls = true
        busy++
        true
    }.filmMouse(full && !controls) { controls = true; busy++ }, Alignment.Center) {
        val poster by produceState<ImageBitmap?>(null, file) { value = withContext(Dispatchers.IO) { runCatching { Thumbs.bitmap(file, 720)?.asImageBitmap() }.getOrNull() } }
        val ratio = aspect?.let { it.width.toFloat() / it.height } ?: poster?.let { it.width.toFloat() / it.height } ?: (16f / 9)
        BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
            val space = maxWidth / maxHeight
            val zoom by animateFloatAsState(if (fills && !isSmall) if (space > ratio) space / ratio else ratio / space else 1f, Motion.snappy(), label = "zoom")
            Box(Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = space > ratio).graphicsLayer { scaleX = zoom; scaleY = zoom }.onGloballyPositioned { stage.bounds = it.boundsInWindow() }) {
                ReelPicture(reel, Modifier.fillMaxSize())
                val fade by animateFloatAsState(if (reel.hasPicture) 0f else 1f, tween(180), label = "poster")
                poster?.let { Image(it, null, Modifier.fillMaxSize().graphicsLayer { alpha = fade }, contentScale = ContentScale.Crop) }
            }
        }
        if (!isSmall) FilmTouches(reel, { controls = !controls }, { stage.turn(!full) }, { fills = it })
        Cues(reel, if (controls && !isSmall) room.calculateBottomPadding() + 104.dp else if (full || isSmall) 24.dp else room.calculateBottomPadding() + 12.dp, isSmall)
        AnimatedVisibility(controls && !isSmall, Modifier.fillMaxSize(), enter = fadeIn(tween(160)), exit = fadeOut(tween(260))) { FilmControls(reel, full, room, { busy++ }, { stage.turn(!full) }, stage.shrink) }
        if (reel.isWaiting && !isSmall) CircularProgressIndicator(Modifier.size(76.dp), Color.White, 3.dp, Color.Transparent)
    }
}

/**
 * Once shows and hides the buttons, twice at the side jumps, two fingers fill the screen.
 * With a mouse, which shows the buttons by moving, once stops and goes on, and twice is for the whole screen.
 */
@Composable private fun FilmTouches(reel: Reel, tapped: () -> Unit, turned: () -> Unit, fill: (Boolean) -> Unit) {
    val tap by rememberUpdatedState(tapped)
    val turn by rememberUpdatedState(turned)
    var way by remember { mutableIntStateOf(0) }
    val flash = remember { Animatable(0f) }
    LaunchedEffect(way) { if (way != 0) { flash.snapTo(1f); flash.animateTo(0f, tween(520)) } }
    Box(Modifier.fillMaxSize().semantics { contentDescription = "Film"; stateDescription = if (reel.isPlaying) "Playing" else "Paused" }
        .pointerInput(reel) {
            if (filmHasMouse) {
                // It doesn't wait for a second click. When there is one, the first is taken back.
                var last = 0L
                awaitEachGesture {
                    awaitFirstDown()
                    // When it was clicked counts, and not when there was time to look at it.
                    val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                    up.consume()
                    reel.toggle()
                    if (up.uptimeMillis - last < 400) { last = 0; turn() } else last = up.uptimeMillis
                }
            } else detectTapGestures(onTap = { tap() }, onDoubleTap = { at ->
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
    if (reel.cues.isEmpty()) return
    Column(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, bottom = bottom), Arrangement.Bottom, Alignment.CenterHorizontally) {
        for (cue in reel.cues) {
            cue.picture?.let { Image(it, null, Modifier.fillMaxWidth(cue.wide), contentScale = ContentScale.FillWidth) }
            cue.text?.let { Text(it, style = Type.headline.copy(fontSize = if (isSmall) 9.sp else 18.sp, lineHeight = if (isSmall) 11.sp else 24.sp, shadow = Shadow(Color.Black, Offset(0f, 2f), 8f)), textAlign = TextAlign.Center) }
        }
    }
}

@Composable private fun FilmControls(reel: Reel, full: Boolean, room: PaddingValues, touched: () -> Unit, turn: () -> Unit, shrink: (() -> Unit)?) = Box(Modifier.fillMaxSize()) {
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
            if (shrink != null) IconTap(Icons.Rounded.PictureInPictureAlt, "Picture in picture", size = 22.dp, onTap = shrink)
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
    else Box(Modifier.size(52.dp, 44.dp).tap { open = true; touched() }.semantics { contentDescription = "Speed" }, Alignment.Center) { Text(Films.name(reel.speed), style = Type.subheadline.copy(fontWeight = FontWeight.SemiBold)) }
    GlassMenu(open, { open = false }) { for (speed in Films.speeds) MenuItem(Films.name(speed), chosen = speed == reel.speed) { reel.run(speed); open = false; touched() } }
}
@Composable private fun Subtitles(reel: Reel, touched: () -> Unit) = Box {
    val texts = reel.texts
    if (texts.isEmpty()) return@Box
    var open by remember { mutableStateOf(false) }
    IconTap(Icons.Rounded.ClosedCaption, "Subtitles", size = 23.dp) { open = true; touched() }
    GlassMenu(open, { open = false }) {
        MenuItem("Off", chosen = texts.none { it.isOn }) { reel.show(null); open = false; touched() }
        for (words in texts) MenuItem(words.name, chosen = words.isOn) { reel.show(words); open = false; touched() }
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
        Text(reel.title ?: file.nameWithoutExtension, style = Type.title3, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        reel.artist?.let { Text(it, style = Type.subheadline, color = Theme.second, maxLines = 1, overflow = TextOverflow.Ellipsis) }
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

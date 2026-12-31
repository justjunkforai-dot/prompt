package com.transformer.anyformat.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.view.TextureView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.AppError
import com.transformer.anyformat.core.Cut
import com.transformer.anyformat.core.Media
import com.transformer.anyformat.core.Native
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Quality
import com.transformer.anyformat.core.Vault
import com.transformer.anyformat.core.still
import com.transformer.anyformat.core.told
import com.transformer.anyformat.music.Player
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Knows a recording and which part of it is wanted. */
@Stable class CutModel(val file: File) {
    var cut by mutableStateOf(Cut(0.0)); private set
    var time by mutableDoubleStateOf(0.0); private set
    var isPlaying by mutableStateOf(false); private set
    /** How loud it is from start to end, from 0 to 1. */
    var bars by mutableStateOf(FloatArray(0)); private set
    val frames = mutableStateListOf<ImageBitmap>()
    var isVideo by mutableStateOf(false); private set
    var hasSound by mutableStateOf(false); private set
    var shape by mutableStateOf(1f); private set
    var isReady by mutableStateOf(false); private set
    var problem by mutableStateOf<String?>(null); private set
    /** What plays it. The cutting itself doesn't need it. */
    var reel: Reel? = null
        set(value) { field = value; isPlaying = false; value?.seek((time * 1000).toLong()) }
    private val scratch = Paths.fresh()

    suspend fun load() {
        if (isReady || problem != null) return
        try {
            val info = withContext(Dispatchers.IO) { Native.probe(file.path) }
            if (info == null || !info.hasVideo && !info.hasAudio) throw AppError("There's no sound or picture in this file.")
            cut = Cut.of(info.duration)
            if (cut.length < Cut.LEAST * 2) throw AppError("This is too short to be cut.")
            isVideo = info.hasVideo
            hasSound = info.hasAudio
            if (info.width > 0 && info.height > 0) shape = info.width.toFloat() / info.height
            isReady = true
            if (isVideo) film() else bars = withContext(Dispatchers.IO) { runCatching { Waves.of(file) }.getOrNull() } ?: FloatArray(Waves.BARS) { 0.3f }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = e.told }
    }

    /** A few pictures from start to end. */
    private suspend fun film() = withContext(Dispatchers.IO) {
        val reader = MediaMetadataRetriever()
        try {
            runCatching { reader.setDataSource(file.path) }
            for (n in 0 until FRAMES) {
                val place = (n + 0.5) * cut.length / FRAMES
                val found = runCatching { reader.getScaledFrameAtTime((place * 1_000_000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST_SYNC, (HIGH * max(1f, shape)).toInt(), (HIGH * max(1f, 1 / shape)).toInt()) }.getOrNull() ?: drawn(place) ?: break
                withContext(Dispatchers.Main) { if (n == 0) shape = found.width.toFloat() / found.height; frames += found.asImageBitmap() }
            }
        } finally { runCatching { reader.release() } }
    }
    /** Kinds of video that Android doesn't know. */
    private suspend fun drawn(place: Double): Bitmap? {
        val picture = File(scratch, "frame.jpg")
        try { Paths.cleaningUp { Media.still(file, place, picture) } } catch (e: CancellationException) { throw e } catch (_: Exception) { return null }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(picture.path, it) }
        return BitmapFactory.decodeFile(picture.path, BitmapFactory.Options().apply { inSampleSize = max(1, min(bounds.outWidth, bounds.outHeight) / HIGH) })
    }
    /** Only to look at. What's cut is the file itself. */
    suspend fun copy(): File? {
        val copy = File(scratch, if (isVideo) "preview.mp4" else "preview.m4a")
        return try { withContext(Dispatchers.IO) { Paths.cleaningUp { Media.convert(file, copy, copy.extension, Quality.small) } }; copy.takeIf { it.length() > 0 } } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }

    fun passed(now: Double) {
        if (!isPlaying) return
        time = min(now, cut.end)
        // The part is over, or the file itself.
        if (now >= cut.end - 0.02 || reel?.hasEnded == true) { stop(); seek(cut.start) }
    }
    fun toggle() {
        if (isPlaying) return stop()
        val reel = reel ?: return
        if (time < cut.start || time > cut.end - 0.1) seek(cut.start)
        isPlaying = true
        reel.player.play()
    }
    private fun stop() { reel?.player?.pause(); isPlaying = false }
    fun seek(place: Double) { time = place.coerceIn(0.0, cut.length); reel?.seek((time * 1000).toLong()) }

    /** The picture follows the end that's being moved. */
    fun setStart(place: Double) { stop(); cut = cut.startAt(place); seek(cut.start) }
    fun setEnd(place: Double) { stop(); cut = cut.endAt(place); seek(max(cut.start, cut.end - 0.05)) }
    fun close() { stop(); reel = null; App.scope.launch(Dispatchers.IO) { scratch.deleteRecursively() } }

    private companion object { const val FRAMES = 10; const val HIGH = 200 }
}

/** Cuts a part out of a video or a sound. */
@Composable fun CutScreen(file: File, leave: () -> Unit) {
    val model = remember { CutModel(file) }
    LaunchedEffect(Unit) { model.load() }
    DisposableEffect(Unit) { onDispose { model.close() } }
    var asksRingtone by remember { mutableStateOf(false) }
    Frame(file.name, leave, word = "Cancel") { room ->
        val problem = model.problem
        when {
            problem != null -> Notice(Icons.Rounded.ContentCut, problem)
            !model.isReady -> Busy("Opening…")
            else -> BoxWithConstraints(Modifier.fillMaxSize().padding(room.with(16.dp, top = 8.dp))) {
                if (maxHeight < 420.dp && maxWidth > 560.dp) Row(Modifier.fillMaxSize(), Arrangement.spacedBy(20.dp)) {
                    Stage(model, true, Modifier.weight(1.25f).fillMaxHeight())
                    CutOptions(model, Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), leave) { asksRingtone = true }
                } else {
                    // Without a picture, everything stands together in the middle.
                    val high = maxHeight
                    Column(Modifier.align(Alignment.TopCenter).widthIn(max = 700.dp).fillMaxSize().then(if (model.isVideo && high > 640.dp) Modifier else Modifier.verticalScroll(rememberScrollState())), Arrangement.spacedBy(18.dp, if (model.isVideo) Alignment.Top else Alignment.CenterVertically)) {
                        Stage(model, false, if (!model.isVideo) Modifier.padding(top = 24.dp) else if (high > 640.dp) Modifier.weight(1f) else Modifier.height(440.dp))
                        CutOptions(model, Modifier.fillMaxWidth(), leave) { asksRingtone = true }
                    }
                }
            }
        }
    }
    if (asksRingtone) Alert("Make a ringtone", "A ringtone lasts 30 seconds at most, so it's made from the first 30 seconds of what you chose.\n\nOnly you can set it: in the phone's settings under Sound, Ringtone. " +
        if (Vault.holds(file)) "Move the finished file out of Private first." else if (Ringtones.hasShelf) "It's in the list there as soon as it's made." else "Choose the finished file from Download/Transformer there.", { asksRingtone = false },
        buttons = listOf(AlertButton("Make it", strong = true) { Library.ringtone(file, model.cut); leave() }, AlertButton("Cancel")))
}

// MARK: Seeing and choosing

@Composable private fun Stage(model: CutModel, isFlat: Boolean, modifier: Modifier) = Column(modifier, Arrangement.spacedBy(if (isFlat) 10.dp else 16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
    val context = LocalContext.current
    var source by remember { mutableStateOf(model.file) }
    val reel = remember(source) { Reel(context, source, emptyList(), begins = false) }
    DisposableEffect(reel) { Player.pause(); model.reel = reel; onDispose { model.reel = null; reel.release() } }
    if (reel.hasFailed && source == model.file) LaunchedEffect(reel) { model.copy()?.let { source = it } }
    LaunchedEffect(reel, model.isPlaying) { while (model.isPlaying) withFrameMillis { model.passed(reel.player.currentPosition / 1000.0) } }
    if (model.isVideo) Film(model, reel, Modifier.weight(1f))
    CutStrip(model, if (isFlat) 52.dp else if (model.isVideo) 58.dp else 120.dp)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Stepper("Start", model.cut.start, model::setStart)
        Box(Modifier.size(60.dp).glass(30.dp), Alignment.Center) { IconTap(if (model.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (model.isPlaying) "Pause" else "Play", Modifier.testTag("cut-play"), 32.dp, 60.dp, onTap = model::toggle) }
        Stepper("End", model.cut.end, model::setEnd)
    }
    Now(model)
}
@Composable private fun Now(model: CutModel) = Text("${Cut.text(model.cut.duration)} chosen · now at ${Cut.text(model.time)}", Modifier.testTag("cut-chosen"), style = Type.footnote, color = Theme.second, maxLines = 1)

@Composable private fun Film(model: CutModel, reel: Reel, modifier: Modifier) = BoxWithConstraints(modifier.fillMaxWidth(), Alignment.Center) {
    val ratio = if (reel.size.width > 0 && reel.size.height > 0) reel.size.width.toFloat() / reel.size.height else model.shape
    Box(Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = maxWidth / maxHeight > ratio).clip(RoundedCornerShape(18.dp)).background(Color.White.copy(0.06f)).tap(scale = 0.99f, onTap = model::toggle).semantics { contentDescription = if (model.isPlaying) "Pause" else "Play" }) {
        AndroidView({ TextureView(it) }, Modifier.fillMaxSize(), onRelease = { reel.player.clearVideoTextureView(it) }) { reel.player.setVideoTextureView(it) }
        // Until it plays, or if it never does, the nearest small picture shows the place.
        val fade by animateFloatAsState(if (reel.hasPicture) 0f else 1f, Motion.fade(), label = "still")
        val near = model.frames.getOrNull((model.time / model.cut.length * model.frames.size).toInt().coerceIn(0, max(0, model.frames.size - 1)))
        if (fade > 0f && near != null) Image(near, null, Modifier.fillMaxSize().graphicsLayer { alpha = fade }, contentScale = ContentScale.Crop)
    }
}

/** A tenth of a second at a time. */
@Composable private fun Stepper(name: String, value: Double, set: (Double) -> Unit) = Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Text(name, style = Type.caption, color = Theme.second)
    Text(Cut.text(value), Modifier.testTag("cut-$name"), style = Type.body.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((icon, word, by) in listOf(Triple(Icons.Rounded.Remove, "earlier", -0.1), Triple(Icons.Rounded.Add, "later", 0.1)))
            Box(Modifier.pane(12.dp)) { IconTap(icon, "$name a little $word", size = 18.dp) { Feel.tick(); set(value + by) } }
    }
}

// MARK: What to do with it

@Composable private fun CutOptions(model: CutModel, modifier: Modifier, leave: () -> Unit, ringtone: () -> Unit) = Column(modifier.padding(bottom = 4.dp), Arrangement.spacedBy(12.dp)) {
    var isExact by remember { mutableStateOf(false) }
    var isSilent by remember { mutableStateOf(false) }
    val silences = isSilent && model.isVideo && model.hasSound
    Column(Modifier.fillMaxWidth().pane(18.dp)) {
        SwitchRow("Exact cut", "Starts and ends exactly here, but takes longer. Otherwise it's cut as closely as possible without losing any quality.", isExact, "cut-exact") { isExact = it }
        if (model.isVideo && model.hasSound) SwitchRow("Remove the sound", null, isSilent, "cut-silent") { isSilent = it }
    }
    SilverButton("Save as a new file", Modifier.fillMaxWidth().testTag("cut-save"), enabled = !model.cut.isWhole || silences) { Library.cut(model.file, model.cut, isExact, !silences); leave() }
    if (model.isVideo) GlassButton("Save this picture", Modifier.fillMaxWidth()) { Library.still(model.file, model.time); leave() }
    if (model.hasSound) GlassButton("Make a ringtone", Modifier.fillMaxWidth(), onTap = ringtone)
}

// MARK: The strip

private val GRIP = 18.dp

/** The whole recording from left to right, with a handle at each end of the chosen part. */
@Composable private fun CutStrip(model: CutModel, high: Dp) = BoxWithConstraints(Modifier.fillMaxWidth().height(high).systemGestureExclusion()) {
    val room = maxWidth - GRIP * 2
    fun DrawScope.x(time: Double) = (time / model.cut.length).toFloat() * (size.width - GRIP.toPx() * 2) + GRIP.toPx()
    Box(Modifier.fillMaxSize().pointerInput(model) {
        val grip = GRIP.toPx()
        val wide = size.width - grip * 2
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            fun x(time: Double) = (time / model.cut.length).toFloat() * wide + grip
            val toStart = abs(down.position.x - (x(model.cut.start) - grip / 2))
            val toEnd = abs(down.position.x - (x(model.cut.end) + grip / 2))
            // Wider for the finger than for the eye.
            val reach = 24.dp.toPx()
            val isStart = toStart <= reach && toStart <= toEnd
            val isEnd = !isStart && toEnd <= reach
            fun look(at: Float) = model.seek((at - grip) / wide * model.cut.length)
            if (isStart || isEnd) Feel.tick() else look(down.position.x)
            // Where the handle would be if it could be anywhere.
            var place = if (isStart) model.cut.start else model.cut.end
            var last = down.position.x
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                if (change.position.x != last) {
                    // Further away from the strip it moves more slowly, to be more precise.
                    val pace = Cut.pace((change.position.y - down.position.y).toDp().value.toDouble())
                    place += (change.position.x - last) / wide * model.cut.length * pace
                    last = change.position.x
                    if (isStart) model.setStart(place) else if (isEnd) model.setEnd(place) else look(last)
                }
                change.consume()
            }
        }
    }.drawBehind {
        val grip = GRIP.toPx()
        val wide = size.width - grip * 2
        clipRect(grip, 0f, size.width - grip, size.height) {
            drawRect(Color.White.copy(0.08f))
            if (model.isVideo) picture(model.frames, grip, wide) else wave(model.bars, grip, wide)
        }
        val from = x(model.cut.start)
        val to = x(model.cut.end)
        drawRect(Color.Black.copy(0.62f), Offset(grip, 0f), Size(from - grip, size.height))
        drawRect(Color.Black.copy(0.62f), Offset(to, 0f), Size(grip + wide - to, size.height))
        val line = 3.dp.toPx()
        val corner = CornerRadius(8.dp.toPx())
        drawRoundRect(Color.White, Offset(from - grip + line / 2, line / 2), Size(to - from + grip * 2 - line, size.height - line), corner, Stroke(line))
        for ((at, way) in arrayOf(from - grip to -1, to to 1)) {
            drawRoundRect(Color.White, Offset(at, 0f), Size(grip, size.height), corner)
            // Towards the side it opens to.
            val tip = Offset(at + grip / 2 + way * 2.dp.toPx(), size.height / 2)
            for (side in intArrayOf(-1, 1)) drawLine(Color.Black, tip, tip + Offset(-way * 4.dp.toPx(), side * 8.dp.toPx()), 2.5.dp.toPx(), StrokeCap.Round)
        }
        drawRoundRect(Color.White, Offset(x(model.time) - line / 2, 0f), Size(line, size.height), CornerRadius(line))
    })
    // For fingers there's the strip itself; these are for screen readers.
    for ((name, isStart) in listOf("Start" to true, "End" to false)) {
        val value = if (isStart) model.cut.start else model.cut.end
        Box(Modifier.offset { IntOffset(((room * (value / model.cut.length).toFloat()) + if (isStart) (-13).dp else GRIP - 13.dp).roundToPx(), 0) }.width(44.dp).fillMaxHeight().testTag("cut-handle-$name").semantics {
            contentDescription = name
            stateDescription = Cut.text(value)
            progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), 0f..model.cut.length.toFloat())
            setProgress { to -> if (isStart) model.setStart(to.toDouble()) else model.setEnd(to.toDouble()); true }
        })
    }
}
private fun DrawScope.picture(frames: List<ImageBitmap>, left: Float, wide: Float) {
    val step = wide / 10
    for ((n, frame) in frames.withIndex()) {
        val scale = max(step / frame.width, size.height / frame.height)
        val part = IntSize(min(frame.width, (step / scale).roundToInt()), min(frame.height, (size.height / scale).roundToInt()))
        drawImage(frame, IntOffset((frame.width - part.width) / 2, (frame.height - part.height) / 2), part, IntOffset((left + n * step).roundToInt(), 0), IntSize(step.roundToInt() + 1, size.height.roundToInt()))
    }
}
private fun DrawScope.wave(bars: FloatArray, left: Float, wide: Float) {
    if (bars.isEmpty()) return
    val step = wide / bars.size
    val most = size.height - 20.dp.toPx()
    for (n in bars.indices) {
        val high = max(step, bars[n] * most)
        drawRoundRect(Color(0xFFC9CBD0), Offset(left + n * step + step * 0.16f, (size.height - high) / 2), Size(step * 0.68f, high), CornerRadius(step))
    }
}

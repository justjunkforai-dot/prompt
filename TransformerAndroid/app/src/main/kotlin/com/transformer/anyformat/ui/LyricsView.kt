package com.transformer.anyformat.ui

import android.graphics.RenderEffect
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.transformer.anyformat.core.told
import com.transformer.anyformat.music.Equalizer
import com.transformer.anyformat.music.Lyrics
import com.transformer.anyformat.music.Music
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The lyrics that were asked for lately. */
internal object Words {
    /** Tests answer in place of the internet. */
    var stub: ((Tune) -> Lyrics)? = null
    private val known = object : LinkedHashMap<String, Lyrics>(16, 0.75f, true) { override fun removeEldestEntry(eldest: Map.Entry<String, Lyrics>) = size > 40 }
    fun ready(tune: Tune): Lyrics? = known[tune.id]
    suspend fun of(tune: Tune): Lyrics = known[tune.id] ?: (stub?.invoke(tune) ?: Music.lyrics(tune)).also { known[tune.id] = it }
    fun keep(tune: Tune, lyrics: Lyrics) { known[tune.id] = lyrics }
    fun forget() = known.clear()
}

/** The words of the song. The area goes down to the lower edge of the screen; the last [low] of it belong to the controls, until they've stepped aside. */
@Composable internal fun LyricsView(tune: Tune, low: Dp, quiet: () -> Float, pulls: NestedScrollConnection, touched: () -> Unit) {
    var turn by remember { mutableIntStateOf(0) }
    var problem by remember(tune.id, turn) { mutableStateOf<String?>(null) }
    var lyrics by remember(tune.id) { mutableStateOf(Words.ready(tune)) }
    LaunchedEffect(tune.id, turn) {
        if (lyrics != null) return@LaunchedEffect
        if (tune.isLive) { lyrics = Lyrics(emptyList(), false); return@LaunchedEffect }
        try { lyrics = Words.of(tune) } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = e.told }
    }
    val found = lyrics
    var sharing by remember { mutableStateOf<LyricsShare?>(null) }
    fun share(lines: List<LyricLine>, n: Int) { if (!lines[n].isDots && lines[n].text.isNotBlank()) { Feel.land(); sharing = LyricsShare(tune, lines, n) } }
    Box(Modifier.fillMaxSize().testTag("lyrics")) {
        if (problem != null) Said(problem!!, low) { GlassButton("Try again") { turn++ } }
        else if (found == null) Waiting(Modifier.padding(bottom = low))
        else if (found.lines.none { it.text.isNotBlank() }) Said("No lyrics were found for this one.", low)
        else if (found.timed) Sung(found, low, quiet, touched, ::share)
        else Read(found, low, quiet, pulls, touched, ::share)
    }
    sharing?.let { Sheet({ sharing = null }, "Share lyrics") { LyricsSharing(it) } }
}

@Composable private fun Said(text: String, low: Dp, more: @Composable () -> Unit = {}) = Column(Modifier.fillMaxSize().padding(bottom = low, start = 24.dp, end = 24.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
    Icon(Icons.Rounded.Lyrics, null, Modifier.size(38.dp), Color.White.copy(0.4f))
    Text(text, color = Color.White.copy(0.62f), style = Type.subheadline, textAlign = TextAlign.Center, maxLines = 5, overflow = TextOverflow.Ellipsis)
    more()
}

/** The shape of lines that are on their way. */
@Composable private fun Waiting(modifier: Modifier) = Spacer(modifier.fillMaxSize().semantics { contentDescription = "Loading" }.shimmer().drawBehind {
    val high = 26.dp.toPx()
    var y = size.height * 0.16f
    for ((n, part) in WIDTHS.withIndex()) {
        if (y + high > size.height) break
        drawRoundRect(Color.White, Offset(12.dp.toPx(), y), Size((size.width - 24.dp.toPx()) * part, high), CornerRadius(9.dp.toPx()), alpha = 0.16f * (1 - n * 0.12f))
        y += high * if (n % 2 == 0) 1.4f else 2.1f
    }
})
private val WIDTHS = listOf(0.86f, 0.48f, 0.92f, 0.62f, 0.74f, 0.4f, 0.8f)

/** Fades out what's near the upper and the lower edge. The lower one sinks to the end of the screen when the controls go. */
private fun Modifier.fades(low: Dp, quiet: () -> Float): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
    val open = size.height - low.toPx()
    val top = open * 0.07f
    val band = open * 0.22f
    val above = Brush.verticalGradient(listOf(Color.Transparent, Color.Black), 0f, top)
    val below = Brush.verticalGradient(listOf(Color.Black, Color.Transparent), 0f, band)
    onDrawWithContent {
        drawContent()
        drawRect(above, size = Size(size.width, top), blendMode = BlendMode.DstIn)
        val edge = mix(open, size.height, quiet())
        translate(0f, edge - band) { drawRect(below, size = Size(size.width, band + 1), blendMode = BlendMode.DstIn) }
        if (edge < size.height) drawRect(Color.Black, Offset(0f, edge), Size(size.width, size.height - edge), blendMode = BlendMode.Clear)
    }
}

/** Lyrics without times: just to read. */
@Composable private fun Read(lyrics: Lyrics, low: Dp, quiet: () -> Float, pulls: NestedScrollConnection, touched: () -> Unit, held: (List<LyricLine>, Int) -> Unit) {
    val lines = remember(lyrics) { LyricLine.from(lyrics) }
    LazyColumn(Modifier.fillMaxSize().fades(low, quiet).nestedScroll(pulls).pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(); touched() } } }, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 26.dp, bottom = low + 90.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        itemsIndexed(lines) { n, line -> Text(line.text.trim(), Modifier.fillMaxWidth().pointerInput(line) { detectTapGestures(onLongPress = { held(lines, n) }) }
            .semantics { if (line.text.isNotBlank()) onLongClick("Share lyrics") { held(lines, n); true } }, Color.White.copy(0.92f), style = Type.title3.copy(textDirection = TextDirection.Content)) }
        lyrics.from?.let { item { Text("Lyrics from $it", Modifier.padding(top = 18.dp), Color.White.copy(0.4f), style = Type.caption) } }
    }
}

/** Lyrics that know when they're sung. */
@Composable private fun Sung(lyrics: Lyrics, low: Dp, quiet: () -> Float, touched: () -> Unit, held: (List<LyricLine>, Int) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().fades(low, quiet)) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val u = density.density
    val wide = constraints.maxWidth
    val room = constraints.maxHeight - low.value * u
    // On screens that lie down there's only place for a few lines.
    val letters = if (maxHeight - low < 330.dp) 25 else if (maxWidth > 520.dp) 36 else 31
    val measurer = rememberTextMeasurer(0)
    val lines = remember(lyrics) { LyricLine.from(lyrics) }
    val flow by produceState<LyricFlow?>(null, lines, wide, room, letters, density.fontScale) {
        val style = Type.title.copy(fontSize = letters.sp, lineHeight = (letters * 1.21f).sp, letterSpacing = (-0.4).sp, textDirection = TextDirection.Content)
        val limits = Constraints.fixedWidth((wide - 2 * PAD * u).toInt().coerceAtLeast(1))
        // Setting a whole song in type takes longer than a picture may take.
        val texts = withContext(Dispatchers.Default) { lines.map { if (it.isDots) null else measurer.measure(it.text, style, constraints = limits) } }
        value = LyricFlow(lines, texts, PAD * u, 30 * u, room, u).apply { begin(LyricLine.current(lines, Player.now)) }
    }
    flow?.let { Lines(it, lyrics.from, touched, held) }
}
private const val PAD = 12f

@Composable private fun Lines(flow: LyricFlow, from: String?, touched: () -> Unit, held: (List<LyricLine>, Int) -> Unit) {
    val lines = flow.lines
    // Nobody reads along behind a dark screen.
    val isSeen by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val runs = Player.isOpen && isSeen.isAtLeast(Lifecycle.State.STARTED)
    LaunchedEffect(flow) { flow.run() }
    LaunchedEffect(flow, runs, Player.isPlaying) {
        while (runs) {
            val now = Player.now
            val line = LyricLine.current(lines, now)
            flow.follow(line)
            // Sleeps until the next one begins; but somebody may jump to another place in between.
            val next = lines.getOrNull(line + 1)?.start ?: Double.MAX_VALUE
            delay(((next - 0.22 - now) / Player.speed.coerceAtLeast(0.1f) * 1000).coerceIn(8.0, if (Player.isPlaying) 120.0 else 200.0).toLong())
        }
    }
    var touches by remember { mutableIntStateOf(0) }
    // It finds its way back by itself, but not while the song waits.
    LaunchedEffect(flow.isFree, touches, Player.isPlaying) { if (flow.isFree && Player.isPlaying) { delay(3800); flow.back() } }
    val decay = rememberSplineBasedDecay<Float>()
    val fling = remember(flow, decay) { object : FlingBehavior {
        override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
            var before = 0f
            AnimationState(0f, initialVelocity).animateDecay(decay) { scrollBy(value - before); before = value; if (flow.isBeyond) cancelAnimation() }
            flow.rest()
            touches++
            return 0f
        }
    } }
    val scroll = remember(flow) { ScrollableState { by -> flow.drag(by); touches++; by } }
    LaunchedEffect(scroll.isScrollInProgress) { if (scroll.isScrollInProgress) touched() }

    val tell by rememberUpdatedState(touched)
    val isDots = lines.getOrNull(flow.current)?.isDots == true
    Ticks(isDots && runs && Player.isPlaying)
    // A tap beside the lines, or below the last one, brings the buttons back.
    Box(Modifier.fillMaxSize().scrollable(scroll, Orientation.Vertical, flingBehavior = fling).pointerInput(Unit) { detectTapGestures { tell() } }.smooth()) {
        for (n in flow.first..flow.last) key(n) {
            val line = lines[n]
            val tap = { touched(); flow.back(); Player.seek(line.start + 0.01); Feel.tap(); if (!Player.isPlaying) Player.resume() }
            if (line.isDots) Dots(flow, n, tap) else Line(flow, n, tap) { touched(); held(lines, n) }
        }
        if (from != null && flow.last == lines.lastIndex) Text("Lyrics from $from", Modifier.graphicsLayer { translationY = flow.y(lines.lastIndex) + flow.height(lines.lastIndex) + 12.dp.toPx(); alpha = 0.4f }.padding(horizontal = PAD.dp), style = Type.caption)
    }
}

@Composable private fun Line(flow: LyricFlow, n: Int, onTap: () -> Unit, onHold: () -> Unit) {
    val text = flow.texts[n] ?: return
    val source = remember { MutableInteractionSource() }
    val isPressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(if (isPressed) 1f else 0f, fade(160), label = "press")
    val right = remember(text) { isFromTheRight(flow.lines[n].text) }
    val light = remember(text) { if (Build.VERSION.SDK_INT >= 31) LineLight(flow, n, right) else null }
    Box(Modifier.layout { what, limits ->
        val made = what.measure(Constraints.fixed(limits.maxWidth, flow.height(n).roundToInt()))
        layout(made.width, made.height) { made.placeWithLayer(0, 0) {
            translationY = flow.y(n)
            transformOrigin = if (right) FromRight else FromLeft
            scaleX = flow.size(n); scaleY = scaleX
            alpha = max(flow.light(n), 0.5f * press)
            // Always a layer of its own: Android leaves one out for a picture when it becomes one inside of another, like the one that fades the edges.
            compositingStrategy = CompositingStrategy.Offscreen
            if (Build.VERSION.SDK_INT >= 31) renderEffect = light?.effect(density, press > 0)
        } }
    }.combinedClickable(source, null, role = Role.Button, onClickLabel = "Play from here", onLongClickLabel = "Share lyrics", onLongClick = onHold, hapticFeedbackEnabled = false, onClick = onTap).semantics { contentDescription = flow.lines[n].text }.drawBehind {
        if (press > 0) drawRoundRect(Color.White, Offset(0f, 4.dp.toPx()), Size(size.width, size.height - 8.dp.toPx()), CornerRadius(14.dp.toPx()), alpha = 0.13f * press)
        drawText(text, Color.White, Offset(flow.pad, flow.pad))
    })
}
private val FromLeft = TransformOrigin(0f, 0.5f)
private val FromRight = TransformOrigin(1f, 0.5f)

/** Blur far from the line that's sung, and light that runs through it when its turn comes. */
@RequiresApi(31) private class LineLight(private val flow: LyricFlow, private val n: Int, private val right: Boolean) {
    private var hazes: Hazes? = null
    private var sweep: Any? = null
    private var shown: RenderEffect? = null
    private var wrapped: androidx.compose.ui.graphics.RenderEffect? = null
    fun effect(density: Float, isPressed: Boolean): androidx.compose.ui.graphics.RenderEffect? {
        val haze = if (isPressed) null else (hazes ?: Hazes(density).also { hazes = it }).of(flow.haze(n))
        val part = flow.lit(n)
        val now = if (Build.VERSION.SDK_INT < 33 || part >= 1f || Frames.still) haze else {
            val shader = sweep as SweepShader? ?: SweepShader().also { it.fit(flow.texts[n]!!, flow.pad, density, right); sweep = it }
            shader.effect(part).let { if (haze == null) it else RenderEffect.createChainEffect(it, haze) }
        }
        if (now !== shown) { shown = now; wrapped = now?.asComposeRenderEffect() }
        return wrapped
    }
}

/** Three dots that fill while nobody sings, breathe, and burst when it goes on. */
@Composable private fun Dots(flow: LyricFlow, n: Int, onTap: () -> Unit) {
    val line = flow.lines[n]
    Spacer(Modifier.layout { what, limits ->
        val made = what.measure(Constraints.fixed(limits.maxWidth, flow.height(n).roundToInt()))
        layout(made.width, made.height) { made.placeWithLayer(0, 0) { translationY = flow.y(n); alpha = flow.light(n); compositingStrategy = CompositingStrategy.ModulateAlpha } }
    }.clickable(null, null, enabled = flow.current == n, onClickLabel = "Play from here", onClick = onTap).semantics { contentDescription = "Music" }.drawBehind {
        Frames.time
        val now = Player.now
        val left = ((line.end ?: line.start) - now).toFloat()
        val part = ((now - line.start) / ((line.end ?: line.start) - line.start)).toFloat().coerceIn(0f, 1f)
        val breath = if (Frames.still) 1f else 1 + 0.085f * sin(now.toFloat() * 1.85f)
        val grown = when { left < 0.35f -> 1.22f * max(0f, left / 0.35f).let { it * it * (3 - 2 * it) }; left < 0.9f -> mix(breath, 1.22f, (0.9f - left) / 0.55f); else -> breath }
        val big = 13.dp.toPx(); val gap = 9.dp.toPx()
        val middle = Offset(flow.pad + 1.5f * big + gap, size.height / 2)
        for (dot in 0..2) drawCircle(Color.White, big / 2 * grown, Offset(middle.x + (dot - 1) * (big + gap) * mix(1f, grown, 0.7f), middle.y), alpha = 0.28f + 0.72f * (part * 3.15f - dot).coerceIn(0f, 1f))
    })
}

/** Turns the singer down, so that somebody else can sing. A touch switches it on, a finger that goes up or down sets how much of the voice stays. */
@Composable internal fun SingControl(touched: () -> Unit) {
    val on = Equalizer.sings
    val part by animateFloatAsState(if (on) 1f else 0f, Springs.swap, label = "sing")
    var isHeld by remember { mutableStateOf(false) }
    val grip by animateFloatAsState(if (isHeld) 1.05f else 1f, Springs.touch, label = "held")
    var raw by remember { mutableFloatStateOf(0f) }
    Box(Modifier.testTag("sing").layout { what, _ ->
        val wide = 46.dp.roundToPx()
        val made = what.measure(Constraints.fixed(wide, mix(46.dp.toPx(), 168.dp.toPx(), part).roundToInt().coerceAtLeast(wide)))
        layout(made.width, made.height) { made.place(0, 0) }
    }.graphicsLayer { scaleX = grip; scaleY = grip; transformOrigin = TransformOrigin(1f, 1f); clip = true; shape = CircleShape }.background(Color.White.copy(0.16f))
        .drawBehind {
            if (part <= 0f) return@drawBehind
            val high = min(size.height, size.width + (size.height - size.width) * Equalizer.voice)
            drawRect(Color.White, Offset(0f, size.height - high), Size(size.width, high), alpha = 0.92f * part.coerceIn(0f, 1f))
        }
        .pointerInput(on) {
            if (on) detectVerticalDragGestures({ isHeld = true; raw = Equalizer.voice }, { isHeld = false }, { isHeld = false }) { change, by ->
                change.consume()
                raw -= by / 122.dp.toPx()
                val new = raw.coerceIn(0f, 1f)
                if ((new == 0f || new == 1f) && new != Equalizer.voice) Feel.tick()
                Equalizer.voice = new
                touched()
            }
        }
        .clickable(null, null, role = Role.Switch, onClickLabel = "Turns the singer down") { Feel.land(); touched(); Equalizer.sings = !Equalizer.sings }
        .semantics {
            contentDescription = "Sing"
            stateDescription = if (on) "Voice ${(Equalizer.voice * 100).roundToInt()} percent" else "Off"
            if (on) { progressBarRangeInfo = ProgressBarRangeInfo(Equalizer.voice, 0f..1f); setProgress { Equalizer.voice = it.coerceIn(0f, 1f); true } }
        }, Alignment.BottomCenter) {
        Icon(Icons.Rounded.Mic, null, Modifier.padding(bottom = 12.dp).size(22.dp), androidx.compose.ui.graphics.lerp(Color.White, Color.Black, part.coerceIn(0f, 1f)))
    }
}

package com.transformer.anyformat.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.music.Mix
import com.transformer.anyformat.music.Tune
import kotlin.math.roundToInt
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import com.transformer.anyformat.music.Player
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Fills its [modifier]'s size. [before] is shown until this one is there. */
@Composable fun CoverView(tune: Tune, modifier: Modifier = Modifier, radius: Dp = 10.dp, before: Tune? = null) = CoverPicture(tune, modifier, radius, before, tune.kind == "artist")

/** Artists are round everywhere, except on their own page. */
@Composable fun CoverPicture(tune: Tune, modifier: Modifier = Modifier, radius: Dp = 10.dp, before: Tune? = null, isRound: Boolean = false, hasEdge: Boolean = true) {
    val name = remember(tune.id, tune.art) { Covers.name(tune) }
    var isMissing by remember(name) { mutableStateOf(!Covers.mayExist(tune)) }
    Box(modifier.then(CoverElement(tune, name, before, radius, isRound, hasEdge) { isMissing = it })) { if (isMissing) Placeholder(tune, if (isRound) CircleShape else RoundedCornerShape(radius)) }
}

/** The covers of what comes next are fetched before anybody looks, so that the queue opens with all of them. */
@Composable internal fun CoversAhead() {
    val size = with(LocalDensity.current) { 46.dp.roundToPx() }
    LaunchedEffect(size) {
        snapshotFlow { Player.comingUp.take(9).map { it.tune } }.distinctUntilChanged().collectLatest { tunes ->
            // First comes what's on the screen.
            delay(1200)
            for (tune in tunes) Covers.load(tune, size)
        }
    }
}

private data class CoverElement(val tune: Tune, val name: String, val before: Tune?, val radius: Dp, val isRound: Boolean, val hasEdge: Boolean, val missing: (Boolean) -> Unit) : ModifierNodeElement<CoverNode>() {
    override fun create() = CoverNode(this)
    override fun update(node: CoverNode) = node.change(this)
    // The answer goes to the same place, whichever way it's written.
    override fun equals(other: Any?) = other is CoverElement && other.name == name && other.before?.id == before?.id && other.radius == radius && other.isRound == isRound && other.hasEdge == hasEdge
    override fun hashCode() = name.hashCode()
}

/** A picture that covers a place, whatever its shape. */
private class Print(private val image: ImageBitmap) : ShaderBrush() {
    override fun createShader(size: Size): Shader {
        val scale = maxOf(size.width / image.width, size.height / image.height)
        // Where only a strip of it fits, faces are in the upper part.
        val high = if (size.width > size.height * 1.4f) 0.2f else 0.5f
        return printed(image, android.graphics.Matrix().apply { setScale(scale, scale); postTranslate((size.width - image.width * scale) / 2, (size.height - image.height * scale) * high) })
    }
}

/** Draws a cover in one stroke, corners and all, and gets the picture itself. That way a row in a list costs no recomposition and no layer when its cover arrives. */
private class CoverNode(private var now: CoverElement) : Modifier.Node(), DrawModifierNode, LayoutAwareModifierNode {
    private var size = IntSize.Zero
    private var old: Print? = null
    private var new: Print? = null
    private val arrival = Animatable(1f)
    private var got = 0
    private var job: Job? = null
    /** The picture that was wanted is here, or there's none. */
    private var isDone = false

    fun change(next: CoverElement) {
        val same = next.name == now.name
        now = next
        if (!same) { got = 0; look() }
        invalidateDraw()
    }
    override fun onRemeasured(size: IntSize) {
        this.size = size
        // While it grows into something bigger, the picture it has will do until the next size begins.
        if (Covers.step(maxOf(size.width, size.height)) > got) look()
    }
    override fun onReset() { old = null; new = null; got = 0; isDone = false; job?.cancel(); job = null }
    override fun onDetach() { got = 0 }
    /** A row that comes back into sight is often the same one, in the same size: then nobody measures it again, and it has to ask for its picture by itself. */
    override fun onAttach() {
        if (!isDone) look() else if (old != null || arrival.value < 1f) coroutineScope.launch { arrival.snapTo(1f); old = null }
    }

    private fun look() {
        if (!isAttached || size.width == 0 || size.height == 0) return
        val wanted = maxOf(size.width, size.height)
        val tune = now.tune
        val say = now.missing
        got = Covers.step(wanted)
        job?.cancel()
        isDone = false
        Covers.ready(tune, wanted)?.let { isDone = true; show(it, new != null); return }
        (Covers.rough(tune) ?: now.before?.let(Covers::rough))?.let { show(it, new != null) }
        job = coroutineScope.launch {
            val found = Covers.load(tune, wanted)
            // The row may have gone while its cover was on the way.
            if (!isAttached) return@launch
            isDone = true
            if (found != null) show(found, true) else if (new == null) say(true)
        }
    }
    private fun show(image: ImageBitmap, softly: Boolean) {
        old = if (softly) new else null
        new = Print(image)
        invalidateDraw()
        coroutineScope.launch {
            if (softly) { arrival.snapTo(0f); arrival.animateTo(1f, tween(260)) } else arrival.snapTo(1f)
            old = null
        }
    }

    override fun ContentDrawScope.draw() {
        val corner = if (now.isRound) size.minDimension / 2 else minOf(now.radius.toPx(), size.minDimension / 2)
        val round = CornerRadius(corner, corner)
        val part = if (new == null) 0f else arrival.value
        if (part < 1f && old == null) drawRoundRect(ground, cornerRadius = round)
        if (part < 1f) old?.let { drawRoundRect(it, cornerRadius = round) }
        new?.let { drawRoundRect(it, cornerRadius = round, alpha = part) }
        drawContent()
        if (now.hasEdge) {
            val line = 0.6.dp.toPx()
            drawRoundRect(Color.White, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), CornerRadius(corner - line / 2, corner - line / 2), Stroke(line), 0.10f)
        }
    }
    private companion object { val ground = Color(0xFF232529) }
}

private fun symbol(tune: Tune): ImageVector = when (tune.kind) {
    "artist" -> Icons.Rounded.Mic
    "station" -> Icons.Rounded.Radio
    "playlist" -> Icons.AutoMirrored.Rounded.QueueMusic
    "album" -> Icons.Rounded.Album
    "video" -> Icons.Rounded.PlayCircle
    else -> Icons.Rounded.MusicNote
}

/** For what has no picture: quiet greys, a little different for everything, with the first letter of the name on them. */
@Composable private fun Placeholder(tune: Tune, shape: Shape) {
    val letter = remember(tune.title) { tune.title.trim().takeIf { it.isNotEmpty() }?.let { String(Character.toChars(it.codePointAt(0))) }?.takeIf { Character.isLetterOrDigit(it.codePointAt(0)) }?.uppercase() }
    val measurer = rememberTextMeasurer(1)
    val icon = rememberVectorPainter(symbol(tune))
    Box(Modifier.fillMaxSize().clip(shape).drawWithCache {
        val luck = tune.id.hashCode()
        val light = 0.21f + (luck and 7) * 0.012f
        val ground = Brush.linearGradient(listOf(Color(light, light, light + 0.012f), Color(light * 0.5f, light * 0.5f, light * 0.5f + 0.012f)), if (luck and 8 == 0) Offset.Zero else Offset(size.width, 0f), if (luck and 8 == 0) Offset(size.width, size.height) else Offset(0f, size.height))
        val text = letter?.let { measurer.measure(it, TextStyle(brush = Theme.silver, fontFamily = Letters, fontWeight = FontWeight.SemiBold, fontSize = (size.minDimension * 0.42f).toSp()), maxLines = 1) }
        val side = size.minDimension * 0.42f
        onDrawBehind {
            drawRect(ground)
            if (text != null) drawText(text, topLeft = Offset((size.width - text.size.width) / 2, (size.height - text.size.height) / 2), alpha = 0.62f)
            else translate((size.width - side) / 2, (size.height - side) / 2) { with(icon) { draw(Size(side, side), 0.55f, white) } }
        }
    })
}
private val white = ColorFilter.tint(Color.White)

/** The user's own [picture], or four covers together, or the first when there aren't that many. */
@Composable fun PlaylistCover(tunes: List<Tune>, modifier: Modifier = Modifier, radius: Dp = 10.dp, picture: String? = null) {
    if (picture != null) return CoverPicture(remember(picture) { ownCover(picture) }, modifier, radius)
    val pictures = remember(tunes) { tunes.asSequence().filter { it.art != null }.distinctBy(Covers::name).take(4).toList() }
    if (pictures.size < 4) return CoverPicture(pictures.firstOrNull() ?: tunes.firstOrNull() ?: nothing, modifier, radius)
    Layout({ for (tune in pictures) CoverPicture(tune, radius = 0.dp, hasEdge = false) }, modifier.clip(RoundedCornerShape(radius))) { parts, room ->
        val wide = room.maxWidth; val high = room.maxHeight
        val left = wide / 2; val top = high / 2
        val made = parts.mapIndexed { n, part -> part.measure(Constraints.fixed(if (n % 2 == 0) left else wide - left, if (n < 2) top else high - top)) }
        layout(wide, high) { made.forEachIndexed { n, one -> one.place(if (n % 2 == 0) 0 else left, if (n < 2) 0 else top) } }
    }
}
/** A picture of the user's own is loaded like any other cover. */
fun ownCover(picture: String) = Tune("playlist", "own", picture, "", art = picture)
private val nothing = Tune("playlist", "none", "", "")

/** The colours of a cover, once they're known. */
@Composable fun rememberShades(tune: Tune?): State<Covers.Shades?> = produceState(tune?.let(Covers::knownShades), tune?.let(Covers::name)) { value = tune?.let(Covers::knownShades) ?: tune?.let { Covers.shades(it) } }

/** Soft light in the colours of a cover. Drawn once: nothing in here moves. */
fun CacheDrawScope.glow(shades: Covers.Shades): DrawScope.(Float) -> Unit {
    val ground = Brush.linearGradient(listOf(shades.main, shades.main.dim(0.62f)), Offset.Zero, Offset(size.width * 0.3f, size.height))
    val right = Brush.radialGradient(listOf(shades.second, shades.second.copy(0f)), Offset(size.width * 1.02f, size.height * 0.12f), maxOf(1f, size.maxDimension * 0.75f))
    val left = Brush.radialGradient(listOf(shades.third.copy(0.75f), shades.third.copy(0f)), Offset(-size.width * 0.05f, size.height * 0.95f), maxOf(1f, size.maxDimension * 0.7f))
    return { alpha -> drawRect(ground, alpha = alpha); drawRect(right, alpha = alpha); drawRect(left, alpha = alpha) }
}
fun Color.dim(part: Float) = Color(red * part, green * part, blue * part, alpha)

/** How the three pictures of a mix lie: place of the middle, size and turn, all as parts of the side. The first is on top. */
private class Lying(val x: Float, val y: Float, val size: Float, val turn: Float)
private class Look(val icon: ImageVector, val places: List<Lying>)
private val looks = mapOf(
    // One in the middle, two that look past it.
    "weekly" to Look(Icons.Rounded.AutoAwesome, listOf(Lying(0.5f, 0.35f, 0.46f, 0f), Lying(0.25f, 0.34f, 0.35f, -9f), Lying(0.75f, 0.34f, 0.35f, 9f))),
    // New ones, straight from the press.
    "releases" to Look(Icons.Rounded.NewReleases, listOf(Lying(0.35f, 0.40f, 0.44f, 0f), Lying(0.50f, 0.33f, 0.44f, 0f), Lying(0.65f, 0.26f, 0.44f, 0f))),
    "fresh" to Look(Icons.Rounded.Bolt, listOf(Lying(0.36f, 0.36f, 0.48f, -7f), Lying(0.62f, 0.31f, 0.40f, 5f), Lying(0.80f, 0.40f, 0.34f, 14f))),
    // The same again and again.
    "repeat" to Look(Icons.Rounded.Repeat, listOf(Lying(0.5f, 0.36f, 0.46f, 0f), Lying(0.52f, 0.35f, 0.46f, 14f), Lying(0.48f, 0.35f, 0.46f, -14f))),
    // Old photographs in a drawer.
    "rediscover" to Look(Icons.Rounded.History, listOf(Lying(0.38f, 0.40f, 0.42f, 6f), Lying(0.66f, 0.30f, 0.42f, -10f), Lying(0.22f, 0.22f, 0.36f, -16f))),
)
private val usual = Look(Icons.Rounded.Layers, listOf(Lying(0.43f, 0.36f, 0.46f, -5f), Lying(0.60f, 0.31f, 0.46f, 7f), Lying(0.74f, 0.34f, 0.46f, 16f)))

/** Every mix starts somewhere else, so that two mixes with the same songs don't look the same. */
fun picturesOf(mix: Mix): List<Tune> {
    val all = mix.tunes.take(24).filter { it.art != null }.distinctBy(Covers::name)
    if (all.size <= 3) return all
    val start = mix.id.fold(0) { sum, c -> sum * 31 + c.code } and 0xffff
    return List(3) { all[(start + it) % all.size] }
}

/** Pictures of a mix, thrown on a table in their own colours. */
@Composable fun MixCover(mix: Mix, modifier: Modifier = Modifier, radius: Dp = 14.dp) {
    val front = remember(mix) { picturesOf(mix) }
    val look = looks[mix.id] ?: usual
    val shades by rememberShades(front.firstOrNull())
    val light by animateFloatAsState(if (shades != null) 1f else 0f, Motion.fade(), label = "light")
    val measurer = rememberTextMeasurer(2)
    val icon = rememberVectorPainter(look.icon)
    val shape = RoundedCornerShape(radius)
    Layout({
        // The last one lies at the bottom.
        for (n in front.indices.reversed()) CoverPicture(front[n], Modifier.graphicsLayer { rotationZ = look.places[n].turn; shadowElevation = 10.dp.toPx(); this.shape = RoundedCornerShape(10) }, radius = 6.dp)
    }, modifier.clip(shape).drawWithCache {
        val side = size.minDimension
        val colours = shades?.let { glow(it) }
        val fade = Brush.verticalGradient(0.42f to Color.Transparent, 1f to Color.Black.copy(0.62f))
        val room = side * 0.075f
        val mark = side * 0.105f
        val wide = (size.width - room * 2.6f - mark).roundToInt().coerceAtLeast(0)
        val style = TextStyle(Color.White, (side * 0.115f).toSp(), FontWeight.Bold, fontFamily = Letters, lineHeight = (side * 0.13f).toSp(), letterSpacing = (-side * 0.0015f).toSp())
        // Long titles get smaller before they get cut off.
        var title = measurer.measure(mix.title, style, TextOverflow.Ellipsis, maxLines = 2, constraints = Constraints(maxWidth = wide))
        if (title.hasVisualOverflow || title.lineCount > 1 && mix.title.length > 22) title = measurer.measure(mix.title, style.copy(fontSize = (side * 0.092f).toSp(), lineHeight = (side * 0.108f).toSp()), TextOverflow.Ellipsis, maxLines = 2, constraints = Constraints(maxWidth = wide))
        onDrawWithContent {
            drawRect(ground)
            colours?.invoke(this, light)
            drawContent()
            drawRect(fade)
            drawText(title, topLeft = Offset(room, size.height - room - title.size.height))
            translate(size.width - room - mark, size.height - room - mark - side * 0.012f) { with(icon) { draw(Size(mark, mark), 0.85f, white) } }
            val line = 0.7.dp.toPx()
            drawRoundRect(Theme.edge, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), CornerRadius(radius.toPx()), style = Stroke(line))
        }
    }) { parts, room ->
        val side = minOf(room.maxWidth, room.maxHeight)
        val places = front.indices.reversed().map { look.places[it] }
        val made = parts.mapIndexed { n, part -> (side * places[n].size).roundToInt().let { part.measure(Constraints.fixed(it, it)) } }
        layout(room.maxWidth, room.maxHeight) { made.forEachIndexed { n, one -> one.place((side * places[n].x - one.width / 2f + (room.maxWidth - side) / 2f).roundToInt(), (side * places[n].y - one.height / 2f).roundToInt()) } }
    }
}
private val ground = Color(0xFF1E1F23)

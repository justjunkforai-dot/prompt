package com.transformer.anyformat.ui

import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Where one is on some paper, and how close. Everything that moves is only read while drawing. */
@Stable class PaperState(val paper: Paper, private val density: Density, private val scope: CoroutineScope) {
    private val gap = with(density) { 10.dp.toPx() }
    private val isSingle = paper.pages.size == 1
    var zoom by mutableFloatStateOf(1f); private set
    var x by mutableFloatStateOf(0f); private set
    var y by mutableFloatStateOf(0f); private set
    private var view by mutableStateOf(Size.Zero)
    private var top = 0f
    private var bottom = 0f
    /** The pages below each other, as wide as the screen. Everything else is this times [zoom], plus [x] and [y]. */
    var boxes by mutableStateOf<List<Rect>>(emptyList()); private set
    private var content = Size.Zero
    var most = 5f; private set
    var isMoving by mutableStateOf(false); private set
    private var motion: Job? = null

    fun arrange(size: IntSize, top: Float, bottom: Float) {
        val new = Size(size.width.toFloat(), size.height.toFloat())
        if (new == view && top == this.top && bottom == this.bottom || size.width == 0 || size.height == 0) return
        val before = if (boxes.isEmpty()) null else part
        this.top = top
        this.bottom = bottom
        val room = max(1f, new.height - top - bottom)
        if (isSingle && !paper.isWhite) {
            val page = paper.pages[0]
            val scale = min(new.width / page.width, room / page.height).let { if (paper.moving != null || page.width < 200) min(it, 3 * density.density) else it }
            boxes = listOf(Rect(0f, 0f, page.width * scale, page.height * scale))
            content = Size(page.width * scale, page.height * scale)
            most = max(4f, paper.finest(0) / content.width * 2f)
        } else {
            // On a wide screen a page would be so big that nobody sees where they are.
            val width = min(new.width - 2 * gap, 860 * density.density)
            var y = 0f
            boxes = paper.pages.map { page -> val h = width * page.height / page.width; Rect(0f, y, width, y + h).also { y += h + gap } }
            content = Size(width, max(1f, y - gap))
            most = 6f
        }
        view = new
        x = middle(zoom)
        y = if (before == null || isSingle) ceiling(zoom) else ceiling(zoom) - before * travel(zoom)
        hold()
    }

    private fun middle(zoom: Float) = (view.width - content.width * zoom) / 2
    private fun travel(zoom: Float) = max(0f, content.height * zoom - (view.height - top - bottom))
    /** The [y] of the very beginning. */
    private fun ceiling(zoom: Float) = if (travel(zoom) > 0 || !isSingle || paper.isWhite) top else top + (view.height - top - bottom - content.height * zoom) / 2
    private fun nearestX(x: Float, zoom: Float) = if (content.width * zoom <= view.width) middle(zoom) else { val margin = if (paper.isWhite) gap else 0f; x.coerceIn(view.width - content.width * zoom - margin, margin) }
    private fun nearestY(y: Float, zoom: Float) = ceiling(zoom).let { y.coerceIn(it - travel(zoom), it) }
    private fun hold() { x = nearestX(x, zoom); y = nearestY(y, zoom) }

    /** How far down, 0 to 1. */
    val part: Float get() { val way = travel(zoom); return if (way <= 0) 0f else ((ceiling(zoom) - y) / way).coerceIn(0f, 1f) }
    val isLong: Boolean get() = travel(zoom) > view.height
    val current: Int get() {
        val middle = view.height * 0.4f
        return boxes.indexOfFirst { it.bottom * zoom + y > middle }.let { if (it < 0) boxes.lastIndex else it }
    }
    fun visible(n: Int): Boolean { val box = boxes.getOrNull(n) ?: return false; return box.bottom * zoom + y > 0 && box.top * zoom + y < view.height }
    fun place(n: Int): Rect { val box = boxes[n]; return Rect(box.left * zoom + x, box.top * zoom + y, box.right * zoom + x, box.bottom * zoom + y) }
    /** What's on the screen of a page, 0 to 1. */
    fun seen(n: Int): Rect {
        val place = place(n)
        return Rect(((0f - place.left) / place.width).coerceIn(0f, 1f), ((0f - place.top) / place.height).coerceIn(0f, 1f), ((view.width - place.left) / place.width).coerceIn(0f, 1f), ((view.height - place.top) / place.height).coerceIn(0f, 1f))
    }

    /** A finger moving there has something to move. Otherwise it's for whatever lies around this. */
    fun takes(way: Offset): Boolean {
        if (abs(way.x) <= abs(way.y)) return travel(zoom) > 0
        if (content.width * zoom <= view.width) return false
        return if (way.x > 0) x < nearestX(Float.MAX_VALUE, zoom) - 1 else x > nearestX(-Float.MAX_VALUE, zoom) + 1
    }

    fun reset() { motion?.cancel(); isMoving = false; zoom = 1f; x = middle(1f); y = ceiling(1f) }
    fun grab() { motion?.cancel(); isMoving = true }
    /** Beyond the edges everything gets heavier. */
    fun transform(centre: Offset, pan: Offset, factor: Float) {
        val wanted = zoom * factor
        val new = if (wanted < 1f && factor < 1f || wanted > most && factor > 1f) zoom * (1 + (factor - 1) * 0.35f) else wanted
        val growth = new / zoom
        x = centre.x - (centre.x - x) * growth
        y = centre.y - (centre.y - y) * growth
        zoom = new
        if (factor != 1f || content.width * zoom > view.width) x = heavy(x, pan.x, nearestX(x, zoom))
        if (factor != 1f || travel(zoom) > 0) y = heavy(y, pan.y, nearestY(y, zoom))
    }
    private fun heavy(at: Float, by: Float, nearest: Float) = at + if ((at - nearest) * by > 0) by * 0.35f else by
    fun release(velocity: Offset) = move {
        val target = zoom.coerceIn(1f, most)
        if (target != zoom || abs(x - nearestX(x, zoom)) > 0.5f || abs(y - nearestY(y, zoom)) > 0.5f) { glide(target, view.width / 2, view.height / 2); return@move }
        var last = Offset.Zero
        AnimationState(Offset.VectorConverter, Offset.Zero, velocity).animateDecay(splineBasedDecay(density)) {
            val step = value - last
            last = value
            val (nx, ny) = nearestX(x + step.x, zoom) to nearestY(y + step.y, zoom)
            if (abs(nx - x) < 0.01f && abs(ny - y) < 0.01f && step != Offset.Zero) cancelAnimation()
            x = nx
            y = ny
        }
    }
    private suspend fun glide(target: Float, cx: Float, cy: Float) {
        val (z0, x0, y0) = Triple(zoom, x, y)
        val x1 = nearestX(cx - (cx - x0) * target / z0, target)
        val y1 = nearestY(cy - (cy - y0) * target / z0, target)
        animate(0f, 1f, animationSpec = Motion.snappy()) { t, _ -> zoom = z0 + (target - z0) * t; x = x0 + (x1 - x0) * t; y = y0 + (y1 - y0) * t }
        zoom = target
        hold()
    }
    fun doubleTap(at: Offset) = move { glide(if (zoom > 1.05f) 1f else min(most, if (paper.isWhite) 2f else max(2.5f, view.height / content.height.coerceAtLeast(1f)).coerceAtMost(4f)), at.x, at.y) }
    fun scroll(by: Offset) { motion?.cancel(); x = nearestX(x + by.x, zoom); y = nearestY(y + by.y, zoom); isMoving = false }
    fun jump(part: Float) { motion?.cancel(); y = ceiling(zoom) - part.coerceIn(0f, 1f) * travel(zoom); isMoving = false }
    fun turnTo(page: Int) = move { val to = nearestY(top - boxes[page].top * zoom, zoom); animate(y, to, animationSpec = Motion.snappy()) { v, _ -> y = v } }
    private fun move(how: suspend () -> Unit) { motion?.cancel(); isMoving = true; motion = scope.launch { how(); isMoving = false } }
}

@Composable fun rememberPaperState(paper: Paper): PaperState { val density = LocalDensity.current; val scope = rememberCoroutineScope(); return remember(paper, density) { PaperState(paper, density, scope) } }

private class Patch(val page: Int, val part: Rect, val picture: ImageBitmap)

/** Shows paper: two fingers or a double tap zoom, one finger moves. What's looked at closely gets drawn again, sharp. */
@Composable fun PaperView(state: PaperState, label: String, modifier: Modifier = Modifier, room: PaddingValues = PaddingValues(0.dp), onTap: () -> Unit = {}) {
    val paper = state.paper
    val density = LocalDensity.current
    val pictures = remember(paper) { mutableStateMapOf<Int, ImageBitmap>() }
    var patches by remember(paper) { mutableStateOf<List<Patch>>(emptyList()) }
    val (top, bottom) = with(density) { room.calculateTopPadding().toPx() to room.calculateBottomPadding().toPx() }

    LaunchedEffect(state) {
        // What's on screen first, then what's next to it. The next one is only chosen when the last one is done, because meanwhile the finger has moved on.
        val broken = HashSet<Int>()
        fun next(): Int? {
            if (paper.moving != null || state.boxes.isEmpty()) return null
            val now = state.current
            return (listOf(now, now + 1, now - 1, now + 2, now - 2) + (now - 6..now + 6).filter(state::visible)).firstOrNull { it in state.boxes.indices && it !in pictures && it !in broken && (abs(it - now) <= 1 || state.visible(it) || !state.isMoving) }
        }
        while (true) {
            val n = snapshotFlow { next() }.first { it != null }!!
            val width = min(state.boxes[n].width.roundToInt(), 2400)
            val made = runCatching { paper.page(n, width) }.getOrNull()
            if (made == null) broken += n else pictures[n] = made.asImageBitmap().also { it.prepareToDraw() }
            pictures.keys.filter { abs(it - state.current) > 4 }.forEach { pictures.remove(it) }
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { if (state.isMoving || state.boxes.isEmpty() || paper.moving != null) null else state.boxes.indices.filter(state::visible).map { it to (state.place(it).width to state.seen(it)) } }.collectLatest { seen ->
            if (seen == null) return@collectLatest
            delay(90)
            patches = seen.mapNotNull { (n, how) ->
                val (whole, part) = how
                val had = pictures[n]?.width ?: return@mapNotNull null
                // Sharp enough already.
                if (min(whole, paper.finest(n).toFloat()) < had * 1.15f || part.isEmpty) return@mapNotNull null
                val scale = min(1f, paper.finest(n) / whole)
                val height = whole * state.boxes[n].height / state.boxes[n].width
                val size = IntSize((part.width * whole * scale).roundToInt(), (part.height * height * scale).roundToInt())
                if (size.width < 1 || size.height < 1) null else paper.part(n, part, size.width, size.height)?.let { Patch(n, part, it.asImageBitmap().apply { prepareToDraw() }) }
            }
        }
    }

    // Moving pictures say when there's something new to draw.
    var tick by remember { mutableIntStateOf(0) }
    paper.moving?.let { drawable ->
        DisposableEffect(drawable) {
            drawable.setBounds(0, 0, drawable.intrinsicWidth, drawable.intrinsicHeight)
            drawable.callback = object : Drawable.Callback {
                override fun invalidateDrawable(who: Drawable) { tick++ }
                override fun scheduleDrawable(who: Drawable, what: Runnable, time: Long) {}
                override fun unscheduleDrawable(who: Drawable, what: Runnable) {}
            }
            (drawable as? AnimatedImageDrawable)?.start()
            onDispose { drawable.callback = null; (drawable as? AnimatedImageDrawable)?.stop() }
        }
    }

    var size by remember { mutableStateOf(IntSize.Zero) }
    val insets by rememberUpdatedState(top to bottom)
    // The phone is turned, or bars come and go.
    LaunchedEffect(state, size, top, bottom) { state.arrange(size, top, bottom) }
    Spacer(modifier.fillMaxSize().onSizeChanged { size = it; state.arrange(it, insets.first, insets.second) }
        .semantics {
            contentDescription = label
            if (paper.pages.size > 1) { verticalScrollAxisRange = ScrollAxisRange({ state.part }, { 1f }); scrollBy { _, y -> state.scroll(Offset(0f, -y)); true } }
        }
        .focusable()
        .pointerInput(state) { detectTapGestures(onDoubleTap = state::doubleTap, onTap = { onTap() }) }
        .pointerInput(state) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.type != PointerEventType.Scroll) continue
                    val change = event.changes.first()
                    val by = change.scrollDelta * -64.dp.toPx()
                    if (event.keyboardModifiers.isCtrlPressed) { state.grab(); state.transform(change.position, Offset.Zero, if (by.y > 0) 1.15f else 1 / 1.15f); state.release(Offset.Zero) } else state.scroll(by)
                    change.consume()
                }
            }
        }
        .pointerInput(state) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val tracker = VelocityTracker()
                tracker.addPosition(down.uptimeMillis, down.position)
                val wasMoving = state.isMoving
                if (wasMoving) { state.grab(); down.consume() }
                var isOurs = wasMoving
                var way = Offset.Zero
                var fingers = 1
                while (true) {
                    val event = awaitPointerEvent()
                    val touching = event.changes.filter { it.pressed }
                    if (touching.isEmpty()) break
                    if (!isOurs && event.changes.any { it.isConsumed }) break
                    val pan = event.calculatePan()
                    if (!isOurs) {
                        way += pan
                        if (touching.size > 1) isOurs = true
                        else if (way.getDistance() > viewConfiguration.touchSlop) { if (state.takes(way)) isOurs = true else break }
                        if (isOurs) state.grab()
                    }
                    if (isOurs) {
                        val centre = event.calculateCentroid()
                        if (centre != Offset.Unspecified) state.transform(centre, pan, if (touching.size > 1) event.calculateZoom() else 1f)
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                    // Where the fingers are jumps when one of them comes or goes.
                    if (touching.size != fingers) { fingers = touching.size; tracker.resetTracking() }
                    if (touching.size == 1) tracker.addPosition(touching[0].uptimeMillis, touching[0].position)
                }
                if (isOurs) { val speed = tracker.calculateVelocity(); state.release(if (fingers > 1) Offset.Zero else Offset(speed.x, speed.y)) }
            }
        }
        .drawBehind {
            for (n in state.boxes.indices) {
                if (!state.visible(n)) continue
                val place = state.place(n)
                if (paper.isWhite) drawRect(Color.White, place.topLeft, place.size)
                paper.moving?.let { drawable ->
                    tick
                    withTransform({ translate(place.left, place.top); scale(place.width / drawable.intrinsicWidth, place.height / drawable.intrinsicHeight, Offset.Zero) }) { drawIntoCanvas { drawable.draw(it.nativeCanvas) } }
                }
                pictures[n]?.let { put(it, place) }
                for (patch in patches) if (patch.page == n) put(patch.picture, Rect(place.left + patch.part.left * place.width, place.top + patch.part.top * place.height, place.left + patch.part.right * place.width, place.top + patch.part.bottom * place.height))
            }
        })
}
private fun DrawScope.put(picture: ImageBitmap, place: Rect) = withTransform({ translate(place.left, place.top); scale(place.width / picture.width, place.height / picture.height, Offset.Zero) }) { drawImage(picture, filterQuality = FilterQuality.Medium) }

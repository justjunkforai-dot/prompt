package com.transformer.anyformat.ui

import android.content.ClipData
import android.content.ClipDescription
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.FileKind
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Rows that can be pushed aside to get at buttons behind them. Only one of them is open at a time. */
@Stable class Slides {
    internal var open by mutableStateOf<Aside?>(null)
    fun close() { open?.close(); open = null }
}
@Stable internal class Aside(private val scope: kotlinx.coroutines.CoroutineScope) {
    var x by mutableFloatStateOf(0f)
    val isAside by derivedStateOf { x != 0f }
    private var motion: Job? = null
    fun grab() { motion?.cancel() }
    fun go(to: Float, speed: Float = 0f) { motion?.cancel(); motion = scope.launch { animate(x, to, speed, Motion.snappy()) { value, _ -> x = value } } }
    fun close() = go(0f)
}

/** What can be done with a file, for its menu, its swipes and the keyboard. */
@Stable interface FileDoer {
    fun open(item: FileItem)
    fun convert(item: FileItem)
    fun extract(item: FileItem)
    fun delete(item: FileItem)
    fun pin(item: FileItem)
    /** What goes along when this one is dragged: all chosen ones, if it's one of them. */
    fun dragged(item: FileItem): List<File>
}

@Composable fun FileRow(item: FileItem, doer: FileDoer, slides: Slides, isPinned: Boolean, isPicking: Boolean, isPicked: Boolean, modifier: Modifier = Modifier, menu: @Composable ColumnScope.(() -> Unit) -> Unit) {
    val scope = rememberCoroutineScope()
    val slide = remember { Aside(scope) }
    val held = remember { Held() }
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val down = animateFloatAsState(if (pressed) 1f else 0f, if (pressed) tween(120) else Motion.bouncy(), label = "press")
    val density = LocalDensity.current
    val isArchive = item.kind == FileKind.ARCHIVE
    val pins = Library.canPin(item.file)
    val leads = isArchive || pins
    var wide by remember { mutableIntStateOf(1) }
    var isOver by remember { mutableStateOf(false) }
    val away = with(density) { 160.dp.toPx() }
    val near = with(density) { (if (isArchive && pins) 160 else 84).dp.toPx() }
    LaunchedEffect(isPicking) { if (isPicking) slide.close() }
    val drag = rememberDraggableState { by ->
        val end = if (slide.x + by > 0) if (leads) Float.MAX_VALUE else 0f else away
        // Where there's nothing more to see it gets heavy.
        slide.x += if (kotlin.math.abs(slide.x) >= end && slide.x * by >= 0) by * 0.22f else by
    }
    fun let(speed: Float) {
        val x = slide.x + speed * 0.12f
        when {
            leads && slide.x > wide * 0.5f -> { slide.close(); slides.open = null; Feel.land(); if (isArchive) doer.extract(item) else doer.pin(item) }
            leads && x > near * 0.45f -> { slide.go(near, speed); slides.open = slide }
            x < -away * 0.45f -> { slide.go(-away, speed); slides.open = slide }
            else -> { slide.go(0f, speed); if (slides.open == slide) slides.open = null }
        }
    }
    Box(modifier.onSizeChanged { wide = it.width }.draggable(drag, Orientation.Horizontal, !isPicking, onDragStarted = { slide.grab(); if (slides.open != slide) slides.close() }, onDragStopped = { let(it) })) {
        if (slide.isAside) Box(Modifier.matchParentSize()) { Behind(slide, isArchive, if (pins) isPinned else null) { action -> slides.close(); doer.action(item) } }
        Box(Modifier.fillMaxWidth().graphicsLayer { translationX = slide.x; val size = 1f - 0.018f * down.value; scaleX = size; scaleY = size }
            .drags(item, held, doer)
            .then(if (item.kind == FileKind.FOLDER) Modifier.takes({ isOver = it }) { files -> Library.move(files, item.file); Feel.success() } else Modifier)
            .testTag(item.name)
            .combinedClickable(source, null, onLongClickLabel = "More", onLongClick = { if (!isPicking) { Feel.hold(); held.open() } }) { if (slides.open != null) slides.close() else doer.open(item) }
            .semantics {
                contentDescription = item.name
                stateDescription = if (isPinned) "Pinned, ${item.detail}" else item.detail
                if (isPicking) selected = isPicked
                else customActions = listOfNotNull(CustomAccessibilityAction("Convert") { doer.convert(item); true }, if (isArchive) CustomAccessibilityAction("Extract") { doer.extract(item); true } else null, if (pins) CustomAccessibilityAction(if (isPinned) "Unpin" else "Pin") { doer.pin(item); true } else null, CustomAccessibilityAction("Delete") { doer.delete(item); true })
            }
            // Opaque while it's pushed aside, so that the buttons don't shine through.
            .drawBehind { if (slide.isAside) drawRoundRect(Color(0xFF17181B), cornerRadius = CornerRadius(18.dp.toPx())) }
            .pane(18.dp, pressed || isPicked || isOver).then(if (focused || isOver) Modifier.border(1.6.dp, Color.White.copy(0.75f), RoundedCornerShape(18.dp)) else Modifier)
            .heightIn(min = 66.dp).padding(horizontal = 12.dp, vertical = 9.dp)) {
            Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
                AnimatedVisibility(isPicking, enter = fadeIn() + expandHorizontally(Motion.snappy()), exit = fadeOut() + shrinkHorizontally(Motion.snappy())) {
                    Icon(if (isPicked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, Modifier.padding(end = 12.dp).size(24.dp), if (isPicked) Color.White else Theme.third)
                }
                Thumbnail(item, Modifier.size(48.dp))
                Column(Modifier.padding(start = 14.dp).weight(1f), Arrangement.spacedBy(2.dp)) {
                    Text(item.name, style = Type.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(item.detail, style = Type.footnote, color = Theme.second, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (isPinned) Icon(Icons.Rounded.Star, null, Modifier.padding(start = 8.dp).size(16.dp), Color.White.copy(0.8f))
                if (!isPicking && item.kind == FileKind.FOLDER) Icon(Icons.Rounded.ChevronRight, null, Modifier.padding(start = 6.dp).size(20.dp), Theme.third)
            }
            HeldMenu(held, menu)
        }
    }
}

/** The buttons under a row that was pushed aside. They grow with it. */
@Composable private fun BoxScope.Behind(slide: Aside, isArchive: Boolean, isPinned: Boolean?, act: (FileDoer.(FileItem) -> Unit) -> Unit) {
    @Composable fun Action(icon: ImageVector, name: String, color: Color, part: () -> Float, modifier: Modifier, onTap: () -> Unit) =
        Column(modifier.graphicsLayer { val p = part().coerceIn(0f, 1f); alpha = p; scaleX = 0.7f + 0.3f * p; scaleY = scaleX }.fillMaxHeight().tap(scale = 0.92f, onTap = onTap).semantics { contentDescription = name }.background(color, RoundedCornerShape(18.dp)).padding(horizontal = 4.dp), Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Icon(icon, null, Modifier.size(21.dp), Color.White)
            Text(name, style = Type.caption.copy(fontWeight = FontWeight.Medium), maxLines = 1, autoSize = fitting(Type.caption))
        }
    val both = isArchive && isPinned != null
    Row(Modifier.align(Alignment.CenterStart).matchedWidth(if (both) 152 else 76), Arrangement.spacedBy(8.dp)) {
        if (isArchive) Action(Icons.Rounded.Unarchive, "Extract", Color(0xFF4A4D54), { slide.x / 84.dp.value / 2.6f }, Modifier.weight(1f)) { act { extract(it) } }
        if (isPinned != null) Action(if (isPinned) Icons.Rounded.StarOutline else Icons.Rounded.Star, if (isPinned) "Unpin" else "Pin", Color(0xFF34363C), { slide.x / (if (both) 160.dp else 84.dp).value / 2.6f }, Modifier.weight(1f)) { act { pin(it) } }
    }
    Row(Modifier.align(Alignment.CenterEnd).matchedWidth(152), Arrangement.spacedBy(8.dp)) {
        Action(Icons.Rounded.Autorenew, "Convert", Color(0xFF4A4D54), { -slide.x / 160.dp.value / 2.2f }, Modifier.weight(1f)) { act { convert(it) } }
        Action(Icons.Rounded.Delete, "Delete", Color(0xFFD93A3A), { -slide.x / 160.dp.value / 1.6f }, Modifier.weight(1f)) { act { delete(it) } }
    }
}
private fun Modifier.matchedWidth(width: Int) = width(width.dp)

/** Where a menu comes out, right clicks, and pulling a file out of the app: with a mouse at once, with a finger after holding it for a moment. */
@Composable internal fun Modifier.drags(item: FileItem, held: Held, doer: FileDoer): Modifier {
    val view = LocalView.current
    val now by rememberUpdatedState(item)
    return pointerInput(held, view) {
        awaitPointerEventScope {
            var start = Offset.Zero
            var isGone = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull() ?: continue
                when (event.type) {
                    PointerEventType.Press -> {
                        start = change.position
                        held.finger = start
                        isGone = false
                        if (event.buttons.isSecondaryPressed) { change.consume(); held.open() }
                    }
                    PointerEventType.Move -> if (change.pressed && !isGone) {
                        val isMouse = change.type == PointerType.Mouse && !event.buttons.isSecondaryPressed
                        if ((held.isOpen || isMouse) && (change.position - start).getDistance() > (if (isMouse) 8.dp else 22.dp).toPx()) {
                            isGone = true
                            held.close()
                            change.consume()
                            carry(view, doer.dragged(now))
                        }
                    }
                }
            }
        }
    }
}

/** Hands files to whatever they're dropped on, also in the app next to this one. */
private fun carry(view: View, files: List<File>) {
    val uris = files.filter { it.isFile }.mapNotNull { runCatching { Share.uri(it) }.getOrNull() }
    val clip = ClipData(ClipDescription(if (files.size == 1) files[0].name else "${files.size} files", files.filter { it.isFile }.map(Share::type).distinct().ifEmpty { listOf("text/plain") }.toTypedArray()),
        if (uris.isEmpty()) ClipData.Item(files.joinToString("\n") { it.name }) else ClipData.Item(uris[0])).apply { for (uri in uris.drop(1)) addItem(ClipData.Item(uri)) }
    // Folders can only be moved around in here.
    val flags = if (uris.isEmpty()) 0 else View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_GLOBAL_URI_READ
    runCatching { view.startDragAndDrop(clip, Ghost(view, if (files.size == 1) files[0].name else "${files.size} files"), Carried(files), flags) }
}
private class Carried(val files: List<File>)

/** The name on a small pane, under the finger. */
private class Ghost(view: View, private val name: String) : View.DragShadowBuilder(view) {
    private val dp = view.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 15 * dp }
    private val text = android.text.TextUtils.ellipsize(name, android.text.TextPaint(paint), 220 * dp, android.text.TextUtils.TruncateAt.MIDDLE).toString()
    private val width = paint.measureText(text) + 36 * dp
    override fun onProvideShadowMetrics(size: Point, touch: Point) { size.set(width.toInt(), (44 * dp).toInt()); touch.set((width / 2).toInt(), (58 * dp).toInt().coerceAtMost((44 * dp).toInt())) }
    override fun onDrawShadow(canvas: Canvas) {
        paint.color = 0xF22B2D32.toInt()
        canvas.drawRoundRect(0f, 0f, width, 44 * dp, 22 * dp, 22 * dp, paint)
        paint.color = android.graphics.Color.WHITE
        canvas.drawText(text, 18 * dp, 22 * dp - (paint.ascent() + paint.descent()) / 2, paint)
    }
}

/** Takes files that are pulled around inside of the app. */
@Composable fun Modifier.takes(over: (Boolean) -> Unit, drop: (List<File>) -> Unit): Modifier {
    val hover by rememberUpdatedState(over)
    val take by rememberUpdatedState(drop)
    val target = remember {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) = hover(true)
            override fun onExited(event: DragAndDropEvent) = hover(false)
            override fun onEnded(event: DragAndDropEvent) = hover(false)
            override fun onDrop(event: DragAndDropEvent): Boolean { hover(false); val files = event.carried ?: return false; take(files); return true }
        }
    }
    return dragAndDropTarget({ it.carried != null }, target)
}
/** Our own files on their way, or nothing when they come from another app. */
val DragAndDropEvent.carried: List<File>? get() = (toAndroidDragEvent().localState as? Carried)?.files

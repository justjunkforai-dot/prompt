package com.transformer.anyformat.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateRectAsState
import androidx.compose.animation.core.animateSizeAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.Area
import com.transformer.anyformat.core.Extent
import com.transformer.anyformat.core.FileFacts
import com.transformer.anyformat.core.Images
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.PictureEdit
import com.transformer.anyformat.core.told
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Small enough to be moved around smoothly, and what's known about the real one. */
private class OnTable(val picture: Bitmap, val size: Extent, val hasMore: Boolean, val details: String)

private suspend fun lookAt(file: File) = withContext(Dispatchers.IO) {
    Paths.cleaningUp {
        val image = Images.load(file)[0]
        val part = min(1.0, 1600.0 / max(image.width, image.height))
        val tells = FileFacts.tells(file)
        OnTable(if (part < 1) Images.resized(image, max(1, (image.width * part).toInt()), max(1, (image.height * part).toInt())) else image, Extent(image.width.toDouble(), image.height.toDouble()),
            Images.isAnimated(file), listOfNotNull(if (tells.place) "where it was taken" else null, tells.camera).joinToString(" and "))
    }
}

/** Crops, turns, straightens and resizes a picture. What it does is in [PictureEdit]; this shows it. */
@Composable fun EditScreen(file: File, leave: () -> Unit) {
    var shown by remember { mutableStateOf<OnTable?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var edit by remember { mutableStateOf(PictureEdit()) }
    var shape by remember { mutableStateOf(PictureEdit.Shape.free) }
    LaunchedEffect(Unit) { try { shown = lookAt(file) } catch (e: CancellationException) { throw e } catch (e: Throwable) { problem = e.told } }
    val isUnchanged = !edit.changesPicture && !edit.isClean
    Frame(file.name, leave, word = "Cancel", end = { if (shown != null) GlassTap("Reset", enabled = !isUnchanged) { edit = PictureEdit(); shape = PictureEdit.Shape.free } }) { room ->
        val picture = shown
        when {
            problem != null -> Notice(Icons.Rounded.Image, problem!!)
            picture == null -> Busy("Opening…")
            else -> {
                val ratio = PictureEdit.ratio(shape, edit.turned(picture.size))
                val options: @Composable (Modifier) -> Unit = { modifier ->
                    EditOptions(file, picture, edit, isUnchanged, shape, { shape = it; edit = edit.fit(PictureEdit.ratio(it, edit.turned(picture.size))) }, modifier.verticalScroll(rememberScrollState()), leave) { edit = it }
                }
                val inner = room.with(16.dp)
                BoxWithConstraints(Modifier.fillMaxSize().padding(inner).consumeWindowInsets(inner).imePadding()) {
                    if (maxWidth > maxHeight && maxWidth > 560.dp) Row(Modifier.fillMaxSize(), Arrangement.spacedBy(16.dp)) {
                        CropStage(picture, edit, ratio, Modifier.weight(1.2f).fillMaxHeight()) { edit = it }
                        options(Modifier.weight(1f).fillMaxHeight())
                    } else Column(Modifier.align(Alignment.TopCenter).widthIn(max = 700.dp).fillMaxSize()) {
                        CropStage(picture, edit, ratio, Modifier.weight(1f).fillMaxWidth()) { edit = it }
                        options(Modifier.weight(1.15f).fillMaxWidth())
                    }
                }
            }
        }
    }
}

// MARK: Controls

@Composable private fun EditOptions(file: File, shown: OnTable, edit: PictureEdit, isUnchanged: Boolean, shape: PictureEdit.Shape, choose: (PictureEdit.Shape) -> Unit, modifier: Modifier, leave: () -> Unit, change: (PictureEdit) -> Unit) =
    Column(modifier.padding(top = 4.dp), Arrangement.spacedBy(14.dp)) {
        Segments(PictureEdit.Shape.entries.map { it to it.word }, shape, choose = choose)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SmallTool("Rotate", Icons.AutoMirrored.Rounded.RotateRight, Modifier.weight(1f)) { change(edit.turn()) }
            SmallTool("Mirror", Icons.Rounded.Flip, Modifier.weight(1f)) { change(edit.mirror()) }
        }
        Column(Modifier.pane(18.dp)) { SliderRow("Straighten", String.format(Locale.ROOT, "%.1f°", edit.tilt), edit.tilt.toFloat(), -45f..45f, 179, "edit-tilt") { value -> change(edit.copy(tilt = (value * 2).roundToInt() / 2.0)) } }
        Resize(shown, edit, change)
        Column(Modifier.pane(18.dp)) { SwitchRow("Remove location and camera details", if (shown.details.isEmpty()) "This file doesn't say where or with what it was taken." else "This file says: ${shown.details}.", edit.isClean, "edit-clean") { change(edit.copy(isClean = it)) } }
        if (shown.hasMore) Text("This file has more than one picture in it. Only the first one is saved.", Modifier.padding(horizontal = 4.dp), style = Type.footnote, color = Theme.second)
        SilverButton("Save as a copy", Modifier.fillMaxWidth().testTag("edit-save"), enabled = !isUnchanged) { Library.edit(file, edit, false); leave() }
        GlassButton("Save over the original", Modifier.fillMaxWidth(), enabled = !isUnchanged) { Library.edit(file, edit, true); leave() }
        Text(if (Library.staysAfter(file)) "The original then goes to Recently deleted." else "Saving over the original can't be undone.", Modifier.padding(horizontal = 4.dp), style = Type.footnote, color = Theme.second)
    }

@Composable private fun Resize(shown: OnTable, edit: PictureEdit, change: (PictureEdit) -> Unit) = Row(Modifier.fillMaxWidth().pane(18.dp).padding(14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    val focus = LocalFocusManager.current
    val out = edit.result(shown.size)
    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
        Text("Width in pixels", style = Type.body)
        Text("Becomes ${out.width.toInt()} × ${out.height.toInt()}", Modifier.testTag("edit-size"), style = Type.footnote, color = Theme.second)
    }
    Field(edit.width?.toString() ?: "", { text -> change(edit.copy(width = text.filter(Char::isDigit).take(5).toIntOrNull()?.takeIf { it > 0 })) }, edit.area(shown.size).width.toInt().toString(),
        Modifier.width(110.dp).testTag("edit-width").semantics { contentDescription = "Width in pixels" }, keyboard = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done), actions = KeyboardActions(onDone = { focus.clearFocus() }))
}

@Composable internal fun SmallTool(name: String, icon: ImageVector, modifier: Modifier = Modifier, enabled: Boolean = true, onTap: () -> Unit) =
    Row(modifier.tap(enabled) { Feel.tick(); onTap() }.pane(16.dp).heightIn(min = 46.dp).padding(horizontal = 10.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), Color.White)
        Text(name, style = Type.subheadline.copy(fontWeight = FontWeight.Medium), maxLines = 1)
    }

// MARK: The picture

/** The picture as it will be, with the frame over it. */
@Composable private fun CropStage(shown: OnTable, edit: PictureEdit, ratio: Double?, modifier: Modifier, change: (PictureEdit) -> Unit) = BoxWithConstraints(modifier.padding(22.dp)) {
    val full = edit.turned(shown.size)
    val wide = constraints.maxWidth.toDouble()
    val high = constraints.maxHeight.toDouble()
    val fit = min(wide / max(full.width, 1.0), high / max(full.height, 1.0))
    var isHeld by remember { mutableStateOf(false) }
    // Everything that's drawn comes a moment later when a button did it, and at once under a finger.
    val scale = animateFloatAsState(fit.toFloat(), Motion.snappy(), label = "scale")
    val turn = animateFloatAsState(edit.turns * 90f, Motion.snappy(), label = "turn")
    val box = animateSizeAsState(Size((full.width * fit).toFloat(), (full.height * fit).toFloat()), Motion.snappy(), label = "box")
    val crop = animateRectAsState(edit.crop.let { Rect(it.x.toFloat(), it.y.toFloat(), it.right.toFloat(), it.bottom.toFloat()) }, if (isHeld) snap() else Motion.snappy(), label = "crop")
    val now by rememberUpdatedState(edit)
    val kept by rememberUpdatedState(ratio)
    val give by rememberUpdatedState(change)
    val image = remember(shown) { shown.picture.asImageBitmap() }
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize().systemGestureExclusion().semantics { contentDescription = "The picture" }.pointerInput(shown) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val room = box.value
                val left = (size.width - room.width) / 2
                val top = (size.height - room.height) / 2
                val start = now.crop
                fun at(area: Area, corner: PictureEdit.Corner) = Offset(left + (if (corner.isLeft) area.x else area.right).toFloat() * room.width, top + (if (corner.isTop) area.y else area.bottom).toFloat() * room.height)
                // Wider for the finger than for the eye.
                val corner = PictureEdit.Corner.entries.minBy { (at(start, it) - down.position).getDistance() }.takeIf { (at(start, it) - down.position).getDistance() < 32.dp.toPx() }
                if (corner == null && !Rect(at(start, PictureEdit.Corner.topLeft), at(start, PictureEdit.Corner.bottomRight)).contains(down.position)) return@awaitEachGesture
                val first = if (corner != null) down.also { Feel.tick() } else awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
                val from = first.position
                isHeld = true
                try {
                    drag(first.id) { change ->
                        change.consume()
                        val x = ((change.position.x - from.x) / room.width).toDouble()
                        val y = ((change.position.y - from.y) / room.height).toDouble()
                        give(if (corner == null) now.slide(start, x, y) else now.drag(corner, (if (corner.isLeft) start.x else start.right) + x, (if (corner.isTop) start.y else start.bottom) + y, kept))
                    }
                } finally { isHeld = false }
            }
        }) {
            val room = box.value
            val left = (size.width - room.width) / 2
            val top = (size.height - room.height) / 2
            clipRect(left, top, left + room.width, top + room.height) {
                withTransform({
                    translate(center.x, center.y)
                    rotate(edit.tilt.toFloat(), Offset.Zero)
                    val larger = edit.growth(full).toFloat() * scale.value
                    scale(larger, larger, Offset.Zero)
                    rotate(turn.value, Offset.Zero)
                    scale(if (edit.isMirrored) -1f else 1f, 1f, Offset.Zero)
                }) {
                    val w = shown.size.width.toInt()
                    val h = shown.size.height.toInt()
                    drawImage(image, dstOffset = IntOffset(-w / 2, -h / 2), dstSize = IntSize(w, h), filterQuality = FilterQuality.Medium)
                }
            }
            val part = crop.value
            val hole = Rect(left + part.left * room.width, top + part.top * room.height, left + part.right * room.width, top + part.bottom * room.height)
            val dark = Color.Black.copy(0.6f)
            drawRect(dark, Offset(left, top), Size(room.width, max(0f, hole.top - top)))
            drawRect(dark, Offset(left, hole.bottom), Size(room.width, max(0f, top + room.height - hole.bottom)))
            drawRect(dark, Offset(left, hole.top), Size(max(0f, hole.left - left), hole.height))
            drawRect(dark, Offset(hole.right, hole.top), Size(max(0f, left + room.width - hole.right), hole.height))
            for (n in 1..2) {
                drawLine(Color.White.copy(0.35f), Offset(hole.left + hole.width * n / 3, hole.top), Offset(hole.left + hole.width * n / 3, hole.bottom), 0.7.dp.toPx())
                drawLine(Color.White.copy(0.35f), Offset(hole.left, hole.top + hole.height * n / 3), Offset(hole.right, hole.top + hole.height * n / 3), 0.7.dp.toPx())
            }
            drawRect(Color.White, hole.topLeft, hole.size, style = Stroke(1.5.dp.toPx()))
            for (n in 0..3) {
                val at = Offset(if (n % 2 == 0) hole.left else hole.right, if (n < 2) hole.top else hole.bottom)
                drawCircle(Color.Black.copy(0.35f), 10.dp.toPx(), at)
                drawCircle(Color.White, 8.dp.toPx(), at)
            }
        }
    }
}

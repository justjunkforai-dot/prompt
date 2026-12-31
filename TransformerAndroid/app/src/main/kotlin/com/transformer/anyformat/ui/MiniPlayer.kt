package com.transformer.anyformat.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.transformer.anyformat.music.Player
import kotlin.math.roundToInt

/** The card that grows from the small player to the whole screen. */
object CardState {
    @Suppress("EnumEntryName") enum class Side { cover, lyrics, queue }
    var side by mutableStateOf(Side.cover)
    /** The big player covers everything: what's behind doesn't have to be drawn. */
    var covers by mutableStateOf(false)
    /** Where the small player is, in the window. The shell keeps it up to date. */
    var spot by mutableStateOf<Rect?>(null)
    /** Which of them it is that tells. */
    internal var bar: Any? = null
    /** Counts likes, for the jump of the heart. */
    internal var hearts by mutableIntStateOf(0)
    internal var equalizer by mutableStateOf(false)
    /** How much of the small player is there: it comes with the first song, and goes when everything is cleared. */
    internal var here by mutableFloatStateOf(0f)
}

/** The measures of the small player, in dp. */
internal object MiniFace {
    const val HEIGHT = 58f
    const val RADIUS = 20f
    const val INSET = 9f
    const val COVER = 40f
    const val CORNER = 8f
    /** One of its two buttons. They end 6 before the edge. */
    const val BUTTON = 46f
    /** Where the cover is, when the small player is at [spot]. */
    fun cover(spot: Rect, u: Float) = Rect(androidx.compose.ui.geometry.Offset(spot.left + INSET * u, spot.center.y - COVER / 2 * u), Size(COVER * u, COVER * u))
}

/** Holds the place of the small player at the bottom of the tabs (58 dp high when there's a song, nothing otherwise), and is its pane of glass. What's on it belongs to the card that lies over it, see [PlayerCard]. */
@Composable fun MiniPlayer(modifier: Modifier = Modifier) = Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    Notice(!Player.isOpen, Modifier.padding(bottom = 8.dp))
    val there = Player.tune != null
    val here = animateFloatAsState(if (there) 1f else 0f, Motion.card(), label = "mini")
    val isHere by remember { derivedStateOf { here.value > 0.001f } }
    // The window before this one can be taken down after this one has come up.
    val me = remember { Any() }
    DisposableEffect(Unit) { CardState.bar = me; onDispose { if (CardState.bar === me) CardState.spot = null } }
    if (!isHere && !there) return@Column
    DisposableEffect(Unit) { onDispose { if (CardState.bar === me) { CardState.spot = null; CardState.here = 0f } } }
    val shape = RoundedCornerShape(MiniFace.RADIUS.dp)
    Box(Modifier.fillMaxWidth().layout { pane, limits ->
        val part = here.value.coerceIn(0f, 1f)
        CardState.here = part
        val made = pane.measure(Constraints.fixed(limits.maxWidth, MiniFace.HEIGHT.dp.roundToPx()))
        layout(made.width, (made.height * part).roundToInt()) { made.placeWithLayer(0, 0) { alpha = part } }
    }) {
        Spacer(Modifier.fillMaxWidth().height(MiniFace.HEIGHT.dp).onGloballyPositioned { CardState.spot = Rect(it.positionInWindow(), it.size.toSize()) }
            .dropShadow(shape, Shadow(16.dp, Color.Black, offset = DpOffset(0.dp, 7.dp), alpha = 0.4f)).glass(MiniFace.RADIUS.dp, smoked = true))
    }
}

/** Something to read in passing, like a song that was skipped. */
@Composable internal fun Notice(shows: Boolean, modifier: Modifier = Modifier, place: Modifier = Modifier) {
    val text = Player.notice
    // What goes away still looks like it did.
    val last = remember { arrayOf("" to false) }
    if (text != null) last[0] = text to (Player.remedy != null)
    val (words, canUndo) = last[0]
    AnimatedVisibility(text != null && shows, place, enter = fadeIn(Springs.swap) + scaleIn(Springs.swap, 0.86f) + expandVertically(Springs.of(0.46f, 0.84f)), exit = fadeOut(Springs.swap) + scaleOut(Springs.swap, 0.86f) + shrinkVertically(Springs.of(0.46f, 0.84f))) {
        Row(modifier.padding(horizontal = 20.dp).glass(if (canUndo) 22.dp else 18.dp, smoked = true).padding(start = 16.dp, end = if (canUndo) 4.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(words, Modifier.weight(1f, fill = false).padding(vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = Type.footnote.copy(fontWeight = FontWeight.Medium), textAlign = if (canUndo) TextAlign.Start else TextAlign.Center)
            if (canUndo) Box(Modifier.tap(scale = 0.92f, onTap = { Feel.tap(); Player.takeBack() }).testTag("undo").heightIn(min = 44.dp).padding(horizontal = 14.dp), Alignment.Center) { Text("Undo", style = Type.footnote.copy(fontWeight = FontWeight.Bold), maxLines = 1) }
        }
    }
}

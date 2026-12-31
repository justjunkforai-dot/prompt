package com.transformer.anyformat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.music.PcDeck
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune
import com.transformer.anyformat.pc.Desk
import com.transformer.anyformat.pc.ShowView

/** The picture of what's playing. Null when there's only sound. */
internal val filmNow get() = (Player.engine as? PcDeck.Eye)?.show

/** The music video. It takes all the room there is over the buttons, and in a window that fills the screen, the whole of it. */
@Composable internal fun Film(tune: Tune, plan: BigPlan, modifier: Modifier) {
    DisposableEffect(Player.isPlaying) { Awake.set("film", Player.isPlaying); onDispose { Awake.set("film", false) } }
    val show = filmNow
    val shape = RoundedCornerShape(if (Desk.isFull) 0.dp else 18.dp)
    // The buttons keep their place under it, so the picture has everything above them.
    val high = if (Desk.isFull) plan.high else plan.top + plan.cover
    val size = show?.size?.takeIf { it.width > 0 && it.height > 0 }
    val ratio = if (size != null) (size.width.toFloat() / size.height).coerceIn(0.4f, 3f) else 16 / 9f
    val room = plan.wide - if (Desk.isFull) 0f else 96f
    val tall = high - if (Desk.isFull) 0f else 58f
    val wide = minOf(room, tall * ratio)
    Box(modifier.fillMaxWidth().height(high.dp).padding(top = if (Desk.isFull) 0.dp else 52.dp).testTag("film").semantics { contentDescription = "Video of ${tune.title}" }, Alignment.Center) {
        Box(Modifier.size(wide.dp, (wide / ratio).dp).dropShadow(shape, Shadow(50.dp, Color.Black, offset = DpOffset(0.dp, 18.dp), alpha = 0.5f)).clip(shape).background(Color.Black), Alignment.Center) {
            if (show != null) ShowView(show, Modifier.fillMaxSize()) { Player.isPlaying || Player.isBuffering }
            if (show?.hasPicture != true || Player.isBuffering) CircularProgressIndicator(Modifier.size(34.dp), Color.White, 3.dp, Color.White.copy(0.15f))
        }
    }
}

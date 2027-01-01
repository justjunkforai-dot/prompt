package com.transformer.anyformat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.Player

/** The glass at the right: what's coming up, or the words of the song. */
object SidePanel {
    @Suppress("EnumEntryName") enum class Kind { queue, lyrics }
    var kind by mutableStateOf(Prefs.text("panel").let { name -> Kind.entries.firstOrNull { it.name == name } }); private set
    val WIDE = 348.dp
    fun show(new: Kind?) { kind = new; Prefs.set("panel", new?.name ?: "") }
    /** In the big player the same two are shown there. */
    fun turn(to: Kind) {
        if (Player.isOpen) { val side = if (to == Kind.queue) CardState.Side.queue else CardState.Side.lyrics; CardState.side = if (CardState.side == side) CardState.Side.cover else side }
        else show(if (kind == to) null else to)
    }
}
/** On a PC nothing pulls the player down. */
internal object Unpulled : NestedScrollConnection

@Composable internal fun Panel(kind: SidePanel.Kind, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(20.dp)
    Column(modifier.width(SidePanel.WIDE).fillMaxHeight().dropShadow(shape, Shadow(30.dp, Color.Black, offset = DpOffset(0.dp, 10.dp), alpha = 0.35f)).glass(20.dp).keepsClicks().testTag("panel")
        .takesSongs("panel", "Add to the queue") { Put.last(it) }) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Segments(listOf(SidePanel.Kind.queue to "Up next", SidePanel.Kind.lyrics to "Lyrics"), kind, Modifier.weight(1f)) { SidePanel.show(it) }
            IconTap(Icons.Rounded.Close, "Close", size = 18.dp, room = 34.dp, tint = Theme.second) { SidePanel.show(null) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().background(if (SongDrag.over == "panel") Color.White.copy(0.06f) else Color.Transparent)) {
            val tune = Player.tune
            if (kind == SidePanel.Kind.queue) QueueView(Modifier.padding(horizontal = 6.dp), Unpulled)
            else if (tune == null) EmptyText("Play something, and its words appear here.")
            else LyricsView(tune, 0.dp, { 1f }, Unpulled) {}
        }
    }
}

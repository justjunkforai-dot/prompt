package com.transformer.anyformat.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.music.Tune

/** Lines that were picked out of a song, by their places. A few that belong together, not the whole text. */
internal data class LyricsPick(val places: Set<Int>) {
    constructor(first: Int) : this(setOf(first))

    /** Null when there's no room for another one. The last one stays: a card without words is none. */
    fun toggle(place: Int): LyricsPick? = when {
        place in places -> if (places.size > 1) LyricsPick(places - place) else this
        places.size < MOST -> LyricsPick(places + place)
        else -> null
    }
    /** In the order they're sung. */
    fun text(lines: List<LyricLine>): List<String> = lines.filterIndexed { n, _ -> n in places }.map { it.text }
    companion object { const val MOST = 5 }
}

/** A line that was held, with the song as it was then: the music goes on while somebody chooses. */
internal class LyricsShare(val tune: Tune, val lines: List<LyricLine>, val first: Int)

/** Which lines, how it looks, and where it goes: contents of a sheet. */
@Composable internal fun ColumnScope.LyricsSharing(share: LyricsShare) {
    var pick by remember(share) { mutableStateOf(LyricsPick(share.first)) }
    val look by produceState<CardPictures.Look?>(null, share) { value = CardPictures.look(share.tune) }
    var image by remember(share) { mutableStateOf<Bitmap?>(null) }
    // The card before stays until the next one is drawn.
    LaunchedEffect(pick, look) { look?.let { image = CardPictures.draw(it.tints, lyricsCard(share.tune, pick.text(share.lines), it)) } }
    fun choose(place: Int) { val next = pick.toggle(place); if (next == null) Feel.land() else { Feel.tick(); pick = next } }
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        // On screens that lie down the card is next to the words.
        if (maxHeight < 420.dp) Row(Modifier.fillMaxSize()) {
            Preview(image, Modifier.weight(1f).fillMaxHeight().padding(start = 20.dp, bottom = 16.dp))
            Column(Modifier.weight(1.3f)) { Words(share, pick, ::choose, Modifier.weight(1f)); CardButtons(image, share.tune.title, Modifier.align(Alignment.CenterHorizontally).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp)) }
        } else Column(Modifier.fillMaxSize()) {
            Preview(image, Modifier.fillMaxWidth().height(minOf(270.dp, this@BoxWithConstraints.maxHeight * 0.45f)).padding(horizontal = 20.dp))
            Words(share, pick, ::choose, Modifier.weight(1f).padding(top = 14.dp))
            CardButtons(image, share.tune.title, Modifier.align(Alignment.CenterHorizontally).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 16.dp))
        }
    }
}

@Composable private fun Preview(image: Bitmap?, modifier: Modifier) = Box(modifier, Alignment.Center) {
    if (image == null) CircularProgressIndicator(Modifier.size(34.dp), Color.White, 3.dp)
    else Image(remember(image) { image.asImageBitmap() }, "The lines as a picture", Modifier.testTag("lyrics-picture").clip(RoundedCornerShape(18.dp)), contentScale = ContentScale.Fit)
}

@Composable private fun Words(share: LyricsShare, pick: LyricsPick, choose: (Int) -> Unit, modifier: Modifier) = Column(modifier) {
    Text("Choose up to ${LyricsPick.MOST} lines", Modifier.fillMaxWidth().padding(horizontal = 20.dp), style = Type.footnote, color = Theme.second, textAlign = TextAlign.Center)
    BoxWithConstraints(Modifier.weight(1f).padding(top = 8.dp)) {
        val places = remember(share) { share.lines.indices.filter { !share.lines[it].isDots && share.lines[it].text.isNotBlank() } }
        val list = rememberLazyListState()
        val middle = with(LocalDensity.current) { (maxHeight / 2 - 22.dp).roundToPx() }
        // The line that was held is where one looks first.
        LaunchedEffect(share) { list.scrollToItem(places.indexOf(share.first).coerceAtLeast(0), -middle) }
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(places, { it }, { "line" }) { place ->
                val isOn = place in pick.places
                Row(Modifier.tap(scale = 0.985f, role = Role.Checkbox) { choose(place) }.testTag("line-" + share.lines[place].text).semantics { selected = isOn }.fillMaxWidth()
                    .background(Color.White.copy(if (isOn) 0.1f else 0f), RoundedCornerShape(12.dp)).heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Icon(if (isOn) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, Modifier.size(22.dp), Color.White.copy(if (isOn) 1f else 0.35f))
                    Text(share.lines[place].text, Modifier.weight(1f), Color.White.copy(if (isOn) 1f else 0.6f), style = Type.body.copy(fontWeight = FontWeight.SemiBold, textDirection = TextDirection.Content))
                }
            }
        }
    }
}

/** The picture: 360 points wide and as high as the words need. */
internal fun lyricsCard(tune: Tune, lines: List<String>, look: CardPictures.Look): CardPaper.() -> Pair<Float, CardPen.() -> Unit> = {
    val edge = 28f; val side = 54f; val wide = CardPaper.WIDTH - 2 * edge
    val names = listOfNotNull(words(tune.title, 17f, 600, wide - side - 12), tune.artist?.let { words(it, 15f, 400, wide - side - 12, 0.75f) })
    val text = lines.map { words(it, 26f, 700, wide, lines = Int.MAX_VALUE, fills = true) }
    val begin = edge + side + 24
    begin + text.sumOf { it.high.toDouble() }.toFloat() + 10 * (text.size - 1) + edge to {
        cover(look.cover, edge, edge, side, 9f)
        var y = edge + (side - names.sumOf { it.high.toDouble() }.toFloat() - 2 * (names.size - 1)) / 2
        for (name in names) { words(name, edge + side + 12, y); y += name.high + 2 }
        y = begin
        for (line in text) { words(line, edge, y); y += line.high + 10 }
    }
}

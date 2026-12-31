package com.transformer.anyformat.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.transformer.anyformat.core.SampleStart
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.Replay
import com.transformer.anyformat.music.Replay.Period
import com.transformer.anyformat.music.Taste
import java.text.DateFormat
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private suspend fun replay(listens: List<Taste.Listen>, period: Period, back: Int) = withContext(Dispatchers.Default) { Replay(listens, period, back) }

/** What a page of numbers shows. It stays while something is open on top of it. */
@Stable private class Looking(first: Period, ago: Int) {
    var period by mutableStateOf(first)
    /** How many weeks, months or years ago. */
    var back by mutableIntStateOf(ago)
    var replay by mutableStateOf<Replay?>(null)
    /** The lists that are shown whole. */
    var open by mutableStateOf(emptySet<String>())
}

/** Looking back: numbers, and the songs, artists and albums behind them. */
@Composable fun ReplayScreen(first: Period, ago: Int) {
    val look = rememberKept { Looking(first, ago) }
    val listens = ForYou.taste.listens
    LaunchedEffect(look.period, look.back, listens.size) { look.replay = replay(listens, look.period, look.back) }
    val begin = remember(listens) { listens.minOfOrNull { it.date } }
    val span = remember(look.period, look.back) { look.period.span(look.back) }
    val title = remember(look.period, look.back) { look.period.title(look.back) }
    val replay = look.replay
    var sharing by remember { mutableStateOf<Pair<String, Replay>?>(null) }
    PageGlow(replay?.songs?.firstOrNull()?.tune)
    val list = rememberLazyListState()
    Page("Replay", list = list, end = { if (replay != null && !replay.isEmpty) GlassIcon(Icons.Rounded.Share, "Share as a picture", Modifier.testTag("replay-share")) { sharing = title to replay } }) { pad ->
        LazyColumn(Modifier.testTag("replay"), list, pad.withSides(4.dp)) {
            item("time", "time") { Segments(Period.entries.map { it to it.title }, look.period, Modifier.padding(horizontal = 20.dp)) { if (it != look.period) { Feel.tick(); look.back = 0; look.open = emptySet(); look.period = it } } }
            item("steps", "steps") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Step(Icons.Rounded.ChevronLeft, "Earlier", span != null, begin != null && span != null && begin < span.first) { look.back++ }
                    Text(title, Modifier.weight(1f).testTag("replay-title").semantics { heading() }, style = Type.title2, textAlign = TextAlign.Center, maxLines = 1, autoSize = fitting(Type.title2))
                    Step(Icons.Rounded.ChevronRight, "Later", span != null, look.back > 0) { look.back-- }
                }
            }
            if (replay == null) return@LazyColumn item("wait", "wait") { Box(Modifier.fillMaxWidth().padding(60.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(34.dp), Color.White, 3.dp) } }
            if (replay.isEmpty) item("nothing", "nothing") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 60.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.MusicNote, null, Modifier.size(38.dp), Color.White.copy(0.8f))
                    Text(if (look.back == 0) "Nothing yet. Play some music and look again." else "Nothing was played here.", style = Type.body, color = Theme.second, textAlign = TextAlign.Center)
                }
            } else {
                item("numbers", "numbers") { Numbers(replay) }
                item("hours", "hours") { Hours(replay) }
                entries("Songs", replay.songs, look)
                entries("Artists", replay.artists, look)
                entries("Albums", replay.albums, look)
            }
            // The numbers can't know more than the app does.
            if (begin != null && (span == null || begin > span.first)) item("since", "since") { Text("Counted on this phone since ${DateFormat.getDateInstance(DateFormat.LONG).format(Date(begin))}.", Modifier.padding(horizontal = 20.dp, vertical = 22.dp), style = Type.footnote, color = Theme.second) }
        }
    }
    sharing?.let { (title, replay) -> Sheet({ sharing = null }, title) { ReplaySharing(title, replay) } }
}

@Composable private fun Step(icon: ImageVector, name: String, isThere: Boolean, works: Boolean, onTap: () -> Unit) = Box(Modifier.size(48.dp)) { if (isThere) IconTap(icon, name, size = 28.dp, room = 48.dp, enabled = works) { Feel.tick(); onTap() } }

@Composable private fun Numbers(replay: Replay) = Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), Arrangement.spacedBy(20.dp)) {
    Column(Modifier.testTag("replay-minutes").semantics(mergeDescendants = true) {}) {
        val style = Type.largeTitle.copy(brush = Theme.silver, fontSize = 72.sp, lineHeight = 80.sp, letterSpacing = (-2).sp)
        Text(NumberFormat.getInstance().format(replay.minutes), style = style.even, maxLines = 1, autoSize = TextAutoSize.StepBased(30.sp, 72.sp, 1.sp))
        Text(if (replay.minutes == 1) "minute of music" else "minutes of music", style = Type.title3, color = Color.White.copy(0.75f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Number("${replay.plays}", if (replay.plays == 1) "song played" else "songs played", Icons.Rounded.MusicNote)
        Number("${replay.streak}", if (replay.streak == 1) "day in a row" else "days in a row", Icons.Rounded.LocalFireDepartment)
    }
}
@Composable private fun RowScope.Number(value: String, name: String, icon: ImageVector) = Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}.pane(18.dp).padding(16.dp), Arrangement.spacedBy(6.dp)) {
    Icon(icon, null, Modifier.size(22.dp), Color.White.copy(0.85f))
    Text(value, style = Type.title.even, maxLines = 1, autoSize = fitting(Type.title))
    Text(name, style = Type.footnote, color = Theme.second, maxLines = 1, autoSize = fitting(Type.footnote))
}

/** The day from midnight to midnight, and how much music was in every hour. */
@Composable private fun Hours(replay: Replay) = Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp).pane(18.dp).clearAndSetSemantics { contentDescription = replay.hour?.let { "You listen most at " + Replay.clock(it) } ?: "Hours" }.padding(16.dp), Arrangement.spacedBy(12.dp)) {
    replay.hour?.let { Column { Text(Replay.clock(it), style = Type.title2); Text("is when you listen most", style = Type.footnote, color = Theme.second) } }
    Canvas(Modifier.fillMaxWidth().height(60.dp)) {
        val most = maxOf(1.0, replay.hours.max())
        val gap = 3.dp.toPx()
        val wide = (size.width - 23 * gap) / 24
        for (hour in 0 until 24) {
            val high = (5 + 55 * (replay.hours[hour] / most).toFloat()).dp.toPx()
            drawRoundRect(Color.White, Offset(hour * (wide + gap), size.height - high), Size(wide, high), CornerRadius(wide / 2), alpha = if (hour == replay.hour) 0.95f else 0.28f)
        }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { for (hour in listOf(0, 12, 23)) Text(Replay.clock(hour), style = Type.caption, color = Theme.second, maxLines = 1) }
}

private fun LazyListScope.entries(name: String, all: List<Replay.Entry>, look: Looking) {
    if (all.isEmpty()) return
    val isOpen = name in look.open
    // Nobody scrolls through thousands.
    val shown = all.take(if (isOpen) 100 else 5)
    val tunes = shown.map { it.tune }
    item("title $name", "title") {
        Row(Modifier.animateItem().fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 24.dp, bottom = 4.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f).semantics { heading() }, style = Type.title3)
            if (all.size > 5) Box(Modifier.tap { Feel.tick(); look.open = if (isOpen) look.open - name else look.open + name }.testTag("replay-all-$name").heightIn(min = 44.dp).padding(horizontal = 8.dp), Alignment.Center) { Text(if (isOpen) "Show fewer" else "Show all", style = Type.subheadline.copy(fontWeight = FontWeight.Medium), color = Color.White.copy(0.8f)) }
        }
    }
    itemsIndexed(shown, { _, entry -> "$name ${entry.id}" }, { _, _ -> name }) { place, entry ->
        Row(Modifier.animateItem().padding(start = 14.dp, end = if (name == "Songs") 14.dp else 20.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text("${place + 1}", Modifier.widthIn(min = 26.dp), style = Type.subheadline.even, color = Theme.second, textAlign = TextAlign.Center, maxLines = 1)
            if (name == "Songs") { TuneRow(entry.tune, Modifier.weight(1f), tunes); Text("${entry.plays}×", style = Type.footnote.even, color = Theme.second, maxLines = 1) } else Door(entry)
        }
    }
}

/** An artist or an album. Those that came without an address can't be opened. */
@Composable private fun Door(entry: Replay.Entry) {
    val tune = entry.tune
    val opens = tune.source == "youtube" && (tune.kind != "artist" || tune.key.startsWith("UC"))
    val spot = rememberSpot()
    Row((if (opens) Modifier.tap(scale = 0.982f) { Go.tap(tune, spot = spot) } else Modifier).testTag("replay-" + tune.title).semantics(mergeDescendants = true) {}.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        CoverView(tune, Modifier.size(48.dp).zooms(spot, 8.dp), 8.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(tune.title, style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (tune.kind == "album") tune.artist?.let { Text(it, style = Type.footnote, color = Theme.second, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Text(Replay.text(entry.seconds), style = Type.footnote.even, color = Theme.second, maxLines = 1)
    }
}

// MARK: Ways to it

/** When a week or a month has just ended, there's a card on the front page. Nothing when nothing was heard. */
internal fun occasion(day: LocalDate): Period? = if ("monday" in SampleStart.wishes) Period.week else Replay.occasion(day)
@Composable internal fun rememberLastTime(period: Period?): Replay? {
    val kept = rememberKept { mutableStateOf<Pair<Period, Replay>?>(null) }
    LaunchedEffect(period) { if (period != null && kept.value?.first != period) kept.value = period to replay(ForYou.taste.listens, period, 1) }
    return kept.value?.takeIf { it.first == period && !it.second.isEmpty }?.second
}

@Composable internal fun LazyItemScope.ReplayCard(period: Period, replay: Replay) {
    val song = replay.songs.firstOrNull()?.tune
    val shades by rememberShades(song)
    val shape = RoundedCornerShape(22.dp)
    Row(part().padding(horizontal = 20.dp).fillMaxWidth().tap(scale = 0.98f) { Feel.tap(); Go.to(MusicRoute.Replay(period, 1)) }.testTag("replay-card").clip(shape).drawWithCache {
        val light = shades?.let { glow(it) }
        onDrawBehind { drawRect(Theme.charcoal); light?.invoke(this, 1f); drawRect(Color.Black, alpha = 0.2f) }
    }.border(0.7.dp, Theme.edge, shape).padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        song?.let { CoverView(it, Modifier.size(84.dp).floats(12.dp), 12.dp) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            Text(if (period == Period.week) "Your last week" else "Your " + period.title(1), style = Type.title3.copy(fontWeight = FontWeight.Bold), maxLines = 1, autoSize = fitting(Type.title3))
            Text(Replay.text(replay.seconds) + " · " + songCount(replay.plays), style = Type.subheadline, color = Color.White.copy(0.75f), maxLines = 1, autoSize = fitting(Type.subheadline))
            replay.artists.firstOrNull()?.let { Text("Most of all " + it.tune.title, style = Type.footnote, color = Color.White.copy(0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Onward()
    }
}

/** In the library. */
@Composable internal fun ReplayRow(modifier: Modifier) = Row(modifier.fillMaxWidth().tap(scale = 0.985f) { Feel.tap(); Go.to(MusicRoute.Replay(Period.month, 0)) }.testTag("library-Replay").pane(16.dp).heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(22.dp), Color.White)
    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
        Text("Replay", style = Type.subheadline.copy(fontWeight = FontWeight.Medium))
        Text("Your weeks, months and years in music", style = Type.caption, color = Theme.second)
    }
    Onward()
}

// MARK: As a picture

/** Shows the picture before it goes anywhere: contents of a sheet. */
@Composable private fun ColumnScope.ReplaySharing(title: String, replay: Replay) {
    val image by produceState<Bitmap?>(null, replay) { value = CardPictures.look(replay.songs.firstOrNull()?.tune).let { look -> CardPictures.draw(look.tints, replayPicture(title, replay, look)) } }
    Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp), Alignment.Center) {
        val made = image
        if (made == null) CircularProgressIndicator(Modifier.size(34.dp), Color.White, 3.dp)
        else Image(remember(made) { made.asImageBitmap() }, "Your replay as a picture", Modifier.testTag("replay-picture").clip(RoundedCornerShape(22.dp)), contentScale = ContentScale.Fit)
    }
    CardButtons(image, "Replay $title", Modifier.align(Alignment.CenterHorizontally).navigationBarsPadding().padding(20.dp))
}

/** The picture is as tall as phones are: 360 by 640 points. */
internal fun replayPicture(title: String, replay: Replay, look: CardPictures.Look): CardPaper.() -> Pair<Float, CardPen.() -> Unit> = {
    val edge = 28f; val top = 40f; val high = 640f; val wide = CardPaper.WIDTH - 2 * edge
    val name = words("Replay", 15f, 600, wide, 0.7f)
    val time = words(title, 28f, 700, wide, least = 0.6f)
    val unit = words(if (replay.minutes == 1) "minute" else "minutes", 20f, 600, wide, 0.75f)
    val minutes = words(NumberFormat.getInstance().format(replay.minutes), 60f, 700, wide - unit.wide - 8, least = 0.5f)
    val half = (wide - 18) / 2
    val columns = listOf("Top songs" to replay.songs, "Top artists" to replay.artists).map { (name, all) ->
        listOf(null to words(name, 13f, 600, half, 0.7f)) + all.take(5).mapIndexed { n, entry -> words("${n + 1}", 15f, 600, half, 0.6f) to words(entry.tune.title, 15f, 600, half - 16) }
    }
    val row = 24f
    val lists = columns.maxOf { it.size } * row
    val facts = words(listOfNotNull(songCount(replay.plays), if (replay.streak == 1) "1 day in a row" else "${replay.streak} days in a row", replay.hour?.let { "mostly at " + Replay.clock(it) }).joinToString(" · "), 13f, 500, wide, 0.7f, least = 0.7f)
    val side = 190f
    // What's left over goes between the parts.
    val gap = (high - 2 * top - name.high - time.high - side - minutes.high - lists - facts.high) / 4
    high to {
        var y = top
        words(name, edge, y); y += name.high
        words(time, edge, y); y += time.high + gap
        cover(look.cover, (CardPaper.WIDTH - side) / 2, y, side, 16f, floats = true); y += side + gap
        words(minutes, edge, y)
        words(unit, edge + minutes.wide + 8, y + (minutes.firstBaseline - unit.firstBaseline) / CardPaper.SCALE); y += minutes.high + gap
        columns.forEachIndexed { n, rows -> rows.forEachIndexed { m, (place, text) -> val x = edge + n * (half + 18); place?.let { words(it, x, y + m * row) }; words(text, if (place == null) x else x + 16, y + m * row) } }
        words(facts, edge, high - top - facts.high)
    }
}

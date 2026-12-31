package com.transformer.anyformat.ui

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.automirrored.rounded.KeyboardTab
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Start
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.VolumeMute
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.Beat
import com.transformer.anyformat.music.MusicHaptics
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune
import java.util.Date
import kotlin.math.roundToInt

private enum class PlayerLeaf(val title: String) { all(""), feels("Music Haptics"), sleeps("Sleep timer"), speeds("Speed"), part("Repeat a part") }
@Composable internal fun ColumnScope.PlayerMenu(tune: Tune, vinyl: MutableState<Boolean>, close: () -> Unit) {
    var leaf by remember { mutableStateOf(PlayerLeaf.all) }
    if (leaf != PlayerLeaf.all) { MenuItem(leaf.title, Icons.AutoMirrored.Rounded.ArrowBackIos, "Back") { leaf = PlayerLeaf.all }; MenuLine() }
    when (leaf) {
        PlayerLeaf.all -> {
            TuneMenuItems(tune, close)
            MenuLine()
            MenuItem(if (vinyl.value) "Show the cover" else "Turn it into a record", if (vinyl.value) Icons.Rounded.Image else Icons.Rounded.Album) { close(); CardState.side = CardState.Side.cover; vinyl.value = !vinyl.value; Prefs.set("vinyl", vinyl.value); Feel.land() }
            if (MusicHaptics.isPossible && MusicHaptics.isOn) MenuItem("Music Haptics", Icons.Rounded.Vibration, MusicHaptics.part.title, more = true) { leaf = PlayerLeaf.feels }
            MenuItem("Sleep timer", Icons.Rounded.Bedtime, more = true) { leaf = PlayerLeaf.sleeps }
            MenuItem("Equalizer", Icons.Rounded.Tune) { close(); CardState.equalizer = true }
            MenuItem("Speed", Icons.Rounded.Speed, if (Player.speed == 1f) null else speedText(Player.speed), more = true) { leaf = PlayerLeaf.speeds }
            if (!Player.isLive) MenuItem("Repeat a part", Icons.Rounded.Repeat, Player.loop?.takeIf { it.to != null }?.let(::partText), more = true) { leaf = PlayerLeaf.part }
            MenuItem("Stop and clear", Icons.Rounded.Close, danger = true) { close(); Player.isOpen = false; Player.close() }
        }
        PlayerLeaf.feels -> for (part in MusicHaptics.Part.entries) MenuItem(part.title, chosen = MusicHaptics.part == part) { MusicHaptics.part = part; close() }
        PlayerLeaf.sleeps -> SleepItems(close)
        PlayerLeaf.part -> {
            val loop = Player.loop
            MenuItem("Begin here", Icons.Rounded.Start) { close(); Player.startLoop() }
            if (loop != null && loop.to == null) MenuItem("End here", Icons.AutoMirrored.Rounded.KeyboardTab) { close(); Player.endLoop() }
            if (loop != null) MenuItem("Turn off", Icons.Rounded.Close, danger = true) { close(); Player.forgetLoop() }
        }
        PlayerLeaf.speeds -> for (speed in listOf(0.5f, 0.75f, 0.9f, 1f, 1.1f, 1.25f, 1.5f, 2f)) MenuItem(speedText(speed), chosen = Player.speed == speed) { Player.speed = speed; close() }
    }
}
internal fun partText(loop: Player.Loop) = clockText(loop.from) + " – " + clockText(loop.to ?: loop.from)
internal fun speedText(speed: Float) = if (speed == 1f) "Normal" else "${speed.toString().removeSuffix(".0")}×"

@Composable internal fun SleepItems(close: () -> Unit) {
    val sleep = Player.sleep
    val context = LocalContext.current
    if (sleep is Player.Sleep.At) { Text("Stops at ${DateFormat.getTimeFormat(context).format(Date(sleep.time))}", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), Theme.second, style = Type.footnote) }
    for (minutes in listOf(5, 15, 30, 45, 60, 90)) MenuItem("$minutes minutes") { Player.sleepUntil(Player.Sleep.At(System.currentTimeMillis() + minutes * 60_000L)); close() }
    MenuItem("End of this song", chosen = sleep == Player.Sleep.EndOfSong) { Player.sleepUntil(Player.Sleep.EndOfSong); close() }
    if (sleep != null) MenuItem("Turn off", danger = true) { Player.sleepUntil(null); close() }
}

/** Where the song is. Only this is drawn again while it goes on. */
@Composable internal fun Scrubber(touched: () -> Unit) {
    val clock = Player.clock
    val isLive = Player.isLive
    val moves = Player.isPlaying && !Player.isBuffering && !isLive && Player.isOpen
    var held by remember { mutableStateOf<Float?>(null) }
    fun time() = held?.let { it * clock.length } ?: clock.time
    val grip by animateFloatAsState(if (held == null) 0f else 1f, Springs.touch, label = "held")
    Ticks(moves)
    // Where the part that's repeated is. While its end isn't chosen, both ends are the same.
    fun place(time: Double) = (time / clock.length).toFloat().coerceIn(0f, 1f)
    val marks = Player.loop?.takeIf { clock.length > 0 }?.let { place(it.from)..place(it.to ?: it.from) }
    Column(Modifier.height(52.dp)) {
        StretchBar({ if (moves) Frames.slow; if (isLive) 1f else if (clock.length > 0) ((if (moves) Player.now else clock.time) / clock.length).toFloat() else 0f }, held, { if (it != null) touched(); held = it },
            Modifier.testTag("position").semantics {
                contentDescription = "Position"
                text = AnnotatedString("${clockText(time())} of ${clockText(clock.length)}")
                progressBarRangeInfo = ProgressBarRangeInfo(if (clock.length > 0) (time() / clock.length).toFloat().coerceIn(0f, 1f) else 0f, 0f..1f)
                setProgress { Player.seek(it * clock.length); true }
            }, enabled = !isLive && clock.length > 0, wave = { if (isLive) null else Beat.pulse?.wave(60) }, marks = marks) { Player.seek(it * clock.length); Feel.land() }
        val style = Type.caption.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")
        Row(Modifier.fillMaxWidth().graphicsLayer { translationY = 5.dp.toPx() * grip }, verticalAlignment = Alignment.CenterVertically) {
            val gone by remember(isLive) { derivedStateOf { if (isLive) "LIVE" else clockText(time()) } }
            val left by remember(isLive) { derivedStateOf { if (isLive || clock.length <= 0) "" else "-" + clockText((clock.length - time()).coerceAtLeast(0.0)) } }
            val quiet = Modifier.graphicsLayer { alpha = mix(0.55f, 1f, grip.coerceIn(0f, 1f)) }.clearAndSetSemantics {}.widthIn(min = 54.dp)
            Text(gone, quiet, style = style, maxLines = 1)
            Box(Modifier.weight(1f).heightIn(min = 22.dp), Alignment.Center) { Under(Modifier.graphicsLayer { alpha = 1 - grip.coerceIn(0f, 1f) }) }
            Text(left, quiet, style = style, maxLines = 1, textAlign = TextAlign.End)
        }
    }
}
/** The format, or the part that's repeated. */
@Composable internal fun Under(modifier: Modifier) = AnimatedContent(Player.loop to Player.format, modifier, transitionSpec = { fadeIn(fade()) togetherWith fadeOut(fade()) }, contentAlignment = Alignment.Center, label = "format") { (loop, format) ->
    if (loop != null) LoopPill(loop) else if (format.isNotEmpty()) Row(Modifier.graphicsLayer { alpha = 0.55f }.testTag("format").clearAndSetSemantics {}.background(Color.White.copy(0.10f), CircleShape).padding(horizontal = 8.dp, vertical = 2.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Icon(Icons.Rounded.GraphicEq, null, Modifier.size(13.dp), Color.White)
        Text(format, style = Type.caption.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable private fun LoopPill(loop: Player.Loop) = Box(Modifier.offset(y = 6.dp).requiredHeight(44.dp).tap(scale = 0.94f) { Feel.tap(); if (loop.to == null) Player.endLoop() else Player.forgetLoop() }.testTag("loop").clearAndSetSemantics { contentDescription = if (loop.to == null) "The part ends here" else "Stop repeating the part" }, Alignment.Center) {
    // There's more to tap than one sees, most of it below: above, there's the bar.
    Row(Modifier.offset(y = (-6).dp).background(Color.White.copy(0.9f), CircleShape).padding(horizontal = 10.dp, vertical = 3.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
        Icon(if (loop.to == null) Icons.AutoMirrored.Rounded.KeyboardTab else Icons.Rounded.Repeat, null, Modifier.size(14.dp), Color.Black)
        Text(if (loop.to == null) "End here" else partText(loop), color = Color.Black, style = Type.caption.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"), maxLines = 1)
        if (loop.to != null) Icon(Icons.Rounded.Close, null, Modifier.size(12.dp), Color.Black.copy(0.6f))
    }
}

/** The volume of the phone. The keys on its side move it too. */
@Composable internal fun VolumeBar(touched: () -> Unit) {
    var held by remember { mutableStateOf<Float?>(null) }
    Loud.Listens()
    val grip by animateFloatAsState(if (held == null) 0f else 1f, Springs.touch, label = "held")
    val low by animateFloatAsState(if ((held ?: 1f) <= 0f) 1.25f else 1f, Springs.touch, label = "low")
    val high by animateFloatAsState(if ((held ?: 0f) >= 1f) 1.25f else 1f, Springs.touch, label = "high")
    Row(Modifier.fillMaxWidth().height(40.dp).testTag("volume").clearAndSetSemantics {
        contentDescription = "Volume"
        text = AnnotatedString("${(Loud.level * 100).roundToInt()} percent")
        progressBarRangeInfo = ProgressBarRangeInfo(Loud.level, 0f..1f)
        setProgress { Loud.set(it); true }
    }, Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
        Icon(Icons.Rounded.VolumeMute, null, Modifier.size(19.dp).graphicsLayer { scaleX = low; scaleY = low; alpha = mix(0.55f, 1f, grip.coerceIn(0f, 1f)) }, Color.White)
        StretchBar({ Loud.level }, held, { if (it != null) touched(); held = it }, Modifier.weight(1f), moved = Loud::set) { Loud.set(it) }
        Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, Modifier.size(19.dp).graphicsLayer { scaleX = high; scaleY = high; alpha = mix(0.55f, 1f, grip.coerceIn(0f, 1f)) }, Color.White)
    }
}

/** One of the small buttons in the last row. What's on has a silver ground. */
@Composable internal fun Round(icon: ImageVector, name: String, on: Boolean, tag: String = name.lowercase(), modifier: Modifier = Modifier, action: () -> Unit) {
    val part by animateFloatAsState(if (on) 1f else 0f, Springs.touch, label = "round")
    GlowButton(name, { Feel.tap(); action() }, modifier.testTag("now-$tag").semantics { selected = on }, 46.dp) {
        Spacer(Modifier.size(40.dp).graphicsLayer { scaleX = mix(0.5f, 1f, part); scaleY = scaleX; alpha = part.coerceIn(0f, 1f) }.background(Color.White.copy(0.9f), CircleShape))
        Icon(icon, null, Modifier.size(23.dp), androidx.compose.ui.graphics.lerp(Color.White.copy(0.72f), Color.Black, part.coerceIn(0f, 1f)))
    }
}

/** A ring that leaves the button with every beat, while the hand feels it. */
@Composable internal fun Modifier.thumps(on: Boolean): Modifier {
    val alive = on && Player.isPlaying && Beat.isLive && !Frames.still && Player.isOpen
    Ticks(alive)
    if (!alive) return this
    return drawBehind {
        Frames.time
        val beat = Beat.strength(0)
        drawCircle(Color.White, 20.dp.toPx() * mix(0.98f, 1.34f, beat), alpha = 0.75f * beat, style = Stroke(1.5.dp.toPx()))
    }
}

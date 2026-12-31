package com.transformer.anyformat.ui

import android.text.format.DateFormat
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Start
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.VolumeMute
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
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
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Puts something at a place of the big player, in dp. Whatever moves it is asked while drawing. */
internal fun Modifier.at(place: Rect, u: Float, move: GraphicsLayerScope.() -> Unit = {}): Modifier = graphicsLayer { translationX = place.left * u; translationY = place.top * u; move() }.requiredSizeOf(place.width * u, place.height * u, u)

/** What the big player shows. The cover and the three big buttons aren't in here: they fly above it, because the small player has them too. */
@Composable internal fun NowPlaying(tune: Tune, face: Shown, quiet: MutableState<Boolean>, vinyl: MutableState<Boolean>) {
    val u = face.u
    val side = CardState.side
    val isLyrics = side == CardState.Side.lyrics
    val isQuiet = quiet.value && isLyrics
    /** Goes up with every touch, so that the controls stay a while. */
    var touches by remember { mutableIntStateOf(0) }
    val touched = { touches++; quiet.value = false }
    val context = LocalContext.current
    LaunchedEffect(isLyrics, Player.isPlaying, touches, tune.id, Player.isOpen) {
        // Whoever sings along needs the words, not the buttons. Whoever listens to a screen reader needs the buttons.
        if (!isLyrics || !Player.isPlaying || !Player.isOpen || context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true) { quiet.value = false; return@LaunchedEffect }
        delay(5000)
        quiet.value = true
    }
    val reads = isLyrics && Player.isPlaying && Player.isOpen
    DisposableEffect(reads) { Awake.set("lyrics", reads); onDispose { Awake.set("lyrics", false) } }

    val whole = face.plans.cover
    Box(Modifier.graphicsLayer { translationX = (whole.size.width / 2 - 60) * u; translationY = (whole.insets.top - 6) * u + face.card(face.part).top; alpha = ramp(face.part, 0.7f, 1f) }.size(120.dp, 30.dp)
        .testTag("now-close").clickable(null, null, onClickLabel = "Close the player", role = Role.Button) { face.moves.settle(0f) }.semantics { contentDescription = "Close the player" }, Alignment.Center) {
        Spacer(Modifier.size(38.dp, 5.dp).background(Color.White.copy(0.36f), CircleShape))
    }
    Stage(tune, face, side, isQuiet, touched)
    Names(tune, face)
    Actions(tune, face, vinyl) { quiet.value = false }
    val controls = face.plans.let { if (side == CardState.Side.cover) it.cover else it.other }.controls
    Column(Modifier.at(controls, u) { alpha = ramp(face.part, 0.5f, 0.95f) * (1 - face.moves.quiet.value).coerceIn(0f, 1f); translationY += face.sunk + 30 * u * face.moves.quiet.value }.then(if (isQuiet) Modifier.clearAndSetSemantics {} else Modifier)) {
        Scrubber(touched)
        Spacer(Modifier.height(92.dp))
        if (!whole.isShort) VolumeBar(touched)
        LowerRow(tune, side, touched)
    }
    // A touch where the controls were brings them back.
    if (isQuiet) Box((if (face.lies) Modifier.at(controls, u) else Modifier.at(Rect(0f, whole.size.height - 150, whole.size.width, whole.size.height), u)).testTag("now-wake").clickable(null, null, onClickLabel = "Show the controls", role = Role.Button) { touched() }.semantics { contentDescription = "Show the controls" })
}

/** The lyrics or the queue, in the place the cover left. */
@Composable private fun Stage(tune: Tune, face: Shown, side: CardState.Side, isQuiet: Boolean, touched: () -> Unit) {
    val u = face.u
    val plan = face.plans.other
    val pulls = remember(face.moves) { PullsCard(face.moves) }
    // Wide enough for what glows, and down to the lowest edge: the lyrics use it when the controls are gone.
    val room = Rect(plan.stage.left - 12, plan.stage.top, plan.stage.right + 12, plan.size.height)
    val low = if (plan.lies) 0f else plan.size.height - plan.stage.bottom
    AnimatedContent(side, Modifier.at(room, u) { alpha = ramp(face.part, 0.45f, 0.95f); translationY += face.gone }, transitionSpec = {
        (fadeIn(tween(260, 60)) + slideInVertically(Springs.of(0.46f, 0.84f)) { (46 * u).toInt() }) togetherWith fadeOut(tween(160))
    }, label = "stage") { shown ->
        when (shown) {
            CardState.Side.cover -> Spacer(Modifier.fillMaxSize())
            CardState.Side.lyrics -> Box(Modifier.fillMaxSize()) {
                LyricsView(tune, low.dp, { face.moves.quiet.value.coerceIn(0f, 1f) }, pulls, touched)
                if (!Player.isLive) Box(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = (low + 14).dp).graphicsLayer { alpha = (1 - face.moves.quiet.value).coerceIn(0f, 1f) }.placedWhile(!isQuiet)) { SingControl(touched) }
            }
            CardState.Side.queue -> QueueView(Modifier.padding(bottom = low.dp), pulls)
        }
    }
}

// MARK: Names

/** The name gives way while the cover flies past it, so that they never lie on top of each other. */
@Composable private fun Names(tune: Tune, face: Shown) {
    val u = face.u
    val isBeside by remember { derivedStateOf { face.moves.side.value > 0.55f } }
    val plan = if (isBeside) face.plans.other else face.plans.cover
    val room = Rect(plan.names.left, plan.names.top, plan.names.right - 98, plan.names.bottom)
    Column(Modifier.at(room, u) {
        val way = face.moves.side.value
        alpha = maxOf(1 - way / 0.3f, (way - 0.8f) / 0.18f).coerceIn(0f, 1f) * ramp(face.part, 0.55f, 0.9f)
        translationY += face.sunk
    }, Arrangement.Center) {
        val album = tune.albumPage; val artist = tune.artistPage
        Marquee(tune.title, Type.title3, Modifier.testTag("now-title").then(if (album != null) Modifier.clickable(null, null, onClickLabel = "Open the album") { Go.open(album) } else Modifier).rises(tune.id, tune.title))
        (tune.artist ?: tune.detail)?.takeIf { it.isNotEmpty() }?.let { by ->
            Marquee(by, Type.title3.copy(fontWeight = FontWeight.Normal), Modifier.padding(top = 2.dp).then(if (artist != null) Modifier.clickable(null, null, onClickLabel = "Open the artist") { Go.open(artist) } else Modifier).rises(tune.id, by, 70), Color.White.copy(0.6f))
        }
    }
}

/** The heart, and the menu with everything else. */
@Composable private fun Actions(tune: Tune, face: Shown, vinyl: MutableState<Boolean>, wakes: () -> Unit) {
    val u = face.u
    val room = face.plans.cover.names.let { Rect(it.right - 90, it.center.y - 22, it.right + 2, it.center.y + 22) }
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.at(room, u) {
        alpha = ramp(face.part, 0.55f, 0.95f)
        translationX += (face.plans.other.names.right - face.plans.cover.names.right) * u * face.moves.side.value
        translationY += (face.plans.other.names.center.y - face.plans.cover.names.center.y) * u * face.moves.side.value + face.sunk
    }, verticalAlignment = Alignment.CenterVertically) {
        val likes = MusicStore.likes(tune)
        val jump = remember { Animatable(1f, 0.001f) }
        LaunchedEffect(CardState.hearts) { if (CardState.hearts > 0) { jump.animateTo(1.32f, tween(90)); jump.animateTo(1f, Springs.of(0.4f, 0.4f, 0.001f)) } }
        GlowButton(if (likes) "Remove from liked" else "Like", {
            MusicStore.toggleLike(tune)
            if (MusicStore.likes(tune)) { CardState.hearts++; Feel.land() } else Feel.tap()
        }, Modifier.testTag("like").onPlaced { Hearts.button = it }, 44.dp) {
            Icon(if (likes) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, null, Modifier.size(25.dp).graphicsLayer { scaleX = jump.value; scaleY = jump.value }, Color.White)
        }
        Box(Modifier.padding(start = 4.dp)) {
            Box(Modifier.testTag("now-more").size(44.dp).tap(scale = 0.86f) { wakes(); menu = true }.semantics { contentDescription = "More" }, Alignment.Center) {
                Icon(Icons.Rounded.MoreHoriz, null, Modifier.size(32.dp).background(Color.White.copy(0.14f), CircleShape).padding(6.dp), Color.White)
            }
            GlassMenu(menu, { menu = false }) { More(tune, vinyl) { menu = false } }
        }
    }
}

private enum class PlayerLeaf(val title: String) { all(""), feels("Music Haptics"), sleeps("Sleep timer"), speeds("Speed"), part("Repeat a part") }
@Composable private fun ColumnScope.More(tune: Tune, vinyl: MutableState<Boolean>, close: () -> Unit) {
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
private fun partText(loop: Player.Loop) = clockText(loop.from) + " – " + clockText(loop.to ?: loop.from)
private fun speedText(speed: Float) = if (speed == 1f) "Normal" else "${speed.toString().removeSuffix(".0")}×"

@Composable private fun SleepItems(close: () -> Unit) {
    val sleep = Player.sleep
    val context = LocalContext.current
    if (sleep is Player.Sleep.At) { Text("Stops at ${DateFormat.getTimeFormat(context).format(Date(sleep.time))}", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), Theme.second, style = Type.footnote) }
    for (minutes in listOf(5, 15, 30, 45, 60, 90)) MenuItem("$minutes minutes") { Player.sleepUntil(Player.Sleep.At(System.currentTimeMillis() + minutes * 60_000L)); close() }
    MenuItem("End of this song", chosen = sleep == Player.Sleep.EndOfSong) { Player.sleepUntil(Player.Sleep.EndOfSong); close() }
    if (sleep != null) MenuItem("Turn off", danger = true) { Player.sleepUntil(null); close() }
}

// MARK: The big buttons

/** Play and the two beside it. They travel all the way from the small player to their places in the big one. */
@Composable internal fun Buttons(face: Shown, hides: Boolean) {
    val isOpen = Player.isOpen
    fun Modifier.flies(room: Float, from: Float, light: () -> Float, place: () -> Offset): Modifier = graphicsLayer {
        val spot = place()
        translationX = spot.x - room / 2 * face.u; translationY = spot.y - room / 2 * face.u + 30 * face.u * face.moves.quiet.value * face.part
        scaleX = mix(from, 1f, face.part); scaleY = scaleX
        alpha = light() * mix(1f, 1 - face.moves.quiet.value, face.part).coerceIn(0f, 1f)
    }
    // The small player has no way back: there it fades away with the rest.
    val hasPrevious by remember(face) { derivedStateOf { face.part > 0.3f } }
    Box(if (hides) Modifier.placedWhile(false).clearAndSetSemantics {} else Modifier) {
        SkipButton(Modifier.testTag("now-previous").flies(CardPlan.SKIP, 0.6f, { ramp(face.part, 0.35f, 0.9f) }, face::previous).placedWhile(hasPrevious), back = true, size = 31.dp, room = CardPlan.SKIP.dp)
        GlowButton(if (Player.isPlaying) "Pause" else "Play", { Feel.tap(); Player.toggle() }, Modifier.testTag(if (isOpen) "now-toggle" else "mini-toggle").flies(CardPlan.TOGGLE, 21 / 45f, { 1f }, face::toggle), CardPlan.TOGGLE.dp) {
            if (Player.isBuffering) CircularProgressIndicator(Modifier.size(40.dp), Color.White, 3.5.dp, Color.White.copy(0.15f)) else PlayGlyph(Player.isPlaying, size = 45.dp)
        }
        SkipButton(Modifier.testTag(if (isOpen) "now-next" else "mini-next").flies(CardPlan.SKIP, 17 / 31f, { 1f }, face::next), size = 31.dp, room = CardPlan.SKIP.dp)
    }
}

// MARK: Bars

/** Where the song is. Only this is drawn again while it goes on. */
@Composable private fun Scrubber(touched: () -> Unit) {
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
@Composable private fun Under(modifier: Modifier) = AnimatedContent(Player.loop to Player.format, modifier, transitionSpec = { fadeIn(fade()) togetherWith fadeOut(fade()) }, contentAlignment = Alignment.Center, label = "format") { (loop, format) ->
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
@Composable private fun VolumeBar(touched: () -> Unit) {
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

// MARK: The lower row

@Composable private fun LowerRow(tune: Tune, side: CardState.Side, touched: () -> Unit) = Row(Modifier.fillMaxWidth().height(52.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    val context = LocalContext.current
    fun turn(to: CardState.Side) { touched(); CardState.side = if (side == to) CardState.Side.cover else to }
    Round(Icons.Rounded.Lyrics, "Lyrics", side == CardState.Side.lyrics) { turn(CardState.Side.lyrics) }
    if (tune.source == "youtube" || tune.source == "match" || tune.kind == "video") Round(Icons.Rounded.SmartDisplay, "Video", Player.showsVideo) { touched(); CardState.side = CardState.Side.cover; Player.setVideo(!Player.showsVideo) }
    if (MusicHaptics.isPossible) Round(Icons.Rounded.Vibration, "Music Haptics", MusicHaptics.isOn, "haptics", Modifier.thumps(MusicHaptics.isOn)) {
        touched()
        MusicHaptics.isOn = !MusicHaptics.isOn
        if (MusicHaptics.isOn) Feel.success()
        Player.say(if (!MusicHaptics.isOn) "Music Haptics is off" else if (tune.isLive || Player.showsVideo) "Music Haptics is on. It works with songs, not with this." else "Music Haptics is on. Hold your phone and feel it.")
    }
    Round(Icons.Rounded.Speaker, "Speakers and headphones", false, "speakers") { touched(); Speakers.open(context) }
    if (Player.sleep != null) Box {
        var menu by remember { mutableStateOf(false) }
        Round(Icons.Rounded.Bedtime, "Sleep timer", false, "sleep") { touched(); menu = true }
        GlassMenu(menu, { menu = false }) { SleepItems { menu = false } }
    }
    Round(Icons.AutoMirrored.Rounded.QueueMusic, "Queue", side == CardState.Side.queue) { turn(CardState.Side.queue) }
}

@Composable private fun Round(icon: ImageVector, name: String, on: Boolean, tag: String = name.lowercase(), modifier: Modifier = Modifier, action: () -> Unit) {
    val part by animateFloatAsState(if (on) 1f else 0f, Springs.touch, label = "round")
    GlowButton(name, { Feel.tap(); action() }, modifier.testTag("now-$tag").semantics { selected = on }, 46.dp) {
        Spacer(Modifier.size(40.dp).graphicsLayer { scaleX = mix(0.5f, 1f, part); scaleY = scaleX; alpha = part.coerceIn(0f, 1f) }.background(Color.White.copy(0.9f), CircleShape))
        Icon(icon, null, Modifier.size(23.dp), androidx.compose.ui.graphics.lerp(Color.White.copy(0.72f), Color.Black, part.coerceIn(0f, 1f)))
    }
}

/** A ring that leaves the button with every beat, while the hand feels it. */
@Composable private fun Modifier.thumps(on: Boolean): Modifier {
    val alive = on && Player.isPlaying && Beat.isLive && !Frames.still && Player.isOpen
    Ticks(alive)
    if (!alive) return this
    return drawBehind {
        Frames.time
        val beat = Beat.strength(0)
        drawCircle(Color.White, 20.dp.toPx() * mix(0.98f, 1.34f, beat), alpha = 0.75f * beat, style = Stroke(1.5.dp.toPx()))
    }
}

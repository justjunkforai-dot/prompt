package com.transformer.anyformat.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalViewConfiguration
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.MusicHaptics
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune
import kotlinx.coroutines.delay

/** Puts something at a place of the big player, in dp. Whatever moves it is asked while drawing. */
internal fun Modifier.at(place: Rect, u: Float, move: GraphicsLayerScope.() -> Unit = {}): Modifier = graphicsLayer { translationX = place.left * u; translationY = place.top * u; move() }.requiredSizeOf(place.width * u, place.height * u, u)

/** Moves the picture only. What's touched stays where it was. */
private fun Modifier.sinks(by: () -> Float): Modifier = drawWithContent { translate(top = by()) { this@drawWithContent.drawContent() } }

/** What the big player shows. The cover and the three big buttons aren't in here: they fly above it, because the small player has them too. */
@Composable internal fun NowPlaying(tune: Tune, face: Shown, quiet: MutableState<Boolean>, isAway: Boolean, vinyl: MutableState<Boolean>) {
    val u = face.u
    val side = CardState.side
    val isLyrics = side == CardState.Side.lyrics
    val isQuiet = isAway && isLyrics
    /** Goes up with every touch, so that the controls stay a while. */
    var touches by remember { mutableIntStateOf(0) }
    val touched = { touches++; quiet.value = false }
    val context = LocalContext.current
    LaunchedEffect(isLyrics, Player.isPlaying, touches, tune.id, Player.isOpen, quiet.value) {
        // Whoever sings along needs the words, not the buttons. Whoever listens to a screen reader needs the buttons.
        if (!isLyrics || !Player.isPlaying || !Player.isOpen || context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true) { quiet.value = false; return@LaunchedEffect }
        delay(5000)
        quiet.value = true
    }
    val reads = isLyrics && Player.isPlaying && Player.isOpen
    DisposableEffect(reads) { Awake.set("lyrics", reads); onDispose { Awake.set("lyrics", false) } }

    val whole = face.plans.cover
    Box(Modifier.graphicsLayer { translationX = (whole.size.width / 2 - 60) * u; translationY = (whole.insets.top - 6) * u + face.card(face.part).top; alpha = ramp(face.part, 0.7f, 1f) }.size(120.dp, 30.dp)
        .testTag("now-close").press(label = "Close the player") { face.moves.settle(0f) }.semantics { contentDescription = "Close the player" }, Alignment.Center) {
        Spacer(Modifier.size(38.dp, 5.dp).background(Color.White.copy(0.36f), CircleShape))
    }
    Stage(tune, face, side, isQuiet, touched)
    Names(tune, face)
    Actions(tune, face, vinyl) { quiet.value = false }
    val controls = face.plans.let { if (side == CardState.Side.cover) it.cover else it.other }.controls
    Column(Modifier.sinks { 30 * u * face.moves.quiet.value }.at(controls, u) { alpha = ramp(face.part, 0.5f, 0.95f) * (1 - face.moves.quiet.value).coerceIn(0f, 1f); translationY += face.sunk }.then(if (isQuiet) Modifier.clearAndSetSemantics {} else Modifier)) {
        Scrubber(touched)
        Spacer(Modifier.height(92.dp))
        if (!whole.isShort) VolumeBar(touched)
        LowerRow(tune, side, vinyl, touched)
    }
    // A touch where the controls were brings them back.
    if (isQuiet) Box((if (face.lies) Modifier.at(controls, u) else Modifier.at(Rect(0f, whole.size.height - 150, whole.size.width, whole.size.height), u)).testTag("now-wake").press(label = "Show the controls") { touched() }.semantics { contentDescription = "Show the controls" })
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
        Marquee(tune.title, Type.title3, Modifier.testTag("now-title").then(if (album != null) Modifier.press(label = "Open the album", role = null) { Go.open(album) } else Modifier).rises(tune.id, tune.title))
        (tune.artist ?: tune.detail)?.takeIf { it.isNotEmpty() }?.let { by ->
            Marquee(by, Type.title3.copy(fontWeight = FontWeight.Normal), Modifier.padding(top = 2.dp).then(if (artist != null) Modifier.press(label = "Open the artist", role = null) { Go.open(artist) } else Modifier).rises(tune.id, by, 70), Color.White.copy(0.6f))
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
            GlassMenu(menu, { menu = false }) { PlayerMenu(tune, vinyl) { menu = false } }
        }
    }
}

// MARK: The big buttons

/** Play and the two beside it. They travel all the way from the small player to their places in the big one. */
@Composable internal fun Buttons(face: Shown, hides: Boolean) {
    val isOpen = Player.isOpen
    fun Modifier.flies(room: Float, from: Float, light: () -> Float, place: () -> Offset): Modifier = sinks { 30 * face.u * face.moves.quiet.value * face.part }.graphicsLayer {
        val spot = place()
        translationX = spot.x - room / 2 * face.u; translationY = spot.y - room / 2 * face.u
        scaleX = mix(from, 1f, face.part); scaleY = scaleX
        alpha = light() * mix(1f, 1 - face.moves.quiet.value, face.part).coerceIn(0f, 1f)
    }
    // The small player has no way back: there it fades away with the rest.
    val hasPrevious by remember(face) { derivedStateOf { face.part > 0.3f } }
    // On the small player they're less than half as big, and so is what answers: a third of the bar's height wouldn't.
    val usual = LocalViewConfiguration.current
    val tall = remember(usual) { object : androidx.compose.ui.platform.ViewConfiguration by usual { override val minimumTouchTargetSize get() = androidx.compose.ui.unit.DpSize(98.dp, 126.dp) } }
    CompositionLocalProvider(LocalViewConfiguration provides if (isOpen) usual else tall) { Box(if (hides) Modifier.placedWhile(false).clearAndSetSemantics {} else Modifier) {
        SkipButton(Modifier.testTag("now-previous").flies(CardPlan.SKIP, 0.6f, { ramp(face.part, 0.35f, 0.9f) }, face::previous).placedWhile(hasPrevious), back = true, size = 31.dp, room = CardPlan.SKIP.dp)
        GlowButton(if (Player.isPlaying) "Pause" else "Play", { Feel.tap(); Player.toggle() }, Modifier.testTag(if (isOpen) "now-toggle" else "mini-toggle").flies(CardPlan.TOGGLE, 21 / 45f, { 1f }, face::toggle), CardPlan.TOGGLE.dp) {
            if (Player.isBuffering) CircularProgressIndicator(Modifier.size(40.dp), Color.White, 3.5.dp, Color.White.copy(0.15f)) else PlayGlyph(Player.isPlaying, size = 45.dp)
        }
        SkipButton(Modifier.testTag(if (isOpen) "now-next" else "mini-next").flies(CardPlan.SKIP, 17 / 31f, { 1f }, face::next), size = 31.dp, room = CardPlan.SKIP.dp)
    } }
}

// MARK: The lower row

@Composable private fun LowerRow(tune: Tune, side: CardState.Side, vinyl: MutableState<Boolean>, touched: () -> Unit) = Row(Modifier.fillMaxWidth().height(52.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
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
    Round(Icons.Rounded.Album, if (vinyl.value) "Show the cover" else "Turn it into a record", vinyl.value, "record") {
        touched(); CardState.side = CardState.Side.cover
        if (Player.showsVideo) Player.setVideo(false)
        vinyl.value = !vinyl.value; Prefs.set("vinyl", vinyl.value); Feel.land()
    }
    Round(Icons.Rounded.Speaker, "Speakers and headphones", false, "speakers") { touched(); Speakers.open(context) }
    if (Player.sleep != null) Box {
        var menu by remember { mutableStateOf(false) }
        Round(Icons.Rounded.Bedtime, "Sleep timer", false, "sleep") { touched(); menu = true }
        GlassMenu(menu, { menu = false }) { SleepItems { menu = false } }
    }
    Round(Icons.AutoMirrored.Rounded.QueueMusic, "Queue", side == CardState.Side.queue) { turn(CardState.Side.queue) }
}

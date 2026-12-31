package com.transformer.anyformat.ui

import android.os.Build
import android.view.RoundedCorner
import android.view.View
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A number that a finger can move and a spring can take over, at any moment and without a jump. */
internal class Moving(start: Float, private val scope: CoroutineScope) {
    var value by mutableFloatStateOf(start); private set
    var isRunning by mutableStateOf(false); private set
    private var job: Job? = null
    fun set(new: Float) { job?.cancel(); job = null; isRunning = false; value = new }
    fun go(to: Float, how: AnimationSpec<Float>, speed: Float = 0f, soft: Boolean = false, then: () -> Unit = {}) {
        job?.cancel()
        isRunning = true
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val me = coroutineContext[Job]
            if (soft) evenIfStill { animate(value, to, speed, how) { new, _ -> value = new } } else animate(value, to, speed, how) { new, _ -> value = new }
            if (job === me) isRunning = false
            then()
        }
    }
}

/** Where the big player is on its way between the small one and the whole screen, and what a finger does to it. */
internal class CardMoves(private val scope: CoroutineScope) {
    /** 0 is the small player, 1 the whole screen. Everything in between is one shape that grows. */
    val open = Moving(if (Player.isOpen) 1f else 0f, scope)
    /** 0 is the cover in the middle, 1 the one in the corner. */
    val side = Moving(if (CardState.side == CardState.Side.cover) 0f else 1f, scope)
    /** 1 when the controls have stepped aside for the lyrics. */
    val quiet = Moving(0f, scope)
    /** How far the cover was pulled to the side, in pixels; and the names in the small player. */
    val aside = Moving(0f, scope)
    val nudge = Moving(0f, scope)
    /** Where [open] is going. */
    var goal = open.value; private set
    /** The cover was thrown out by hand: then the next one is just there. */
    var cuts by mutableStateOf(false)
    /** The height of the screen, and how far the card's upper edge has to go, in pixels. */
    var high = 1f
    val travel: Float get() = max(CardState.spot?.top ?: 0f, high * 0.4f)

    fun settle(to: Float, speed: Float = 0f) {
        goal = to
        CardState.covers = false
        if (open.value != to || open.isRunning) if (Frames.still) open.go(to, tween(260), soft = true) else open.go(to, CARD, speed.coerceIn(-12f, 12f))
        Player.isOpen = to == 1f
    }
    /** The finger has it. */
    fun drag(to: Float) { CardState.covers = false; open.set(to.coerceIn(0f, 1f)) }
    /** The finger let go, at so many pixels a second. */
    fun release(speed: Float) {
        val fast = -speed / travel
        val coming = open.value + fast * 0.16f
        settle(if (goal == 1f) if (coming < 0.8f) 0f else 1f else if (coming > 0.14f) 1f else 0f, fast)
    }

    /** The cover flies off to one side, and the next one comes in from the other. */
    fun throwAway(way: Int, far: Float) {
        Feel.tap()
        cuts = true
        aside.go(way * far, tween(170, easing = FastOutLinearInEasing)) {
            if (way < 0) Player.next() else Player.stepBack()
            aside.set(-way * far)
            aside.go(0f, Springs.of(0.46f, 0.84f, 0.5f))
            scope.launch { delay(600); cuts = false }
        }
    }
    /** The same in the small player, for the names. */
    fun skip(way: Int, u: Float) {
        Feel.tap()
        nudge.go(way * 170 * u, tween(130, easing = FastOutLinearInEasing)) {
            if (way < 0) Player.next() else Player.stepBack()
            nudge.set(-way * 120 * u)
            nudge.go(0f, Springs.of(0.46f, 0.84f, 0.5f))
        }
    }
    companion object { val CARD = Springs.of(0.5f, 0.87f, 0.0004f) }
}

/** The card's shape: a part of the whole screen. */
private class Part(private val rect: Rect, private val corner: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Rounded(RoundRect(rect, CornerRadius(min(corner, rect.minDimension / 2))))
}

/** Everything in the big player is placed only while some of it can be seen. */
internal fun Modifier.placedIf(shows: () -> Boolean): Modifier = layout { what, limits -> val made = what.measure(limits); layout(made.width, made.height) { if (shows()) made.place(0, 0) } }

internal fun Modifier.placedWhile(shows: Boolean): Modifier = if (shows) this else layout { what, limits -> val made = what.measure(limits); layout(made.width, made.height) {} }

/** Over everything: the small player, and the big one it grows into. */
@Composable fun PlayerCard() {
    val moves = rememberCoroutineScope().let { scope -> remember { CardMoves(scope) } }
    val last = remember { arrayOfNulls<Tune>(1) }
    val tune = Player.tune ?: last[0]
    last[0] = tune
    val isOpen = Player.isOpen
    val focus = LocalFocusManager.current
    LaunchedEffect(isOpen) {
        // The keyboard would stay in front of it.
        if (isOpen) focus.clearFocus()
        if (moves.goal != if (isOpen) 1f else 0f) moves.settle(if (isOpen) 1f else 0f)
        // Nobody would find out by themselves.
        if (isOpen && !Prefs.bool("cover-hint")) { delay(1600); Prefs.set("cover-hint", true); Player.say("Tap the cover twice to like it. Hold it, and it turns into a record.") }
    }
    val isResting by remember { derivedStateOf { moves.open.value >= 1f && !moves.open.isRunning } }
    LaunchedEffect(isResting) { if (isResting) { delay(600); CardState.covers = true } }
    // The music can end while there's no screen: the next one mustn't begin with hidden pages.
    DisposableEffect(Unit) { onDispose { CardState.covers = false } }
    if (tune == null || Player.tune == null && !isOpen && CardState.here == 0f && moves.open.value == 0f) return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        // These things have fixed places, so the letters can't grow without end.
        CompositionLocalProvider(LocalDensity provides Density(density.density, min(density.fontScale, 1.3f))) { Card(tune, moves, Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())) }
    }
}

@Composable private fun Card(tune: Tune, moves: CardMoves, whole: Size) {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val view = LocalView.current
    val u = density.density
    val system = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val insets = Rect(system.getLeft(density, direction) / u, system.getTop(density) / u, system.getRight(density, direction) / u, system.getBottom(density) / u)
    val names = min(54 * density.fontScale, 80f)
    val size = Size(whole.width / u, whole.height / u)
    val plans = remember(size, insets, names) { Plans(CardPlan(size, insets, CardState.Side.cover, false, names), CardPlan(size, insets, CardState.Side.lyrics, false, names)) }
    val shownSide = CardState.side
    val isCover = shownSide == CardState.Side.cover
    LaunchedEffect(isCover) { moves.side.go(if (isCover) 0f else 1f, Springs.swap) }
    val quiet = remember { mutableStateOf(false) }
    LaunchedEffect(quiet.value) { moves.quiet.go(if (quiet.value) 1f else 0f, Springs.swap) }
    val hasSpot by remember { derivedStateOf { CardState.spot != null } }
    moves.high = whole.height
    val corner = remember(view.rootWindowInsets) { screenCorner(view) }
    val face = remember(plans, whole, corner) { Shown(moves, plans, whole, u, corner) }

    val isUp by remember { derivedStateOf { moves.open.value > 0f } }
    val isBusy by remember { derivedStateOf { moves.open.isRunning || moves.side.isRunning || moves.aside.isRunning } }
    // Built once out of sight, so that it doesn't stumble the first time it opens.
    var isMade by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(900); isMade = true }
    if (isUp) isMade = true
    if (Player.isOpen) PredictiveBackHandler { events ->
        try {
            events.collect { if (!Frames.still) moves.drag(1 - 0.34f * soft(it.progress)) }
            moves.settle(0f)
        } catch (e: CancellationException) { if (Player.isOpen) moves.settle(1f); throw e }
    }
    if (!hasSpot && !isUp) return
    val plays by animateFloatAsState(if (Player.isPlaying) 1f else 0f, Springs.cover, label = "breath")
    // What's behind gets darker.
    if (isUp) Spacer(Modifier.fillMaxSize().graphicsLayer { alpha = 0.55f * moves.open.value.coerceIn(0f, 1f) }.background(Color.Black))
    val touch = rememberUpdatedState(face)
    val vinyl = remember { mutableStateOf(Prefs.bool("vinyl")) }
    val stage = remember { Stage() }
    // The film takes the place of the cover.
    val hides = animateFloatAsState(if (Player.showsVideo && Player.isOpen && isCover) 0f else 1f, fade(), label = "film")
    val breath = { plays }
    Box(Modifier.fillMaxSize().then(if (isBusy || Frames.always) Modifier.smooth() else Modifier).graphicsLayer {
        val now = face
        val part = now.part
        clip = part < 1f
        shape = if (part < 1f) Part(now.card(part), now.corner(part)) else RectangleShape
        alpha = now.light * if (part > 0f) 1f else CardState.here
    }.pointerInput(Unit) { pulls(moves) { touch.value } }
        .semantics { if (isUp) { paneTitle = "Player"; dismiss("Close the player") { moves.settle(0f); true } } }) {
        if (isMade) Box(Modifier.fillMaxSize().placedIf { isUp }) {
            Light(tune, face, isUp)
            // Under the letters: on wide screens it reaches as far as them.
            Box(Modifier.onCover(face, breath, { 1f }, { hides.value })) { StageGlow(stage, true) }
            NowPlaying(tune, face, quiet, vinyl)
        }
        // It would only get in the way of a screen reader when it's covered.
        val isSmall by remember { derivedStateOf { moves.open.value < 0.5f } }
        if (hasSpot && isSmall) MiniNames(tune, face)
        Cover(tune, face, breath, { hides.value }, stage, vinyl)
        Buttons(face, quiet.value && !isCover)
        if (isMade) Box(Modifier.fillMaxSize().placedIf { isUp }) { Film(face) }
        if (isUp) Notice(Player.isOpen, Modifier, Modifier.layout { what, limits ->
            // Above the cover, or over the lower end of the list: never over the names.
            val above = isCover && !plans.cover.lies
            val room = if (above) Rect(0f, 0f, size.width, size.height) else plans.other.stage
            val made = what.measure(limits.copy(minWidth = 0, minHeight = 0, maxWidth = (room.width * u).toInt()))
            val low = if (plans.cover.lies) size.height - max(insets.bottom, 14f) else room.bottom
            layout(limits.maxWidth, limits.maxHeight) { made.place((room.center.x * u - made.width / 2).toInt(), if (above) ((insets.top + 28) * u).toInt() else (low * u).toInt() - made.height - (8 * u).toInt()) }
        })
    }
}

internal class Plans(val cover: CardPlan, val other: CardPlan)

/** Where everything is right now, in pixels. Asked for only while drawing, so that nothing has to be laid out again on the way. */
private const val HALF = 0.4f
internal class Shown(val moves: CardMoves, val plans: Plans, val whole: Size, val u: Float, private val screenCorner: Float) {
    // Without a small player it grows out of where one would be.
    private val instead = Rect(12 * u, whole.height - 140 * u, whole.width - 12 * u, whole.height - 82 * u)
    /** Where the small player is. It moves when bars come and go; whoever asks while drawing is only drawn again. */
    val spot: Rect get() = CardState.spot ?: instead
    /** How far it is, 0…1. Without animations it's always one or the other. */
    val part: Float get() { val at = moves.open.value; return if (Frames.still) if (at > HALF) 1f else 0f else at.coerceIn(0f, 1f) }
    /** Without animations, one of them fades out, and then the other one fades in. */
    val light: Float get() { val at = moves.open.value; return if (!Frames.still) 1f else if (at > HALF) (at - HALF) / (1 - HALF) else 1 - at / HALF }
    val lies: Boolean get() = plans.cover.lies
    fun card(part: Float) = Rect(mix(spot.left, 0f, part), mix(spot.top, 0f, part), mix(spot.right, whole.width, part), mix(spot.bottom, whole.height, part))
    fun corner(part: Float): Float = mix(MiniFace.RADIUS * u, max(screenCorner, 16 * u), part) * if (screenCorner > 8 * u) 1f else 1 - ramp(part, 0.9f, 1f)

    // The cover, by its middle and its width.
    fun coverWide(pause: Float): Float { val s = moves.side.value; return mix(MiniFace.COVER * u, mix(plans.cover.cover.width, plans.other.cover.width, s) * u * (1 - 0.22f * pause * (1 - s).coerceIn(0f, 1f)), part) }
    val coverX: Float get() = mix(spot.left + (MiniFace.INSET + MiniFace.COVER / 2) * u, mix(plans.cover.cover.center.x, plans.other.cover.center.x, moves.side.value) * u, part)
    val coverY: Float get() = mix(spot.center.y, mix(plans.cover.cover.center.y, plans.other.cover.center.y, moves.side.value) * u, part)
    /** How far the cover has gone from where it belongs in the big player: things around it go along. */
    val gone: Float get() = coverY - mix(plans.cover.cover.center.y, plans.other.cover.center.y, moves.side.value) * u

    private val toggleAt get() = spot.let { Offset(it.right - (6 + 1.5f * MiniFace.BUTTON) * u, it.center.y) }
    private val nextAt get() = spot.let { Offset(it.right - (6 + 0.5f * MiniFace.BUTTON) * u, it.center.y) }
    fun toggle() = lerp(toggleAt, plans.cover.toggle)
    fun next() = lerp(nextAt, plans.cover.next)
    fun previous() = lerp(toggleAt, plans.cover.previous)
    private fun lerp(from: Offset, to: Offset) = part.let { Offset(mix(from.x, to.x * u, it), mix(from.y, to.y * u, it)) }
    /** How far the controls have gone from their place. */
    val sunk: Float get() = (spot.center.y - plans.cover.toggle.y * u) * (1 - part)
}

/** How round the corners of the screen itself are, in pixels. */
private fun screenCorner(view: View): Float = if (Build.VERSION.SDK_INT >= 31) (view.rootWindowInsets?.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0).toFloat() else 0f

private enum class CardPull { none, card, cover, names, ignored }
/** One finger for all of it: up and down moves the card, to the side changes the song. */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.pulls(moves: CardMoves, face: () -> Shown) = awaitEachGesture {
    val first = awaitFirstDown(requireUnconsumed = false)
    val tracker = VelocityTracker().apply { addPointerInputChange(first) }
    val now = face()
    val u = now.u
    val slop = viewConfiguration.touchSlop
    var pull = CardPull.none
    var way = Offset.Zero
    var from = 0f
    try {
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == first.id } ?: break
            // Bars, lists and the record know what to do with it themselves.
            if (change.isConsumed) { if (pull == CardPull.none) pull = CardPull.ignored; if (pull == CardPull.ignored && change.pressed) continue }
            tracker.addPointerInputChange(change)
            way += change.positionChange()
            if (pull == CardPull.none && way.getDistance() > slop) {
                val isSmall = moves.goal == 0f
                val at = Offset(first.position.x / u, first.position.y / u)
                val plan = now.plans.cover
                val isCover = CardState.side == CardState.Side.cover
                pull = if (abs(way.y) > abs(way.x)) {
                    // Lyrics and the queue scroll by themselves. On its way, the card can be caught anywhere.
                    if (moves.open.isRunning || (if (isSmall) way.y < 0 else way.y > 0 && (isCover || !stage(now).contains(at)))) CardPull.card else CardPull.ignored
                } else if (isSmall) CardPull.names
                else if (isCover && !Player.showsVideo && moves.open.value > 0.98f && plan.cover.inflate(20f).contains(at)) CardPull.cover else CardPull.ignored
                // What goes beyond the threshold counts: when the phone is busy, a whole swipe can come in one piece.
                way *= 1 - slop / way.getDistance()
                from = when (pull) { CardPull.card -> moves.open.value; CardPull.cover -> moves.aside.value; CardPull.names -> moves.nudge.value; else -> 0f }
            }
            when (pull) {
                CardPull.card -> moves.drag(from - way.y / moves.travel)
                CardPull.cover -> moves.aside.set(from + way.x)
                CardPull.names -> moves.nudge.set(from + way.x * 0.8f)
                else -> {}
            }
            if (pull != CardPull.none && pull != CardPull.ignored) change.consume()
            if (!change.pressed) break
        }
        val speed = tracker.calculateVelocity()
        when (pull) {
            CardPull.card -> moves.release(speed.y)
            CardPull.cover -> moves.aside.value.let { far -> val coming = far + speed.x * 0.16f; if (abs(far) > 90 * u || abs(coming) > 260 * u && coming * far >= 0) moves.throwAway(if (far < 0) -1 else 1, now.whole.width) else moves.aside.go(0f, Springs.of(0.46f, 0.84f, 0.5f), speed.x) }
            CardPull.names -> moves.nudge.value.let { far -> val coming = far + speed.x * 0.16f; if (abs(far) > 70 * u || abs(coming) > 200 * u && coming * far >= 0) moves.skip(if (far < 0) -1 else 1, u) else moves.nudge.go(0f, Springs.of(0.3f, 0.62f, 0.5f), speed.x * 0.8f) }
            else -> {}
        }
        pull = CardPull.none
    } finally {
        // The system took the finger away.
        when (pull) { CardPull.card -> moves.release(0f); CardPull.cover -> moves.aside.go(0f, Springs.of(0.46f, 0.84f, 0.5f)); CardPull.names -> moves.nudge.go(0f, Springs.of(0.46f, 0.84f, 0.5f)); else -> {} }
    }
}
private fun stage(now: Shown): Rect = now.plans.other.stage

/** Lists that are at their beginning pull the whole card down. */
internal class PullsCard(private val moves: CardMoves) : NestedScrollConnection {
    private var isPulling = false
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (!isPulling || source != NestedScrollSource.UserInput) return Offset.Zero
        moves.drag(moves.open.value - available.y / moves.travel)
        if (moves.open.value >= 1f) isPulling = false
        return available
    }
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (available.y <= 0 || source != NestedScrollSource.UserInput) return Offset.Zero
        isPulling = true
        moves.drag(moves.open.value - available.y / moves.travel)
        return available
    }
    override suspend fun onPreFling(available: Velocity): Velocity { if (!isPulling) return Velocity.Zero; isPulling = false; moves.release(available.y); return available }
}

/** The light of the cover, behind everything. New colours spread from where the cover is. */
@Composable private fun Light(tune: Tune, face: Shown, runs: Boolean) {
    val plan = if (CardState.side == CardState.Side.cover) face.plans.cover else face.plans.other
    val source = Offset(plan.cover.center.x / plan.size.width, plan.cover.center.y / plan.size.height)
    LivingCover(tune, Modifier.fillMaxSize().graphicsLayer { alpha = ramp(face.part, 0f, 0.14f) }, 1f, true, runs, source.takeIf { !face.moves.cuts }, shade = true)
}

/** What's written on the small player. It goes along with the cover, and gives way to the big letters. */
@Composable private fun MiniNames(tune: Tune, face: Shown) {
    val u = face.u
    val wide by remember(face) { derivedStateOf { face.spot.width } }
    var menu by remember { mutableStateOf(false) }
    val left = (MiniFace.INSET + MiniFace.COVER + 11) * u
    // Pushed to the left they slip under the cover, and don't come out on its other side.
    val room = remember(u) { GenericShape { size, _ -> addRect(Rect(-(11 + MiniFace.COVER / 2) * u, 0f, size.width, size.height)) } }
    Box(Modifier.graphicsLayer {
        clip = true; shape = room
        val part = face.part
        val spot = face.spot
        translationX = spot.left + left + (face.coverX + face.coverWide(0f) / 2) - (spot.left + (MiniFace.INSET + MiniFace.COVER) * u)
        translationY = face.coverY - spot.height / 2
        alpha = 1 - ramp(part, 0f, 0.2f)
    }.requiredSizeOf(wide - left - (2 * MiniFace.BUTTON + 6) * u, MiniFace.HEIGHT * u, u), Alignment.CenterStart) {
        Column(Modifier.graphicsLayer { val far = face.moves.nudge.value; translationX = far; alpha = 1 - min(1f, abs(far) / (130 * u)) }.clearAndSetSemantics {}) {
            Marquee(tune.title, Type.subheadline.copy(fontWeight = FontWeight.SemiBold), Modifier.rises(tune.id, tune.title))
            (tune.artist ?: tune.detail)?.takeIf { it.isNotEmpty() }?.let { Marquee(it, Type.caption, Modifier.rises(tune.id, it, 70), Theme.second) }
        }
    }
    val source = remember { MutableInteractionSource() }
    Box(Modifier.graphicsLayer { translationX = face.spot.left; translationY = face.spot.top }.requiredSizeOf(wide - (2 * MiniFace.BUTTON + 6) * u, MiniFace.HEIGHT * u, u).placedIf { face.moves.open.value == 0f }
        .testTag("mini-player").semantics { contentDescription = "Now playing: ${tune.title}" }
        .combinedClickable(source, null, onClickLabel = "Open the player", role = Role.Button, onLongClickLabel = "More", onLongClick = { Feel.hold(); menu = true }) { face.moves.settle(1f) }) {
        GlassMenu(menu, { menu = false }) {
            TuneMenuItems(tune) { menu = false }
            MenuLine()
            MenuItem("Stop and clear", Icons.Rounded.Close, danger = true) { menu = false; Player.close() }
        }
    }
}
/** So many pixels, whatever there's room for. */
internal fun Modifier.requiredSizeOf(wide: Float, high: Float, u: Float): Modifier = requiredSize((wide / u).coerceAtLeast(0f).dp, (high / u).coerceAtLeast(0f).dp)

/** Where the cover is right now. It's laid out only once, at its full size. */
private fun Modifier.onCover(face: Shown, plays: () -> Float, bump: () -> Float, light: () -> Float): Modifier {
    val side = face.plans.cover.cover.width * face.u
    return graphicsLayer {
        val size = face.coverWide(1 - plays()) / side * bump()
        scaleX = size; scaleY = size
        transformOrigin = TransformOrigin.Center
        val aside = if (face.part > 0.5f) face.moves.aside.value * (1 - face.moves.side.value).coerceIn(0f, 1f) else 0f
        translationX = face.coverX - side / 2 + aside
        translationY = face.coverY - side / 2
        rotationZ = aside / face.u / 70
        alpha = light()
    }.requiredSizeOf(side, side, face.u)
}

/** There's one cover. It flies from the small player to the middle of the screen, and to the corner when the lyrics come. */
@Composable private fun Cover(tune: Tune, face: Shown, plays: () -> Float, light: () -> Float, stage: Stage, vinyl: MutableState<Boolean>) {
    val u = face.u
    val side = face.plans.cover.cover.width * u
    val isUp by remember { derivedStateOf { face.moves.open.value > 0.02f } }
    val isBig = isUp && Player.isOpen && CardState.side == CardState.Side.cover && !Player.showsVideo
    // When another cover lands in the small player, this one gives way and springs back.
    val scope = rememberCoroutineScope()
    val bump = remember { Moving(1f, scope) }
    val landed = Catch.count
    LaunchedEffect(landed) { if (landed > 0 && !Frames.still) bump.go(1.22f, tween(80)) { bump.go(1f, Springs.of(0.42f, 0.42f, 0.001f)) } }
    Box(Modifier.onCover(face, plays, { bump.value }, light).clearAndSetSemantics {}) {
        CoverStage(tune, Player.index, isBig, vinyl.value && Player.isOpen, face.moves.cuts, { face.coverWide(1 - plays()) / u }, { at, colors ->
            if (!MusicStore.likes(tune)) MusicStore.toggleLike(tune)
            Hearts.burst(at, Hearts.goal(), colors) { CardState.hearts++; Feel.land() }
        }, { vinyl.value = !vinyl.value; Prefs.set("vinyl", vinyl.value) }, Modifier.fillMaxSize(), side.toInt().coerceAtMost(1080), stage)
    }
}

/** Sheets and questions that belong to the player. */
@Composable fun PlayerSheets() {
    if (CardState.equalizer) Sheet({ CardState.equalizer = false }, "Equalizer") { EqualizerSheet { CardState.equalizer = false } }
    Library.details?.let { tune -> Sheet({ Library.details = null }, "Song details") { SongDetails(tune) } }
    var signsIn by remember { mutableStateOf(false) }
    if (signsIn) SignIn { signsIn = false; Player.resume() }
    val problem = Player.problem
    if (problem != null && Library.filing == null && !CardState.equalizer) Alert("This didn't play", problem.message, { Player.problem = null }, buttons = buildList {
        if (problem.browser) add(AlertButton("Sign in to YouTube", strong = true) { signsIn = true })
        add(AlertButton("Try again", strong = !problem.browser) { Player.resume() })
        add(AlertButton("OK"))
    })
}

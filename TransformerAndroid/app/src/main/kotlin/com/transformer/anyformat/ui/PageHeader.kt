package com.transformer.anyformat.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune

/** The background of an album, artist or playlist: its own colours, darker towards the songs. */
@Composable fun PageGlow(tune: Tune?, modifier: Modifier = Modifier) {
    val shades by rememberShades(tune)
    val light = animateFloatAsState(if (shades != null) 1f else 0f, Motion.fade(), label = "glow")
    Box(modifier.fillMaxSize().background(Theme.ink).drawWithCache {
        val colours = shades?.let { glow(it) }
        val dark = Brush.verticalGradient(0f to Color.Black.copy(0.10f), 0.5f to Color.Black.copy(0.56f), 1f to Color.Black.copy(0.78f))
        onDrawBehind { colours?.let { it(light.value); drawRect(dark, alpha = light.value) } }
    })
}

/** How far a page was scrolled, and how far it's pulled down over its beginning. Only to be read while laying out or drawing. */
@Stable class Pull(private val list: LazyListState) : NestedScrollConnection {
    private val spring = Animatable(0f)
    private var held by mutableFloatStateOf(0f)
    /** How far below its place the page is held. It gives way less and less. */
    val down: Float get() = if (held > 0f) held * 0.55f / (1f + held / 1400f) else 0f
    /** How far the first thing on the page has gone up. Very far when it's off the screen altogether. */
    val up: Float get() = if (list.firstVisibleItemIndex > 0) 1e6f else list.firstVisibleItemScrollOffset.toFloat()
    /** 0…1 on the way to [distance]. */
    fun part(distance: Float): Float = (up / distance).coerceIn(0f, 1f)

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (held <= 0f || available.y >= 0f) return Offset.Zero
        val used = maxOf(-held, available.y / 0.55f)
        held += used
        return Offset(0f, maxOf(available.y, used * 0.55f))
    }
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
        held += available.y
        return Offset(0f, available.y)
    }
    override suspend fun onPreFling(available: Velocity): Velocity {
        if (held <= 0f) return Velocity.Zero
        spring.snapTo(held)
        spring.animateTo(0f, spring(0.86f, 260f)) { held = maxOf(0f, value) }
        held = 0f
        return available
    }
}
@Composable fun rememberPull(list: LazyListState) = remember(list) { Pull(list) }
/** For the list itself: it follows the finger. */
fun Modifier.pulled(pull: Pull): Modifier = nestedScroll(pull).graphicsLayer { translationY = pull.down }

/** A cover that grows when the page is pulled down, and steps back when it's scrolled away. */
@Composable fun LivelyCover(side: Dp, pull: Pull, modifier: Modifier = Modifier, cover: @Composable (Modifier) -> Unit) = Box(modifier.fillMaxWidth(), Alignment.Center) {
    cover(Modifier.graphicsLayer {
        val whole = side.toPx()
        val gone = (pull.up / whole).coerceIn(0f, 1f)
        val size = 1f + pull.down / whole * 0.55f - gone * 0.18f
        scaleX = size; scaleY = size
        transformOrigin = TransformOrigin(0.5f, 1f)
        alpha = (1f - (gone - 0.45f).coerceAtLeast(0f) * 1.6f).coerceIn(0f, 1f)
    }.size(side))
}
/** What lies under a big cover: soft, and drawn only once. */
fun Modifier.floats(radius: Dp): Modifier = graphicsLayer { shadowElevation = 26.dp.toPx(); shape = androidx.compose.foundation.shape.RoundedCornerShape(radius); ambientShadowColor = Color.Black; spotShadowColor = Color.Black }

/** An artist's picture from edge to edge. It lies behind the page: scrolled away it lags behind a little, pulled down it stretches. */
@Composable fun HeroPicture(artist: Tune, height: Dp, pull: Pull) = CoverPicture(artist, Modifier.fillMaxWidth().height(height).graphicsLayer {
    val size = 1f + pull.down / this.size.height
    scaleX = size; scaleY = size
    transformOrigin = TransformOrigin(0.5f, 0f)
    translationY = -minOf(pull.up, this.size.height * 1.6f) * 0.65f
    alpha = (1.25f - pull.up / this.size.height).coerceIn(0f, 1f)
    compositingStrategy = CompositingStrategy.Offscreen
}.drawWithContent {
    drawContent()
    drawRect(fades, blendMode = BlendMode.DstIn)
}.zooms(LocalZoomKey.current, 0.dp), radius = 0.dp, hasEdge = false)
private val fades = Brush.verticalGradient(0f to Color.Black, 0.52f to Color.Black, 1f to Color.Transparent)

/** An artist's name on the picture, with the two buttons that matter. */
@Composable fun HeroTitle(artist: Tune, detail: String?, songs: List<Tune>, height: Dp, modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(height).background(Brush.verticalGradient(0.45f to Color.Transparent, 0.82f to Color.Black.copy(0.34f), 1f to Color.Transparent)), Alignment.BottomStart) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 14.dp), Arrangement.spacedBy(14.dp), Alignment.Bottom) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Text(artist.title, Modifier.semantics { heading() }, style = Type.largeTitle.copy(fontSize = if (artist.title.length > 14) Type.largeTitle.fontSize else Type.largeTitle.fontSize * 1.15f, lineHeight = Type.largeTitle.lineHeight * 1.1f, shadow = Shadow(Color.Black.copy(0.4f), blurRadius = 16f)), maxLines = 2, overflow = TextOverflow.Ellipsis)
            detail?.let { Text(it, style = Type.footnote.copy(fontWeight = FontWeight.Medium), color = Color.White.copy(0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (songs.isNotEmpty()) {
            Box(Modifier.size(48.dp).tap(scale = 0.9f) { Feel.tap(); Player.play(songs, shuffled = true) }.testTag("shuffle-all").pane(24.dp).semantics { contentDescription = "Shuffle" }, Alignment.Center) { Icon(Icons.Rounded.Shuffle, null, Modifier.size(22.dp), Color.White) }
            PlayCircle(songs)
        }
    }
}
/** The one loud button of a page. */
@Composable fun PlayCircle(songs: List<Tune>, side: Dp = 56.dp, label: String = "Play") = Box(Modifier.size(side).tap(scale = 0.9f) { Feel.tap(); Player.play(songs) }.testTag("play-all").background(Theme.silver, CircleShape).semantics { contentDescription = label }, Alignment.Center) {
    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(side * 0.56f), Color.Black)
}

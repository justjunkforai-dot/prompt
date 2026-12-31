package com.transformer.anyformat.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Black glass: charcoal depth behind, translucent surfaces in front, silver instead of colour. */
object Theme {
    val ink = Color(0xFF090A0B)
    val charcoal = Color(0xFF1B1C1F)
    val silver = Brush.verticalGradient(listOf(Color.White, Color(0xFFADADAD)))
    val edge = Brush.linearGradient(listOf(Color.White.copy(0.28f), Color.White.copy(0.05f), Color.White.copy(0.10f)))
    /** Text that isn't the main thing. */
    val second = Color.White.copy(0.62f)
    val third = Color.White.copy(0.38f)
}

/** Inter, which was drawn after the same models as the iPhone's letters. */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
val Letters = androidx.compose.ui.text.font.FontFamily(listOf(300, 400, 500, 600, 700, 800).map { weight ->
    androidx.compose.ui.text.font.Font(com.transformer.anyformat.R.font.inter, FontWeight(weight), variationSettings = androidx.compose.ui.text.font.FontVariation.Settings(androidx.compose.ui.text.font.FontVariation.weight(weight)))
})

/** The sizes of text, named as on the iPhone. */
object Type {
    val largeTitle = TextStyle(fontFamily = Letters, fontSize = 33.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)
    val title = TextStyle(fontFamily = Letters, fontSize = 27.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp)
    val title2 = TextStyle(fontFamily = Letters, fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp)
    val title3 = TextStyle(fontFamily = Letters, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold)
    val headline = TextStyle(fontFamily = Letters, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
    val body = TextStyle(fontFamily = Letters, fontSize = 16.sp, lineHeight = 22.sp)
    val subheadline = TextStyle(fontFamily = Letters, fontSize = 14.sp, lineHeight = 19.sp)
    val footnote = TextStyle(fontFamily = Letters, fontSize = 13.sp, lineHeight = 17.sp)
    val caption = TextStyle(fontFamily = Letters, fontSize = 12.sp, lineHeight = 16.sp)
}

/** How things move. */
object Motion {
    /** The one for nearly everything: quick, with a hint of weight. */
    fun <T> snappy() = spring<T>(dampingRatio = 0.82f, stiffness = 420f)
    /** Big things, like the player that grows out of its small one. */
    fun <T> card() = spring<T>(dampingRatio = 0.86f, stiffness = 260f)
    /** Things that are touched. */
    fun <T> bouncy() = spring<T>(dampingRatio = 0.6f, stiffness = 480f)
    fun <T> fade() = tween<T>(260)
}

@Composable fun TransformerTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(primary = Color.White, onPrimary = Color.Black, secondary = Color(0xFFBFC2C8), background = Theme.ink, onBackground = Color.White, surface = Theme.charcoal, onSurface = Color.White,
        surfaceVariant = Color(0xFF26282C), onSurfaceVariant = Color(0xFFC9CBD0), surfaceContainer = Color(0xFF1B1C1F), surfaceContainerHigh = Color(0xFF232529), surfaceContainerHighest = Color(0xFF2B2D32), outline = Color(0xFF54565C))
    MaterialTheme(colors, typography = Typography(bodyLarge = Type.body, bodyMedium = Type.subheadline, bodySmall = Type.caption, titleLarge = Type.title2, titleMedium = Type.headline, labelLarge = Type.headline)) {
        val usual = LocalOverscrollFactory.current
        CompositionLocalProvider(LocalContentColor provides Color.White, LocalOverscrollFactory provides remember(usual) { usual as? LightStretch ?: usual?.let(::LightStretch) }, content = content)
    }
}

/** Glass needs something behind it to bend, so the black isn't flat: two very soft pools of light. */
@Composable fun Backdrop(modifier: Modifier = Modifier) = Canvas(modifier.fillMaxSize()) {
    drawRect(Brush.verticalGradient(listOf(Theme.charcoal, Theme.ink)))
    drawRect(Brush.radialGradient(listOf(Color.White.copy(0.10f), Color.Transparent), Offset(size.width * 0.12f, size.height * 0.02f), 380.dp.toPx()))
    drawRect(Brush.radialGradient(listOf(Color(0xFF8C99B8).copy(0.13f), Color.Transparent), Offset(size.width, size.height * 0.72f), 420.dp.toPx()))
}

/** Repeated content (rows, format tiles): a quieter pane, cheap enough for long lists. */
fun Modifier.pane(radius: Dp = 16.dp, pressed: Boolean = false): Modifier {
    val shape = RoundedCornerShape(radius)
    return clip(shape).background(Color.White.copy(if (pressed) 0.16f else 0.065f)).border(0.6.dp, Theme.edge, shape)
}

/** Everything that can be tapped gives way a little under the finger. No ripples. */
fun Modifier.tap(enabled: Boolean = true, scale: Float = 0.965f, label: String? = null, role: Role? = Role.Button, onTap: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val size by animateFloatAsState(if (pressed) scale else 1f, if (pressed) tween(120) else Motion.bouncy(), label = "tap")
    graphicsLayer { scaleX = size; scaleY = size; alpha = if (enabled) 1f - (1f - size) * 5f else 0.4f }
        .clickable(source, null, enabled, label, role, onTap)
}

/** The one loud thing on screen: a silver pill with black text. */
@Composable fun SilverButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, onTap: () -> Unit) =
    Row(modifier.tap(enabled, onTap = onTap).background(Theme.silver, CircleShape).heightIn(min = 50.dp).padding(horizontal = 24.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        icon?.let { Icon(it, null, Modifier.size(20.dp), Color.Black) }
        Text(text, color = Color.Black, style = Type.headline, maxLines = 1)
    }

@Composable fun GlassButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, onTap: () -> Unit) =
    Row(modifier.tap(enabled, onTap = onTap).pane(25.dp).heightIn(min = 50.dp).padding(horizontal = 24.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        icon?.let { Icon(it, null, Modifier.size(20.dp), Color.White) }
        Text(text, color = Color.White, style = Type.body.copy(fontWeight = FontWeight.Medium), maxLines = 1)
    }

/** A round button with only a picture on it; [label] is what screen readers and the tests call it. */
@Composable fun IconTap(icon: ImageVector, label: String, modifier: Modifier = Modifier, size: Dp = 24.dp, room: Dp = 44.dp, tint: Color = Color.White, enabled: Boolean = true, onTap: () -> Unit) =
    Box(modifier.size(room).tap(enabled, scale = 0.86f, onTap = onTap).semantics { contentDescription = label }, Alignment.Center) { Icon(icon, null, Modifier.size(size), tint) }

/** White on white can't be read: switches that are on get a grey track. */
@Composable fun SilverSwitch(on: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, change: (Boolean) -> Unit) = Switch(on, change, modifier, enabled = enabled, colors = SwitchDefaults.colors(
    checkedThumbColor = Color.White, checkedTrackColor = Color(0xFF8A8D93), checkedBorderColor = Color.Transparent, uncheckedThumbColor = Color(0xFFB8BABF), uncheckedTrackColor = Color.White.copy(0.14f), uncheckedBorderColor = Color.Transparent))

/** Two to four choices next to each other, with a pane that slides under the chosen one. */
@Composable fun <T> Segments(choices: List<Pair<T, String>>, chosen: T, modifier: Modifier = Modifier, choose: (T) -> Unit) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth().height(38.dp).pane(19.dp)) {
        val width = maxWidth / choices.size
        val at by androidx.compose.animation.core.animateDpAsState(width * choices.indexOfFirst { it.first == chosen }.coerceAtLeast(0), Motion.snappy(), label = "segment")
        Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(at.roundToPx(), 0) }.size(width, 38.dp).padding(3.dp).clip(CircleShape).background(Color.White.copy(0.20f)))
        Row { for ((value, name) in choices) Box(Modifier.size(width, 38.dp).tap(scale = 0.97f, role = Role.Tab) { choose(value) }.semantics { selected = value == chosen; contentDescription = name }, Alignment.Center) {
            Text(name, style = Type.subheadline.copy(fontWeight = if (value == chosen) FontWeight.SemiBold else FontWeight.Medium), color = if (value == chosen) Color.White else Theme.second, maxLines = 1)
        } }
    }
}

/** A line in a settings pane. */
@Composable fun SettingRow(title: String, modifier: Modifier = Modifier, about: String? = null, icon: ImageVector? = null, onTap: (() -> Unit)? = null, end: @Composable RowScope.() -> Unit = {}) =
    Row((if (onTap != null) modifier.tap(scale = 0.985f, onTap = onTap) else modifier).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        icon?.let { Icon(it, null, Modifier.size(22.dp), Color.White) }
        androidx.compose.foundation.layout.Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(title, style = Type.body)
            about?.let { Text(it, style = Type.footnote, color = Theme.second) }
        }
        end()
    }

@Composable fun Centered(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) = Box(modifier.fillMaxSize(), Alignment.Center, content = content)

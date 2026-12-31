package com.transformer.anyformat.ui

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.transformer.anyformat.music.Tiles
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.told
import com.transformer.anyformat.music.Equalizer
import com.transformer.anyformat.music.Flow
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.MusicHaptics
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.SongCache
import com.transformer.anyformat.music.SoundQuality
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Suppress("EnumEntryName") internal enum class SettingsPage(val title: String) { main("Music settings"), equalizer("Equalizer"), widgets("Widgets") }

/** Everything about music that can be set. It has a header of its own, because some lines lead further in. */
@Composable fun MusicSettingsSheet(close: () -> Unit) = MusicSettings(SettingsPage.main, close)

@Composable internal fun MusicSettings(start: SettingsPage, close: () -> Unit) {
    var page by rememberSaveable { mutableStateOf(start) }
    val list = rememberLazyListState()
    BackHandler(page != SettingsPage.main) { page = SettingsPage.main }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = if (page == SettingsPage.main) 20.dp else 8.dp, end = 12.dp, top = 2.dp, bottom = 8.dp).heightIn(min = 44.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            if (page != SettingsPage.main) IconTap(Icons.AutoMirrored.Rounded.ArrowBack, "Back") { page = SettingsPage.main }
            Text(page.title, Modifier.weight(1f).semantics { heading() }, style = Type.title2)
            Box(Modifier.tap(onTap = close).heightIn(min = 44.dp).padding(horizontal = 10.dp), Alignment.Center) { Text("Done", style = Type.headline) }
        }
        AnimatedContent(page, transitionSpec = {
            val way = if (targetState == SettingsPage.main) -1 else 1
            (slideInHorizontally(Motion.card()) { it / 4 * way } + fadeIn(Motion.fade())) togetherWith (slideOutHorizontally(Motion.card()) { -it / 4 * way } + fadeOut(Motion.fade()))
        }, label = "settings") { shown ->
            when (shown) {
                SettingsPage.main -> AllSettings(list, close) { page = it }
                SettingsPage.equalizer -> EqualizerSheet(close)
                SettingsPage.widgets -> WidgetsPage()
            }
        }
    }
}

@Composable private fun AllSettings(list: LazyListState, close: () -> Unit, open: (SettingsPage) -> Unit) {
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var isSigningIn by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxWidth().testTag("settings"), list, PaddingValues(top = 4.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(26.dp)) {
        item("sound") { SoundSettings() }
        item("offline") { OfflineSettings() }
        item("playing") { PlayingSettings(close) { open(SettingsPage.equalizer) } }
        item("haptics") { HapticsSettings() }
        item("widgets") { Section(null, about = "For the home screen: what's playing, your mixes, new songs and quick buttons.") { SettingRow("Widgets", Modifier.testTag("widgets"), icon = Icons.Rounded.Widgets, onTap = { open(SettingsPage.widgets) }) { Onward() } } }
        item("motion") { MotionSettings() }
        item("storage") { StorageSettings(scope) }
        item("backup") { BackupSettings(scope) { message = it } }
        item("engine") { EngineSettings(scope, { isSigningIn = true }) { message = it } }
    }
    message?.let { text -> Alert("Music", text, { message = null }) }
    if (isSigningIn) SignIn { isSigningIn = false }
}

@Composable private fun SoundSettings() = Section("Sound quality", about = "Nothing is ever compressed again on the way. The player shows the format you're hearing.") {
    val chosen = Prefs.text("sound-quality") ?: SoundQuality.original.name
    for (quality in SoundQuality.entries) {
        if (quality.ordinal > 0) Line()
        SettingRow(quality.title, Modifier.testTag("quality-" + quality.name).semantics { selected = chosen == quality.name }, quality.about, onTap = { Feel.tick(); Prefs.set("sound-quality", quality.name) }) {
            Box(Modifier.size(22.dp)) { if (chosen == quality.name) Icon(Icons.Rounded.Check, null, Modifier.size(22.dp), Color.White) }
        }
    }
}

@Composable private fun PlayingSettings(close: () -> Unit, equalizer: () -> Unit) = Section("Playing", Modifier.animateContentSize(Motion.snappy())) {
    val plays = Prefs.bool("autoplay", true)
    val fade = Prefs.double("crossfade").toInt()
    SwitchRow("Autoplay similar songs", "When the queue ends, songs that fit go on.", plays, "autoplay") { Prefs.set("autoplay", it) }
    if (plays) { Line(); ChoiceRow("What autoplay picks", Flow.Mood.entries.map { it to it.title }, Flow.Mood.chosen) { Prefs.set("flow-mood", it.name) } }
    Line()
    SliderRow("Crossfade", if (fade > 0) "$fade s" else "Off", fade.toFloat(), 0f..12f, 11, "crossfade", "Songs flow into each other. Off, they follow without a gap. Albums in order always do.", Player::crossfadeChanged) { Prefs.set("crossfade", it.roundToInt().toDouble()) }
    Line()
    SwitchRow("Even loudness", "Turns loud songs down so that all sound alike. Works from the next song.", Prefs.bool("even-loudness"), "even-loudness") { Prefs.set("even-loudness", it) }
    Line()
    SettingRow("Your taste", onTap = { close(); Go.to(MusicRoute.Taste) }) { Onward() }
    Line()
    SettingRow("Equalizer", Modifier.testTag("open-equalizer"), onTap = equalizer) { Chosen(if (Equalizer.isOn) Equalizer.preset ?: "Custom" else "Off"); Onward() }
}

@Composable internal fun HapticsSettings() = Section("Music Haptics", Modifier.animateContentSize(Motion.snappy()),
    if (MusicHaptics.isPossible) "It's worked out on the phone from the song's own file, so it works with any song that has one. Live radio and videos don't." else "This device has no motor for it.") {
    SwitchRow("Feel the music", "The phone taps and hums along with the song.", MusicHaptics.isOn, "haptics-switch") { MusicHaptics.isOn = it }
    if (MusicHaptics.isOn) {
        val shift = (MusicHaptics.shift * 1000).roundToInt()
        Line()
        ChoiceRow("What you feel", MusicHaptics.Part.entries.map { it to it.title }, MusicHaptics.part, Modifier.testTag("haptics-part")) { MusicHaptics.part = it }
        Line()
        SliderRow("Strength", "${(MusicHaptics.strength * 100).roundToInt()} %", MusicHaptics.strength.toFloat(), 0.3f..1f, 13, "haptics-strength", done = { MusicHaptics.refresh(true) }) { MusicHaptics.strength = (it * 20).roundToInt() / 20.0 }
        Line()
        SliderRow("Timing", if (shift == 0) "In time" else "%+d ms".format(shift), MusicHaptics.shift.toFloat(), -0.3f..0.3f, 29, "haptics-timing", "Wireless headphones play a little late: then the taps can wait for them.", { MusicHaptics.refresh(true) }) { MusicHaptics.shift = (it * 50).roundToInt() / 50.0 }
        if (!MusicHaptics.isFelt && MusicHaptics.isPossible) { Line(); SettingRow("Try it without music", icon = Icons.Rounded.TouchApp, onTap = MusicHaptics::demonstrate) }
    }
}

@Composable private fun MotionSettings() = Section("Motion", about = when {
    Frames.saves -> "The battery saver is on: Android then slows many screens down to 60 pictures a second in every app."
    Frames.still -> "Animations are turned off in Android's settings, so things only fade here."
    else -> "This phone's screen shows ${if (Frames.most >= 90) "up to ${Frames.most}" else "${Frames.most}"} pictures a second, and the app uses all of them."
}) {
    SwitchRow("Always at full speed", "Also while nobody touches anything. Off, slow movements save battery.", Frames.always, "always-120") { Frames.always = it }
    Line()
    SwitchRow("Show frames per second", "A small number at the top of the screen.", Frames.isCounting, "frame-meter-switch") { Frames.isCounting = it }
    Line()
    SwitchRow("Covers as records", "Or hold the cover in the player for a moment. Turn a record with a finger to wind the song.", Prefs.bool("vinyl"), "vinyl-switch") { Prefs.set("vinyl", it) }
}

@Composable private fun StorageSettings(scope: CoroutineScope) {
    var used by remember { mutableLongStateOf(-1L) }
    LaunchedEffect(Unit) { used = withContext(Dispatchers.IO) { SongCache.size } }
    fun afterwards(work: () -> Unit) { scope.launch { used = withContext(Dispatchers.IO) { work(); SongCache.size } } }
    Section("Storage", about = "Songs you've played start at once and use no data the next time. Downloads aren't affected.") {
        ChoiceRow("Keep played songs", listOf(200 to "200 MB", 500 to "500 MB", 1000 to "1 GB", 2000 to "2 GB", 5000 to "5 GB"), Prefs.int("song-cache", 1000)) { Prefs.set("song-cache", it); afterwards { SongCache.prune() } }
        Line()
        SettingRow("Clear them now", Modifier.testTag("clear-songs"), onTap = { Feel.tap(); afterwards { SongCache.clear() } }) { if (used >= 0) Chosen(Formatter.formatShortFileSize(App.context, used)) }
    }
}

@Composable private fun BackupSettings(scope: CoroutineScope, tell: (String) -> Unit) = Section("Likes, playlists, history and taste", about = "The backup also goes from one phone to another, and between this app and the one for the iPhone.") {
    SettingRow("Make a backup", Modifier.testTag("backup"), "It's put into the Files tab, and can be sent from there.", Icons.Rounded.Save, {
        scope.launch {
            try {
                val taste = ForYou.taste
                val made = withContext(Dispatchers.IO) { MusicStore.backup(taste).let { Library.keep(listOf(it), it.nameWithoutExtension, Paths.documents) } }
                Library.changed()
                Feel.success()
                Share.files(made)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { tell(e.told) }
        }
    })
    Line()
    SettingRow("Restore a backup", Modifier.testTag("restore"), icon = Icons.Rounded.Restore, onTap = {
        Pick.files(arrayOf("application/json", "text/*", "application/octet-stream")) { picked ->
            val file = picked.firstOrNull() ?: return@files
            App.scope.launch {
                try {
                    val data = withContext(Dispatchers.IO) { App.context.contentResolver.openInputStream(file)!!.use { it.readBytes() } }
                    MusicStore.restore(data)?.let(ForYou::merge)
                    tell("Your likes, playlists and history are back.")
                } catch (e: CancellationException) { throw e } catch (e: Exception) { tell(e.told) }
            }
        }
    })
}

@Composable private fun EngineSettings(scope: CoroutineScope, signIn: () -> Unit, tell: (String) -> Unit) = Section("When songs stop playing", about = "Sites change now and then. Update the engine first; it's the same one the downloader uses. Sign in only if YouTube asks whether you're human.") {
    var isUpdating by remember { mutableStateOf(false) }
    SettingRow("Update the music engine", Modifier.testTag("update-engine"), icon = Icons.Rounded.Sync, onTap = {
        if (!isUpdating) scope.launch { isUpdating = true; try { tell(Downloader.update()) } catch (e: CancellationException) { throw e } catch (e: Throwable) { tell(e.told) } finally { isUpdating = false } }
    }) { if (isUpdating) CircularProgressIndicator(Modifier.size(20.dp), Color.White, 2.dp) }
    Line()
    SettingRow("Sign in to YouTube", Modifier.testTag("sign-in"), icon = Icons.Rounded.AccountCircle, onTap = signIn) { Onward() }
}

// MARK: Equalizer

/** Contents of a sheet; also opened from the big player. */
@Composable fun EqualizerSheet(close: () -> Unit) = Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(top = 4.dp, bottom = 24.dp), Arrangement.spacedBy(16.dp)) {
    PaneSwitch("Equalizer", "Off plays the sound exactly as it is.", Equalizer.isOn, Modifier.padding(horizontal = 20.dp), "equalizer") { Equalizer.isOn = it }
    if (Equalizer.presets.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp)) {
        val chosen = if (Equalizer.isOn) Equalizer.preset else null
        for (preset in Equalizer.presets) Pill(preset.name, preset.name == chosen) { Equalizer.bands = preset.bands; Equalizer.isOn = true }
    }
    Bands(Modifier.padding(horizontal = 20.dp))
    Column(Modifier.padding(horizontal = 20.dp).pane(16.dp).animateContentSize(Motion.snappy())) {
        SwitchRow("Sing", "Turns the singer down, so that you can sing.", Equalizer.sings, "sing", Icons.Rounded.Mic) { Equalizer.sings = it }
        if (Equalizer.sings) { Line(); SliderRow("The singer's voice", "${(Equalizer.voice * 100).roundToInt()} %", Equalizer.voice, 0f..1f, 19, "sing-voice") { Equalizer.voice = (it * 20).roundToInt() / 20f } }
    }
}

private const val REACH = 12f
/** Eight bands. A finger can also run across all of them and draw the sound it wants. */
@Composable private fun Bands(modifier: Modifier) = Column(modifier.fillMaxWidth().pane(18.dp).padding(horizontal = 10.dp, vertical = 14.dp), Arrangement.spacedBy(8.dp)) {
    val bands = Equalizer.bands
    val isOn = Equalizer.isOn
    val heights = remember { List(bands.size) { Animatable(bands[it]) } }
    val light = remember { Animatable(if (isOn) 1f else 0f) }
    var held by remember { mutableIntStateOf(-1) }
    for ((n, height) in heights.withIndex()) LaunchedEffect(bands[n]) { height.animateTo(bands[n], Motion.bouncy()) }
    LaunchedEffect(isOn) { light.animateTo(if (isOn) 1f else 0f, Motion.fade()) }
    Row { for ((n, value) in bands.withIndex()) Text(if (value == 0f) "0" else "%+d".format(value.roundToInt()), Modifier.weight(1f), style = Type.caption.even.copy(fontWeight = if (n == held) FontWeight.Bold else FontWeight.Normal), color = if (n == held) Color.White else Theme.second, textAlign = TextAlign.Center, maxLines = 1, softWrap = false) }
    Box(Modifier.fillMaxWidth().height(196.dp).pointerInput(Unit) {
        awaitEachGesture {
            val inset = 12.dp.toPx()
            fun put(at: Offset, isFirst: Boolean) {
                val n = (at.x / size.width * heights.size).toInt().coerceIn(0, heights.size - 1)
                val middle = size.height / 2f
                val new = ((middle - at.y) / (middle - inset) * REACH).coerceIn(-REACH, REACH).roundToInt().toFloat()
                if (isFirst) Equalizer.isOn = true
                held = n
                if (new == Equalizer.bands[n]) return
                // The middle and the ends are felt more than the steps on the way.
                if (new == 0f || new == REACH || new == -REACH) Feel.tap() else Feel.tick()
                Equalizer.bands = Equalizer.bands.toMutableList().also { it[n] = new }
            }
            val down = awaitFirstDown()
            down.consume()
            put(down.position, true)
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                change.consume()
                put(change.position, false)
            }
            held = -1
        }
    }) {
        Box(Modifier.fillMaxWidth().fillMaxHeight().drawWithCache {
            val inset = 12.dp.toPx()
            val wide = size.width / heights.size
            val middle = size.height / 2
            val line = 5.dp.toPx()
            val curve = Path()
            val area = Path()
            val glow = Brush.verticalGradient(listOf(Color.White.copy(0.20f), Color.White.copy(0.02f), Color.White.copy(0.20f)))
            onDrawBehind {
                fun x(n: Int) = wide * (n + 0.5f)
                fun y(n: Int) = middle - heights[n].value / REACH * (middle - inset)
                val shown = 0.35f + 0.65f * light.value
                // The shape of the sound: soft from band to band.
                curve.rewind()
                curve.moveTo(0f, y(0)); curve.lineTo(x(0), y(0))
                for (n in 1 until heights.size) { val half = (x(n) + x(n - 1)) / 2; curve.cubicTo(half, y(n - 1), half, y(n), x(n), y(n)) }
                curve.lineTo(size.width, y(heights.size - 1))
                area.rewind(); area.addPath(curve); area.lineTo(size.width, middle); area.lineTo(0f, middle); area.close()
                drawLine(Color.White.copy(0.10f), Offset(0f, middle), Offset(size.width, middle), 1.dp.toPx())
                drawPath(area, glow, shown)
                drawPath(curve, Color.White.copy(0.28f * shown), style = Stroke(1.5.dp.toPx()))
                for (n in heights.indices) {
                    drawRoundRect(Color.White.copy(0.10f), Offset(x(n) - line / 2, inset), Size(line, size.height - 2 * inset), CornerRadius(line / 2))
                    drawRoundRect(Color.White.copy(0.75f * shown), Offset(x(n) - line / 2, minOf(middle, y(n))), Size(line, kotlin.math.abs(middle - y(n))), CornerRadius(line / 2))
                    drawCircle(Color.Black.copy(0.35f), 13.dp.toPx(), Offset(x(n), y(n) + 1.5.dp.toPx()))
                    drawCircle(Theme.silver, 11.dp.toPx() * if (n == held) 1.2f else 1f, Offset(x(n), y(n)), alpha = 0.45f + 0.55f * light.value)
                }
            }
        })
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            for ((n, value) in bands.withIndex()) Box(Modifier.weight(1f).fillMaxHeight().semantics {
                contentDescription = Equalizer.names[n].replace("k", " kilo") + "hertz"
                stateDescription = "${value.roundToInt()} decibels"
                progressBarRangeInfo = ProgressBarRangeInfo(value, -REACH..REACH, 23)
                setProgress { Equalizer.bands = Equalizer.bands.toMutableList().also { list -> list[n] = it.coerceIn(-REACH, REACH).roundToInt().toFloat() }; true }
            })
        }
    }
    Row { for (name in Equalizer.names) Text(name, Modifier.weight(1f), style = Type.caption, color = Theme.second, textAlign = TextAlign.Center, maxLines = 1, softWrap = false) }
}

// MARK: Widgets

/** One of the app's widgets, as Android knows it. */
private class Kind(val info: AppWidgetProviderInfo, val name: String, val about: String, val picture: ImageBitmap?)

/** How the widgets get onto the home screen. */
@Composable private fun WidgetsPage() {
    val manager = remember { AppWidgetManager.getInstance(App.context) }
    var kinds by remember { mutableStateOf<List<Kind>?>(null) }
    var inUse by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        val (found, count) = withContext(Dispatchers.IO) {
            val all = runCatching { manager.getInstalledProvidersForPackage(App.context.packageName, null) }.getOrNull().orEmpty()
            all.map { Kind(it, it.loadLabel(App.context.packageManager), it.loadDescription(App.context)?.toString() ?: "", runCatching { it.loadPreviewImage(App.context, 0)?.toBitmap()?.asImageBitmap() }.getOrNull()) } to
                all.sumOf { one -> runCatching { manager.getAppWidgetIds(one.provider).size }.getOrDefault(0) }
        }
        kinds = found
        inUse = count
    }
    val found = kinds ?: return Box(Modifier.fillMaxWidth().height(240.dp))
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 24.dp), Arrangement.spacedBy(16.dp)) {
        if (found.isEmpty()) return@Column Text("This copy of the app has no widgets.", Modifier.testTag("no-widgets").fillMaxWidth().pane(18.dp).padding(16.dp), style = Type.subheadline)
        Row(Modifier.fillMaxWidth().pane(18.dp).padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.PhoneAndroid, null, Modifier.size(24.dp), Color.White)
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Text("Home screen", style = Type.subheadline.copy(fontWeight = FontWeight.SemiBold))
                Text(if (manager.isRequestPinAppWidgetSupported) "Tap “Add” here. Or hold an empty spot on the home screen, tap “Widgets”, and look for Transformer." else "Hold an empty spot on the home screen, tap “Widgets”, and look for Transformer.", style = Type.footnote, color = Theme.second)
            }
        }
        for (kind in found) WidgetCard(kind, if (manager.isRequestPinAppWidgetSupported) { { Feel.tap(); runCatching { manager.requestPinAppWidget(kind.info.provider, null, null) } } } else null)
        if (Tiles.canOffer) TilesCard()
        Text(when (inUse) { 0 -> "No widgets are in use yet."; 1 -> "One widget is in use."; else -> "$inUse widgets are in use." }, Modifier.testTag("widgets-state").padding(horizontal = 4.dp), style = Type.footnote, color = Theme.second)
    }
}
/** The buttons next to the ones for Wi-Fi and the torch. Android asks before it adds one. */
@Composable private fun TilesCard() = Column(Modifier.testTag("tiles").fillMaxWidth().pane(18.dp).padding(16.dp), Arrangement.spacedBy(12.dp)) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Quick settings", style = Type.headline)
        Text("Buttons next to the ones for Wi-Fi and the torch. Pull down from the top of the screen to use them.", style = Type.footnote, color = Theme.second)
    }
    for (kind in Tiles.Kind.entries) {
        val name = stringResource(kind.title)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(kind.sign), null, Modifier.size(22.dp), Color.White)
            Text(name, Modifier.weight(1f), style = Type.subheadline)
            GlassButton("Add", Modifier.semantics { contentDescription = "Add $name" }) { Feel.tap(); Tiles.offer(kind) }
        }
    }
}
@Composable private fun ColumnScope.WidgetCard(kind: Kind, add: (() -> Unit)?) = Column(Modifier.fillMaxWidth().pane(18.dp).padding(14.dp), Arrangement.spacedBy(12.dp)) {
    kind.picture?.let { Box(Modifier.fillMaxWidth().background(Color.Black.copy(0.35f), RoundedCornerShape(14.dp)).padding(14.dp), Alignment.Center) { Image(it, null, Modifier.heightIn(max = 170.dp).clip(RoundedCornerShape(18.dp)), contentScale = ContentScale.Fit) } }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(kind.name, style = Type.headline)
            if (kind.about.isNotEmpty()) Text(kind.about, style = Type.footnote, color = Theme.second)
        }
        add?.let { GlassButton("Add", Modifier.semantics { contentDescription = "Add ${kind.name}" }, onTap = it) }
    }
}

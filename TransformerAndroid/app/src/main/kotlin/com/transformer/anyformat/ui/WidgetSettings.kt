package com.transformer.anyformat.ui

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.transformer.anyformat.R
import com.transformer.anyformat.core.App
import com.transformer.anyformat.music.Tiles
import com.transformer.anyformat.music.Widgets.Kind as Kinds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One of the app's widgets, as Android knows it. */
private class Kind(val info: AppWidgetProviderInfo, val name: String, val about: String, val picture: ImageBitmap?)

/** Android reads it out itself since version 12. */
private fun about(info: AppWidgetProviderInfo): String {
    if (Build.VERSION.SDK_INT >= 31) return info.loadDescription(App.context)?.toString() ?: ""
    return App.context.getString(when (Kinds.entries.firstOrNull { it.provider.java.name == info.provider.className } ?: return "") {
        Kinds.now -> R.string.widget_now_about; Kinds.vinyl -> R.string.widget_vinyl_about; Kinds.play -> R.string.widget_play_about; Kinds.mixes -> R.string.widget_mixes_about
        Kinds.fresh -> R.string.widget_fresh_about; Kinds.quick -> R.string.widget_quick_about; Kinds.one -> R.string.widget_one_about
    })
}

/** How the widgets get onto the home screen. */
@Composable internal fun WidgetsPage() {
    val manager = remember { AppWidgetManager.getInstance(App.context) }
    var kinds by remember { mutableStateOf<List<Kind>?>(null) }
    var inUse by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        val (found, count) = withContext(Dispatchers.IO) {
            val all = runCatching { manager.getInstalledProvidersForPackage(App.context.packageName, null) }.getOrNull().orEmpty()
            all.map { Kind(it, it.loadLabel(App.context.packageManager), about(it), runCatching { it.loadPreviewImage(App.context, 0)?.toBitmap()?.asImageBitmap() }.getOrNull()) } to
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

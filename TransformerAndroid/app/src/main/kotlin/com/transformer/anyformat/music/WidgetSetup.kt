package com.transformer.anyformat.music

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color as Paint
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.App
import com.transformer.anyformat.ui.Backdrop
import com.transformer.anyformat.ui.SilverButton
import com.transformer.anyformat.ui.Theme
import com.transformer.anyformat.ui.TransformerTheme
import com.transformer.anyformat.ui.Type
import com.transformer.anyformat.ui.pane
import com.transformer.anyformat.ui.tap
import kotlinx.coroutines.launch

/** Opens when a widget with quick buttons is put somewhere, or held and set up again. */
class WidgetSetup : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Paint.TRANSPARENT), SystemBarStyle.dark(Paint.TRANSPARENT))
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val answer = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(Activity.RESULT_CANCELED, answer)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        val isOne = AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider == ComponentName(this, OneWidget::class.java)
        setContent {
            TransformerTheme {
                QuickSetup(Quick.of(id, if (isOne) 1 else 4)) { chosen ->
                    Quick.choose(id, chosen)
                    Widgets.changed()
                    App.scope.launch { WidgetFeed.publish(setOf(if (isOne) Widgets.Kind.one else Widgets.Kind.quick)) }
                    setResult(Activity.RESULT_OK, answer)
                    finish()
                }
            }
        }
    }
}

/** The widget's places at the top, what can be put in them below. */
@Composable fun QuickSetup(before: List<Quick>, done: (List<Quick>) -> Unit) {
    var names by rememberSaveable { mutableStateOf(before.map { it.name }) }
    var place by rememberSaveable { mutableStateOf(0) }
    val chosen = names.map(Quick::valueOf)
    Box(Modifier.fillMaxSize().background(Theme.ink)) {
        Backdrop()
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = 560.dp).fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp), Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp)) {
                Text(if (chosen.size > 1) "Quick buttons" else "Quick button", Modifier.padding(top = 20.dp).semantics { heading() }, style = Type.largeTitle)
                Text(if (chosen.size > 1) "Tap a place, then the button you want there." else "Choose what the button does.", style = Type.subheadline, color = Theme.second)
                if (chosen.size > 1) Row(Modifier.fillMaxWidth().pane(24.dp).padding(12.dp), Arrangement.spacedBy(10.dp)) {
                    chosen.forEachIndexed { n, quick -> Choice(quick, n == place, Modifier.weight(1f), "Place ${n + 1}, ${quick.title}") { place = n } }
                }
                for (row in Quick.entries.chunked(4)) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(10.dp)) {
                    for (quick in row) Choice(quick, chosen[place] == quick, Modifier.weight(1f), quick.title) {
                        // One that has a place already swaps with the one here.
                        val old = chosen[place]
                        names = chosen.mapIndexed { n, other -> if (n == place) quick else if (other == quick) old else other }.map { it.name }
                    }
                }
            }
            SilverButton("Done", Modifier.fillMaxWidth().padding(bottom = 16.dp)) { done(chosen) }
        }
    }
}
@Composable private fun Choice(quick: Quick, isOn: Boolean, modifier: Modifier, label: String, onTap: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val ink = if (isOn) Color.Black else Color.White
    Column(modifier.tap(label = label, role = Role.RadioButton, onTap = onTap).semantics { selected = isOn }.clip(shape)
        .then(if (isOn) Modifier.background(Theme.silver) else Modifier.background(Color.White.copy(0.10f)).border(0.6.dp, Theme.edge, shape))
        .heightIn(min = 76.dp).padding(horizontal = 4.dp, vertical = 10.dp), Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Icon(painterResource(quick.sign), null, Modifier.size(24.dp), ink)
        Text(quick.title, style = Type.caption, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

package com.transformer.anyformat.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Every key that does something. */
@Composable internal fun KeysSheet(close: () -> Unit) = Sheet(close, "Keys", wide = 820.dp) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val two = maxWidth > 640.dp
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(top = 6.dp, bottom = 24.dp), Arrangement.spacedBy(22.dp)) {
            if (two) Row(horizontalArrangement = Arrangement.spacedBy(44.dp)) {
                // Both columns get as long as each other.
                for (half in listOf(Keys.all.filterIndexed { n, _ -> n % 2 == 0 }, Keys.all.filterIndexed { n, _ -> n % 2 == 1 })) Column(Modifier.weight(1f), Arrangement.spacedBy(22.dp)) { for (group in half) Group(group) }
            } else for (group in Keys.all) Group(group)
            Text("The media keys of your keyboard work everywhere, also when Transformer is behind another window.", style = Type.footnote.copy(fontWeight = FontWeight.Medium), color = Theme.third)
        }
    }
}
@Composable private fun Group(group: Pair<String, List<Keys.Line>>, modifier: Modifier = Modifier) = Column(modifier) {
    Text(group.first, Modifier.padding(bottom = 6.dp), style = Type.headline)
    for (line in group.second) Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(line.does, Modifier.weight(1f), style = Type.subheadline, color = Theme.second)
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { for (key in line.keys.split("  ")) KeyCap(key) }
    }
}

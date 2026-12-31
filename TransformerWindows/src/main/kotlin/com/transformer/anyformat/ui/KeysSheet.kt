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
@Composable internal fun KeysSheet(close: () -> Unit) = Sheet(close, "Keys") {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 26.dp), Arrangement.spacedBy(22.dp)) {
        for ((title, lines) in Keys.all) Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, Modifier.padding(bottom = 6.dp), style = Type.headline)
            for (line in lines) Row(Modifier.fillMaxWidth().heightIn(min = 34.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(line.does, Modifier.weight(1f), style = Type.subheadline, color = Theme.second)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { for (key in line.keys.split("  ")) KeyCap(key) }
            }
        }
        Text("The media keys of your keyboard work everywhere, also when Transformer is behind another window.", style = Type.footnote.copy(fontWeight = FontWeight.Medium), color = Theme.third)
    }
}

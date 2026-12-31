package com.transformer.anyformat.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.*
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.pc.Desk
import com.transformer.anyformat.pc.Shell

/** A PC has no place for widgets; the mini player does their work. */
internal object Tiles { fun offer() {} }

/** What's special about having the app on a PC. */
@Composable internal fun WidgetsPage() = Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 26.dp), Arrangement.spacedBy(22.dp)) {
    Section("Windows") {
        var starts by remember { mutableStateOf(Shell.startsWithWindows) }
        SwitchRow("Start with Windows", "Quietly, next to the clock", starts, "pc-start", Icons.Rounded.RocketLaunch) { Shell.startsWithWindows = it; starts = Shell.startsWithWindows }
        Line()
        SwitchRow("Play on when the window is closed", "The music stays next to the clock", Prefs.bool("stays", true), "pc-stays", Icons.Rounded.MusicNote) { Prefs.set("stays", it) }
        Line()
        var menu by remember { mutableStateOf(Shell.isInExplorer) }
        SwitchRow("“Convert with Transformer”", if (Shell.isEleven) "On a right click in Explorer, under “Show more options”" else "On a right click in Explorer", menu, "pc-menu", Icons.Rounded.Transform) { Shell.isInExplorer = it; menu = Shell.isInExplorer }
        Line()
        SettingRow("Open files with Transformer", about = "Windows asks you which kinds", icon = Icons.Rounded.FileOpen, onTap = { Shell.opens(FileKind.extensions.values.flatten().toSet()); Shell.chooseDefaults() }) { Onward() }
    }
    Section("Window") {
        SettingRow("Size of everything", about = "Ctrl + and Ctrl −", icon = Icons.Rounded.FormatSize) {
            IconTap(Icons.Rounded.Remove, "Smaller", size = 18.dp, room = 34.dp) { Keys.zoomBy(-1) }
            Text("${(Keys.zoom * 100).toInt()} %", style = Type.subheadline.even)
            IconTap(Icons.Rounded.Add, "Bigger", size = 18.dp, room = 34.dp) { Keys.zoomBy(1) }
        }
        Line()
        SettingRow("Mini player", about = "Stays over your other windows. Ctrl M", icon = Icons.Rounded.PictureInPictureAlt, onTap = { if (Player.tune != null) Settings.isOpen = false; MiniWindow.isOpen = true }) { Onward() }
        Line()
        SettingRow("All keys", about = "F1", icon = Icons.Rounded.Keyboard, onTap = { Settings.isOpen = false; Keys.showsAll = true }) { Onward() }
    }
    Section("Sound") {
        SettingRow("Speakers and headphones", about = "Windows' own page for sound", icon = Icons.Rounded.Speaker, onTap = { Desk.settings("sound") }) { Onward() }
    }
}

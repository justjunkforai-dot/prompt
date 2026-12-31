package com.transformer.anyformat.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.transformer.anyformat.music.Player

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

package com.transformer.anyformat.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** What begins with the app. */
object Start {
    fun everything() {
        com.transformer.anyformat.pc.ShellFeed.readAhead()
        com.transformer.anyformat.music.Learned.readAhead()
        com.transformer.anyformat.ui.LastFront.readAhead()
        com.transformer.anyformat.music.Offline.start()
        com.transformer.anyformat.music.Player.start()
        com.transformer.anyformat.music.WidgetFeed.start()
        Downloader.warmUp()
        App.scope.launch(Dispatchers.IO) { Trash.shared.clean() }
        Watch.start()
    }
}

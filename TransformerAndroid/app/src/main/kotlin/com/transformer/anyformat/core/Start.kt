package com.transformer.anyformat.core

/** What begins with the app. */
object Start {
    fun everything(app: App) {
        com.transformer.anyformat.music.Learned.readAhead()
        com.transformer.anyformat.ui.LastFront.readAhead()
        com.transformer.anyformat.music.Offline.start()
        com.transformer.anyformat.music.Player.start()
        com.transformer.anyformat.music.WidgetFeed.start()
        Downloader.warmUp()
    }
}

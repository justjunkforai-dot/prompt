package com.transformer.anyformat.core

/** What begins with the app. */
object Start {
    fun everything(app: App) {
        Downloader.warmUp()
    }
}

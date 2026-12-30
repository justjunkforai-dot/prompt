package com.transformer.anyformat.core

import android.app.Application
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        start(this)
        SampleStart.prepare()
        Paths.cleanTemporary()
        Start.everything(this)
        SelfCheck.begin()
    }

    companion object {
        lateinit var context: Context private set
        /** Tests run without a phone. */
        val hasPhone get() = ::context.isInitialized
        /** A test is walking through the app: samples instead of the internet. */
        var isTested = false
        /** For work that belongs to no screen. On the main thread, like everything that changes what's shown. */
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        fun start(context: Context) { this.context = context.applicationContext }
    }
}

package com.transformer.anyformat.core

import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform

/** Python, which grab.py and music.py run on. Here it's inside the app; the Windows app has another file of this name, which talks to it as a program of its own. */
internal object Snake {
    private val grab: PyObject by lazy {
        if (!Python.isStarted()) Python.start(AndroidPlatform(App.context))
        val python = Python.getInstance()
        val environment = python.getModule("os")["environ"]!!
        for ((name, value) in Downloader.environment()) environment.callAttr("__setitem__", name, value)
        Downloader.dropOldUpdates { python.getModule("importlib.metadata").callAttr("version", "yt-dlp").toString() }
        if (Downloader.updates.isDirectory) python.getModule("sys")["path"]!!.callAttr("insert", 0, Downloader.updates.path)
        python.getModule("grab")
    }
    fun warmUp() { Thread(null, { runCatching { grab } }, "python", 16L shl 20).start() }

    /** Waits for the answer. The thread it's called on needs a big stack. [slot] is known to grab.py by the name of the call. */
    fun call(name: String, argument: String, @Suppress("UNUSED_PARAMETER") slot: Int): String = grab.callAttr("call", name, argument).toString()
}

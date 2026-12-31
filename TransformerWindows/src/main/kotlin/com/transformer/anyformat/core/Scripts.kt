package com.transformer.anyformat.core

/** Runs the pieces of YouTube's player that yt-dlp needs, and only when the fast engine that comes with Python (python/bridge.py) could not. */
object Scripts {
    /** The value of the last thing the script says. It nests deeply, so it needs a thread with a big stack: Snake's has one. */
    fun run(code: String): String = Native.js(code)
}

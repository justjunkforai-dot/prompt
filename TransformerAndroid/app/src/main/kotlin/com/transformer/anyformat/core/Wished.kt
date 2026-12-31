package com.transformer.anyformat.core

import com.transformer.anyformat.BuildConfig

/** What a test wants to find in the app. */
internal object Wished {
    /** What was asked for with `setprop debug.transformer.start samples,offline`. */
    val all: Set<String> by lazy {
        if (!BuildConfig.SAMPLES) emptySet() else runCatching { ProcessBuilder("getprop", "debug.transformer.start").start().inputStream.bufferedReader().readText().trim().split(",").filterTo(HashSet()) { it.isNotEmpty() } }.getOrDefault(emptySet())
    }
}

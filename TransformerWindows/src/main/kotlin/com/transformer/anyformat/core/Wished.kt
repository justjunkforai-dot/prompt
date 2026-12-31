package com.transformer.anyformat.core

/** What a walk through the app wants to find in it, see Walk.kt: -Dtransformer.samples=samples,offline */
internal object Wished {
    val all: Set<String> by lazy { System.getProperty("transformer.samples").orEmpty().split(",").filterTo(HashSet()) { it.isNotEmpty() } }
    /** "--walk folder --real": no samples, only what's really on the internet. */
    val isReal: Boolean get() = System.getProperty("transformer.real") == "true"
}

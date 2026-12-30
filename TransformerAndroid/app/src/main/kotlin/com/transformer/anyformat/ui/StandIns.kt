package com.transformer.anyformat.ui

import com.transformer.anyformat.music.Flow
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.Taste
import com.transformer.anyformat.music.Tune

// STAND-INS for things that Flow, Taste and ForYou (helper C) bring themselves. Once they're here, delete this file: theirs have the same names.
val ForYou.Page.quick: List<Tune> get() = emptyList()
val Taste.Profile.artists: Map<String, Double> get() = emptyMap()
object Mixes { fun artists(taste: Taste, profile: Taste.Profile, count: Int): List<Tune> = taste.starters.take(count) }
fun Flow.Companion.offline(count: Int, downloads: List<Tune>, queue: List<Tune>, taste: Taste, profile: Taste.Profile): List<Flow.Pick> = downloads.shuffled().take(count).map { Flow.Pick(it, "") }

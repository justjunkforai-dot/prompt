package com.transformer.anyformat.music

import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.hash
import java.io.File

/** STUB (helper C), from SongCache.swift */
object SongCache {
    val home: File get() = File(Paths.caches, "songs")
    fun folder(name: String): File = File(home, hash(name)).apply { mkdirs() }
    fun folder(tune: Tune, quality: SoundQuality): File = folder(tune.id + "|" + quality.name)
    fun find(tune: Tune, quality: SoundQuality): Music.Ready? = null
    fun claim(ready: Music.Ready, name: Tune, quality: SoundQuality): Music.Ready = ready
    fun remember(ready: Music.Ready, asked: Tune, quality: SoundQuality) {}
    fun songs(): List<Tune> = emptyList()
    fun forget(tune: Tune, quality: SoundQuality) {}
    val size: Long get() = 0
    fun prune(keeping: List<File> = emptyList()) {}
    fun clear() {}
}

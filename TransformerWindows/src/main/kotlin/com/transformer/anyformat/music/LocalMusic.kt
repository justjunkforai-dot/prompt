package com.transformer.anyformat.music

import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.FileKind
import com.transformer.anyformat.core.Native
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.pc.Places
import com.transformer.anyformat.pc.Tags
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The user's own audio files: those in this app's folder, and what's in the PC's Music folder. */
object LocalMusic {
    /** What's written in the files, by the song's [Tune.id]. */
    @Volatile var known: Map<String, Tune> = emptyMap()
    /** A PC doesn't ask. */
    val isAllowed: Boolean get() = App.hasPhone
    fun ask(then: (Boolean) -> Unit) = then(true)

    /** The latest first. Slow: not on the main thread. */
    fun find(): List<Tune> {
        val mine = songs(Paths.documents)
        val here = mine.mapTo(HashSet()) { it.tune.id }
        return (mine + phone().filter { it.tune.id !in here }).sortedByDescending { it.date }.map { it.tune }
    }

    /** Fills in the name, artist and album written in the file. */
    suspend fun read(tune: Tune): Tune = withContext(Dispatchers.IO) {
        val file = tune.file ?: return@withContext tune
        val about = runCatching { Tags.read(file.path) }.getOrNull().orEmpty()
        fun text(vararg names: String) = names.firstNotNullOfOrNull { about[it]?.trim()?.ifEmpty { null } }
        val read = tune.copy(title = text("title") ?: tune.title, artist = text("artist", "album_artist"), album = text("album"), duration = text("duration")?.toDoubleOrNull()?.takeIf { it > 0 } ?: tune.duration)
        if (read.duration == null) read.copy(duration = Native.probe(file.path)?.duration?.takeIf { it > 0 }) else read
    }

    class Found(val tune: Tune, /** In milliseconds. */ val date: Long)

    /** Every song in the Music folder, wherever Windows has it. */
    fun phone(): List<Found> = if (App.hasPhone && !App.isTested) songs(Places.of("Music")) else emptyList()

    private fun songs(home: File): List<Found> = home.walk().onEnter { it == home || !it.name.startsWith(".") }.filter { !it.name.startsWith(".") && FileKind.byName(it.name) == FileKind.AUDIO && it.isFile }.take(50_000).map { Found(Tune.file(it), it.lastModified()) }.toList()
}

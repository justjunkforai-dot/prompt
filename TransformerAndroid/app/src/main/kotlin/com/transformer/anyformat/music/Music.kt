package com.transformer.anyformat.music

import com.transformer.anyformat.core.AppError
import com.transformer.anyformat.core.Beside
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.Downloader.signIns
import com.transformer.anyformat.core.json
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

/** The Kotlin end of Downloader/music.py. */
object Music {
    /** A song that can be played now. */
    @Serializable data class Ready(
        val item: Tune, val url: String? = null,
        /** The sound, when it comes apart from the picture. */
        val sound: String? = null,
        /** A plainer version of a video, for when picture and sound can't be put together. */
        val spare: String? = null,
        val headers: Map<String, String>? = null, val file: String? = null, val format: String? = null, val length: Double? = null, val live: Boolean? = null,
        /** In LUFS, once it was measured. */
        val loudness: Double? = null,
    )

    @Serializable private data class Words(val words: List<String>)
    suspend fun words(text: String): List<String> = ask<Words>("suggest", 6) { put("text", text) }.words
    /** Filters: see music.py: all, songs, videos, albums, artists, playlists, stations, soundcloud. */
    suspend fun search(text: String, filter: String): MusicPage = ask("search", 13) { put("text", text); put("filter", filter) }
    suspend fun home(): MusicPage = ask("home", 14) {}
    /** Pages that were open before are shown again when the site can't be reached. */
    suspend fun open(tune: Tune): MusicPage {
        val name = tune.id + (tune.params ?: "")
        return try {
            ask<MusicPage>("open", 2) { put("item", plain(tune)) }.also { if (tune.kind == "album" || tune.kind == "playlist") Beside.write(it, "pages", name) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { Beside.read<MusicPage>("pages", name) ?: throw e }
    }
    suspend fun link(url: String): MusicPage = ask("link", 2) { put("url", url) }

    @Serializable data class Match(val sure: Boolean = false, val items: List<Tune> = emptyList(), val failed: Boolean? = null)
    @Serializable private data class Matches(val found: List<Match>)
    /** What names from another app stand for, one answer for each. */
    suspend fun match(names: List<Tune>): List<Match> = ask<Matches>("match", 11) { put("items", JsonArray(names.map(::plain))) }.found

    suspend fun lyrics(tune: Tune): Lyrics {
        Beside.read<Lyrics>("lyrics", tune.id)?.let { return it }
        return ask<Lyrics>("lyrics", 5) { put("item", plain(tune)) }.also { if (it.lines.isNotEmpty()) Beside.write(it, "lyrics", tune.id) }
    }

    @Serializable data class Items(val items: List<Tune>)
    suspend fun next(tune: Tune): List<Tune> = ask<Items>("next", 5) { put("item", plain(tune)) }.items

    /** [ahead]: for the song after the one that plays. [whole]: fetch it all first, for sites that cut streams off. */
    suspend fun prepare(tune: Tune, quality: SoundQuality, folder: File, ahead: Boolean, whole: Boolean = false): Ready {
        val slot = if (ahead) 7 else 3
        return ask(if (ahead) "ahead" else "prepare", slot) { put("item", plain(tune)); if (stopped.remove(tune.id)) put("again", true); put("quality", quality.name); put("folder", folder.path); put("whole", whole); put("tap", false); signIns(slot) }
    }
    /** Songs whose address stopped working while they played. The next one comes another way. */
    val stopped: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    @Serializable data class Step(val way: String, val seconds: Double = 0.0, val format: String? = null, val begins: Double? = null, @SerialName("goes on") val goesOn: Double? = null, val error: String? = null)
    @Serializable data class Checkup(val steps: List<Step>, val signed: Boolean = false, val engine: String = "", val title: String? = null) {
        val told: String get() = (if (signed) "Signed in to YouTube." else "Not signed in to YouTube.") + (title?.let { "\nTested with “$it”." } ?: "") + "\n\n" + steps.joinToString("\n\n") { step ->
            val name = when (step.way) { "quick" -> "Quick way"; "member" -> "Quick, with your account"; "account" -> "Slow, with your account"; else -> "Slow way" }
            val sound = if (step.begins != null) listOfNotNull("first sound after ${step.begins} s", step.goesOn?.let { "the rest after $it s" }).joinToString(", ") else null
            listOfNotNull("$name: ${step.seconds} s", step.format, sound, step.error?.let { "Didn't work: $it" }).joinToString("\n")
        } + "\n\nEngine $engine"
    }
    /** Tries every way to a song, and how long each takes. */
    suspend fun checkup(tune: Tune? = null): Checkup = ask("checkup", 12) { tune?.let { put("item", plain(it)) }; signIns(12) }

    /** Fetches a whole song for later. */
    suspend fun stock(tune: Tune, folder: File): Ready {
        val ready = ask<Ready>("stock", 10) { put("item", plain(tune)); put("quality", "original"); put("folder", folder.path); put("whole", true); put("tap", false); signIns(10) }
        return if (ready.file != null) ready else throw AppError("This one can't be kept.")
    }
    suspend fun watch(tune: Tune, small: Boolean): Ready = ask("watch", 3) { put("item", plain(tune)); put("small", small); signIns(3) }

    @Serializable private data class Local(val file: String)
    /** Makes one of the user's own files playable. */
    suspend fun local(file: File, codec: String, folder: File): File = File(ask<Local>("local", 3) { put("path", file.path); put("codec", codec); put("folder", folder.path) }.file)

    @Serializable data class Kept(val file: String, val format: String? = null, val item: Tune)
    /** [height] is for mp4: 0 is the best that plays everywhere, -1 the largest there is. */
    suspend fun keep(tune: Tune, format: SongFormat, height: Int, numbered: Boolean, folder: File): Kept =
        ask("keep", 4) { put("item", plain(tune)); put("format", format.name); put("height", height); put("numbered", numbered); put("folder", folder.path); signIns(4) }

    fun plain(tune: Tune) = json.encodeToJsonElement(tune)

    /** Calls "music-[name]" in music.py. */
    suspend inline fun <reified T> ask(name: String, slot: Int, noinline fill: JsonObjectBuilder.() -> Unit): T = json.decodeFromString(answer(name, slot, fill))

    suspend fun answer(name: String, slot: Int, fill: JsonObjectBuilder.() -> Unit): String {
        // Only the phone's own files work without a connection.
        if (name != "local" && Offline.isOn) throw Downloader.Problem(if (Offline.isChosen) "Offline mode is on, so only what's on this phone plays." else "You're offline. Songs that are on this phone still play.")
        val answer = Downloader.call("music-$name", buildJsonObject { fill(); put("country", Locale.getDefault().country) }, slot)
        Downloader.check(answer)
        return answer
    }
}

package com.transformer.anyformat.music

import android.net.Uri
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.AppError
import com.transformer.anyformat.core.Archive
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.SwiftDate
import com.transformer.anyformat.core.told
import com.transformer.anyformat.core.writeJson
import com.transformer.anyformat.ui.Feel
import com.transformer.anyformat.ui.Library
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The phone's own music library, which other apps and computers fill. Its songs are files, so they play as they are. */
object PhoneMusic {
    const val SONGS = "phone library"
    private val liked = setOf("favorite songs", "favourite songs", "liked songs", "favorites", "favourites")

    suspend fun read(): Haul {
        val haul = collect()
        if (haul.isEmpty) throw AppError("There’s no music on this phone that other apps can see. Songs you copy to the phone show up here after a moment.")
        return haul
    }

    suspend fun collect(): Haul = withContext(Dispatchers.IO) {
        // What this app saved is known here under its real name.
        val saved = MusicStore.all.downloads.values.associateBy({ it.file.path }, { it.tune })
        fun tunes(found: List<LocalMusic.Found>) = found.map { one -> one.tune.file?.path?.let { saved[it] } ?: one.tune }
        var haul = Haul()
        for ((id, name) in playlists()) {
            val tunes = tunes(LocalMusic.rows(members(id), null, @Suppress("DEPRECATION") android.provider.MediaStore.Audio.Playlists.Members.PLAY_ORDER))
            // The number in the phone's list changes when the file is written anew, the name doesn't.
            if (tunes.isNotEmpty()) haul += Haul.ListOfSongs("phone playlist $name", name, tunes, isLiked = name.lowercase() in liked)
        }
        val library = tunes(LocalMusic.phone())
        if (library.isNotEmpty()) haul += Haul.ListOfSongs(SONGS, "Songs on this phone", library, isWanted = haul.lists.isEmpty(), note = "Every song that’s on this phone")
        haul
    }

    /** Newer systems make them out of the M3U files on the phone. */
    @Suppress("DEPRECATION")
    private fun playlists(): List<Pair<Long, String>> {
        val found = ArrayList<Pair<Long, String>>()
        runCatching {
            val table = android.provider.MediaStore.Audio.Playlists.EXTERNAL_CONTENT_URI
            App.context.contentResolver.query(table, arrayOf(android.provider.MediaStore.Audio.Playlists._ID, android.provider.MediaStore.Audio.Playlists.NAME), null, null, android.provider.MediaStore.Audio.Playlists.NAME)?.use { row ->
                while (row.moveToNext()) found += row.getLong(0) to (row.getString(1)?.ifBlank { null } ?: "Playlist")
            }
        }
        return found
    }
    @Suppress("DEPRECATION") private fun members(id: Long): Uri = android.provider.MediaStore.Audio.Playlists.Members.getContentUri("external", id)
}

/**
 * Brings playlists over from other music apps. They come as names; the songs are then found one after the other,
 * while everything can be used already. Main thread only; the reading happens elsewhere.
 */
object Transfer {
    /** A name that isn't surely one song. */
    @Serializable data class Doubt(val name: Tune, /** What it could be, the likeliest first. */ @SerialName("options") val found: List<Tune> = emptyList()) { val id: String get() = name.id }
    /** What came over before. Bringing the same list again only adds what's new in it. */
    @Serializable internal data class Kept(val playlist: String? = null, val isLiked: Boolean = false, val names: Set<String> = emptySet()) { val isThere get() = isLiked || playlist?.let(MusicStore::playlist) != null }
    @Serializable internal data class Memory(
        val lists: Map<String, Kept> = emptyMap(),
        /** Lists that were there to choose from but weren't wanted. */
        val refused: Set<String> = emptySet(),
        @Serializable(with = SwiftDate::class) val synced: Long = 0, val doubts: List<Doubt> = emptyList(),
    )

    private val file get() = File(Paths.support, "transfer.json")
    private var memory by mutableStateOf(MusicStore.read<Memory>(file) ?: Memory())
    /** Was read, and waits for the user to choose from it. */
    var haul by mutableStateOf<Haul?>(null)
    /** What's being read right now. */
    var step by mutableStateOf<String?>(null); private set
    var done by mutableIntStateOf(0); private set
    var total by mutableIntStateOf(0); private set
    var isFinding by mutableStateOf(false); private set
    /** The last songs that were found, for the covers on the page. */
    var latest by mutableStateOf<List<Tune>>(emptyList()); private set
    /** What the last transfer brought. */
    var report by mutableStateOf<String?>(null)
    /** Finding stopped before the end. */
    var stopped by mutableStateOf<String?>(null); private set
    var problem by mutableStateOf<String?>(null)
    private var reading: Job? = null
    private var finding: Job? = null
    private var isSyncing = false

    /** Only those that are still somewhere: a playlist may have been deleted since. */
    val doubts: List<Doubt> by derivedStateOf { if (memory.doubts.isEmpty()) emptyList() else { val names = MusicStore.names.mapTo(HashSet()) { it.id }; memory.doubts.filter { it.id in names } } }

    private var saving: Job? = null
    /** [songs]: the songs are written down before the note that they're here. The other way round, a bad moment would lose them. */
    private fun save(songs: Boolean = false) {
        saving?.cancel()
        saving = App.scope.launch {
            if (!songs) delay(500)
            val now = memory
            withContext(NonCancellable + Dispatchers.IO) { writing.withLock { if (songs) MusicStore.save(); runCatching { file.writeJson(now) } } }
        }
    }
    private val writing = Mutex()

    // MARK: Reading

    fun readPhone() = LocalMusic.ask { yes ->
        if (yes) read("Reading your library…") { PhoneMusic.read() } else problem = "Transformer isn’t allowed to see the music on this phone. Open Settings → Apps → Transformer → Permissions, allow “Music and audio”, then try again."
    }

    /** Files like "my_spotify_data.zip", which are shared to the app to be read, not to be kept. */
    fun isExport(name: String): Boolean {
        val plain = name.lowercase()
        return plain.substringAfterLast('.', "") in setOf("zip", "csv", "json") && listOf("spotify", "exportify", "tunemymusic", "tune my music", "soundiiz", ListWriter.MARK.lowercase()).any { it in plain }
    }

    fun read(files: List<Uri>) = read("Reading…") {
        var haul = Haul()
        for (file in files) haul += contents(file)
        if (haul.lists.isEmpty() && haul.links.isNotEmpty()) return@read follow(haul.links)
        if (haul.isEmpty) throw AppError("There’s no playlist in there that Transformer can read.\n\nIt reads the ZIP or JSON files from Spotify, CSV and text files from export tools, iTunes libraries, and M3U, PLS and XSPF playlists.")
        withContext(Dispatchers.Default) { haul.favourites("Your most played") }?.let { haul += it }
        haul
    }

    fun read(text: String) = read("Reading…") {
        val found = withContext(Dispatchers.Default) { ListReader.pasted(text) }
        if (found.links.isNotEmpty()) return@read follow(found.links)
        if (found.isEmpty) throw AppError("Paste links to playlists, or songs line by line, like “Artist - Title”.")
        found
    }

    private fun read(step: String, work: suspend () -> Haul) {
        reading?.cancel()
        this.step = step
        report = null
        reading = App.scope.launch {
            try { haul = work(); this@Transfer.step = null } catch (e: CancellationException) { throw e } catch (e: Throwable) { this@Transfer.step = null; problem = e.told }
        }
    }
    fun stopReading() { reading?.cancel(); step = null }

    /** Reads the lists behind links, one after the other. */
    private suspend fun follow(links: List<String>): Haul {
        var haul = Haul()
        var failed = 0
        var reason = ""
        for ((n, link) in links.take(100).withIndex()) {
            if (links.size > 1) step = "Reading playlist ${n + 1} of ${links.size}…"
            try {
                val page = Music.link(link)
                val tunes = page.songs
                if (tunes.isEmpty()) throw AppError("There are no songs in it.")
                val plain = link.substringBefore('?')
                haul += Haul.ListOfSongs(if ("youtu" in plain) link else plain, page.title ?: "Playlist", tunes, note = if ("spotify" in link && tunes.size == 100) "Spotify only shows the first 100 songs of a link" else null)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { failed++; reason = e.told }
        }
        if (haul.isEmpty) throw AppError(reason)
        if (failed > 0) problem = (if (failed == 1) "One link" else "$failed links") + " couldn’t be read. " + reason
        return haul
    }

    private suspend fun contents(from: Uri): Haul = withContext(Dispatchers.IO) {
        val name = Library.nameOf(from)
        val input = App.context.contentResolver.openInputStream(from) ?: throw AppError("This app didn't hand the file over.")
        if (name.substringAfterLast('.', "").lowercase() in ListReader.endings) return@withContext input.use { ListReader.read(it.readBytes(), name) }
        Paths.cleaningUp {
            val file = File(Paths.temporary(), Paths.clean(name))
            input.use { data -> file.outputStream().use { data.copyTo(it, 1 shl 18) } }
            unpacked(file, name)
        }
    }
    /** Everything readable in an archive. */
    private suspend fun unpacked(file: File, name: String): Haul {
        var haul = Haul()
        val zip = try { ZipFile(file) } catch (_: IOException) { null }
        if (zip != null) zip.use {
            for (entry in zip.entries().asSequence().filter { !it.isDirectory && isUseful(it.name) }.sortedBy { it.name }) {
                currentCoroutineContext().ensureActive()
                haul += ListReader.read(zip.getInputStream(entry).use { it.readBytes() }, entry.name)
            }
        } else {
            val folder = Paths.temporary()
            try { Archive.extract(file, folder) } catch (e: CancellationException) { throw e } catch (e: Exception) { throw AppError("“$name” couldn’t be opened. ${e.told}") }
            for (one in folder.walk().filter { it.isFile && isUseful(it.path.removePrefix(folder.path + "/")) }.sortedBy { it.path }) {
                currentCoroutineContext().ensureActive()
                haul += ListReader.read(one.readBytes(), one.name)
            }
        }
        return if (haul.lists.isEmpty()) haul else haul.copy(links = emptyList())
    }
    private fun isUseful(path: String): Boolean {
        val name = path.substringAfterLast('/')
        return name.substringAfterLast('.', "").lowercase() in ListReader.endings && !name.startsWith(".") && "__MACOSX" !in path && !name.lowercase().replace("_", "").replace(" ", "").startsWith("readme")
    }

    // MARK: Taking over

    /** [chosen]: the ids of the lists to take. */
    fun bring(haul: Haul, chosen: Set<String>, albums: Boolean, artists: Boolean, history: Boolean) {
        val kept = memory.lists.toMutableMap()
        var lists = 0
        var songs = 0
        for (list in haul.lists.asReversed()) if (list.id in chosen) { songs += take(list, kept); lists++ }
        if (albums) MusicStore.keep(haul.albums)
        if (artists) MusicStore.keep(haul.artists)
        val offered = haul.lists.mapTo(HashSet()) { it.id }
        memory = memory.copy(lists = kept, refused = memory.refused - chosen + (offered - chosen), synced = System.currentTimeMillis())
        save(songs = true)
        if (history && haul.listens.isNotEmpty()) ForYou.merge(Taste(haul.listens))
        fun count(n: Int, one: String) = if (n == 1) "1 $one" else "$n ${one}s"
        val parts = ArrayList<String>()
        if (lists > 0) { parts += count(lists, "list"); parts += count(songs, "new song") }
        if (albums && haul.albums.isNotEmpty()) parts += count(haul.albums.size, "album")
        if (artists && haul.artists.isNotEmpty()) parts += count(haul.artists.size, "artist")
        if (history && haul.listens.isNotEmpty()) parts += "what you’ve listened to"
        report = if (parts.size < 2) parts.firstOrNull() else parts.dropLast(1).joinToString(", ") + " and " + parts.last()
        this.haul = null
        resume(again = true)
    }

    /** Adds what's new in a list since it was here last. Songs that the user has taken out since stay out. */
    private fun take(list: Haul.ListOfSongs, lists: MutableMap<String, Kept>): Int {
        var kept = lists[list.id] ?: Kept(isLiked = list.isLiked)
        val there = kept.playlist?.let(MusicStore::playlist)
        if (!list.isLiked && there == null) kept = kept.copy(names = emptySet())
        val tunes = list.tunes.distinctBy { it.id }
        val new = tunes.filter { it.id !in kept.names }
        if (list.isLiked) MusicStore.like(new) else if (there != null) MusicStore.add(new, there.id) else kept = kept.copy(playlist = MusicStore.makePlaylist(list.name, tunes).id)
        lists[list.id] = kept.copy(names = kept.names + tunes.map { it.id })
        return new.size
    }

    // MARK: Staying the same as in the other app

    /** Lists that can be looked at again without the user: those behind links, and those in the phone's library. */
    private val living: Map<String, Kept> get() = memory.lists.filter { (id, list) -> (id.startsWith("http") || id.startsWith("phone ")) && list.isThere }
    val canSync: Boolean get() = living.isNotEmpty()
    /** When the other apps were looked at last, in milliseconds. */
    val synced: Long get() = memory.synced

    /** Gets what was added in the other apps since. */
    suspend fun sync(again: Boolean = false) {
        if (!again && !(Prefs.bool("transfer-sync", true) && System.currentTimeMillis() - memory.synced > 3_600_000 * 2)) return
        val mine = living
        if (mine.isEmpty() || isSyncing || Offline.isOn || step != null || haul != null) return
        isSyncing = true
        try {
            val lists = ArrayList<Haul.ListOfSongs>()
            // Playlists that are new over there come along too.
            if (LocalMusic.isAllowed && mine.keys.any { it.startsWith("phone ") }) lists += PhoneMusic.collect().lists.filter { it.id in mine || it.id !in memory.lists && it.id !in memory.refused && it.id != PhoneMusic.SONGS }
            for (link in mine.keys.sorted()) if (link.startsWith("http")) {
                val page = try { Music.link(link) } catch (e: CancellationException) { throw e } catch (_: Exception) { continue }
                if (page.songs.isNotEmpty()) lists += Haul.ListOfSongs(link, page.title ?: "Playlist", page.songs, isLiked = mine[link]?.isLiked == true)
            }
            // Nothing could be read: the next time the app opens is soon enough.
            if (lists.isEmpty()) return
            val kept = memory.lists.toMutableMap()
            val songs = lists.sumOf { take(it, kept) }
            memory = memory.copy(lists = kept, synced = System.currentTimeMillis())
            save(songs = true)
            if (songs == 0) return
            Player.say(if (songs == 1) "1 new song from your other app" else "$songs new songs from your other apps")
            resume(again = true)
        } finally { isSyncing = false }
    }

    // MARK: Finding the songs

    /** Goes on where it stopped, also after the app was closed. */
    fun resume(again: Boolean = false) {
        if (!again && isFinding || Offline.isOn) return
        val known = memory.doubts.mapTo(HashSet()) { it.id }
        val names = MusicStore.names.filter { it.id !in known }
        if (names.isEmpty()) return
        finding?.cancel()
        done = 0; total = names.size; isFinding = true; stopped = null
        finding = App.scope.launch { find(names) }
    }

    private suspend fun find(names: List<Tune>) {
        var rest = names
        var failures = 0
        while (rest.isNotEmpty()) {
            val batch = rest.take(12)
            try {
                take(batch, Music.match(batch))
                failures = 0
                rest = rest.drop(batch.size)
                done += batch.size
                // Thousands of questions without a break would look like an attack.
                delay(300)
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                if (++failures > 3) { stopped = e.told; break }
                delay(failures * 4000L)
            }
        }
        isFinding = false
        if (rest.isEmpty()) { Feel.success(); ForYou.refresh(again = true) }
    }

    private fun take(names: List<Tune>, answers: List<Music.Match>) {
        val found = LinkedHashMap<String, Tune>()
        val open = ArrayList<Doubt>()
        for ((name, answer) in names.zip(answers)) {
            if (answer.failed == true) continue
            val song = answer.items.firstOrNull()
            if (answer.sure && song != null) found[name.id] = join(song, name) else open += Doubt(name, answer.items)
        }
        MusicStore.found(found)
        ForYou.follow(names.filter { it.kind == "artist" }.mapNotNull { found[it.id] })
        if (open.isNotEmpty()) remember(memory.doubts + open)
        latest = (names.mapNotNull { found[it.id] }.filter { it.art != null } + latest).distinctBy { it.id }.take(8)
    }
    private fun remember(new: List<Doubt>) { memory = memory.copy(doubts = new); save() }

    /** The album is often missing where the song was found. */
    private fun join(song: Tune, name: Tune) = song.copy(album = song.album ?: name.album, duration = song.duration ?: name.duration)

    // MARK: What needs a look

    fun settle(doubt: Doubt, song: Tune) {
        MusicStore.found(mapOf(doubt.id to join(song, doubt.name)))
        remember(memory.doubts.filter { it.id != doubt.id })
    }
    fun settleAll() {
        val guesses = doubts.filter { it.found.isNotEmpty() }
        MusicStore.found(guesses.associate { it.id to join(it.found[0], it.name) })
        val settled = guesses.mapTo(HashSet()) { it.id }
        remember(memory.doubts.filter { it.id !in settled })
    }
    fun leaveOut(doubt: Doubt) {
        MusicStore.forget(setOf(doubt.id))
        remember(memory.doubts.filter { it.id != doubt.id })
    }

    /** For tests and samples. */
    internal fun replace(new: Memory) { memory = new; save() }
}

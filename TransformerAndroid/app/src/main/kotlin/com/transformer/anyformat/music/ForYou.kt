package com.transformer.anyformat.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.readJson
import com.transformer.anyformat.core.told
import com.transformer.anyformat.core.writeJson
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.IsoFields
import java.util.concurrent.FutureTask
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.put

/** A playlist made for the user. */
@Serializable data class Mix(val id: String, val title: String, val detail: String, val tunes: List<Tune>) {
    /** Albums instead of songs. */
    val isReleases: Boolean get() = tunes.firstOrNull()?.kind == "album"
}

/** Keeps the taste, and makes mixes out of it. Main thread only; the thinking happens elsewhere. */
object ForYou {
    @Serializable data class Page(
        val day: String = "", val week: String = "",
        /** Made at this many listens; a new listener's page is renewed sooner. */
        val listens: Int = 0,
        val mixes: List<Mix> = emptyList(), val weekly: Mix? = null, val releases: Mix? = null, val quick: List<Tune> = emptyList(), val moment: Int = -1, val because: List<Mix> = emptyList(),
    )
    data class Favourite(val tune: Tune, val times: Int)

    private var learned by mutableStateOf(Learned.taste ?: Taste())
    var taste: Taste
        get() = learned
        private set(value) { learned = value; saveSoon(); renew() }
    var page by mutableStateOf(Learned.page ?: Page()); private set
    var isWorking by mutableStateOf(false); private set
    var problem by mutableStateOf<String?>(null); private set

    // MARK: What follows from it

    /** What was worked out, and from what. */
    private class Thought(val taste: Taste, val all: MusicStore.Contents, val profile: Taste.Profile, val onRepeat: List<Tune>, val rediscover: List<Tune>, val date: Long) {
        // Every change makes a new list, so looking at which one it is will do.
        val fits get() = taste === learned && all.liked === MusicStore.all.liked && all.downloads === MusicStore.all.downloads && all.playlists === MusicStore.all.playlists && System.currentTimeMillis() - date < 600_000
    }
    private var thought by mutableStateOf<Thought?>(null)
    private var thinking: Job? = null
    /** The first thought of all. It's begun while the app starts, so that the first screen doesn't have to go through thousands of listens. */
    private var early: FutureTask<Thought>? = null
    private fun begun(): Thought? = early?.let { first -> early = null; runCatching { first.get() }.getOrNull() }

    private fun think(taste: Taste, all: MusicStore.Contents, now: Long = System.currentTimeMillis()): Thought {
        val month = now - Taste.DAY * 30
        val recent = HashSet<String>()
        for (listen in taste.listens) if (listen.date > month) recent += Taste.song(listen.tune)
        fun top(atLeast: Int, which: (Taste.Listen) -> Boolean): List<Tune> {
            val count = HashMap<String, Favourite>()
            for (listen in taste.listens) if (which(listen)) { val key = Taste.song(listen.tune); count[key] = Favourite(listen.tune, (count[key]?.times ?: 0) + 1) }
            return count.entries.filter { it.value.times >= atLeast && !taste.isBlocked(it.value.tune) }.sortedWith(compareByDescending<Map.Entry<String, Favourite>> { it.value.times }.thenByDescending { it.key }).take(40).map { it.value.tune }
        }
        return Thought(
            taste, all, taste.profile(all.liked, all.downloads.values.map { it.tune }, all.playlists.flatMap { it.tunes }, now),
            top(3) { it.date > month && it.share > 0.4 }, top(2) { it.date <= month && it.share > 0.6 && Taste.song(it.tune) !in recent }, now,
        )
    }
    private suspend fun thinkNow(): Thought {
        // Nobody thinks the same twice.
        early?.let { first -> withContext(Dispatchers.Default) { runCatching { first.get() } }; if (early === first) thought = begun() }
        thought?.let { if (it.fits) return it }
        val given = taste
        val all = MusicStore.all
        return withContext(Dispatchers.Default) { think(given, all) }.also { thought = it }
    }
    private fun renew() {
        if (!App.hasPhone || thinking?.isActive == true) return
        thinking = App.scope.launch { delay(50); while (thought?.fits != true) thinkNow() }
    }
    /** At once, which may mean: from a moment ago. Only the very first time somebody has to wait for it. */
    private val soFar: Thought get() = (thought ?: begun()?.also { thought = it })?.also { if (!it.fits) renew() } ?: think(taste, MusicStore.all).also { thought = it }

    /** What the scores are made of. A coroutine that wants the very latest takes [profileNow]. */
    val profile: Taste.Profile get() = soFar.profile
    suspend fun profileNow(): Taste.Profile = thinkNow().profile

    /** Whether there's anything to go by. */
    val knowsSomething: Boolean get() = taste.starters.isNotEmpty() || taste.listens.any { !it.skipped } || MusicStore.all.liked.size + MusicStore.all.playlists.sumOf { it.tunes.size } > 2

    // MARK: Keeping

    private var saving: Job? = null
    private var isSaved = true
    private val disk = Dispatchers.IO.limitedParallelism(1)

    private fun saveSoon() {
        isSaved = false
        if (!App.hasPhone) return
        saving?.cancel()
        saving = App.scope.launch { delay(700); save() }
    }
    fun save() {
        if (isSaved || !App.hasPhone) return
        isSaved = true
        val now = taste
        App.scope.launch(disk) { write(now) }
    }
    /** For the very last moment, when nothing that's only been started would still be finished. */
    fun saveNow() { if (!isSaved && App.hasPhone) { isSaved = true; write(taste) } }
    /** When something newer has come, that is written in its own time, and nothing older may be written over it. */
    private fun write(now: Taste) = synchronized(disk) { if (now === taste) runCatching { Learned.file.writeJson(now) } }
    private fun savePage() { val now = page; if (App.hasPhone) App.scope.launch(disk) { runCatching { Learned.pageFile.writeJson(now) } } }

    // MARK: Learning

    fun heard(listen: Taste.Listen) {
        // The next pick should know it, without going through everything again.
        thought?.let { thought = Thought(taste, it.all, it.profile.and(listen, System.currentTimeMillis()), it.onRepeat, it.rediscover, it.date) }
        taste = taste.heard(listen)
    }
    fun start(artists: List<Tune>) { taste = taste.copy(starters = artists); page = Page(); App.scope.launch { refresh() } }
    /** Artists that were followed in another app. */
    fun follow(artists: List<Tune>) {
        val mine = taste.starters.mapTo(HashSet()) { it.id }
        val new = artists.filter { it.id !in mine }.take(max(0, 30 - mine.size))
        if (new.isNotEmpty()) taste = taste.copy(starters = taste.starters + new)
    }
    fun blockSong(tune: Tune) { taste = taste.copy(blockedSongs = taste.blockedSongs + (Taste.song(tune) to tune.title)); prune() }
    fun blockArtistOf(tune: Tune) {
        val name = Taste.artists(tune).firstOrNull() ?: return
        taste = taste.copy(blockedArtists = taste.blockedArtists + (name to (tune.artist?.substringBefore(", ") ?: name)))
        prune()
    }
    fun unblockSong(key: String) { taste = taste.copy(blockedSongs = taste.blockedSongs - key) }
    fun unblockArtist(key: String) { taste = taste.copy(blockedArtists = taste.blockedArtists - key) }
    fun merge(other: Taste) {
        // A date that was written and read again can be off by a thousandth of a second.
        val mine = HashSet<Long>()
        for (listen in taste.listens) for (near in -1L..1L) mine += listen.date + near
        taste = taste.copy(
            listens = (taste.listens + other.listens.filter { it.date !in mine }).sortedBy { it.date }.takeLast(4000), starters = taste.starters.ifEmpty { other.starters },
            blockedSongs = other.blockedSongs + taste.blockedSongs, blockedArtists = other.blockedArtists + taste.blockedArtists,
        )
    }
    /** Nothing may tell any more that these were heard. */
    fun forget(isIt: (Tune) -> Boolean) { if (taste.listens.any { isIt(it.tune) }) { thought = null; early = null; taste = taste.copy(listens = taste.listens.filterNot { isIt(it.tune) }) } }
    fun forget() { thought = null; early = null; taste = Taste(); page = Page(); savePage() }

    /** Takes what was just blocked off the page. */
    private fun prune() {
        fun clean(mix: Mix) = mix.copy(tunes = mix.tunes.filter { !taste.isBlocked(it) })
        page = page.copy(mixes = page.mixes.map(::clean), because = page.because.map(::clean), weekly = page.weekly?.let(::clean), quick = page.quick.filter { !taste.isBlocked(it) })
        savePage()
        Player.dropBlocked()
    }

    // MARK: Mixes that need no internet

    val onRepeat: List<Tune> get() = soFar.onRepeat
    /** Loved once, not heard for a month. */
    val rediscover: List<Tune> get() = soFar.rediscover

    /** The songs that were heard most since a moment, in milliseconds. */
    fun favourites(since: Long, count: Int): List<Favourite> {
        val times = HashMap<String, Favourite>()
        for (listen in taste.listens) if (listen.date > since && listen.share > 0.4) { val key = Taste.song(listen.tune); times[key] = times[key]?.let { it.copy(times = it.times + 1) } ?: Favourite(listen.tune, 1) }
        return times.entries.sortedWith(compareByDescending<Map.Entry<String, Favourite>> { it.value.times }.thenBy { it.key }).take(count).map { it.value }
    }

    val cards: List<Mix> get() {
        val cards = page.mixes.toMutableList()
        page.weekly?.let { if (it.tunes.isNotEmpty()) cards.add(min(1, cards.size), it) }
        // First when there's something in it that wasn't seen yet.
        Fresh.mix?.let { cards.add(if (Fresh.memory.unseen > 0) 0 else min(2, cards.size), it) }
        page.releases?.let { if (it.tunes.isNotEmpty()) cards += it }
        val often = onRepeat
        val once = rediscover
        if (often.size >= 5) cards += Mix("repeat", "On Repeat", "What you can't stop playing", often)
        if (once.size >= 5) cards += Mix("rediscover", "Rediscover", "You loved these. It's been a while", once)
        return cards
    }
    fun mix(id: String): Mix? = cards.firstOrNull { it.id == id } ?: page.because.firstOrNull { it.id == id }

    // MARK: Mixes made from what others play together

    private class Stamp(date: Long) {
        private val time = Instant.ofEpochMilli(date).atZone(ZoneId.systemDefault())
        private val days = time.year * 10000 + time.monthValue * 100 + time.dayOfMonth
        private val weeks = time.get(IsoFields.WEEK_BASED_YEAR) * 100 + time.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
        val day = "$days"; val week = "$weeks"; val luck = days.toULong(); val weekLuck = weeks.toULong()
    }

    suspend fun refresh(again: Boolean = false) {
        val now = System.currentTimeMillis()
        val stamp = Stamp(now)
        val moment = Taste.moment(now)
        if (!knowsSomething || isWorking) return
        // The first day everything is new, so the page follows sooner.
        val grown = page.listens < 30 && taste.listens.size >= page.listens + 8
        val daily = again || grown || page.day != stamp.day
        val weekly = page.week != stamp.week || page.weekly?.tunes.isNullOrEmpty()
        if (!daily && !weekly && page.moment == moment) return
        isWorking = true
        problem = null
        try {
            val profile = profileNow()
            val taste = taste
            val luck = if (again) (now / 1000).toULong() else stamp.luck + (taste.listens.size / 8).toULong()
            val seeds = withContext(Dispatchers.Default) { taste.seeds(profile, 14, luck) }
            if (seeds.isEmpty()) return
            val lists = Music.related(seeds.map { it.tune })
            val sources = seeds.zip(lists) { seed, list -> Taste.Source(seed.weight, list) }
            val old = page
            page = withContext(Dispatchers.Default) {
                val new = old.copy(quick = taste.rank(sources, Taste.Goal.mix, profile, 24, luck + moment.toULong(), now), moment = moment)
                if (daily) new.copy(mixes = Mixes.daily(taste, profile, seeds, lists, luck, now), because = Mixes.because(taste, profile, seeds, lists, luck, now), listens = taste.listens.size) else new
            }
            if (weekly) {
                // One step further out: what goes with the songs that go with the user's.
                val first = withContext(Dispatchers.Default) { taste.rank(sources, Taste.Goal.discover, profile, 10, stamp.weekLuck, now) }
                val further = if (first.isEmpty()) emptyList() else Music.related(first)
                val found = withContext(Dispatchers.Default) { taste.rank(sources + further.map { Taste.Source(0.8, it) }, Taste.Goal.discover, profile, 30, stamp.weekLuck, now) }
                if (found.size >= 8) {
                    page = page.copy(weekly = Mix("weekly", "Discover Weekly", "${found.size} songs you haven't heard. New every Monday", found), week = stamp.week)
                    this.taste = this.taste.copy(offered = this.taste.offered.filterValues { now - it < Taste.DAY * 90 } + found.associate { Taste.song(it) to now })
                }
            }
            if (daily) {
                val artists = withContext(Dispatchers.Default) { Mixes.artists(taste, profile, 14) }
                if (artists.isNotEmpty()) {
                    val rows = try { Music.releases(artists) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                    rows?.flatten()?.let { albums -> page = page.copy(releases = if (albums.isEmpty()) null else Mix("releases", "New Releases", "Fresh from artists you play", albums.take(30))) }
                }
                page = page.copy(day = stamp.day)
            }
            savePage()
            App.scope.launch { Fresh.check() }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = e.told } finally { isWorking = false }
    }

    // MARK: Playlists

    /** Songs that would fit into a playlist. */
    suspend fun fitting(tunes: List<Tune>, round: Int, count: Int = 10): List<Tune> {
        val random = Dice((round + tunes.size).toULong())
        val picks = tunes.filter { !it.isLive && it.source != "file" }.map { it to random.next() }.sortedBy { it.second }.take(6).map { it.first }
        if (picks.isEmpty()) return emptyList()
        val lists = Music.related(picks)
        val profile = profileNow()
        val taste = taste
        return withContext(Dispatchers.Default) {
            val have = tunes.mapTo(HashSet()) { Taste.song(it) }
            taste.rank(lists.map { list -> Taste.Source(1.0, list.filter { Taste.song(it) !in have }) }, Taste.Goal.next, profile, count, round.toULong())
        }
    }

    init {
        if (App.hasPhone) { val given = learned; val all = MusicStore.all; early = FutureTask { think(given, all) }.also { Thread(it, "thoughts").start() } }
        renew()
    }
}

/** How the mixes are made. Slow: not on the main thread. */
object Mixes {
    /** The artists that are liked most. */
    fun artists(taste: Taste, profile: Taste.Profile, count: Int): List<Tune> {
        val known = HashMap<String, Tune>()
        for (tune in taste.starters) Taste.artists(tune).firstOrNull()?.let { known[it] = tune }
        for (tune in profile.tunes.values) {
            if (tune.artist == null) continue
            val name = Taste.artists(tune).firstOrNull() ?: continue
            if (known[name]?.key?.startsWith("UC") == true) continue
            known[name] = Tune("artist", "youtube", tune.artistId ?: name, tune.artist.substringBefore(", "))
        }
        return profile.artists.entries.filter { it.value > 0.8 && it.key !in taste.blockedArtists }.sortedWith(best).mapNotNull { known[it.key] }.take(count)
    }
    private val best = compareByDescending<Map.Entry<String, Double>> { it.value }.thenByDescending { it.key }

    /** One mix for each side of the taste: about a third favourites, the rest new. */
    fun daily(taste: Taste, profile: Taste.Profile, seeds: List<Taste.Seed>, lists: List<List<Tune>>, luck: ULong, now: Long): List<Mix> {
        val used = HashSet<String>()
        val made = ArrayList<Mix>()
        Taste.groups(lists, 5).forEachIndexed { n, group ->
            val sources = group.map { Taste.Source(seeds[it].weight, lists[it]) }
            val ranked = taste.rank(sources, Taste.Goal.mix, profile, 45, luck + n.toULong(), now).filter { Taste.song(it) !in used }
            if (ranked.size < 10) return@forEachIndexed
            // Favourites that fit this side, spread between the others.
            val artists = ranked.mapNotNullTo(HashSet()) { Taste.artists(it).firstOrNull() }
            val have = ranked.mapTo(HashSet()) { Taste.song(it) }
            val mine = profile.songs.entries.filter { it.value > 0.6 && it.key !in have && it.key !in used }.sortedWith(best)
                .mapNotNull { profile.tunes[it.key] }.filter { it.source != "file" && !taste.isBlocked(it) && Taste.artists(it).firstOrNull() ?: "" in artists }.take(12)
            val tunes = ranked.take(50 - mine.size).toMutableList()
            mine.forEachIndexed { i, tune -> tunes.add(min(tunes.size, i * 4), tune) }
            tunes.mapTo(used) { Taste.song(it) }
            val shown = tunes.mapNotNull { it.artist?.substringBefore(", ") }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(3).joinToString(", ") { it.key }
            made += Mix("daily-${made.size + 1}", "Daily Mix ${made.size + 1}", "$shown and more", tunes)
        }
        return made
    }

    fun because(taste: Taste, profile: Taste.Profile, seeds: List<Taste.Seed>, lists: List<List<Tune>>, luck: ULong, now: Long): List<Mix> =
        seeds.zip(lists).filter { it.second.isNotEmpty() }.take(3).mapNotNull { (seed, list) ->
            val tunes = taste.rank(listOf(Taste.Source(1.0, list)), Taste.Goal.mix, profile, 20, luck, now).filter { Taste.song(it) != Taste.song(seed.tune) }
            if (tunes.size < 6) null else Mix("because-" + seed.tune.id, if (seed.tune.kind == "artist") "Because you like ${seed.tune.title}" else "Because you played ${seed.tune.title}", "", tunes)
        }
}

/** What was learned before. Thousands of listens take a moment to read, so that begins in the background while the app starts: call [readAhead]. */
object Learned {
    val file get() = File(Paths.support, "taste.json")
    val pageFile get() = File(Paths.support, "for-you.json")
    val taste: Taste? by lazy {
        // Something that can't be read is put aside, so that nothing writes over it.
        file.readJson<Taste>().also { if (it == null && file.isFile) file.renameTo(File(Paths.support, "taste-unreadable-${System.currentTimeMillis() / 1000}.json")) }
    }
    val page: ForYou.Page? by lazy { pageFile.readJson<ForYou.Page>() }
    fun readAhead() { Thread({ taste; page }, "taste").start() }
}

// MARK: More of music.py

@Serializable private data class Lists(val lists: List<List<Tune>>)
private suspend fun lists(name: String, tunes: List<Tune>, slot: Int): List<List<Tune>> = Music.ask<Lists>(name, slot) { put("items", JsonArray(tunes.map(Music::plain))) }.lists

/** For each song or artist, what people play along with it. */
suspend fun Music.related(tunes: List<Tune>): List<List<Tune>> = lists("related", tunes, 8)
/** The same for the queue, on a line of its own. */
suspend fun Music.follow(tunes: List<Tune>): List<List<Tune>> = lists("follow", tunes, 9)
suspend fun Music.releases(artists: List<Tune>): List<List<Tune>> = lists("releases", artists, 8)
suspend fun Music.starters(): List<Tune> = ask<Music.Items>("starters", 8) {}.items

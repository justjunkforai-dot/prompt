package com.transformer.anyformat.music

import com.transformer.anyformat.core.Prefs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random
import kotlin.random.nextULong
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/**
 * Decides what comes after the songs the user picked.
 *
 * It follows the session: where it started, what was finished, liked or skipped since. The sites say which songs go
 * together, [Taste] says what this person likes, and this puts them in an order that's good to listen to.
 * Nothing in here waits for the internet, so the queue can be picked anew the moment something is skipped.
 *
 * It changes on the main thread. To pick on another one, take a [copy] along.
 */
@Serializable class Flow {
    enum class Mood(val title: String, /** How many of the songs should be new to the user. */ val fresh: Double) {
        familiar("Favourites", 0.15), balanced("Balanced", 0.45), adventurous("New music", 0.9);
        companion object { val chosen: Mood get() = Prefs.text("flow-mood")?.let { name -> entries.firstOrNull { it.name == name } } ?: balanced }
    }
    /** A song that was heard in this session, and how it went: above zero is good. */
    @Serializable data class Step(val tune: Tune, val worth: Double, val chosen: Boolean)
    data class Pick(val tune: Tune, val reason: String)

    /** A few of the songs it all began with. */
    var start: List<Tune> = emptyList(); private set
    var steps: List<Step> = emptyList(); private set
    /** Endless music around one song, even when autoplay is off. */
    var isRadio = false
    /** What people play along with a song, best first. Fetched again after a restart. */
    @Transient private var lists: Map<String, List<Tune>> = emptyMap()

    fun copy(): Flow = Flow().also { it.start = start; it.steps = steps; it.isRadio = isRadio; it.lists = lists }

    // MARK: Following the session

    fun begin(tunes: List<Tune>, radio: Boolean = false) = apply {
        val usable = tunes.filter(::isKnownToOthers)
        // Taken evenly from a long playlist, not just its beginning.
        start = if (usable.size <= 5) usable else (0 until 5).map { usable[it * (usable.size - 1) / 4] }
        steps = emptyList()
        isRadio = radio
    }

    fun heard(tune: Tune, worth: Double, chosen: Boolean) = apply { steps = (steps + Step(tune, worth, chosen)).takeLast(60) }

    /** The heart changes what a song is worth, also after it was heard. */
    fun liked(tune: Tune, on: Boolean) = apply {
        val key = Taste.song(tune)
        steps = steps.map { if (Taste.song(it.tune) == key) it.copy(worth = if (on) 1.6 else 0.3) else it }
    }

    /** What [Music.follow] answered for these songs, one list for each. */
    fun learned(tunes: List<Tune>, found: List<List<Tune>>) = apply {
        var next = lists + tunes.zip(found).associate { (tune, list) -> Taste.song(tune) to list }
        if (next.size > 40) {
            val needed = (start + steps.takeLast(12).map { it.tune } + tunes).mapTo(HashSet()) { Taste.song(it) }
            next = next.filterKeys { it in needed }
        }
        lists = next
    }
    fun knows(tune: Tune): Boolean = Taste.song(tune) in lists

    /** Skips in a row, up to now. */
    val streak: Int get() = steps.asReversed().takeWhile { it.worth < 0 }.size

    /** The songs that say where to go next, and how much each has to say. */
    fun seeds(current: Tune?, chosen: Boolean, fallback: List<Tune> = emptyList()): List<Taste.Seed> {
        val picked = ArrayList<Taste.Seed>()
        val have = HashSet<String>()
        fun add(tune: Tune, weight: Double) { if (picked.size < 5 && isKnownToOthers(tune) && have.add(Taste.song(tune))) picked += Taste.Seed(tune, weight) }
        // A song this picked itself says less until it's clear that it's liked.
        if (current != null) add(current, if (chosen) 1.0 else 0.55)
        for ((step, weight) in steps.asReversed().filter { it.worth > 0.4 }.zip(listOf(0.9, 0.65, 0.45))) add(step.tune, weight * min(1.4, step.worth) * if (step.chosen) 1.15 else 1.0)
        // Where it began keeps it from wandering off. After several skips that's what isn't wanted.
        val lost = streak >= 3
        for (n in 0 until min(2, start.size)) add(start[(steps.size / 4 + n) % start.size], if (lost) 0.25 else 0.7)
        if (lost || picked.isEmpty()) for (tune in fallback.take(3)) add(tune, 0.8)
        return picked
    }

    // MARK: Picking

    private class Candidate(val key: String, val tune: Tune, val artist: String, val score: Double, val novelty: Double, val reason: String)

    fun pick(count: Int, seeds: List<Taste.Seed>, queue: List<Tune>, taste: Taste, profile: Taste.Profile, mood: Mood = Mood.chosen, luck: ULong = Random.nextULong(), now: Long = System.currentTimeMillis()): List<Pick> {
        val taken = HashSet<String>()
        for (tune in queue) taken += Taste.song(tune)
        for (step in steps) taken += Taste.song(step.tune)
        fun usable(tune: Tune, key: String) = key !in taken && tune.plays && !tune.isLive && (tune.duration ?: 200.0) < 900 && (tune.duration ?: 200.0) > 40 && !taste.isBlocked(tune)

        // How well a song goes with the session: lists that agree count together.
        val fit = HashMap<String, Double>()
        val votes = HashMap<String, Int>()
        val tunes = HashMap<String, Tune>()
        val from = HashMap<String, Pair<Double, Tune>>()
        val around = HashMap<String, Double>()
        for (seed in seeds) {
            val seen = HashSet<String>()
            lists[Taste.song(seed.tune)].orEmpty().forEachIndexed { place, tune ->
                val key = Taste.song(tune)
                if (!usable(tune, key) || !seen.add(key)) return@forEachIndexed
                val value = seed.weight * 12 / (12 + place)
                fit[key] = (fit[key] ?: 0.0) + value
                votes[key] = (votes[key] ?: 0) + 1
                if (value > (from[key]?.first ?: 0.0)) from[key] = value to seed.tune
                // The album version sounds better than the video.
                val known = tunes[key]
                if (known == null || known.kind == "video" && tune.kind == "song") tunes[key] = tune
                Taste.artists(tune).firstOrNull()?.let { around[it] = max(around[it] ?: 0.0, value) }
            }
        }
        // The user's own favourites by artists that fit, which the sites may not have thought of.
        if (mood != Mood.adventurous) for ((key, worth) in profile.songs) {
            if (worth <= 0.6 || key in fit) continue
            val tune = profile.tunes[key] ?: continue
            if (tune.source == "match") continue
            val near = around[Taste.artists(tune).firstOrNull() ?: continue] ?: continue
            if (!usable(tune, key)) continue
            fit[key] = near * 0.75
            tunes[key] = tune
        }
        val most = fit.values.maxOrNull() ?: return emptyList()
        if (most <= 0) return emptyList()

        // What's close to a skipped song isn't wanted either.
        val away = HashMap<String, Double>()
        for ((step, weight) in steps.asReversed().filter { it.worth < -0.3 }.zip(listOf(0.45, 0.3, 0.2)))
            lists[Taste.song(step.tune)].orEmpty().take(25).forEachIndexed { place, tune -> val key = Taste.song(tune); away[key] = (away[key] ?: 0.0) + weight * 8 / (8 + place) }
        val session = HashMap<String, Double>()  // how each artist did in this session
        for (step in steps.takeLast(20)) Taste.artists(step.tune).firstOrNull()?.let { session[it] = (session[it] ?: 0.0) + if (step.worth < 0) step.worth * 1.5 else step.worth * 0.5 }

        val streak = min(3, streak).toDouble()
        val random = Dice(luck)
        val rest = fit.entries.sortedBy { it.key }.mapNotNullTo(ArrayList()) { (key, value) ->
            val tune = tunes[key] ?: return@mapNotNullTo null
            val artist = Taste.artists(tune).firstOrNull() ?: ""
            val known = profile.songs[key]
            val close = profile.artist(tune)
            var score = sqrt(value / most) + 0.06 * min(3, (votes[key] ?: 1) - 1)
            score += (0.3 + 0.12 * streak) * tanh(close / 3) + 0.12 * tanh((profile.now[artist] ?: 0.0) / 2) + 0.4 * tanh(session[artist] ?: 0.0)
            if (known != null) score += if (known < -0.3) -0.9 else 0.12 * tanh(known)
            profile.last[key]?.let { val hours = (now - it) / Taste.HOUR; score -= if (hours < 6) 0.9 else if (hours < 24) 0.5 else if (hours < 72) 0.2 else 0.0 }
            score -= min(0.7, away[key] ?: 0.0)
            score += random.next() * 0.07
            val source = from[key]?.second
            val reason = when {
                (known ?: 0.0) > 0.6 -> "One of your favourites"
                close > 1.5 -> "You play a lot of ${tune.artist?.substringBefore(", ") ?: ""}"
                source == null -> ""
                else -> if (source.kind == "artist") "Goes with ${source.title}" else "Goes with “${source.title}”"
            }
            Candidate(key, tune, artist, score, if (known != null) 0.0 else if (close < 0.8) 1.0 else 0.6, reason)
        }
        rest.sortByDescending { it.score }

        // One after the other, because what's best depends on the song before.
        val line = ArrayList<Candidate>()
        val times = HashMap<String, Int>()
        val ranks = HashMap<String, Map<String, Int>>()
        fun places(key: String): Map<String, Int> = ranks.getOrPut(key) { HashMap<String, Int>().also { places -> lists[key].orEmpty().forEachIndexed { place, tune -> places.putIfAbsent(Taste.song(tune), place) } } }
        var before = queue.lastOrNull()?.let { Taste.song(it) } ?: ""
        val artists = queue.takeLast(3).mapTo(ArrayList()) { Taste.artists(it).firstOrNull() ?: "" }
        // A radio of one artist may play them more often.
        val allowed = max(2, count / 6 + 1)
        while (line.size < count && rest.isNotEmpty()) {
            val share = if (line.isEmpty()) mood.fresh else line.takeLast(4).map { it.novelty }.average()
            val near = places(before)
            val recent = artists.takeLast(3)
            var best = -1
            var top = Double.NEGATIVE_INFINITY
            for (i in 0 until min(90, rest.size)) {
                val one = rest[i]
                val same = times[one.artist] ?: 0
                if (same >= allowed) continue
                var score = one.score - same * 0.1
                if (recent.lastOrNull() == one.artist) score -= 3 else if (one.artist in recent) score -= 0.8
                near[one.key]?.let { score += 0.2 * 10 / (10 + it) }
                // New songs come in between known ones, as many as the user wants.
                score += (one.novelty - 0.5) * ((mood.fresh - share) * 1.4 + (mood.fresh - 0.45) * 1.2)
                // After a skip, something safe.
                if (line.isEmpty() && streak > 0) score += 0.15 - 0.4 * one.novelty
                if (score > top) { best = i; top = score }
            }
            if (best < 0) { if (rest.size > 90) { rest.subList(0, 90).clear(); continue } else break }
            val one = rest.removeAt(best)
            line += one
            times[one.artist] = (times[one.artist] ?: 0) + 1
            before = one.key
            artists += one.artist
        }
        return line.map { Pick(it.tune, it.reason) }
    }

    companion object {
        /** Files without an artist mean nothing to anyone else. */
        fun isKnownToOthers(tune: Tune): Boolean = tune.plays && !tune.isLive && (tune.source != "file" || tune.artist != null)

        /** Without the internet: downloads, the best loved first, artists apart. */
        fun offline(count: Int, downloads: List<Tune>, queue: List<Tune>, taste: Taste, profile: Taste.Profile, luck: ULong = Random.nextULong()): List<Pick> {
            val taken = queue.takeLast(200).mapTo(HashSet()) { Taste.song(it) }
            val random = Dice(luck)
            val liked = downloads.filter { Taste.song(it) !in taken && !taste.isBlocked(it) }.map { it to tanh((profile.songs[Taste.song(it)] ?: 0.0) / 2) + random.next() }.sortedByDescending { it.second }.take(count).map { it.first }
            return apart(liked, luck) { Taste.artists(it).firstOrNull() ?: "" }.map { Pick(it, "On this phone") }
        }

        /** A shuffle that feels random: real chance often plays one artist three times in a row. */
        fun <T> apart(items: List<T>, luck: ULong = Random.nextULong(), group: (T) -> String): List<T> {
            val random = Dice(luck)
            val groups = java.util.TreeMap<String, MutableList<Pair<T, Double>>>()
            for (item in items) groups.getOrPut(group(item)) { ArrayList() } += item to random.next()
            // Every group is spread over the whole length, each from another starting point.
            return groups.values.flatMap { members ->
                val step = 1.0 / members.size
                val offset = random.next() * step
                members.sortedBy { it.second }.mapIndexed { n, member -> member.first to offset + step * (n + (random.next() - 0.5) * 0.3) }
            }.sortedBy { it.second }.map { it.first }
        }
    }
}

package com.transformer.anyformat.music

import android.icu.util.Calendar
import com.transformer.anyformat.core.SwiftDate
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlinx.serialization.Serializable

/**
 * What the user likes, worked out from what they do. It stays on the phone. A value: every change makes a new one.
 *
 * The sites know which songs belong together (what people play after each other); this knows the person.
 * [rank] brings the two together. Times are in milliseconds. Ranking and [profile] are work for Dispatchers.Default.
 */
@Serializable data class Taste(
    val listens: List<Listen> = emptyList(),
    /** Artists picked at the start, before there was anything to learn from. */
    val starters: List<Tune> = emptyList(),
    /** Songs and artists that shouldn't be suggested, by name. */
    val blockedSongs: Map<String, String> = emptyMap(), val blockedArtists: Map<String, String> = emptyMap(),
    /** What was suggested before, so that discoveries don't repeat. */
    val offered: Map<String, @Serializable(with = SwiftDate::class) Long> = emptyMap(),
) {
    /** One song that was played, or tried. */
    @Serializable data class Listen(
        val tune: Tune, @Serializable(with = SwiftDate::class) val date: Long,
        /** How much of it was heard, 0 to 1. */
        val share: Double,
        /** The user moved on before the end. */
        val skipped: Boolean,
        /** Autoplay chose it. */
        val automatic: Boolean,
    )

    // MARK: Learning

    fun heard(listen: Listen): Taste = copy(listens = (listens + listen).takeLast(MOST))

    /** Everything the scores are made of, worked out once. Nobody changes one that's in use. */
    class Profile {
        val songs = HashMap<String, Double>()
        val artists = HashMap<String, Double>()
        /** How each artist does at this time of day, compared with usual. */
        val now = HashMap<String, Double>()
        val last = HashMap<String, Long>()
        val plays = HashMap<String, Int>()
        val tunes = HashMap<String, Tune>()

        fun artist(tune: Tune): Double {
            var most = 0.0
            artists(tune).forEachIndexed { n, name -> val worth = (artists[name] ?: 0.0) * if (n == 0) 1.0 else 0.4; if (abs(worth) > abs(most)) most = worth }
            return most
        }

        /** The same with one more listen, for the moment after a song. */
        fun and(listen: Listen, now: Long): Profile {
            val next = Profile()
            next.songs += songs; next.artists += artists; next.now += this.now; next.last += last; next.plays += plays; next.tunes += tunes
            return next.apply { if (!listen.tune.isLive) hear(listen, 1.0, moment(listen.date) == moment(now)) }
        }

        internal fun hear(listen: Listen, fade: Double, timely: Boolean) {
            val key = song(listen.tune)
            add(listen.tune, worth(listen) * fade, timely, key)
            if (listen.share > 0.3) { last[key] = max(last[key] ?: Long.MIN_VALUE, listen.date); plays[key] = (plays[key] ?: 0) + 1 }
        }
        internal fun add(tune: Tune, value: Double, timely: Boolean = false, key: String = song(tune)) {
            songs[key] = (songs[key] ?: 0.0) + value
            val known = tunes[key]
            if (known == null || known.source == "match") tunes[key] = tune
            artists(tune).forEachIndexed { n, name ->
                artists[name] = (artists[name] ?: 0.0) + value * if (n == 0) 1.0 else 0.4
                if (timely) now[name] = (now[name] ?: 0.0) + value
            }
        }
    }

    fun profile(liked: List<Tune> = emptyList(), kept: List<Tune> = emptyList(), filed: List<Tune> = emptyList(), now: Long = System.currentTimeMillis()): Profile {
        val profile = Profile()
        val zone = ZoneId.systemDefault()
        val moment = moment(now, zone)
        for (listen in listens) if (!listen.tune.isLive) profile.hear(listen, fade(listen.date, now), moment(listen.date, zone) == moment)
        for (tune in liked) profile.add(tune, 1.5)
        for (tune in kept) profile.add(tune, 1.0)
        // A long imported playlist shouldn't drown everything else.
        for (tune in filed) profile.add(tune, 0.8 * min(1.0, 60.0 / max(1, filed.size)))
        // The first picks matter less the more there is to go by.
        val trust = 2.5 * max(0.15, 1 - listens.size / 60.0)
        for (artist in starters) artists(artist).firstOrNull()?.let { profile.artists[it] = (profile.artists[it] ?: 0.0) + trust }
        return profile
    }

    // MARK: Choosing

    /** One song or artist to start from, and what people play along with it. */
    data class Source(val weight: Double, val items: List<Tune>)
    /** Something to start from, and how much it has to say. */
    data class Seed(val tune: Tune, val weight: Double)
    enum class Goal {
        /** Known favourites and new songs mixed. */
        mix,
        /** Only songs the user hasn't heard. */
        discover,
        /** What comes after the song that plays. */
        next,
    }

    fun isBlocked(tune: Tune): Boolean = blockedSongs.isNotEmpty() && song(tune) in blockedSongs || blockedArtists.isNotEmpty() && artists(tune).any { it in blockedArtists }

    private class Scored(val key: String, val artist: String, val score: Double)

    fun rank(sources: List<Source>, goal: Goal, profile: Profile, count: Int, luck: ULong, now: Long = System.currentTimeMillis()): List<Tune> {
        // A song that turns up high in several lists fits better than one that leads a single list.
        val fit = HashMap<String, Double>()
        val tunes = HashMap<String, Tune>()
        for (source in sources) {
            val seen = HashSet<String>()
            source.items.forEachIndexed { place, tune ->
                if (!tune.plays || tune.isLive || (tune.duration ?: 200.0) >= 900 || isBlocked(tune)) return@forEachIndexed
                val key = song(tune)
                if (!seen.add(key)) return@forEachIndexed
                fit[key] = (fit[key] ?: 0.0) + source.weight / (12 + place)
                // The album version sounds better than the video.
                val known = tunes[key]
                if (known == null || known.kind == "video" && tune.kind == "song") tunes[key] = tune
            }
        }
        val most = fit.values.maxOrNull() ?: return emptyList()
        if (most <= 0) return emptyList()
        val random = Dice(luck)
        val scores = ArrayList<Scored>()
        for ((key, value) in fit.entries.sortedBy { it.key }) {
            val tune = tunes[key] ?: continue
            val known = profile.songs[key]
            val artist = artists(tune).firstOrNull() ?: ""
            if (goal == Goal.discover && (known != null || offered[key]?.let { now - it < DAY * 60 } == true)) continue
            var score = sqrt(value / most)
            score += (if (goal == Goal.discover) 0.15 else 0.4) * tanh(profile.artist(tune) / 3)
            score += 0.15 * tanh((profile.now[artist] ?: 0.0) / 2)
            if (known != null) score += if (known < -0.3) -0.8 else if (goal == Goal.mix) 0.2 * tanh(known) else 0.0
            // Nobody wants what they just heard.
            profile.last[key]?.let { val hours = (now - it) / HOUR; score -= if (hours < 12) 0.9 else if (hours < 48) 0.4 else if (hours < 120) 0.15 else 0.0 }
            if (goal == Goal.discover && (profile.artists[artist] ?: 0.0) > 4) score -= 0.2
            score += random.next() * if (goal == Goal.next) 0.08 else 0.14
            scores += Scored(key, artist, score)
        }
        return spread(scores.sortedByDescending { it.score }, count, if (goal == Goal.discover) 2 else if (goal == Goal.next) 6 else 4).mapNotNull { tunes[it] }
    }

    /** The songs to start from: loved ones, chosen by lot so that every day brings others. */
    fun seeds(profile: Profile, count: Int, luck: ULong): List<Seed> {
        class Loved(val key: String, val tune: Tune, val score: Double, var draw: Double = 0.0)
        val random = Dice(luck)
        val used = HashMap<String, Int>()
        val picked = ArrayList<Seed>()
        val loved = profile.songs.mapNotNull { (key, score) -> profile.tunes[key]?.let { Loved(key, it, score + 0.25 * max(0.0, profile.artist(it))) } }
            .filter { it.score > 0.25 && !isBlocked(it.tune) && it.tune.source != "file" }.sortedWith(compareByDescending<Loved> { it.score }.thenByDescending { it.key }).take(60)
        // Weighted draw: the higher the score, the likelier it comes early.
        for (one in loved) one.draw = max(random.next(), 1e-9).pow(1 / one.score)
        for (one in loved.sortedByDescending { it.draw }) {
            val artist = artists(one.tune).firstOrNull() ?: ""
            if ((used[artist] ?: 0) >= 2) continue
            used[artist] = (used[artist] ?: 0) + 1
            picked += Seed(one.tune, min(3.0, one.score))
            if (picked.size == count) return picked
        }
        for (artist in starters) if (picked.size < count && !isBlocked(artist) && (artists(artist).firstOrNull() ?: "") !in used) picked += Seed(artist, 1.0)
        return picked
    }

    companion object {
        private const val MOST = 4000
        internal const val DAY = 86_400_000L
        internal const val HOUR = 3_600_000.0

        // MARK: Names

        /**
         * The same song has many addresses: album version, video, re-release. This is what they share.
         * Asked for thousands of times whenever something is picked, so no regular expressions.
         */
        fun song(tune: Tune): String {
            val title = tune.title.lowercase()
            val name = StringBuilder(title.length + 24)
            val word = StringBuilder(16)
            var depth = 0
            var place = 0
            // Everything in brackets goes, and everything from "feat." on. A name that is all brackets stays.
            while (place <= title.length) {
                val c = if (place < title.length) title.codePointAt(place) else ' '.code
                place += Character.charCount(c)
                when (c) {
                    '('.code, '['.code -> depth++
                    ')'.code, ']'.code -> depth = max(0, depth - 1)
                    else -> if (depth > 0) continue
                }
                if (counts(c)) { word.appendCodePoint(c); continue }
                if (name.isNotEmpty() && (word.contentEquals("feat") || word.contentEquals("ft"))) break
                name.append(word)
                word.setLength(0)
            }
            if (name.isEmpty()) title.codePoints().forEach { if (counts(it)) name.appendCodePoint(it) }
            return name.append('|').append(artists(tune).firstOrNull() ?: "").toString()
        }
        /** Letters and numbers of any script. */
        private fun counts(c: Int): Boolean = if (c < 128) c in 97..122 || c in 48..57 || c in 65..90 else Character.isAlphabetic(c) || when (Character.getType(c).toByte()) {
            Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true
            else -> false
        }

        fun artists(tune: Tune): List<String> {
            val all = ((if (tune.kind == "artist") tune.title else tune.artist) ?: return emptyList()).lowercase()
            val names = ArrayList<String>(2)
            var from = 0
            for (i in 0..all.length) {
                if (i < all.length && all[i] != ',' && all[i] != '&') continue
                val name = all.substring(from, i).trim(' ').removeSuffix(" - topic").removeSuffix("vevo")
                if (name.isNotEmpty()) names += name
                from = i + 1
            }
            return names
        }

        /** What one listen says: finishing a song is a yes, leaving early is a no, and louder when nobody asked for it. */
        fun worth(listen: Listen): Double {
            if (listen.share >= 0.8) return 1.0
            // Something else was put on, which doesn't have to mean anything.
            if (!listen.skipped) return if (listen.share >= 0.5) 1.0 else listen.share * 0.4
            if (listen.share < 0.25) return if (listen.automatic) -1.0 else -0.6
            return listen.share - 0.35
        }

        /** Tastes change: a listen counts half after a month. */
        private fun fade(date: Long, now: Long, days: Double = 30.0): Double = 0.5.pow(max(0L, now - date) / DAY.toDouble() / days)

        /** Morning, day, evening, night. Weekends are their own thing. */
        fun moment(date: Long, zone: ZoneId = ZoneId.systemDefault()): Int {
            val time = Instant.ofEpochMilli(date).atZone(zone)
            val hour = time.hour
            return (if (hour < 5) 3 else if (hour < 11) 0 else if (hour < 17) 1 else if (hour < 23) 2 else 3) + if (time.dayOfWeek in weekend) 4 else 0
        }
        /** Friday and Saturday in some countries. The phone knows; tests without one take the usual days. */
        private val weekend: Set<DayOfWeek> by lazy {
            runCatching {
                val data = Calendar.getInstance().weekData
                // Counted from Sunday, which is 1.
                var day = data.weekendOnset
                val days = HashSet<DayOfWeek>()
                while (days.add(DayOfWeek.of((day + 5) % 7 + 1)) && day != data.weekendCease) day = day % 7 + 1
                days
            }.getOrNull() ?: setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
        }

        /** Best first, without the same artist over and over. */
        private fun spread(scores: List<Scored>, count: Int, most: Int): List<String> {
            val rest = scores.toMutableList()
            val picked = ArrayList<String>()
            val times = HashMap<String, Int>()
            val latest = HashMap<String, Int>()
            while (picked.size < count && rest.isNotEmpty()) {
                var best = -1
                var top = Double.NEGATIVE_INFINITY
                for (i in 0 until min(80, rest.size)) {
                    val one = rest[i]
                    val same = times[one.artist] ?: 0
                    if (same >= most) continue
                    // The nearer the artist's last song, the worse. Twice in a row only when there's nobody else.
                    val near = latest[one.artist]?.let { picked.size - 1 - it } ?: 9
                    val score = one.score - (if (near == 0) 2.5 else if (near < 3) 0.6 else 0.0) - same * 0.08
                    if (score > top) { best = i; top = score }
                }
                // Only artists that had their turn are left.
                if (best < 0) { if (rest.size > 80) { rest.subList(0, 80).clear(); continue } else break }
                val one = rest.removeAt(best)
                times[one.artist] = (times[one.artist] ?: 0) + 1
                latest[one.artist] = picked.size
                picked += one.key
            }
            return picked
        }

        /** Puts sources that share artists together: one group for each side of someone's taste. A song that strayed in counts little next to an artist who's everywhere. */
        fun groups(lists: List<List<Tune>>, most: Int): List<List<Int>> {
            val counts = lists.map { list -> list.take(40).mapNotNull { artists(it).firstOrNull() }.groupingBy { it }.eachCount() }
            val sizes = counts.map { all -> sqrt(all.values.sumOf { it * it }.toDouble()) }
            val like = Array(lists.size) { a -> DoubleArray(lists.size) { b -> counts[a].entries.sumOf { (artist, n) -> n * (counts[b][artist] ?: 0) } / max(1.0, sizes[a] * sizes[b]) } }
            val groups = lists.indices.filter { lists[it].isNotEmpty() }.mapTo(ArrayList()) { mutableListOf(it) }
            // The closest two become one, again and again, until what's left has little in common.
            while (groups.size > 1) {
                var best = -1.0; var to = 0; var from = 0
                for (a in groups.indices) for (b in a + 1 until groups.size) {
                    val fit = groups[a].sumOf { x -> groups[b].sumOf { y -> like[x][y] } } / (groups[a].size * groups[b].size)
                    if (fit > best) { best = fit; to = a; from = b }
                }
                if (best <= 0.22 && groups.size <= most) break
                groups[to] += groups.removeAt(from)
            }
            return groups.map { it.sorted() }
        }
    }
}

/** Luck that comes out the same all day. */
class Dice(seed: ULong) {
    private var state = seed * 0x9E3779B97F4A7C15uL + 0x632BE59BD9B4E019uL
    /** 0 to 1. */
    fun next(): Double {
        state += 0x9E3779B97F4A7C15uL
        var z = state
        z = (z xor (z shr 30)) * 0xBF58476D1CE4E5B9uL
        z = (z xor (z shr 27)) * 0x94D049BB133111EBuL
        return ((z xor (z shr 31)) shr 11).toLong().toDouble() / (1L shl 53).toDouble()
    }
}

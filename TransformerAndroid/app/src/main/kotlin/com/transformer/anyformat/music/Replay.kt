package com.transformer.anyformat.music

import android.icu.text.DateIntervalFormat
import android.icu.util.Calendar
import android.icu.util.DateInterval
import android.icu.util.TimeZone
import android.text.format.DateFormat
import com.transformer.anyformat.core.App
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.roundToInt

/** A week, a month, a year or everything, looked back at: what was heard, how much of it, and when.
 *  It's all worked out from the listening history on the phone. Thousands of listens take a moment: not for the main thread. */
class Replay(listens: List<Taste.Listen>, period: Period, back: Int = 0, now: Long = System.currentTimeMillis(), days: Days = Days()) {
    /** Where days begin, and which of them begins a week. */
    data class Days(val zone: ZoneId = ZoneId.systemDefault(), val first: DayOfWeek = DayOfWeek.of((Calendar.getInstance().firstDayOfWeek + 5) % 7 + 1)) {
        fun day(time: Long): LocalDate = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
        fun begin(day: LocalDate): Long = day.atStartOfDay(zone).toInstant().toEpochMilli()
    }

    @Suppress("EnumEntryName") enum class Period(val title: String) {
        week("Week"), month("Month"), year("Year"), always("All time");

        private fun first(back: Int, now: Long, days: Days): LocalDate = days.day(now).let { today ->
            when (this) {
                week -> today.with(TemporalAdjusters.previousOrSame(days.first)).minusWeeks(back.toLong())
                month -> today.withDayOfMonth(1).minusMonths(back.toLong())
                else -> today.withDayOfYear(1).minusYears(back.toLong())
            }
        }
        /** From when to before when. [back] leads to the week, month or year before. Null: there's no beginning and no end. */
        fun span(back: Int = 0, now: Long = System.currentTimeMillis(), days: Days = Days()): LongRange? {
            if (this == always) return null
            val first = first(back, now, days)
            return days.begin(first) until days.begin(when (this) { week -> first.plusWeeks(1); month -> first.plusMonths(1); else -> first.plusYears(1) })
        }
        /** What it's called: "This week", "3 – 9 Aug 2026", "August 2026", "2026". */
        fun title(back: Int = 0, now: Long = System.currentTimeMillis(), days: Days = Days()): String {
            val span = span(back, now, days) ?: return title
            if (this != week) return first(back, now, days).format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(Locale.getDefault(), if (this == month) "MMMMy" else "y")))
            if (back < 2) return if (back == 0) "This week" else "Last week"
            // A week ends on its last day, not at midnight after it.
            return DateIntervalFormat.getInstance("yMMMd", Locale.getDefault()).apply { timeZone = TimeZone.getTimeZone(days.zone.id) }.format(DateInterval(span.first, span.last))
        }
    }

    /** A song, an artist or an album, and how often it was there. */
    data class Entry(val id: String, val tune: Tune, val plays: Int = 0, val seconds: Double = 0.0)

    val seconds: Double
    val plays: Int
    /** The most played first. */
    val songs: List<Entry>
    /** Those with the most time first. */
    val artists: List<Entry>
    val albums: List<Entry>
    /** The most days in a row with music. */
    val streak: Int
    /** How many seconds were heard in each hour of the day. */
    val hours: List<Double>
    val minutes: Int get() = (seconds / 60).roundToInt()
    val isEmpty: Boolean get() = plays == 0
    /** The hour with the most music. */
    val hour: Int? get() = hours.indices.maxBy { hours[it] }.takeIf { hours[it] > 0 }

    init {
        val span = period.span(back, now, days)
        val mine = listens.filter { !it.tune.isLive && (span == null || it.date in span) }
        val bands = bands(mine)
        val songs = HashMap<String, Entry>(); val artists = HashMap<String, Entry>(); val albums = HashMap<String, Entry>()
        val dates = HashSet<LocalDate>()
        val hours = DoubleArray(24)
        var seconds = 0.0; var plays = 0
        fun add(tune: Tune, key: String, counts: Boolean, time: Double, all: HashMap<String, Entry>) {
            val old = all[key] ?: Entry(key, tune)
            // The one that can be opened, or found again, says the most.
            val best = if ((old.tune.source == "name" || old.tune.source == "match") && old.tune.source != tune.source) tune.copy(art = tune.art ?: old.tune.art) else if (old.tune.art == null && tune.art != null) old.tune.copy(art = tune.art) else old.tune
            all[key] = Entry(key, best, old.plays + if (counts) 1 else 0, old.seconds + time)
        }
        for (listen in mine) {
            val tune = listen.tune
            val time = listen.share.coerceIn(0.0, 1.0) * (tune.duration ?: 200.0)
            seconds += time
            val moment = Instant.ofEpochMilli(listen.date).atZone(days.zone)
            hours[moment.hour] += time
            // Leafing through songs isn't playing them.
            val counts = listen.share >= 0.5 || time >= 30
            if (counts) { plays++; dates += moment.toLocalDate() }
            add(tune, Taste.song(tune), counts, time, songs)
            names(tune, bands).forEachIndexed { n, name ->
                val page = if (n == 0) tune.artistId else null
                add(Tune("artist", if (page == null) "name" else "youtube", page ?: name.lowercase(), name, art = tune.art), name.lowercase(), counts, time, artists)
            }
            val album = tune.album
            if (!album.isNullOrEmpty()) {
                val key = album.lowercase() + "|" + (Taste.artists(tune).firstOrNull() ?: "")
                add(Tune("album", if (tune.albumId == null) "name" else "youtube", tune.albumId ?: key, album, tune.artist, art = tune.art), key, counts, time, albums)
            }
        }
        fun best(all: Map<String, Entry>, order: Comparator<Entry>) = all.values.filter { it.plays > 0 }.sortedWith(order.thenBy { it.id })
        val byTime = compareByDescending<Entry> { it.seconds }.thenByDescending { it.plays }
        this.seconds = seconds; this.plays = plays; this.hours = hours.asList()
        this.songs = best(songs, compareByDescending<Entry> { it.plays }.thenByDescending { it.seconds })
        this.artists = best(artists, byTime)
        this.albums = best(albums, byTime)
        var most = 0; var row = 0; var last: LocalDate? = null
        for (day in dates.sorted()) { row = if (last?.plusDays(1) == day) row + 1 else 1; most = maxOf(most, row); last = day }
        streak = most
    }

    companion object {
        private fun parts(artist: String?): List<String> = artist.orEmpty().split(',', '&').map { part ->
            var name = part.trim()
            for (ending in listOf(" - topic", "vevo")) if (name.endsWith(ending, true)) name = name.dropLast(ending.length)
            name
        }.filter { it.isNotEmpty() }

        /** "Earth, Wind & Fire" are one: names that are never seen without each other belong together. */
        private fun bands(listens: List<Taste.Listen>): Set<String> {
            val wholes = listens.mapNotNullTo(HashSet()) { it.tune.artist }
            val homes = HashMap<String, HashSet<String>>()
            for (whole in wholes) for (name in parts(whole)) homes.getOrPut(name.lowercase(), ::HashSet) += whole
            return wholes.filterTo(HashSet()) { whole -> val names = parts(whole); names.size > 1 && names.all { homes[it.lowercase()]?.size == 1 } }
        }
        private fun names(tune: Tune, bands: Set<String>): List<String> { val whole = tune.artist; return if (whole != null && whole in bands) listOf(whole) else parts(whole) }

        /** What there is to look back at today: the month on the first of the next one, the week on Mondays. */
        fun occasion(day: LocalDate = LocalDate.now()): Period? = if (day.dayOfMonth == 1) Period.month else if (day.dayOfWeek == DayOfWeek.MONDAY) Period.week else null

        /** An hour the way this phone writes it: "9:00 PM", "21:00". */
        fun clock(hour: Int): String = LocalTime.of(hour, 0).format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(Locale.getDefault(), if (DateFormat.is24HourFormat(App.context)) "Hm" else "hma")))

        /** "2 hr 5 min" */
        fun text(seconds: Double): String { val minutes = (seconds / 60).roundToInt(); return if (minutes >= 60) "${minutes / 60} hr ${minutes % 60} min" else "$minutes min" }
    }
}

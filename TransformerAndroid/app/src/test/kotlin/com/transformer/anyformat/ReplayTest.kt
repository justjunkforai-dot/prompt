package com.transformer.anyformat

import com.transformer.anyformat.music.Replay
import com.transformer.anyformat.music.Replay.Period
import com.transformer.anyformat.music.Taste
import com.transformer.anyformat.music.Tune
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Looking back at a week, a month or a year. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = QuietApp::class)
class ReplayTest {
    private val berlin = Replay.Days(ZoneId.of("Europe/Berlin"), DayOfWeek.MONDAY)
    private val west = Replay.Days(ZoneId.of("America/Los_Angeles"), DayOfWeek.SUNDAY)
    private fun date(year: Int, month: Int, day: Int, hour: Int = 12, minute: Int = 0) = LocalDateTime.of(year, month, day, hour, minute).atZone(berlin.zone).toInstant().toEpochMilli()
    private fun song(title: String, artist: String, album: String? = null, seconds: Double? = 200.0) = Tune("song", "youtube", title, title, artist, album = album, duration = seconds)
    private fun listen(tune: Tune, date: Long, share: Double = 1.0) = Taste.Listen(tune, date, share, share < 0.5, false)
    private val now = date(2026, 8, 12)  // a Wednesday

    @Test fun countsOnlyItsOwnTime() {
        val listens = listOf(listen(song("A", "X"), date(2026, 8, 10, 0, 0)), listen(song("A", "X"), date(2026, 8, 12, 9)), listen(song("B", "Y"), date(2026, 8, 9, 23, 59)),
            listen(song("C", "Z"), date(2026, 7, 31, 20)), listen(song("D", "Z"), date(2025, 12, 31, 23)))
        fun titles(period: Period, back: Int = 0) = Replay(listens, period, back, now, berlin).songs.map { it.tune.title }.sorted().joinToString("")
        assertEquals("the week begins on Monday at midnight", "A", titles(Period.week))
        assertEquals("B", titles(Period.week, 1))
        assertEquals("AB", titles(Period.month))
        assertEquals("C", titles(Period.month, 1))
        assertEquals("ABC", titles(Period.year))
        assertEquals("D", titles(Period.year, 1))
        assertEquals("ABCD", titles(Period.always))
        assertTrue(Replay(listens, Period.month, 5, now, berlin).isEmpty)
    }

    @Test fun knowsWhereItIs() {
        // The same moment is New Year's Eve in Los Angeles and New Year's Day in Berlin.
        val one = listOf(listen(song("A", "X"), date(2026, 1, 1, 3))); val later = date(2026, 1, 20)
        assertEquals(1, Replay(one, Period.year, 0, later, berlin).plays)
        assertEquals(0, Replay(one, Period.year, 0, later, west).plays)
        assertEquals(1, Replay(one, Period.year, 1, later, west).plays)
        assertEquals(3, Replay(one, Period.always, 0, later, berlin).hour)
        assertEquals(18, Replay(one, Period.always, 0, later, west).hour)
        // Where weeks begin on Sunday, a Sunday belongs to the week after it.
        val sunday = listOf(listen(song("A", "X"), date(2026, 8, 9))); val tuesday = date(2026, 8, 11)
        assertEquals(0, Replay(sunday, Period.week, 0, tuesday, berlin).plays)
        assertEquals(1, Replay(sunday, Period.week, 0, tuesday, berlin.copy(first = DayOfWeek.SUNDAY)).plays)
    }

    @Test fun addsUp() {
        val a = song("A", "X, Y", "One", 180.0); val b = song("B", "Y", "One", null)
        val replay = Replay(listOf(listen(a, now), listen(a, now, 0.5), listen(b, now, 0.1), listen(b, now, 1.0), listen(b, now, 0.05)), Period.always, 0, now, berlin)
        assertEquals("without a length it's taken as 200 seconds", 180 * 1.5 + 200 * 1.15, replay.seconds, 0.01)
        assertEquals(8, replay.minutes)
        assertEquals("leafing through songs isn't playing them", 3, replay.plays)
        assertEquals(listOf("A" to 2, "B" to 1), replay.songs.map { it.tune.title to it.plays })
        assertEquals(listOf("Y", "X"), replay.artists.map { it.tune.title })
        assertEquals(replay.seconds, replay.artists[0].seconds, 0.01)
        assertEquals("8 min", Replay.text(replay.seconds))
        assertEquals("2 hr 5 min", Replay.text(7500.0))
    }

    @Test fun keepsBandsTogether() {
        val replay = Replay(listOf("September" to "Earth, Wind & Fire", "Fantasy" to "Earth, Wind & Fire", "One" to "Mila & Tom", "Two" to "Tom").map { listen(song(it.first, it.second), now) }, Period.always, 0, now, berlin)
        assertEquals(setOf("Earth, Wind & Fire", "Mila", "Tom"), replay.artists.map { it.tune.title }.toSet())
    }

    @Test fun streaks() {
        // The clocks go forward on the 29th of March: that day has only 23 hours.
        val row = listOf(27, 28, 29, 30).map { listen(song("A", "X"), date(2026, 3, it, 23, 30)) }
        fun streak(listens: List<Taste.Listen>) = Replay(listens, Period.always, 0, now, berlin).streak
        assertEquals(4, streak(row))
        assertEquals(4, streak(row + listen(song("A", "X"), date(2026, 4, 2))))
        assertEquals(2, streak(row.filterIndexed { n, _ -> n != 2 }))
        assertEquals(0, streak(emptyList()))
        assertNull(Replay(emptyList(), Period.always).hour)
    }

    @Test fun comesOnMondaysAndOnTheFirst() {
        assertEquals(Period.week, Replay.occasion(LocalDate.of(2026, 8, 10)))
        assertNull(Replay.occasion(LocalDate.of(2026, 8, 11)))
        assertEquals(Period.month, Replay.occasion(LocalDate.of(2026, 9, 1)))
        assertEquals("the month matters more than the week", Period.month, Replay.occasion(LocalDate.of(2026, 6, 1)))
    }

    @Test fun titles() {
        assertEquals("This week", Period.week.title(0, now, berlin))
        assertEquals("Last week", Period.week.title(1, now, berlin))
        val week = Period.week.title(2, now, berlin)
        assertTrue(week, "27" in week && "2" in week && "Aug" in week && "2026" in week && "3" !in week)
        assertEquals("All time", Period.always.title(0, now, berlin))
        assertEquals("2025", Period.year.title(1, now, berlin))
        assertEquals("December 2025", Period.month.title(8, now, berlin))
        assertEquals("9:00 PM", Replay.clock(21).replace('\u202f', ' '))
    }
}

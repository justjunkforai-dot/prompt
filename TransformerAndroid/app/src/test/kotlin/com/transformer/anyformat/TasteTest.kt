package com.transformer.anyformat

import com.transformer.anyformat.core.json
import com.transformer.anyformat.music.Dice
import com.transformer.anyformat.music.Flow
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.Mixes
import com.transformer.anyformat.music.Taste
import com.transformer.anyformat.music.Tune
import java.util.TimeZone
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the app suggests, and what it puts into the queue. No internet needed. */
class TasteTest {
    private val now = 1_800_000_000_000L

    private fun song(artist: String, n: Int, kind: String = "song") = Tune(kind, "youtube", "$artist-$n-$kind", "$artist song $n", artist = artist, duration = 200.0)
    private fun songs(vararg artists: String, each: Int = 6): List<Tune> = (0 until each).flatMap { n -> artists.map { song(it, n) } }
    private fun listen(tune: Tune, share: Double = 1.0, days: Double = 5.0, skipped: Boolean = false, automatic: Boolean = false) = Taste.Listen(tune, now - (86_400_000 * days).toLong(), share, skipped, automatic)
    /** The most songs in a row by one artist. */
    private fun row(tunes: List<Tune>): Int {
        var most = 0
        var count = 0
        var last = ""
        for (tune in tunes) { count = if (tune.artist == last) count + 1 else 1; last = tune.artist ?: ""; most = maxOf(most, count) }
        return most
    }

    @Test fun luckIsTheSameAsOnTheIPhone() {
        val dice = Dice(1uL)
        assertEquals(LUCK_OF_ONE, List(4) { dice.next() })
        val big = Dice(ULong.MAX_VALUE)
        assertEquals(LUCK_OF_MOST, List(4) { big.next() })
    }

    @Test fun theSameSongIsRecognised() {
        fun key(title: String, artist: String) = Taste.song(Tune("song", "youtube", UUID.randomUUID().toString(), title, artist = artist))
        assertEquals(key("Get Lucky (feat. Pharrell Williams) [Official Video]", "Daft Punk, Pharrell Williams"), key("Get Lucky", "Daft Punk"))
        assertEquals(key("Get Lucky feat. Nile Rodgers", "Daft Punk - Topic"), key("GET LUCKY", "Daft Punk"))
        assertEquals("getlucky|daftpunk", key("Get Lucky", "DaftPunkVEVO"))
        assertNotEquals(key("One", "U2"), key("One", "Metallica"))
        assertNotEquals("“ft” inside a word means nothing", key("Left", "A"), key("Le", "A"))
        assertFalse(key("(Interlude)", "A").startsWith("|"))
        assertFalse(key("तुम ही हो", "Arijit Singh").startsWith("|"))
        assertEquals("99²|", Taste.song(Tune("song", "file", "x", "99 ² 🎵")))
        assertEquals(listOf("a", "b", "c"), Taste.artists(Tune("song", "x", "x", "x", artist = " A, B &C, ")))
        assertEquals(listOf("queen"), Taste.artists(Tune("artist", "x", "x", "Queen")))
    }

    @Test fun tasteFollowsWhatIsHeard() {
        var taste = Taste()
        for (n in 0 until 5) taste = taste.heard(listen(song("Loved", n))).heard(listen(song("Hated", n), 0.05, skipped = true, automatic = true))
        val profile = taste.profile(now = now)
        assertTrue(profile.artists["loved"]!! > 2)
        assertTrue(profile.artists["hated"]!! < -2)
        val old = Taste().heard(listen(song("Old", 1), days = 90.0)).profile(now = now)
        assertTrue("what was heard long ago counts less", old.artists["old"]!! < 0.2)

        val found = taste.rank(listOf(Taste.Source(1.0, songs("Hated", "Loved", "Other"))), Taste.Goal.mix, profile, 9, 1uL, now)
        assertTrue(found.indexOfFirst { it.artist == "Loved" } < found.indexOfFirst { it.artist == "Hated" }.let { if (it < 0) 99 else it })
        assertEquals(1, row(found))

        val new = taste.rank(listOf(Taste.Source(1.0, songs("Loved", "Other", "Third", each = 8))), Taste.Goal.discover, profile, 30, 1uL, now)
        assertTrue("discoveries are songs that weren't heard", new.map { Taste.song(it) }.intersect(taste.listens.map { Taste.song(it.tune) }.toSet()).isEmpty())
        assertTrue(new.count { it.artist == "Other" } <= 2)

        taste = taste.copy(blockedArtists = mapOf("other" to "Other"))
        assertFalse(taste.rank(listOf(Taste.Source(1.0, songs("Other", "Third"))), Taste.Goal.next, profile, 9, 1uL, now).any { it.artist == "Other" })
    }

    @Test fun oneMoreListenChangesTheProfileAsIfItWereMadeAnew() {
        var taste = Taste()
        for (n in 0 until 30) taste = taste.heard(listen(song("Artist ${n % 7}", n), if (n % 3 == 0) 0.1 else 1.0, days = n * 1.5, skipped = n % 3 == 0))
        val last = Taste.Listen(song("Artist 3", 3), now, 0.1, skipped = true, automatic = true)
        val short = taste.profile(now = now).and(last, now)
        val long = taste.heard(last).profile(now = now)
        assertEquals(long.plays, short.plays); assertEquals(long.last, short.last); assertEquals(long.tunes, short.tunes)
        for ((a, b) in listOf(long.songs to short.songs, long.artists to short.artists, long.now to short.now)) { assertEquals(a.keys, b.keys); for (key in a.keys) assertEquals(a[key]!!, b[key]!!, 1e-9) }
    }

    @Test fun mixesFollowTheSidesOfATaste() {
        var taste = Taste()
        val rock = listOf("R1", "R2", "R3", "R4", "R5")
        val calm = listOf("C1", "C2", "C3", "C4", "C5")
        for (name in rock.take(2) + calm.take(2)) for (n in 0 until 3) taste = taste.heard(listen(song(name, n)))
        val profile = taste.profile(now = now)
        val seeds = taste.seeds(profile, 8, 3uL)
        assertTrue(seeds.size >= 4)
        val lists = seeds.map { seed -> (0 until 8).flatMap { n -> (if (seed.tune.artist in rock) rock else calm).map { song(it, n) } } }
        val mixes = Mixes.daily(taste, profile, seeds, lists, 3uL, now)
        assertEquals(2, mixes.size)
        for (mix in mixes) {
            val names = mix.tunes.mapNotNull { it.artist }.toSet()
            assertTrue("$names", rock.containsAll(names) || calm.containsAll(names))
            assertTrue(mix.tunes.size >= 10)
        }
        assertEquals("the same all day", mixes, Mixes.daily(taste, profile, seeds, lists, 3uL, now))
        assertTrue(Mixes.because(taste, profile, seeds, lists, 3uL, now).all { it.title.startsWith("Because you played ") && it.tunes.size >= 6 })
        assertEquals(taste, json.decodeFromString<Taste>(json.encodeToString(taste)))
        assertEquals(Taste(), json.decodeFromString<Taste>("{}"))
        val best = Mixes.artists(taste, profile, 3)
        assertEquals(3, best.size)
        assertTrue(best.all { it.kind == "artist" })
    }

    @Test fun whatComesNext() {
        var taste = Taste()
        for (n in 0 until 4) taste = taste.heard(listen(song("Mine", n), days = 9.0))
        val profile = taste.profile(now = now)
        val first = song("Start", 0)
        val flow = Flow().begin(listOf(first), radio = true)
        assertFalse(flow.knows(first))
        flow.learned(listOf(first), listOf(songs("Start", "Mine", "New1", "New2", "New3", "New4", "New5", each = 5)))
        assertTrue(flow.knows(first))
        fun pick(flow: Flow, mood: Flow.Mood) = flow.pick(15, flow.seeds(first, true), listOf(first), taste, profile, mood, 5uL, now)
        assertEquals(1, flow.seeds(first, true).size)

        val line = pick(flow, Flow.Mood.balanced)
        assertEquals(15, line.size)
        assertFalse("nothing twice", line.any { Taste.song(it.tune) == Taste.song(first) })
        assertEquals("never one artist twice in a row", 1, row(listOf(first) + line.map { it.tune }))
        assertTrue(line.all { it.reason.isNotEmpty() })
        fun mine(mood: Flow.Mood) = pick(flow, mood).take(8).count { it.tune.artist == "Mine" }
        assertTrue(mine(Flow.Mood.familiar) > mine(Flow.Mood.adventurous))

        // Two songs by New1 are skipped: they shouldn't come soon again, and the first pick is a safe one.
        val tired = flow.copy()
        tired.heard(song("New1", 0), -1.0, false)
        tired.heard(song("New1", 1), -1.0, false)
        assertEquals(2, tired.streak)
        assertEquals("a copy goes its own way", 0, flow.streak)
        val after = pick(tired, Flow.Mood.balanced)
        assertFalse(after.take(8).any { it.tune.artist == "New1" })
        assertEquals("Mine", after.first().tune.artist)

        // Finished songs lead the way.
        tired.heard(song("New2", 0), 1.0, false)
        assertEquals(0, tired.streak)
        assertTrue(tired.seeds(first, true).any { it.tune.artist == "New2" })
        assertTrue(pick(Flow(), Flow.Mood.balanced).isEmpty())
        // The heart changes what was heard already.
        tired.liked(song("New1", 1), true)
        assertEquals(listOf(-1.0, 1.6, 1.0), tired.steps.map { it.worth })
    }

    /** The same numbers through a second port of the Swift code: every weight and every draw has to be right for these to come out. */
    @Test fun everyNumberIsTheSameAsOnTheIPhone() {
        val zone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            fun song(artist: String, n: Int, kind: String = "song") = Tune(kind, "youtube", "$artist-$n", "$artist song $n", artist = artist, duration = 200.0)
            fun around(k: Int, size: Int) = (0 until size).map { j -> song("A${(k * 7 + j * 5) % 29}" + if (j % 6 == 0) ", B${j % 4}" else "", (k * 3 + j) % 23, if (j % 4 == 1) "video" else "song") }
            fun short(tunes: List<Tune>) = tunes.joinToString(" ") { Taste.artists(it).first().uppercase() + "-" + it.title.substringAfterLast(' ') }
            val shares = listOf(1.0, 0.9, 0.1, 0.5, 0.3)
            val taste = Taste(
                (0 until 300).map { Taste.Listen(song("A${it % 17}", it % 23), now - (it * 0.37 * 86_400_000).toLong(), shares[it % 5], it % 2 == 0 && shares[it % 5] < 0.8, it % 3 == 0) },
                starters = listOf(Tune("artist", "youtube", "UC28", "A28")), offered = mapOf(Taste.song(song("A25", 5)) to now),
            )
            val profile = taste.profile(listOf(song("A3", 1), song("A20", 2), song("A5", 7)), listOf(song("A21", 3)), (0 until 80).map { song("A${22 + it % 5}", it) }, now)
            val lines = ArrayList<String>()
            lines += "SUM %.6f %.6f %.6f".format(profile.songs.values.sum(), profile.artists.values.sum(), profile.now.values.sum())
            val sources = listOf(Taste.Source(1.5, around(1, 50)), Taste.Source(1.0, around(2, 50)), Taste.Source(0.4, around(3, 30)))
            for (goal in Taste.Goal.entries) lines += "RANK $goal " + short(taste.rank(sources, goal, profile, 30, 77uL, now))
            // The starter has no list here.
            taste.copy(starters = emptyList()).seeds(profile, 14, 20260101uL).let { seeds -> lines += "SEEDS " + short(seeds.map { it.tune }) + " %.9f".format(seeds.sumOf { it.weight }) }
            val start = listOf(song("A1", 1), song("A2", 2), song("A6", 3))
            val steps = listOf(Flow.Step(song("A4", 4), 1.0, true), Flow.Step(song("A7", 5), 1.6, false), Flow.Step(song("A8", 6), 0.45, false), Flow.Step(song("A9", 7), -0.6, false), Flow.Step(song("A10", 8), -1.0, false))
            val flow = Flow().begin(start)
            for (step in steps) flow.heard(step.tune, step.worth, step.chosen)
            val all = start + steps.map { it.tune }
            flow.learned(all, all.indices.map { around(it + 4, 50) })
            val seeds = flow.seeds(start[0], false)
            lines += "FSEEDS " + short(seeds.map { it.tune }) + " %.9f".format(seeds.sumOf { it.weight })
            for (mood in Flow.Mood.entries) lines += "PICK $mood " + short(flow.pick(25, seeds, listOf(start[0], song("A4", 4)), taste, profile, mood, 99uL, now).map { it.tune })
            lines += "APART " + short(Flow.apart(around(5, 40), 9uL) { Taste.artists(it).first() })
            assertEquals(NUMBERS, lines.joinToString("\n"))
        } finally { TimeZone.setDefault(zone) }
    }

    @Test fun shufflingKeepsArtistsApart() {
        val list = songs("A", "B", "C", "D", each = 8)
        for (luck in 1..20) {
            val mixed = Flow.apart(list, luck.toULong()) { it.artist ?: "" }
            assertEquals(list.toSet(), mixed.toSet())
            assertTrue(row(mixed) <= 2)
        }
        assertNotEquals(Flow.apart(list, 1uL) { it.artist ?: "" }, Flow.apart(list, 2uL) { it.artist ?: "" })
        val offline = Flow.offline(10, list, list.take(4), Taste(), Taste().profile(now = now), 7uL)
        assertEquals(10, offline.size)
        assertTrue(offline.none { it.tune in list.take(4) } && offline.all { it.reason == "On this phone" })
    }

    @Test fun bigHistoriesAreQuick() {
        val taste = Taste(listens = (0 until 4000).map { listen(song("Artist ${it % 90}", it % 700), days = it / 50.0) })
        fun once(): Double {
            val start = System.nanoTime()
            val profile = taste.profile(now = now)
            val first = song("Artist 1", 1)
            val flow = Flow().begin(listOf(first)).learned(listOf(first), listOf((0 until 50).map { song("Artist $it", it) }))
            assertFalse(flow.pick(25, flow.seeds(first, true), listOf(first), taste, profile, Flow.Mood.balanced, 1uL, now).isEmpty())
            return (System.nanoTime() - start) / 1e6
        }
        val cold = once()
        val warm = List(10) { once() }.min()
        println("CHECKED taste of 4000 songs and a queue: %.1f ms the first time, %.1f ms then".format(cold, warm))
        assertTrue("far too slow: $warm ms", warm < 60)
        var after = taste.profile(now = now)
        val start = System.nanoTime()
        repeat(100) { after = after.and(listen(song("Artist 5", it), days = 0.0), now) }
        println("CHECKED one more listen: %.2f ms".format((System.nanoTime() - start) / 1e8))
    }

    /** What the Swift app writes: dates in seconds since 2001, "id" for the key, nothing for what isn't known. */
    @Test fun filesFromTheIPhoneOpen() {
        val tune = """{"kind":"song","source":"youtube","id":"abc","title":"One","artist":"U2","duration":276}"""
        val taste = json.decodeFromString<Taste>("""{"listens":[{"tune":$tune,"date":757382400.123456,"share":0.9371,"skipped":false,"automatic":true}],"starters":[{"kind":"artist","source":"youtube","id":"UC1","title":"U2"}],"blockedSongs":{"x|y":"X"},"blockedArtists":{"y":"Y"},"offered":{"a|b":757382400}}""")
        assertEquals(1_735_689_600_123L, taste.listens[0].date)
        assertEquals("abc", taste.listens[0].tune.key)
        assertEquals(1_735_689_600_000L, taste.offered["a|b"])
        assertTrue(taste.listens[0].automatic)
        assertTrue(""""offered":{"a|b":7.573824E8}""" in json.encodeToString(taste) || """"offered":{"a|b":757382400""" in json.encodeToString(taste))
        val flow = json.decodeFromString<Flow>("""{"start":[$tune],"steps":[{"tune":$tune,"worth":-0.6,"chosen":false}],"isRadio":true}""")
        assertEquals(1, flow.streak)
        assertTrue(flow.isRadio && flow.start.size == 1)
        assertEquals("""{"start":[$tune],"steps":[{"tune":$tune,"worth":-0.6,"chosen":false}],"isRadio":true}""", json.encodeToString(flow).replace("276.0", "276"))
        val page = json.decodeFromString<ForYou.Page>("""{"day":"20250101","week":"202501","listens":12,"mixes":[{"id":"daily-1","title":"Daily Mix 1","detail":"U2 and more","tunes":[$tune]}],"quick":[$tune],"moment":2,"because":[]}""")
        assertNotNull(page.mixes.single().tunes.single())
        assertEquals(12, page.listens)
    }

    private companion object {
        val NUMBERS = """
            SUM 103.004146 103.379146 10.320311
            RANK mix A12-4 A22-6 A7-3 A3-8 A24-8 A13-10 A5-10 A8-9 A0-9 A14-6 A23-12 A25-14 A10-11 A6-3 A24-18 A4-14 A9-15 A14-16 A11-4 A15-12 A1-2 A26-20 A0-19 A16-18 A27-7 A3-4 A15-22 A17-5 A1-15 A12-0
            RANK discover A7-3 A14-6 A8-9 A17-5 A22-6 A27-7 A10-11 A15-22 A9-15 A28-13 A11-17 A1-2 A16-18 A19-7 A12-10 A23-12 A20-13 A18-11 A15-12 A11-4 A16-5 A24-8 A13-16 A20-0 A10-21 A8-15 A9-21 A2-8 A25-1 A21-19
            RANK next A22-6 A7-3 A12-4 A3-8 A13-10 A24-8 A8-9 A14-6 A23-12 A0-9 A5-10 A9-15 A25-14 A10-11 A24-18 A15-12 A14-16 A6-3 A1-15 A4-14 A11-4 A0-19 A26-20 A16-18 A17-5 A27-7 A1-2 A3-4 A25-1 A15-22
            SEEDS A25-23 A23-26 A23-41 A26-4 A24-67 A26-69 A24-47 A25-63 24.000000000
            FSEEDS A1-1 A8-6 A7-5 A4-4 A2-2 3.082500000
            PICK familiar A3-2 A23-6 A13-4 A8-2 A3-1 A4-8 A24-12 A7-18 A26-19 A6-0 A3-20 A23-36 A8-3 A13-13 A25-58 A4-13 A16-16 A11-22 A14-10 A22-70 A6-17 A5-7 A26-29 A24-17 A1-12
            PICK balanced A3-2 A8-3 A6-15 A23-6 A7-21 A13-4 A25-22 A3-1 A4-8 A16-17 A24-12 A0-13 A26-19 A22-1 A8-2 A3-20 A23-36 A6-1 A13-13 A4-13 A11-22 A7-18 A14-10 A5-7 A26-29
            PICK adventurous A3-2 A27-1 A8-3 A7-21 A6-15 A16-17 A25-22 A22-1 A0-13 A26-5 A5-4 A14-15 A23-7 A1-19 A2-20 A4-14 A15-16 A6-1 A7-16 A24-13 A3-8 A13-14 A8-4 A26-1 A25-0
            APART A23-7 A18-6 A2-3 A22-1 A16-0 A28-8 A12-5 A8-4 A9-10 A6-15 A17-6 A11-16 A1-20 A27-2 A14-11 A7-21 A26-19 A21-18 A0-14 A24-13 A5-15 A4-9 A20-18 A10-16 A13-5 A3-3 A2-20 A15-17 A22-7 A16-17 A7-4 A17-0 A27-8 A19-12 A12-22 A6-21 A25-19 A26-2 A11-22 A21-1
        """.trimIndent()
        val LUCK_OF_ONE = listOf(0.16522218552828416, 0.987469183613236, 0.577628378660945, 0.28636593467785043)
        val LUCK_OF_MOST = listOf(0.42857041310917643, 0.3623965548971775, 0.16522218552828416, 0.987469183613236)
    }
}

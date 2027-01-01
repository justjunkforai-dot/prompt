package com.transformer.anyformat

import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.json
import com.transformer.anyformat.core.readJson
import com.transformer.anyformat.music.Dice
import com.transformer.anyformat.music.Flow
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.Fresh
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Offline
import com.transformer.anyformat.music.Mixes
import com.transformer.anyformat.music.Taste
import com.transformer.anyformat.music.Tune
import java.io.File
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The front page of a listener, and a long evening with the queue. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = QuietApp::class)
class ForYouTest {
    // A small world: six kinds of music, ten artists each, twelve songs each.
    private fun song(kind: Int, artist: Int, n: Int) = Tune("song", "youtube", "$kind-$artist-$n", "Song $kind$artist$n", artist = "Artist $kind$artist", artistId = "UC$kind$artist", duration = 200.0)
    private fun kind(tune: Tune) = tune.key.substringBefore('-').toInt()
    /** Who plays this mostly plays the same kind of music. */
    private fun around(tune: Tune): List<Tune> {
        val dice = Dice(tune.key.hashCode().toULong())
        return List(40) { n -> song(if (n % 5 == 4) (dice.next() * 6).toInt() else kind(tune), (dice.next() * 10).toInt(), (dice.next() * 12).toInt()) }.distinct()
    }
    private val asked = ArrayList<String>()
    private fun site(name: String, about: JsonObject): String? {
        asked += name
        val items = about["items"]?.jsonArray.orEmpty()
        return when (name) {
            "music-related" -> """{"lists":${json.encodeToString(items.map { around(json.decodeFromJsonElement(Tune.serializer(), it)) })}}"""
            "music-releases" -> """{"lists":${json.encodeToString(items.map { val artist = json.decodeFromJsonElement(Tune.serializer(), it); listOf(Tune("album", "youtube", "MP" + artist.key, "New", artist = artist.title)) })}}"""
            else -> """{"lists":[]}"""
        }
    }

    @Before fun begin() {
        Downloader.stub = ::site
        MusicStore.replace(MusicStore.Contents())
        Fresh.replace(Fresh.Memory())
        ForYou.forget()
        Offline.isChosen = false
        Offline.network(on = true, mobile = false)
    }
    @After fun end() { wait("nothing should be left over") { !Fresh.isChecking && !ForYou.isWorking }; Downloader.stub = null; ForYou.forget() }

    /** Whoever likes two kinds of music gets a mix for each, on every day of the year: never one in which both are stirred together. */
    @Test fun oneMixForEachSide() {
        val now = 1_798_761_600_000L
        val heard = List(90) { n -> Taste.Listen(song(n % 2, n % 5, n % 6), now - Taste.DAY * 5 + n * 300_000L, 1.0, skipped = false, automatic = false) }
        val taste = Taste(heard); val profile = taste.profile(now = now)
        val stirred = ArrayList<Int>()
        for (day in 0 until 365) {
            val luck = (20270101 + day).toULong()
            val seeds = taste.seeds(profile, 14, luck)
            val lists = seeds.map { around(it.tune) }
            val mixes = Mixes.daily(taste, profile, seeds, lists, luck, now)
            // Seeds of both kinds in one group.
            if (Taste.groups(lists, 5).any { group -> group.map { kind(seeds[it].tune) }.distinct().size > 1 } || mixes.size < 2) stirred += day
        }
        println("CHECKED mixes: on ${stirred.size} of 365 days two sides were stirred together")
        assertEquals("$stirred", 0, stirred.size)
    }

    @Test fun theFrontPage() {
        assertFalse(ForYou.knowsSomething)
        done { ForYou.refresh() }
        assertTrue("nobody to make it for", asked.isEmpty() && ForYou.cards.isEmpty())

        val day = Taste.DAY
        val now = System.currentTimeMillis()
        for (n in 0 until 90) ForYou.heard(Taste.Listen(song(n % 2, n % 5, n % 6), now - day * 5 + n * 300_000L, 1.0, skipped = false, automatic = false))
        for (n in 0 until 6) repeat(3) { ForYou.heard(Taste.Listen(song(5, 9, n), now - day * 50 + n * 1000 + it, 1.0, skipped = false, automatic = false)) }
        done { ForYou.refresh() }
        assertNull(ForYou.problem)
        val page = ForYou.page
        assertTrue("one mix for each side: ${page.mixes.map { it.detail }}", page.mixes.size >= 2)
        assertTrue(page.mixes.all { it.tunes.size in 10..50 && it.detail.endsWith(" and more") && it.tunes.distinct().size == it.tunes.size })
        assertTrue(page.weekly!!.tunes.size >= 8 && page.quick.isNotEmpty() && page.because.isNotEmpty() && page.releases!!.isReleases)
        val heard = ForYou.taste.listens.mapTo(HashSet()) { it.tune.id }
        assertTrue("only songs that are new", page.weekly.tunes.none { it.id in heard })
        assertEquals(page.weekly.tunes.size, ForYou.taste.offered.size)
        done { ForYou.profileNow() }
        assertEquals(setOf("daily-1", "weekly", "releases", "repeat", "rediscover"), ForYou.cards.map { it.id }.filter { !it.startsWith("daily") || it == "daily-1" }.toSet())
        assertEquals(6, ForYou.rediscover.size)
        assertEquals(page.because[0], ForYou.mix(page.because[0].id))
        val questions = asked.size
        done { ForYou.refresh() }
        assertEquals("once a day is enough", questions, asked.size)

        // Somebody who isn't wanted disappears at once.
        val bad = page.mixes[0].tunes[0]
        ForYou.blockArtistOf(bad)
        assertTrue(ForYou.page.mixes.flatMap { it.tunes }.none { it.artist == bad.artist })
        done { ForYou.refresh(again = true) }
        assertTrue(ForYou.page.mixes.flatMap { it.tunes }.none { it.artist == bad.artist })
        val fitting = done { ForYou.fitting(page.mixes[1].tunes.take(12), 1) }
        assertTrue(fitting.size == 10 && fitting.none { it in page.mixes[1].tunes.take(12) })

        // Everything is written down, and reads the same.
        ForYou.save()
        wait("it should be kept") { File(Paths.support, "taste.json").readJson<Taste>()?.blockedArtists?.size == 1 && File(Paths.support, "for-you.json").readJson<ForYou.Page>()?.mixes == ForYou.page.mixes }
        val saved = File(Paths.support, "taste.json").readJson<Taste>()!!
        assertEquals(ForYou.taste.listens.size, saved.listens.size)
        ForYou.merge(saved)
        assertEquals("the same history twice is one", saved.listens.size, ForYou.taste.listens.size)

        // Without the site the page of before stays.
        Downloader.stub = { _, _ -> """{"error":"The site didn't answer."}""" }
        val before = ForYou.page
        done { ForYou.refresh(again = true) }
        assertEquals("The site didn't answer.", ForYou.problem)
        assertEquals(before.mixes, ForYou.page.mixes)
        assertFalse(ForYou.isWorking)
    }

    /** Somebody loves two kinds of music and skips the rest. The queue should find that out by itself. */
    @Test fun aLongEvening() {
        val loved = setOf(1, 4)
        val dice = Dice(42uL)
        val flow = Flow().begin(listOf(song(1, 0, 0)))
        val played = arrayListOf(song(1, 0, 0))
        val good = ArrayList<Boolean>()
        var queue = emptyList<Tune>()
        var slowest = 0L
        var time = System.currentTimeMillis() - Taste.DAY
        ForYou.heard(Taste.Listen(played[0], time, 1.0, skipped = false, automatic = false))
        flow.heard(played[0], 1.0, true)
        done { ForYou.profileNow() }
        while (good.size < 200) {
            if (queue.size < 4) {
                val seeds = flow.seeds(played.last(), chosen = false)
                val open = seeds.map { it.tune }.filter { !flow.knows(it) }
                if (open.isNotEmpty()) flow.learned(open, open.map(::around))
                val start = System.nanoTime()
                val profile = ForYou.profile
                queue += flow.pick(12, seeds, played + queue, ForYou.taste, profile, Flow.Mood.balanced, (dice.next() * 1e9).toULong(), time).map { it.tune }
                slowest = maxOf(slowest, System.nanoTime() - start)
                assertTrue("there's always something to play", queue.isNotEmpty())
            }
            val tune = queue.first()
            queue = queue.drop(1)
            assertFalse("nothing comes twice in one evening", played.any { Taste.song(it) == Taste.song(tune) })
            val likes = kind(tune) in loved && dice.next() < 0.95
            if (good.lastOrNull() == false && !likes) assertTrue("not the same artist after a skip", played.last().artist != tune.artist)
            time += if (likes) 200_000 else 9_000
            ForYou.heard(Taste.Listen(tune, time, if (likes) 1.0 else 0.04, skipped = !likes, automatic = true))
            flow.heard(tune, if (likes) 1.0 else -1.0, false)
            // After a skip the queue is made anew, as the player does it.
            if (!likes) queue = emptyList()
            played += tune
            good += likes
        }
        val begin = good.take(20).count { it } / 20.0
        val end = good.takeLast(100).count { it } / 100.0
        println("CHECKED an evening of 200 songs: ${(begin * 100).toInt()}% of the first 20 were heard to the end, ${(end * 100).toInt()}% of the last 100; ${played.map { it.artist }.toSet().size} artists; slowest pick ${slowest / 1_000_000} ms")
        assertTrue("it should learn: $end", end > 0.75)
        assertTrue("and not only play the same people", played.mapNotNull { it.artist }.toSet().size > 15)
    }
}

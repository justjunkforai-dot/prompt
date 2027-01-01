package com.transformer.anyformat

import androidx.compose.runtime.Recomposer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.transformer.anyformat.core.Beside
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.music.Mix
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Tune
import com.transformer.anyformat.ui.Covers
import com.transformer.anyformat.ui.LastFront
import com.transformer.anyformat.ui.Library
import com.transformer.anyformat.ui.MusicFront
import com.transformer.anyformat.ui.MusicRoute
import com.transformer.anyformat.ui.Order
import com.transformer.anyformat.ui.Root
import com.transformer.anyformat.ui.TransformerTheme
import com.transformer.anyformat.ui.clockText
import com.transformer.anyformat.ui.keysOf
import com.transformer.anyformat.ui.lineOf
import com.transformer.anyformat.ui.picturesOf
import com.transformer.anyformat.ui.summary
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What stands behind the lists: order, names, covers, and that scrolling costs nothing but drawing. */
class MusicListsTest : ScreenTest() {
    @Before fun fill() { Covers.forget(); Covers.stub = MusicSamples::cover; Downloader.stub = { name, about -> MusicSamples.site(name, about.toString()) } }
    @After fun empty() { Covers.stub = null; Downloader.stub = null; Library.music = emptyList(); MusicStore.replace(MusicStore.Contents()); MusicFront.replace(null) }

    private fun named(title: String, artist: String? = null, duration: Double? = null) = Tune("song", "youtube", title, title, artist, duration = duration)

    @Test fun orderAndNames() {
        val tunes = listOf(named("Part 10", "b", 30.0), named("part 2", "A", 90.0), named("Émile", null, null), named("Zoo", "a", 10.0), named("Eden", "C", 60.0))
        assertEquals(listOf("Eden", "Émile", "part 2", "Part 10", "Zoo"), Order.title.sort(tunes).map { it.title })
        assertEquals(listOf("Émile", "part 2", "Zoo", "Part 10", "Eden"), Order.artist.sort(tunes).map { it.title })
        assertEquals("part 2", Order.longest.sort(tunes).first().title)
        assertEquals(listOf("Zoo", "Émile"), Order.shortest.sort(tunes).let { listOf(it.first().title, it.last().title) })
        assertEquals(tunes, Order.own.sort(tunes))

        // The same song twice: every row still has a name of its own, and the first keeps it.
        val song = MusicSamples.song(1)
        assertEquals(listOf(song.id, "${song.id} #2", MusicSamples.song(2).id, "${song.id} #3"), keysOf(listOf(song, song, MusicSamples.song(2), song)))

        assertEquals("1 song", summary(listOf(named("a"))))
        assertEquals("2 songs · 3 min", summary(listOf(named("a", duration = 100.0), named("b", duration = 95.0))))
        assertEquals("2 songs · 1 hr 10 min", summary(listOf(named("a", duration = 4000.0), named("b", duration = 200.0))))
        assertEquals(listOf("0:00", "0:09", "3:20", "1:02:03", "0:00", "0:00"), listOf(0.0, 9.9, 200.0, 3723.0, -1.0, Double.NaN).map(::clockText))
        assertEquals("Album · Paper Boats · 2013", lineOf(MusicSamples.album(0)))
        assertEquals("Artist", lineOf(MusicSamples.artist(0)))
        assertEquals("Paper Boats", lineOf(MusicSamples.song(0), numbered = true))
    }

    @Test fun picturesOfMixes() {
        val mix = Mix("daily1", "Daily Mix 1", "", MusicSamples.songs(30))
        assertEquals("the same every time", picturesOf(mix), picturesOf(mix))
        assertEquals(3, picturesOf(mix).map(Covers::name).toSet().size)
        assertTrue("two mixes of the same songs don't look the same", picturesOf(mix) != picturesOf(mix.copy(id = "daily2")))
        assertEquals(emptyList<Tune>(), picturesOf(Mix("daily1", "", "", listOf(named("a")))))
    }

    /** Asked for many times at once, a cover is fetched once. A small picture comes from a large one, and all of them are kept on the phone. */
    @Test fun covers() {
        val asked = AtomicInteger()
        Covers.stub = { asked.incrementAndGet(); Thread.sleep(30); MusicSamples.cover(it) }
        // An address no other test has asked for: the phone may still have those.
        val tune = MusicSamples.song(3).copy(art = "https://art.example/203")
        val all = done { coroutineScope { (1..12).map { async { Covers.load(tune, 400) } }.awaitAll() } }
        assertTrue(all.all { it != null && it.width >= 400 })
        assertEquals("fetched once", 1, asked.get())
        assertNotNull(done { Covers.load(tune, 90) })
        assertNotNull("a rough one is there at once, whatever the size", Covers.rough(tune))
        assertEquals(1, asked.get())
        val shades = done { Covers.shades(tune) }
        assertNotNull(shades)
        assertEquals("the colours are known from now on", shades, Covers.knownShades(tune))
        Covers.forget()
        assertNull(Covers.ready(tune, 400))
        assertNotNull(done { Covers.load(tune, 400) })
        assertEquals("the phone still has it", 1, asked.get())

        // One that's broken or missing doesn't come, and nothing falls over.
        Covers.stub = { if ("99" in it) ByteArray(300) { 7 } else null }
        assertNull(done { Covers.load(tune.copy(art = "https://art.example/99"), 200) })
        assertNull(done { Covers.load(tune.copy(art = "https://art.example/98"), 200) })
        assertNull(done { Covers.load(named("without a cover"), 200) })

        // A cover that can't be had: YouTube's still picture takes its place, the smaller one where there's no large one.
        val wanted = ArrayList<String>()
        Covers.stub = { synchronized(wanted) { wanted += it }; if ("mqdefault" in it) MusicSamples.cover(it) else null }
        assertNotNull(done { Covers.load(tune.copy(key = "gone", art = "https://art.example/97"), 200) })
        assertEquals(listOf("https://art.example/97", "https://i.ytimg.com/vi/gone/hq720.jpg", "https://i.ytimg.com/vi/gone/mqdefault.jpg"), wanted)
        assertTrue(Covers.mayExist(named("never had one")))
        assertNotNull(done { Covers.load(named("never had one"), 48) })
        assertNull("SoundCloud has no such picture", done { Covers.load(Tune("song", "soundcloud", "9", "Nine"), 48) })
        assertEquals("https://i.ytimg.com/vi/a/hq720.jpg", named("a").copy(art = "https://i.ytimg.com/vi/a/mqdefault.jpg").cover(400))

        // A song that's kept has its cover without internet.
        Covers.stub = MusicSamples::cover
        val kept = tune.copy(key = "kept", art = "https://art.example/21")
        done { Covers.keep(kept) }
        assertNotNull(Beside.data("covers", kept.art!!))
        Covers.forget()
        java.io.File(Paths.caches, "covers").deleteRecursively()
        Covers.stub = { null }
        assertNotNull(done { Covers.load(kept, 200) })
    }

    private fun changes() = Recomposer.runningRecomposers.value.sumOf { it.changeCount }

    /** While a finger moves a page, nothing may be composed anew: not the header, not the cover that shrinks, not the title that comes in. */
    @Test fun scrollingComposesNothing() {
        MusicStore.replace(MusicStore.Contents(liked = MusicSamples.songs(60), playlists = listOf(MusicStore.Playlist("p", "Evening", MusicSamples.songs(60)))))
        MusicFront.replace(MusicSamples.front)
        rule.mainClock.autoAdvance = false
        rule.setContent { Root() }
        fun settle(times: Int = 60) = repeat(times) { rule.mainClock.advanceTimeBy(48); idle(16); Thread.sleep(4) }
        // That the counting counts: something that does change what's on the screen has to be seen.
        settle()
        val start = changes()
        MusicFront.replace(null); settle(); MusicFront.replace(MusicSamples.front)
        assertTrue("changes are counted", changes() > start)
        for (route in listOf(null, MusicRoute.Page(MusicSamples.album(4)), MusicRoute.Page(MusicSamples.artist(1)), MusicRoute.Playlist("p"), MusicRoute.Liked, MusicRoute.Transfer)) {
            Library.music = listOfNotNull(route)
            settle()
            rule.onRoot().performTouchInput { down(Offset(width / 2f, height * 0.6f)); moveBy(Offset(0f, -60f)) }
            settle(4)
            val seen = rule.onRoot().captureToImage().asAndroidBitmap()
            val before = changes()
            repeat(20) { rule.onRoot().performTouchInput { moveBy(Offset(0f, -5f)) }; rule.mainClock.advanceTimeByFrame(); idle(1) }
            val count = changes() - before
            assertTrue("the page moved", !seen.sameAs(rule.onRoot().captureToImage().asAndroidBitmap()))
            rule.onRoot().performTouchInput { up() }
            println("CHECKED ${route?.javaClass?.simpleName ?: "front"}: $count compositions in 20 pictures")
            assertTrue("scrolling ${route ?: "the front page"} composed $count times", count <= 3)
        }
    }

    private fun settle(times: Int = 60) = repeat(times) { rule.mainClock.advanceTimeBy(48); idle(16); Thread.sleep(3) }
    private fun show(vararg route: MusicRoute) { rule.mainClock.autoAdvance = false; Library.tab = Library.Tab.music; Library.music = route.toList(); rule.setContent { TransformerTheme { Root() } }; settle() }

    /** Handles change the order, the red buttons take out one row, and a song that's in it twice is no trouble. */
    @Test fun editing() {
        val song = MusicSamples.songs(5)
        MusicStore.replace(MusicStore.Contents(playlists = listOf(MusicStore.Playlist("p", "Evening", listOf(song[0], song[1], song[2], song[0], song[3], song[4])))))
        show(MusicRoute.Playlist("p"))
        // The big player waits out of sight with a button of the same name.
        rule.onNode(hasContentDescription("More") and !hasTestTag("now-more")).performClick(); settle()
        rule.onNodeWithText("Reorder or remove").performClick(); settle()
        picture("music/editing")
        rule.onNodeWithContentDescription("Move ${song[1].title}").performTouchInput { down(center); repeat(12) { moveBy(Offset(0f, 30f)) } }
        settle(20); picture("music/editing-held")
        rule.onNodeWithContentDescription("Move ${song[1].title}").performTouchInput { up() }; settle()
        val moved = MusicStore.playlist("p")!!.tunes
        assertEquals("nothing gets lost", 6, moved.size)
        assertTrue("it went down: ${moved.map { it.title }}", moved.indexOf(song[1]) > 1)
        rule.onAllNodesWithContentDescription("Remove ${song[0].title}").onFirst().performClick(); settle()
        val left = MusicStore.playlist("p")!!.tunes
        assertEquals(5, left.size)
        assertEquals("only the row that was tapped", 1, left.count { it.id == song[0].id })
    }

    /** Held, a row opens its menu; pushed aside, it shows what will happen. */
    @Test fun rows() {
        MusicStore.replace(MusicStore.Contents(liked = MusicSamples.songs(8)))
        show(MusicRoute.Liked)
        val row = rule.onNodeWithTag("tune-Harbour")
        row.performTouchInput { down(center); repeat(8) { moveBy(Offset(35f, 0f)) } }; settle(6); picture("music/pushed-right"); row.performTouchInput { up() }; settle()
        row.performTouchInput { down(center); repeat(8) { moveBy(Offset(-35f, 0f)) } }; settle(6); picture("music/pushed-left"); row.performTouchInput { up() }; settle()
        row.performTouchInput { down(center) }; settle(20); row.performTouchInput { up() }; settle()
        rule.onNodeWithText("Add to playlist…").assertIsDisplayed(); picture("music/held")
        rule.onNodeWithText("Remove from liked").performClick(); settle()
        assertEquals(7, MusicStore.all.liked.size)
    }

    /** The last page is there at once the next time, and a failure doesn't take it away. */
    @Test fun frontPage() {
        done { MusicFront.load(true) }
        assertEquals(MusicSamples.front.shelves.map { it.title }, MusicFront.page?.shelves?.map { it.title })
        assertNull(MusicFront.problem)
        assertTrue("kept for the next start", LastFront.file.length() > 100)
        Downloader.stub = { _, _ -> throw Downloader.Problem("The internet is gone") }
        done { MusicFront.load(true) }
        assertEquals("The internet is gone", MusicFront.problem?.message)
        assertNotNull(MusicFront.page)
    }
}

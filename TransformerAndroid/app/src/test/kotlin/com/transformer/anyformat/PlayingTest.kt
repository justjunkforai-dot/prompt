package com.transformer.anyformat

import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.Music
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.SongCache
import com.transformer.anyformat.music.SoundQuality
import com.transformer.anyformat.music.Tune
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The player's thinking, without sound and by a clock that jumps. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayingTest {
    private val clock = TestCoroutineScheduler()
    private val decks = ArrayList<FakeDeck>()
    private val stage = FakeStage()
    /** What was asked of the sites: "Title", "Title ahead", "Title whole". */
    private val asked = ArrayList<String>()
    private var trouble: (String) -> Exception? = { null }
    private var wait = 200L
    private val player = Player

    private fun song(title: String, artist: String = "Somebody", length: Double = 200.0, album: String? = null) = Tune("song", "youtube", "key$title", title, artist, album = album, duration = length)
    private fun songs(vararg titles: String) = titles.map { song(it, "Artist of $it") }
    private fun pass(seconds: Double) { clock.advanceTimeBy((seconds * 1000).toLong()); clock.runCurrent() }
    private fun near(expected: Double, found: Double, by: Double = 0.6) = assertTrue("$found should be about $expected", abs(expected - found) <= by)
    private val titles get() = player.queue.map { it.tune.title }

    @Before fun begin() {
        val main = StandardTestDispatcher(clock)
        Dispatchers.setMain(main)
        val scope = CoroutineScope(main)
        freshDecks()
        player.makeDeck = { decks.first { it.listener == null } }
        player.stage = stage
        player.moment = { clock.currentTime }
        player.io = main
        player.askForSong = { tune, _, _, ahead, whole ->
            asked += tune.title + (if (ahead) " ahead" else "") + (if (whole) " whole" else "")
            delay(wait)
            trouble(tune.title)?.let { throw it }
            Music.Ready(tune, url = "https://example.invalid/${tune.key}", format = "Opus 160 kbps", length = tune.duration)
        }
        player.askWhatFits = { it.map { emptyList() } }
        listOf("crossfade", "even-loudness", "sound-quality", "flow-mood").forEach { Prefs.set(it, null) }
        Prefs.set("autoplay", false)
        MusicStore.replace(MusicStore.Contents())
        ForYou.forget()
        SongCache.clear()
        File(Paths.support, "queue.json").delete()
        player.reset()
        player.start()
        pass(0.1)
        asked.clear()
    }
    private fun freshDecks() { decks.clear(); val scope = CoroutineScope(StandardTestDispatcher(clock)); decks += FakeDeck("A", { clock.currentTime }, scope); decks += FakeDeck("B", { clock.currentTime }, scope) }
    @After fun end() { player.reset(); clock.runCurrent(); Downloader.stub = null; Dispatchers.resetMain() }

    @Test fun oneSongAfterAnother() {
        player.play(songs("One", "Two", "Three"))
        assertTrue(player.isPlaying && player.isLoading && stage.isAwake)
        pass(1.0)
        assertFalse(player.isLoading || stage.isAwake)
        assertEquals("Opus 160 kbps", player.format)
        assertEquals(listOf("One"), asked)
        pass(3.0)
        assertEquals("the next one is fetched when this one plays", listOf("One", "Two ahead"), asked)
        assertTrue("line Two" in decks[0].log)
        near(3.7, player.clock.time)
        pass(200.0)
        assertEquals("Two", player.tune!!.title)
        assertTrue("without a gap", "on to Two" in decks[0].log && "put Two" !in decks[0].log)
        near(3.7, player.clock.time, 1.0)
        val listen = ForYou.taste.listens.single()
        assertTrue("heard: $listen", listen.share > 0.95 && !listen.skipped && !listen.automatic)
        pass(400.0)
        assertFalse("nothing follows", player.isPlaying)
        assertEquals("Three", player.tune!!.title)
        assertEquals(0.0, player.clock.time, 0.01)
        assertEquals(3, MusicStore.all.recent.size)
    }

    @Test fun backAndForth() {
        player.play(songs("One", "Two", "Three"), at = 1)
        pass(2.0)
        assertEquals("Two", player.tune!!.title)
        player.previous()
        pass(6.0)
        assertEquals("One", player.tune!!.title)
        player.previous()
        assertEquals("from the start again", 0.0, player.clock.time, 0.01)
        assertEquals("One", player.tune!!.title)
        pass(5.0)
        player.next()
        assertEquals("Two", player.tune!!.title)
        assertTrue("it was ready", "step" in decks[0].log)
        assertTrue(ForYou.taste.listens.last().skipped)
        pass(5.0)
        player.stepBack()
        pass(1.0)
        assertEquals("One", player.tune!!.title)
        player.jump(player.queue[2])
        pass(1.0)
        assertEquals("Three", player.tune!!.title)
        player.next()
        assertFalse("that was the last one", player.isPlaying)
        player.toggle()
        pass(1.0)
        assertTrue(player.isPlaying)
        player.seek(1000.0)
        assertEquals(199.8, player.clock.time, 0.01)
    }

    @Test fun theQueueCanBeChanged() {
        Prefs.set("autoplay", true)
        val around = (1..60).map { song("Pick $it", "Artist $it") }
        player.askWhatFits = { it.map { around } }
        player.play(songs("One", "Two"))
        pass(3.0)
        assertTrue("songs follow by themselves", player.queue.size > 10 && player.queue.drop(2).all { it.automatic && it.reason != null })
        player.addToQueue(songs("Last"))
        assertEquals("before what was picked", "Last", titles[2])
        assertEquals("Added to the queue", player.notice)
        player.playNext(songs("Soon", "Later"))
        assertEquals(listOf("One", "Soon", "Later", "Two", "Last"), titles.take(5))
        assertEquals("Plays next: 2 songs", player.notice)
        player.move(from = 0, to = 2)
        assertEquals(listOf("One", "Later", "Two", "Soon", "Last"), titles.take(5))
        val pick = titles[5]
        player.move(from = 4, to = 0)
        assertEquals(pick, titles[1])
        assertFalse("what's moved stays", player.queue[1].automatic)
        player.remove(setOf(0, 2))
        assertEquals(listOf("One", "Later", "Soon", "Last"), titles.take(4))
        pass(4.0)
        assertNull("notes go away", player.notice)
        player.dropPicks()
        assertEquals(listOf("One", "Later", "Soon", "Last"), titles)
        player.clearComingUp()
        assertEquals(listOf("One"), titles)
        assertTrue(player.isPlaying)
    }

    @Test fun mixing() {
        val all = (1..30).map { song("S$it", "Artist ${it % 5}") }
        player.play(all, at = 4)
        player.toggleShuffle()
        assertTrue(player.isShuffled)
        assertEquals("S5", titles[0]); assertEquals(0, player.index)
        assertNotEquals(all.map { it.title }, titles)
        assertEquals(all.map { it.title }.toSet(), titles.toSet())
        assertTrue("artists don't come in rows", player.queue.drop(1).zipWithNext().count { it.first.tune.artist == it.second.tune.artist } <= 3)
        player.toggleShuffle()
        assertEquals(all.map { it.title }, titles)
        assertEquals(4, player.index)
        player.play(all, shuffled = true)
        assertTrue(player.isShuffled && player.index == 0)
        player.toggleShuffle()
        assertEquals(all.map { it.title }, titles)
    }

    @Test fun itPicksAndLearns() {
        Prefs.set("autoplay", true)
        val around = (0 until 5).flatMap { n -> listOf("Bad", "Good", "Fine", "Other", "More", "Last").map { song("$it $n", it, 60.0) } }
        var questions = 0
        player.askWhatFits = { tunes -> questions++; tunes.map { around } }
        player.play(listOf(song("Start 0", "Start", 60.0)))
        pass(3.0)
        assertTrue(player.comingUp.size > 8 && player.comingUp.all { it.automatic })
        assertNotNull(player.comingUp.first().reason)
        val wish = song("Wish 0", "Wish", 60.0)
        player.addToQueue(listOf(wish))
        assertEquals("what the user picks comes first", wish, player.comingUp.first().tune)
        player.next(); pass(3.0)
        assertEquals(wish, player.tune)
        player.next(); pass(3.0)
        val skipped = player.tune!!.artist
        player.next()
        assertNotEquals("not the same artist after a skip", skipped, player.tune!!.artist)
        assertFalse(player.comingUp.take(3).any { it.tune.artist == skipped })
        assertEquals(3, ForYou.taste.listens.count { it.skipped })
        assertTrue(questions > 0)
        println("CHECKED queue after skips: ${player.comingUp.take(6).map { "${it.tune.title} (${it.reason ?: ""})" }}")
        // The heart is news for what comes next.
        MusicStore.toggleLike(player.tune!!)
        pass(2.0)
        assertTrue(player.comingUp.isNotEmpty())
        player.startRadio(song("Radio", "Radio"))
        assertEquals("Finding similar songs…", player.notice)
        pass(2.0)
        assertTrue(player.flow.isRadio && player.comingUp.size > 8)
    }

    @Test fun songsOverlap() {
        Prefs.set("crossfade", 6.0)
        player.play(songs("One", "Two", "Three"))
        pass(150.0)
        assertTrue("it waits in the other one", decks[1].disc?.tune?.title == "Two" && !player.isFading)
        pass(44.5)
        assertEquals("Two", player.tune!!.title)
        assertTrue(player.isFading)
        repeat(5) {
            pass(0.9)
            val a = decks[0].volume; val b = decks[1].volume
            assertEquals("together as loud as one", 1f, a * a + b * b, 0.02f)
        }
        assertTrue(decks[1].volume > decks[0].volume)
        pass(3.0)
        assertFalse(player.isFading)
        assertEquals(1f, decks[1].volume, 0.001f)
        assertNull("the old one is gone", decks[0].discs.firstOrNull { it.tune.title == "One" })
        pass(4.0)
        assertEquals("then it holds the next one", "Three", decks[0].disc?.tune?.title)
        // In the middle of it, somebody presses a button.
        pass(182.5)
        assertTrue(player.isFading)
        player.pause()
        assertFalse(player.isFading)
        assertEquals("Three", player.tune!!.title)
        assertEquals(1f, decks[0].volume, 0.001f)
        player.resume()
        pass(5.0)
        assertTrue(player.isPlaying && decks[0].time > 4)
    }

    @Test fun albumsInOrderDontOverlap() {
        Prefs.set("crossfade", 8.0)
        player.play(listOf(song("One", "Band", album = "Album"), song("Two", "Band", album = "Album"), song("Three", "Band", 20.0, "Other")))
        pass(197.0)
        assertFalse(player.isFading)
        assertEquals("Two", decks[0].discs[1].tune.title)
        pass(195.5)
        assertTrue("another album does", player.isFading)
        assertEquals("Three", player.tune!!.title)
        pass(9.0)
        player.crossfadeChanged()
        assertTrue(player.isPlaying)
    }

    @Test fun whenTheSoundStops() {
        decks[0].broken["One"] = 50.0
        player.play(songs("One", "Two"))
        pass(50.45)
        assertEquals("a new address, and on from there", listOf("One", "Two ahead", "One"), asked)
        assertTrue(player.isPlaying)
        // It breaks again at once: now the whole song is fetched first.
        pass(1.0)
        assertTrue("put One at 50" in decks[0].log)
        assertTrue("$asked", "One whole" in asked)
        pass(2.0)
        assertEquals("“One” couldn't be played, so it was skipped.", player.notice)
        assertEquals("Two", player.tune!!.title)
        pass(3.0)
        assertTrue(player.isPlaying && player.problem == null)
        assertEquals(200.0, player.clock.length, 0.1)
    }

    @Test fun whenNothingWorks() {
        trouble = { Downloader.Problem("Not available in your country.") }
        player.play(songs("One", "Two", "Three", "Four", "Five"))
        pass(5.0)
        assertFalse(player.isPlaying)
        assertEquals("three are enough", listOf("One", "Two", "Three"), asked)
        assertEquals("Not available in your country.", player.problem?.message)
        assertEquals("Three", player.tune!!.title)
        assertFalse(stage.isAwake)
        // A page that needs the browser isn't skipped.
        asked.clear()
        player.problem = null
        trouble = { Downloader.Problem("Sign in first.", browser = true) }
        player.play(songs("One", "Two"))
        pass(2.0)
        assertEquals(listOf("One"), asked)
        assertTrue(player.problem!!.browser)
        trouble = { null }
        player.resume()
        pass(2.0)
        assertTrue(player.isPlaying && !player.isLoading)
    }

    @Test fun whatWasPausedStaysPaused() {
        player.play(songs("One", "Two"))
        pass(20.0)
        player.pause()
        decks[0].listener!!.broke(decks[0], decks[0].disc!!, java.io.IOException("gone"))
        assertFalse(player.isPlaying)
        pass(3.0)
        assertFalse(player.isPlaying || player.isLoading)
        near(20.0, player.clock.time, 1.0)
        player.resume()
        pass(2.0)
        near(21.5, player.clock.time, 1.0)
    }

    @Test fun aSecondTimeIsFetchedByItself() {
        // While a song is fetched, another one is wanted, and then the first again.
        wait = 5000
        player.play(songs("One", "Two", "Three"))
        pass(1.0)
        player.next()
        pass(1.0)
        player.previous()
        pass(6.0)
        assertEquals("One", player.tune!!.title)
        assertFalse(player.isLoading)
        assertEquals("One", decks[0].disc!!.tune.title)
        assertEquals(1, decks[0].log.count { it.startsWith("put") })
    }

    @Test fun fallingAsleep() {
        player.play(songs("One", "Two"))
        pass(1.0)
        val now = System.currentTimeMillis()
        player.sleepUntil(Player.Sleep.At(now + 8000))
        pass(4.0)
        assertTrue("it gets quieter: ${decks[0].volume}", decks[0].volume in 0.4f..0.6f)
        pass(5.0)
        assertFalse(player.isPlaying)
        assertNull(player.sleep)
        assertEquals("the next time it's as loud as ever", 1f, decks[0].volume, 0.001f)
        player.resume()
        player.sleepUntil(Player.Sleep.EndOfSong)
        pass(200.0)
        assertFalse(player.isPlaying)
        assertEquals("it waits at the next one", "Two", player.tune!!.title)
        assertEquals(0.0, player.clock.time, 0.01)
        player.resume()
        pass(2.0)
        assertTrue(player.isPlaying)
        near(1.6, player.clock.time)
    }

    @Test fun onceMoreAndAroundAgain() {
        player.repeats = Player.Repeat.one
        player.play(songs("One", "Two"))
        pass(405.0)
        assertEquals("One", player.tune!!.title)
        assertEquals(3, MusicStore.all.plays["youtube:keyOne"])
        assertEquals(2, ForYou.taste.listens.size)
        player.nextRepeat()
        assertEquals(Player.Repeat.off, player.repeats)
        player.nextRepeat()
        assertEquals(Player.Repeat.all, player.repeats)
        pass(400.0)
        assertEquals("One", player.tune!!.title)
        assertTrue(player.isPlaying)
        player.next(); pass(1.0); player.next(); pass(1.0)
        assertEquals("around the corner", "One", player.tune!!.title)
    }

    /** Somebody taps a single song while all songs are to be repeated. */
    @Test fun aSingleSongGoesAroundToo() {
        player.repeats = Player.Repeat.all
        player.play(songs("One"))
        pass(205.0)
        assertTrue("it goes on", player.isPlaying)
        assertEquals("One", player.tune!!.title)
        near(4.8, player.clock.time)
        assertEquals(2, MusicStore.all.plays["youtube:keyOne"])
        player.sleepUntil(Player.Sleep.EndOfSong)
        pass(200.0)
        assertFalse("whoever wants to sleep comes first", player.isPlaying)
        assertEquals(0.0, player.clock.time, 0.01)
    }

    /** Endless music and the same songs again don't go together: what was asked for last counts. */
    @Test fun similarSongsWhileRepeating() {
        val around = (0 until 5).flatMap { n -> listOf("Good", "Fine", "Other", "More", "Last").map { song("$it $n", it, 60.0) } }
        player.askWhatFits = { tunes -> tunes.map { around } }
        for (way in listOf(Player.Repeat.all, Player.Repeat.one)) {
            player.play(songs("One", "Two"))
            player.repeats = way
            pass(3.0)
            player.startRadio(player.tune!!)
            pass(3.0)
            assertTrue("$way: songs should follow", player.comingUp.size > 8)
            assertEquals(Player.Repeat.off, player.repeats)
            player.play(songs("One", "Two"))
            player.repeats = way
            player.startRadio(song("Else", "Somebody else"))
            pass(3.0)
            assertEquals("Else", player.tune!!.title)
            assertTrue("$way: songs should follow another one", player.comingUp.size > 8)
        }
    }

    @Test fun aPartAgainAndAgain() {
        player.play(songs("One", "Two"))
        pass(30.0)
        player.startLoop()
        val start = player.loop!!.from
        assertEquals(30.0, start, 0.6)
        assertNull(player.loop!!.to)
        assertEquals("The part begins at 0:${start.toInt()}. Now choose where it ends.", player.notice)
        player.endLoop()
        assertNull("nothing is too short for a part", player.loop!!.to)
        assertEquals("That's too short. Let the song play a little longer.", player.notice)
        // The end may also be chosen before the beginning.
        player.seek(20.0); player.endLoop()
        assertEquals(Player.Loop(20.0, start), player.loop)
        player.repeatPart(Player.Loop(20.0, 32.0))
        decks[0].log.clear()
        pass(60.0)
        assertTrue("${player.clock.time}", player.clock.time in 19.9..32.1)
        assertTrue(decks[0].log.count { it == "seek 20" } in 4..6)
        player.repeatPart(player.part(20.0, 900.0, player.clock.length)!!)
        pass(300.0)
        assertEquals("also at the very end", "One", player.tune!!.title)
        player.next()
        assertNull("only for this song", player.loop)
        pass(1.0)
        player.repeatPart(Player.Loop(0.0, 5.0))
        player.seek(100.0)
        pass(1.0)
        assertTrue("past the end it goes back too: ${player.clock.time}", player.clock.time < 5.1)
        player.forgetLoop()
        pass(20.0)
        assertTrue("without the part it goes on", player.clock.time > 15)
    }

    @Test fun partsOfASong() {
        assertEquals(Player.Loop(3.0, 7.0), player.part(3.0, 7.0, 10.0))
        assertEquals("in whatever order they were chosen", Player.Loop(3.0, 7.0), player.part(7.0, 3.0, 10.0))
        assertEquals(Player.Loop(8.0, 10.0), player.part(8.0, 12.0, 10.0))
        assertEquals("nobody knows the length yet", Player.Loop(8.0, 12.0), player.part(8.0, 12.0, 0.0))
        assertNull(player.part(5.0, 5.5, 10.0))
        assertNull(player.part(9.5, 12.0, 10.0))
    }

    @Test fun callsAndHeadphones() {
        player.play(songs("One", "Two"))
        pass(10.0)
        stage.listener!!.interrupted()
        assertFalse(player.isPlaying)
        assertEquals("interrupted", player.stopped)
        pass(60.0)
        stage.listener!!.interruptionEnded()
        assertTrue("on after the call", player.isPlaying)
        pass(5.0)
        near(15.0, player.clock.time, 1.0)
        stage.listener!!.lost("headphones")
        assertFalse(player.isPlaying)
        stage.listener!!.interruptionEnded()
        assertFalse("but not through the speaker", player.isPlaying)
        // Somebody presses play in the middle of a call.
        stage.allows = false; stage.isWaiting = true
        player.resume()
        assertFalse(player.isPlaying)
        stage.allows = true; stage.isWaiting = false
        stage.listener!!.interruptionEnded()
        assertTrue(player.isPlaying)
        pass(3.0)
        // Another window pauses it.
        decks[0].pauseFromOutside()
        assertFalse(player.isPlaying)
        assertEquals("from outside", player.stopped)
    }

    @Test fun startsThatDontWork() {
        decks[0].refusals = 2
        player.play(songs("One"))
        pass(3.0)
        assertTrue("asked again until it plays", player.isPlaying && player.clock.time > 0.5)
        player.close()
        pass(1.0)
        decks[0].refusals = 100
        player.play(songs("One"))
        pass(8.0)
        assertFalse(player.isPlaying)
        assertEquals("it wouldn't start", player.stopped)
    }

    @Test fun aFingerOnTheRecord() {
        player.play(songs("One", "Two"))
        pass(10.0)
        player.hold(true)
        assertTrue("it isn't paused, only silent", player.isPlaying)
        player.preview(42.0)
        pass(3.0)
        assertEquals(42.0, player.clock.time, 0.01); assertEquals(42.0, player.now, 0.01)
        player.seek(42.0)
        player.hold(false)
        pass(2.0)
        near(44.0, player.clock.time)
        assertTrue(player.isPlaying)
        player.speed = 2f
        pass(10.0)
        near(64.0, player.clock.time, 1.0)
        player.speed = 1f
    }

    @Test fun namesBecomeSongs() {
        val name = Tune("song", "match", "abc", "Harbour Lights", "Mila Storm")
        MusicStore.like(listOf(name))
        val real = song("Harbour Lights", "Mila Storm", 187.0)
        player.askForSong = { _, _, _, _, _ -> Music.Ready(real, url = "https://example.invalid/x", length = 187.4) }
        player.play(listOf(name))
        pass(1.0)
        assertEquals(real, player.tune)
        assertEquals(listOf(real), MusicStore.all.liked)
    }

    @Test fun asLoudAsTheOthers() {
        assertEquals(1f, player.level(-8.0), 0f)
        Prefs.set("even-loudness", true)
        assertEquals("loud songs are turned down", 0.501f, player.level(-8.0), 0.001f)
        assertEquals("quiet ones stay", 1f, player.level(-20.0), 0f)
        assertEquals("silence isn't quiet", 1f, player.level(-100.0), 0f)
        player.askForSong = { tune, _, _, _, _ -> Music.Ready(tune, url = "https://example.invalid/x", length = 100.0, loudness = -8.0) }
        player.play(songs("One"))
        pass(1.0)
        assertEquals(0.501f, decks[0].volume, 0.001f)
    }

    @Test fun twiceAsLongAsItIs() {
        decks[0].lengths["One"] = 400.0
        player.play(songs("One", "Two"))
        pass(1.0)
        assertEquals(200.0, player.clock.length, 0.1)
        pass(200.5)
        assertEquals("the silence at the end is left out", "Two", player.tune!!.title)
    }

    @Test fun radio() {
        Prefs.set("autoplay", true)
        val station = Tune("station", "radio", "one", "Radio One")
        player.askForSong = { tune, _, _, _, _ -> Music.Ready(tune, url = "https://example.invalid/live", live = true) }
        player.play(listOf(station))
        pass(30.0)
        assertTrue(player.isLive && player.isPlaying)
        assertEquals(0.0, player.clock.length, 0.0)
        player.seek(5.0)
        assertTrue(decks[0].log.none { it.startsWith("seek") })
        assertEquals("nothing is picked after it", 1, player.queue.size)
    }

    @Test fun pictures() {
        Downloader.stub = { name, _ -> if (name == "music-watch") """{"item":{"kind":"video","source":"youtube","id":"vid","title":"One (Official Video)"},"url":"https://example.invalid/v","sound":"https://example.invalid/a","length":201,"format":"1080p"}""" else null }
        player.play(songs("One", "Two"))
        pass(20.0)
        player.setVideo(true)
        pass(1.0)
        assertTrue(player.showsVideo && !player.isLoading)
        assertEquals("1080p", player.format)
        assertEquals("the song stays what it is", "One", player.tune!!.title)
        assertTrue(decks[0].disc!!.shows)
        near(20.5, player.clock.time, 1.0)
        decks[0].listener!!.broke(decks[0], decks[0].disc!!, java.io.IOException("gone"))
        assertEquals("The video stopped working, so this is the sound.", player.notice)
        pass(1.0)
        assertTrue(!player.showsVideo && player.isPlaying)
        // No video to be had.
        Downloader.stub = { _, _ -> """{"error":"This has no video that can be played here."}""" }
        player.setVideo(true)
        pass(1.0)
        assertEquals("This has no video that can be played here.", player.notice)
        assertTrue(!player.showsVideo && player.isPlaying && decks[0].disc!!.tune.title == "One")
    }

    @Test fun rememberedForNextTime() {
        player.play(songs("One", "Two", "Three"), at = 1)
        player.nextRepeat()
        pass(30.0)
        player.pause()
        pass(2.0)
        val file = File(Paths.support, "queue.json")
        val text = file.readText()
        for (word in listOf("\"queue\":", "\"index\":1", "\"time\":", "\"repeats\":\"all\"", "\"isShuffled\":false", "\"unshuffled\":", "\"flow\":", "\"automatic\":false")) assertTrue("$word in ${text.take(300)}", word in text)
        val ids = player.queue.map { it.id }
        player.reset()
        assertTrue(player.queue.isEmpty())
        file.writeText(text)
        freshDecks()
        player.start()
        pass(0.1)
        assertEquals(ids, player.queue.map { it.id })
        assertEquals("Two", player.tune!!.title)
        assertFalse(player.isPlaying)
        near(29.7, player.clock.time)
        assertEquals(Player.Repeat.all, player.repeats)
        assertTrue("nothing is loaded before it's wanted", asked.none { it == "Two" && asked.size > 4 } && decks.all { it.log.isEmpty() })
        player.resume()
        pass(1.0)
        assertTrue("put Two at 2" in decks[0].log.joinToString())
        // Written by the iPhone.
        player.reset()
        file.writeText("""{"queue":[{"id":"6B29FC40-CA47-1067-B31D-00DD010662DA","tune":{"kind":"song","source":"youtube","id":"abc","title":"From the iPhone","duration":100},"automatic":true,"reason":"Goes with this playlist"}],"index":0,"time":12.5,"repeats":"off","isShuffled":true,"unshuffled":["6B29FC40-CA47-1067-B31D-00DD010662DA"]}""")
        player.start()
        pass(0.1)
        assertEquals("From the iPhone", player.tune!!.title)
        assertEquals(12.5, player.clock.time, 0.0)
        assertTrue(player.isShuffled && player.entry!!.automatic)
    }

    @Test fun nothingIsLeft() {
        player.play(songs("One", "Two"))
        pass(5.0)
        player.close()
        assertTrue(player.queue.isEmpty() && player.tune == null && !player.isPlaying && !player.isLoading)
        assertTrue(decks.all { it.discs.isEmpty() })
        pass(5.0)
        assertTrue(decks.all { it.discs.isEmpty() })
        player.next(); player.previous(); player.seek(3.0); player.toggle(); player.toggleShuffle(); player.clearComingUp()
        assertFalse(player.isPlaying)
        assertEquals(SoundQuality.original, SoundQuality.chosen)
    }
}

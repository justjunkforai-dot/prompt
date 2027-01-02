package com.transformer.anyformat.music

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.AppError
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.Native
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.Wished
import com.transformer.anyformat.core.readJson
import com.transformer.anyformat.core.writeJson
import com.transformer.anyformat.ui.clockText
import java.io.File
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random
import kotlin.random.nextULong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** Plays the queue: in the app, on the lock screen, and in the background. Main thread only. */
object Player {
    @Serializable data class Entry(
        val id: String = UUID.randomUUID().toString().uppercase(), val tune: Tune,
        /** Picked by the app, not by the user. */
        val automatic: Boolean = false,
        /** Why it was picked. */
        val reason: String? = null,
    )
    @Suppress("EnumEntryName") @Serializable enum class Repeat { off, all, one }
    sealed interface Sleep { data class At(val time: Long) : Sleep; data object EndOfSong : Sleep }
    /** The moving parts, kept apart so that only the scrubber is drawn again twice a second. */
    object Clock { var time by mutableDoubleStateOf(0.0); var length by mutableDoubleStateOf(0.0) }
    /** A part of a song that's played again and again. Without an end, that's still to be chosen. */
    data class Loop(val from: Double, val to: Double? = null)
    enum class From(val title: String) { internet("From the internet"), cache("From the song cache"), file("From a file on this phone") }
    /** What's playing right now, in detail. */
    data class Details(val from: From, val format: String, val kind: SoundKind?, /** In LUFS. */ val loudness: Double?, /** In bytes. */ val size: Long?)

    var queue by mutableStateOf<List<Entry>>(emptyList()); private set
    var index by mutableIntStateOf(0); private set
    /** What the user wants; while loading nothing may be heard yet. */
    var isPlaying by mutableStateOf(false); private set
    var isLoading by mutableStateOf(false); private set
    /** "Opus 160 kbps" */
    var format by mutableStateOf(""); private set
    var isLive by mutableStateOf(false); private set
    var isShuffled by mutableStateOf(false); private set
    var showsVideo by mutableStateOf(false); private set
    var sleep by mutableStateOf<Sleep?>(null); private set
    private var repeating by mutableStateOf(if ("loop" in Wished.all) Repeat.all else Repeat.off)
    var repeats: Repeat
        get() = repeating
        set(value) { repeating = value; queueChanged() }
    private var pace by mutableStateOf(1f)
    var speed: Float
        get() = pace
        set(value) { pace = value; decks.forEach { it.speed = value }; moved(); tellSystem() }
    /** The big player. */
    var isOpen by mutableStateOf(false)
    /** Something to read in passing, like a song that was skipped. */
    var notice by mutableStateOf<String?>(null)
    /** Takes back what [notice] tells about. */
    var remedy by mutableStateOf<Undo?>(null); private set
    /** Something that needs an answer. */
    var problem by mutableStateOf<Downloader.Problem?>(null)
    var loop by mutableStateOf<Loop?>(null); private set
    var details by mutableStateOf<Details?>(null); private set
    /** What the radio says it's playing. */
    var onAir by mutableStateOf<String?>(null); private set
    /** Waiting for more data to arrive. */
    private var starves by mutableStateOf(false)
    val isBuffering: Boolean get() = isLoading || isPlaying && starves
    val clock = Clock

    /** What's playing right now, for a picture (PlayerSurface or a TextureView). */
    var engine by mutableStateOf<androidx.media3.common.Player?>(null); private set

    val entry: Entry? get() = queue.getOrNull(index)
    val tune: Tune? get() = entry?.tune
    val comingUp: List<Entry> get() = queue.drop(index + 1)
    val autoplays: Boolean get() = Prefs.bool("autoplay", true)

    // MARK: What it's made of. Tests bring their own.

    internal var makeDeck: () -> Deck = ::newDeck
    internal var stage: Stage = Focus
    /** In milliseconds. It goes on while the phone sleeps. */
    internal var moment: () -> Long = SystemClock::elapsedRealtime
    internal var io: CoroutineDispatcher = Dispatchers.IO
    /** Where songs come from. */
    internal var askForSong: suspend (Tune, SoundQuality, File, Boolean, Boolean) -> Music.Ready = { tune, quality, folder, ahead, whole -> Music.prepare(tune, quality, folder, ahead, whole) }
    /** Where the songs come from that go with others. */
    internal var askWhatFits: suspend (List<Tune>) -> List<List<Tune>> = { Music.follow(it) }

    /** Two, so that songs can overlap. The one that isn't playing holds the next song, or lets the last one fade out. Made when the first song is played. */
    private var decks: List<Deck> = emptyList()
    private var side = 0
    private val deck: Deck get() { setUp(); return decks[side] }
    private val other: Deck get() { setUp(); return decks[1 - side] }

    private class Next(val entry: String, val disc: Disc, /** In the other deck, to overlap. */ val apart: Boolean)
    private class Ahead(val entry: String, val task: Deferred<Music.Ready>)
    private class Hearing(val entry: Entry, var last: Double, var seconds: Double = 0.0)

    private var disc: Disc? = null
    private var loading: Job? = null
    private var ahead: Ahead? = null
    private var upcoming: Next? = null
    /** Set while two songs overlap. */
    private var fading: Job? = null
    val isFading: Boolean get() = fading != null
    private var planning: Job? = null
    private var unshuffled: List<String> = emptyList()
    /** How often a song was fetched anew because its sound stopped. */
    private val repairs = HashMap<String, Int>()
    private var failures = 0
    private var resumeAfterCall = false
    /** When something outside the app paused the music last. */
    private var pausedOutside = -10_000L
    private var sleeping: Job? = null
    private var noticing: Job? = null
    private var saving: Job? = null
    private var ticking: Job? = null
    private var beginning: Job? = null
    private var startTime = 0.0
    private var seeking = false
    /** A finger is on the record: nothing is heard until it lets go. */
    private var isHeld = false
    internal var flow = Flow(); private set
    /** Quieter than full, so that every song sounds as loud as the others. */
    private var level = 1f; set(value) { field = value; setVolume() }
    /** The sleep timer turns this down. */
    private var dim = 1f; set(value) { field = value; setVolume() }
    /** Goes up while the song before fades out. */
    private var rise = 1f; set(value) { field = value; setVolume() }
    private var softening: Job? = null
    /** Songs that were heard since the last time something was picked. */
    private var lessons = 0
    /** How much of the current song was really heard. */
    private var hearing: Hearing? = null
    /** Whether more than a moment of the current song came out of the speaker. */
    private val hasSounded: Boolean get() = heardOnce || soundsSince?.let { abs(deck.time - it) > 0.7 } ?: false
    /** It was heard before the user jumped somewhere else in it. */
    private var heardOnce = false
    /** Where the current song was when it first really played. */
    private var soundsSince: Double? = null
    private var began = -100_000L
    private var pushes = 0
    private var pushing: Job? = null
    /** Why it stopped last, when it wasn't the user. For the tests. */
    internal var stopped = ""; private set

    private val file get() = File(Paths.support, "queue.json")

    /** Begins on the next turn of the main thread, never in the middle of what's going on. */
    private fun task(body: suspend CoroutineScope.() -> Unit): Job = App.scope.launch(Dispatchers.Main, block = body)

    // MARK: Setting up

    /** Brings back the queue from last time. Called once when the app starts. */
    fun start() {
        MusicStore.likeChanged = { tune, on ->
            if (flow.steps.any { Taste.song(it.tune) == Taste.song(tune) } || this.tune?.id == tune.id) { flow.liked(tune, on); plan() }
            tellSystem()
        }
        Beat.ask = { heard }
        Equalizer.start()
        stage.listener = outside
        beginning = task { bringBack(withContext(io) { file.readJson<Memory>() }); tellSystem() }
    }
    /** Whoever comes from outside the app, like a widget, waits until the queue from last time is back. */
    suspend fun awake() { beginning?.join() }

    /** For tests: as if the app had just been opened, without anything remembered. */
    internal fun reset() {
        close()
        saving?.cancel(); noticing?.cancel()
        decks.forEach { it.listener = null; it.release() }
        decks = emptyList(); side = 0; engine = null
        repeating = Repeat.off; isShuffled = false; pace = 1f; notice = null; remedy = null; problem = null; unshuffled = emptyList(); flow = Flow(); lessons = 0; failures = 0; stopped = ""; pausedOutside = -10_000
        repairs.clear()
    }

    private fun setUp() {
        if (decks.isNotEmpty()) return
        decks = List(2) { makeDeck().also { it.listener = ears; it.speed = pace } }
        engine = decks[side].screen
    }

    private val ears = object : Deck.Listener {
        override fun changed(deck: Deck) { if (deck === this@Player.deck) statusChanged() }
        override fun ready(deck: Deck, disc: Disc) { if (disc === this@Player.disc) settle(disc) }
        override fun ended(deck: Deck, disc: Disc) { this@Player.ended(disc) }
        override fun arrived(deck: Deck, disc: Disc) { val next = upcoming; if (next != null && next.disc === disc && deck === this@Player.deck) adopt(next) }
        override fun broke(deck: Deck, disc: Disc, error: Throwable) {
            if (disc === this@Player.disc) return this@Player.broke(error)
            // The next song will be tried again when its turn comes.
            if (upcoming?.disc === disc) dropUpcoming()
        }
        override fun sought(deck: Deck) { if (deck === this@Player.deck && seeking) { seeking = false; moved(); tellSystem() } }
    }
    private val outside = object : Stage.Listener {
        override fun interrupted() {
            // The engine often stops a moment before the news gets here.
            resumeAfterCall = isPlaying || moment() - pausedOutside < 1000
            if (isPlaying) { stopped = "interrupted"; pause() }
        }
        override fun interruptionEnded() { if (resumeAfterCall) { resumeAfterCall = false; resume() } }
        override fun lost(why: String) { if (isPlaying) stopped = why; stopForGood() }
    }

    // MARK: Starting something

    fun play(tunes: List<Tune>, at: Int = 0, shuffled: Boolean = false) {
        val playable = tunes.withIndex().filter { it.value.plays && Offline.canPlay(it.value) }
        if (playable.isEmpty()) { if (Offline.isOn && tunes.isNotEmpty()) say("None of these are on this phone, and you're offline."); return }
        var entries = playable.map { Entry(tune = it.value) }
        var first = max(0, playable.indexOfFirst { it.index >= at })
        leave(skipped = false)
        planning?.cancel()
        planning = null
        flow.begin(entries.map { it.tune })
        unshuffled = entries.map { it.id }
        if (shuffled) { entries = shuffled(entries); first = 0 }
        isShuffled = shuffled
        queue = entries
        failures = 0
        repairs.clear()
        load(first)
    }

    fun toggle() { if (isPlaying) pause() else resume() }

    fun resume() {
        if (entry == null) return
        began = moment()
        pushes = 0
        // It has to be heard again before a pause counts as somebody's wish, or a call would end the music.
        soundsSince = null
        heardOnce = false
        isPlaying = true
        isHeld = false
        if (disc == null) {
            if (loading == null || !isLoading) load(index, clock.time)
        } else if (!isLoading) sound()
        tellSystem()
    }

    fun pause() {
        if (!isPlaying) return
        isPlaying = false
        endFade()
        deck.pause()
        moved()
        tellSystem()
        saveSoon()
    }

    /** Also not when a call that's going on is over. */
    fun stopForGood() {
        resumeAfterCall = false
        pausedOutside = -10_000
        pause()
    }

    /** Lets the sound out, if somebody else isn't heard already. */
    private fun sound() {
        if (stage.take()) return deck.play()
        // It goes on by itself after a call.
        resumeAfterCall = stage.isWaiting
        isPlaying = false
        stopped = "somebody else is heard"
        if (!stage.isWaiting) say("The phone is busy with a call.")
        tellSystem()
    }

    fun next() {
        failures = 0
        val skipped = leave(skipped = true)
        // Before the next one starts: what's coming shouldn't be more of the same.
        if (skipped && flow.streak > 0) replanNow()
        val place = after(index)
        if (place != null) load(place) else if (repeats == Repeat.all && queue.isNotEmpty()) load(0) else { seek(0.0); pause(); listen() }
    }

    fun previous() {
        failures = 0
        if (clock.time > 3 || index == 0) {
            if (hearing?.let(::share)?.let { it > 0.5 } == true) { leave(skipped = false); listen() }  // once more: that's a good sign
            seek(0.0)
        } else load(index - 1)
    }

    /** Really the song before, wherever this one is. */
    fun stepBack() { failures = 0; if (index > 0) load(index - 1) else seek(0.0) }

    fun jump(entry: Entry) { val place = queue.indexOfFirst { it.id == entry.id }; if (place >= 0) { failures = 0; load(place) } }

    private fun inside(time: Double) = max(0.0, if (clock.length > 0) min(time, clock.length - 0.2) else time)

    fun seek(time: Double) {
        if (isLive) return
        val target = inside(time)
        clock.time = target
        if (disc == null) { startTime = target; return }
        // A jump isn't something that was heard.
        if (hasSounded) heardOnce = true else soundsSince = null
        seeking = true
        deck.seek(target)
        tickSoon()
    }

    /** Stops the sound under a finger without pausing, and lets it go on. Where to is up to [seek], which comes first. */
    fun hold(on: Boolean) {
        if (on == isHeld || disc == null && on) return
        isHeld = on
        if (on) { endFade(); deck.pause() } else if (isPlaying && !isLoading && disc != null) sound()
        moved()
    }

    /** Shows another time while the sound is held. */
    fun preview(time: Double) { if (isHeld && !isLive) clock.time = inside(time) }

    // MARK: Repeating a part

    /** The part between two places, in whatever order they were chosen. Null when it's too short for that. A [length] of 0 isn't known yet. */
    fun part(one: Double, two: Double, length: Double): Loop? {
        val from = max(0.0, min(one, two))
        val to = if (length > 0) min(length, max(one, two)) else max(one, two)
        return if (to - from >= 1) Loop(from, to) else null
    }
    /** The part begins where the song is now. */
    fun startLoop() {
        if (isLive || tune == null) return
        loop = Loop(max(0.0, now))
        updateEnding()
        say("The part begins at ${clockText(now)}. Now choose where it ends.")
    }
    /** And here it ends. */
    fun endLoop() {
        val start = loop?.takeIf { it.to == null } ?: return
        repeatPart(part(start.from, now, clock.length) ?: return say("That's too short. Let the song play a little longer."))
    }
    /** Plays a part again and again, until it's turned off or the song changes. */
    fun repeatPart(part: Loop) {
        if (isLive || tune == null || part.to == null) return
        loop = part
        endFade()
        updateEnding()
        if (now >= part.to) seek(part.from)
        tickSoon()
    }
    fun forgetLoop() { loop = null; updateEnding(); tickSoon() }

    // MARK: The queue

    fun playNext(tunes: List<Tune>) = insert(tunes, index + 1, "Plays next")
    /** What the user picks comes before what autoplay picked. */
    fun addToQueue(tunes: List<Tune>) = insert(tunes, tail, "Added to the queue")

    private fun insert(tunes: List<Tune>, place: Int, word: String) {
        val entries = tunes.filter { it.plays }.map { Entry(tune = it) }
        if (entries.isEmpty()) return
        if (queue.isEmpty()) return play(entries.map { it.tune })
        val at = min(place, queue.size)
        queue = queue.take(at) + entries + queue.drop(at)
        say(if (entries.size == 1) word else "$word: ${entries.size} songs")
        queueChanged()
    }

    /** Places count from the first song after the current one. */
    fun move(from: Int, to: Int) {
        val rest = comingUp.toMutableList()
        if (from !in rest.indices) return
        // What the user moves stays where it's put.
        val moved = rest.removeAt(from).copy(automatic = false)
        rest.add(to.coerceIn(0, rest.size), moved)
        queue = queue.take(index + 1) + rest
        queueChanged()
    }
    fun remove(places: Set<Int>) {
        val rest = comingUp
        // Taking out something the app picked is a no to that song.
        for (place in places) rest.getOrNull(place)?.takeIf { it.automatic }?.let { flow.heard(it.tune, worth = -0.5, chosen = false) }
        queue = queue.take(index + 1) + rest.filterIndexed { place, _ -> place !in places }
        queueChanged()
    }
    fun clearComingUp() {
        if (queue.isEmpty()) return
        queue = queue.take(index + 1)
        queueChanged()
    }

    fun toggleShuffle() {
        val entry = entry ?: return
        if (isShuffled) {
            val places = unshuffled.withIndex().associate { it.value to it.index }
            queue = queue.sortedBy { places[it.id] ?: Int.MAX_VALUE }
            index = max(0, queue.indexOfFirst { it.id == entry.id })
        } else {
            unshuffled = queue.map { it.id }
            val from = tail
            queue = listOf(entry) + shuffled(queue.take(from).filter { it.id != entry.id }) + queue.drop(from).filter { it.id != entry.id }
            index = 0
        }
        isShuffled = !isShuffled
        queueChanged()
    }

    /** Endless music in the style of one song. */
    fun startRadio(tune: Tune) {
        // What goes around never gets to new songs, and nothing would be picked.
        if (repeats != Repeat.off) repeats = Repeat.off
        val entry = entry
        if (this.tune?.id == tune.id && entry != null) {
            queue = listOf(entry)
            index = 0
            dropUpcoming()
            if (!isPlaying) resume()
        } else play(listOf(tune))
        isShuffled = false
        flow.begin(listOf(tune), radio = true)
        say("Finding similar songs…")
        plan(asked = true)
    }

    /** Plays a list in mixed order, with new songs in between that go with it. */
    fun playWithDiscoveries(tunes: List<Tune>) {
        play(tunes, shuffled = true)
        val started = queue.firstOrNull()?.id
        say("Finding songs that go with these…")
        task {
            val found = try { ForYou.fitting(tunes, Random.nextInt(100_000), (tunes.size / 3).coerceIn(5, 40)) } catch (e: CancellationException) { throw e } catch (_: Exception) { return@task }
            if (queue.firstOrNull()?.id != started || found.isEmpty()) return@task
            var place = index + 3
            val mixed = queue.toMutableList()
            for (tune in found) { if (place > mixed.size) break; mixed.add(place, Entry(tune = tune, automatic = true, reason = "Goes with this playlist")); place += 4 }
            queue = mixed
            queueChanged()
        }
    }

    /** Ends everything and forgets the queue. */
    fun close() {
        leave(skipped = false)
        pause()
        loading?.cancel(); ahead?.task?.cancel(); planning?.cancel()
        loading = null; planning = null; ahead = null; upcoming = null
        endFade()
        decks.forEach { it.clear() }
        disc = null
        loop = null; details = null; onAir = null
        Beat.play(null)
        isOpen = false; isLoading = false; showsVideo = false; isLive = false; format = ""
        queue = emptyList(); index = 0
        clock.time = 0.0; clock.length = 0.0
        sleepUntil(null)
        resumeAfterCall = false
        stage.leave()
        stage.stayAwake(false)
        tellSystem()
        saveSoon()
    }

    private fun queueChanged() {
        saveSoon()
        lookAhead()
        planIfNeeded()
        tellSystem()
    }

    /** The song after this one, if it's already known. */
    private val following: Entry? get() {
        if (repeats == Repeat.one) return null
        after(index)?.let { return queue[it] }
        return if (repeats == Repeat.all && queue.size > 1) queue.firstOrNull { Offline.canPlay(it.tune) } else null
    }
    /** Without internet, songs that aren't here are passed over. */
    private fun after(place: Int): Int? = (place + 1 until queue.size).firstOrNull { Offline.canPlay(queue[it].tune) }

    fun connectionChanged() {
        if (queue.isEmpty()) return
        lookAhead()
        planIfNeeded()
    }

    // MARK: What the app picks

    /** Where the songs start that the app picked and may still change. */
    private val tail: Int get() {
        var place = queue.size
        while (place > index + 1 && queue[place - 1].automatic) place--
        return place
    }
    private val mayPick: Boolean get() = (autoplays || flow.isRadio) && repeats == Repeat.off && !isLive && tune?.isLive == false

    /** Mixed so that artists don't come in rows. */
    private fun shuffled(entries: List<Entry>): List<Entry> = Flow.apart(entries) { Taste.artists(it.tune).firstOrNull() ?: it.tune.id }

    private fun planIfNeeded() {
        val tail = tail
        if (!mayPick || tail - index > 3) return
        val picks = queue.size - tail
        // What the user can see coming up next stays; further back, the queue learns from what was heard.
        if (picks < 8) plan(keep = picks) else if (flow.streak > 0 && lessons > 0) plan(keep = 1) else if (lessons >= 3) plan(keep = 3)
    }

    /** Picks what follows, with what's known already and then with what the sites say about the newest songs. */
    fun plan(asked: Boolean = false, keep: Int = 0) {
        val entry = entry ?: return
        if (!mayPick) return
        planning?.cancel()
        lessons = 0
        if (Offline.isOn) return planOffline(asked)
        planning = task {
            val me = currentCoroutineContext()[Job]
            try {
                val seeds = seeds(entry)
                val missing = seeds.map { it.tune }.filter { !flow.knows(it) }
                if (missing.isNotEmpty()) {
                    val lists = askWhatFits(missing)
                    ensureActive()
                    flow.learned(missing, lists)
                }
                if (fill(seeds, keep = keep) == 0 && asked) say("No similar songs were found.")
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
                // No internet: go on with what's on the phone.
                if (queue.isNotEmpty() && comingUp.isEmpty()) planOffline(asked)
            } finally { if (planning === me) planning = null }
        }
    }

    private fun planOffline(asked: Boolean) {
        val picks = Flow.offline(25, Offline.songs, queue.take(tail).map { it.tune }, ForYou.taste, ForYou.profile)
        if (picks.isNotEmpty()) replaceTail(picks, 0)
        if (asked) say(if (picks.isEmpty()) "No similar songs were found." else "You're offline, so these are from this phone.")
    }

    /** After a skip there's no time to ask anyone. */
    private fun replanNow() {
        val entry = entry ?: return
        if (mayPick && queue.size > tail) fill(seeds(entry), afterSkip = true)
    }

    private fun seeds(entry: Entry): List<Taste.Seed> {
        // Before the user's own songs run out, those at the end say where it goes.
        val tail = tail
        val from = if (tail > index + 1) queue[tail - 1] else entry
        val gone = flow.steps.lastOrNull()?.let { it.worth < 0 && Taste.song(it.tune) == Taste.song(from.tune) } ?: false
        val others = if (flow.streak >= 3 || !Flow.isKnownToOthers(from.tune)) ForYou.taste.seeds(ForYou.profile, 3, Random.nextULong()).map { it.tune } else emptyList()
        return flow.seeds(if (gone) null else from.tune, chosen = !from.automatic, fallback = others)
    }

    private fun fill(seeds: List<Taste.Seed>, keep: Int = 0, afterSkip: Boolean = false): Int {
        val tail = tail
        // The next song is loaded already. It stays, unless it's by the artist who was just skipped or nothing hits the mark.
        var kept = min(keep, queue.size - tail)
        if (kept == 0 && queue.size > tail && tail == index + 1 && (upcoming?.entry == queue[tail].id || ahead?.entry == queue[tail].id)) {
            val skipped = if (afterSkip) Taste.artists(flow.steps.lastOrNull()?.tune ?: queue[index].tune).firstOrNull() else null
            if (!afterSkip || flow.streak < 2 && Taste.artists(queue[tail].tune).firstOrNull() != skipped) kept = 1
        }
        val firm = queue.take(tail + kept).map { it.tune }
        val picks = flow.pick(25 - kept, seeds, firm.takeLast(400), ForYou.taste, ForYou.profile, Flow.Mood.chosen)
        if (picks.isNotEmpty()) replaceTail(picks, kept)
        return picks.size
    }

    private fun replaceTail(picks: List<Flow.Pick>, kept: Int) {
        queue = queue.take(tail + kept) + picks.map { Entry(tune = it.tune, automatic = true, reason = it.reason.ifEmpty { null }) }
        saveSoon()
        lookAhead()
        tellSystem()
    }

    // MARK: Learning from what happens

    private fun share(heard: Hearing): Double {
        val length = if (clock.length > 0) clock.length else heard.entry.tune.duration ?: 0.0
        return if (length > 0) min(1.0, heard.seconds / length) else 0.0
    }
    private fun listen() { hearing = entry?.let { Hearing(it, clock.time) } }

    /** The current song is over, one way or another. Says whether that was a skip. */
    private fun leave(skipped: Boolean): Boolean {
        val heard = hearing ?: return false
        hearing = null
        // Under two seconds is looking for a song, not listening to one.
        if (heard.entry.tune.isLive || heard.seconds < 2 && !skipped) return false
        val part = share(heard)
        val listen = Taste.Listen(heard.entry.tune, System.currentTimeMillis(), part, skipped && part < 0.8, heard.entry.automatic)
        ForYou.heard(listen)
        lessons++
        flow.heard(listen.tune, worth = if (MusicStore.likes(listen.tune) && !listen.skipped) 1.6 else Taste.worth(listen), chosen = !listen.automatic)
        return listen.skipped
    }

    /** The user steers, or blocked something: pick again. */
    fun pickAgain() { if (queue.size > tail || flow.isRadio) plan() }
    fun dropPicks() {
        if (index !in queue.indices || flow.isRadio) return
        planning?.cancel()
        planning = null
        queue = queue.take(tail)
        queueChanged()
    }
    fun dropBlocked() {
        if (index !in queue.indices) return
        val place = tail
        queue = queue.filterIndexed { n, one -> n < place || !ForYou.taste.isBlocked(one.tune) }
        queueChanged()
    }

    // MARK: Loading

    private fun load(place: Int, at: Double = 0.0, whole: Boolean = false, anew: Boolean = false) {
        val entry = queue.getOrNull(place) ?: return
        val tune = entry.tune
        loading?.cancel()
        if (entry.id != hearing?.entry?.id) leave(skipped = false)
        if (queue.getOrNull(index)?.id != entry.id) loop = null
        index = place
        // Straight from the prepared one when it's the next in line.
        val next = upcoming
        if (!whole && !anew && at == 0.0 && !showsVideo && next != null && next.entry == entry.id) {
            isPlaying = true
            if (next.apart) return blend(next, 0.0)
            deck.step()
            return adopt(next)
        }
        dropUpcoming(except = entry.id)
        endFade()
        disc = null  // first, or the pause would look like somebody's wish
        deck.pause()
        deck.clear()
        isHeld = false
        Beat.play(null)
        isLoading = true
        isPlaying = true
        isLive = tune.isLive
        onAir = null
        if (!whole) { format = ""; details = null }
        startTime = at
        clock.time = at
        clock.length = tune.duration ?: 0.0
        stage.stayAwake(true)
        tellSystem()
        saveSoon()
        loading = task {
            try {
                if (showsVideo) {
                    try { return@task loadVideo(entry) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                        showsVideo = false
                        say(e.message ?: "The video couldn't be played.")
                    }
                }
                val mine = ahead?.takeIf { !whole && !anew && it.entry == entry.id }
                val ready = if (mine != null) {
                    // Whoever changes what comes next may stop this. Then it's fetched anew, or it would be waited for forever.
                    try { mine.task.await() } catch (_: CancellationException) { ensureActive(); prepare(tune, ahead = false) }
                } else prepare(tune, ahead = false, whole = whole, anew = anew)
                ensureActive()
                install(disc(ready, tune), entry)
            } catch (e: CancellationException) { throw e  // another song took over; it looks after the rest
            } catch (e: Exception) { gaveUp(e) }
        }
    }

    private fun install(new: Disc, entry: Entry) {
        deck.put(new, startTime)
        startTime = 0.0
        begin(new, entry)
        if (isPlaying) sound()
    }

    /** The next song, which was waiting in the engine already, has started. */
    private fun adopt(next: Next) {
        val place = queue.indexOfFirst { it.id == next.entry }
        if (place < 0) return
        upcoming = null
        ahead = null
        if (next.entry != hearing?.entry?.id) leave(skipped = false)
        index = place
        clock.time = 0.0
        isHeld = false
        loop = null
        onAir = null
        begin(next.disc, queue[place])
        if (isPlaying) sound()
    }

    private fun begin(new: Disc, entry: Entry) {
        val ready = new.ready
        disc = new
        loading = null
        isLoading = false
        isLive = ready.live == true
        format = ready.format ?: ""
        softening?.cancel()
        level = level(ready.loudness)
        // What the site knows is better than what the list said; an imported name becomes the real song.
        val place = queue.indexOfFirst { it.id == entry.id }
        if (place >= 0 && queue[place].tune != ready.item && entry.tune.source != "file") {
            MusicStore.found(ready.item, entry.tune)
            queue = queue.toMutableList().also { it[place] = it[place].copy(tune = ready.item.copy(number = ready.item.number ?: entry.tune.number)) }
        }
        if (hearing?.entry?.id != entry.id) listen()
        Beat.play(if (showsVideo || isLive) null else fileOf(new) ?: ownFile)
        moved()
        soundsSince = null
        heardOnce = false
        began = moment()
        pushes = 0
        pushing?.cancel()
        pushing = null
        val known = ready.length ?: 0.0
        clock.length = if (isLive) 0.0 else if (known > 0) known else tune?.duration ?: 0.0
        if (new.isReady) settle(new)
        updateEnding()
        stage.stayAwake(false)
        look()
        tune?.let { if (clock.time < 1) MusicStore.played(it) }  // not when it only came back after a hiccup
        tellSystem()
        saveSoon()
        planIfNeeded()
        // The song that plays gets the connection to itself first.
        task { delay(2500); if (new === disc) lookAhead() }
    }

    /** Now the engine knows how long it is. */
    private fun settle(new: Disc) {
        failures = 0
        if (isPlaying && !isHeld && deck.disc === new && deck.status == Deck.Status.paused) push(new)
        val measured = new.length ?: return
        val known = new.ready.length ?: 0.0
        // Some files from YouTube claim to be twice as long, with silence at the end.
        if (known > 1 && measured > known * 1.5) new.cut = known else if (!isLive) clock.length = measured
        tellSystem()
    }

    /** What's on its way from the internet is kept, and then it's a file like any other. */
    private fun disc(ready: Music.Ready, tune: Tune): Disc {
        val address = ready.url
        if (address == null || ready.file != null || ready.live == true || ready.sound != null || isList(address)) return Disc(ready, tune)
        val quality = SoundQuality.chosen
        val asked = if (tune.source == "match") ready.item else tune
        val folder = SongCache.folder(asked, quality)
        val stream = Stream.of(address, ready.headers, folder) { withContext(Dispatchers.Main) { Music.stopped += asked.id; askForSong(asked, quality, folder, true, false).also { SongCache.remember(it, asked, quality) } } }
        val disc = Disc(ready, tune, stream)
        stream.whenWhole = { file -> task { arrivedWhole(disc, file, asked, quality) } }
        return disc
    }
    private fun isList(address: String) = address.substringBefore('?').let { ".m3u8" in it || it.endsWith(".mpd") || "/hls_" in it || "/manifest/" in it }

    /** A song that came from an address is on the phone now, from beginning to end. */
    private suspend fun arrivedWhole(new: Disc, file: File, tune: Tune, quality: SoundQuality) {
        val playing = listOfNotNull(tune, this.tune)
        val loudness = withContext(io) {
            val loudness = new.ready.loudness ?: if (Prefs.bool("even-loudness")) runCatching { Native.loudness(file.path) }.getOrNull() else null
            SongCache.remember(new.ready.copy(url = null, headers = null, file = file.path, loudness = loudness), tune, quality)
            SongCache.prune(playing.map { SongCache.folder(it, quality) })
            loudness
        }
        new.loudness = loudness
        Offline.look()
        if (upcoming?.disc === new) Beat.prepare(file.path)
        if (disc !== new) return
        if (Beat.isDeaf && !showsVideo) Beat.play(file.path)
        look()
        // Slowly, so that nobody notices.
        val to = level(loudness)
        if (to == level) return
        softening?.cancel()
        softening = task { val from = level; for (step in 1..50) { level = from + (to - from) * step / 50; delay(60) } }
    }

    /** Loud songs are turned down to what streaming services play at. Quiet ones stay: more would distort them. */
    internal fun level(loudness: Double?): Float = if (!Prefs.bool("even-loudness") || loudness == null || loudness <= -70) 1f else min(1.0, 10.0.pow((-14 - loudness) / 20)).toFloat()

    private suspend fun prepare(tune: Tune, ahead: Boolean, whole: Boolean = false, anew: Boolean = false): Music.Ready {
        val ready = fetch(tune, ahead, whole, anew)
        val file = ready.file
        if (!Prefs.bool("even-loudness") || ready.loudness != null || ready.live == true || file == null) return ready
        return withContext(io) {
            ready.copy(loudness = Native.loudness(file)).also { if (tune.source != "file" && MusicStore.file(tune) == null) SongCache.remember(it, tune, SoundQuality.chosen) }
        }
    }

    private suspend fun fetch(tune: Tune, ahead: Boolean, whole: Boolean, anew: Boolean): Music.Ready {
        val saved = MusicStore.file(tune)
        if (saved != null) return own(saved.file, tune, saved.format)
        tune.file?.let { file ->
            if (!withContext(io) { file.isFile }) throw AppError("“${tune.title}” isn't on this phone any more.")
            return own(file, tune, null)
        }
        if (Offline.isOn) return withContext(io) { SoundQuality.entries.firstNotNullOfOrNull { quality -> SongCache.find(tune, quality)?.takeIf { it.file != null } } } ?: throw AppError("“${tune.title}” isn't on this phone, and you're offline.")
        val quality = SoundQuality.chosen
        if (!anew) withContext(io) { SongCache.find(tune, quality) }?.let { if (it.file != null || !whole) return it }
        val asked = askForSong(tune, quality, SongCache.folder(tune, quality), ahead, whole)
        val playing = listOfNotNull(tune, this.tune)
        return withContext(io) {
            SongCache.claim(asked, tune, quality).also { ready ->
                SongCache.remember(ready, tune, quality)
                if (ready.file != null) SongCache.prune(playing.map { SongCache.folder(it, quality) })
            }
        }
    }

    /** One of the user's own files. Kinds that Android doesn't play get a wrapper it does. */
    private suspend fun own(file: File, tune: Tune, format: String?): Music.Ready = withContext(io) {
        val info = Native.probe(file.path)
        val codec = info?.audioCodec ?: ""
        val name = when (codec) { "aac" -> "AAC"; "opus" -> "Opus"; "vorbis" -> "Vorbis"; else -> if (codec.startsWith("pcm")) "WAV" else codec.uppercase() }
        val ready = Music.Ready(tune, file = file.path, format = format ?: name, length = info?.duration)
        val ext = file.extension.lowercase()
        if (ext in KINDS && codec in CODECS || codec.startsWith("pcm") && ext == "wav") return@withContext ready
        val folder = SongCache.folder("${file.name} ${file.lastModified()}")
        val made = folder.listFiles { one -> one.name.startsWith("local.") }?.firstOrNull() ?: Music.local(file, codec, folder)
        ready.copy(file = made.path)
    }
    /** What Android's own machines play, and in what it may come. */
    private val KINDS = setOf("mp3", "m4a", "m4b", "aac", "mp4", "m4v", "mov", "flac", "ogg", "oga", "opus", "webm", "weba", "mka", "mkv", "3gp", "amr")
    private val CODECS = setOf("mp3", "aac", "flac", "opus", "vorbis", "amr_nb", "amr_wb")

    // MARK: The next song

    private fun dropUpcoming(except: String? = null) {
        upcoming?.let { (if (it.apart) other else deck).drop(it.disc) }
        upcoming = null
        ahead?.let { if (it.entry != except) { it.task.cancel(); ahead = null } }
        updateEnding()
    }

    /** Gets the next song ready and hands it to the engine, so that it follows without a gap. */
    private fun lookAhead() {
        // The song that's loading may be the one that was being got ready. When it plays, this is asked again.
        if (isLoading) return
        val next = following
        if (next != null && upcoming?.entry == next.id) return updateEnding()
        dropUpcoming(except = next?.id)
        if (next == null || ahead != null || disc == null || showsVideo || isLive || next.tune.isLive) return
        val fetching = App.scope.async(Dispatchers.Main) { prepare(next.tune, ahead = true) }
        ahead = Ahead(next.id, fetching)
        task {
            // When it doesn't work, it's tried again when its turn comes.
            val ready = try { fetching.await() } catch (_: CancellationException) { null } catch (_: Exception) { null } ?: run { if (ahead?.entry == next.id && ahead?.task === fetching) ahead = null; return@task }
            fading?.join()  // the second deck is busy until then
            if (ahead?.entry != next.id || following?.id != next.id || upcoming != null || disc == null || isLoading || showsVideo) return@task
            val new = disc(ready, next.tune)
            val apart = overlaps(next.tune)
            if (apart) { other.clear(); other.put(new) } else deck.line(new)
            upcoming = Next(next.id, new, apart)
            fileOf(new)?.let(Beat::prepare)
            updateEnding()
            tickSoon()
        }
    }

    private fun updateEnding() { if (decks.isNotEmpty()) deck.advances = upcoming?.apart == false && repeats != Repeat.one && sleep != Sleep.EndOfSong && loop?.to == null }

    // MARK: Crossfade

    /** In seconds. */
    val crossfade: Double get() = Prefs.double("crossfade")

    /** Albums that are played in order stay the way they were made. */
    private fun overlaps(next: Tune): Boolean {
        val tune = tune ?: return false
        return crossfade > 0 && (isShuffled || next.album == null || next.album != tune.album || next.artist != tune.artist)
    }
    private val fade: Double get() = min(crossfade, clock.length / 4)

    fun crossfadeChanged() { dropUpcoming(); lookAhead() }

    /** The next song starts in the second deck, while this one goes on for a moment and gets quieter. */
    private fun blend(next: Next, seconds: Double) {
        endFade()
        val old = deck
        val from = old.volume
        rise = if (seconds > 0) 0f else 1f
        side = 1 - side
        engine = deck.screen
        setVolume()
        adopt(next)
        old.advances = false
        if (seconds <= 0) { old.pause(); old.clear(); return }
        fading = task {
            val start = moment()
            while (isActive) {
                val part = min(1.0, (moment() - start) / 1000.0 / seconds)
                // Together they stay as loud as one song.
                rise = sin(part * PI / 2).toFloat()
                old.volume = from * cos(part * PI / 2).toFloat()
                if (part >= 1) break
                delay(40)
            }
            endFade()
        }
    }

    private fun endFade() {
        val running = fading ?: return
        fading = null
        running.cancel()
        other.pause()
        other.clear()
        rise = 1f
    }

    private fun setVolume() { decks.getOrNull(side)?.volume = level * dim * rise }

    private fun ended(old: Disc) {
        if (old !== disc) return
        val part = loop
        if (part?.to != null) { seek(part.from); if (isPlaying) sound(); return }
        leave(skipped = false)
        if (sleep == Sleep.EndOfSong) {
            sleepUntil(null)
            pause()
            val place = following?.let { next -> queue.indexOfFirst { it.id == next.id } } ?: -1
            if (place >= 0) rest(place) else seek(0.0)
            return
        }
        // All songs again is the same as this one again when there's only one.
        if (repeats == Repeat.one || repeats == Repeat.all && queue.size == 1) {
            seek(0.0)
            listen()
            sound()
            tune?.let(MusicStore::played)
            return
        }
        val next = following
        val place = if (next == null) -1 else queue.indexOfFirst { it.id == next.id }
        if (next == null || place < 0) {
            pause()
            seek(0.0)
            return
        }
        // The engine goes on by itself. Just in case it doesn't:
        if (upcoming?.entry == next.id && upcoming?.apart == false) task { delay(700); if (old === disc) load(place) } else load(place)
    }

    /** Waits at a song without playing it. */
    private fun rest(place: Int) {
        dropUpcoming()
        deck.clear()
        disc = null
        loop = null; details = null
        Beat.play(null)
        index = place
        clock.time = 0.0
        clock.length = tune?.duration ?: 0.0
        format = ""
        tellSystem()
        saveSoon()
    }

    // MARK: When it doesn't work

    /** Gets the current song anew. What was paused stays paused. */
    private fun reload(at: Double, whole: Boolean = false, anew: Boolean = false) {
        val wasPlaying = isPlaying
        load(index, at, whole, anew)
        if (!wasPlaying) { isPlaying = false; tellSystem() }
    }

    private fun broke(error: Throwable) {
        val entry = entry ?: return
        val old = disc ?: return
        val time = if (deck.disc === old) max(clock.time, deck.time) else clock.time
        if (showsVideo) {
            showsVideo = false
            say("The video stopped working, so this is the sound.")
            return reload(time)
        }
        // Addresses run out: a new one may do, and what's here already isn't fetched again. Some sites cut streams off: having it whole gets around that.
        val tries = repairs[entry.id] ?: 0
        val most = if (entry.tune.file != null || MusicStore.file(entry.tune) != null) 1 else 2
        if (!isLive && tries < most) {
            repairs[entry.id] = tries + 1
            val whole = tries > 0
            if (old.ready.file == null) Music.stopped += entry.tune.id
            // A file that can't be played is no use, and neither is half of one.
            if (whole || old.ready.file != null) SongCache.forget(entry.tune, SoundQuality.chosen)
            return reload(time, whole = whole, anew = true)
        }
        gaveUp(error)
    }

    private fun gaveUp(error: Throwable) {
        isLoading = false
        loading = null
        disc = null
        Beat.play(null)
        // The next song leaves the engine too, but what was fetched of it is still good.
        dropUpcoming(except = following?.id)
        deck.clear()
        stage.stayAwake(false)
        failures++
        val trouble = error as? Downloader.Problem ?: Downloader.Problem(error.message ?: "The sound stopped coming.")
        val place = after(index)
        if (isPlaying && !trouble.browser && failures < 3 && place != null) {
            say("“${tune?.title ?: "This song"}” couldn't be played, so it was skipped.")
            return load(place)
        }
        pause()
        problem = trouble
        tellSystem()
    }

    /** With [undo] it stays longer, and there's a button that takes it back. */
    fun say(text: String, undo: Undo? = null) {
        notice = text
        remedy = undo
        noticing?.cancel()
        noticing = task { delay(if (undo == null) 3500 else 7000); hush() }
    }
    fun takeBack() { val undo = remedy ?: return; hush(); undo.act() }
    private fun hush() { noticing?.cancel(); notice = null; remedy = null }

    // MARK: Video

    fun setVideo(on: Boolean) {
        if (on == showsVideo || tune == null) return
        dropUpcoming()
        showsVideo = on
        reload(clock.time)
    }

    private suspend fun loadVideo(entry: Entry) {
        val file = entry.tune.file
        val ready = if (file != null) Music.Ready(entry.tune, file = file.path) else Music.watch(entry.tune, SoundQuality.chosen == SoundQuality.small)
        currentCoroutineContext().ensureActive()
        // The song stays what it is; only the picture comes from the video.
        install(Disc(ready.copy(item = if (entry.tune.source == "match") ready.item else entry.tune), entry.tune, shows = true), entry)
    }

    // MARK: Sleep timer

    fun sleepUntil(new: Sleep?) {
        sleep = new
        sleeping?.cancel()
        sleeping = null
        dim = 1f
        updateEnding()
        if (new !is Sleep.At) return
        sleeping = task {
            // In short naps: the phone's own clock can be changed, and it stands still while the phone sleeps.
            while (true) { val left = new.time - System.currentTimeMillis() - 8000; if (left <= 0) break; delay(min(left, 30_000)) }
            for (step in 0 until 40) { dim = 1 - step / 40f; delay(200) }
            sleeping = null
            stopForGood()
            sleepUntil(null)
        }
    }

    // MARK: What the engine reports

    /** Looks where the song is, twice a second and when something is due. Only while it plays, so that a silent phone can rest. */
    private fun tickSoon() {
        ticking?.cancel()
        ticking = null
        if (!isPlaying || isLoading || disc == null || deck.status == Deck.Status.paused) return
        ticking = task { while (true) { delay(due()); tick(deck.time) } }
    }
    private fun due(): Long {
        val rate = max(0.1, speed.toDouble())
        val time = deck.time
        var wait = 0.5
        if (upcoming?.apart == true && fading == null && clock.length > 0) ((clock.length - time) / rate - fade).let { if (it > 0) wait = min(wait, it) }
        loop?.to?.let { if (it > time) wait = min(wait, (it - time) / rate) }
        return max(15, (wait * 1000).toLong())
    }

    private fun tick(time: Double) {
        if (seeking || isHeld || isLoading || disc == null || deck.disc !== disc) return
        clock.time = if (clock.length > 0) min(time, clock.length) else time
        if (deck.status == Deck.Status.playing && soundsSince == null) soundsSince = time
        // A song that came from an address may have been saved to the phone since it started.
        if (Beat.isDeaf && !isLive && !showsVideo && (time * 2).toInt() % 20 == 7) ownFile?.let(Beat::play)
        moved()
        // Only what's really played counts, not what's jumped over.
        hearing?.let { val step = time - it.last; if (step > 0 && step < 3) it.seconds += step; it.last = time }
        val part = loop
        if (part?.to != null) { if (time >= part.to - 0.02) seek(part.from); return }
        // Time for the next one, unless the song is so short that there'd be little left of it.
        val next = upcoming ?: return
        if (!next.apart || !isPlaying || fading != null || sleep == Sleep.EndOfSong || following?.id != next.entry || !next.disc.isReady || clock.length <= 0) return
        val left = (clock.length - time) / max(speed, 0.1f)
        if (left > 0.2 && left <= fade + 0.02) blend(next, min(fade, left))
    }

    private fun statusChanged() {
        val status = deck.status
        val disc = disc
        starves = status == Deck.Status.waiting
        if (status == Deck.Status.paused && isPlaying && !isHeld && !isLoading && disc != null && disc.isReady && deck.disc === disc && deck.time < clock.length - 1.5) {
            // Paused from outside. But nobody pauses what they've hardly heard yet: then it only didn't start.
            if (hasSounded || pushes >= 4) { isPlaying = false; stopped = "from outside"; pausedOutside = moment() } else push(disc)
        }
        if (status == Deck.Status.playing) {
            if (soundsSince == null && !seeking) soundsSince = deck.time
            if (!isPlaying) isPlaying = true
        }
        if (status == Deck.Status.paused) { ticking?.cancel(); ticking = null } else if (ticking?.isActive != true) tickSoon()
        if (isLive) onAir = deck.screen?.mediaMetadata?.title?.toString()?.takeIf { it.isNotBlank() }
        look()
        moved()
        tellSystem()
    }

    /** The system can be too busy to start a song, for example right after a call. It's asked again before giving up. */
    private fun push(new: Disc) {
        if (pushing != null) return
        // The app may have slept since. Music that starts long after it was asked for only scares people.
        if (moment() - began >= 30_000) return giveIn()
        pushes++
        pushing = task {
            val me = currentCoroutineContext()[Job]
            try {
                for (wait in longArrayOf(150, 400, 900, 1600)) {
                    delay(wait)
                    if (!isPlaying || isHeld || isLoading || new !== disc || deck.disc !== new || deck.status != Deck.Status.paused) return@task
                    if (moment() - began >= 30_000) return@task giveIn()
                    sound()
                }
                delay(500)
                if (isPlaying && !isHeld && new === disc && deck.status == Deck.Status.paused) giveIn()
            } finally { if (pushing === me) pushing = null }
        }
    }
    private fun giveIn() {
        isPlaying = false
        stopped = "it wouldn't start"
        tellSystem()
    }

    private fun fileOf(disc: Disc): String? = disc.ready.file ?: disc.stream?.file?.path

    /** The current song as a file, if there is one apart from what the engine plays. */
    private val ownFile: String? get() {
        val tune = tune ?: return null
        return MusicStore.file(tune)?.file?.path ?: tune.file?.path ?: SongCache.find(tune, SoundQuality.chosen)?.file
    }

    private fun look() {
        val disc = disc ?: run { details = null; return }
        val file = fileOf(disc)
        val size = file?.let { File(it).length() } ?: disc.stream?.total?.takeIf { it > 0 }
        var kind = decks.getOrNull(side)?.takeIf { it.disc === disc }?.kind
        if (kind != null && kind.bitrate == 0 && size != null && clock.length > 0 && !disc.shows) kind = kind.copy(bitrate = (size * 8 / clock.length / 1000).toInt())
        val from = if (disc.ready.file == null) From.internet else if (disc.ready.file.startsWith(SongCache.home.path) && disc.tune.source != "file" && MusicStore.file(disc.tune) == null) From.cache else From.file
        details = Details(from, format, kind, disc.loudness ?: disc.ready.loudness, size)
    }

    /** Which second comes out of the speaker, and how fast it goes on. Nothing while that isn't known. */
    private val heard: Beat.Pace? get() {
        if (!isPlaying || isLoading || isHeld || disc == null || decks.isEmpty() || deck.disc !== disc) return SILENCE
        if (seeking) return null
        return if (deck.status == Deck.Status.playing) Beat.Pace(deck.time, speed.toDouble()) else SILENCE
    }
    private val SILENCE = Beat.Pace(0.0, 0.0)

    /** To the split second, for lyrics. */
    val now: Double get() = if (disc == null || isLoading || seeking || isHeld) clock.time else deck.time
    /** How much of the song is here already, from 0 to 1. */
    val loaded: Float get() = disc?.let { if (it.ready.file != null) 1f else it.stream?.share } ?: 0f

    /** The sound started, stopped, jumped, or got a new speed. What moves with it, and what's felt, has to know. */
    private fun moved() { Beat.check(); MusicHaptics.refresh() }

    // MARK: Remembering

    fun nextRepeat() { repeats = when (repeats) { Repeat.off -> Repeat.all; Repeat.all -> Repeat.one; Repeat.one -> Repeat.off } }

    /** The lock screen, headphones, cars and widgets. */
    internal fun tellSystem() {
        WidgetFeed.soon()
        PlayerService.tell()
    }

    @Serializable private class Memory(val queue: List<Entry>, val index: Int, val time: Double, val repeats: Repeat = Repeat.off, val isShuffled: Boolean = false, val unshuffled: List<String> = emptyList(), val flow: Flow? = null)

    private fun saveSoon() {
        saving?.cancel()
        // When there's no room for it, the music goes on all the same.
        saving = task { delay(800); val memory = memory(); withContext(io) { runCatching { file.writeJson(memory) } } }
    }
    /** Right now, when the app may be gone in a moment. */
    fun save() {
        // In the very first moment what was there the last time hasn't been read yet, and nothing would be written over it.
        if (queue.isEmpty() && beginning?.isActive == true) return
        saving?.cancel(); runCatching { file.writeJson(memory()) }
    }

    /** A long queue is cut around where it plays. */
    private fun memory(): Memory { val start = max(0, index - 50); return Memory(queue.drop(start).take(400), index - start, if (isLive) 0.0 else now, repeats, isShuffled, unshuffled, flow.copy()) }

    private fun bringBack(memory: Memory?) {
        // Something was started in the meantime.
        if (queue.isNotEmpty() || memory == null || memory.index !in memory.queue.indices) return
        queue = memory.queue
        index = memory.index
        repeating = memory.repeats
        isShuffled = memory.isShuffled
        unshuffled = memory.unshuffled
        flow = memory.flow ?: Flow()
        clock.time = memory.time
        clock.length = tune?.duration ?: 0.0
        isLive = tune?.isLive ?: false
    }
}

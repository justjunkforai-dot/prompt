package com.transformer.anyformat.music

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import com.transformer.anyformat.core.App
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Tells the widgets and tiles what's going on, and does what their buttons say. Costs nothing while there aren't any. Main thread only. */
object WidgetFeed {
    var board = Board(); private set
    private var waiting: Job? = null
    private var sorting: Job? = null
    private var ticking: Job? = null
    private var isStarted = false
    /** Mixes and new songs change rarely and take longer to put together than the song that's playing. */
    private class Shelves(val mixes: List<Mix>, val fresh: List<Tune>, val unseen: Int, val ready: Set<Quick>)
    private var shelves: Shelves? = null
    private class Picture(val image: Bitmap, val tint: Int)
    private val pictures = object : LinkedHashMap<String, Picture>(32, 0.75f, true) { override fun removeEldestEntry(eldest: Map.Entry<String, Picture>?) = size > 48 }
    private val fetching = HashMap<String, Long>()

    /** For tests, which have no covers and no home screen. */
    internal var draw: suspend (Tune, Int) -> Bitmap? = { tune, size -> CoverProvider.picture(tune, size) }
    internal var tell: suspend (Board, Set<Widgets.Kind>) -> Unit = { board, kinds -> Widgets.show(board, kinds) }
    internal var move: suspend (Board) -> Unit = { Widgets.move(it) }

    fun start() {
        if (isStarted || !App.hasPhone) return
        isStarted = true
        // While no screen is open nobody else passes changes on.
        val changes = Channel<Unit>(Channel.CONFLATED)
        Snapshot.registerGlobalWriteObserver { changes.trySend(Unit) }
        App.scope.launch { for (change in changes) Snapshot.sendApplyNotifications() }
        App.scope.launch { snapshotFlow { listOf(MusicStore.all, ForYou.page, Fresh.memory, Offline.cached) }.drop(1).collect { sortSoon() } }
        App.scope.launch { snapshotFlow { MusicHaptics.isOn }.drop(1).collect { soon() } }
        // Android may have ended the app in the middle of a song. Then they still show it as playing.
        App.scope.launch { delay(3000); if (Widgets.areThere) { Player.awake(); publish(Widgets.Kind.entries.toSet()); Tiles.refresh() } }
    }

    /** Several things change at once when a song ends. The widgets hear of it once. */
    fun soon() {
        if (!App.hasPhone || waiting != null || !Widgets.areThere) return
        waiting = App.scope.launch { delay(300); waiting = null; publish() }
    }
    /** Not while the next song is sliding in: that has to stay smooth. */
    private fun sortSoon() {
        if (sorting != null || !Widgets.areThere) return
        sorting = App.scope.launch { delay(2500); sorting = null; sort(); publish() }
    }
    private fun sort() {
        shelves = Shelves(ForYou.cards.filter { it.tunes.isNotEmpty() }.take(6), Fresh.mix?.tunes.orEmpty().take(8), Fresh.memory.unseen,
            Quick.entries.filterTo(HashSet()) { it.choice?.tunes?.isNotEmpty() == true })
    }

    /** [anew]: also what hasn't changed, for widgets that have just been put somewhere. */
    suspend fun publish(anew: Set<Widgets.Kind> = emptySet()) {
        waiting?.cancel(); waiting = null
        if (shelves == null || anew.isNotEmpty()) sort()
        val old = board
        val new = make()
        val kinds = HashSet(anew)
        if (!new.saysTheSameAs(old)) {
            val buttons = new.ready != old.ready
            if (new.now != old.now || new.next != old.next || buttons) { kinds += Widgets.Kind.now; kinds += Widgets.Kind.vinyl; kinds += Widgets.Kind.play }
            if (new.mixes != old.mixes) kinds += Widgets.Kind.mixes
            if (new.fresh != old.fresh || new.unseen != old.unseen) kinds += Widgets.Kind.fresh
            if (buttons) { kinds += Widgets.Kind.quick; kinds += Widgets.Kind.one }
            board = new
            if (new.now?.isPlaying != old.now?.isPlaying || new.now?.song?.id != old.now?.song?.id || new.haptics != old.haptics) Tiles.refresh()
        }
        if (kinds.isNotEmpty()) tell(board, kinds)
        tick()
    }

    /** The time counts by itself, but the line has to be pushed on. Only while somebody can see it. */
    private fun tick() {
        val now = board.now
        if (now?.isMoving != true || now.length <= 0 || !Widgets.showProgress) { ticking?.cancel(); ticking = null; return }
        if (ticking?.isActive == true) return
        ticking = App.scope.launch {
            while (Widgets.showProgress) {
                delay((board.now?.length ?: 200.0).let { (it * 1000 / 30).toLong().coerceIn(4000, 20_000) })
                if (!App.context.getSystemService(PowerManager::class.java).isInteractive) continue
                val new = board.now?.let { board.copy(now = it.copy(time = Player.now)) } ?: break
                if (new.now?.isMoving != true) break
                move(new)
            }
        }
    }

    // MARK: What's on the board

    private fun make(): Board {
        val now = Player.tune?.let { tune ->
            val length = if (Player.isLive) 0.0 else Player.clock.length.takeIf { it > 0 } ?: tune.duration ?: 0.0
            val time = Player.now
            val speed = Player.speed
            Board.Now(song(tune, LARGE), Player.isPlaying, Player.isPlaying && !Player.isBuffering, MusicStore.likes(tune), time, length, speed,
                SystemClock.elapsedRealtime() - (time * 1000 / speed).toLong())
        }
        // The next one's cover should be here before the song is.
        if (now != null && Widgets.showProgress) Player.comingUp.firstOrNull()?.let { song(it.tune, LARGE) }
        val shelves = shelves
        return Board(now, Player.comingUp.take(6).map { song(it.tune, SMALL, it.id) },
            shelves?.mixes.orEmpty().map { mix -> Board.Mix(mix.id, mix.title, mix.tunes.distinctBy { it.album ?: it.id }.take(3).map { song(it, SMALL * 2) }, !mix.isReleases) },
            shelves?.fresh.orEmpty().mapIndexed { n, tune -> song(tune, if (n == 0) LARGE else SMALL) }, shelves?.unseen ?: 0, shelves?.ready.orEmpty(), MusicHaptics.isOn)
    }

    /** With its cover when that's here already. If not, it's fetched and everything is said again. */
    private fun song(tune: Tune, side: Int, id: String = tune.id): Board.Song {
        val key = "${tune.art ?: tune.id} $side"
        if (pictures[key] == null) fetch(tune, side, key)
        // The small one is often here already, from the list of what comes next. Better than none until the other comes.
        val picture = pictures[key] ?: pictures["${tune.art ?: tune.id} $SMALL"]
        return Board.Song(id, tune.title, tune.artist ?: "", picture?.image, picture?.tint ?: Board.TINT)
    }
    private fun fetch(tune: Tune, side: Int, key: String) {
        val now = SystemClock.elapsedRealtime()
        // No picture, or no internet: not asked for again right away.
        if (fetching[key]?.let { now - it < 120_000 } == true) return
        if (fetching.size > 200) fetching.clear()
        fetching[key] = now
        App.scope.launch {
            val picture = try {
                draw(tune, side)?.let { image -> withContext(Dispatchers.Default) { square(image, side).let { Picture(it, tint(it)) } } }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: return@launch
            pictures[key] = picture
            fetching -= key
            soon()
        }
    }
    private fun square(image: Bitmap, side: Int): Bitmap {
        val from = min(image.width, image.height)
        val to = min(side, from)
        return Bitmap.createBitmap(to, to, Bitmap.Config.ARGB_8888).apply {
            Canvas(this).drawBitmap(image, Rect((image.width - from) / 2, (image.height - from) / 2, (image.width + from) / 2, (image.height + from) / 2), Rect(0, 0, to, to),
                Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        }
    }
    /** The colour it has when you squint. A little stronger than the average, which is always muddy, and dark enough for white letters. */
    internal fun tint(image: Bitmap): Int {
        val small = Bitmap.createScaledBitmap(image, 16, 16, true)
        val dots = IntArray(256).also { small.getPixels(it, 0, 16, 0, 0, 16, 16) }
        val look = FloatArray(3)
        Color.colorToHSV(Color.rgb(dots.sumOf(Color::red) / 256, dots.sumOf(Color::green) / 256, dots.sumOf(Color::blue) / 256), look)
        return Color.HSVToColor(floatArrayOf(look[0], min(1f, look[1] * 1.4f), look[2].coerceIn(0.30f, 0.62f)))
    }
    private val LARGE by lazy { (App.context.resources.displayMetrics.density * 130).roundToInt().coerceIn(200, 420) }
    private val SMALL by lazy { max(72, (App.context.resources.displayMetrics.density * 36).roundToInt()) }

    // MARK: Buttons

    /** "toggle", "next", "mix:daily-1"… Comes back when the widgets have been told. */
    suspend fun press(what: String) {
        Player.awake()
        val rest = what.substringAfter(':', "")
        try {
            when (what.substringBefore(':')) {
                "toggle" -> if (Player.tune == null) Wishes.play(MusicChoice.mix) else Player.toggle()
                "play" -> if (Player.tune == null) Wishes.play(MusicChoice.mix) else if (!Player.isPlaying) Player.resume()
                "pause" -> Player.pause()
                "next" -> Player.next()
                "previous" -> Player.previous()
                "like" -> Player.tune?.let(MusicStore::toggleLike)
                "jump" -> Player.queue.firstOrNull { it.id == rest }?.let(Player::jump)
                "mix" -> ForYou.mix(rest)?.let { Wishes.play(it) }
                "fresh" -> Fresh.mix?.tunes?.let { tunes -> Offline.lookNow(); Player.play(tunes, at = max(0, tunes.indexOfFirst { it.id == rest })) }
                "choice" -> MusicChoice.entries.firstOrNull { it.name == rest }?.let { Wishes.play(it) }
                "feel" -> MusicHaptics.isOn = true
                "numb" -> MusicHaptics.isOn = false
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { Player.say(e.message ?: Wishes.EMPTY) }
        if (App.hasPhone && Widgets.areThere) publish()
    }
}

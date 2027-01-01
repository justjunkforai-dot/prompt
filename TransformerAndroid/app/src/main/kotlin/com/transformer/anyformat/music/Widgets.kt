package com.transformer.anyformat.music

import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.SizeF
import android.widget.RemoteViews
import com.transformer.anyformat.R
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Prefs
import kotlin.reflect.KClass
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The widgets on the home screen, and on the lock screen of phones that allow them there. */
object Widgets {
    @Suppress("EnumEntryName") enum class Kind(val provider: KClass<out AppWidgetProvider>) {
        now(NowWidget::class), vinyl(VinylWidget::class), play(PlayWidget::class), mixes(MixesWidget::class), fresh(FreshWidget::class), quick(QuickWidget::class), one(OneWidget::class)
    }

    private fun manager() = AppWidgetManager.getInstance(App.context)
    fun ids(kind: Kind): IntArray = runCatching { manager()?.getAppWidgetIds(ComponentName(App.context, kind.provider.java)) }.getOrNull() ?: IntArray(0)
    /** Asked often, so it's only looked up again when one comes or goes. */
    private var there: Set<Kind>? = null
    private val kinds: Set<Kind> get() = there ?: Kind.entries.filterTo(HashSet()) { ids(it).isNotEmpty() }.also { there = it }
    val areThere: Boolean get() = kinds.isNotEmpty() || Tiles.areThere
    val showProgress: Boolean get() = Kind.now in kinds || Kind.play in kinds || Kind.vinyl in kinds
    internal fun changed() { there = null }
    /** Where they're drawn. */
    internal var place: CoroutineDispatcher = Dispatchers.Default
    private val turntable by lazy { Turntable() }
    /** Which song the other widget showed last, and in which layout. Only another layout moves, so two that are the same take turns. */
    private var shown: Pair<String?, Int>? = null
    private fun entrance(song: String?): Int {
        val last = shown
        val layout = if (last == null) R.layout.widget_room else if (last.first == song) last.second else if (last.second == R.layout.widget_room_in) R.layout.widget_room_again else R.layout.widget_room_in
        shown = song to layout
        return layout
    }
    private val turning = setOf(Kind.vinyl, Kind.play)
    /** The needle that was sent last. */
    private var needle: android.graphics.Bitmap? = null

    suspend fun show(board: Board, which: Set<Kind>) {
        val mine = which.filter { it in kinds }
        if (mine.isEmpty()) return
        withContext(place) {
            val manager = manager() ?: return@withContext
            val faces = WidgetFaces(App.context)
            val look = board.now?.takeIf { mine.any(turning::contains) }?.let { turntable.look(it) }
            if (Kind.now in mine) faces.entrance = entrance(board.now?.song?.id)
            if (look != null) needle = look.arm
            // One that can't be shown right now mustn't keep the others from it.
            for (kind in mine) for (id in ids(kind)) runCatching { manager.updateAppWidget(id, views(kind, faces, board, id, manager.getAppWidgetOptions(id), look)) }
        }
    }
    /** Only the time went on. The pictures stay where they are, so the home screen isn't disturbed. */
    suspend fun move(board: Board) = withContext(place) {
        val now = board.now ?: return@withContext
        val manager = manager() ?: return@withContext
        val faces = WidgetFaces(App.context)
        shown?.let { faces.entrance = it.second }
        for (id in ids(Kind.now)) runCatching { manager.partiallyUpdateAppWidget(id, faces.time(now)) }
        val records = ids(Kind.vinyl); val rounds = ids(Kind.play)
        if (records.isEmpty() && rounds.isEmpty()) return@withContext
        val look = turntable.look(now); val isOther = needle !== look.arm
        needle = look.arm
        for (id in rounds) runCatching { manager.partiallyUpdateAppWidget(id, fit(manager.getAppWidgetOptions(id)) { faces.ring(now, it, look) }) }
        for (id in records) runCatching { manager.partiallyUpdateAppWidget(id, fit(manager.getAppWidgetOptions(id)) { faces.moved(now, it, look, isOther) }) }
    }
    private fun views(kind: Kind, faces: WidgetFaces, board: Board, id: Int, options: Bundle, look: Turntable.Look?): RemoteViews = fit(options) { size ->
        when (kind) {
            Kind.now -> faces.now(board, size); Kind.vinyl -> faces.vinyl(board, size, look); Kind.play -> faces.play(board, size, look); Kind.mixes -> faces.mixes(board, size); Kind.fresh -> faces.fresh(board, size)
            Kind.quick -> faces.quick(board, size, Quick.of(id, 4)); Kind.one -> faces.one(board, size, Quick.of(id, 1).first())
        }
    }
    /** One for each size it can have. */
    private fun fit(options: Bundle, face: (SizeF) -> RemoteViews): RemoteViews {
        val sizes = sizes(options)
        return if (Build.VERSION.SDK_INT >= 31 && sizes.size > 1) RemoteViews(sizes.associateWith(face)) else if (sizes.size == 2) RemoteViews(face(sizes[1]), face(sizes[0])) else face(sizes[0])
    }
    /** The sizes it can have: usually one for each way of holding the phone, first upright and then lying. */
    internal fun sizes(options: Bundle): List<SizeF> {
        if (Build.VERSION.SDK_INT >= 31) options.sizes()?.filter { it.width > 0 && it.height > 0 }?.distinct()?.takeIf { it.isNotEmpty() }?.let { return it.take(8) }
        fun size(width: String, height: String) = SizeF(options.getInt(width).toFloat(), options.getInt(height).toFloat())
        val upright = size(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
        val lying = size(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        return listOf(upright, lying).filter { it.width > 0 && it.height > 0 }.distinct().ifEmpty { listOf(SizeF(300f, 160f)) }
    }
    private fun Bundle.sizes(): List<SizeF>? =
        if (Build.VERSION.SDK_INT >= 33) getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java) else @Suppress("DEPRECATION") getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES)
}

/** What all of them do. */
abstract class Room(private val kind: Widgets.Kind) : AppWidgetProvider() {
    /** Stays awake until everything is drawn. */
    private fun tell() = stay { Widgets.changed(); Player.awake(); WidgetFeed.publish(setOf(kind)) }
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = tell()
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = tell()
    override fun onDeleted(context: Context, ids: IntArray) { Widgets.changed(); ids.forEach { Quick.choose(it, null) } }
    override fun onRestored(context: Context, old: IntArray, new: IntArray) {
        // All of them first: a new number can be another one's old number.
        val chosen = old.map { Prefs.texts("widget-$it") }
        old.forEach { Quick.choose(it, null) }
        for ((n, names) in chosen.withIndex()) if (names.isNotEmpty()) Prefs.set("widget-${new[n]}", names)
    }
}
class NowWidget : Room(Widgets.Kind.now)
class VinylWidget : Room(Widgets.Kind.vinyl)
class PlayWidget : Room(Widgets.Kind.play)
class MixesWidget : Room(Widgets.Kind.mixes)
class FreshWidget : Room(Widgets.Kind.fresh)
class QuickWidget : Room(Widgets.Kind.quick)
class OneWidget : Room(Widgets.Kind.one)

/** Android gives a receiver about ten seconds. */
private fun BroadcastReceiver.stay(work: suspend () -> Unit) {
    val pending: BroadcastReceiver.PendingResult? = goAsync()
    App.scope.launch { try { withTimeoutOrNull(9000) { work() } } finally { pending?.finish() } }
}

/** A button on a widget. The app needn't be open for it. */
class Press : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val word = intent.data?.schemeSpecificPart ?: return
        stay {
            WidgetFeed.press(word)
            // Until the music stands on its own feet: then the app is kept awake by what plays.
            if (Player.isPlaying) withTimeoutOrNull(4000) { while (PlayerService.alive == null) delay(50); delay(500) }
        }
    }
}

// MARK: Quick settings

/** The buttons next to the ones for Wi-Fi and the torch. */
object Tiles {
    @Suppress("EnumEntryName") enum class Kind(val service: KClass<out TileService>, val title: Int, val sign: Int) {
        play(PlayTile::class, R.string.tile_play, R.drawable.mark),
        feel(FeelTile::class, R.string.tile_feel, R.drawable.w_feel),
        mix(MixTile::class, R.string.tile_mix, R.drawable.w_stack)
    }

    val areThere: Boolean get() = Prefs.texts("tiles").isNotEmpty()
    fun has(kind: Kind) = kind.name in Prefs.texts("tiles")
    internal fun set(kind: Kind, on: Boolean) = Prefs.set("tiles", (Prefs.texts("tiles") - kind.name).let { if (on) it + kind.name else it })
    /** The ones that are looked at ask what to show. */
    fun refresh() { for (kind in Kind.entries) if (has(kind)) runCatching { TileService.requestListeningState(App.context, ComponentName(App.context, kind.service.java)) } }
    /** Whether the phone can ask the user to add one. */
    val canOffer: Boolean get() = Build.VERSION.SDK_INT >= 33
    fun offer(kind: Kind) {
        if (Build.VERSION.SDK_INT < 33) return
        val context = App.context
        context.getSystemService(StatusBarManager::class.java)?.requestAddTileService(ComponentName(context, kind.service.java), context.getString(kind.title),
            Icon.createWithResource(context, kind.sign), context.mainExecutor) { answer ->
            if (answer == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED || answer == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) set(kind, true)
        }
    }
}

abstract class Switch(private val kind: Tiles.Kind) : TileService() {
    /** On or off, or null when it only does something. And a second line. */
    abstract fun look(): Pair<Boolean?, String?>
    abstract suspend fun press()

    override fun onTileAdded() = Tiles.set(kind, true)
    override fun onTileRemoved() = Tiles.set(kind, false)
    override fun onStartListening() { if (!Tiles.has(kind)) Tiles.set(kind, true); show(); App.scope.launch { Player.awake(); show() } }
    override fun onClick() { App.scope.launch { press(); show(); delay(700); show() } }
    private fun show() {
        val tile = qsTile ?: return
        val (on, words) = look()
        tile.state = if (on == false) Tile.STATE_INACTIVE else if (on == true) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(kind.title)
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = words
        tile.contentDescription = listOfNotNull(tile.label, words).joinToString(", ")
        runCatching { tile.updateTile() }
    }
}
class PlayTile : Switch(Tiles.Kind.play) {
    override fun look() = Player.isPlaying to (Player.tune?.title ?: "My mix")
    override suspend fun press() = WidgetFeed.press("toggle")
}
class FeelTile : Switch(Tiles.Kind.feel) {
    override fun look() = MusicHaptics.isOn to (if (MusicHaptics.isOn) "On" else "Off")
    override suspend fun press() = WidgetFeed.press(if (MusicHaptics.isOn) "numb" else "feel")
}
class MixTile : Switch(Tiles.Kind.mix) {
    override fun look() = null to ForYou.page.mixes.firstOrNull()?.title
    override suspend fun press() = WidgetFeed.press("choice:mix")
}

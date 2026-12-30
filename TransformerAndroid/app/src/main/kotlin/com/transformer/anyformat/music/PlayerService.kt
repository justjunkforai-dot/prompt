package com.transformer.anyformat.music

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.HeartRating
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player.Commands
import androidx.media3.common.Rating
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.BitmapLoader
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.google.common.util.concurrent.SettableFuture
import com.transformer.anyformat.R
import com.transformer.anyformat.core.App
import com.transformer.anyformat.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.media3.common.Player as Engine

/** What the system sees of the player: the notification, the lock screen, headphones, watches, cars and assistants. All of them talk to [Player]. */
class PlayerService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private lateinit var face: Face
    private val hand = Handler(Looper.getMainLooper())
    private var isDue = false

    override fun onCreate() {
        super.onCreate()
        alive = this
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this).setChannelId("player").setChannelName(R.string.player_channel).build().apply { setSmallIcon(R.drawable.icon_plain) })
        face = Face()
        val open = Intent(Intent.ACTION_VIEW, Uri.parse("transformer:player"), this, MainActivity::class.java)
        session = MediaLibrarySession.Builder(this, face, Calls(this)).setId("player").setBitmapLoader(CoverLoader).setMediaButtonPreferences(buttons())
            .setSessionActivity(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build().also(::addSession)
    }
    override fun onGetSession(info: MediaSession.ControllerInfo) = session
    /** Swiped away from the recent apps: music that plays goes on, anything else ends. */
    override fun onTaskRemoved(intent: Intent?) { if (!Player.isPlaying) { Player.save(); end() } }
    override fun onDestroy() {
        alive = null
        hand.removeCallbacksAndMessages(null)
        session?.release()
        session = null
        face.release()
        super.onDestroy()
    }

    /** Many things can change at once. */
    private fun refresh() {
        if (isDue) return
        isDue = true
        hand.post { isDue = false; show() }
    }
    private var shown: List<Any?>? = null
    private fun show() {
        face.refresh()
        val look = listOf(Player.tune?.let(MusicStore::likes), Player.isShuffled, Player.repeats, Player.isLive)
        if (look != shown) { shown = look; session?.setMediaButtonPreferences(buttons()) }
        if (Player.queue.isEmpty()) end()
    }
    private fun end() { leave(); stopSelf() }

    private fun buttons(): List<CommandButton> {
        val tune = Player.tune
        val likes = tune != null && MusicStore.likes(tune)
        fun button(icon: Int, name: String, command: SessionCommand, vararg slots: Int) = CommandButton.Builder(icon).setDisplayName(name).setSessionCommand(command).setSlots(*slots).build()
        val like = button(if (likes) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED, if (likes) "Remove from liked songs" else "Like", Order.LIKE, CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW)
        if (Player.isLive) return listOf(like)
        return listOf(
            like,
            button(if (Player.isShuffled) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF, if (Player.isShuffled) "Shuffle is on" else "Shuffle", Order.SHUFFLE, CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW),
            when (Player.repeats) {
                Player.Repeat.off -> button(CommandButton.ICON_REPEAT_OFF, "Repeat", Order.REPEAT, CommandButton.SLOT_OVERFLOW)
                Player.Repeat.all -> button(CommandButton.ICON_REPEAT_ALL, "Repeats everything", Order.REPEAT, CommandButton.SLOT_OVERFLOW)
                Player.Repeat.one -> button(CommandButton.ICON_REPEAT_ONE, "Repeats this song", Order.REPEAT, CommandButton.SLOT_OVERFLOW)
            },
        )
    }

    companion object {
        /** Stands for the queue from last time. */
        const val GO_ON = "go on"

        internal var alive: PlayerService? = null; private set
        private var isHeld = false
        private val hold = object : ServiceConnection { override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {} override fun onServiceDisconnected(name: ComponentName?) {} }

        /** Something changed that can be seen or pressed outside of the app. The service begins with the first song. */
        fun tell() {
            alive?.refresh()
            // Holding it is allowed in the background, too. As soon as something plays it stands on its own feet, with the notification.
            if (!isHeld && Player.isPlaying && App.hasPhone) isHeld = runCatching { App.context.bindService(Intent(App.context, PlayerService::class.java), hold, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        }
        private fun leave() { if (isHeld) { isHeld = false; runCatching { App.context.unbindService(hold) } } }

        /** For answers that take a while. */
        fun <T> later(work: suspend () -> T): ListenableFuture<T> {
            val answer = SettableFuture.create<T>()
            val job = App.scope.launch { try { answer.set(work()) } catch (e: CancellationException) { answer.cancel(false); throw e } catch (e: Exception) { answer.setException(e) } }
            answer.addListener({ if (answer.isCancelled) job.cancel() }, MoreExecutors.directExecutor())
            return answer
        }
    }

    // MARK: What others ask for

    private class Calls(private val service: PlayerService) : MediaLibrarySession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult = MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon().add(Order.LIKE).add(Order.SHUFFLE).add(Order.REPEAT).build()).setMediaButtonPreferences(service.buttons()).build()

        override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, command: SessionCommand, extras: Bundle): ListenableFuture<SessionResult> {
            when (command.customAction) {
                Order.LIKE.customAction -> Player.tune?.let(MusicStore::toggleLike)
                Order.SHUFFLE.customAction -> Player.toggleShuffle()
                Order.REPEAT.customAction -> Player.nextRepeat()
                else -> return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            service.refresh()
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
        override fun onSetRating(session: MediaSession, controller: MediaSession.ControllerInfo, rating: Rating): ListenableFuture<SessionResult> {
            val tune = Player.tune
            if (rating !is HeartRating || tune == null) return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
            if (rating.isHeart != MusicStore.likes(tune)) MusicStore.toggleLike(tune)
            service.refresh()
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onGetLibraryRoot(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(LibraryResult.ofItem(Shelves.root, params))
        override fun onGetItem(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, id: String): ListenableFuture<LibraryResult<MediaItem>> = later { Shelves.item(id)?.let { LibraryResult.ofItem(it, null) } ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE) }
        override fun onGetChildren(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, id: String, page: Int, size: Int, params: LibraryParams?): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            later { Shelves.inside(id)?.let { LibraryResult.ofItemList(part(it, page, size), params) } ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE) }

        override fun onSearch(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, text: String, params: LibraryParams?): ListenableFuture<LibraryResult<Void>> {
            App.scope.launch { session.notifySearchResultChanged(browser, text, try { Shelves.search(text).size } catch (e: CancellationException) { throw e } catch (_: Exception) { 0 }, params) }
            return Futures.immediateFuture(LibraryResult.ofVoid(params))
        }
        override fun onGetSearchResult(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, text: String, page: Int, size: Int, params: LibraryParams?): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            later { LibraryResult.ofItemList(part(Shelves.search(text), page, size), params) }
        private fun part(all: List<MediaItem>, page: Int, size: Int): List<MediaItem> { val start = (page.toLong() * size).coerceAtMost(all.size.toLong()).toInt(); return all.subList(start, (start.toLong() + size).coerceAtMost(all.size.toLong()).toInt()) }

        override fun onSetMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo, items: List<MediaItem>, start: Int, position: Long): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = later {
            val (tunes, at) = Shelves.wanted(items, start)
            MediaSession.MediaItemsWithStartPosition(tunes.map { Shelves.item(it, "asked") }, at, position)
        }
        override fun onAddMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo, items: List<MediaItem>): ListenableFuture<List<MediaItem>> = later {
            // Added to the queue, so only the song itself and not the list it's in.
            items.mapNotNull { item -> Shelves.tune(item.mediaId)?.let(::listOf) ?: Shelves.wanted(listOf(item), 0).first }.flatten().map { Shelves.item(it, "asked") }
        }

        /** Play was pressed on the headphones while the app was closed, or on the player that's left over after the phone was started anew. */
        override fun onPlaybackResumption(session: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = later {
            Player.awake()
            val tune = Player.tune ?: Wishes.find("").let { tunes -> if (!isForPlayback) tunes.first() else return@later MediaSession.MediaItemsWithStartPosition(tunes.map { Shelves.item(it, "asked") }, 0, C.TIME_UNSET) }
            MediaSession.MediaItemsWithStartPosition(listOf(MediaItem.Builder().setMediaId(GO_ON).setMediaMetadata(Shelves.words(tune)).build()), 0, (Player.now * 1000).toLong())
        }
    }
}

private object Order {
    val LIKE = SessionCommand("like", Bundle.EMPTY)
    val SHUFFLE = SessionCommand("shuffle", Bundle.EMPTY)
    val REPEAT = SessionCommand("repeat", Bundle.EMPTY)
}

/** [Player] in the shape that Media3 knows. It only shows and passes on, everything is decided there. */
internal class Face : SimpleBasePlayer(Looper.getMainLooper()) {
    private class Card(val entry: Player.Entry, val length: Double, val likes: Boolean, val data: MediaItemData)
    private var cards = HashMap<String, Card>()
    /** A piece of the queue: watches and cars don't get along with thousands of songs. */
    private var first = 0

    fun refresh() = invalidateState()

    override fun getState(): State {
        val queue = Player.queue
        val index = Player.index
        first = maxOf(0, index - 20)
        val part = queue.subList(minOf(first, queue.size), minOf(queue.size, index + 80))
        val fresh = HashMap<String, Card>()
        val list = part.mapIndexed { n, entry ->
            val length = if (first + n == index && Player.clock.length > 0) Player.clock.length else entry.tune.duration ?: 0.0
            val likes = MusicStore.likes(entry.tune)
            (cards[entry.id]?.takeIf { it.entry === entry && it.length == length && it.likes == likes } ?: Card(entry, length, likes, data(entry, length))).also { fresh[entry.id] = it }.data
        }
        cards = fresh
        val plays = Player.isPlaying
        val time = (Player.now * 1000).toLong()
        val waits = Player.isBuffering
        val state = State.Builder().setAvailableCommands(if (Player.isLive) LIVE else ALL).setPlaylist(list).setPlayWhenReady(plays, Engine.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(if (list.isEmpty()) Engine.STATE_IDLE else if (waits) Engine.STATE_BUFFERING else Engine.STATE_READY).setIsLoading(list.isNotEmpty() && waits)
            .setShuffleModeEnabled(Player.isShuffled).setRepeatMode(when (Player.repeats) { Player.Repeat.off -> Engine.REPEAT_MODE_OFF; Player.Repeat.all -> Engine.REPEAT_MODE_ALL; Player.Repeat.one -> Engine.REPEAT_MODE_ONE })
            .setPlaybackParameters(PlaybackParameters(Player.speed)).setAudioAttributes(SOUND)
        if (list.isNotEmpty()) state.setCurrentMediaItemIndex(index - first).setContentPositionMs(if (plays && !waits) PositionSupplier.getExtrapolating(time, Player.speed) else PositionSupplier.getConstant(time))
        return state.build()
    }
    private fun data(entry: Player.Entry, length: Double): MediaItemData {
        val words = Shelves.words(entry.tune, length)
        return MediaItemData.Builder(entry.id).setMediaItem(MediaItem.Builder().setMediaId("queue|" + entry.tune.id).setMediaMetadata(words).build()).setMediaMetadata(words)
            .setDurationUs(if (length > 0) (length * 1_000_000).toLong() else C.TIME_UNSET).setIsSeekable(!entry.tune.isLive).setIsDynamic(entry.tune.isLive).build()
    }

    private val done: ListenableFuture<*> get() = Futures.immediateVoidFuture()
    override fun handleSetPlayWhenReady(on: Boolean): ListenableFuture<*> { if (on) Player.resume() else Player.stopForGood(); return done }
    override fun handlePrepare() = done
    override fun handleStop(): ListenableFuture<*> { Player.stopForGood(); return done }
    override fun handleRelease() = done
    override fun handleSeek(index: Int, position: Long, command: Int): ListenableFuture<*> {
        when (command) {
            Engine.COMMAND_SEEK_TO_NEXT, Engine.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> Player.next()
            Engine.COMMAND_SEEK_TO_PREVIOUS -> Player.previous()
            Engine.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> Player.stepBack()
            else -> {
                val entry = Player.queue.getOrNull(first + index)
                if (index != C.INDEX_UNSET && entry != null && entry.id != Player.entry?.id) Player.jump(entry) else if (position != C.TIME_UNSET) Player.seek(position / 1000.0) else if (index != C.INDEX_UNSET) Player.seek(0.0)
            }
        }
        return done
    }
    override fun handleSetShuffleModeEnabled(on: Boolean): ListenableFuture<*> { if (on != Player.isShuffled) Player.toggleShuffle(); return done }
    override fun handleSetRepeatMode(mode: Int): ListenableFuture<*> { Player.repeats = when (mode) { Engine.REPEAT_MODE_ONE -> Player.Repeat.one; Engine.REPEAT_MODE_ALL -> Player.Repeat.all; else -> Player.Repeat.off }; return done }
    override fun handleSetPlaybackParameters(new: PlaybackParameters): ListenableFuture<*> { Player.speed = new.speed.coerceIn(0.5f, 2f); return done }
    override fun handleSetMediaItems(items: List<MediaItem>, start: Int, position: Long): ListenableFuture<*> {
        // The queue from last time is there already, and play comes right after this.
        if (items.firstOrNull()?.mediaId == PlayerService.GO_ON) return done
        val tunes = items.mapNotNull { Shelves.tune(it.mediaId) }
        if (tunes.isEmpty()) return done
        Player.play(tunes, at = start.coerceIn(tunes.indices))
        if (position != C.TIME_UNSET && position > 0) Player.seek(position / 1000.0)
        return done
    }
    override fun handleAddMediaItems(place: Int, items: List<MediaItem>): ListenableFuture<*> {
        val tunes = items.mapNotNull { Shelves.tune(it.mediaId) }
        if (tunes.isNotEmpty()) { if (Player.queue.isEmpty()) Player.play(tunes) else if (first + place == Player.index + 1) Player.playNext(tunes) else Player.addToQueue(tunes) }
        return done
    }
    override fun handleRemoveMediaItems(from: Int, to: Int): ListenableFuture<*> {
        val places = (first + from until first + to).map { it - Player.index - 1 }.filterTo(HashSet()) { it >= 0 }
        if (places.isNotEmpty()) Player.remove(places)
        return done
    }
    override fun handleMoveMediaItems(from: Int, to: Int, new: Int): ListenableFuture<*> {
        val old = first + from - Player.index - 1; val target = first + new - Player.index - 1
        // Counted the way the list in the app counts: before which song it's put.
        if (to == from + 1 && old >= 0 && target >= 0) Player.move(old, if (target > old) target + 1 else target)
        return done
    }

    private companion object {
        val SOUND: AudioAttributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
        val LIVE: Commands = Commands.Builder().addAll(
            Engine.COMMAND_PLAY_PAUSE, Engine.COMMAND_PREPARE, Engine.COMMAND_STOP, Engine.COMMAND_RELEASE, Engine.COMMAND_SEEK_TO_NEXT, Engine.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Engine.COMMAND_SEEK_TO_PREVIOUS, Engine.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Engine.COMMAND_SEEK_TO_MEDIA_ITEM, Engine.COMMAND_SET_SHUFFLE_MODE, Engine.COMMAND_SET_REPEAT_MODE, Engine.COMMAND_GET_CURRENT_MEDIA_ITEM, Engine.COMMAND_GET_TIMELINE, Engine.COMMAND_GET_METADATA, Engine.COMMAND_SET_MEDIA_ITEM, Engine.COMMAND_CHANGE_MEDIA_ITEMS,
            Engine.COMMAND_GET_AUDIO_ATTRIBUTES,
        ).build()
        val ALL: Commands = LIVE.buildUpon().addAll(Engine.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Engine.COMMAND_SEEK_TO_DEFAULT_POSITION, Engine.COMMAND_SEEK_BACK, Engine.COMMAND_SEEK_FORWARD, Engine.COMMAND_SET_SPEED_AND_PITCH).build()
    }
}

/** The covers in the notification and on the lock screen, from the same memory as the ones in the app. */
private object CoverLoader : BitmapLoader {
    override fun supportsMimeType(type: String) = type.startsWith("image/")
    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = PlayerService.later { withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(data, 0, data.size) ?: throw IllegalArgumentException("Not a picture") } }
    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> = PlayerService.later { CoverProvider.find(uri)?.let { CoverProvider.picture(it, 640) } ?: throw IllegalArgumentException("No cover") }
}

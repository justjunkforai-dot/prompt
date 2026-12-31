package com.transformer.anyformat.music

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.transformer.anyformat.R
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.SwiftDate
import com.transformer.anyformat.core.writeJson
import com.transformer.anyformat.ui.Library
import com.transformer.anyformat.ui.MainActivity
import com.transformer.anyformat.ui.Permissions
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** New songs by the artists the user likes. The list fills itself: the app looks a few times a day, also while it's closed, whenever Android lets it. */
object Fresh {
    @Serializable data class Arrival(
        val tune: Tune, @Serializable(with = SwiftDate::class) val date: Long,
        /** Was there when the artist was looked at for the first time, so nobody knows how new it is. */
        val isStart: Boolean = false,
    )
    @Serializable data class Memory(
        /** For each artist the releases that were there already. */
        val known: Map<String, List<String>> = emptyMap(),
        /** The newest first. */
        val songs: List<Arrival> = emptyList(),
        @Serializable(with = SwiftDate::class) val checked: Long = 0,
        /** When the user last looked at the list. */
        @Serializable(with = SwiftDate::class) val seen: Long = 0,
        /** Whose turn it is, when there are more artists than are looked at in one go. */
        val turn: Int = 0,
    ) {
        val unseen: Int get() = songs.count { !it.isStart && it.date > seen }

        /** Gives back what's really new. */
        fun take(artists: List<Tune>, answers: List<Arrivals>, now: Long): Pair<Memory, List<Tune>> {
            val have = songs.mapTo(HashSet()) { Taste.song(it.tune) }
            val new = ArrayList<List<Arrival>>()
            val start = ArrayList<Arrival>()
            val known = known.toMutableMap()
            for ((artist, answer) in artists.zip(answers)) {
                val ids = answer.known ?: continue
                val isFirst = artist.id !in known
                val fresh = answer.songs.filter { have.add(Taste.song(it)) }.map { Arrival(it, now, isFirst) }
                if (isFirst) start += fresh else new += fresh
                known[artist.id] = (known[artist.id].orEmpty() + ids).distinct().sorted()
            }
            // One of each artist in turn, so that a long album doesn't push everybody else down.
            val mixed = (0 until (new.maxOfOrNull { it.size } ?: 0)).flatMap { n -> new.mapNotNull { it.getOrNull(n) } }
            return copy(known = known, songs = (mixed + songs + start).take(300)) to mixed.map { it.tune }
        }
    }

    private val file get() = File(Paths.support, "fresh.json")
    var memory by mutableStateOf(MusicStore.read<Memory>(file) ?: Memory()); private set
    var isChecking by mutableStateOf(false); private set
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private fun save() { val now = memory; App.scope.launch(disk) { runCatching { file.writeJson(now) } } }

    val mix: Mix? get() {
        val taste = ForYou.taste
        val tunes = memory.songs.map { it.tune }.filter { !taste.isBlocked(it) }
        if (tunes.isEmpty()) return null
        val unseen = memory.unseen
        return Mix("fresh", "Just Out", if (unseen > 0) (if (unseen == 1) "1 new song since you last looked" else "$unseen new songs since you last looked") else "New songs from artists you like. Fills itself", tunes)
    }
    fun look() { if (memory.unseen > 0) { memory = memory.copy(seen = System.currentTimeMillis()); save() } }

    /** Followed artists first, then those that are heard most. */
    private suspend fun artists(): List<Tune> {
        val followed = MusicStore.all.saved.filter { it.kind == "artist" && it.source == "youtube" }
        val profile = ForYou.profileNow()
        val taste = ForYou.taste
        return withContext(Dispatchers.Default) { (followed + Mixes.artists(taste, profile, 80)).distinctBy { it.title.lowercase() } }
    }

    suspend fun check(again: Boolean = false, most: Int = 96) {
        if (isChecking || Offline.isOn || !again && System.currentTimeMillis() - memory.checked < 3_600_000 * 5) return
        isChecking = true
        val new = ArrayList<Tune>()
        try {
            val all = artists()
            if (all.isEmpty()) return
            // Goes on where it stopped the last time.
            val first = memory.turn % all.size
            for (batch in (all.drop(first) + all.take(first)).take(most).chunked(24)) {
                val answers = try { Music.arrivals(batch, memory.known) } catch (e: CancellationException) { throw e } catch (_: Exception) { break }
                // Not one of them answered: that's the site or the connection, so it's tried again soon.
                if (answers.none { it.known != null }) break
                val (next, songs) = memory.take(batch, answers, System.currentTimeMillis())
                new += songs
                memory = next.copy(turn = (memory.turn + batch.size) % all.size, checked = System.currentTimeMillis())
                save()
            }
        } finally { isChecking = false }
        if (new.isEmpty()) return
        Offline.sync()
        tell(new)
    }

    // MARK: Telling

    /** Whether the user wants to hear about new songs while the app is closed. */
    val tells: Boolean get() = Prefs.bool("fresh-news")
    /** Asks for the permission first. [then] hears whether it's on now. */
    fun tell(on: Boolean, then: (Boolean) -> Unit = {}) {
        if (!on || Build.VERSION.SDK_INT < 33) { Prefs.set("fresh-news", on); return then(on) }
        Permissions.ask(Manifest.permission.POST_NOTIFICATIONS) { yes -> Prefs.set("fresh-news", yes); then(yes) }
    }

    private fun tell(songs: List<Tune>) {
        val names = songs.mapNotNullTo(LinkedHashSet()) { it.artist?.substringBefore(", ") }
        val title = if (names.size == 1) "New from ${names.first()}" else "New songs from ${names.size} artists"
        if (ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return Player.say(title)
        if (!tells) return
        val text = songs.take(3).joinToString("\n") { if (names.size == 1) it.title else "${it.title} · ${it.artist ?: ""}" } + if (songs.size > 3) "\nand ${songs.size - 3} more" else ""
        val manager = App.context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("news", "New songs", NotificationManager.IMPORTANCE_DEFAULT))
        val way = Intent(Intent.ACTION_VIEW, Uri.parse("transformer:show:fresh"), App.context, MainActivity::class.java)
        manager.notify(8, NotificationCompat.Builder(App.context, "news").setSmallIcon(R.drawable.mark).setContentTitle(title).setContentText(text.replace("\n", ", ")).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true).setCategory(NotificationCompat.CATEGORY_RECOMMENDATION).setContentIntent(PendingIntent.getActivity(App.context, 8, way, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build())
    }

    // MARK: While the app is closed

    /** Asks Android to wake the app now and then. When exactly is up to Android, which goes by how often the app is used. Asking again changes nothing. */
    fun plan() {
        if (!App.hasPhone) return
        App.scope.launch(Dispatchers.Default) {
            runCatching {
                val wish = PeriodicWorkRequestBuilder<FreshWorker>(6, TimeUnit.HOURS).setInitialDelay(5, TimeUnit.HOURS).setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED)).build()
                WorkManager.getInstance(App.context).enqueueUniquePeriodicWork("fresh", ExistingPeriodicWorkPolicy.KEEP, wish)
            }
        }
    }
    suspend fun wake() {
        check(most = 24)
        Transfer.sync()
    }

    /** For tests and samples. */
    fun replace(new: Memory) { memory = new; save() }
}

class FreshWorker(context: Context, settings: WorkerParameters) : CoroutineWorker(context, settings) {
    override suspend fun doWork(): Result = withContext(Dispatchers.Main) {
        Fresh.wake()
        // Lists that are kept on the phone fetch their new songs, which only goes on while somebody works. Android gives ten minutes.
        if (Offline.lists.isNotEmpty()) withTimeoutOrNull(8 * 60_000L) { delay(3000); while (Library.jobs.isNotEmpty()) delay(1000) }
        Result.success()
    }
}

/** What an artist has out. [known] is missing when there was no answer. */
@Serializable data class Arrivals(val known: List<String>? = null, val songs: List<Tune> = emptyList())
@Serializable private data class AllArrivals(val lists: List<Arrivals>)
/** What's new by these artists, when the releases in [known] were there already. */
suspend fun Music.arrivals(artists: List<Tune>, known: Map<String, List<String>>): List<Arrivals> = ask<AllArrivals>("arrivals", 12) {
    putJsonArray("items") {
        for (artist in artists) addJsonObject {
            put("kind", "artist"); put("id", artist.key); put("title", artist.title)
            known[artist.id]?.let { ids -> putJsonArray("known") { ids.forEach { add(it) } } }
        }
    }
}.lists

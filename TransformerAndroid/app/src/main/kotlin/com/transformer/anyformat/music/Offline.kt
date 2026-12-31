package com.transformer.anyformat.music

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.ui.Library
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Whether there's internet, what plays without it, and which lists are always kept on the phone. Main thread only; looking at files happens elsewhere. */
object Offline {
    var isConnected by mutableStateOf(true); private set
    /** Mobile data, or a network that costs something. */
    var isMobile by mutableStateOf(false); private set
    /** The user's own switch: plays only what's here and uses no data. */
    var isChosen: Boolean
        get() = wish
        set(value) { if (value != wish) { wish = value; Prefs.set("offline-mode", value); changed() } }
    private var wish by mutableStateOf(Prefs.bool("offline-mode"))
    /** Lists that fetch new songs by themselves: "liked", "fresh", or the id of a playlist. */
    var kept by mutableStateOf(Prefs.texts("kept-lists").toSet()); private set
    /** Songs that were played before and are still here. */
    var cached by mutableStateOf<List<Tune>>(emptyList()); private set
    var isStocking by mutableStateOf(false); private set
    val isOn: Boolean get() = isChosen || !isConnected

    /** What was seen on the phone the last time somebody looked. */
    private class Here(val saved: List<Tune> = emptyList(), val names: Set<String> = emptySet(), val all: Set<String> = emptySet(), /** That's what it was made from. */ val downloads: Map<String, MusicStore.Download> = emptyMap())
    private var here by mutableStateOf(Here())
    private val pending = HashSet<String>()
    private val failed = HashSet<String>()
    private var losing: Job? = null
    private var syncing: Job? = null
    private var looking: Job? = null

    // MARK: The connection

    /** Watches the connection. Called once when the app starts. */
    fun start() {
        runCatching {
            val system = App.context.getSystemService(ConnectivityManager::class.java)
            system.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, about: NetworkCapabilities) {
                    // Whether Google can be reached ("validated") isn't asked: it takes a while to find out, and some networks never let it.
                    val on = about.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && !about.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
                    network(on, about.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) || !about.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
                }
                override fun onLost(network: Network) = network(false, isMobile)
            }, Handler(Looper.getMainLooper()))
            // Without any network nobody calls.
            if (system.activeNetwork == null) network(false, false)
        }
        App.scope.launch { snapshotFlow { MusicStore.all.downloads }.distinctUntilChanged { a, b -> a === b }.drop(1).collectLatest { delay(100); lookNow() } }
        App.scope.launch { snapshotFlow { MusicStore.all }.drop(1).collectLatest { delay(2000); sync() } }
        look()
        sync()
    }

    internal fun network(on: Boolean, mobile: Boolean) {
        losing?.cancel()
        // What was left out on the way comes when there's Wi-Fi again.
        if (isMobile && !mobile) failed.clear()
        val isSame = isMobile == mobile
        isMobile = mobile
        SoundQuality.isMobile = mobile
        if (on) {
            if (!isConnected) { isConnected = true; changed() } else if (!isSame) sync()
        } else if (isConnected) {
            // Between Wi-Fi and mobile data there's a moment without either.
            losing = App.scope.launch { delay(1500); isConnected = false; changed() }
        }
    }

    private fun changed() {
        look()
        Player.connectionChanged()
        if (!isOn) { failed.clear(); sync() }
    }

    // MARK: What's here

    fun has(tune: Tune): Boolean = tune.source == "file" || tune.id in here.all || tune.id in MusicStore.all.downloads && here.downloads[tune.id] == null
    fun canPlay(tune: Tune): Boolean = !isOn || has(tune)
    /** Everything that plays without internet, except the user's own files. */
    val songs: List<Tune> get() { val here = here; return here.saved + cached.filter { it.id !in here.names } }

    /** Sees what's on the phone. Waits for nobody. */
    fun look() {
        looking?.cancel()
        looking = App.scope.launch { lookNow() }
    }
    suspend fun lookNow() {
        val downloads = MusicStore.all.downloads
        val (found, saw) = withContext(Dispatchers.IO) {
            val found = SongCache.songs()
            val names = MusicStore.downloadNames
            found to Here(MusicStore.downloads, names, names + found.map { it.id }, downloads)
        }
        cached = found
        here = saw
    }

    // MARK: Lists that are kept

    data class KeptList(val key: String, val name: String, val tunes: List<Tune>, val picture: String? = null)

    fun keeps(key: String): Boolean = key in kept
    fun keep(key: String, on: Boolean) {
        kept = if (on) kept + key else kept - key
        Prefs.set("kept-lists", kept.sorted())
        failed.clear()
        if (on) MusicStore.wantAgain(lists.firstOrNull { it.key == key }?.tunes.orEmpty())
        if (on && isMobile && !mayUseMobileData) Player.say("The songs are downloaded as soon as you're on Wi-Fi.")
        sync(after = 0.0)
    }
    val lists: List<KeptList> get() = buildList {
        if ("liked" in kept) add(KeptList("liked", "Liked songs", MusicStore.all.liked))
        if ("fresh" in kept) add(KeptList("fresh", "Just Out", Fresh.mix?.tunes.orEmpty()))
        for (list in MusicStore.all.playlists) if (list.id in kept) add(KeptList(list.id, list.name, list.tunes, list.picture))
    }
    private val mayUseMobileData get() = Prefs.bool("mobile-downloads")
    /** Songs may be fetched without having been asked for right now. */
    val mayFetch: Boolean get() = !isOn && (!isMobile || mayUseMobileData)

    /** Fetches what's missing, after some seconds. Songs taken out of a list stay on the phone: deleting is up to the user. */
    fun sync(after: Double = 2.0) {
        syncing?.cancel()
        syncing = App.scope.launch {
            delay((after * 1000).toLong())
            if (!mayFetch) return@launch
            for (list in lists) {
                val wanted = list.tunes.filter { it.plays && !it.isLive && it.source != "file" && it.source != "match" && it.id !in pending && it.id !in failed }
                val missing = withContext(Dispatchers.IO) { val removed = MusicStore.removed; wanted.filter { it.id !in removed && MusicStore.file(it) == null } }.filter { it.id !in pending }
                if (missing.isEmpty()) continue
                pending += missing.map { it.id }
                Library.keep(missing, SongFormat.original, folder = list.name, quietly = true) {
                    pending -= missing.map { it.id }.toSet()
                    // What didn't work isn't tried again until the app or the connection starts anew.
                    failed += missing.filter { MusicStore.file(it) == null }.map { it.id }
                }
            }
            stock()
        }
    }

    /** Gets songs ready that the user will probably want, without being asked for each. */
    private suspend fun stock() {
        if (!Prefs.bool("smart-downloads") || isStocking) return
        lookNow()
        // What's only known by name is found when it's played.
        val wanted = (ForYou.onRepeat.take(20) + ForYou.page.mixes.firstOrNull()?.tunes.orEmpty().take(30)).distinct().filter { it.source != "file" && it.source != "match" && !has(it) }
        if (wanted.isEmpty()) return
        isStocking = true
        try {
            var misses = 0
            for (tune in wanted) {
                // One at a time and without hurry, so that what the user plays comes first.
                delay(4000)
                if (!mayFetch || misses > 1) return
                try {
                    val ready = Music.stock(tune, withContext(Dispatchers.IO) { SongCache.folder(tune, SoundQuality.original) })
                    withContext(Dispatchers.IO) { SongCache.remember(ready, tune, SoundQuality.original) }
                    misses = 0
                } catch (e: CancellationException) { throw e } catch (_: Exception) { misses++ }
            }
            withContext(Dispatchers.IO) { SongCache.prune() }
        } finally { isStocking = false; look() }
    }
}

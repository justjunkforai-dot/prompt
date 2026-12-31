package com.transformer.anyformat.music

import android.content.ContentProvider
import android.content.ContentValues
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.media3.common.HeartRating
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.hash
import com.transformer.anyformat.ui.Covers
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The music as cars, watches and assistants see it: shelves with lists, and songs in them.
 *
 * A song's name is "list|song", so that whoever taps it gets the rest of the list as well.
 */
object Shelves {
    const val ROOT = "root"
    private const val MIXES = "mixes"; private const val LIKED = "liked"; private const val LISTS = "playlists"; private const val PHONE = "phone"; private const val RECENT = "recent"; private const val SEARCH = "search"
    /** Songs that were shown, by their id. */
    private val shown = object : LinkedHashMap<String, Tune>(256, 0.75f, true) { override fun removeEldestEntry(eldest: Map.Entry<String, Tune>?) = size > 3000 }
    private var results: Pair<String, List<Tune>> = "" to emptyList()

    val root = folder(ROOT, "Transformer", null, null, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)

    /** Cars show only the first four of the top shelves, as tabs. */
    suspend fun inside(id: String): List<MediaItem>? {
        Player.awake()
        return when (id) {
            ROOT -> listOf(
                folder(MIXES, "For you", null, null, MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS), folder(LIKED, "Liked songs", null, MusicStore.all.liked.firstOrNull(), MediaMetadata.MEDIA_TYPE_PLAYLIST),
                folder(LISTS, "Playlists", null, null, MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS), folder(PHONE, "On this phone", null, null, MediaMetadata.MEDIA_TYPE_PLAYLIST),
                folder(RECENT, "Recently played", null, MusicStore.all.recent.firstOrNull(), MediaMetadata.MEDIA_TYPE_PLAYLIST),
            )
            MIXES -> ForYou.cards.filter { !it.isReleases && it.tunes.isNotEmpty() }.map { folder("mix:${it.id}", it.title, it.detail, it.tunes.first(), MediaMetadata.MEDIA_TYPE_PLAYLIST, plays = true) } +
                folder(RECENT, "Recently played", null, MusicStore.all.recent.firstOrNull(), MediaMetadata.MEDIA_TYPE_PLAYLIST)
            LISTS -> MusicStore.all.playlists.filter { list -> list.tunes.any { it.plays } }.map { folder("playlist:${it.id}", it.name, if (it.tunes.size == 1) "1 song" else "${it.tunes.size} songs", it.tunes.first(), MediaMetadata.MEDIA_TYPE_PLAYLIST, plays = true) }
            else -> tunes(id)?.map { item(it, id) }
        }
    }
    /** The songs of a list. */
    private suspend fun tunes(list: String): List<Tune>? = when {
        list == LIKED -> MusicChoice.liked.tunes
        list == PHONE -> { Offline.lookNow(); Offline.songs }
        list == RECENT -> MusicStore.all.recent.filter { it.plays }.take(100)
        list == SEARCH -> results.second
        list.startsWith("mix:") -> ForYou.mix(list.drop(4))?.tunes?.filter { it.plays }
        list.startsWith("playlist:") -> MusicStore.playlist(list.drop(9))?.tunes?.filter { it.plays }
        else -> null
    }
    suspend fun item(id: String): MediaItem? {
        if (id == ROOT) return root
        shown[id.substringAfter('|')]?.let { if ('|' in id) return item(it, id.substringBefore('|')) }
        return sequenceOf(ROOT, MIXES, LISTS).toList().firstNotNullOfOrNull { shelf -> inside(shelf)?.firstOrNull { it.mediaId == id } }
    }

    suspend fun search(text: String): List<MediaItem> {
        if (results.first != text) results = text to if (Offline.isOn) Wishes.find(text) else Music.search(text, "songs").shelves.flatMap { it.items }.filter { it.plays }
        return results.second.map { item(it, SEARCH) }
    }

    /** What should play when somebody picks these, and where in it. */
    suspend fun wanted(items: List<MediaItem>, start: Int): Pair<List<Tune>, Int> {
        Player.awake()
        val one = items.singleOrNull() ?: return items.mapNotNull { tune(it.mediaId) } to start.coerceAtLeast(0)
        val asked = one.requestMetadata
        if (one.mediaId.isEmpty() || asked.searchQuery != null) return Wishes.find(asked.searchQuery.orEmpty(), asked.extras) to 0
        val list = one.mediaId.substringBefore('|')
        val song = one.mediaId.substringAfter('|', "")
        val tunes = tunes(list)
        val place = tunes?.indexOfFirst { it.id == song } ?: -1
        if (tunes != null && (place >= 0 || song.isEmpty())) return tunes to maxOf(0, place)
        return listOfNotNull(shown[song]) to 0
    }
    fun tune(id: String): Tune? = shown[id.substringAfter('|')]

    private fun folder(id: String, title: String, detail: String?, cover: Tune?, type: Int, plays: Boolean = false) = MediaItem.Builder().setMediaId(id).setMediaMetadata(
        MediaMetadata.Builder().setTitle(title).setSubtitle(detail).setArtworkUri(cover?.let(CoverProvider::link)).setIsBrowsable(true).setIsPlayable(plays).setMediaType(type).build()).build()

    fun item(tune: Tune, list: String): MediaItem {
        shown[tune.id] = tune
        return MediaItem.Builder().setMediaId("$list|${tune.id}").setMediaMetadata(words(tune)).build()
    }
    fun words(tune: Tune, length: Double? = tune.duration): MediaMetadata = MediaMetadata.Builder().setTitle(tune.title).setArtist(tune.artist).setAlbumTitle(tune.album).setArtworkUri(CoverProvider.link(tune))
        .setDurationMs(length?.takeIf { it > 0 }?.let { (it * 1000).toLong() }).setUserRating(HeartRating(MusicStore.likes(tune))).setIsBrowsable(false).setIsPlayable(true)
        .setMediaType(if (tune.isLive) MediaMetadata.MEDIA_TYPE_RADIO_STATION else MediaMetadata.MEDIA_TYPE_MUSIC).setExtras(if (tune.explicit == true) Bundle().apply { putLong("android.media.IS_EXPLICIT", 1) } else null).build()
}

/** Covers for cars and other apps. They only get the ones that belong to songs they were shown, never something from an address of their own. */
class CoverProvider : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri) = "image/jpeg"
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("These covers can only be read.")
        val tune = find(uri) ?: throw FileNotFoundException("$uri")
        val file = File(Paths.caches, "covers-out/${hash(tune.id)}.jpg")
        if (!file.isFile) {
            val picture = runBlocking { withTimeoutOrNull(12_000) { App.scope.async { picture(tune, 512) }.await() } } ?: throw FileNotFoundException("$uri")
            file.parentFile!!.mkdirs()
            // Two may ask for the same one at the same time.
            val draft = File.createTempFile("cover", null, file.parentFile)
            draft.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            draft.renameTo(file)
            file.parentFile!!.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(300).forEach { it.delete() }
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri: Uri, columns: Array<String>?, which: String?, values: Array<String>?, order: String?) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, which: String?, values: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, which: String?, arguments: Array<String>?) = 0

    companion object {
        private const val HOME = "com.transformer.anyformat.covers"
        private val given = LinkedHashMap<String, Tune>()

        fun link(tune: Tune): Uri? {
            if (tune.art == null && tune.source != "file") return null
            synchronized(given) { given[tune.id] = tune; if (given.size > 3000) given.remove(given.keys.first()) }
            return Uri.Builder().scheme("content").authority(HOME).appendPath(tune.id).build()
        }
        fun find(link: Uri): Tune? {
            if (link.authority != HOME) return null
            val id = link.lastPathSegment ?: return null
            synchronized(given) { given[id] }?.let { return it }
            // From before the app was started anew.
            val all = MusicStore.all
            return (sequenceOf(all.recent, all.liked, Player.queue.map { it.tune }) + all.playlists.asSequence().map { it.tunes }).firstNotNullOfOrNull { list -> list.firstOrNull { it.id == id } }
        }
        suspend fun picture(tune: Tune, size: Int): Bitmap? = Covers.load(tune, size)?.asAndroidBitmap()?.let { if (it.config == Bitmap.Config.HARDWARE) it.copy(Bitmap.Config.ARGB_8888, false) else it }
    }
}

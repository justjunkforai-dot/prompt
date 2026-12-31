package com.transformer.anyformat.ui

import com.transformer.anyformat.music.Offline
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Tune

/** Places in the music tab. */
sealed interface MusicRoute {
    data class Page(val tune: Tune) : MusicRoute
    data class Link(val url: String) : MusicRoute
    data class ShelfOf(val title: String, val tunes: List<Tune>) : MusicRoute
    data object Search : MusicRoute
    data class Playlist(val id: String) : MusicRoute
    data object Liked : MusicRoute
    data object Downloads : MusicRoute
    data object Files : MusicRoute
    data object Recent : MusicRoute
    data object Most : MusicRoute
    data object Saved : MusicRoute
    data class MixOf(val id: String) : MusicRoute
    data object Taste : MusicRoute
    /** A look back. The number says how many weeks, months or years ago. */
    data class Replay(val period: com.transformer.anyformat.music.Replay.Period, val back: Int) : MusicRoute
    data object Transfer : MusicRoute
    data object Doubts : MusicRoute
}

object Go {
    /** What a tap does: songs play, everything else opens. [spot] is the key the cover was given with [zooms], so that the page grows out of it. */
    fun tap(tune: Tune, among: List<Tune> = emptyList(), spot: String? = null) {
        if (!tune.plays) {
            return to(MusicRoute.Page(tune), spot)
        }
        Feel.tap()
        if (!Offline.canPlay(tune)) return Player.say("“${tune.title}” isn't on this phone, and you're offline.")
        val place = among.indexOf(tune)
        if (among.size > 1 && place >= 0) Player.play(among, at = place) else Player.play(listOf(tune))
    }
    /** Two quick taps open one page and not two. */
    fun to(route: MusicRoute, spot: String? = null) { if (Library.music.lastOrNull() == route) return; Zoom.source = spot; Library.music = Library.music + route }
    /** Opens a page from anywhere, also from the big player. */
    fun open(tune: Tune) {
        Player.isOpen = false
        Library.tab = Library.Tab.music
        Zoom.source = null
        val route = MusicRoute.Page(tune)
        if (Library.music.lastOrNull() != route) Library.music = Library.music + route
    }
    fun back() { if (Library.tool != null) Library.tool = null else when (Library.tab) { Library.Tab.music -> Library.music = Library.music.dropLast(1); Library.Tab.files -> Library.path = Library.path.dropLast(1) } }
}

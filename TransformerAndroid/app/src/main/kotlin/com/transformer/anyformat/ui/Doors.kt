package com.transformer.anyformat.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.transformer.anyformat.core.App
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Offline
import com.transformer.anyformat.music.Player
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Ways into the app from outside: the menu on its icon, widgets, tiles, and links from other apps. */
object Doors {
    sealed class Way(val isPlace: Boolean = true) {
        data object Mix : Way(false); data object Liked : Way(false)
        data object Search : Way(); data object Paste : Way()
        /** Where widgets lead: the big player, the tabs, lists, and mixes to look at. */
        data object Player : Way(); data object Music : Way(); data object Files : Way(); data object Likes : Way(); data object Downloads : Way()
        data class Show(val id: String) : Way()
        data class Download(val address: String) : Way()
        data class Listen(val address: String) : Way()

        companion object {
            /** "mix", "listen:https://…", or just an address, which is something to download. */
            fun of(text: String): Way? {
                val plain = text.trim()
                return when (plain.trim('/').lowercase()) {
                    "" -> null
                    "mix" -> Mix; "liked" -> Liked; "search" -> Search; "paste" -> Paste; "player" -> Player; "music" -> Music; "files" -> Files; "likes" -> Likes; "downloads" -> Downloads
                    else -> when {
                        plain.startsWith("show:", true) -> Show(plain.drop(5))
                        plain.startsWith("listen:", true) -> plain.drop(7).takeIf { it.isNotEmpty() }?.let(::Listen)
                        plain.startsWith("download:", true) -> plain.drop(9).takeIf { it.isNotEmpty() }?.let(::Download)
                        else -> Download(plain)
                    }
                }
            }
        }
    }

    /** Where somebody wants to go. It waits here until there's a screen. */
    var way by mutableStateOf<Way?>(null); private set
    fun open(text: String) { Way.of(text)?.let { way = it } }
    fun open(new: Way) { way = new }

    fun enter(way: Way) {
        val busy = Sheets.open > 0
        App.scope.launch {
            // Whatever sheet was up is on its way out, and has to be gone before the next can come.
            if (busy && way.isPlace) delay(350)
            this@Doors.way = null
            if (way != Way.Player && way.isPlace) Player.isOpen = false
            when (way) {
                Way.Mix, Way.Liked -> {
                    val tunes = if (way == Way.Mix) ForYou.cards.firstOrNull { !it.isReleases }?.tunes.orEmpty() else MusicStore.all.liked
                    Library.tab = Library.Tab.music
                    // The first time there's nothing to play yet, but there's a place where it begins.
                    if (tunes.isEmpty()) { Library.music = if (way == Way.Mix) emptyList() else listOf(MusicRoute.Liked); Player.isOpen = false; return@launch }
                    // Right after the start nobody has looked yet what's on the phone.
                    Offline.lookNow()
                    Player.play(tunes, shuffled = way == Way.Liked)
                }
                Way.Search -> music(MusicRoute.Search)
                Way.Player -> if (Player.tune != null) Player.isOpen = true else Library.tab = Library.Tab.music
                Way.Files -> Library.tab = Library.Tab.files
                Way.Music -> music()
                Way.Likes -> music(MusicRoute.Liked)
                Way.Downloads -> music(MusicRoute.Downloads)
                is Way.Show -> music(MusicRoute.MixOf(way.id))
                is Way.Listen -> music(MusicRoute.Link(way.address))
                is Way.Download -> Library.linking = way.address
                Way.Paste -> Library.linking = clipboard().takeIf { it.startsWith("http", true) } ?: ""
            }
        }
    }
    private fun music(vararg route: MusicRoute) { Library.tab = Library.Tab.music; Zoom.source = null; Library.music = route.toList() }
    /** Only works while the app is in front. */
    fun clipboard(): String = runCatching { (App.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.coerceToText(App.context)?.toString()?.trim() }.getOrNull() ?: ""
}

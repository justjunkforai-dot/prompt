package com.transformer.anyformat.music

/** Music that has a name of its own: for widgets, tiles, cars and assistants. */
@Suppress("EnumEntryName") enum class MusicChoice(val title: String, vararg val names: String) {
    mix("My mix", "my mix", "music", "some music", "my music"), liked("Liked songs", "my liked songs", "liked songs", "liked", "likes"), weekly("My discoveries", "my discoveries", "discoveries", "discover weekly", "something new"),
    often("My favourites", "my favourites", "my favorites", "favourites", "favorites", "on repeat"), phone("My downloads", "my downloads", "downloads", "offline music");

    val tunes: List<Tune> get() = when (this) {
        mix -> ForYou.page.mixes.firstOrNull()?.tunes ?: ForYou.page.quick
        liked -> MusicStore.all.liked.filter { it.plays }
        weekly -> ForYou.page.weekly?.tunes.orEmpty()
        often -> ForYou.onRepeat.ifEmpty { MusicStore.mostPlayed }
        phone -> Offline.songs
    }
}

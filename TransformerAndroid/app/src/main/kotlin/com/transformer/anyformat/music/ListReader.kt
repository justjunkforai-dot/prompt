package com.transformer.anyformat.music

/** STUB (helper C), from ListReader.swift: playlists out of any file or text. */
data class Haul(val lists: List<ListOfSongs> = emptyList(), val albums: List<Tune> = emptyList(), val artists: List<Tune> = emptyList(), val listens: List<Taste.Listen> = emptyList(), val links: List<String> = emptyList()) {
    data class ListOfSongs(val id: String, val name: String, val tunes: List<Tune>, val isLiked: Boolean = false, val isWanted: Boolean = true, val note: String? = null)
    val isEmpty: Boolean get() = lists.isEmpty() && albums.isEmpty() && artists.isEmpty() && listens.isEmpty() && links.isEmpty()
    operator fun plus(other: Haul) = Haul(lists + other.lists, albums + other.albums, artists + other.artists, listens + other.listens, links + other.links)
}
object ListReader {
    val endings = setOf("json", "csv", "tsv", "txt", "xml", "plist", "m3u", "m3u8", "xspf", "pls")
    fun read(data: ByteArray, file: String): Haul = Haul()
    fun pasted(text: String): Haul = Haul()
}

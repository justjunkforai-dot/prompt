package com.transformer.anyformat.pc

import com.transformer.anyformat.music.Speaker

/** What's written into songs and films besides the sound and the picture. Not on the main thread: it reads files. */
object Tags {
    /** Keys in lower case as FFmpeg names them (title, artist, album, album_artist, date, genre, track …), and "duration" in seconds. Null when it isn't a media file. */
    fun read(path: String): Map<String, String>? = com.transformer.anyformat.music.About.of(path)?.let { about -> about.tags.apply { if (about.seconds > 0) put("duration", about.seconds.toString()) } }
    /** The picture inside of a song file, as it's in there. */
    fun cover(path: String): ByteArray? = Speaker.cover(path.encodeToByteArray())
    /** A picture of a film near [seconds], fitted into [width] × [height] and turned upright. */
    fun frame(path: String, seconds: Double, width: Int, height: Int): android.graphics.Bitmap? = still(path, seconds, width, height, false)?.let { android.graphics.Bitmap(it) }
}

package com.transformer.anyformat.pc
object Tags {
    fun read(path: String): Map<String, String>? = null
    fun cover(path: String): ByteArray? = null
    fun frame(path: String, seconds: Double, width: Int, height: Int): android.graphics.Bitmap? = null
}
class Movie(val file: java.io.File, subtitles: List<java.io.File>) {
    val isPlaying = false; val isWaiting = false; val hasEnded = false; val hasPicture = false; val wantsToPlay = false
    val error: String? = "not here yet"
    val size = androidx.compose.ui.unit.IntSize.Zero
    val duration = 0.0; val position = 0.0
    var speed = 1f; var text: Int? = null
    val texts = emptyList<String>(); val cues = emptyList<String>(); val tags = emptyMap<String, String>()
    fun play() {}; fun pause() {}; fun seek(to: Double) {}; fun release() {}
}
@androidx.compose.runtime.Composable fun MovieView(movie: Movie, modifier: androidx.compose.ui.Modifier, scale: androidx.compose.ui.layout.ContentScale) {}

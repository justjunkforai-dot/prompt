@file:OptIn(ExperimentalMaterial3Api::class)

package com.transformer.anyformat.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.readJson
import com.transformer.anyformat.core.writeJson
import com.transformer.anyformat.music.Music
import com.transformer.anyformat.music.MusicPage
import com.transformer.anyformat.music.Offline
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The front page as it was the last time, read ahead while the app starts. */
object LastFront {
    val file get() = File(Paths.caches, "music-home.json")
    val page: MusicPage? by lazy { file.readJson<MusicPage>() }
    fun readAhead() { Thread({ page }, "front").start() }
}

/** The front page, kept between visits so it's there at once. */
object MusicFront {
    var page by mutableStateOf(LastFront.page); private set
    var problem by mutableStateOf<Downloader.Problem?>(null); private set
    private var date = 0L
    private var loading: Job? = null

    /** Goes on when the page is left. Whoever comes while it's loading waits for the same answer. */
    suspend fun load(again: Boolean = false) {
        loading?.takeIf { it.isActive }?.let { return it.join() }
        if (Offline.isOn || !again && System.currentTimeMillis() - date < 2 * 3_600_000) return
        problem = null
        App.scope.launch {
            try {
                val new = Music.home()
                page = new
                date = System.currentTimeMillis()
                withContext(Dispatchers.IO) { runCatching { LastFront.file.writeJson(new) } }
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { problem = e.asProblem }
        }.also { loading = it }.join()
    }
    /** For tests and samples. */
    fun replace(new: MusicPage?, wrong: Downloader.Problem? = null) { page = new; problem = wrong; date = if (new == null && wrong == null) 0 else System.currentTimeMillis() }
}

/** Between two parts of the front page. */
internal val GAP = 26.dp
/** For a part of the front page. When something comes in above it, it glides down. */
internal fun LazyItemScope.part(): Modifier = Modifier.animateItem(fadeInSpec = null, placementSpec = Motion.card()).padding(bottom = GAP)

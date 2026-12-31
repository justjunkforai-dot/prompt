package com.transformer.anyformat

import androidx.compose.runtime.snapshots.Snapshot
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.json
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Tune
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The app starts and finds what was saved the last time. The package below doesn't exist: naming one gives this class
 * a world of its own, in which no other test has already read anything.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = QuietApp::class, instrumentedPackages = ["a.world.of.its.own"])
class SecondStartTest {
    /** The library is first asked for by somebody who's only allowed to look. Reading it from the file mustn't count as a change. */
    @Test fun whatWasSavedIsFoundByThoseWhoOnlyLook() {
        val song = Tune("song", "youtube", "kept", "Kept")
        File(Paths.support, "music.json").writeText(json.encodeToString(MusicStore.Contents(liked = listOf(song))))
        val look = Snapshot.takeSnapshot()
        try { look.enter { assertEquals(listOf("Kept"), MusicStore.all.liked.map { it.title }) } } finally { look.dispose() }
        assertEquals(listOf("Kept"), MusicStore.all.liked.map { it.title })
    }
}

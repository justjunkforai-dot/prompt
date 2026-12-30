package com.transformer.anyformat

import com.transformer.anyformat.core.Native
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.ui.Library
import com.transformer.anyformat.ui.Root
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellTest : ScreenTest() {
    @Test fun theAppOpens() {
        Library.result = java.io.File("Holiday video.mp4")
        shot("shell") { Root() }
    }
    @Test fun settingsAreKept() {
        Prefs.set("a", 0.25); Prefs.set("b", listOf("x", "y")); Prefs.set("c", true)
        assertEquals(0.25, Prefs.double("a"), 0.0); assertEquals(listOf("x", "y"), Prefs.texts("b")); assertTrue(Prefs.bool("c"))
        Prefs.set("c", null)
        assertTrue(!Prefs.has("c"))
    }
    @Test fun theEnginesAreThere() {
        assertEquals("42", Native.js("console.log(6 * 7)").trim())
        val folder = java.io.File(System.getProperty("java.io.tmpdir"), "engines").apply { mkdirs() }
        val tone = java.io.File(folder, "note.wav").apply { writeBytes(com.transformer.anyformat.core.Samples.tone(2.0, 440.0)) }
        val song = java.io.File(folder, "note 🎵.opus")
        assertEquals(Native.ffmpegProblem(), 0, com.transformer.anyformat.core.Engine.runBlocking { Native.ffmpeg(listOf("ffmpeg", "-y", "-i", tone.path, song.path)) })
        val info = Native.probe(song.path)!!
        println("CHECKED probe: $info")
        assertTrue(info.hasAudio && info.duration > 0)
    }
}

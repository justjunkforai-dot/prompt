package com.transformer.anyformat

import com.transformer.anyformat.core.Engine
import com.transformer.anyformat.core.Native
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class) @Config(sdk = [36], application = QuietApp::class)
class SevenTest {
    private val room = File(System.getProperty("java.io.tmpdir"), "seven").apply { deleteRecursively(); mkdirs() }

    private fun run(vararg words: String): Pair<Int, String> {
        val log = File(room, "log.txt")
        val status = Engine.runBlocking { Native.sevenZip(listOf("7zz") + words, log.path) }
        return status to log.readText()
    }

    /** They sign themselves up, so a linker may leave them out without a word. */
    @Test fun allFormatsAreThere() {
        val told = run("i").second
        val formats = told.substringAfter("Formats:").substringBefore("Codecs:").lines().filter { it.isNotBlank() }
        println("CHECKED 7-Zip knows ${formats.size} formats")
        assertTrue("only ${formats.size}: $told", formats.size >= 50)
        for (name in listOf("7z", "zip", "Rar5", "SquashFS", "VHDX", "Cab", "Iso", "Dmg", "Wim", "Udf")) assertTrue("$name is missing", formats.any { it.contains(" $name ", ignoreCase = true) })
        for (name in listOf("LZMA2", "PPMD", "7zAES", "AES256CBC", "BCJ2", "Deflate64", "Rar5")) assertTrue("$name is missing", name in told.substringAfter("Codecs:"))
    }

    @Test fun lockedArchives() {
        val note = File(room, "note.txt").apply { writeText("hello hello hello") }
        for ((name, options) in listOf("a.7z" to listOf("-psecret", "-mhe=on"), "a.zip" to listOf("-tzip", "-psecret", "-mem=AES256"), "open.7z" to emptyList())) {
            val file = File(room, name)
            val (made, told) = run("a", *options.toTypedArray(), "--", file.path, note.path)
            assertEquals("$name: $told", 0, made)
            assertEquals(0, run("t", "-psecret", "--", file.path).first)
            if (options.isNotEmpty()) assertTrue("$name opens with a wrong password", run("t", "-pwrong", "--", file.path).first > 0)
        }
    }
}

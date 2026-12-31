package com.transformer.anyformat.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.net.Uri
import com.transformer.anyformat.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.sin

/** Fills the app with songs and files that don't exist, for the walk through the app (see :walk). The app that gets installed doesn't have this. */
object SampleStart {
    /** What was asked for with `setprop debug.transformer.start samples,offline`. */
    val wishes: Set<String> by lazy {
        if (!BuildConfig.SAMPLES) emptySet() else runCatching { ProcessBuilder("getprop", "debug.transformer.start").start().inputStream.bufferedReader().readText().trim().split(",").filterTo(HashSet()) { it.isNotEmpty() } }.getOrDefault(emptySet())
    }

    fun prepare() {
        if (!BuildConfig.SAMPLES || "samples" !in wishes) return
        Prefs.set("cover-hint", true)
        if ("offline" in wishes) Prefs.set("offline-mode", true)
        val home = Paths.documents.apply { mkdirs() }
        val photo = drawn(900, 600) { paint ->
            paint.shader = LinearGradient(0f, 0f, 0f, 600f, 0xFF212B45.toInt(), 0xFFED9E6B.toInt(), Shader.TileMode.CLAMP); drawPaint(paint); paint.shader = null
            paint.color = 0xFFFFE6BF.toInt(); drawCircle(625f, 325f, 65f, paint)
        }
        val jpg = ByteArrayOutputStream().apply { photo.compress(Bitmap.CompressFormat.JPEG, 90, this) }.toByteArray()
        File(home, "Photo.jpg").writeBytes(jpg)
        File(home, "Report.docx").writeBytes(document("Quarterly report", "Sales grew in every region, led by the north.", "Tea: up 12%", "Coffee: up 30%"))
        File(home, "Budget.csv").writeText("Name,Amount\nTea,12\nCoffee,30\n")
        File(home, "Notes.txt").writeText("Shopping\n\nMilk, bread, lemons\n")
        File(home, "Projects").mkdirs()
        File(home, "Holiday.zip").writeBytes(zip((1..6).map { "Holiday/Day $it/IMG_${1000 + it * 7}.jpg" to jpg } + ("Holiday/itinerary.txt" to "Day 1".encodeToByteArray())))
        val songs = File(home, "Songs").apply { mkdirs() }
        listOf(Triple("Morning Light", 262.0, "Paper Boats"), Triple("Harbour", 330.0, "Mila Storm"), Triple("Night Train", 392.0, "The Long Way Home and Other Travellers")).forEachIndexed { n, (title, pitch, artist) ->
            val file = File(songs, "$title.wav").apply { writeBytes(Samples.song(100, pitch)) }
            val art = File(Paths.support, "sample-cover-$n.png")
            art.outputStream().use { cover(n).compress(Bitmap.CompressFormat.PNG, 100, it) }
            songSample(n, com.transformer.anyformat.music.Tune.file(file).copy(artist = artist, album = "First Songs", art = Uri.fromFile(art).toString(), duration = 200.0))
        }
        if ("history" in wishes) history()
    }
    /** Two months of listening that nobody did, for the look back. */
    private fun history() {
        val songs = com.transformer.anyformat.music.LocalMusic.known.values.sortedBy { it.title } + listOf(Triple("Low Tide", "Mila Storm", "Salt"), Triple("Glasshouse", "Paper Boats", "First Songs"), Triple("Second Floor", "Ada Quinn", "Rooms"), Triple("Copper Wire", "Ada Quinn", "Rooms"), Triple("Slow Train", "The Lanterns", "Night Maps"))
            .map { (title, artist, album) -> com.transformer.anyformat.music.Tune("song", "match", title, title, artist, album = album, duration = 210.0) }
        val days = com.transformer.anyformat.music.Replay.Days()
        val today = days.day(System.currentTimeMillis())
        val listens = (1..60).filter { it % 11 != 8 }.flatMap { day -> (0 until 9 + day % 4).map { n -> com.transformer.anyformat.music.Taste.Listen(songs[(n * n + day) % songs.size], days.begin(today.minusDays(day.toLong())) + 3_600_000L * (if (n % 4 == 0) 8 else 20) + n * 220_000L, if (n % 5 == 4) 0.1 else 1.0, n % 5 == 4, false) } }
        File(Paths.support, "taste.json").writeJson(com.transformer.anyformat.music.Taste(listens.sortedBy { it.date }))
    }
    private fun songSample(n: Int, tune: com.transformer.anyformat.music.Tune) { com.transformer.anyformat.music.LocalMusic.known += tune.id to tune; if (n == 1) com.transformer.anyformat.ui.Words.keep(tune, lyrics) }

    /** Words for a song that doesn't exist, with a break in the middle. */
    private val lyrics get() = com.transformer.anyformat.music.Lyrics(listOf(
        5.5 to "Lights are coming home tonight", 8.5 to "Over water, soft and slow", 11.5 to "Every window holds a fire", 14.5 to "Every fire wants to know", 17.5 to "",
        23.0 to "Will you stay until the morning", 26.0 to "When the harbour turns to gold?", 29.0 to "I will keep the engine running", 32.0 to "I will keep you from the cold", 36.0 to "Lights are coming home",
    ).map { com.transformer.anyformat.music.Lyrics.Line(it.first, it.second) }, true, "the samples")

    private fun drawn(width: Int, height: Int, draw: Canvas.(Paint) -> Unit): Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { Canvas(this).draw(Paint(Paint.ANTI_ALIAS_FLAG)) }

    /** Three covers, drawn here. */
    private fun cover(n: Int): Bitmap {
        val look = listOf(listOf(0xFFFC8C4D, 0xFFDB386B, 0xFFFFDB8C), listOf(0xFF0D5C85, 0xFF052145, 0xFF4DDBCC), listOf(0xFF5C2199, 0xFF140A33, 0xFFFA5CA8))[n].map { it.toInt() }
        return drawn(900, 900) { paint ->
            paint.shader = LinearGradient(0f, 0f, 360f, 900f, look[0], look[1], Shader.TileMode.CLAMP); drawPaint(paint); paint.shader = null
            paint.color = look[2]
            when (n) {
                0 -> drawCircle(450f, 530f, 200f, paint)
                1 -> for (row in 0 until 7) {
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = 14f; paint.alpha = (255 * (1 - row * 0.12f)).toInt()
                    val y = 430f + row * 68
                    drawPath(Path().apply { moveTo(0f, y); for (x in 0..900 step 10) lineTo(x.toFloat(), y + sin(x / 90f + row * 0.9f) * 26) }, paint)
                }
                else -> for (line in 0 until 9) { paint.alpha = (255 * (1 - line * 0.09f)).toInt(); drawRoundRect(60f + line * line * 5, 150f + line * 70, 960f, 176f + line * 70, 13f, 13f, paint) }
            }
        }
    }

    private fun zip(entries: List<Pair<String, ByteArray>>): ByteArray = ByteArrayOutputStream().also { out -> ZipOutputStream(out).use { zip -> for ((name, data) in entries) { zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry() } } }.toByteArray()

    private fun document(vararg lines: String): ByteArray {
        val types = "http://schemas.openxmlformats.org"
        return zip(listOf(
            "[Content_Types].xml" to """<?xml version="1.0"?><Types xmlns="$types/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""",
            "_rels/.rels" to """<?xml version="1.0"?><Relationships xmlns="$types/package/2006/relationships"><Relationship Id="r1" Type="$types/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""",
            "word/document.xml" to """<?xml version="1.0"?><w:document xmlns:w="$types/wordprocessingml/2006/main"><w:body>${lines.withIndex().joinToString("") { (n, line) -> "<w:p>${if (n == 0) "<w:pPr><w:pStyle w:val=\"Heading1\"/></w:pPr>" else ""}<w:r><w:t>$line</w:t></w:r></w:p>" }}</w:body></w:document>""",
        ).map { it.first to it.second.encodeToByteArray() })
    }
}

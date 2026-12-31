package com.transformer.anyformat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import com.transformer.anyformat.core.json
import com.transformer.anyformat.music.Mix
import com.transformer.anyformat.music.MusicPage
import com.transformer.anyformat.music.Shelf
import com.transformer.anyformat.music.Tune
import java.io.ByteArrayOutputStream
import kotlin.math.sin
import kotlinx.serialization.encodeToString

/** Music that doesn't exist, with covers that are drawn here. */
object MusicSamples {
    private val titles = listOf("Morning Light", "Harbour", "Night Train", "Paper Lanterns", "Slow Tide", "Copper Sky", "Ninety Miles", "The Orchard", "Glass Rivers", "Halfway Home", "Low Sun", "Velvet Hour", "Kite Season", "North Window", "Afterglow", "Small Hours",
        "Salt & Honey", "Runaway Weather", "Blue Hotel", "Postcards", "Quiet Engines", "Silver Lake", "Every Other Summer", "Marigold")
    private val people = listOf("Paper Boats", "Mila Storm", "The Long Way", "Oskar Lind", "Neon Fields", "Ada & the Owls", "Juno West", "Hollow Pines")
    fun song(n: Int, kind: String = "song") = Tune(kind, "youtube", "song$n", titles[n % titles.size] + if (n >= titles.size) " ${n / titles.size + 1}" else "", people[n % people.size], "UCartist${n % people.size}", "First Songs", "album${n % 7}", "https://art.example/${n % 24}", 150.0 + n * 17 % 160, explicit = (n % 5 == 2).takeIf { it })
    fun songs(count: Int, from: Int = 0) = List(count) { song(from + it) }
    fun artist(n: Int) = Tune("artist", "youtube", "UCartist$n", people[n % people.size], art = "https://art.example/face${n % people.size}", detail = "${n + 1}.${n % 9} million listeners")
    fun album(n: Int) = Tune("album", "youtube", "album$n", listOf("First Songs", "Tall Grass", "Weather Reports", "Lamplight", "The Distance Between Two Cities at Night", "Saltwater", "Eleven Rooms")[n % 7], people[n % people.size], art = "https://art.example/${(n * 5 + 3) % 24}", detail = "${people[n % people.size]} · ${2013 + n % 13}")
    fun list(n: Int) = Tune("playlist", "youtube", "list$n", listOf("Sunday Morning", "Deep Focus", "Songs for the Road", "Kitchen Disco", "Rain on the Window")[n % 5], art = "https://art.example/${(n * 7 + 1) % 24}", detail = "${40 + n * 7} songs")
    fun mood(n: Int) = Tune("mood", "youtube", "mood$n", listOf("Chill", "Commute", "Energize", "Feel good", "Focus", "Party", "Romance", "Sad", "Sleep", "Workout", "African", "Classical")[n % 12], params = "p$n")
    val foreign = Tune("song", "youtube", "rtl", "ضوء الصباح على البحر", "فرقة المراكب", art = "https://art.example/11", duration = 201.0)
    val long = Tune("song", "youtube", "long", "A Song With a Name So Long That It Can't Possibly Fit on Any Phone That Was Ever Made (Remastered 2024)", "An Orchestra With Quite a Long Name Too, and Its Many Friends", album = "Everything They Ever Recorded", art = "https://art.example/5", duration = 3723.0, explicit = true)

    val front = MusicPage(shelves = listOf(
        Shelf("Trending songs", songs(16, 4)), Shelf("New albums", List(9) { album(it) }), Shelf("Artists for you", List(8) { artist(it) }), Shelf("Moods and genres", List(12) { mood(it) }), Shelf("Playlists for today", List(5) { list(it) }),
    ))
    val albumPage = MusicPage("The Distance Between Two Cities at Night", people[4], "UCartist4", "Album · 2017 · 11 songs · 41 minutes", "https://art.example/23", about = "Recorded over one winter in a house by the sea, this is the band's quietest record. ".repeat(5), shelves = listOf(
        Shelf("", List(11) { song(it).copy(number = it + 1, artist = people[4], art = null) }), Shelf("More like this", List(6) { album(it + 1) })))
    val artistPage = MusicPage(people[1], detail = "3.1 million listeners a month", art = "https://art.example/face1", about = "Mila Storm grew up between a harbour and a railway line, and one hears both. ".repeat(4), shelves = listOf(
        Shelf("Top songs", songs(12, 1).map { it.copy(artist = people[1]) }), Shelf("Albums", List(8) { album(it) }), Shelf("Singles", List(6) { album(it + 2) }), Shelf("Fans might also like", List(6) { artist(it + 2) })))
    val listPage = MusicPage("Sunday Morning", detail = "Playlist · 40 songs · 2 hr 31 min", art = "https://art.example/1", shelves = listOf(Shelf("", listOf(foreign, long) + songs(38))))
    val moodPage = MusicPage("Chill", shelves = listOf(Shelf("", List(9) { list(it).copy(key = "m$it") }), Shelf("Acoustic", List(6) { list(it).copy(key = "a$it") })))
    val found = MusicPage(shelves = listOf(Shelf("Top result", listOf(artist(1))), Shelf("Songs", songs(6, 1)), Shelf("Albums", List(6) { album(it) }), Shelf("Artists", List(4) { artist(it) })))

    val mixes = listOf(
        Mix("daily1", "Daily Mix 1", "Paper Boats, Mila Storm, The Long Way and more", songs(30)), Mix("daily2", "Daily Mix 2", "Neon Fields, Juno West and more", songs(30, 9)), Mix("weekly", "Discover Weekly", "New to you, every Monday", songs(30, 3)),
        Mix("releases", "New releases", "From artists you like", List(9) { album(it) }), Mix("repeat", "On repeat", "What you can't stop playing", songs(20, 12)), Mix("rediscover", "Rediscover", "Loved, and not heard for a while", songs(20, 17)),
    )
    val because = Mix("because1", "Because you like Harbour", "", songs(20, 7))

    /** What the site would answer. */
    fun site(name: String, about: String): String? = when (name.removePrefix("music-")) {
        "home" -> json.encodeToString(front)
        "open" -> json.encodeToString(when { "UCartist" in about -> artistPage; "\"kind\":\"album\"" in about -> albumPage; "mood" in about -> moodPage; else -> listPage })
        "link" -> json.encodeToString(listPage)
        "search" -> json.encodeToString(found)
        "suggest", "words" -> """{"words":["mila storm","mila storm harbour","milk and honey","milestones"]}"""
        "starters" -> """{"items":${json.encodeToString(List(8) { artist(it) } + List(16) { Tune("artist", "youtube", "UCmore$it", people[it % 8].reversed().lowercase().replaceFirstChar(Char::uppercase), art = "https://art.example/face${it + 8}") })}}"""
        "related", "follow", "releases" -> """{"lists":[]}"""
        else -> null
    }

    // MARK: Covers

    private val inks = listOf(0xFFFC8C4D to 0xFFDB386B, 0xFF0D5C85 to 0xFF052145, 0xFF5C2199 to 0xFF140A33, 0xFF1E8A6B to 0xFF0A2E2A, 0xFFE8C15A to 0xFFB2452B, 0xFFD9D4C7 to 0xFF8C8678, 0xFF27324A to 0xFFED9E6B, 0xFFB31942 to 0xFF2B0716, 0xFF6DB4D9 to 0xFFE7EEF2, 0xFF34393F to 0xFF111315, 0xFFEFA7B8 to 0xFF9A5BA8, 0xFF9DBF59 to 0xFF2C5A3C)
    private val lights = listOf(0xFFFFDB8C, 0xFF4DDBCC, 0xFFFA5CA8, 0xFFF4F0DC, 0xFF2A1B3D, 0xFFE4572E, 0xFFFFE6BF, 0xFFFF8FA3)

    /** Another picture for each address. */
    fun cover(address: String): ByteArray {
        val name = address.substringAfterLast('/')
        val isFace = name.startsWith("face")
        val n = name.removePrefix("face").toIntOrNull() ?: (name.hashCode() and 0xff)
        val side = 600
        val s = side.toFloat()
        val picture = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val (top, bottom) = inks[(n * 5 + if (isFace) 3 else 0) % inks.size]
        val light = lights[n % lights.size].toInt()
        Canvas(picture).apply {
            paint.shader = LinearGradient(0f, 0f, s * 0.4f, s, top.toInt(), bottom.toInt(), Shader.TileMode.CLAMP); drawPaint(paint); paint.shader = null
            if (isFace) {
                // Somebody in front of a lamp.
                paint.shader = RadialGradient(s * 0.62f, s * 0.3f, s * 0.6f, light, Color.TRANSPARENT, Shader.TileMode.CLAMP); drawPaint(paint); paint.shader = null
                paint.color = 0xF0151118.toInt()
                drawOval(s * 0.35f, s * 0.2f, s * 0.63f, s * 0.56f, paint)
                drawRoundRect(s * 0.43f, s * 0.5f, s * 0.55f, s * 0.7f, 30f, 30f, paint)
                drawOval(s * 0.14f, s * 0.64f, s * 0.84f, s * 1.5f, paint)
                return@apply
            }
            paint.color = light
            when (n % 6) {
                0 -> drawCircle(s / 2, s * 0.58f, s * 0.24f, paint)
                1 -> for (row in 0 until 7) { paint.style = Paint.Style.STROKE; paint.strokeWidth = 9f; paint.alpha = 255 - row * 32; val y = s * 0.45f + row * 44; drawPath(Path().apply { moveTo(0f, y); for (x in 0..side step 8) lineTo(x.toFloat(), y + sin(x / 60f + row) * 18) }, paint) }
                2 -> for (line in 0 until 9) { paint.alpha = 255 - line * 24; drawRoundRect(40f + line * line * 4, 90f + line * 46, s * 1.05f, 108f + line * 46, 9f, 9f, paint) }
                3 -> for (ring in 0 until 6) { paint.style = Paint.Style.STROKE; paint.strokeWidth = 16f; paint.alpha = 255 - ring * 36; drawCircle(s, s, 90f + ring * 80, paint) }
                4 -> { drawPath(Path().apply { moveTo(0f, s); lineTo(s * 0.34f, s * 0.42f); lineTo(s * 0.55f, s * 0.75f); lineTo(s * 0.72f, s * 0.55f); lineTo(s, s); close() }, paint); paint.alpha = 170; drawCircle(s * 0.74f, s * 0.24f, s * 0.08f, paint) }
                else -> { paint.textSize = s * 0.86f; paint.isFakeBoldText = true; paint.textAlign = Paint.Align.CENTER; drawText(('A' + n).toString(), s / 2, s * 0.8f, paint) }
            }
        }
        return ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
    }
}
